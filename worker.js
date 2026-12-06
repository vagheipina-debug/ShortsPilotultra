export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: corsHeaders() });
    }

    const url = new URL(request.url);

    // Server-side Instagram OAuth callback (keeps INSTAGRAM_APP_SECRET strictly on the server)
    if (request.method === "GET" && url.pathname === "/instagram/callback") {
      return handleInstagramCallback(url, env);
    }

    if (request.method !== "POST" || url.pathname !== "/generate-metadata") {
      return jsonResponse({ error: "Not found" }, 404);
    }

    const appSecret = request.headers.get("X-App-Secret");
    if (env.APP_SECRET && appSecret !== env.APP_SECRET) {
      return jsonResponse({ error: "Unauthorized" }, 401);
    }

    let body;
    try {
      body = await request.json();
    } catch {
      return jsonResponse({ error: "Invalid JSON body" }, 400);
    }

    const frames = Array.isArray(body.frames) ? body.frames.slice(0, 5) : [];
    const filename = body.filename || "short.mp4";
    const durationSec = body.durationSec || 30;
    const niche = body.niche || "general";
    const language = body.language || "English";

    if (frames.length === 0) {
      return jsonResponse({ error: "At least 1 keyframe is required" }, 400);
    }

    const prompt = [
      `You are a YouTube Shorts SEO & retention specialist.`,
      `Analyze these ${frames.length} keyframes from a ${durationSec}s vertical Short (filename hint: "${filename}", niche: "${niche}").`,
      `Write metadata in ${language}:`,
      `- title: punchy, curiosity-driven hook under 55 characters (no clickbait lies, no hashtags in title).`,
      `- description: 2 concise lines summarizing the clip + a subtle engagement CTA.`,
      `- hashtags: 4 to 6 relevant hashtags, always including "#Shorts".`
    ].join("\n");

    const parts = [
      { text: prompt },
      ...frames.map((b64) => ({
        inlineData: { mimeType: "image/jpeg", data: b64 }
      }))
    ];

    const geminiUrl =
      `https://generativelanguage.googleapis.com/v1beta/models/gemini-1.5-flash:generateContent?key=${env.GEMINI_API_KEY}`;

    const geminiPayload = {
      contents: [{ role: "user", parts }],
      generationConfig: {
        temperature: 0.7,
        responseMimeType: "application/json",
        responseSchema: {
          type: "OBJECT",
          properties: {
            title: { type: "STRING" },
            description: { type: "STRING" },
            hashtags: { type: "ARRAY", items: { type: "STRING" } }
          },
          required: ["title", "description", "hashtags"]
        }
      }
    };

    const geminiRes = await fetch(geminiUrl, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(geminiPayload)
    });

    if (!geminiRes.ok) {
      const errText = await geminiRes.text();
      return jsonResponse({ error: "Gemini API error", details: errText }, 502);
    }

    const geminiJson = await geminiRes.json();
    const rawText = geminiJson?.candidates?.[0]?.content?.parts?.[0]?.text;
    if (!rawText) {
      return jsonResponse({ error: "Empty response from Gemini" }, 502);
    }

    try {
      const parsed = JSON.parse(rawText);
      return jsonResponse({
        title: String(parsed.title || "").slice(0, 100),
        description: String(parsed.description || ""),
        hashtags: Array.isArray(parsed.hashtags) ? parsed.hashtags : ["#Shorts"]
      }, 200);
    } catch {
      return jsonResponse({ error: "Failed to parse Gemini JSON", raw: rawText }, 502);
    }
  }
};

async function handleInstagramCallback(url, env) {
  const state = url.searchParams.get("state") || "";
  const oauthError = url.searchParams.get("error_description") || url.searchParams.get("error");
  if (oauthError) {
    return appRedirect({ error: oauthError, state });
  }

  const code = url.searchParams.get("code");
  if (!code) {
    return appRedirect({ error: "Missing authorization code from Instagram.", state });
  }

  if (!env.INSTAGRAM_APP_ID || !env.INSTAGRAM_APP_SECRET || !env.INSTAGRAM_REDIRECT_URI) {
    return appRedirect({
      error: "Worker is missing INSTAGRAM_APP_ID, INSTAGRAM_APP_SECRET, or INSTAGRAM_REDIRECT_URI.",
      state
    });
  }

  try {
    // 1. Exchange authorization code for short-lived Instagram User access token
    const form = new URLSearchParams();
    form.set("client_id", env.INSTAGRAM_APP_ID);
    form.set("client_secret", env.INSTAGRAM_APP_SECRET);
    form.set("grant_type", "authorization_code");
    form.set("redirect_uri", env.INSTAGRAM_REDIRECT_URI);
    form.set("code", code);

    const shortRes = await fetch("https://api.instagram.com/oauth/access_token", {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: form.toString()
    });
    const shortData = await shortRes.json();
    if (!shortRes.ok || !shortData.access_token) {
      const msg = shortData.error_message || shortData.error?.message || "Instagram token exchange failed";
      return appRedirect({ error: msg, state });
    }

    let finalToken = shortData.access_token;
    let expiresIn = String(shortData.expires_in || 3600);

    // 2. Upgrade to 60-day long-lived Instagram access token
    const longUrl = new URL("https://graph.instagram.com/access_token");
    longUrl.searchParams.set("grant_type", "ig_exchange_token");
    longUrl.searchParams.set("client_secret", env.INSTAGRAM_APP_SECRET);
    longUrl.searchParams.set("access_token", shortData.access_token);

    const longRes = await fetch(longUrl.toString());
    if (longRes.ok) {
      const longData = await longRes.json();
      if (longData.access_token) {
        finalToken = longData.access_token;
        expiresIn = String(longData.expires_in || 5184000);
      }
    }

    return appRedirect({
      access_token: finalToken,
      expires_in: expiresIn,
      state
    });
  } catch (err) {
    return appRedirect({ error: err?.message || "Instagram OAuth server error", state });
  }
}

function appRedirect(params) {
  const hash = new URLSearchParams(params).toString();
  return new Response(null, {
    status: 302,
    headers: {
      Location: `shortspilot://instagram-auth#${hash}`,
      "Cache-Control": "no-store"
    }
  });
}

function corsHeaders() {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, X-App-Secret"
  };
}

function jsonResponse(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json", ...corsHeaders() }
  });
}

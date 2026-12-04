export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: corsHeaders() });
    }

    const url = new URL(request.url);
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

function corsHeaders() {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "POST, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, X-App-Secret"
  };
}

function jsonResponse(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json", ...corsHeaders() }
  });
}

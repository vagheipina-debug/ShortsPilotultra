# ShortsPilot

Complete Android (Kotlin + Jetpack Compose) project + Cloudflare Worker Gemini proxy.

## Setup

1. **Deploy the Cloudflare Worker** (`shortspilot-worker/`):
   ```bash
   cd shortspilot-worker
   npx wrangler secret put GEMINI_API_KEY
   npx wrangler secret put APP_SECRET
   npx wrangler deploy
   ```
2. **Configure Google Cloud OAuth**:
   - Enable **YouTube Data API v3** in Google Cloud Console.
   - Create an **Android OAuth 2.0 Client ID** for package `com.shortspilot` with your debug/release SHA-1 fingerprint.
3. **Open in Android Studio**:
   - Open the `ShortsPilot` root folder in Android Studio and let Gradle sync.
   - Run on a device, open **Settings**, connect your YouTube account, and save your Worker URL.

# Full-Duplex Push-to-Talk (PTT) Project

## Structure
- `server/package.json` & `server/server.js`: Node.js Express server issuing short-lived LiveKit room tokens.
- `android/app/build.gradle.kts`: App dependencies (Jetpack Compose, Lifecycle Service, LiveKit Android SDK).
- `android/app/src/main/AndroidManifest.xml`: Microphone foreground service and runtime permissions.
- `android/app/src/main/java/com/example/ptt/network/TokenClient.kt`: HTTP client fetching LiveKit URL and JWT.
- `android/app/src/main/java/com/example/ptt/ptt/PttForegroundService.kt`: Foreground service managing full-duplex LiveKit session and instant mic toggle.
- `android/app/src/main/java/com/example/ptt/MainActivity.kt`: Jetpack Compose PTT UI and hardware key PTT handling.

## Setup
1. **Token Server:**
   ```bash
   cd server
   npm install
   LIVEKIT_URL="wss://your-project.livekit.cloud" LIVEKIT_API_KEY="key" LIVEKIT_API_SECRET="secret" npm start
   ```
2. **Android Client:**
   - Update `TOKEN_ENDPOINT` in `TokenClient.kt` to point to your token server.
   - Open `android/` in Android Studio, sync Gradle, and run on your devices.

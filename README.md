# OmniAI

OmniAI is an Android AI client with a secure server-side provider gateway.

## Included
- Android Kotlin + Jetpack Compose UI
- Arabic / English toggle
- Chat provider switch: Gemini, OpenAI, Claude, DeepSeek
- Image/file upload to the backend
- AI image generation endpoint
- Python/C++ code and tool generation with 70 requests per rolling 24 hours
- Video generation with 50 user requests per rolling 24 hours, 30–60 seconds assembled from short Veo clips
- GitHub Actions Android build
- Docker-ready backend with ffmpeg

## Important
The API keys are **not** included. Put them only in `backend/.env` or your server secret manager. Never commit `.env`.

Chat/image requests have no OmniAI application quota, but third-party providers can impose their own rate limits and charges. The video implementation uses Gemini/Veo and assembles multiple short generated clips to reach 30–60 seconds; provider capabilities and pricing can change.

## Backend
```bash
cd backend
cp .env.example .env
npm install
npm start
```

## Android
Set `API_BASE_URL` in the root `gradle.properties` to your deployed backend, for example `https://api.example.com`.

For an Android phone on the same Wi-Fi as a local backend, use the computer's LAN IP instead of `10.0.2.2`. `10.0.2.2` is mainly for the Android emulator.

## GitHub
Push the repository. GitHub Actions builds `app-debug.apk` automatically.

## Production authentication
The included quota store uses an `X-OmniAI-User` identifier for development. Before public launch, replace it with Firebase/Auth0 or a proper account service and a real database such as PostgreSQL/Firestore.

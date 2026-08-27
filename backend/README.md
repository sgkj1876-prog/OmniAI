# OmniAI Backend

Secure server-side AI gateway for OmniAI Android.

## Providers
- OpenAI Responses API for chat/multimodal input and image generation.
- Gemini API for chat/images and Veo video generation.
- Anthropic Messages API.
- DeepSeek OpenAI-compatible Chat API.

Set provider keys in `.env`. Never put these keys in the Android app or GitHub repository.

## Run locally
```bash
cp .env.example .env
npm install
npm start
```

For video generation the server needs `ffmpeg`. The supplied Dockerfile includes it.

## Quotas
- Code/tools: 70 per user per rolling 24-hour window.
- Video requests: 50 per user per rolling 24-hour window.
- Chat/image: no OmniAI application quota; providers can still impose their own limits/costs.

**Production note:** replace the simple `X-OmniAI-User` identifier with real authentication (Firebase/Auth0/your own account service) before public launch. The local JSON usage store is for development/small deployments, not high-scale production.

# Creative Studio video (Gemini)

## Provider choice

LeadOrbit property videos use the **Google Gemini API** with server-side `GEMINI_API_KEY`.

| Capability | Provider |
|------------|----------|
| Copy + still images | OpenAI (org BYOK / managed) |
| Property promotional video | **Gemini Omni Flash** (`gemini-omni-1.2-flash`) |
| AI Creator / avatar video | HeyGen (`HEYGEN_API_KEY`) |

### Why not fal.ai / Veo preview?

- **fal.ai** was removed from Creative Studio. Do not set `FAL_KEY`.
- **Veo 3.1 Preview** models (`veo-3.1-*-generate-preview`) on the Gemini API were **shut down on 22 Oct 2026**.
- GA Veo on Gemini Enterprise / Vertex requires cloud project OAuth, not a simple `GEMINI_API_KEY`.
- The production Gemini API path for clip generation with an API key is **Gemini Omni Flash** via the [Interactions API](https://ai.google.dev/gemini-api/docs/omni) (`background: true`, then poll `GET /v1beta/interactions/{id}`).

## Runtime flow

1. `POST /api/v1/orgs/{orgId}/creative-studio/videos/jobs` — refuses with 424 if `GEMINI_API_KEY` is missing (no fake job).
2. Background `AiJobProcessor` calls Gemini Interactions (text-to-video or image-to-video).
3. Completed MP4 bytes are uploaded to **Supabase Storage** (`ai-videos/`).
4. Asset metadata + usage are recorded; the job result includes `url`, `interactionId`, `model`.

## Env (Render)

```bash
GEMINI_API_KEY=...
GEMINI_VIDEO_MODEL=gemini-omni-1.2-flash   # optional
SUPABASE_URL=...
SUPABASE_SERVICE_ROLE_KEY=...             # required to persist videos
HEYGEN_API_KEY=...                        # avatars only
```

Duration: Omni supports **4–15s** (UI offers 4 / 8 / 10 / 15). Aspect ratios: **9:16**, **16:9**.

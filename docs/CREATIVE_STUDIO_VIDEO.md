# Creative Studio providers

## Architecture (agreed)

| Capability | Provider | Notes |
|------------|----------|-------|
| Copy + still images + image edit | **OpenAI** Images API | Default model `gpt-image-2.5-sunburst` (`POST /v1/images/generations`, `POST /v1/images/edits`) |
| Property promotional video | **Gemini Omni Flash** | `gemini-omni-1.2-flash` via Interactions API + `GEMINI_API_KEY` |
| AI Creator / avatar video | **HeyGen v3** | `POST /v3/avatars`, `POST /v3/videos`, `GET /v3/videos/{id}` |
| Final composition | **FFmpeg** | Captions, CTA, logo, avatar PiP, music over base clip |

## Why not fal.ai / Veo preview?

- **fal.ai** is not used. Do not set `FAL_KEY`.
- **Veo 3.1 Preview** on the Gemini API was shut down on **22 Oct 2026**.
- GA Veo on Vertex / Gemini Enterprise needs cloud OAuth, not a simple API key.
- Production Gemini API path with `GEMINI_API_KEY`: **Gemini Omni Flash** (`background: true`, poll interaction).

## OpenAI images

- Generate: `POST .../creative-studio/images/jobs` with `jobType=image_generate`.
- Edit: `jobType=image_edit` **requires** `referenceImageUrl` — calls real `/v1/images/edits` (no prompt-only fake edit).
- Default model: `gpt-image-2.5-sunburst` (`OPENAI_IMAGE_MODEL`). `gpt-image-1` is retired.

## Gemini video

1. `POST .../creative-studio/videos/jobs` — **424** if `GEMINI_API_KEY` missing (no fake job).
2. `AiJobProcessor` runs Interactions async (text or image-to-video).
3. For ad-oriented `videoType` values (`promo`, `short_ad`, `reels`, …), FFmpeg burns headline/CTA (and optional logo/music/avatar PiP when URLs are supplied).
4. MP4 uploaded to Supabase Storage (`ai-videos/`).

## HeyGen avatars

1. `POST .../creators` with explicit likeness consent → optional `avatar_create` job (**MANAGER+**).
2. Photo avatar via **v3** `POST /v3/avatars` (`type=photo`).
3. Presenter video via `POST /v3/videos` (`type=avatar`, engine `heygen-avatar-6`) with `callback_id=jobId`.
4. Completion: signed webhook `POST /api/v1/webhooks/heygen` (HMAC `signature` header) **or** poll fallback in `AiJobProcessor`. Both paths are race-safe (single complete + idempotent usage).
5. Revoke (`POST .../creators/{id}/revoke`, **MANAGER+**) deletes/revokes the remote HeyGen avatar when supported, clears reference media, and **preserves** consent audit fields.
6. Completed MP4 re-uploaded to private Supabase Storage (`ai-videos/`) with signed URLs.

## FFmpeg compose API

`POST .../creative-studio/videos/compose/jobs` with:

```json
{
  "baseVideoUrl": "https://…",
  "avatarVideoUrl": "https://…",
  "logoUrl": "https://…",
  "musicUrl": "https://…",
  "captionText": "Headline",
  "ctaText": "Book a visit",
  "aspectRatio": "9:16"
}
```

Refuses with 424 when `ffmpeg` is unavailable. Never invents a finished file.

## Env (Render)

```bash
OPENAI_API_KEY=...                 # or org BYOK
OPENAI_IMAGE_MODEL=gpt-image-2.5-sunburst
GEMINI_API_KEY=...
GEMINI_VIDEO_MODEL=gemini-omni-1.2-flash
HEYGEN_API_KEY=...
HEYGEN_WEBHOOK_SECRET=...          # from HeyGen webhook endpoint create (shown once)
FFMPEG_PATH=ffmpeg
SUPABASE_URL=...
SUPABASE_SERVICE_ROLE_KEY=...      # service role / sb_secret_ — not publishable
LEADORBIT_SUPABASE_PREFER_SIGNED_URLS=true
```

Ensure the Supabase storage bucket is **private**. The app prefers signed URLs (1h default on upload) and refuses cross-tenant object paths (`orgId/...`).

## Supabase migrations

Apply (in order):

- `database/supabase/migrations/20261215120000_creative_studio_video_avatars.sql`
- `database/supabase/migrations/20261215180000_creative_studio_openai_image_models.sql`
- `database/supabase/migrations/20261215190000_creative_studio_hardening.sql`

## Meta approve / attach / Wizard publish

Studio **Approve** and **Attach campaign** persist `lo_creative_assets` status / `campaign_id` only (**MANAGER+** for approve/attach/export/creators).

To publish an approved Studio asset via Meta:

1. **Creative Library → Use in Wizard** (approved only): exports via `POST .../export-wizard-media`, stores a session handoff, opens Campaign Wizard step 5 with the returned `mediaId`.
2. **Campaign Wizard step 5 → Approved Creative Studio assets**: same export endpoint; sets `creative.media` with `mediaId` + `studioAssetId`.
3. Launch body: `creative: { mode: "upload", mediaType, mediaId, studioAssetId? }` — if `mediaId` is blank and `studioAssetId` is set, the backend imports then sets `creativeMediaId`.

Publishing still goes through existing `MetaLaunchService` (Graph upload). Studio does not call Meta Graph itself. Unapproved assets are blocked in the UI and return **409** from export/import.

## Smoke tests

Automated tests mock provider HTTP (HeyGen v3, OpenAI edits) and run real FFmpeg when installed. Live provider smoke requires billing + keys (`OPENAI_API_KEY`, `GEMINI_API_KEY`, `HEYGEN_API_KEY`) and must not be claimed green without them.

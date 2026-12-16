export type StudioWorkspace = "home" | "images" | "videos" | "creators" | "library";

export type CopyItem = {
  id: string;
  concept?: string;
  primaryText: string;
  headline: string;
  description: string;
  callToAction: string;
  placement?: string;
  source?: string;
};

export type Asset = {
  id: string;
  name: string;
  placement: string;
  primaryText?: string;
  headline?: string;
  description?: string;
  callToAction?: string;
  imageUrl?: string;
  videoUrl?: string;
  mediaKind?: string;
  status: string;
  campaignId?: string;
  propertyId?: string;
  durationSec?: number;
  source?: string;
};

export type Version = {
  id: string;
  versionNum: number;
  headline?: string;
  primaryText?: string;
  imageUrl?: string;
  createdAt: string;
};

export type AiJob = {
  id: string;
  status: string;
  progress: number;
  jobType?: string;
  provider?: string;
  model?: string;
  errorMessage?: string;
  resultJson?: string;
  /** Pipeline stage: queued | generating | composing | uploading | completed | failed */
  phase?: string;
  /** Classified failure: provider | ffmpeg | database | storage | infra | unknown */
  errorKind?: string;
};

export const VIDEO_PHASE_LABELS: Record<string, string> = {
  queued: "Queued",
  generating: "Generating with Gemini",
  composing: "Composing with FFmpeg",
  uploading: "Uploading",
  completed: "Completed",
  failed: "Failed",
};

/** Result JSON markers when Free-tier skips FFmpeg and publishes the Gemini raw clip. */
export function isRawVideoResult(resultJson: string | null | undefined): boolean {
  if (!resultJson) return false;
  try {
    const r = JSON.parse(resultJson) as {
      videoKind?: string;
      composeSkipped?: string;
      compose?: string;
      source?: string;
    };
    if (r.videoKind === "raw") return true;
    if (r.compose === "skipped") return true;
    if (typeof r.composeSkipped === "string" && r.composeSkipped.length > 0) return true;
    return false;
  } catch {
    return false;
  }
}

export const VIDEO_ERROR_KIND_LABELS: Record<string, string> = {
  provider: "AI provider error",
  ffmpeg: "Video composition error",
  database: "Database error",
  storage: "Storage upload error",
  infra: "Hosting / infrastructure error",
  unknown: "Unexpected error",
};

export type UsageReport = {
  requestsThisMonth: number;
  imagesThisMonth: number;
  estimatedCostUsdThisMonth: number;
  costNote: string;
  alert?: boolean;
  limits: { monthlyRequestLimit: number; monthlyImageLimit: number };
};

export type Creator = {
  id: string;
  displayName: string;
  profilePhotoUrl?: string;
  referenceMediaUrl?: string;
  voiceId?: string;
  language?: string;
  description?: string;
  provider?: string;
  providerAvatarId?: string;
  status: string;
  consentAccepted?: boolean;
  errorMessage?: string;
};

export type StudioOverview = {
  recentAssets: Asset[];
  pendingApprovals: Asset[];
  recentJobs: AiJob[];
  creators: Creator[];
  providers: {
    openaiConfigured: boolean;
    geminiVideoConfigured: boolean;
    geminiVideoModel?: string;
    heygenConfigured: boolean;
    ffmpegConfigured?: boolean;
  };
  usage: UsageReport;
};

export const PLACEMENTS = [
  { id: "facebook_feed", label: "Facebook Feed 1:1", w: 320, h: 400, ratio: "1:1" },
  { id: "facebook_feed_45", label: "Facebook Feed 4:5", w: 288, h: 360, ratio: "4:5" },
  { id: "instagram_feed", label: "Instagram Feed 1:1", w: 320, h: 400, ratio: "1:1" },
  { id: "instagram_feed_45", label: "Instagram Feed 4:5", w: 288, h: 360, ratio: "4:5" },
  { id: "instagram_stories", label: "Stories 9:16", w: 220, h: 390, ratio: "9:16" },
  { id: "instagram_reels", label: "Reels / Cover 9:16", w: 220, h: 390, ratio: "9:16" },
  { id: "landscape_ads", label: "Landscape 16:9", w: 360, h: 202, ratio: "16:9" },
] as const;

export const VIDEO_TYPES = [
  { id: "promo", label: "Property promotional" },
  { id: "cinematic", label: "Cinematic property" },
  { id: "image_to_video", label: "Image-to-video" },
  { id: "walkthrough", label: "Property walkthrough" },
  { id: "presenter", label: "AI presenter" },
  { id: "voiceover", label: "Voiceover" },
  { id: "reels", label: "Social media reels" },
  { id: "short_ad", label: "Short promotional ad" },
] as const;

export function fileToBase64(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result || ""));
    reader.onerror = () => reject(new Error("Could not read file"));
    reader.readAsDataURL(file);
  });
}

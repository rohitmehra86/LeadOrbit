"use client";

import Link from "next/link";
import type { Campaign, Property } from "@/lib/types";
import type { Asset, AiJob, Creator, StudioOverview, StudioWorkspace } from "./types";

type Props = {
  orgId: string;
  overview: StudioOverview | null;
  properties: Property[];
  campaigns: Campaign[];
  loading: boolean;
  onNavigate: (ws: StudioWorkspace) => void;
};

function JobRow({ job }: { job: AiJob }) {
  return (
    <li className="flex items-center justify-between gap-2 border-b border-ink/5 py-2 text-sm last:border-0">
      <span className="truncate font-medium">{job.jobType || "job"}</span>
      <span className="shrink-0 text-xs text-ink-mute">
        {job.status}
        {typeof job.progress === "number" ? ` · ${job.progress}%` : ""}
      </span>
    </li>
  );
}

function AssetThumb({ asset }: { asset: Asset }) {
  const src = asset.imageUrl || undefined;
  return (
    <li className="flex gap-3 border-b border-ink/5 py-2 last:border-0">
      <div className="h-12 w-12 shrink-0 overflow-hidden rounded-lg bg-mist">
        {src ? (
          // eslint-disable-next-line @next/next/no-img-element
          <img src={src} alt="" className="h-full w-full object-cover" />
        ) : asset.videoUrl || asset.mediaKind === "video" ? (
          <div className="flex h-full items-center justify-center text-[10px] font-semibold text-ink-mute">
            VIDEO
          </div>
        ) : (
          <div className="flex h-full items-center justify-center text-[10px] text-ink-mute">—</div>
        )}
      </div>
      <div className="min-w-0">
        <p className="truncate text-sm font-semibold">{asset.name || asset.headline || "Creative"}</p>
        <p className="text-xs text-ink-mute">
          {asset.mediaKind || "image"} · {asset.status}
        </p>
      </div>
    </li>
  );
}

export function StudioHome({
  orgId,
  overview,
  properties,
  campaigns,
  loading,
  onNavigate,
}: Props) {
  const usage = overview?.usage;
  const empty =
    !loading &&
    overview &&
    !(overview.recentAssets?.length || overview.recentJobs?.length || overview.creators?.length);

  return (
    <div className="space-y-5">
      <div className="panel overflow-hidden">
        <div className="border-b border-ink/10 bg-gradient-to-br from-[#0878F9]/10 via-white to-[#101820]/5 px-5 py-6 sm:px-8 sm:py-8">
          <p className="text-xs font-bold uppercase tracking-[0.14em] text-signal-dim">
            LeadOrbit Creative Studio
          </p>
          <h2 className="mt-2 font-display text-2xl font-bold text-ink sm:text-3xl">
            Build campaign-ready property creatives
          </h2>
          <p className="mt-2 max-w-2xl text-sm text-ink-mute">
            Generate images, short videos, and AI presenter clips from verified property data — then
            approve and attach them to Meta campaigns.
          </p>
          <div className="mt-5 flex flex-wrap gap-2">
            <button type="button" className="btn-signal" onClick={() => onNavigate("images")}>
              New Creative
            </button>
            <button type="button" className="btn-ghost" onClick={() => onNavigate("images")}>
              Create Image
            </button>
            <button type="button" className="btn-ghost" onClick={() => onNavigate("videos")}>
              Create Video
            </button>
            <button type="button" className="btn-ghost" onClick={() => onNavigate("creators")}>
              Create with AI Creator
            </button>
          </div>
        </div>
        {overview?.providers ? (
          <div className="flex flex-wrap gap-3 px-5 py-3 text-xs sm:px-8">
            <span
              className={
                overview.providers.openaiConfigured
                  ? "font-semibold text-signal-dim"
                  : "text-ink-mute"
              }
            >
              Copy/Images {overview.providers.openaiConfigured ? "ready" : "needs BYOK"}
            </span>
            <span className="text-ink/20">·</span>
            <span
              className={
                overview.providers.geminiVideoConfigured
                  ? "font-semibold text-signal-dim"
                  : "text-ink-mute"
              }
            >
              Video{" "}
              {overview.providers.geminiVideoConfigured
                ? `ready (${overview.providers.geminiVideoModel || "Gemini"})`
                : "needs GEMINI_API_KEY"}
            </span>
            <span className="text-ink/20">·</span>
            <span
              className={
                overview.providers.heygenConfigured
                  ? "font-semibold text-signal-dim"
                  : "text-ink-mute"
              }
            >
              Avatars {overview.providers.heygenConfigured ? "ready (HeyGen)" : "needs HEYGEN_API_KEY"}
            </span>
            <span className="text-ink/20">·</span>
            <span
              className={
                overview.providers.ffmpegConfigured
                  ? "font-semibold text-signal-dim"
                  : "text-ink-mute"
              }
            >
              Compose {overview.providers.ffmpegConfigured ? "ready (FFmpeg)" : "ffmpeg missing"}
            </span>
          </div>
        ) : null}
      </div>

      {usage ? (
        <div className="panel grid gap-4 p-4 sm:grid-cols-3">
          <div>
            <p className="label">Requests this month</p>
            <p className="font-display text-xl font-bold">
              {usage.requestsThisMonth}
              <span className="text-sm font-normal text-ink-mute">
                {" "}
                / {usage.limits.monthlyRequestLimit}
              </span>
            </p>
          </div>
          <div>
            <p className="label">Image ops</p>
            <p className="font-display text-xl font-bold">
              {usage.imagesThisMonth}
              <span className="text-sm font-normal text-ink-mute">
                {" "}
                / {usage.limits.monthlyImageLimit}
              </span>
            </p>
          </div>
          <div>
            <p className="label">Est. AI cost (not invoice)</p>
            <p className="font-display text-xl font-bold">
              ${Number(usage.estimatedCostUsdThisMonth || 0).toFixed(4)}
            </p>
          </div>
        </div>
      ) : null}

      {empty ? (
        <div className="panel p-8 text-center">
          <p className="font-display text-lg font-semibold">No creatives yet</p>
          <p className="mx-auto mt-2 max-w-md text-sm text-ink-mute">
            Start with a property photo or brief. Generated assets will appear here with real status —
            nothing is fabricated.
          </p>
          <button type="button" className="btn-signal mt-4" onClick={() => onNavigate("images")}>
            Create your first image
          </button>
        </div>
      ) : null}

      <div className="grid gap-4 lg:grid-cols-2">
        <section className="panel p-4">
          <div className="mb-2 flex items-center justify-between">
            <h3 className="font-display text-base font-semibold">Recent creatives</h3>
            <button
              type="button"
              className="text-xs font-semibold text-signal-dim"
              onClick={() => onNavigate("library")}
            >
              Open library
            </button>
          </div>
          {loading ? (
            <p className="text-sm text-ink-mute">Loading…</p>
          ) : overview?.recentAssets?.length ? (
            <ul>
              {overview.recentAssets.map((a) => (
                <AssetThumb key={a.id} asset={a} />
              ))}
            </ul>
          ) : (
            <p className="text-sm text-ink-mute">No assets saved yet.</p>
          )}
        </section>

        <section className="panel p-4">
          <h3 className="mb-2 font-display text-base font-semibold">Generation activity</h3>
          {overview?.recentJobs?.length ? (
            <ul>
              {overview.recentJobs.map((j) => (
                <JobRow key={j.id} job={j} />
              ))}
            </ul>
          ) : (
            <p className="text-sm text-ink-mute">No generation jobs yet.</p>
          )}
        </section>

        <section className="panel p-4">
          <h3 className="mb-2 font-display text-base font-semibold">Pending approvals</h3>
          {overview?.pendingApprovals?.length ? (
            <ul>
              {overview.pendingApprovals.map((a) => (
                <AssetThumb key={a.id} asset={a} />
              ))}
            </ul>
          ) : (
            <p className="text-sm text-ink-mute">Nothing waiting for approval.</p>
          )}
        </section>

        <section className="panel p-4">
          <div className="mb-2 flex items-center justify-between">
            <h3 className="font-display text-base font-semibold">AI Creators</h3>
            <button
              type="button"
              className="text-xs font-semibold text-signal-dim"
              onClick={() => onNavigate("creators")}
            >
              Manage
            </button>
          </div>
          {overview?.creators?.length ? (
            <ul className="space-y-2 text-sm">
              {overview.creators.map((c: Creator) => (
                <li key={c.id} className="flex justify-between gap-2">
                  <span className="font-medium">{c.displayName}</span>
                  <span className="text-xs text-ink-mute">{c.status}</span>
                </li>
              ))}
            </ul>
          ) : (
            <p className="text-sm text-ink-mute">
              Register an authorised presenter to generate avatar videos.
            </p>
          )}
        </section>

        <section className="panel p-4">
          <h3 className="mb-2 font-display text-base font-semibold">Recently used properties</h3>
          {properties.length ? (
            <ul className="space-y-1 text-sm">
              {properties.slice(0, 6).map((p) => (
                <li key={p.id}>
                  <Link
                    className="font-medium text-signal-dim hover:underline"
                    href={`/app/${orgId}/properties/${p.id}`}
                  >
                    {p.name}
                  </Link>
                  <span className="text-ink-mute"> · {p.location || "—"}</span>
                </li>
              ))}
            </ul>
          ) : (
            <p className="text-sm text-ink-mute">
              Add properties first —{" "}
              <Link className="font-semibold text-signal-dim" href={`/app/${orgId}/properties`}>
                open Properties
              </Link>
            </p>
          )}
        </section>

        <section className="panel p-4">
          <h3 className="mb-2 font-display text-base font-semibold">Recent campaigns</h3>
          {campaigns.length ? (
            <ul className="space-y-1 text-sm">
              {campaigns.slice(0, 6).map((c) => (
                <li key={c.id}>
                  <Link
                    className="font-medium text-signal-dim hover:underline"
                    href={`/app/${orgId}/campaigns`}
                  >
                    {c.name || c.id}
                  </Link>
                </li>
              ))}
            </ul>
          ) : (
            <p className="text-sm text-ink-mute">
              No campaigns yet —{" "}
              <Link className="font-semibold text-signal-dim" href={`/app/${orgId}/wizard`}>
                open Campaign Wizard
              </Link>
            </p>
          )}
        </section>
      </div>
    </div>
  );
}

"use client";

import Link from "next/link";
import { useParams, useRouter, useSearchParams } from "next/navigation";
import { Suspense, useEffect, useMemo, useState } from "react";
import { AlertTriangle, CheckCircle2, ExternalLink, Pause, RefreshCw, Trash2, XCircle } from "lucide-react";
import { formatMoney, goLiveChecklist, readyToGoLive, type CheckItem } from "@/lib/campaignPhase";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { AdPreview } from "@/components/creative/AdPreview";
import { CommentsInbox } from "@/components/campaign/CommentsInbox";
import { PerformancePanel } from "@/components/campaign/PerformancePanel";
import { ACCOUNT_QUALITY_URL, explainReviews } from "@/lib/metaReview";
import {
  AGE_MAX,
  AGE_MIN,
  AudienceEditor,
  audienceProblem,
  type AreaDraft,
} from "@/components/campaign/AudienceEditor";
import type { Placement } from "@/lib/creativeMedia";
import {
  ConfirmDialog,
  ErrorBanner,
  LoadingBlock,
  StatusPill,
  ToastStack,
} from "@/components/ui";

/** Shape returned by GET /campaigns/{metaCampaignId} (MetaCampaignEditService.details). */
type CampaignDetail = {
  metaCampaignId: string;
  name: string;
  status?: string | null;
  effectiveStatus?: string | null;
  live?: boolean;
  demo?: boolean;
  warning?: string;
  geo?: string | null;
  createdAt?: string;
  placements?: string;
  instagram?: string | null;
  /** Facebook Page the ad runs from (for the preview). */
  pageName?: string | null;
  adsManagerUrl?: string | null;
  landingPageUrl?: string | null;
  startTime?: string | null;
  endTime?: string | null;
  budget?: { type: "daily" | "lifetime"; amount?: number | null; currency?: string | null };
  /** False once the ad set has started (Meta then refuses a new start time). */
  startEditable?: boolean;
  audience?: {
    locations: { latitude: number; longitude: number; radius: number }[];
    countries: string[];
    ageMin: number;
    ageMax: number;
    housing: boolean;
    ageLocked: boolean;
  };
  ad?: {
    status?: string | null;
    effectiveStatus?: string | null;
    review?: string[];
    previewUrl?: string | null;
  };
  creative?: {
    kind?: "image" | "video";
    primaryText?: string | null;
    headline?: string | null;
    description?: string | null;
    callToAction?: string | null;
    landingPageUrl?: string | null;
    imageUrl?: string | null;
  };
};

const HEADLINE_MAX = 40;
const DESCRIPTION_MAX = 30;

const CTAS: { id: string; label: string }[] = [
  { id: "SIGN_UP", label: "Sign up" },
  { id: "LEARN_MORE", label: "Learn more" },
  { id: "GET_QUOTE", label: "Get quote" },
  { id: "CONTACT_US", label: "Contact us" },
  { id: "APPLY_NOW", label: "Apply now" },
  { id: "GET_OFFER", label: "Get offer" },
  { id: "SUBSCRIBE", label: "Subscribe" },
];

/** Plain-language reading of Meta's effective_status for the ad. */
function reviewState(s?: string | null): { label: string; tone: "success" | "warn" | "danger" | "info" | "neutral"; hint: string } {
  switch ((s || "").toUpperCase()) {
    case "ACTIVE":
      return { label: "Approved · running", tone: "success", hint: "Meta approved the ad and it is delivering." };
    case "PAUSED":
    case "CAMPAIGN_PAUSED":
    case "ADSET_PAUSED":
      return { label: "Paused", tone: "neutral", hint: "Nothing is spending. Activate when you are ready." };
    case "PENDING_REVIEW":
    case "IN_PROCESS":
      return { label: "In Meta review", tone: "info", hint: "Meta usually reviews ads within 24 hours." };
    case "PREAPPROVED":
      return { label: "Pre-approved", tone: "info", hint: "Meta pre-approved the ad; it runs once active." };
    case "DISAPPROVED":
      return { label: "Rejected by Meta", tone: "danger", hint: "Fix the reasons below and save — Meta reviews the edit." };
    case "WITH_ISSUES":
      return { label: "Has issues", tone: "warn", hint: "Meta flagged a problem. See the reasons below." };
    case "PENDING_BILLING_INFO":
      return { label: "Billing needed", tone: "warn", hint: "Add a payment method to the ad account in Meta." };
    case "":
      return { label: "Unknown", tone: "neutral", hint: "" };
    default:
      return { label: s!.replace(/_/g, " ").toLowerCase(), tone: "neutral", hint: "" };
  }
}

function toLocalInput(iso?: string | null): string {
  if (!iso) return "";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return "";
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function areasFrom(d: CampaignDetail): AreaDraft[] {
  return (d.audience?.locations || []).map((l) => ({
    latitude: l.latitude,
    longitude: l.longitude,
    radius: String(l.radius),
  }));
}

function fmtDate(iso?: string | null): string {
  if (!iso) return "—";
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? "—" : d.toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" });
}

export default function CampaignDetailPage() {
  return (
    <Suspense fallback={<LoadingBlock />}>
      <CampaignDetail />
    </Suspense>
  );
}

function CampaignDetail() {
  const { orgId, metaCampaignId } = useParams<{ orgId: string; metaCampaignId: string }>();
  const search = useSearchParams();
  const justPublished = search.get("published") === "1";
  const { token } = useAuth();
  const [item, setItem] = useState<CampaignDetail | null>(null);
  const [error, setError] = useState("");
  const [loadError, setLoadError] = useState("");
  const [busy, setBusy] = useState(false);
  const [refreshing, setRefreshing] = useState(false);
  const [confirmActivate, setConfirmActivate] = useState(false);
  const [confirmPause, setConfirmPause] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const router = useRouter();
  const [placement, setPlacement] = useState<Placement>("feed_1_1");
  const [toasts, setToasts] = useState<Array<{ id: string; message: string; tone?: "ok" | "error" | "info" }>>([]);

  const [areas, setAreas] = useState<AreaDraft[]>([]);
  const [ageMin, setAgeMin] = useState(String(AGE_MIN));
  const [ageMax, setAgeMax] = useState(String(AGE_MAX));

  const [form, setForm] = useState({
    name: "",
    budgetAmount: "",
    startTime: "",
    endTime: "",
    primaryText: "",
    headline: "",
    description: "",
    callToAction: "SIGN_UP",
    landingPageUrl: "",
  });

  function toast(message: string, tone: "ok" | "error" | "info" = "ok") {
    const id = String(Date.now());
    setToasts((t) => [...t, { id, message, tone }]);
    setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), 5000);
  }

  function fill(d: CampaignDetail) {
    setItem(d);
    setForm({
      name: d.name || "",
      budgetAmount: d.budget?.amount != null ? String(d.budget.amount) : "",
      startTime: toLocalInput(d.startTime),
      endTime: toLocalInput(d.endTime),
      primaryText: d.creative?.primaryText || "",
      headline: d.creative?.headline || "",
      description: d.creative?.description || "",
      callToAction: (d.creative?.callToAction || "SIGN_UP").toUpperCase(),
      landingPageUrl: d.creative?.landingPageUrl || d.landingPageUrl || "",
    });
    setAreas(areasFrom(d));
    setAgeMin(String(d.audience?.ageMin ?? AGE_MIN));
    setAgeMax(String(d.audience?.ageMax ?? AGE_MAX));
  }

  async function load(quiet = false) {
    if (!token) return;
    if (quiet) setRefreshing(true);
    try {
      const r = await api<{ item: CampaignDetail }>(
        `/api/v1/orgs/${orgId}/campaigns/${encodeURIComponent(metaCampaignId)}`,
        { token, timeoutMs: 60000 },
      );
      fill(r.item);
      setLoadError("");
    } catch (e) {
      setLoadError(e instanceof ApiError ? e.message : "Could not load this campaign");
    } finally {
      setRefreshing(false);
    }
  }

  useEffect(() => {
    void load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, metaCampaignId, token]);

  /** Only fields that differ from what Meta has are sent (so an unchanged ad is not re-reviewed). */
  const changes = useMemo(() => {
    if (!item) return {} as Record<string, unknown>;
    const c: Record<string, unknown> = {};
    const orig = {
      name: item.name || "",
      budgetAmount: item.budget?.amount != null ? String(item.budget.amount) : "",
      startTime: toLocalInput(item.startTime),
      endTime: toLocalInput(item.endTime),
      primaryText: item.creative?.primaryText || "",
      headline: item.creative?.headline || "",
      description: item.creative?.description || "",
      callToAction: (item.creative?.callToAction || "SIGN_UP").toUpperCase(),
      landingPageUrl: item.creative?.landingPageUrl || item.landingPageUrl || "",
    };
    (Object.keys(form) as Array<keyof typeof form>).forEach((k) => {
      if (form[k].trim() !== orig[k].trim()) {
        c[k] =
          k === "endTime" || k === "startTime"
            ? form[k]
              ? new Date(form[k]).toISOString()
              : undefined
            : form[k].trim();
      }
    });
    if (item.audience) {
      const now = areas.map((a) => [a.latitude, a.longitude, Number(a.radius)]);
      const before = areasFrom(item).map((a) => [a.latitude, a.longitude, Number(a.radius)]);
      if (JSON.stringify(now) !== JSON.stringify(before)) {
        c.locations = areas.map((a) => ({ latitude: a.latitude, longitude: a.longitude, radius: Number(a.radius) }));
      }
      if (!item.audience.ageLocked) {
        if (Number(ageMin) !== item.audience.ageMin) c.ageMin = Number(ageMin);
        if (Number(ageMax) !== item.audience.ageMax) c.ageMax = Number(ageMax);
      }
    }
    Object.keys(c).forEach((k) => c[k] === undefined && delete c[k]);
    return c;
  }, [form, item, areas, ageMin, ageMax]);

  const copyChanged = ["primaryText", "headline", "description", "callToAction", "landingPageUrl", "locations", "ageMin", "ageMax"].some(
    (k) => k in changes,
  );
  const hasChanges = Object.keys(changes).length > 0;
  const formProblem =
    !form.name.trim()
      ? "Campaign name is required"
      : !form.primaryText.trim()
        ? "Ad text is required"
        : !form.headline.trim()
          ? "Headline is required"
          : form.headline.length > HEADLINE_MAX
            ? `Headline must be ${HEADLINE_MAX} characters or fewer`
            : form.description.length > DESCRIPTION_MAX
              ? `Description must be ${DESCRIPTION_MAX} characters or fewer`
              : form.budgetAmount && !(Number(form.budgetAmount) >= 1)
                ? "Budget must be at least 1"
                : form.landingPageUrl && !/^https?:\/\//.test(form.landingPageUrl)
                  ? "Website link must start with https://"
                  : form.startTime && form.endTime && new Date(form.startTime) >= new Date(form.endTime)
                    ? "End date must be after the start date"
                    : audienceProblem(areas, ageMin, ageMax);

  async function save(e: React.FormEvent) {
    e.preventDefault();
    if (!token || !hasChanges || formProblem) return;
    setBusy(true);
    setError("");
    try {
      const r = await api<{ message: string; item: CampaignDetail }>(
        `/api/v1/orgs/${orgId}/campaigns/${encodeURIComponent(metaCampaignId)}`,
        { method: "PUT", token, body: changes, timeoutMs: 90000 },
      );
      fill(r.item);
      toast(r.message || "Saved");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not save changes");
    } finally {
      setBusy(false);
    }
  }

  async function setStatus(status: "ACTIVE" | "PAUSED") {
    if (!token) return;
    setBusy(true);
    setError("");
    try {
      await api(`/api/v1/orgs/${orgId}/meta/campaigns/${encodeURIComponent(metaCampaignId)}/status`, {
        method: "POST",
        token,
        body: { status, confirmActivate: status === "ACTIVE" },
      });
      toast(status === "ACTIVE" ? "Campaign activated on Meta" : "Ad paused. Nothing is spending now.");
      setConfirmActivate(false);
      setConfirmPause(false);
      await load(true);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Status update failed");
    } finally {
      setBusy(false);
    }
  }

  // "Edit ad" from the campaign list opens #edit-ad: scroll there once the form has loaded.
  const loaded = Boolean(item);
  useEffect(() => {
    if (loaded && window.location.hash === "#edit-ad") {
      document.getElementById("edit-ad")?.scrollIntoView({ behavior: "smooth", block: "start" });
    }
  }, [loaded]);

  /** Deletes on Meta (Facebook and Instagram) and in LeadOrbit. Leads already received stay. */
  async function deleteCampaign() {
    if (!token) return;
    setBusy(true);
    setError("");
    try {
      await api(`/api/v1/orgs/${orgId}/campaigns/${encodeURIComponent(metaCampaignId)}`, { method: "DELETE", token });
      router.push(`/app/${orgId}/campaigns?deleted=1`);
    } catch (err) {
      setConfirmDelete(false);
      setError(
        err instanceof ApiError && err.status === 403
          ? "Only an owner or admin can delete campaigns."
          : err instanceof ApiError
            ? err.message
            : "Couldn't delete the campaign. Try again.",
      );
      setBusy(false);
    }
  }

  if (!item) {
    return loadError ? (
      <div className="space-y-4">
        <Link href={`/app/${orgId}/campaigns`} className="text-sm font-semibold text-electric">
          ← All campaigns
        </Link>
        <ErrorBanner message={loadError} />
      </div>
    ) : (
      <LoadingBlock label="Loading campaign from Meta…" />
    );
  }

  const review = reviewState(item.ad?.effectiveStatus || (item.demo ? "PAUSED" : null));
  const active = (item.status || "").toUpperCase() === "ACTIVE";
  const currency = item.budget?.currency || "INR";
  const ctaLabel = CTAS.find((c) => c.id === form.callToAction)?.label || "Sign up";
  const budgetLabel = `${formatMoney(item.budget?.amount, currency)}${item.budget?.type === "lifetime" ? " total" : "/day"}`;
  const checklist: CheckItem[] = goLiveChecklist({
    hasText: Boolean(item.creative?.primaryText?.trim() && item.creative?.headline?.trim()),
    hasMedia: Boolean(item.creative?.imageUrl) || item.creative?.kind === "video",
    areaCount: item.audience?.locations.length ?? 0,
    countries: item.audience?.countries.length ?? (item.geo ? 1 : 0),
    radiusKm: item.audience?.locations[0]?.radius,
    budgetAmount: item.budget?.amount,
    budgetLabel,
    startTime: item.startTime,
    endTime: item.endTime,
    placements: item.placements,
    instagram: item.instagram,
    reviewState: item.ad?.effectiveStatus,
    reviewMessages: item.ad?.review?.length ?? 0,
    unsavedChanges: hasChanges,
  });
  const ready = readyToGoLive(checklist);
  const goLiveSummary = `Spends up to ${budgetLabel} on ${item.placements || "Facebook"}${
    item.endTime ? ` until ${fmtDate(item.endTime)}` : " until you pause it"
  }. Meta reviews the ad first (usually within 24 hours); delivery starts after approval. You can pause any time.`;
  const field = (k: keyof typeof form) => ({
    value: form[k],
    onChange: (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement>) =>
      setForm((f) => ({ ...f, [k]: e.target.value })),
  });

  return (
    <div className="space-y-5">
      <div>
        <Link href={`/app/${orgId}/campaigns`} className="text-sm font-semibold text-electric">
          ← All campaigns
        </Link>
        <div className="mt-2 flex flex-wrap items-start justify-between gap-3">
          <div className="min-w-0">
            <h1 className="break-words text-2xl font-semibold tracking-tight text-ink sm:text-3xl">{item.name}</h1>
            <p className="mt-1 text-sm text-slate-mute">
              Meta campaign <span className="font-mono">{item.metaCampaignId}</span>
              {item.createdAt ? ` · published ${fmtDate(item.createdAt)}` : ""}
            </p>
          </div>
          <div className="flex flex-wrap gap-2">
            <button type="button" className="btn-ghost" onClick={() => void load(true)} disabled={refreshing}>
              <RefreshCw size={14} className={refreshing ? "animate-spin" : ""} /> Refresh
            </button>
            {item.adsManagerUrl ? (
              <a className="btn-ghost" href={item.adsManagerUrl} target="_blank" rel="noreferrer">
                <ExternalLink size={14} /> Ads Manager
              </a>
            ) : null}
            {!item.demo ? (
              active ? (
                <button type="button" className="btn-ghost border-danger/40 text-danger" disabled={busy} onClick={() => setConfirmPause(true)}>
                  <Pause size={14} /> Pause ad
                </button>
              ) : (
                <button
                  type="button"
                  className="btn-signal"
                  disabled={busy || !ready}
                  title={ready ? "" : "Fix the items in “Before you go live” first"}
                  onClick={() => setConfirmActivate(true)}
                >
                  Go live
                </button>
              )
            ) : null}
            <button type="button" className="btn-ghost text-danger" disabled={busy} onClick={() => setConfirmDelete(true)}>
              <Trash2 size={14} /> Delete
            </button>
          </div>
        </div>
      </div>

      {justPublished ? (
        <div className="rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-950">
          <p className="font-semibold">
            {item.demo ? "Saved in demo mode — no live ads" : "Published to Meta — paused, nothing is spending"}
          </p>
          <p className="mt-1">
            {item.demo
              ? "Connect a real Meta account to publish for real. You can still try editing below."
              : "Check the ad below, edit anything you like, then press Go live. Meta reviews new ads, usually within 24 hours."}
          </p>
        </div>
      ) : null}
      {error ? <ErrorBanner message={error} /> : null}
      {item.warning ? (
        <div className="rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-950">{item.warning}</div>
      ) : null}
      {item.demo && !justPublished ? (
        <div className="rounded-xl border border-slate-line bg-electric-mist px-4 py-3 text-sm text-slate-mute">
          Demo campaign — edits are saved in LeadOrbit only; nothing is sent to Meta.
        </div>
      ) : null}

      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <div className="kpi-card">
          <p className="label">Campaign</p>
          <StatusPill tone={active ? "success" : "neutral"}>{active ? "Active" : "Paused"}</StatusPill>
        </div>
        <div className="kpi-card">
          <p className="label">Meta review</p>
          <StatusPill tone={review.tone}>{review.label}</StatusPill>
          {review.hint ? <p className="mt-1.5 text-xs text-slate-mute">{review.hint}</p> : null}
        </div>
        <div className="kpi-card">
          <p className="label">Budget</p>
          <p className="text-lg font-semibold text-ink">
            {item.budget?.amount != null ? `${currency} ${item.budget.amount.toLocaleString()}` : "—"}
          </p>
          <p className="text-xs text-slate-mute">{item.budget?.type === "lifetime" ? "total (lifetime)" : "per day"}</p>
        </div>
        <div className="kpi-card">
          <p className="label">Runs on</p>
          <p className="text-sm font-semibold text-ink">{item.placements || (item.demo ? "Demo" : "—")}</p>
          {item.instagram ? <p className="text-xs text-slate-mute">Instagram @{item.instagram.replace(/^@/, "")}</p> : null}
        </div>
      </div>

      {item.ad?.review && item.ad.review.length > 0 ? (
        <div className="space-y-2 rounded-xl border border-danger/30 bg-danger-soft px-4 py-3 text-sm text-danger">
          <p className="font-semibold">Why Meta stopped this ad, and how to fix it</p>
          <ul className="space-y-2">
            {explainReviews(item.ad.review).map((r) => (
              <li key={r.title} className="rounded-lg bg-white/70 p-3 text-ink">
                <p className="font-semibold">{r.title}</p>
                <p className="mt-0.5 text-slate-mute">{r.plain}</p>
                <p className="mt-1">
                  <span className="font-semibold">Fix: </span>
                  {r.fix}
                </p>
                <div className="mt-2 flex flex-wrap gap-2">
                  {r.area === "text" ? (
                    <a href="#edit-ad" className="btn-ghost inline-flex">
                      Edit the ad text below
                    </a>
                  ) : r.area === "image" ? (
                    <Link href={`/app/${orgId}/wizard?new=1`} className="btn-ghost inline-flex">
                      Make a new ad with your own photo
                    </Link>
                  ) : r.area === "landing" && item.landingPageUrl ? (
                    <a href={item.landingPageUrl} target="_blank" rel="noopener noreferrer" className="btn-ghost inline-flex">
                      Open my lead page
                    </a>
                  ) : (
                    <a href={ACCOUNT_QUALITY_URL} target="_blank" rel="noopener noreferrer" className="btn-ghost inline-flex">
                      Ask Meta for another review
                    </a>
                  )}
                  {r.appealToo ? (
                    <a href={ACCOUNT_QUALITY_URL} target="_blank" rel="noopener noreferrer" className="btn-ghost inline-flex">
                      Ask Meta for another review
                    </a>
                  ) : null}
                </div>
                <p className="mt-2 text-xs text-slate-mute">Meta says: {r.raw}</p>
              </li>
            ))}
          </ul>
        </div>
      ) : null}

      {token ? (
        <PerformancePanel
          orgId={orgId}
          token={token}
          metaCampaignId={metaCampaignId}
          active={active}
          rejected={item.ad?.effectiveStatus === "DISAPPROVED"}
          onPause={item.demo ? undefined : () => setConfirmPause(true)}
          refreshKey={active ? 1 : 0}
          onChanged={() => void load(true)}
        />
      ) : null}

      {!active && !item.demo ? (
        <section className="panel p-4 sm:p-5" aria-labelledby="golive-title">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <h2 id="golive-title" className="section-title">
                Before you go live
              </h2>
              <p className="muted mt-0.5">
                The ad is on Meta but paused — nothing is spending. Check these, edit below if needed, then go live.
              </p>
            </div>
            <button
              type="button"
              className="btn-signal"
              disabled={busy || !ready}
              onClick={() => setConfirmActivate(true)}
            >
              {ready ? "Go live" : "Fix items to go live"}
            </button>
          </div>
          <ul className="mt-4 grid gap-2 sm:grid-cols-2 xl:grid-cols-3">
            {checklist.map((c) => (
              <li
                key={c.id}
                className={
                  "flex gap-2.5 rounded-lg border px-3 py-2.5 text-sm " +
                  (c.status === "bad"
                    ? "border-danger/30 bg-danger-soft"
                    : c.status === "warn"
                      ? "border-amber-300 bg-amber-50"
                      : "border-slate-line bg-white")
                }
              >
                {c.status === "ok" ? (
                  <CheckCircle2 size={18} className="mt-0.5 shrink-0 text-emerald-600" aria-label="OK" />
                ) : c.status === "warn" ? (
                  <AlertTriangle size={18} className="mt-0.5 shrink-0 text-amber-600" aria-label="Check" />
                ) : (
                  <XCircle size={18} className="mt-0.5 shrink-0 text-danger" aria-label="Needs fixing" />
                )}
                <span className="min-w-0">
                  <span className="block font-semibold text-ink">{c.label}</span>
                  <span className="block text-slate-mute">{c.detail}</span>
                </span>
              </li>
            ))}
          </ul>
        </section>
      ) : null}

      <div className="grid items-start gap-5 xl:grid-cols-[minmax(0,1fr)_minmax(300px,400px)]">
        <form id="edit-ad" onSubmit={save} className="panel min-w-0 scroll-mt-24 space-y-5 p-4 sm:p-5">
          <div>
            <h2 className="section-title">Edit ad</h2>
            <p className="muted mt-0.5">
              Changes are saved to Meta. Editing the ad text, headline, button or link sends the ad back to Meta
              review.
            </p>
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div className="col-span-2">
              <label className="label" htmlFor="c-name">Campaign name</label>
              <input id="c-name" className="field" maxLength={200} {...field("name")} />
            </div>
            <div className="col-span-2 sm:col-span-1">
              <label className="label" htmlFor="c-budget">
                Budget ({currency}, {item.budget?.type === "lifetime" ? "total" : "per day"})
              </label>
              <input id="c-budget" className="field" type="number" inputMode="decimal" min={1} step="1" {...field("budgetAmount")} />
            </div>
            <div className="col-span-2 sm:col-span-1">
              <label className="label" htmlFor="c-start">Start date</label>
              <input
                id="c-start"
                className="field"
                type="datetime-local"
                disabled={item.demo || item.startEditable === false}
                {...field("startTime")}
              />
              {item.startEditable === false ? (
                <p className="mt-1 text-xs text-slate-mute">Already started — Meta doesn&apos;t allow a new start date.</p>
              ) : null}
            </div>
            <div className="col-span-2 sm:col-span-1">
              <label className="label" htmlFor="c-end">
                End date {item.budget?.type === "lifetime" ? "" : <span className="font-normal normal-case tracking-normal">optional</span>}
              </label>
              <input id="c-end" className="field" type="datetime-local" {...field("endTime")} />
            </div>
          </div>

          <div className="border-t border-slate-line pt-4">
            <AudienceEditor
              areas={areas}
              onAreasChange={setAreas}
              ageMin={ageMin}
              ageMax={ageMax}
              onAgeChange={(min, max) => {
                setAgeMin(min);
                setAgeMax(max);
              }}
              countries={item.audience?.countries || []}
              ageLocked={item.audience?.ageLocked ?? true}
              disabledReason={
                item.demo
                  ? "Demo campaign — audience and age can only be changed on a real Meta campaign."
                  : !item.audience
                    ? "Meta's audience couldn't be read right now — press Refresh to try again."
                    : undefined
              }
            />
          </div>

          <div className="space-y-3 border-t border-slate-line pt-4">
            <div>
              <label className="label" htmlFor="c-text">Ad text</label>
              <textarea id="c-text" className="field min-h-28" maxLength={2200} {...field("primaryText")} />
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div className="col-span-2 sm:col-span-1">
                <label className="label" htmlFor="c-head">
                  Headline <span className="font-normal normal-case tracking-normal">{form.headline.length}/{HEADLINE_MAX}</span>
                </label>
                <input id="c-head" className="field" maxLength={HEADLINE_MAX} {...field("headline")} />
              </div>
              <div className="col-span-2 sm:col-span-1">
                <label className="label" htmlFor="c-desc">
                  Description <span className="font-normal normal-case tracking-normal">optional · {form.description.length}/{DESCRIPTION_MAX}</span>
                </label>
                <input id="c-desc" className="field" maxLength={DESCRIPTION_MAX} {...field("description")} />
              </div>
              <div className="col-span-2 sm:col-span-1">
                <label className="label" htmlFor="c-cta">Button</label>
                <select id="c-cta" className="field" {...field("callToAction")}>
                  {CTAS.map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.label}
                    </option>
                  ))}
                </select>
              </div>
              <div className="col-span-2 sm:col-span-1">
                <label className="label" htmlFor="c-link">Website link</label>
                <input id="c-link" className="field" type="url" {...field("landingPageUrl")} />
              </div>
            </div>
            <p className="text-xs text-slate-mute">
              The photo or video stays the same. To change it, create a new campaign in the Campaign Wizard.
            </p>
          </div>

          <div className="flex flex-col-reverse gap-2 border-t border-slate-line pt-4 sm:flex-row sm:items-center sm:justify-between">
            <p className="text-xs text-slate-mute">
              {formProblem
                ? formProblem
                : !hasChanges
                  ? "No changes yet."
                  : copyChanged && !item.demo
                    ? "Saving may send the ad back to Meta review."
                    : "Ready to save."}
            </p>
            <div className="flex gap-2">
              <button type="button" className="btn-ghost flex-1 sm:flex-none" disabled={busy || !hasChanges} onClick={() => fill(item)}>
                Reset
              </button>
              <button type="submit" className="btn-signal flex-1 sm:flex-none" disabled={busy || !hasChanges || Boolean(formProblem)}>
                {busy ? "Saving…" : item.demo ? "Save" : "Save to Meta"}
              </button>
            </div>
          </div>
        </form>

        <aside className="min-w-0 space-y-3 xl:sticky xl:top-20">
          <AdPreview
            pageName={item.pageName || "Your Page"}
            primaryText={form.primaryText}
            headline={form.headline}
            callToAction={ctaLabel}
            media={item.creative?.imageUrl ? { kind: "image", url: item.creative.imageUrl } : null}
            placement={placement}
            onPlacementChange={setPlacement}
            emptyTitle={item.creative?.kind === "video" ? "Your video" : "Your photo"}
            emptyHint="Same media as published"
          />
          <div className="panel space-y-1.5 p-4 text-sm">
            {item.ad?.previewUrl ? (
              <a className="flex items-center gap-1.5 font-semibold text-electric" href={item.ad.previewUrl} target="_blank" rel="noreferrer">
                <ExternalLink size={14} /> See the real ad preview on Meta
              </a>
            ) : null}
            {item.landingPageUrl ? (
              <a className="flex items-center gap-1.5 font-semibold text-electric" href={item.landingPageUrl} target="_blank" rel="noreferrer">
                <ExternalLink size={14} /> Open landing page
              </a>
            ) : null}
            <Link className="block font-semibold text-electric" href={`/app/${orgId}/leads`}>
              Lead inbox →
            </Link>
            <p className="pt-1 text-xs text-slate-mute">
              Starts {fmtDate(item.startTime)} · ends {item.endTime ? fmtDate(item.endTime) : "when you stop it"}
            </p>
          </div>
        </aside>
      </div>

      {!item.demo && token ? (
        <section className="panel space-y-3 p-4 sm:p-5" aria-labelledby="comments-title">
          <div>
            <h2 id="comments-title" className="section-title">
              Comments on this ad
            </h2>
            <p className="muted mt-0.5">Answer here instead of opening Facebook. Each comment has a ready reply.</p>
          </div>
          <CommentsInbox orgId={orgId} token={token} campaignId={metaCampaignId} compact />
        </section>
      ) : null}

      <ConfirmDialog
        open={confirmActivate}
        title="Go live on Meta?"
        body={goLiveSummary}
        confirmLabel="Go live"
        busy={busy}
        onCancel={() => setConfirmActivate(false)}
        onConfirm={() => void setStatus("ACTIVE")}
      />
      <ConfirmDialog
        open={confirmPause}
        title="Pause this ad?"
        body="It stops showing on Facebook and Instagram within a few minutes, and stops spending money. Leads you already got stay in LeadOrbit. You can turn it back on any time."
        confirmLabel="Pause ad"
        danger
        busy={busy}
        onCancel={() => setConfirmPause(false)}
        onConfirm={() => void setStatus("PAUSED")}
      />
      <ConfirmDialog
        open={confirmDelete}
        title="Delete this campaign?"
        body={
          item.demo
            ? "It is removed from LeadOrbit. Leads you already got stay in your lead list."
            : "It is deleted from Facebook and Instagram (Meta Ads Manager) and from LeadOrbit. This can't be undone. Leads you already got stay in your lead list. To stop it for now instead, use Pause."
        }
        confirmLabel="Delete campaign"
        danger
        busy={busy}
        onCancel={() => setConfirmDelete(false)}
        onConfirm={() => void deleteCampaign()}
      />
      <ToastStack items={toasts} onDismiss={(id) => setToasts((t) => t.filter((x) => x.id !== id))} />
    </div>
  );
}

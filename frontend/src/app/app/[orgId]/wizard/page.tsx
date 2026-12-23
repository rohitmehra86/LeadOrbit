"use client";

import { Fragment, Suspense, type ReactNode, useCallback, useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import { useParams, usePathname, useRouter, useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner, LoadingBlock } from "@/components/ui";
import { DraftsHome } from "@/components/CampaignDrafts";
import { adopt, initialNav, onUrl, wizardView } from "@/lib/wizardNav";
import { AdPreview, type PreviewMedia } from "@/components/creative/AdPreview";
import { CreativeUploader } from "@/components/creative/CreativeUploader";
import { AdImageMaker } from "@/components/creative/AdImageMaker";
import { ReelMaker } from "@/components/creative/ReelMaker";
import { VideoPlacementChoice } from "@/components/creative/VideoPlacementChoice";
import { AdRulesPanel } from "@/components/creative/AdRulesPanel";
import { checkAd, hasBlocking, type RuleHit } from "@/lib/adRules";
import { LeadDestinationChoice } from "@/components/campaign/LeadDestinationChoice";
import { WizardAdCopyEditor } from "@/components/campaign/WizardAdCopyEditor";
import { WizardAudienceFields } from "@/components/campaign/WizardAudienceFields";
import {
  audienceDemographicsLine,
  normalizeAudienceDemographics,
} from "@/lib/audienceTargeting";
import { normalizeWhatsApp } from "@/lib/whatsapp";
import { blockingReelsIssues, reelsIssues } from "@/lib/metaReels";
import { StudioAssetPicker } from "@/components/studio/StudioAssetPicker";
import {
  type CreativeChoice,
  type CreativeMode,
  defaultCreativeChoice,
  formatDuration,
  parseCreativeChoice,
  resolveMediaUrl,
  suggestPlacement,
} from "@/lib/creativeMedia";
import {
  applyStudioHandoffToChoice,
  clearStudioHandoff,
  launchCreativePayload,
  readStudioHandoff,
} from "@/lib/studioWizard";
import { AudienceMapEditor } from "@/components/audience/AudienceMapEditor";
import {
  AudienceFeatureCollection,
  AudienceRegion,
  createRadiusRegion,
  defaultCityRegions,
  displayRadius,
  fcFromRegions,
  regionsFromFc,
} from "@/lib/audienceRegions";
import type { Property } from "@/lib/types";
import {
  AREA_UNITS,
  AreaUnit,
  BUYERS,
  COPY_TONES,
  buyersOf,
  normalizeTone,
  toneForVariant,
  FEATURES_BY_TYPE,
  SIZE_OPTIONS,
  STATUSES_PLOT,
  VILLA_BHKS,
  convertArea,
  defaultSizes,
  defaultStatus,
  describeProperty,
  isBriefReady,
  GOALS,
  HOURS,
  PROPERTY_TYPES,
  STATUSES,
  WIZARD_STEPS,
  WizardBrief,
  buildPack,
  clearCopyEdits,
  defaultBrief,
  formatDisplayRange,
  patchCopyEdit,
  resolveVariantCopy,
  scheduleCheck,
  storageKey,
  suggestObjective,
} from "@/lib/campaignWizard";

/** Field name in caps, then a required star and an optional note in normal case. */
function FieldLabel({
  htmlFor,
  text,
  note,
  required,
}: {
  htmlFor?: string;
  text: string;
  note?: string;
  required?: boolean;
}) {
  const body = (
    <>
      {text}
      {required ? (
        <span className="text-danger" aria-hidden="true">
          {" "}
          *
        </span>
      ) : null}
      {note ? <span className="ml-1.5 font-normal normal-case tracking-normal">{note}</span> : null}
    </>
  );
  return htmlFor ? (
    <label className="label" htmlFor={htmlFor}>
      {body}
    </label>
  ) : (
    <p className="label">{body}</p>
  );
}

function NumField({
  id,
  label,
  value,
  onChange,
  required,
  placeholder,
}: {
  id: string;
  label: string;
  value: string;
  onChange: (v: string) => void;
  required?: boolean;
  placeholder?: string;
}) {
  return (
    <div>
      <FieldLabel htmlFor={id} text={label} required={required} />
      <input
        id={id}
        type="number"
        min={0}
        className="field"
        value={value}
        placeholder={placeholder}
        aria-required={required || undefined}
        onChange={(e) => onChange(e.target.value)}
      />
    </div>
  );
}
import clsx from "clsx";

type Phase = "questions" | "review" | "done";

function Chip({
  label,
  on,
  onClick,
  disabled,
}: {
  label: string;
  on: boolean;
  onClick: () => void;
  disabled?: boolean;
}) {
  return (
    <button
      type="button"
      aria-pressed={on}
      onClick={onClick}
      disabled={disabled}
      className={clsx(
        "h-[42px] rounded-full border px-4 text-sm font-semibold transition disabled:cursor-not-allowed disabled:opacity-40",
        on
          ? "border-signal-dim bg-signal-dim text-white"
          : "border-ink/20 bg-white text-ink hover:border-signal/50",
      )}
    >
      {label}
    </button>
  );
}

function StepPill({
  n,
  label,
  active,
  done,
}: {
  n: number;
  label: string;
  active: boolean;
  done: boolean;
}) {
  return (
    <div
      className={clsx(
        "flex items-center gap-2 rounded-full border px-3 py-2",
        active
          ? "border-signal-dim bg-white shadow-sm ring-2 ring-signal-dim/20"
          : done
            ? "border-signal-dim/40 bg-white"
            : "border-ink/15 bg-mist/80",
      )}
    >
      <span
        className={clsx(
          "inline-flex h-[24px] w-[24px] items-center justify-center rounded-full text-[12px] font-extrabold",
          active || done ? "bg-signal-dim text-white" : "bg-white text-ink-mute",
        )}
      >
        {done ? "✓" : n}
      </span>
      <span className={clsx("hidden text-[13px] font-bold sm:inline", !active && !done && "text-ink-mute")}>
        {label}
      </span>
    </div>
  );
}

const CREATIVE_OPTIONS: { mode: CreativeMode; title: string; body: string; available: boolean }[] = [
  {
    mode: "template",
    title: "Upload project photo or video",
    body: "Recommended. We turn your photo into a ready ad with your text, or your video into a Reel.",
    available: true,
  },
  {
    mode: "upload",
    title: "Upload a ready ad or video",
    body: "Already have a finished ad image or a video? Use it as it is.",
    available: true,
  },
  {
    mode: "ai",
    title: "Create with AI",
    body: "Image concepts from your project details, in one click.",
    available: false,
  },
];

const OBJECTIVE_GOALS = GOALS.filter(
  (g) =>
    ![
      "Get leads",
      "Site visits",
      "Launch awareness",
      "Clear inventory",
    ].includes(g),
);

/**
 * missing: not connected · incomplete: connected but Ad Account / Page / Pixel not picked ·
 * unreadable: stored token can't be decrypted · error: the status check itself failed.
 */
type MetaReady = "unknown" | "ready" | "missing" | "incomplete" | "unreadable" | "error";

/** One titled group of related fields on step 1. */
function FormBlock({
  letter,
  title,
  hint,
  children,
}: {
  letter: string;
  title: string;
  hint?: string;
  children: ReactNode;
}) {
  return (
    <section className="space-y-4 rounded-2xl border border-ink/15 bg-mist/40 p-4 shadow-sm md:p-5" aria-label={title}>
      <header className="flex items-start gap-3 border-b border-ink/10 pb-3">
        <span
          aria-hidden="true"
          className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-signal-dim text-sm font-extrabold text-white"
        >
          {letter}
        </span>
        <div>
          <h2 className="font-display text-lg font-bold leading-tight">{title}</h2>
          {hint ? <p className="mt-0.5 text-sm text-ink-mute">{hint}</p> : null}
        </div>
      </header>
      {children}
    </section>
  );
}

type LaunchProblem = {
  message: string;
  fix:
    | "audience"
    | "schedule"
    | "budget"
    | "creative"
    | "meta"
    | "whatsapp"
    | "whatsapp_business"
    | "lead_terms"
    | "instant_form"
    | "ad_rules"
    | "none";
  technical: string;
};

const FIX_ACTIONS: Record<string, { label: string; step: number }> = {
  audience: { label: "Fix audience & location", step: 3 },
  schedule: { label: "Fix dates & times", step: 4 },
  budget: { label: "Fix budget", step: 4 },
  creative: { label: "Change photo or video", step: 5 },
  whatsapp: { label: "Change where leads go", step: 4 },
  instant_form: { label: "Change where leads go", step: 4 },
  ad_rules: { label: "Fix the ad wording", step: 1 },
};

const LEAD_TERMS_URL = "https://www.facebook.com/ads/leadgen/tos";

function LaunchProblemBanner({
  problem,
  orgId,
  onFix,
  onSwitch,
  onDismiss,
}: {
  problem: LaunchProblem;
  orgId: string;
  onFix: (step: number) => void;
  /** Publish another way: Instant form or the lead form page (both keep the WhatsApp button). */
  onSwitch: (d: "instant_form" | "website") => void;
  onDismiss: () => void;
}) {
  const action = FIX_ACTIONS[problem.fix];
  return (
    <div role="alert" className="rounded-xl border border-red-300 bg-red-50 px-4 py-3 text-sm text-red-950">
      <p className="font-semibold">Couldn&apos;t publish yet</p>
      <p className="mt-1">{problem.message}</p>
      {problem.fix === "whatsapp_business" ? (
        <div className="mt-3 rounded-lg bg-white/70 p-3">
          <p className="font-semibold">Fix it on your phone (about 10 minutes)</p>
          <ol className="mt-1 list-decimal space-y-1 pl-5">
            <li>
              Install the <strong>WhatsApp Business</strong> app and verify the same number. It offers to move your
              WhatsApp account over, and your chats are kept.
            </li>
            <li>
              Link it to your Facebook Page: in WhatsApp Business open Settings → Business tools → Facebook &amp;
              Instagram. Or on Facebook: Page settings → Linked accounts → WhatsApp.
            </li>
            <li>Wait 2–3 minutes, then press Publish again.</li>
          </ol>
          <p className="mt-3 font-semibold">Or publish now another way</p>
          <p className="mt-0.5">
            Both keep a &ldquo;Chat on WhatsApp&rdquo; button after the form, which works with any WhatsApp number.
          </p>
          <div className="mt-2 flex flex-wrap gap-2">
            <button type="button" className="btn-signal" onClick={() => onSwitch("instant_form")}>
              Switch to Instant form
            </button>
            <button type="button" className="btn-ghost" onClick={() => onSwitch("website")}>
              Switch to lead form page
            </button>
          </div>
        </div>
      ) : null}
      <div className="mt-3 flex flex-wrap items-center gap-2">
        {problem.fix === "lead_terms" ? (
          <>
            <a className="btn-signal inline-flex" href={LEAD_TERMS_URL} target="_blank" rel="noopener noreferrer">
              Accept Lead Ads terms
            </a>
            <button type="button" className="btn-ghost" onClick={() => onSwitch("website")}>
              Switch to lead form page
            </button>
          </>
        ) : action ? (
          <button type="button" className="btn-signal" onClick={() => onFix(action.step)}>
            {action.label}
          </button>
        ) : problem.fix === "meta" ? (
          <Link className="btn-signal inline-flex" href={`/app/${orgId}/meta`}>
            Open Meta Integrations
          </Link>
        ) : null}
        <button type="button" className="btn-ghost" onClick={onDismiss}>
          Dismiss
        </button>
      </div>
      {problem.technical ? (
        <details className="mt-3 text-xs text-red-900/80">
          <summary className="cursor-pointer select-none">Technical details (for support)</summary>
          <p className="mt-1 break-words font-mono">{problem.technical}</p>
        </details>
      ) : null}
    </div>
  );
}

type SessionState = {
  brief?: WizardBrief;
  step?: number;
  draftId?: string;
  creative?: unknown;
  variant?: string;
  /** Identifies the `?new=` link an unsaved campaign belongs to (refresh-safe, tab-local). */
  newToken?: string;
};

/**
 * /wizard            → drafts page (or straight to a new campaign when there are none)
 * /wizard?new=1      → blank wizard
 * /wizard?draft=<id> → resume that draft
 *
 * The editor may rewrite its own URL (new=1 → new=<token> → draft=<id> after the first save)
 * without remounting; any other navigation starts a fresh editor.
 */
export default function CampaignWizardPage() {
  return (
    <Suspense fallback={<LoadingBlock />}>
      <WizardRouter />
    </Suspense>
  );
}

function WizardRouter() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const search = params.toString();
  const [nav, setNav] = useState(() => initialNav(search));
  const synced = onUrl(nav, search);
  if (synced !== nav) setNav(synced); // derived-state update during render (React-sanctioned)
  const adoptUrl = useCallback(
    (next: string) => {
      setNav((v) => adopt(v, next));
      router.replace(`${pathname}?${next}`, { scroll: false });
    },
    [router, pathname],
  );

  if (wizardView(synced, params) === "drafts") {
    return <DraftsHome orgId={orgId} token={token} />;
  }
  return (
    <WizardEditor
      key={synced.n}
      initialDraftId={params.get("draft") || ""}
      newToken={params.get("new") || ""}
      onAdoptUrl={adoptUrl}
    />
  );
}

function WizardEditor({
  initialDraftId,
  newToken,
  onAdoptUrl,
}: {
  initialDraftId: string;
  newToken: string;
  onAdoptUrl: (search: string) => void;
}) {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [brief, setBrief] = useState<WizardBrief>(defaultBrief);
  const [step, setStep] = useState(1);
  const [phase, setPhase] = useState<Phase>("questions");
  const [selectedVariant, setSelectedVariant] = useState("A");
  const [error, setError] = useState("");
  const [launchProblem, setLaunchProblem] = useState<LaunchProblem | null>(null);
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<Record<string, unknown> | null>(null);
  const [hydrated, setHydrated] = useState(false);
  const [properties, setProperties] = useState<Property[]>([]);
  const [regions, setRegions] = useState<AudienceRegion[]>([]);
  const [draftId, setDraftId] = useState("");
  const [creative, setCreative] = useState<CreativeChoice>(defaultCreativeChoice);
  /** Signed preview links for the current creative (never persisted — they expire). */
  const [mediaUrls, setMediaUrls] = useState<{
    id: string;
    url: string;
    posterUrl?: string;
  } | null>(null);
  const [mediaBusy, setMediaBusy] = useState<string | null>(null);
  const [audienceSaveStatus, setAudienceSaveStatus] = useState<
    "idle" | "saving" | "saved" | "error"
  >("idle");
  const [draftStatus, setDraftStatus] = useState<"idle" | "saving" | "saved" | "error">("idle");
  const [savedAt, setSavedAt] = useState("");
  const [metaReady, setMetaReady] = useState<MetaReady>("unknown");
  /** What the Meta connection still lacks for publishing, e.g. ["Pixel"]. */
  const [metaMissing, setMetaMissing] = useState<string[]>([]);
  /** Linked Instagram account (username or id) from Connect Meta; null = none linked. */
  const [metaInstagram, setMetaInstagram] = useState<string | null>(null);
  /** Set when a `?draft=` link can't be opened (deleted, launched, or another user's). */
  const [openError, setOpenError] = useState("");
  const draftSaveSeq = useRef(0);
  const draftIdRef = useRef(draftId);
  draftIdRef.current = draftId;
  const initDone = useRef(false);
  const newTokenRef = useRef(newToken);
  /** Draft id the URL currently points at (so saves only rewrite the URL when it changes). */
  const urlDraftRef = useRef(initialDraftId);
  const aliveRef = useRef(true);
  const router = useRouter();
  const pathname = usePathname();

  useEffect(() => {
    aliveRef.current = true;
    return () => {
      aliveRef.current = false;
    };
  }, []);

  /** Points the address bar at the saved draft, so refresh / share / back all resume it. */
  function claimDraftUrl(id: string) {
    if (!id || id === urlDraftRef.current || !aliveRef.current) return;
    urlDraftRef.current = id;
    onAdoptUrl(`draft=${encodeURIComponent(id)}`);
  }

  /** Reuses the current draft id, or mints one up front so racing saves never create duplicates. */
  function ensureDraftId(): string {
    if (!draftIdRef.current) {
      const id = crypto.randomUUID();
      draftIdRef.current = id;
      setDraftId(id);
    }
    return draftIdRef.current;
  }

  function resetWizard() {
    draftSaveSeq.current++; // cancel any in-flight autosave
    draftIdRef.current = "";
    setDraftId("");
    setBrief(defaultBrief());
    setRegions([]);
    setStep(1);
    setPhase("questions");
    setResult(null);
    setSelectedVariant("A");
    setCreative(defaultCreativeChoice());
    setMediaUrls(null);
    setDraftStatus("idle");
    setError("");
    sessionStorage.removeItem(storageKey(orgId));
  }

  /** Restores creative + chosen copy variant saved in a draft's creativeJson. */
  function applyCreativeJson(raw: unknown) {
    let parsed: Record<string, unknown> = {};
    try {
      parsed = typeof raw === "string" ? (JSON.parse(raw) as Record<string, unknown>) : {};
    } catch {
      /* ignore */
    }
    setCreative(parseCreativeChoice(parsed.creative));
    setMediaUrls(null);
    setSelectedVariant(typeof parsed.variant === "string" && parsed.variant ? parsed.variant : "A");
  }

  function applyDraftRecord(d: Record<string, unknown>) {
    draftSaveSeq.current++;
    const id = d.id ? String(d.id) : "";
    draftIdRef.current = id;
    setDraftId(id);
    let next = defaultBrief();
    if (typeof d.briefJson === "string" && d.briefJson !== "{}") {
      try {
        const parsed = JSON.parse(d.briefJson) as WizardBrief;
        next = { ...next, ...parsed, ...normalizeAudienceDemographics(parsed) };
      } catch {
        /* ignore */
      }
    }
    setBrief(next);
    let nextRegions: AudienceRegion[] = [];
    if (typeof d.audienceJson === "string") {
      try {
        nextRegions = regionsFromFc(JSON.parse(d.audienceJson) as AudienceFeatureCollection);
      } catch {
        /* ignore */
      }
    }
    setRegions(nextRegions);
    applyCreativeJson(d.creativeJson);
    // Drafts never reopen on the review screen; review is rebuilt from step 5.
    setStep(typeof d.step === "number" ? Math.min(5, Math.max(1, d.step)) : 1);
    setPhase("questions");
    setResult(null);
    setDraftStatus("idle");
    setError("");
  }

  function readSession(): SessionState | null {
    try {
      const raw = sessionStorage.getItem(storageKey(orgId));
      return raw ? (JSON.parse(raw) as SessionState) : null;
    } catch {
      return null;
    }
  }

  /** Restores this tab's latest state (can be newer than the server copy between autosaves). */
  function applySession(s: SessionState) {
    if (s.brief) setBrief({ ...defaultBrief(), ...s.brief, ...normalizeAudienceDemographics(s.brief) });
    applyCreativeJson(JSON.stringify({ creative: s.creative, variant: s.variant }));
    if (s.step) setStep(Math.min(5, Math.max(1, s.step)));
    if (s.draftId) {
      draftIdRef.current = s.draftId;
      setDraftId(s.draftId);
    }
    if (s.brief?.audienceJson) {
      try {
        setRegions(regionsFromFc(JSON.parse(s.brief.audienceJson) as AudienceFeatureCollection));
      } catch {
        /* ignore */
      }
    }
  }

  /**
   * Initial load from the URL:
   *   ?draft=<id> → this tab's copy of that draft if it has one, else the server copy
   *   ?new=<tok>  → this tab's unsaved work for the same link (refresh), else a blank wizard
   */
  useEffect(() => {
    if (!token || initDone.current) return;
    initDone.current = true;
    void (async () => {
      try {
        const saved = readSession();
        if (initialDraftId) {
          if (saved?.draftId === initialDraftId) {
            applySession(saved);
            return;
          }
          try {
            const d = await api<Record<string, unknown>>(
              `/api/v1/orgs/${orgId}/campaign-drafts/${encodeURIComponent(initialDraftId)}`,
              { token },
            );
            if (d.status && d.status !== "draft") {
              setOpenError(
                d.status === "launched"
                  ? "This draft was already launched. Find it under Campaigns."
                  : "This draft was deleted.",
              );
              return;
            }
            applyDraftRecord(d);
          } catch (err) {
            setOpenError(
              err instanceof ApiError && err.status === 404
                ? "This draft no longer exists."
                : err instanceof ApiError
                  ? err.message
                  : "Could not open this draft.",
            );
          }
          return;
        }
        if (saved && !saved.draftId && newToken && saved.newToken === newToken) {
          applySession(saved);
          return;
        }
        resetWizard();
        // Creative Studio Library export handoff (approved asset → mediaId).
        const handoff = readStudioHandoff(orgId);
        if (handoff) {
          setCreative(applyStudioHandoffToChoice(handoff));
          if (handoff.propertyId) {
            setBrief((b) => ({ ...b, propertyId: handoff.propertyId || b.propertyId }));
          }
          setStep(5);
          clearStudioHandoff(orgId);
        }
        // Unique per new campaign, so a refresh restores it but another "New" link starts clean.
        newTokenRef.current = crypto.randomUUID().slice(0, 8);
        onAdoptUrl(`new=${newTokenRef.current}`);
      } finally {
        setHydrated(true);
      }
    })();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, token]);

  // The ad's city ("Plots in Rajpura") is the first location picked on the audience map.
  // A selected property's location only seeds where the map starts.
  const mapCity = (regions.find((r) => r.regionType === "radius")?.name || "").split(",")[0].trim();
  useEffect(() => {
    if (!hydrated || !mapCity) return;
    setBrief((b) => (b.city === mapCity ? b : { ...b, city: mapCity }));
  }, [hydrated, mapCity]);

  // Any edit after a save makes the "✓ Saved" badge stale.
  useEffect(() => {
    if (hydrated) setDraftStatus((s) => (s === "saved" ? "idle" : s));
  }, [brief, regions, creative, selectedVariant, hydrated]);

  // Restored drafts carry media ids only — fetch fresh signed preview links.
  const activeMediaId = creative.media?.mediaId || "";
  const activeThumbId = creative.media?.thumbnailId || "";
  useEffect(() => {
    if (!token || !activeMediaId || mediaUrls?.id === activeMediaId) return;
    let cancelled = false;
    const base = `/api/v1/orgs/${orgId}/creative-media`;
    void (async () => {
      try {
        const main = await api<{ url: string }>(`${base}/${activeMediaId}/url`, { token });
        const poster = activeThumbId
          ? await api<{ url: string }>(`${base}/${activeThumbId}/url`, { token }).catch(() => null)
          : null;
        if (!cancelled) {
          setMediaUrls({
            id: activeMediaId,
            url: resolveMediaUrl(main.url),
            posterUrl: poster ? resolveMediaUrl(poster.url) : undefined,
          });
        }
      } catch {
        if (!cancelled) setMediaUrls({ id: activeMediaId, url: "" });
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [token, orgId, activeMediaId, activeThumbId, mediaUrls?.id]);

  useEffect(() => {
    if (!hydrated || openError || phase === "done") return;
    const audienceJson = JSON.stringify(fcFromRegions(regions));
    const next = { ...brief, audienceJson };
    const state: SessionState = {
      brief: next,
      step,
      draftId,
      creative,
      variant: selectedVariant,
      newToken: draftId ? "" : newTokenRef.current,
    };
    sessionStorage.setItem(storageKey(orgId), JSON.stringify(state));
  }, [brief, step, orgId, hydrated, regions, draftId, creative, selectedVariant, openError, phase]);

  /**
   * Worth keeping as a draft: already saved, past step 1, a property picked, or media attached.
   * (The blank brief has sample values, so typing on step 1 alone doesn't create a draft;
   * the tab session still survives a refresh.)
   */
  const hasProgress = Boolean(draftId || step > 1 || brief.propertyId || creative.media);

  // Debounced remote draft autosave (prevents stale overwrites via seq token).
  useEffect(() => {
    if (!hydrated || !token || openError || phase !== "questions" || !hasProgress) return;
    const seq = ++draftSaveSeq.current;
    // Map drawing and media are expensive to redo: save those steps quickly.
    const delay = step === 3 || step === 5 ? 900 : 2000;
    setAudienceSaveStatus("saving");
    const timer = window.setTimeout(() => {
      void (async () => {
        try {
          await putDraft();
          if (seq !== draftSaveSeq.current) return;
          setAudienceSaveStatus("saved");
          setDraftStatus("saved");
        } catch {
          if (seq !== draftSaveSeq.current) return;
          setAudienceSaveStatus("error");
        }
      })();
    }, delay);
    return () => window.clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [regions, hydrated, token, orgId, step, brief, creative, selectedVariant, phase, hasProgress, openError]);

  /**
   * Upserts the current wizard state into the active draft. If that draft was launched or
   * deleted elsewhere (409), the edits are kept by saving them as a fresh draft.
   */
  async function putDraft(): Promise<Record<string, unknown>> {
    const audienceJson = JSON.stringify(fcFromRegions(regions));
    const payload = (id: string) => ({
      id,
      propertyId: brief.propertyId,
      title: brief.campaignName || brief.project,
      step: Math.min(5, step),
      briefJson: JSON.stringify({ ...brief, audienceJson }),
      audienceJson,
      creativeJson: JSON.stringify({
        tone: brief.creativeTone,
        autoCreative: brief.autoCreative,
        creative,
        variant: selectedVariant,
      }),
    });
    const url = `/api/v1/orgs/${orgId}/campaign-drafts`;
    let saved: Record<string, unknown>;
    try {
      saved = await api<Record<string, unknown>>(url, { method: "PUT", token, body: payload(ensureDraftId()) });
    } catch (err) {
      if (!(err instanceof ApiError) || err.status !== 409) throw err;
      draftIdRef.current = "";
      setDraftId("");
      saved = await api<Record<string, unknown>>(url, {
        method: "PUT",
        token,
        body: payload(ensureDraftId()),
      });
      setError("That draft was already launched or deleted, so your changes were saved as a new draft.");
    }
    claimDraftUrl(String(saved.id || ""));
    return saved;
  }

  useEffect(() => {
    if (!token) return;
    api<{ items: Property[] }>(`/api/v1/orgs/${orgId}/properties`, { token })
      .then((r) => setProperties(r.items || []))
      .catch(() => setProperties([]));
  }, [orgId, token]);

  const pack = useMemo(() => buildPack(brief), [brief]);
  const generatedPreview = pack.variants.find((v) => v.id === selectedVariant) || pack.variants[0];
  const preview = resolveVariantCopy(pack, brief, selectedVariant);

  function set<K extends keyof WizardBrief>(key: K, value: WizardBrief[K]) {
    setBrief((b) => ({ ...b, [key]: value }));
  }

  const [convVal, setConvVal] = useState("200");
  const [convUnit, setConvUnit] = useState<AreaUnit>("Gaj");
  const converted = useMemo(() => convertArea(Number(convVal) || 0, convUnit), [convVal, convUnit]);
  const desc = useMemo(() => describeProperty(brief), [brief]);

  const previewMedia: PreviewMedia =
    creative.media && mediaUrls?.id === creative.media.mediaId && mediaUrls.url
      ? { kind: creative.media.kind, url: mediaUrls.url, posterUrl: mediaUrls.posterUrl }
      : null;
  // Reels-only ads must meet Meta's Reels rules before they can be published.
  const reelsBlocks =
    creative.media?.kind === "video" && creative.placementMode === "reels"
      ? blockingReelsIssues(reelsIssues(creative.media, "reels", preview.primaryText))
      : [];
  // Wording Meta rejects for property ads (guaranteed returns, discrimination, ...) and RERA.
  const ruleHits = useMemo(() => checkAd(brief, preview), [brief, preview]);
  const rulesBlocked = hasBlocking(ruleHits);
  const adPreviewProps = {
    pageName: brief.developer || brief.project || "Your Page",
    primaryText: preview.primaryText,
    headline: preview.headline,
    callToAction: brief.leadDestination === "whatsapp" ? "Send WhatsApp message" : preview.callToAction,
    media: previewMedia,
    subtitle: [desc.unit, brief.city].filter(Boolean).join(" · "),
    emptyTitle: !creative.media
      ? "Upload your photo or video"
      : mediaUrls?.id === creative.media.mediaId && !mediaUrls.url
        ? "Preview unavailable"
        : "Loading preview…",
  };
  const sizeTitle =
    brief.ptype === "Flat"
      ? "BHK"
      : brief.ptype === "Plot"
        ? "Plot size in gaj"
        : brief.ptype === "Villa"
          ? "Plot size in marla / kanal"
          : "Space type";
  const landmarkCount = brief.landmarks.split(",").filter((x) => x.trim()).length;

  function fmtConv(n: number): string {
    return n >= 100 ? Math.round(n).toLocaleString("en-IN") : String(Math.round(n * 100) / 100);
  }

  /** Switching property type resets type-specific picks so stale sizes never leak into the ad. */
  function changeType(t: string) {
    setBrief((b) => ({ ...b, ptype: t, sizes: defaultSizes(t), status: defaultStatus(t), feats: [] }));
  }

  /** Buyer types are multi-select (at least one). The first pick drives the ad copy line. */
  function toggleBuyer(t: string) {
    setBrief((b) => {
      const cur = buyersOf(b);
      const next = cur.includes(t) ? (cur.length > 1 ? cur.filter((x) => x !== t) : cur) : [...cur, t];
      return { ...b, buyers: next, buyer: next[0] };
    });
  }

  /** Multi-select that always keeps at least one choice. */
  function toggleList(key: "sizes" | "vBhk", label: string) {
    setBrief((b) => {
      const cur = b[key];
      if (cur.includes(label)) return cur.length > 1 ? { ...b, [key]: cur.filter((x) => x !== label) } : b;
      return { ...b, [key]: [...cur, label] };
    });
  }

  function toggleFeat(label: string) {
    setBrief((b) => {
      if (b.feats.includes(label)) {
        return { ...b, feats: b.feats.filter((x) => x !== label) };
      }
      if (b.feats.length >= 3) return b;
      return { ...b, feats: [...b.feats, label] };
    });
  }

  function applyProperty(p: Property) {
    const suggested = suggestObjective({
      status: p.status === "ready" ? "Ready to move" : brief.status,
      offer: brief.offer,
      ptype: brief.ptype,
    });
    setBrief((b) => ({
      ...b,
      propertyId: p.id,
      project: p.name,
      city: (p.location || b.city).split(",")[0].trim() || b.city,
      price: (p.priceLabel || "").replace(/[^\d.]/g, "") || b.price,
      goalAiSuggested: suggested,
      goal: b.goal || suggested,
      campaignName: b.campaignName || `${p.name} · ${suggested}`,
    }));
  }

  const schedule = scheduleCheck(brief);

  const step1Missing = [
    !brief.project.trim() && "project name",
    desc.fromLakh <= 0 &&
      (brief.ptype === "Plot"
        ? "plot size and rate"
        : brief.ptype === "Commercial"
          ? "area and rate"
          : "starting price"),
    Boolean(desc.rangeError) && "a valid range",
  ].filter((x): x is string => Boolean(x));

  // A typed number must work as a wa.me link (blank = no WhatsApp button on the lead page).
  const waPhoneInvalid = brief.waPhone.trim() !== "" && normalizeWhatsApp(brief.waPhone) === null;
  const canContinue =
    step === 1
      ? isBriefReady(brief)
      : step === 2
        ? Boolean(brief.goal)
        : step === 3
          ? regions.length > 0
          : step === 4
            ? brief.budget >= 500 && !schedule.error && !waPhoneInvalid
            : true;

  /** Entering step 3 with no regions starts at the selected property's location, if any. */
  function goToStep(n: number) {
    if (n === 3 && regions.length === 0) void seedRegionsFromProperty();
    setStep(n);
  }

  /**
   * Starts the audience map at the selected property's location (never a hard-coded city).
   * Without a property, or if the place can't be found, the map starts empty for the user to search.
   */
  async function seedRegionsFromProperty() {
    const prop = properties.find((p) => p.id === brief.propertyId);
    const place = (prop?.location || "").trim();
    if (!place) return;
    const known = defaultCityRegions(place, brief.radius);
    if (known.length) {
      setRegions((r) => (r.length ? r : known));
      return;
    }
    const mapsKey = process.env.NEXT_PUBLIC_GOOGLE_MAPS_API_KEY || "";
    if (!mapsKey) return;
    try {
      const { geocodeWithGoogle } = await import("@/components/audience/GoogleAudienceMap");
      const hit = await geocodeWithGoogle(mapsKey, place);
      if (!hit) return;
      const region = createRadiusRegion({
        name: hit.name,
        lat: hit.lat,
        lng: hit.lng,
        radiusKm: brief.radius || 5,
      });
      setRegions((r) => (r.length ? r : [region]));
    } catch {
      /* user searches on the map instead */
    }
  }

  async function persistDraft(silent = false) {
    if (!token) return;
    if (!silent) setBusy(true);
    setDraftStatus("saving");
    try {
      await putDraft();
      setDraftStatus("saved");
      setSavedAt(new Date().toLocaleTimeString("en-IN", { hour: "numeric", minute: "2-digit" }));
    } catch (err) {
      setDraftStatus("error");
      if (!silent) setError(err instanceof ApiError ? err.message : "Could not save draft");
    } finally {
      if (!silent) setBusy(false);
    }
  }

  /** Saves pending edits (autosave is debounced) so the drafts list shows them, then leaves. */
  async function goToDrafts() {
    if (hasProgress && draftStatus !== "saved") {
      draftSaveSeq.current++; // supersede a queued autosave
      await persistDraft(true);
    }
    router.push(pathname);
  }

  /** Publishing needs this org's Meta connection with Ad Account, Page and Pixel picked. */
  async function refreshMetaReady(): Promise<MetaReady> {
    let next: MetaReady = "missing";
    let lacking: string[] = [];
    let instagram: string | null = null;
    if (token) {
      try {
        const res = await api<{
          item: {
            connected?: boolean;
            tokenUnreadable?: boolean;
            connection?: {
              connected?: boolean;
              tokenUnreadable?: boolean;
              adAccountId?: string | null;
              pageId?: string | null;
              pixelId?: string | null;
              igUserId?: string | null;
              igUsername?: string | null;
            };
          };
        }>(`/api/v1/orgs/${orgId}/meta/status`, { token, timeoutMs: 60000 });
        const conn = res.item.connection;
        const connected = Boolean(res.item.connected || conn?.connected);
        instagram = conn?.igUserId ? conn.igUsername || conn.igUserId : null;
        lacking = [
          !conn?.adAccountId && "Ad Account",
          !conn?.pageId && "Page",
          // Only lead-page ads count Pixel events; Instant Form and WhatsApp ads publish without one.
          !conn?.pixelId && brief.leadDestination === "website" && "Pixel",
        ].filter((x): x is string => Boolean(x));
        if (res.item.tokenUnreadable || conn?.tokenUnreadable) next = "unreadable";
        else if (!connected) next = "missing";
        else next = lacking.length ? "incomplete" : "ready";
      } catch {
        // A failed check (e.g. the server waking up) is not the same as "not connected".
        next = "error";
      }
    }
    setMetaMissing(lacking);
    setMetaInstagram(instagram);
    setMetaReady(next);
    return next;
  }

  useEffect(() => {
    if (phase === "review" || step >= 5) void refreshMetaReady();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [phase, step, orgId, token]);

  async function approveLaunch() {
    if (!token) return;
    setBusy(true);
    setError("");
    setLaunchProblem(null);
    try {
      const ready = await refreshMetaReady();
      if (ready === "unreadable") {
        setError(
          "Meta tokens cannot be read. Open Integrations → Meta → Disconnect & reconnect Meta, then publish again.",
        );
        return;
      }
      if (ready === "missing" || ready === "incomplete") {
        // The banner above explains exactly what is missing.
        window.scrollTo({ top: 0, behavior: "smooth" });
        return;
      }
      if (ready === "error") {
        setError("Couldn't check your Meta connection. Wait a few seconds and press publish again.");
        return;
      }
      const audienceJson = JSON.stringify(fcFromRegions(regions));
      const primary = regions.find((r) => r.regionType === "radius");
      const res = await api<Record<string, unknown>>(`/api/v1/orgs/${orgId}/campaign-wizard/launch`, {
        method: "POST",
        token,
        body: {
          brief: {
            ...brief,
            audienceJson,
            city: brief.city || primary?.name || "",
            radius: primary?.radiusKm || brief.radius,
          },
          variantId: selectedVariant,
          approve: true,
          approvePolygonConversion: brief.approvePolygonConversion,
          // Server closes this draft (status → launched) once Meta creation succeeds.
          draftId: draftIdRef.current || undefined,
          creative: launchCreativePayload(creative.media, creative.placementMode),
        },
        // Video launches wait for Meta to finish processing the upload (server waits ≤240 s).
        timeoutMs: creative.media?.kind === "video" ? 320000 : 60000,
      });
      draftSaveSeq.current++;
      const launchedId = draftIdRef.current;
      draftIdRef.current = "";
      setDraftId("");
      setResult(res);
      setPhase("done");
      sessionStorage.removeItem(storageKey(orgId));
      // The draft is closed now; refreshing this URL lands on the drafts page, not a stale editor.
      urlDraftRef.current = "";
      onAdoptUrl(`launched=${encodeURIComponent(launchedId || "1")}`);
      window.scrollTo({ top: 0, behavior: "smooth" });
      // Soft land on the new campaign's page (live Meta status + edit) after a beat so the
      // success screen is readable (skipped if the user already moved on).
      const launched = (res.launch as Record<string, unknown>) || {};
      const newId = String(launched.metaCampaignId || launched.campaign_id || "");
      window.setTimeout(() => {
        if (!aliveRef.current) return;
        router.push(
          newId
            ? `/app/${orgId}/campaigns/${encodeURIComponent(newId)}?published=1`
            : `/app/${orgId}/campaigns`,
        );
      }, 4000);
    } catch (err) {
      if (err instanceof ApiError && typeof err.body.fix === "string") {
        setLaunchProblem({
          message: err.message,
          fix: err.body.fix as LaunchProblem["fix"],
          technical: typeof err.body.technical === "string" ? err.body.technical : "",
        });
        window.scrollTo({ top: 0, behavior: "smooth" });
        return;
      }
      const msg = err instanceof ApiError ? err.message : "Launch failed. Connect Meta in Integrations, then retry.";
      if (/token|decrypt|unreadable|Connect Meta|Meta connection/i.test(msg)) {
        setError(`${msg} Open Integrations → Meta, connect or reconnect with your Meta login, then publish again.`);
      } else {
        setError(msg);
      }
    } finally {
      setBusy(false);
    }
  }


  if (phase === "done" && result) {
    const launch = (result.launch as Record<string, unknown>) || {};
    const plan = (result.plan as Record<string, unknown>) || {};
    const newId = String(launch.metaCampaignId || launch.campaign_id || "");
    const demo = Boolean(launch.demoMode);
    const campaignHref = newId
      ? `/app/${orgId}/campaigns/${encodeURIComponent(newId)}?published=1`
      : `/app/${orgId}/campaigns`;
    return (
      <div className="animate-rise space-y-6">
        <div>
          <h1 className="font-display text-3xl font-extrabold tracking-tight md:text-4xl">
            {demo ? "Campaign saved (demo)" : "Published to Meta"}
          </h1>
          <p className="mt-2 max-w-2xl text-ink-mute">
            {demo
              ? "Demo mode — nothing was sent to Meta. Opening the campaign so you can try editing it."
              : "Meta accepted your campaign. It is PAUSED, so nothing is spending. Opening it in a moment — review, edit, then activate."}
          </p>
        </div>
        {error ? <ErrorBanner message={error} /> : null}
        <div className="panel grid gap-4 p-4 sm:p-6 md:grid-cols-2">
          <div>
            <p className="label">Status</p>
            <p className="text-lg font-semibold">{demo ? "Demo · paused" : "Paused — nothing is spending"}</p>
          </div>
          <div>
            <p className="label">Meta campaign</p>
            <p className="break-all font-mono text-sm">{newId || "—"}</p>
          </div>
          {launch.placements ? (
            <div>
              <p className="label">Runs on</p>
              <p className="font-semibold">{String(launch.placements)}</p>
              {launch.instagram ? (
                <p className="text-sm text-ink-mute">Instagram @{String(launch.instagram).replace(/^@/, "")}</p>
              ) : null}
            </div>
          ) : null}
          {launch.adsManagerUrl ? (
            <div>
              <p className="label">Ads Manager</p>
              <a
                className="font-semibold text-signal-dim underline"
                href={String(launch.adsManagerUrl)}
                target="_blank"
                rel="noreferrer"
              >
                Open in Meta Ads Manager
              </a>
            </div>
          ) : null}
          <div className="md:col-span-2">
            <p className="label">Landing page</p>
            <a
              className="break-all text-signal-dim underline"
              href={String(launch.landingPageUrl || plan.landingPageUrl || "#")}
              target="_blank"
              rel="noreferrer"
            >
              {String(launch.landingPageUrl || plan.landingPageUrl || "—")}
            </a>
          </div>
        </div>
        <div className="flex flex-wrap gap-3">
          <Link className="btn-signal" href={campaignHref}>
            Review &amp; go live
          </Link>
          <Link className="btn-ghost" href={`/app/${orgId}/leads`}>
            Open lead inbox
          </Link>
          <Link className="btn-ghost" href={`/app/${orgId}/campaigns`}>
            All campaigns
          </Link>
          <Link className="btn-ghost" href={pathname}>
            Back to drafts
          </Link>
          <Link className="btn-ghost" href={`${pathname}?new=1`}>
            + New campaign
          </Link>
        </div>
      </div>
    );
  }

  if (openError) {
    return (
      <div className="animate-rise mx-auto max-w-xl space-y-4 py-10 text-center">
        <h1 className="font-display text-2xl font-extrabold">Can&apos;t open this draft</h1>
        <p className="text-ink-mute">{openError}</p>
        <div className="flex flex-wrap justify-center gap-3">
          <Link className="btn-signal" href={pathname}>
            All drafts
          </Link>
          <Link className="btn-ghost" href={`${pathname}?new=1`}>
            + New campaign
          </Link>
        </div>
      </div>
    );
  }

  if (!hydrated) return <LoadingBlock />;

  if (phase === "review" || step === 6) {
    const polyCount = regions.filter((r) => r.regionType === "polygon").length;
    const metaBlocked = metaReady === "missing" || metaReady === "incomplete" || metaReady === "unreadable";
    const briefBlocked = step1Missing.length > 0;
    // WhatsApp texts are set in step 4; everything else the dealer types is in step 1.
    const fixRule = (h: RuleHit) =>
      editStep(
        h.field.startsWith("WhatsApp")
          ? 4
          : /ad text|headline|description/i.test(h.field)
            ? 5
            : 1,
      );
    const reelsOnly = creative.media?.kind === "video" && creative.placementMode === "reels";
    const editStep = (n: number) => {
      setLaunchProblem(null);
      setPhase("questions");
      setStep(n);
      window.scrollTo({ top: 0, behavior: "smooth" });
    };
    const thumbUrl =
      creative.media && mediaUrls?.id === creative.media.mediaId
        ? creative.media.kind === "video"
          ? mediaUrls.posterUrl
          : mediaUrls.url
        : undefined;
    const audienceText = regions.length
      ? regions
          .map((r) =>
            r.regionType === "radius"
              ? `${r.name} · ${displayRadius(r.radiusKm || 5, r.radiusUnit || "km")} ${r.radiusUnit || "km"} around`
              : `${r.name} · custom area`,
          )
          .join("\n")
      : "No location picked";
    const rows: { label: string; value: string; step: number }[] = [
      { label: "Property", value: brief.project, step: 1 },
      { label: "Objective", value: brief.goal, step: 2 },
      { label: "Audience", value: audienceText, step: 3 },
      {
        label: "Who to target",
        value: `${audienceDemographicsLine(brief)}\nPublish sends this age to Meta. A range other than 18–65+ also excludes people of unknown age on WhatsApp. Selected interests filter who sees the ad, and Meta applies that filter.`,
        step: 3,
      },
      {
        label: "Budget",
        value: `₹${brief.budget.toLocaleString("en-IN")} ${brief.budgetType === "lifetime" ? "total (lifetime)" : "per day"}`,
        step: 4,
      },
      {
        label: "Schedule",
        value: formatDisplayRange(brief.startDate, brief.endDate, brief.startTime, brief.endTime),
        step: 4,
      },
      {
        label: "Leads go to",
        value:
          brief.leadDestination === "whatsapp"
            ? "WhatsApp chat with the number linked to your Facebook Page"
            : brief.leadDestination === "instant_form"
              ? "Instant form on Facebook and Instagram (leads appear in LeadOrbit)"
              : "Your lead form page (leads appear in LeadOrbit)",
        step: 4,
      },
    ];
    return (
      <div className="animate-rise space-y-6">
        <div>
          <button type="button" className="mb-3 text-sm font-semibold text-signal-dim" onClick={() => editStep(5)}>
            ← Back to creatives
          </button>
          <h1 className="font-display text-3xl font-extrabold tracking-tight md:text-4xl">Review & publish</h1>
          <p className="mt-2 max-w-2xl text-ink-mute">
            Nothing is live yet. Approving creates everything as PAUSED on <strong>your</strong> Meta Ad Account.
          </p>
        </div>

        {launchProblem ? (
          <LaunchProblemBanner
            problem={launchProblem}
            orgId={orgId}
            onFix={editStep}
            onSwitch={(d) => {
              set("leadDestination", d);
              setLaunchProblem(null);
              // Without a usable WhatsApp number, open step 4 so they can add one for the button.
              if (!normalizeWhatsApp(brief.waPhone)) editStep(4);
              else window.scrollTo({ top: 0, behavior: "smooth" });
            }}
            onDismiss={() => setLaunchProblem(null)}
          />
        ) : error ? (
          <ErrorBanner message={error} />
        ) : null}
        {briefBlocked ? (
          <div className="rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-950">
            <p className="font-semibold">Property details are incomplete</p>
            <p className="mt-1">
              Add {step1Missing.join(", ")} in step 1. Without it the ad would show empty values such as
              &ldquo;₹0&rdquo;.
            </p>
            <button type="button" className="btn-signal mt-3" onClick={() => editStep(1)}>
              Fix property details
            </button>
          </div>
        ) : null}
        <AdRulesPanel hits={ruleHits} onFix={fixRule} />
        {metaBlocked ? (
          <div className="rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-950">
            <p className="font-semibold">
              {metaReady === "unreadable"
                ? "Meta connection needs a reconnect before publish"
                : metaReady === "incomplete"
                  ? `Meta is connected, but no ${metaMissing.join(", ")} is selected`
                  : "Connect your Meta Ad Account to publish"}
            </p>
            <p className="mt-1">
              {metaReady === "unreadable"
                ? "Integrations → Meta → Disconnect & reconnect Meta, then return here."
                : metaReady === "incomplete"
                  ? `Publishing needs an Ad Account, a Page and a Pixel. Open Integrations → Meta, click reconnect, and pick the ${metaMissing.join(", ")} on the next screen. ${
                      metaMissing.includes("Pixel")
                        ? "No Pixel listed? Create one in Meta Events Manager and link it to your ad account first."
                        : ""
                    }`
                  : "Integrations → Meta → Connect Meta Account, pick Ad Account / Page / Pixel, then return here."}{" "}
              Any org member can do this.
            </p>
            <div className="mt-3 flex flex-wrap gap-2">
              <Link className="btn-signal inline-flex" href={`/app/${orgId}/meta`}>
                Open Meta Integrations
              </Link>
              <button type="button" className="btn-ghost" onClick={() => void refreshMetaReady()}>
                Check again
              </button>
            </div>
          </div>
        ) : metaReady === "ready" ? (
          metaInstagram ? (
            <div className="rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-950">
              <p className="font-semibold">
                {reelsOnly ? "Your ad will run as a Reel on Facebook and Instagram" : "Your ad will run on Facebook and Instagram"}
              </p>
              <p className="mt-1">
                {reelsOnly ? "Reels only, on phones." : "Feeds, Stories and Reels on both."} On Instagram it appears from{" "}
                <span className="font-semibold">@{metaInstagram.replace(/^@/, "")}</span>.
              </p>
            </div>
          ) : (
            <div className="rounded-xl border border-slate-line bg-electric-mist px-4 py-3 text-sm text-ink">
              <p className="font-semibold">No Instagram account linked</p>
              <p className="mt-1 text-slate-mute">
                Meta places the ad automatically. If it reaches Instagram, it shows your Facebook Page name, not
                your Instagram account. To run on Instagram as your account, open Integrations → Meta, reconnect,
                and pick your Instagram account.
              </p>
              <div className="mt-3 flex flex-wrap gap-2">
                <Link className="btn-ghost inline-flex" href={`/app/${orgId}/meta`}>
                  Link Instagram
                </Link>
                <button type="button" className="btn-ghost" onClick={() => void refreshMetaReady()}>
                  Check again
                </button>
              </div>
            </div>
          )
        ) : metaReady === "error" ? (
          <div className="rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-950">
            <p className="font-semibold">Couldn&apos;t check your Meta connection</p>
            <p className="mt-1">The server may still be waking up. You can still try to publish.</p>
            <button type="button" className="btn-ghost mt-3" onClick={() => void refreshMetaReady()}>
              Check again
            </button>
          </div>
        ) : null}

        <div className="grid gap-6 xl:grid-cols-[minmax(0,1fr)_minmax(0,400px)] xl:items-start">
          {/* Preview + publish: first on phones, sticky right column on desktop. */}
          <aside className="space-y-4 xl:sticky xl:top-24 xl:col-start-2 xl:row-start-1">
            <AdPreview
              {...adPreviewProps}
              placement={creative.placement}
              onPlacementChange={(p) => setCreative((c) => ({ ...c, placement: p }))}
            />
            {creative.media?.kind === "video" ? (
              <p className="rounded-xl bg-mist/70 p-3 text-sm text-ink-mute">
                Publishing a video takes 2–4 minutes while Meta processes it. Keep this page open.
              </p>
            ) : null}
            <div className="panel space-y-3 p-4">
              <button
                type="button"
                className="btn-signal w-full justify-center"
                disabled={busy || metaBlocked || briefBlocked || rulesBlocked || reelsBlocks.length > 0}
                onClick={approveLaunch}
              >
                {busy
                  ? creative.media?.kind === "video"
                    ? "Uploading video to Meta…"
                    : "Creating…"
                  : briefBlocked
                    ? "Complete property details"
                    : rulesBlocked
                      ? "Change the ad wording first"
                    : reelsBlocks.length
                      ? "Fix the video for Reels"
                    : metaReady === "incomplete"
                      ? `Select ${metaMissing.join(", ")} to publish`
                      : metaBlocked
                        ? "Connect Meta to publish"
                        : "Approve and create (paused)"}
              </button>
              {metaReady === "ready" ? (
                <p className="text-xs text-ink-mute">
                  Meta is connected. The campaign is created <strong>paused</strong>; Meta bills your ad account
                  directly once you activate it.
                </p>
              ) : null}
              <button
                type="button"
                className="btn-ghost w-full justify-center"
                disabled={busy}
                onClick={() => persistDraft()}
              >
                Save as draft
              </button>
            </div>
          </aside>

          <div className="space-y-4 xl:col-start-1 xl:row-start-1">
            <div className="panel divide-y divide-ink/10">
              {rows.map((r) => (
                <div key={r.label} className="flex items-start justify-between gap-4 px-4 py-3">
                  <div className="min-w-0">
                    <p className="label mb-0.5">{r.label}</p>
                    <p className="whitespace-pre-line text-sm font-semibold">{r.value || "—"}</p>
                  </div>
                  <button
                    type="button"
                    className="shrink-0 text-sm font-semibold text-signal-dim"
                    onClick={() => editStep(r.step)}
                    aria-label={`Edit ${r.label.toLowerCase()}`}
                  >
                    Edit
                  </button>
                </div>
              ))}
              <div className="flex items-center justify-between gap-4 px-4 py-3">
                <div className="flex min-w-0 items-center gap-3">
                  {creative.media ? (
                    <div className="h-14 w-14 shrink-0 overflow-hidden rounded-lg bg-mist">
                      {thumbUrl ? (
                        // eslint-disable-next-line @next/next/no-img-element -- signed, short-lived storage URL
                        <img src={thumbUrl} alt="" className="h-full w-full object-cover" />
                      ) : null}
                    </div>
                  ) : null}
                  <div className="min-w-0">
                    <p className="label mb-0.5">Creative</p>
                    <p className="text-sm font-semibold">
                      {creative.media
                        ? creative.media.kind === "video"
                          ? `Your video${creative.media.durationSec ? ` · ${formatDuration(creative.media.durationSec)}` : ""}${reelsOnly ? " · Reels only" : ""}`
                          : "Your photo"
                        : "No photo or video yet"}
                    </p>
                  </div>
                </div>
                <button
                  type="button"
                  className="shrink-0 text-sm font-semibold text-signal-dim"
                  onClick={() => editStep(5)}
                >
                  {creative.media ? "Change" : "Add"}
                </button>
              </div>
              <div className="px-4 py-3">
                <p className="label mb-0.5">Estimate (not a promise)</p>
                <p className="text-sm font-semibold">
                  {pack.leadsLow}–{pack.leadsHigh} leads
                </p>
              </div>
            </div>

            {!creative.media ? (
              <div className="rounded-xl border border-amber-300 bg-amber-50 p-3 text-sm text-amber-900">
                <p className="font-semibold">No photo or video attached</p>
                <p className="mt-1 text-amber-900/80">
                  Meta will use your landing page&apos;s preview image. Ads with a real site photo usually get more
                  enquiries.
                </p>
              </div>
            ) : null}

            {polyCount > 0 ? (
              <div className="rounded-xl border border-amber-300 bg-amber-50 p-3 text-sm">
                <p className="font-semibold text-amber-900">
                  {polyCount} drawn area(s) can&apos;t be sent to Meta as drawn
                </p>
                <p className="mt-1 text-amber-900/80">
                  Meta only accepts circles around a point. Approve a circle that covers each drawn area, or replace it
                  with a circle in Audience & location.
                </p>
                <label className="mt-3 flex items-center gap-2 font-semibold">
                  <input
                    type="checkbox"
                    checked={brief.approvePolygonConversion}
                    onChange={(e) => set("approvePolygonConversion", e.target.checked)}
                    className="accent-signal"
                  />
                  Convert drawn areas to approximate circles for Meta
                </label>
              </div>
            ) : null}

            <div className="panel p-4">
              <p className="label">Tone of the ad text</p>
              <p className="mb-3 text-sm text-ink-mute">Pick one; the preview shows it.</p>
              <div className="flex flex-wrap gap-2" role="radiogroup" aria-label="Ad text version">
                {pack.variants.map((v) => (
                  <Chip
                    key={v.id}
                    label={v.tag}
                    on={selectedVariant === v.id}
                    onClick={() => {
                      setSelectedVariant(v.id);
                      set("creativeTone", toneForVariant(v.id));
                    }}
                  />
                ))}
              </div>
            </div>

            <WizardAdCopyEditor
              generated={generatedPreview}
              shown={preview}
              edits={brief.copyEdits?.[selectedVariant]}
              onChange={(field, value) =>
                set(
                  "copyEdits",
                  patchCopyEdit(brief, selectedVariant, field, value, generatedPreview[field]),
                )
              }
              onReset={() => set("copyEdits", clearCopyEdits(brief, selectedVariant))}
            />
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="animate-rise">
      <div className="mb-6 flex flex-wrap items-start justify-between gap-4">
        <div>
          <button
            type="button"
            className="mb-2 text-sm font-semibold text-signal-dim disabled:opacity-60"
            disabled={busy}
            onClick={() => void goToDrafts()}
          >
            ← All drafts
          </button>
          <h1 className="font-display text-3xl font-extrabold tracking-tight md:text-[40px] md:leading-tight">
            Campaign Wizard
          </h1>
          <p className="mt-2 max-w-2xl text-base text-ink-mute">
            Six guided steps from property to a PAUSED Meta campaign. Advanced map targeting and AI
            creatives stay optional until you need them.
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          <Link className="btn-ghost" href={`${pathname}?new=1`}>
            + New campaign
          </Link>
        </div>
      </div>

      {error ? <ErrorBanner message={error} /> : null}

      <ol className="mb-6 flex flex-wrap items-center gap-2" aria-label="Wizard steps">
        {WIZARD_STEPS.map((s, i) => (
          <Fragment key={s.n}>
            {i > 0 ? (
              <li
                aria-hidden="true"
                className={clsx("hidden h-0.5 w-5 rounded sm:block", step > i ? "bg-signal-dim" : "bg-ink/15")}
              />
            ) : null}
            <li>
              <button
                type="button"
                aria-current={step === s.n ? "step" : undefined}
                onClick={() => {
                  if (s.n < step || canContinue || s.n === step) goToStep(s.n);
                }}
              >
                <StepPill n={s.n} label={s.label} active={step === s.n} done={step > s.n} />
              </button>
            </li>
          </Fragment>
        ))}
      </ol>

      <div
        className={clsx(
          "grid items-start gap-6",
          step === 3 || step === 5 ? "grid-cols-1" : "xl:grid-cols-[minmax(0,1fr)_minmax(320px,380px)]",
          step === 3 && "audience-workspace-full",
        )}
      >
        <div
          className={clsx(
            "panel min-w-0 space-y-6 p-4 sm:p-6 md:p-7",
          )}
        >
          {step === 1 ? (
            <>
              <p className="text-sm text-ink-mute">
                Fields marked <span className="font-semibold text-danger">*</span> are needed to continue. Everything
                else is optional and makes the ad stronger.
              </p>
              <FormBlock letter="A" title="Property identity" hint="What you are selling and who builds it.">
                <div>
                  <p className="label">Select existing property</p>
                  {properties.length === 0 ? (
                    <p className="text-sm text-ink-mute">
                      No saved properties yet — fill in the project details below.
                    </p>
                  ) : (
                    <div className="flex flex-wrap gap-2">
                      {properties.map((p) => (
                        <Chip
                          key={p.id}
                          label={p.name}
                          on={brief.propertyId === p.id}
                          onClick={() => applyProperty(p)}
                        />
                      ))}
                    </div>
                  )}
                </div>
                <div>
                  <FieldLabel text="Property type" required />
                  <div className="flex flex-wrap gap-2">
                    {PROPERTY_TYPES.map((t) => (
                      <Chip key={t} label={t} on={brief.ptype === t} onClick={() => changeType(t)} />
                    ))}
                  </div>
                </div>
                <div className="grid gap-4 md:grid-cols-2">
                  <div>
                    <FieldLabel htmlFor="project" text="Project name" required />
                    <input
                      id="project"
                      className="field"
                      placeholder="e.g. Green Valley Heights"
                      aria-required="true"
                      value={brief.project}
                      onChange={(e) => set("project", e.target.value)}
                      required
                    />
                  </div>
                  <div>
                    <FieldLabel htmlFor="rera" text="Project RERA number" note="optional · shown on the ad" />
                    <input
                      id="rera"
                      className="field"
                      placeholder="e.g. PBRERA-SAS80-PR0123"
                      value={brief.rera}
                      onChange={(e) => set("rera", e.target.value)}
                    />
                  </div>
                </div>
                <div className="grid gap-4 md:grid-cols-2">
                  <div>
                    <FieldLabel htmlFor="developer" text="Developer / builder" note="optional" />
                    <input
                      id="developer"
                      className="field"
                      placeholder="e.g. VRS Group"
                      value={brief.developer}
                      onChange={(e) => set("developer", e.target.value)}
                    />
                  </div>
                  <div>
                    <FieldLabel htmlFor="agentRera" text="Your agent RERA number" note="optional · for dealers" />
                    <input
                      id="agentRera"
                      className="field"
                      placeholder="If you are a dealer or channel partner"
                      value={brief.agentRera}
                      onChange={(e) => set("agentRera", e.target.value)}
                    />
                  </div>
                </div>
              </FormBlock>

              <FormBlock letter="B" title="Size & price" hint="Buyers filter by these first.">
                <div>
                  <FieldLabel text={sizeTitle} note="pick one or more" required={brief.ptype === "Plot"} />
                  <div className="flex flex-wrap gap-2">
                    {SIZE_OPTIONS[brief.ptype].map((t) => (
                      <Chip key={t} label={t} on={brief.sizes.includes(t)} onClick={() => toggleList("sizes", t)} />
                    ))}
                  </div>
                </div>
                {brief.ptype === "Villa" ? (
                  <div>
                    <FieldLabel text="Bedrooms" note="pick one or more" />
                    <div className="flex flex-wrap gap-2">
                      {VILLA_BHKS.map((t) => (
                        <Chip key={t} label={t} on={brief.vBhk.includes(t)} onClick={() => toggleList("vBhk", t)} />
                      ))}
                    </div>
                  </div>
                ) : null}

                <div className="grid gap-4 md:grid-cols-4">
                  {brief.ptype === "Flat" || brief.ptype === "Commercial" ? (
                    <>
                      <NumField
                        id="areaFrom"
                        label={brief.ptype === "Flat" ? "Carpet area from (sq ft)" : "Area from (sq ft)"}
                        required={brief.ptype === "Commercial"}
                        placeholder="e.g. 650"
                        value={brief.areaFrom}
                        onChange={(v) => set("areaFrom", v)}
                      />
                      <NumField
                        id="areaTo"
                        label={brief.ptype === "Flat" ? "Carpet area up to (sq ft)" : "Area up to (sq ft)"}
                        placeholder="e.g. 1100"
                        value={brief.areaTo}
                        onChange={(v) => set("areaTo", v)}
                      />
                      {brief.ptype === "Flat" ? (
                        <>
                          <NumField
                            id="builtFrom"
                            label="Built-up area from (sq ft)"
                            placeholder="e.g. 800"
                            value={brief.builtFrom}
                            onChange={(v) => set("builtFrom", v)}
                          />
                          <NumField
                            id="builtTo"
                            label="Built-up area up to (sq ft)"
                            placeholder="e.g. 1350"
                            value={brief.builtTo}
                            onChange={(v) => set("builtTo", v)}
                          />
                          <NumField
                            id="superFrom"
                            label="Super area from (sq ft)"
                            placeholder="e.g. 1000"
                            value={brief.superFrom}
                            onChange={(v) => set("superFrom", v)}
                          />
                          <NumField
                            id="superTo"
                            label="Super area up to (sq ft)"
                            placeholder="e.g. 1600"
                            value={brief.superTo}
                            onChange={(v) => set("superTo", v)}
                          />
                        </>
                      ) : null}
                    </>
                  ) : null}
                  {brief.ptype === "Flat" || brief.ptype === "Villa" ? (
                    <>
                      <NumField
                        id="price"
                        label="Price from (₹ lakh)"
                        required
                        placeholder="e.g. 35"
                        value={brief.price}
                        onChange={(v) => set("price", v)}
                      />
                      <NumField
                        id="priceHigh"
                        label="Price up to (₹ lakh)"
                        placeholder="e.g. 48"
                        value={brief.priceHigh}
                        onChange={(v) => set("priceHigh", v)}
                      />
                    </>
                  ) : null}
                  {brief.ptype === "Plot" || brief.ptype === "Commercial" ? (
                    <>
                      <NumField
                        id="rateFrom"
                        label={brief.ptype === "Plot" ? "Rate from (₹ per gaj)" : "Rate from (₹ per sq ft)"}
                        required
                        placeholder={brief.ptype === "Plot" ? "e.g. 30000" : "e.g. 8000"}
                        value={brief.rateFrom}
                        onChange={(v) => set("rateFrom", v)}
                      />
                      <NumField
                        id="rateTo"
                        label={brief.ptype === "Plot" ? "Rate up to (₹ per gaj)" : "Rate up to (₹ per sq ft)"}
                        placeholder={brief.ptype === "Plot" ? "e.g. 40000" : "e.g. 12000"}
                        value={brief.rateTo}
                        onChange={(v) => set("rateTo", v)}
                      />
                    </>
                  ) : null}
                </div>
                <p className="-mt-2 text-xs text-ink-mute">
                  Leave “up to” empty if there is only one size or price. “Up to” must not be lower than “from”.
                </p>
                {(brief.ptype === "Plot" || brief.ptype === "Commercial") && desc.fromLakh > 0 ? (
                  <p className="rounded-xl bg-white p-3 text-sm">Total price works out to {desc.priceRange}.</p>
                ) : null}
                {desc.rangeError ? (
                  <p role="alert" className="rounded-xl bg-red-50 p-3 text-sm text-red-800">
                    <strong>Check the range.</strong> {desc.rangeError}
                  </p>
                ) : null}

                {brief.ptype !== "Flat" ? (
                  <div>
                    <p className="label">Show area in the ad as</p>
                    <div className="flex flex-wrap gap-2">
                      {(["Gaj", "Sq ft", "Both"] as const).map((u) => (
                        <Chip key={u} label={u} on={brief.areaShow === u} onClick={() => set("areaShow", u)} />
                      ))}
                    </div>
                  </div>
                ) : null}

                <details className="rounded-xl border border-ink/15 bg-white p-3">
                  <summary className="cursor-pointer select-none text-sm font-semibold text-signal-dim">
                    ⇄ Convert gaj, marla, kanal, sq ft and sq m
                  </summary>
                  <div className="mt-3 space-y-3">
                    <p className="text-xs text-ink-mute">
                      A calculator for reference. Type the result into the fields above.
                    </p>
                    <div className="flex flex-wrap items-end gap-3">
                      <div className="w-36">
                        <label className="label" htmlFor="convVal">
                          Area
                        </label>
                        <input
                          id="convVal"
                          type="number"
                          min={0}
                          className="field"
                          value={convVal}
                          onChange={(e) => setConvVal(e.target.value)}
                        />
                      </div>
                      <div className="flex flex-wrap gap-2">
                        {(Object.keys(AREA_UNITS) as AreaUnit[]).map((u) => (
                          <Chip key={u} label={u} on={convUnit === u} onClick={() => setConvUnit(u)} />
                        ))}
                      </div>
                    </div>
                    <div className="grid grid-cols-2 gap-2 md:grid-cols-5">
                      {(Object.keys(AREA_UNITS) as AreaUnit[]).map((u) => (
                        <div key={u} className="rounded-lg border border-ink/10 bg-white px-3 py-2">
                          <p className="text-xs text-ink-mute">{u === "Gaj" ? "Gaj (sq yd)" : u}</p>
                          <p className="text-base font-extrabold">{fmtConv(converted[u])}</p>
                        </div>
                      ))}
                    </div>
                    <p className="text-xs text-ink-mute">
                      1 gaj = 1 sq yard = 9 sq ft. 1 marla = 272.25 sq ft. 1 kanal = 20 marla. Marla size can differ by
                      area, so check local records.
                    </p>
                  </div>
                </details>
              </FormBlock>

              <FormBlock
                letter="C"
                title="Status & offer"
                hint="An offer with an end date gives buyers a reason to act now."
              >
                <div>
                  <p className="label">{brief.ptype === "Plot" ? "Project status" : "Possession status"}</p>
                  <div className="flex flex-wrap gap-2">
                    {(brief.ptype === "Plot" ? STATUSES_PLOT : STATUSES).map((t) => (
                      <Chip
                        key={t}
                        label={t}
                        on={brief.status === t}
                        onClick={() => {
                          set("status", t);
                          const sug = suggestObjective({
                            status: t,
                            offer: brief.offer,
                            ptype: brief.ptype,
                          });
                          set("goalAiSuggested", sug);
                        }}
                      />
                    ))}
                  </div>
                </div>
                {brief.status === "Pre-launch" && !brief.rera.trim() ? (
                  <p className="rounded-xl bg-amber-50 p-3 text-sm text-amber-900">
                    <strong>Tip:</strong> For pre-launch projects, add the RERA number if you have one. Collecting leads
                    before registration can break RERA rules, so check with your builder.
                  </p>
                ) : null}

                <div className="grid gap-4 md:grid-cols-3">
                  <div className="md:col-span-2">
                    <FieldLabel htmlFor="offer" text="Special offer" note="optional" />
                    <input
                      id="offer"
                      className="field"
                      placeholder="e.g. Free registry"
                      value={brief.offer}
                      onChange={(e) => {
                        set("offer", e.target.value);
                        const sug = suggestObjective({
                          status: brief.status,
                          offer: e.target.value,
                          ptype: brief.ptype,
                        });
                        set("goalAiSuggested", sug);
                      }}
                    />
                  </div>
                  <div>
                    <FieldLabel htmlFor="offerEnd" text="Offer valid till" note="optional" />
                    <input
                      id="offerEnd"
                      type="date"
                      className="field"
                      value={brief.offerEnd}
                      onChange={(e) => set("offerEnd", e.target.value)}
                    />
                  </div>
                </div>
              </FormBlock>

              <FormBlock
                letter="D"
                title="Nearby places & amenities"
                hint="Shown in the ad as 📍 and ✨ lines. The ad's target area is picked on the map in step 3."
              >
                <div>
                  <FieldLabel
                    htmlFor="landmarks"
                    text="Nearby landmarks"
                    note={`optional · up to 3, separated by commas · ${Math.min(landmarkCount, 3)}/3`}
                  />
                  <input
                    id="landmarks"
                    className="field"
                    placeholder="e.g. Highway, Govt. school, Bus stand"
                    value={brief.landmarks}
                    onChange={(e) => set("landmarks", e.target.value)}
                  />
                  {landmarkCount > 3 ? (
                    <p className="mt-1 text-xs text-warn">Only the first 3 landmarks go into the ad.</p>
                  ) : null}
                </div>
                <div>
                  <FieldLabel
                    text="Verified amenities & selling points"
                    note={`optional · up to 3 · ${brief.feats.length}/3 selected`}
                  />
                  <div className="flex flex-wrap gap-2">
                    {FEATURES_BY_TYPE[brief.ptype].map((t) => (
                      <Chip
                        key={t}
                        label={t}
                        on={brief.feats.includes(t)}
                        disabled={!brief.feats.includes(t) && brief.feats.length >= 3}
                        onClick={() => toggleFeat(t)}
                      />
                    ))}
                  </div>
                  {brief.feats.length >= 3 ? (
                    <p className="mt-1 text-xs text-ink-mute">3 selected. Remove one to pick another.</p>
                  ) : null}
                </div>
              </FormBlock>
            </>
          ) : null}

          {step === 2 ? (
            <>
              <div className="rounded-xl bg-mist/70 p-4 text-sm">
                <p className="font-semibold">AI recommendation</p>
                <p className="mt-1 text-ink-mute">
                  Based on possession and offers: <strong>{brief.goalAiSuggested}</strong>. You can
                  override below — AI never locks the objective.
                </p>
                <button
                  type="button"
                  className="mt-2 text-sm font-semibold text-signal-dim"
                  onClick={() => set("goal", brief.goalAiSuggested)}
                >
                  Use recommendation
                </button>
              </div>
              <div>
                <p className="label">Campaign objective</p>
                <div className="flex flex-wrap gap-2">
                  {OBJECTIVE_GOALS.map((t) => (
                    <Chip key={t} label={t} on={brief.goal === t} onClick={() => set("goal", t)} />
                  ))}
                </div>
                <p className="mt-2 text-sm text-ink-mute">{pack.goalHint}</p>
              </div>
              <div>
                <p className="label">Who is the buyer (pick one or more)</p>
                <div className="flex flex-wrap gap-2">
                  {BUYERS.map((t) => (
                    <Chip key={t} label={t} on={buyersOf(brief).includes(t)} onClick={() => toggleBuyer(t)} />
                  ))}
                </div>
              </div>
            </>
          ) : null}

          {step === 3 ? (
            <>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <h2 className="font-display text-xl font-semibold">Audience & location</h2>
                  <p className="text-sm text-ink-mute">
                    {regions.length
                      ? "Ads show to people in these areas. The first location is the city named in your ad. Add more areas only if you want them."
                      : "Search for the city or locality where you want buyers, then add it. The first location is the city named in your ad."}
                  </p>
                </div>
              </div>
              <AudienceMapEditor
                regions={regions}
                onChange={setRegions}
                defaultRadiusKm={brief.radius || 5}
                cityHint={brief.city || "your area"}
                saveStatus={audienceSaveStatus}
              />
              <WizardAudienceFields
                orgId={orgId}
                token={token}
                value={normalizeAudienceDemographics(brief)}
                onChange={(next) =>
                  setBrief((b) => ({
                    ...b,
                    ageMin: next.ageMin,
                    ageMax: next.ageMax,
                    gender: next.gender,
                    incomeBracket: next.incomeBracket,
                    detailedTargeting: next.detailedTargeting,
                  }))
                }
              />
            </>
          ) : null}

          {step === 4 ? (
            <>
              <div>
                <p className="label">Budget type</p>
                <div className="flex flex-wrap gap-2">
                  <Chip
                    label="Daily budget"
                    on={brief.budgetType === "daily"}
                    onClick={() => set("budgetType", "daily")}
                  />
                  <Chip
                    label="Lifetime budget"
                    on={brief.budgetType === "lifetime"}
                    onClick={() => set("budgetType", "lifetime")}
                  />
                </div>
              </div>
              <div>
                <label className="label" htmlFor="budget">
                  {brief.budgetType === "daily" ? "Daily budget" : "Lifetime budget"} (₹)
                </label>
                <div className="flex flex-wrap items-end gap-3">
                  <div className="flex items-center gap-2">
                    <span className="text-lg font-bold">₹</span>
                    <input
                      id="budget"
                      type="number"
                      min={500}
                      step={100}
                      className="field w-36"
                      value={brief.budget}
                      onChange={(e) => set("budget", Number(e.target.value) || 0)}
                    />
                  </div>
                  <input
                    type="range"
                    min={500}
                    max={brief.budgetType === "lifetime" ? 150000 : 5000}
                    step={100}
                    value={Math.min(
                      brief.budgetType === "lifetime" ? 150000 : 5000,
                      Math.max(500, brief.budget),
                    )}
                    onChange={(e) => set("budget", Number(e.target.value))}
                    className="w-full max-w-md accent-signal"
                  />
                </div>
                <p className="mt-2 text-sm text-ink-mute">
                  Currency: {brief.currency}. Estimates below are planning guides — not guaranteed
                  performance.
                </p>
              </div>
              <div className="grid gap-4 md:grid-cols-2">
                <fieldset>
                  <legend className="label">Start</legend>
                  <div className="grid grid-cols-[3fr_2fr] gap-2">
                    <input
                      id="start"
                      type="date"
                      aria-label="Start date"
                      className="field"
                      value={brief.startDate}
                      onChange={(e) => set("startDate", e.target.value)}
                    />
                    <input
                      id="startTime"
                      type="time"
                      aria-label="Start time"
                      className="field"
                      value={brief.startTime}
                      onChange={(e) => set("startTime", e.target.value)}
                    />
                  </div>
                </fieldset>
                <fieldset>
                  <legend className="label">End {brief.budgetType === "daily" ? "(optional)" : ""}</legend>
                  <div className="grid grid-cols-[3fr_2fr] gap-2">
                    <input
                      id="end"
                      type="date"
                      aria-label="End date"
                      className="field"
                      value={brief.endDate}
                      onChange={(e) => set("endDate", e.target.value)}
                    />
                    <input
                      id="endTime"
                      type="time"
                      aria-label="End time"
                      className="field"
                      disabled={!brief.endDate}
                      value={brief.endTime}
                      onChange={(e) => set("endTime", e.target.value)}
                    />
                  </div>
                </fieldset>
              </div>
              <p className="-mt-3 text-xs text-ink-mute">
                Times are India time (IST). The campaign is created paused; it runs in this window once you
                activate it.
              </p>
              {schedule.error ? (
                <p role="alert" className="rounded-xl bg-danger/10 px-3 py-2 text-sm font-semibold text-danger">
                  {schedule.error}
                </p>
              ) : schedule.note ? (
                <p className="text-sm text-ink-mute">{schedule.note}</p>
              ) : null}
              <div>
                <label className="label" htmlFor="cname">
                  Campaign name
                </label>
                <input
                  id="cname"
                  className="field"
                  value={brief.campaignName || pack.campaignName}
                  onChange={(e) => set("campaignName", e.target.value)}
                />
              </div>
              <LeadDestinationChoice
                value={brief.leadDestination}
                onChange={(d) => set("leadDestination", d)}
                greeting={brief.waGreeting}
                onGreeting={(g) => set("waGreeting", g)}
                questions={brief.waQuestions}
                onQuestions={(q) => set("waQuestions", q)}
                project={brief.project}
              />
              <div>
                <label className="label" htmlFor="wa">
                  Your WhatsApp number
                </label>
                <input
                  id="wa"
                  className="field max-w-md"
                  placeholder="+91 98765 43210"
                  inputMode="tel"
                  autoComplete="tel"
                  aria-describedby="wa-help"
                  aria-invalid={waPhoneInvalid || undefined}
                  value={brief.waPhone}
                  onChange={(e) => set("waPhone", e.target.value)}
                />
                {waPhoneInvalid ? (
                  <p id="wa-help" role="alert" className="mt-1 text-sm font-semibold text-danger">
                    Enter a mobile number with country code, e.g. +91 98765 43210.
                  </p>
                ) : (
                  <p id="wa-help" className="mt-1 text-xs text-ink-mute">
                    {brief.leadDestination === "whatsapp"
                      ? "Use the number linked to your Facebook Page."
                      : brief.leadDestination === "instant_form"
                        ? "After someone sends the form, its thank-you screen shows a “Chat on WhatsApp” button for this number. The lead is saved in LeadOrbit either way."
                        : "After someone fills in the lead form, they see a “Chat with us on WhatsApp” button for this number. The lead is saved in LeadOrbit either way."}
                  </p>
                )}
              </div>
              <div>
                <p className="label">Calling hours</p>
                <div className="flex flex-wrap gap-2">
                  {HOURS.map((t) => (
                    <Chip key={t} label={t} on={brief.hours === t} onClick={() => set("hours", t)} />
                  ))}
                </div>
              </div>
              <Chip
                label="Auto WhatsApp reply within 2 minutes"
                on={brief.waOn}
                onClick={() => set("waOn", !brief.waOn)}
              />
            </>
          ) : null}

          {step === 5 ? (
            <>
              <div>
                <h2 className="font-display text-2xl font-bold">Creative studio</h2>
                <p className="mt-1 text-sm text-ink-mute">
                  One creative per campaign. Pick how you want to make it, then check the preview.
                </p>
              </div>

              <div className="grid gap-3 md:grid-cols-3" role="radiogroup" aria-label="How to make the creative">
                {CREATIVE_OPTIONS.map((o, i) => {
                  const on = creative.mode === o.mode;
                  return (
                    <button
                      key={o.mode}
                      type="button"
                      role="radio"
                      aria-checked={on}
                      disabled={!o.available}
                      onClick={() => setCreative((c) => ({ ...c, mode: o.mode }))}
                      className={clsx(
                        "rounded-2xl border-2 p-4 text-left transition md:p-5",
                        on ? "border-signal-dim bg-signal/10" : "border-ink/10 bg-white",
                        o.available ? "hover:border-signal/50" : "cursor-not-allowed opacity-60",
                      )}
                    >
                      <p className="text-xs font-bold uppercase tracking-wide text-signal-dim">
                        Option {i + 1}
                        {o.available ? null : (
                          <span className="ml-2 rounded-full bg-ink/10 px-2 py-0.5 text-[10px] text-ink-mute">
                            Coming next
                          </span>
                        )}
                      </p>
                      <p className="mt-1 text-lg font-bold">{o.title}</p>
                      <p className="mt-1 text-sm text-ink-mute">{o.body}</p>
                    </button>
                  );
                })}
              </div>

              <div className="grid items-start gap-6 xl:grid-cols-[minmax(0,1fr)_minmax(300px,420px)]">
                {/* Preview first on phones: it is what the customer is designing. */}
                <div className="order-first xl:order-last xl:sticky xl:top-6">
                  <AdPreview
                    {...adPreviewProps}
                    placement={creative.placement}
                    onPlacementChange={(p) => setCreative((c) => ({ ...c, placement: p }))}
                    busyLabel={mediaBusy || undefined}
                  />
                </div>

                <div className="min-w-0 space-y-6">
                  {creative.mode === "template" ? (
                    <div className="flex gap-2" role="radiogroup" aria-label="Photo or video">
                      {(
                        [
                          ["image", "Photo ad"],
                          ["video", "Video Reel"],
                        ] as const
                      ).map(([k, label]) => (
                        <button
                          key={k}
                          type="button"
                          role="radio"
                          aria-checked={creative.mediaKind === k}
                          disabled={Boolean(mediaBusy)}
                          onClick={() => setCreative((c) => ({ ...c, mediaKind: k }))}
                          className={clsx(
                            "rounded-full border-2 px-4 py-1.5 text-sm font-semibold",
                            creative.mediaKind === k ? "border-signal-dim bg-signal/10 text-signal-dim" : "border-ink/15",
                          )}
                        >
                          {label}
                        </button>
                      ))}
                    </div>
                  ) : null}
                  {creative.mode === "template" && creative.mediaKind === "video" ? (
                    <ReelMaker
                      orgId={orgId}
                      token={token}
                      propertyId={brief.propertyId || undefined}
                      brief={brief}
                      attachedUrl={
                        creative.media?.kind === "video" && mediaUrls?.id === creative.media.mediaId
                          ? mediaUrls.url
                          : undefined
                      }
                      attachedPoster={mediaUrls?.id === creative.media?.mediaId ? mediaUrls?.posterUrl : undefined}
                      onBusyChange={setMediaBusy}
                      onUploaded={(m, url, posterUrl) => {
                        setMediaUrls({ id: m.mediaId, url, posterUrl });
                        setCreative((c) => ({ ...c, mode: "template", mediaKind: "video", media: m, placement: "story_9_16" }));
                      }}
                    />
                  ) : creative.mode === "template" ? (
                    <AdImageMaker
                      orgId={orgId}
                      token={token}
                      propertyId={brief.propertyId || undefined}
                      brief={brief}
                      headline={preview.headline}
                      copyName={`your “${preview.tag}” ad text`}
                      edits={creative.imageText}
                      onEditsChange={(e) => setCreative((c) => ({ ...c, imageText: e }))}
                      attachedUrl={
                        creative.media?.kind === "image" && mediaUrls?.id === creative.media.mediaId
                          ? mediaUrls.url
                          : undefined
                      }
                      onBusyChange={setMediaBusy}
                      onUploaded={(m, url) => {
                        setMediaUrls({ id: m.mediaId, url });
                        setCreative((c) => ({ ...c, mode: "template", mediaKind: "image", media: m, placement: "feed_4_5" }));
                      }}
                    />
                  ) : (
                  <CreativeUploader
                    orgId={orgId}
                    token={token}
                    propertyId={brief.propertyId || undefined}
                    kind={creative.mediaKind}
                    media={creative.media}
                    mediaUrl={mediaUrls?.id === creative.media?.mediaId ? mediaUrls?.url : undefined}
                    posterUrl={mediaUrls?.id === creative.media?.mediaId ? mediaUrls?.posterUrl : undefined}
                    placement={creative.placement}
                    placementMode={creative.placementMode}
                    onKindChange={(k) => setCreative((c) => ({ ...c, mediaKind: k }))}
                    onUploaded={(m, url, posterUrl) => {
                      setMediaUrls({ id: m.mediaId, url, posterUrl });
                      setCreative((c) => ({
                        ...c,
                        mediaKind: m.kind,
                        media: m,
                        // Preview in the frame that fits the file (landscape → 1.91:1, tall → Story).
                        placement: m.width && m.height ? suggestPlacement(m.width, m.height) : c.placement,
                      }));
                    }}
                    onRemove={() => {
                      setCreative((c) => ({ ...c, media: null }));
                      setMediaUrls(null);
                    }}
                    onBusyChange={setMediaBusy}
                  />
                  )}

                  {creative.media?.kind === "video" ? (
                    <VideoPlacementChoice
                      value={creative.placementMode}
                      media={creative.media}
                      primaryText={preview.primaryText}
                      instagram={metaInstagram}
                      disabled={Boolean(mediaBusy)}
                      onChange={(m) =>
                        setCreative((c) => ({
                          ...c,
                          placementMode: m,
                          // Show the full-screen Reel frame when choosing Reels.
                          placement: m === "reels" ? "story_9_16" : c.placement,
                        }))
                      }
                    />
                  ) : null}

                  {token ? (
                    <StudioAssetPicker
                      orgId={orgId}
                      token={token}
                      propertyId={brief.propertyId || undefined}
                      selectedStudioAssetId={creative.media?.studioAssetId}
                      onBusyChange={setMediaBusy}
                      onSelected={(m, previewUrl) => {
                        setCreative((c) => ({
                          ...c,
                          mode: "upload",
                          mediaKind: m.kind,
                          media: m,
                        }));
                        if (previewUrl) {
                          setMediaUrls({ id: m.mediaId, url: previewUrl });
                        } else {
                          setMediaUrls(null);
                        }
                      }}
                    />
                  ) : null}

                  {creative.media?.studioAssetId ? (
                    <p className="rounded-xl bg-mist/80 px-3 py-2 text-xs font-semibold text-signal-dim">
                      Using approved Studio creative (exported media ready for Meta publish).
                    </p>
                  ) : null}

                  <div>
                    <p className="label">Tone of the copy</p>
                    <div className="flex flex-wrap gap-2">
                      {COPY_TONES.map((t) => (
                        <Chip
                          key={t.id}
                          label={t.label}
                          on={normalizeTone(brief.creativeTone) === t.id}
                          onClick={() => {
                            set("creativeTone", t.id);
                            setSelectedVariant(t.variant);
                          }}
                        />
                      ))}
                    </div>
                  </div>

                  <WizardAdCopyEditor
                    generated={generatedPreview}
                    shown={preview}
                    edits={brief.copyEdits?.[selectedVariant]}
                    onChange={(field, value) =>
                      set(
                        "copyEdits",
                        patchCopyEdit(brief, selectedVariant, field, value, generatedPreview[field]),
                      )
                    }
                    onReset={() => set("copyEdits", clearCopyEdits(brief, selectedVariant))}
                  />
                </div>
              </div>
            </>
          ) : null}

          <div className="flex flex-wrap items-center justify-between gap-3 border-t border-ink/10 pt-5">
            <button
              type="button"
              className="btn-ghost"
              disabled={step === 1}
              onClick={() => setStep((s) => Math.max(1, s - 1))}
            >
              Back
            </button>
            <div className="flex flex-wrap items-center justify-end gap-2">
              <span
                role="status"
                aria-live="polite"
                className={clsx(
                  "text-xs font-semibold",
                  draftStatus === "error" ? "text-danger" : draftStatus === "saved" ? "text-signal-dim" : "text-ink-mute",
                )}
              >
                {draftStatus === "saving"
                  ? "Saving…"
                  : draftStatus === "saved"
                    ? `✓ Draft saved${savedAt ? ` at ${savedAt}` : ""}`
                    : draftStatus === "error"
                      ? "Not saved — retry"
                      : ""}
              </span>
              <button type="button" className="btn-ghost" disabled={busy} onClick={() => persistDraft()}>
                Save draft
              </button>
              {step < 5 ? (
                <button
                  type="button"
                  className="btn-signal"
                  disabled={!canContinue}
                  onClick={() => {
                    void persistDraft(true);
                    goToStep(Math.min(6, step + 1));
                  }}
                >
                  Continue
                </button>
              ) : (
                <button
                  type="button"
                  className="btn-signal"
                  disabled={!!mediaBusy || reelsBlocks.length > 0}
                  title={reelsBlocks[0]?.text}
                  onClick={() => {
                    void persistDraft(true);
                    setPhase("review");
                    setStep(6);
                    window.scrollTo({ top: 0, behavior: "smooth" });
                  }}
                >
                  Continue to review →
                </button>
              )}
            </div>
            {step === 1 && step1Missing.length ? (
              <p className="w-full text-right text-xs text-ink-mute">To continue, add: {step1Missing.join(", ")}.</p>
            ) : null}
          </div>
        </div>

        {step === 3 || step === 5 ? null : (
        <aside className="w-full min-w-0 space-y-4 xl:sticky xl:top-6">
          <div className="panel space-y-3 p-4">
            <div className="flex items-baseline justify-between gap-2">
              <p className="label mb-0">Live ad preview</p>
              <p className="text-xs text-ink-mute">Updates as you type</p>
            </div>
            <AdPreview
              {...adPreviewProps}
              placement="feed_1_1"
              emptyTitle={creative.media ? adPreviewProps.emptyTitle : "Add a photo in step 5"}
            />
            {!brief.rera.trim() ? (
              <p className="rounded-lg bg-mist/70 px-3 py-2 text-xs text-ink-mute">
                Tip: add the project RERA number. It appears in the ad and builds buyer trust.
              </p>
            ) : null}
          </div>

          <div className="panel space-y-3 p-4">
            <p className="label">Generated for you</p>
            <div>
              <p className="text-xs text-ink-mute">Campaign name · you can edit it in step 4</p>
              <p className="text-sm font-semibold">{brief.campaignName || pack.campaignName}</p>
            </div>
            <div>
              <p className="text-xs text-ink-mute">Audience · picked on the map in step 3</p>
              <p className="text-sm font-semibold">
                {regions.length
                  ? `${regions.length} mapped region(s)`
                  : "No location yet (pick one in step 3)"}
              </p>
              <p className="text-xs text-ink-mute">{audienceDemographicsLine(brief)}</p>
            </div>
            <div className="rounded-xl bg-mist/70 p-3">
              <p className="text-xs font-bold uppercase tracking-wide text-ink-mute">
                Estimate (not a promise)
              </p>
              <p className="mt-1 text-lg font-bold">
                {pack.leadsLow}–{pack.leadsHigh} leads / month
              </p>
              <p className="mt-1 text-xs text-ink-mute">{pack.cplText}</p>
            </div>
          </div>
        </aside>
        )}
      </div>
    </div>
  );
}

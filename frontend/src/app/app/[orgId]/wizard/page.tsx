"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner } from "@/components/ui";
import { AudienceMapEditor } from "@/components/audience/AudienceMapEditor";
import {
  AudienceFeatureCollection,
  AudienceRegion,
  defaultCityRegions,
  displayRadius,
  fcFromRegions,
  regionsFromFc,
  seedPuneDemoRegions,
} from "@/lib/audienceRegions";
import type { Property } from "@/lib/types";
import {
  AREA_UNITS,
  AreaUnit,
  BUYERS,
  buyersOf,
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
  LANGS,
  PROPERTY_TYPES,
  STATUSES,
  WIZARD_STEPS,
  WizardBrief,
  buildPack,
  defaultBrief,
  formatDisplayRange,
  storageKey,
  suggestObjective,
} from "@/lib/campaignWizard";

function NumField({
  id,
  label,
  value,
  onChange,
}: {
  id: string;
  label: string;
  value: string;
  onChange: (v: string) => void;
}) {
  return (
    <div>
      <label className="label" htmlFor={id}>
        {label}
      </label>
      <input id={id} type="number" min={0} className="field" value={value} onChange={(e) => onChange(e.target.value)} />
    </div>
  );
}
import clsx from "clsx";

type Phase = "questions" | "review" | "done";

function Chip({
  label,
  on,
  onClick,
}: {
  label: string;
  on: boolean;
  onClick: () => void;
}) {
  return (
    <button
      type="button"
      aria-pressed={on}
      onClick={onClick}
      className={clsx(
        "h-[42px] rounded-full border px-4 text-sm font-semibold transition",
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
        active ? "border-signal-dim bg-white shadow-sm" : "border-ink/15 bg-mist/80",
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
      <span className="hidden text-[13px] font-bold sm:inline">{label}</span>
    </div>
  );
}

const OBJECTIVE_GOALS = GOALS.filter(
  (g) =>
    ![
      "Get leads",
      "Site visits",
      "Launch awareness",
      "Clear inventory",
    ].includes(g),
);

export default function CampaignWizardPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [brief, setBrief] = useState<WizardBrief>(defaultBrief);
  const [step, setStep] = useState(1);
  const [phase, setPhase] = useState<Phase>("questions");
  const [selectedVariant, setSelectedVariant] = useState("A");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<Record<string, unknown> | null>(null);
  const [hydrated, setHydrated] = useState(false);
  const [properties, setProperties] = useState<Property[]>([]);
  const [regions, setRegions] = useState<AudienceRegion[]>([]);
  const [draftId, setDraftId] = useState("");
  const [aiConfigured, setAiConfigured] = useState<boolean | null>(null);
  const [creativeNote, setCreativeNote] = useState("");
  const [audienceSaveStatus, setAudienceSaveStatus] = useState<
    "idle" | "saving" | "saved" | "error"
  >("idle");
  const draftSaveSeq = useRef(0);
  const draftIdRef = useRef(draftId);
  draftIdRef.current = draftId;

  useEffect(() => {
    try {
      const raw = sessionStorage.getItem(storageKey(orgId));
      if (raw) {
        const parsed = JSON.parse(raw) as {
          brief?: WizardBrief;
          step?: number;
          draftId?: string;
        };
        if (parsed.brief) setBrief({ ...defaultBrief(), ...parsed.brief });
        if (parsed.step) setStep(Math.min(6, Math.max(1, parsed.step)));
        if (parsed.draftId) setDraftId(parsed.draftId);
        if (parsed.brief?.audienceJson) {
          try {
            const fc = JSON.parse(parsed.brief.audienceJson) as AudienceFeatureCollection;
            setRegions(regionsFromFc(fc));
          } catch {
            /* ignore */
          }
        }
      }
    } catch {
      /* ignore */
    }
    setHydrated(true);
  }, [orgId]);

  useEffect(() => {
    if (!hydrated) return;
    const audienceJson = JSON.stringify(fcFromRegions(regions));
    const next = { ...brief, audienceJson };
    sessionStorage.setItem(storageKey(orgId), JSON.stringify({ brief: next, step, draftId }));
  }, [brief, step, orgId, hydrated, regions, draftId]);

  // Debounced remote draft autosave (prevents stale overwrites via seq token).
  useEffect(() => {
    if (!hydrated || !token || step !== 3) return;
    const seq = ++draftSaveSeq.current;
    setAudienceSaveStatus("saving");
    const timer = window.setTimeout(() => {
      void (async () => {
        try {
          const audienceJson = JSON.stringify(fcFromRegions(regions));
          const briefPayload = { ...brief, audienceJson };
          const saved = await api<Record<string, unknown>>(`/api/v1/orgs/${orgId}/campaign-drafts`, {
            method: "PUT",
            token,
            body: {
              id: draftIdRef.current || undefined,
              propertyId: brief.propertyId,
              title: brief.campaignName || brief.project,
              step,
              briefJson: JSON.stringify(briefPayload),
              audienceJson,
              creativeJson: JSON.stringify({
                tone: brief.creativeTone,
                autoCreative: brief.autoCreative,
              }),
            },
          });
          if (seq !== draftSaveSeq.current) return;
          if (saved.id) setDraftId(String(saved.id));
          setAudienceSaveStatus("saved");
        } catch {
          if (seq !== draftSaveSeq.current) return;
          setAudienceSaveStatus("error");
        }
      })();
    }, 900);
    return () => window.clearTimeout(timer);
  }, [regions, hydrated, token, orgId, step, brief]);

  useEffect(() => {
    if (!token) return;
    api<{ items: Property[] }>(`/api/v1/orgs/${orgId}/properties`, { token })
      .then((r) => setProperties(r.items || []))
      .catch(() => setProperties([]));
    api<{ configured: boolean }>(`/api/v1/orgs/${orgId}/ai/status`, { token })
      .then((s) => setAiConfigured(s.configured))
      .catch(() => setAiConfigured(false));
    api<Record<string, unknown>>(`/api/v1/orgs/${orgId}/campaign-drafts/latest`, { token })
      .then((d) => {
        if (d.empty) return;
        if (d.id) setDraftId(String(d.id));
        if (typeof d.briefJson === "string" && d.briefJson !== "{}") {
          try {
            const remote = JSON.parse(String(d.briefJson)) as WizardBrief;
            setBrief((b) => ({ ...b, ...remote }));
          } catch {
            /* ignore */
          }
        }
        if (typeof d.audienceJson === "string") {
          try {
            setRegions(regionsFromFc(JSON.parse(String(d.audienceJson)) as AudienceFeatureCollection));
          } catch {
            /* ignore */
          }
        }
        if (typeof d.step === "number") setStep(Math.min(6, Math.max(1, d.step)));
      })
      .catch(() => {
        /* drafts optional */
      });
  }, [orgId, token]);

  const pack = useMemo(() => buildPack(brief), [brief]);
  const preview = pack.variants.find((v) => v.id === selectedVariant) || pack.variants[0];

  function set<K extends keyof WizardBrief>(key: K, value: WizardBrief[K]) {
    setBrief((b) => ({ ...b, [key]: value }));
  }

  const [convVal, setConvVal] = useState("200");
  const [convUnit, setConvUnit] = useState<AreaUnit>("Gaj");
  const converted = useMemo(() => convertArea(Number(convVal) || 0, convUnit), [convVal, convUnit]);
  const desc = useMemo(() => describeProperty(brief), [brief]);
  const sizeTitle =
    brief.ptype === "Flat"
      ? "BHK (pick one or more)"
      : brief.ptype === "Plot"
        ? "Plot size in gaj (pick one or more)"
        : brief.ptype === "Villa"
          ? "Plot size in marla / kanal (pick one or more)"
          : "Space type (pick one or more)";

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

  const canContinue =
    step === 1
      ? isBriefReady(brief)
      : step === 2
        ? Boolean(brief.goal)
        : step === 3
          ? regions.length > 0
          : step === 4
            ? brief.budget >= 500
            : true;

  /** Entering step 3 with no regions starts with one default location (the main city). */
  function goToStep(n: number) {
    if (n === 3 && regions.length === 0) {
      setRegions(defaultCityRegions(brief.city, brief.radius));
    }
    setStep(n);
  }

  async function persistDraft(silent = false) {
    if (!token) return;
    setBusy(true);
    setError("");
    try {
      const audienceJson = JSON.stringify(fcFromRegions(regions));
      const briefPayload = { ...brief, audienceJson };
      await api(`/api/v1/orgs/${orgId}/campaign-wizard/draft`, {
        method: "POST",
        token,
        body: { brief: briefPayload },
      });
      const saved = await api<Record<string, unknown>>(`/api/v1/orgs/${orgId}/campaign-drafts`, {
        method: "PUT",
        token,
        body: {
          id: draftId || undefined,
          propertyId: brief.propertyId,
          title: brief.campaignName || brief.project,
          step,
          briefJson: JSON.stringify(briefPayload),
          audienceJson,
          creativeJson: JSON.stringify({ tone: brief.creativeTone, autoCreative: brief.autoCreative }),
        },
      });
      if (saved.id) setDraftId(String(saved.id));
      if (!silent) alert("Draft saved. Audience GeoJSON and answers will restore after reload.");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not save draft");
    } finally {
      setBusy(false);
    }
  }

  async function approveLaunch() {
    if (!token) return;
    setBusy(true);
    setError("");
    try {
      const audienceJson = JSON.stringify(fcFromRegions(regions));
      const primary = regions.find((r) => r.regionType === "radius");
      const res = await api<Record<string, unknown>>(`/api/v1/orgs/${orgId}/campaign-wizard/launch`, {
        method: "POST",
        token,
        body: {
          brief: {
            ...brief,
            audienceJson,
            city: brief.city || primary?.name || "Pune",
            radius: primary?.radiusKm || brief.radius,
          },
          variantId: selectedVariant,
          approve: true,
          approvePolygonConversion: brief.approvePolygonConversion,
        },
        timeoutMs: 60000,
      });
      setResult(res);
      setPhase("done");
      sessionStorage.removeItem(storageKey(orgId));
      window.scrollTo({ top: 0, behavior: "smooth" });
    } catch (err) {
      setError(
        err instanceof ApiError
          ? err.message
          : "Launch failed. Connect Meta (or demo mode) in Meta Connect, then retry.",
      );
    } finally {
      setBusy(false);
    }
  }

  async function generateCreatives() {
    if (!token) return;
    setBusy(true);
    setError("");
    setCreativeNote("");
    try {
      const res = await api<{ items: unknown[]; note: string; aiConfigured?: boolean }>(
        `/api/v1/orgs/${orgId}/creatives/generate`,
        {
          method: "POST",
          token,
          body: {
            propertyName: brief.project,
            location: brief.city,
            tone: brief.creativeTone,
            placement: "facebook_feed",
            variations: 3,
            requireAi: false,
          },
        },
      );
      setCreativeNote(res.note || "Creatives ready");
      set("autoCreative", true);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Creative generation failed");
    } finally {
      setBusy(false);
    }
  }

  if (phase === "done" && result) {
    const launch = (result.launch as Record<string, unknown>) || {};
    const plan = (result.plan as Record<string, unknown>) || {};
    return (
      <div className="animate-rise space-y-6">
        <div>
          <h1 className="font-display text-3xl font-extrabold tracking-tight md:text-4xl">
            Campaign created (paused)
          </h1>
          <p className="mt-2 max-w-2xl text-ink-mute">
            Nothing is spending yet. Open Ads Manager when you are ready, or start collecting leads on
            the landing page.
          </p>
        </div>
        {error ? <ErrorBanner message={error} /> : null}
        <div className="panel grid gap-4 p-6 md:grid-cols-2">
          <div>
            <p className="label">Status</p>
            <p className="text-lg font-semibold">{String(launch.status || result.status || "paused")}</p>
          </div>
          <div>
            <p className="label">Meta campaign</p>
            <p className="font-mono text-sm">{String(launch.metaCampaignId || launch.campaign_id || "—")}</p>
          </div>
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
          <Link className="btn-signal" href={`/app/${orgId}/leads`}>
            Open lead inbox
          </Link>
          <Link className="btn-ghost" href={`/app/${orgId}/campaigns`}>
            View campaigns
          </Link>
          <button
            type="button"
            className="btn-ghost"
            onClick={() => {
              setBrief(defaultBrief());
              setRegions([]);
              setStep(1);
              setPhase("questions");
              setResult(null);
              setSelectedVariant("A");
              setDraftId("");
            }}
          >
            + New campaign
          </button>
        </div>
      </div>
    );
  }

  if (phase === "review" || step === 6) {
    const polyCount = regions.filter((r) => r.regionType === "polygon").length;
    return (
      <div className="animate-rise space-y-6">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <button
              type="button"
              className="mb-3 text-sm font-semibold text-signal-dim"
              onClick={() => {
                setPhase("questions");
                setStep(5);
              }}
            >
              ← Back to creatives
            </button>
            <h1 className="font-display text-3xl font-extrabold tracking-tight md:text-4xl">
              Review & publish
            </h1>
            <p className="mt-2 max-w-2xl text-ink-mute">
              Nothing is live yet. Approving creates everything as PAUSED in Ads Manager.
            </p>
          </div>
        </div>
        {error ? <ErrorBanner message={error} /> : null}

        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
          {[
            ["PROPERTY", brief.project],
            ["OBJECTIVE", brief.goal],
            ["AUDIENCE", `${regions.length} region(s)`],
            ["BUDGET", `₹${brief.budget.toLocaleString("en-IN")} ${brief.budgetType}`],
            ["SCHEDULE", formatDisplayRange(brief.startDate, brief.endDate)],
            ["ESTIMATE (NOT A PROMISE)", `${pack.leadsLow}–${pack.leadsHigh} leads`],
          ].map(([k, v]) => (
            <div key={k} className="panel p-4">
              <p className="label">{k}</p>
              <p className="mt-1 text-sm font-semibold">{v}</p>
            </div>
          ))}
        </div>

        <div className="panel space-y-2 p-5 text-sm">
          <p className="label">Audience regions</p>
          <ul className="list-disc space-y-1 pl-5">
            {regions.map((r) => (
              <li key={r.id}>
                {r.name} —{" "}
                {r.regionType === "radius"
                  ? `${displayRadius(r.radiusKm || 5, r.radiusUnit || "km")} ${r.radiusUnit || "km"} radius @ ${r.center?.lat.toFixed(4) ?? "—"}, ${r.center?.lng.toFixed(4) ?? "—"}`
                  : "custom polygon (LeadOrbit only — Meta needs approved radius conversion)"}
              </li>
            ))}
          </ul>
          {polyCount > 0 ? (
            <div className="mt-3 rounded-xl border border-amber-300 bg-amber-50 p-3">
              <p className="font-semibold text-amber-900">
                {polyCount} polygon(s) cannot be sent directly to Meta
              </p>
              <p className="mt-1 text-amber-900/80">
                LeadOrbit keeps your exact polygon. Meta only supports country/region/city/postal/radius
                locations. Approve a radius approximation only if you accept the trade-off — we never
                convert silently.
              </p>
              <label className="mt-3 flex items-center gap-2 font-semibold">
                <input
                  type="checkbox"
                  checked={brief.approvePolygonConversion}
                  onChange={(e) => set("approvePolygonConversion", e.target.checked)}
                  className="accent-signal"
                />
                I approve converting polygons to approximate radius targeting for Meta
              </label>
            </div>
          ) : null}
        </div>

        <div>
          <p className="label mb-3">Ad variants</p>
          <div className="grid gap-4 lg:grid-cols-3">
            {pack.variants.map((v) => (
              <button
                key={v.id}
                type="button"
                onClick={() => setSelectedVariant(v.id)}
                className={clsx(
                  "panel overflow-hidden text-left transition",
                  selectedVariant === v.id ? "ring-2 ring-signal" : "hover:border-signal/40",
                )}
              >
                <div
                  className="px-4 py-5 text-white"
                  style={{
                    background: `linear-gradient(135deg, ${v.accent}, #12303a)`,
                    minHeight: 96,
                  }}
                >
                  <p className="text-xs font-bold tracking-wide opacity-90">{v.tag}</p>
                  <p className="mt-2 font-display text-lg font-bold leading-snug">{v.headline}</p>
                </div>
                <div className="space-y-2 p-4">
                  <p className="text-sm text-ink-mute">{brief.project}</p>
                  <p className="text-sm leading-relaxed">{v.primaryText}</p>
                  <span className="inline-block rounded-full bg-signal-dim px-3 py-1 text-xs font-bold text-white">
                    {v.callToAction}
                  </span>
                </div>
              </button>
            ))}
          </div>
        </div>

        <div className="flex flex-wrap gap-3">
          <button type="button" className="btn-signal" disabled={busy} onClick={approveLaunch}>
            {busy ? "Creating…" : "Approve and create (paused)"}
          </button>
          <button
            type="button"
            className="btn-ghost"
            onClick={() => {
              setPhase("questions");
              setStep(1);
            }}
          >
            Edit any step
          </button>
          <button type="button" className="btn-ghost" disabled={busy} onClick={() => persistDraft()}>
            Save as draft
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="animate-rise">
      <div className="mb-6">
        <h1 className="font-display text-3xl font-extrabold tracking-tight md:text-[40px] md:leading-tight">
          Campaign Wizard
        </h1>
        <p className="mt-2 max-w-2xl text-base text-ink-mute">
          Six guided steps from property to a PAUSED Meta campaign. Advanced map targeting and AI
          creatives stay optional until you need them.
        </p>
      </div>

      {error ? <ErrorBanner message={error} /> : null}

      <div className="mb-6 flex flex-wrap gap-2">
        {WIZARD_STEPS.map((s) => (
          <button
            key={s.n}
            type="button"
            onClick={() => {
              if (s.n < step || canContinue || s.n === step) goToStep(s.n);
            }}
          >
            <StepPill n={s.n} label={s.label} active={step === s.n} done={step > s.n} />
          </button>
        ))}
      </div>

      <div
        className={clsx(
          "flex flex-wrap items-start gap-6",
          step === 3 && "audience-workspace-full",
        )}
      >
        <div
          className={clsx(
            "panel min-w-0 space-y-6 p-6 md:p-7",
            step === 3 ? "w-full flex-[1_1_100%]" : "flex-[999_1_560px]",
          )}
        >
          {step === 1 ? (
            <>
              <div>
                <p className="label">Select existing property</p>
                {properties.length === 0 ? (
                  <p className="text-sm text-ink-mute">
                    No saved properties yet — fill in the details below, or{" "}
                    <Link className="font-semibold text-signal-dim" href={`/app/${orgId}/properties`}>
                      add a property
                    </Link>
                    .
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
                <p className="label">Property type</p>
                <div className="flex flex-wrap gap-2">
                  {PROPERTY_TYPES.map((t) => (
                    <Chip key={t} label={t} on={brief.ptype === t} onClick={() => changeType(t)} />
                  ))}
                </div>
              </div>
              <div className="grid gap-4 md:grid-cols-2">
                <div>
                  <label className="label" htmlFor="project">
                    Project name
                  </label>
                  <input
                    id="project"
                    className="field"
                    value={brief.project}
                    onChange={(e) => set("project", e.target.value)}
                    required
                  />
                </div>
                <div>
                  <label className="label" htmlFor="rera">
                    RERA number (recommended)
                  </label>
                  <input
                    id="rera"
                    className="field"
                    placeholder="Shown on the ad to build trust"
                    value={brief.rera}
                    onChange={(e) => set("rera", e.target.value)}
                  />
                </div>
              </div>
              <div className="grid gap-4 md:grid-cols-2">
                <div>
                  <label className="label" htmlFor="developer">
                    Developer / builder name
                  </label>
                  <input
                    id="developer"
                    className="field"
                    placeholder="e.g. VRS Group"
                    value={brief.developer}
                    onChange={(e) => set("developer", e.target.value)}
                  />
                </div>
                <div>
                  <label className="label" htmlFor="agentRera">
                    Your agent RERA number (recommended)
                  </label>
                  <input
                    id="agentRera"
                    className="field"
                    placeholder="For dealers and channel partners"
                    value={brief.agentRera}
                    onChange={(e) => set("agentRera", e.target.value)}
                  />
                </div>
              </div>

              <div>
                <p className="label">{sizeTitle}</p>
                <div className="flex flex-wrap gap-2">
                  {SIZE_OPTIONS[brief.ptype].map((t) => (
                    <Chip key={t} label={t} on={brief.sizes.includes(t)} onClick={() => toggleList("sizes", t)} />
                  ))}
                </div>
              </div>
              {brief.ptype === "Villa" ? (
                <div>
                  <p className="label">Bedrooms (pick one or more)</p>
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
                    <NumField id="areaFrom" label={brief.ptype === "Flat" ? "Carpet area from (sq ft)" : "Area from (sq ft)"} value={brief.areaFrom} onChange={(v) => set("areaFrom", v)} />
                    <NumField id="areaTo" label={brief.ptype === "Flat" ? "Carpet area up to (sq ft)" : "Area up to (sq ft)"} value={brief.areaTo} onChange={(v) => set("areaTo", v)} />
                  </>
                ) : null}
                {brief.ptype === "Flat" || brief.ptype === "Villa" ? (
                  <>
                    <NumField id="price" label="Price from (₹ lakh)" value={brief.price} onChange={(v) => set("price", v)} />
                    <NumField id="priceHigh" label="Price up to (₹ lakh)" value={brief.priceHigh} onChange={(v) => set("priceHigh", v)} />
                  </>
                ) : null}
                {brief.ptype === "Plot" || brief.ptype === "Commercial" ? (
                  <>
                    <NumField id="rateFrom" label={brief.ptype === "Plot" ? "Rate from (₹ per gaj)" : "Rate from (₹ per sq ft)"} value={brief.rateFrom} onChange={(v) => set("rateFrom", v)} />
                    <NumField id="rateTo" label={brief.ptype === "Plot" ? "Rate up to (₹ per gaj)" : "Rate up to (₹ per sq ft)"} value={brief.rateTo} onChange={(v) => set("rateTo", v)} />
                  </>
                ) : null}
              </div>
              {brief.ptype === "Plot" || brief.ptype === "Commercial" ? (
                <p className="rounded-xl bg-mist/70 p-3 text-sm">Total price works out to {desc.priceRange}.</p>
              ) : null}
              {desc.rangeError ? (
                <p className="rounded-xl bg-red-50 p-3 text-sm text-red-800">
                  <strong>Check the range.</strong> {desc.rangeError}
                </p>
              ) : null}

              <div className="space-y-3 rounded-xl border border-ink/10 bg-mist/40 p-4">
                <p className="label mb-0">Area converter (gaj, sq ft, sq m, marla, kanal)</p>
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
                <p className="text-xs text-ink-mute">
                  1 gaj = 1 sq yard = 9 sq ft. 1 marla = 272.25 sq ft. 1 kanal = 20 marla. Marla size can differ by area, so check local records.
                </p>
              </div>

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
                        const sug = suggestObjective({ status: t, offer: brief.offer, ptype: brief.ptype });
                        set("goalAiSuggested", sug);
                      }}
                    />
                  ))}
                </div>
              </div>
              {brief.status === "Pre-launch" && !brief.rera.trim() ? (
                <p className="rounded-xl bg-amber-50 p-3 text-sm text-amber-900">
                  <strong>Tip:</strong> For pre-launch projects, add the RERA number if you have one. Collecting leads before registration can break RERA rules, so check with your builder.
                </p>
              ) : null}

              <div className="grid gap-4 md:grid-cols-3">
                <div className="md:col-span-2">
                  <label className="label" htmlFor="offer">
                    Special offer (optional)
                  </label>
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
                  <label className="label" htmlFor="offerEnd">
                    Offer valid till
                  </label>
                  <input
                    id="offerEnd"
                    type="date"
                    className="field"
                    value={brief.offerEnd}
                    onChange={(e) => set("offerEnd", e.target.value)}
                  />
                </div>
              </div>
              <div>
                <label className="label" htmlFor="landmarks">
                  Nearby landmarks (up to 3)
                </label>
                <input
                  id="landmarks"
                  className="field"
                  placeholder="e.g. Highway, Govt. school, Bus stand"
                  value={brief.landmarks}
                  onChange={(e) => set("landmarks", e.target.value)}
                />
              </div>
              <div>
                <label className="label" htmlFor="city1">
                  City / locality
                </label>
                <input
                  id="city1"
                  className="field max-w-md"
                  value={brief.city}
                  onChange={(e) => set("city", e.target.value)}
                />
              </div>
              <div>
                <p className="label">Verified amenities & selling points (up to 3)</p>
                <div className="flex flex-wrap gap-2">
                  {FEATURES_BY_TYPE[brief.ptype].map((t) => (
                    <Chip
                      key={t}
                      label={t}
                      on={brief.feats.includes(t)}
                      onClick={() => toggleFeat(t)}
                    />
                  ))}
                </div>
              </div>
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
              <div>
                <p className="label">Ad language</p>
                <div className="flex flex-wrap gap-2">
                  {LANGS.map((t) => (
                    <Chip key={t} label={t} on={brief.lang === t} onClick={() => set("lang", t)} />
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
                    Your main city is added as one location. Add more areas only if you want them. Overlaps allowed.
                  </p>
                </div>
                {regions.length === 0 ? (
                  <button
                    type="button"
                    className="btn-ghost"
                    onClick={() => setRegions(seedPuneDemoRegions())}
                  >
                    Load Pune sample regions
                  </button>
                ) : null}
              </div>
              <AudienceMapEditor
                regions={regions}
                onChange={setRegions}
                defaultRadiusKm={brief.radius || 5}
                cityHint={brief.city || "Pune"}
                saveStatus={audienceSaveStatus}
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
                <div>
                  <label className="label" htmlFor="start">
                    Start date
                  </label>
                  <input
                    id="start"
                    type="date"
                    className="field"
                    value={brief.startDate}
                    onChange={(e) => set("startDate", e.target.value)}
                  />
                </div>
                <div>
                  <label className="label" htmlFor="end">
                    End date
                  </label>
                  <input
                    id="end"
                    type="date"
                    className="field"
                    value={brief.endDate}
                    onChange={(e) => set("endDate", e.target.value)}
                  />
                </div>
              </div>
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
              <div>
                <label className="label" htmlFor="wa">
                  Lead alerts (WhatsApp)
                </label>
                <input
                  id="wa"
                  className="field max-w-md"
                  placeholder="+91 …"
                  value={brief.waPhone}
                  onChange={(e) => set("waPhone", e.target.value)}
                />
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
              <h2 className="font-display text-xl font-semibold">AI Creative Studio</h2>
              {aiConfigured === false ? (
                <div className="rounded-xl border border-ink/15 bg-mist/60 p-5">
                  <p className="font-semibold">AI configuration required for provider generation</p>
                  <p className="mt-1 text-sm text-ink-mute">
                    Template creatives still work. For OpenRouter / OpenAI / Anthropic / Gemini, add a
                    key in Settings → AI Providers. Organization defaults are shared; personal keys
                    override only when you add them.
                  </p>
                  <Link className="btn-signal mt-3 inline-flex" href={`/app/${orgId}/settings/ai`}>
                    Configure AI
                  </Link>
                </div>
              ) : (
                <p className="text-sm text-signal-dim font-semibold">AI providers ready</p>
              )}
              <div>
                <p className="label">Tone</p>
                <div className="flex flex-wrap gap-2">
                  {[
                    "professional",
                    "premium",
                    "modern",
                    "family-oriented",
                    "investment-focused",
                  ].map((t) => (
                    <Chip
                      key={t}
                      label={t}
                      on={brief.creativeTone === t}
                      onClick={() => set("creativeTone", t)}
                    />
                  ))}
                </div>
              </div>
              <Chip
                label="Auto-create creative from project details"
                on={brief.autoCreative}
                onClick={() => set("autoCreative", !brief.autoCreative)}
              />
              <div className="flex flex-wrap gap-3">
                <button type="button" className="btn-signal" disabled={busy} onClick={generateCreatives}>
                  {busy ? "Generating…" : "Generate ad copy variations"}
                </button>
                <Link className="btn-ghost" href={`/app/${orgId}/studio`}>
                  Open full AI Studio
                </Link>
              </div>
              {creativeNote ? <p className="text-sm text-ink-mute">{creativeNote}</p> : null}
              <div className="panel overflow-hidden">
                <div
                  className="px-4 py-6 text-white"
                  style={{
                    background: `linear-gradient(135deg, ${preview.accent}, #12303a)`,
                    minHeight: 100,
                  }}
                >
                  <p className="font-display text-xl font-bold">{preview.headline}</p>
                </div>
                <div className="space-y-2 p-4 text-sm">
                  <p>{preview.primaryText}</p>
                  <span className="inline-block rounded-full bg-signal-dim px-3 py-1 text-xs font-bold text-white">
                    {preview.callToAction}
                  </span>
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
                onClick={() => {
                  setSelectedVariant("A");
                  setPhase("review");
                  setStep(6);
                  window.scrollTo({ top: 0, behavior: "smooth" });
                }}
              >
                Continue to review →
              </button>
            )}
          </div>
        </div>

        {step === 3 ? null : (
        <aside className="w-full flex-[1_1_320px] space-y-4 lg:sticky lg:top-6 lg:max-w-md">
          <div className="panel overflow-hidden">
            <div className="border-b border-ink/10 px-4 py-3">
              <p className="label mb-0">Live ad preview</p>
            </div>
            <div
              className="px-4 py-6 text-white"
              style={{
                background: `linear-gradient(135deg, ${preview.accent}, #12303a)`,
                minHeight: 120,
              }}
            >
              <p className="text-[11px] font-bold tracking-wide opacity-90">
                {brief.status.toUpperCase()} · {desc.unit} · {desc.priceHeadline}
              </p>
              <p className="mt-2 font-display text-xl font-bold leading-snug">{preview.headline}</p>
            </div>
            <div className="space-y-3 p-4">
              <p className="text-sm leading-relaxed">{preview.primaryText}</p>
              <p className="text-xs text-ink-mute">
                {brief.rera
                  ? `RERA: ${brief.rera}${brief.agentRera ? ` · Agent RERA: ${brief.agentRera}` : ""}`
                  : "Add your RERA number to build buyer trust"}
              </p>
              <span className="inline-block rounded-full bg-signal-dim px-3 py-1.5 text-xs font-bold text-white">
                {preview.callToAction}
              </span>
            </div>
          </div>

          <div className="panel space-y-3 p-4">
            <p className="label">Generated for you</p>
            <div>
              <p className="text-xs text-ink-mute">Campaign name</p>
              <p className="text-sm font-semibold">{brief.campaignName || pack.campaignName}</p>
            </div>
            <div>
              <p className="text-xs text-ink-mute">Audience</p>
              <p className="text-sm font-semibold">
                {regions.length
                  ? `${regions.length} mapped region(s)`
                  : `${brief.city} (add regions in step 3)`}
              </p>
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

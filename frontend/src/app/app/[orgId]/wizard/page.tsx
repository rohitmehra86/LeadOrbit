"use client";

import { useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner } from "@/components/ui";
import {
  BHKS,
  BUYERS,
  FEATURES,
  GOALS,
  HOURS,
  LANGS,
  PROPERTY_TYPES,
  RADII,
  STATUSES,
  WizardBrief,
  buildPack,
  defaultBrief,
  formatDisplayRange,
  storageKey,
} from "@/lib/campaignWizard";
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
  n: string;
  label: string;
  active: boolean;
  done: boolean;
}) {
  return (
    <div
      className={clsx(
        "flex items-center gap-2.5 rounded-full border px-4 py-2.5",
        active ? "border-signal-dim bg-white" : "border-ink/15 bg-mist/80",
      )}
    >
      <span
        className={clsx(
          "inline-flex h-[26px] w-[26px] items-center justify-center rounded-full text-[13px] font-extrabold",
          active || done ? "bg-signal-dim text-white" : "bg-white text-ink-mute",
        )}
      >
        {done ? "✓" : n}
      </span>
      <span className="text-[15px] font-bold">{label}</span>
    </div>
  );
}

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

  useEffect(() => {
    try {
      const raw = sessionStorage.getItem(storageKey(orgId));
      if (raw) {
        const parsed = JSON.parse(raw) as { brief?: WizardBrief; step?: number };
        if (parsed.brief) setBrief({ ...defaultBrief(), ...parsed.brief });
        if (parsed.step) setStep(parsed.step);
      }
    } catch {
      /* ignore */
    }
    setHydrated(true);
  }, [orgId]);

  useEffect(() => {
    if (!hydrated) return;
    sessionStorage.setItem(storageKey(orgId), JSON.stringify({ brief, step }));
  }, [brief, step, orgId, hydrated]);

  const pack = useMemo(() => buildPack(brief), [brief]);
  const preview = pack.variants.find((v) => v.id === selectedVariant) || pack.variants[0];

  function set<K extends keyof WizardBrief>(key: K, value: WizardBrief[K]) {
    setBrief((b) => ({ ...b, [key]: value }));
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

  const canContinue =
    step === 1
      ? Boolean(brief.project.trim() && brief.city.trim() && brief.price.trim())
      : step === 2
        ? Boolean(brief.city.trim() && brief.goal)
        : brief.budget >= 500;

  async function saveDraft() {
    if (!token) return;
    setBusy(true);
    setError("");
    try {
      await api(`/api/v1/orgs/${orgId}/campaign-wizard/draft`, {
        method: "POST",
        token,
        body: { brief },
      });
      setPhase("questions");
      setError("");
      alert("Draft saved. You can leave and come back — answers stay on this device too.");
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
      const res = await api<Record<string, unknown>>(`/api/v1/orgs/${orgId}/campaign-wizard/launch`, {
        method: "POST",
        token,
        body: { brief, variantId: selectedVariant, approve: true },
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
              setStep(1);
              setPhase("questions");
              setResult(null);
              setSelectedVariant("A");
            }}
          >
            + New campaign
          </button>
        </div>
      </div>
    );
  }

  if (phase === "review") {
    return (
      <div className="animate-rise space-y-6">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <button
              type="button"
              className="mb-3 text-sm font-semibold text-signal-dim"
              onClick={() => setPhase("questions")}
            >
              ← Back to questions
            </button>
            <h1 className="font-display text-3xl font-extrabold tracking-tight md:text-4xl">
              Review your campaign plan
            </h1>
            <p className="mt-2 max-w-2xl text-ink-mute">
              Nothing is live yet. Approving creates everything as PAUSED in Ads Manager, so you can
              switch it on when you are ready.
            </p>
          </div>
        </div>
        {error ? <ErrorBanner message={error} /> : null}

        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-5">
          {[
            ["GOAL", brief.goal],
            ["LOCATION", `${brief.city} + ${brief.radius} km`],
            ["BUDGET", `₹${brief.budget.toLocaleString("en-IN")} / day`],
            ["DURATION", formatDisplayRange(brief.startDate, brief.endDate)],
            ["ESTIMATE (NOT A PROMISE)", `${pack.leadsLow}–${pack.leadsHigh} leads`],
          ].map(([k, v]) => (
            <div key={k} className="panel p-4">
              <p className="label">{k}</p>
              <p className="mt-1 text-sm font-semibold">{v}</p>
            </div>
          ))}
        </div>

        <div>
          <p className="label mb-3">Ad variants (A/B test, 3 of 3)</p>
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

        <div className="grid gap-4 lg:grid-cols-2">
          <div className="panel space-y-3 p-5">
            <p className="label">Audience in plain language</p>
            <p className="text-sm leading-relaxed">{pack.audienceLine}</p>
            <p className="label pt-2">Landing page form fields</p>
            <ul className="list-disc space-y-1 pl-5 text-sm">
              {pack.leadFormFields.map((f) => (
                <li key={f}>{f}</li>
              ))}
            </ul>
            {brief.waOn ? (
              <>
                <p className="label pt-2">Auto WhatsApp reply (within 2 minutes)</p>
                <p className="rounded-xl bg-mist/80 p-3 text-sm">{pack.waReply}</p>
              </>
            ) : null}
          </div>
          <div className="panel space-y-4 p-5">
            <p className="label">Will be created in Ads Manager (all paused)</p>
            <ol className="space-y-3 text-sm">
              {[
                "1 campaign · Leads objective",
                `1 ad set · ${brief.city} +${brief.radius} km, age 28–55`,
                "3 ads · variants ready (primary launches first)",
                "1 landing page form (name, email, phone, budget, size) + Meta lead form when connected",
              ].map((line, i) => (
                <li key={line} className="flex gap-3">
                  <span className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-signal-dim text-xs font-bold text-white">
                    {i + 1}
                  </span>
                  <span className="pt-1">{line}</span>
                </li>
              ))}
            </ol>
            <p className="label pt-2">3 things to check before you approve</p>
            <ul className="space-y-3">
              {pack.checks.map((c) => (
                <li key={c.id} className="rounded-xl border border-ink/10 p-3 text-sm">
                  <p className={clsx("font-semibold", c.ok ? "text-signal-dim" : "text-danger")}>
                    {c.title}
                  </p>
                  <p className="mt-1 text-ink-mute">{c.detail}</p>
                  {!c.ok && c.id === "rera" ? (
                    <button
                      type="button"
                      className="mt-2 text-sm font-semibold text-signal-dim"
                      onClick={() => setPhase("questions")}
                    >
                      Add it
                    </button>
                  ) : null}
                </li>
              ))}
            </ul>
          </div>
        </div>

        <div className="flex flex-wrap gap-3">
          <button type="button" className="btn-signal" disabled={busy} onClick={approveLaunch}>
            {busy ? "Creating…" : "Approve and create (paused)"}
          </button>
          <button type="button" className="btn-ghost" onClick={() => setPhase("questions")}>
            Edit answers
          </button>
          <button type="button" className="btn-ghost" disabled={busy} onClick={saveDraft}>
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
          Create a property campaign
        </h1>
        <p className="mt-2 max-w-2xl text-base text-ink-mute">
          Answer a few questions. We write the ads, pick the audience and prepare everything PAUSED in
          Ads Manager for your approval.
        </p>
      </div>

      {error ? <ErrorBanner message={error} /> : null}

      <div className="mb-6 flex flex-wrap gap-3">
        <StepPill n="1" label="Property" active={step === 1} done={step > 1} />
        <StepPill n="2" label="Goal and area" active={step === 2} done={step > 2} />
        <StepPill n="3" label="Budget and leads" active={step === 3} done={false} />
      </div>

      <div className="flex flex-wrap items-start gap-6">
        <div className="panel min-w-0 flex-[999_1_560px] space-y-6 p-6 md:p-7">
          {step === 1 ? (
            <>
              <div>
                <p className="label">Property type</p>
                <div className="flex flex-wrap gap-2">
                  {PROPERTY_TYPES.map((t) => (
                    <Chip key={t} label={t} on={brief.ptype === t} onClick={() => set("ptype", t)} />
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
              <div>
                <p className="label">Size</p>
                <div className="flex flex-wrap gap-2">
                  {BHKS.map((t) => (
                    <Chip key={t} label={t} on={brief.bhk === t} onClick={() => set("bhk", t)} />
                  ))}
                </div>
              </div>
              <div>
                <p className="label">Possession status</p>
                <div className="flex flex-wrap gap-2">
                  {STATUSES.map((t) => (
                    <Chip key={t} label={t} on={brief.status === t} onClick={() => set("status", t)} />
                  ))}
                </div>
              </div>
              <div className="grid gap-4 md:grid-cols-[1fr_2fr]">
                <div>
                  <label className="label" htmlFor="price">
                    Starting price (₹ lakh)
                  </label>
                  <input
                    id="price"
                    type="number"
                    min={1}
                    className="field"
                    value={brief.price}
                    onChange={(e) => set("price", e.target.value)}
                  />
                </div>
                <div>
                  <label className="label" htmlFor="offer">
                    Special offer (optional)
                  </label>
                  <input
                    id="offer"
                    className="field"
                    placeholder="e.g. Booking ₹51k this weekend"
                    value={brief.offer}
                    onChange={(e) => set("offer", e.target.value)}
                  />
                </div>
              </div>
              <div>
                <p className="label">Top selling points (pick up to 3)</p>
                <div className="flex flex-wrap gap-2">
                  {FEATURES.map((t) => (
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
              <div>
                <p className="label">Campaign goal</p>
                <div className="flex flex-wrap gap-2">
                  {GOALS.map((t) => (
                    <Chip key={t} label={t} on={brief.goal === t} onClick={() => set("goal", t)} />
                  ))}
                </div>
                <p className="mt-2 text-sm text-ink-mute">{pack.goalHint}</p>
              </div>
              <div>
                <p className="label">Who is the buyer</p>
                <div className="flex flex-wrap gap-2">
                  {BUYERS.map((t) => (
                    <Chip key={t} label={t} on={brief.buyer === t} onClick={() => set("buyer", t)} />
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
              <div>
                <label className="label" htmlFor="city">
                  Main city
                </label>
                <input
                  id="city"
                  className="field max-w-md"
                  value={brief.city}
                  onChange={(e) => set("city", e.target.value)}
                />
              </div>
              <div>
                <p className="label">Radius around the city</p>
                <div className="flex flex-wrap gap-2">
                  {RADII.map((r) => (
                    <Chip
                      key={r}
                      label={`${r} km`}
                      on={brief.radius === r}
                      onClick={() => set("radius", r)}
                    />
                  ))}
                </div>
              </div>
              <div className="rounded-xl bg-mist/70 p-4 text-sm">
                <p className="font-semibold">Audience, filled in for you:</p>
                <p className="mt-1 text-ink-mute">{pack.audienceLine}</p>
              </div>
            </>
          ) : null}

          {step === 3 ? (
            <>
              <div>
                <label className="label" htmlFor="budget">
                  Daily budget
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
                    <span className="text-sm text-ink-mute">/ day</span>
                  </div>
                  <input
                    type="range"
                    min={500}
                    max={5000}
                    step={100}
                    value={Math.min(5000, Math.max(500, brief.budget))}
                    onChange={(e) => set("budget", Number(e.target.value))}
                    className="w-full max-w-md accent-signal"
                  />
                </div>
                <p className="mt-1 text-xs text-ink-mute">₹500 · Recommended ₹1,000+ · ₹5,000</p>
                <p
                  className={clsx(
                    "mt-2 text-sm font-semibold",
                    brief.budget < 1000 ? "text-amber-800" : "text-signal-dim",
                  )}
                >
                  {brief.budget < 1000
                    ? "Below ₹1,000/day the ads may not get enough data to improve. Consider raising it."
                    : "Good. Enough budget for Meta to learn and optimise."}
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
              <div className="rounded-xl border border-dashed border-ink/20 bg-mist/40 p-5">
                <p className="label">Creatives</p>
                <p className="text-sm font-semibold">Drop project photos, walkthrough video, floor plan</p>
                <p className="mt-1 text-sm text-ink-mute">
                  JPG, PNG, MP4. Real site photos work best. Upload later in Creative Studio if needed.
                </p>
                <div className="mt-3 flex flex-wrap gap-2">
                  <Chip
                    label="Auto-create a creative from my project details"
                    on={brief.autoCreative}
                    onClick={() => set("autoCreative", !brief.autoCreative)}
                  />
                </div>
              </div>
              <div>
                <label className="label" htmlFor="wa">
                  Send lead alerts to (WhatsApp)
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
              <div>
                <Chip
                  label="Auto WhatsApp reply within 2 minutes"
                  on={brief.waOn}
                  onClick={() => set("waOn", !brief.waOn)}
                />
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
            <p className="text-sm text-ink-mute">Takes about 3 minutes</p>
            {step < 3 ? (
              <button
                type="button"
                className="btn-signal"
                disabled={!canContinue}
                onClick={() => setStep((s) => Math.min(3, s + 1))}
              >
                Continue
              </button>
            ) : (
              <button
                type="button"
                className="btn-signal"
                disabled={!canContinue}
                onClick={() => {
                  setSelectedVariant("A");
                  setPhase("review");
                  window.scrollTo({ top: 0, behavior: "smooth" });
                }}
              >
                Review my campaign plan
              </button>
            )}
          </div>
        </div>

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
                {brief.status.toUpperCase()} · {brief.bhk} · From ₹{brief.price} lakh
              </p>
              <p className="mt-2 font-display text-xl font-bold leading-snug">{preview.headline}</p>
            </div>
            <div className="space-y-3 p-4">
              <p className="text-sm leading-relaxed">{preview.primaryText}</p>
              <p className="text-xs text-ink-mute">
                {brief.rera ? `RERA: ${brief.rera}` : "Add your RERA number to show it on the ad"}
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
              <p className="text-sm font-semibold">{pack.campaignName}</p>
            </div>
            <div>
              <p className="text-xs text-ink-mute">Call to action</p>
              <p className="text-sm font-semibold">{pack.callToAction}</p>
            </div>
            <div>
              <p className="text-xs text-ink-mute">Lead form questions</p>
              <p className="text-sm">Name, phone, budget, preferred size, when to buy</p>
            </div>
            <div className="rounded-xl bg-mist/70 p-3">
              <p className="text-xs font-bold uppercase tracking-wide text-ink-mute">
                Estimate (not a promise)
              </p>
              <p className="mt-1 text-lg font-bold">
                {pack.leadsLow}–{pack.leadsHigh} leads / month
              </p>
              <p className="text-xs text-ink-mute">
                At roughly ₹150–300 per lead in {brief.city}
              </p>
            </div>
          </div>
        </aside>
      </div>
    </div>
  );
}

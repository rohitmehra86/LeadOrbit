"use client";

import { FormEvent, useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner, LoadingBlock } from "@/components/ui";

type LandingPage = {
  id: string;
  orgId: string;
  campaignId: string;
  slug: string;
  title: string;
  headline: string;
  bodyText: string;
};

export default function PublicLandingPage() {
  const { orgId, slug } = useParams<{ orgId: string; slug: string }>();
  const [page, setPage] = useState<LandingPage | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);
  const [missing, setMissing] = useState(false);

  useEffect(() => {
    api<{ item: LandingPage }>(`/api/v1/public/pages/${orgId}/${slug}`)
      .then((r) => setPage(r.item))
      .catch((e) => {
        if (e instanceof ApiError && e.status === 404) {
          setMissing(true);
        } else {
          setError(e instanceof ApiError ? e.message : "Failed to load landing page");
        }
      });
  }, [orgId, slug]);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!page) return;
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      await api(`/api/v1/public/forms/${orgId}/submit`, {
        method: "POST",
        body: {
          fullName: String(fd.get("fullName")),
          email: String(fd.get("email")),
          phone: String(fd.get("phone") || ""),
          budgetRange: String(fd.get("budgetRange") || ""),
          preferredSize: String(fd.get("preferredSize") || ""),
          pageId: page.id,
          campaignId: page.campaignId || "",
        },
      });
      setDone(true);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Submit failed");
    } finally {
      setBusy(false);
    }
  }

  if (missing) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-orbit px-4">
        <div className="panel max-w-lg p-8 text-center">
          <h1 className="font-display text-2xl font-bold">Landing page not found</h1>
          <p className="mt-2 text-sm text-ink-mute">
            This property landing link is missing or unpublished.
          </p>
        </div>
      </div>
    );
  }

  if (!page && !error) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-orbit">
        <LoadingBlock label="Loading…" />
      </div>
    );
  }

  return (
    <div className="relative min-h-screen overflow-hidden bg-orbit">
      <div className="pointer-events-none absolute inset-0 bg-hero opacity-90" />
      <div className="relative mx-auto flex min-h-screen max-w-xl items-center px-4 py-16">
        <div className="panel w-full animate-rise p-8">
          <p className="font-display text-sm font-bold tracking-tight">
            Lead<span className="text-signal">Orbit</span>
          </p>
          <h1 className="mt-4 font-display text-3xl font-bold tracking-tight">
            {page?.headline || page?.title || "Property enquiry"}
          </h1>
          {page?.bodyText ? <p className="mt-3 text-sm text-ink-mute">{page.bodyText}</p> : null}
          {error ? (
            <div className="mt-4">
              <ErrorBanner message={error} />
            </div>
          ) : null}
          {done ? (
            <p className="mt-6 text-sm font-semibold text-signal-dim">
              Thanks — we received your details and will follow up soon.
            </p>
          ) : (
            <form onSubmit={onSubmit} className="mt-6 space-y-3">
              <div>
                <label className="label">Full name</label>
                <input className="field" name="fullName" required autoComplete="name" />
              </div>
              <div>
                <label className="label">Email</label>
                <input className="field" name="email" type="email" required autoComplete="email" />
              </div>
              <div>
                <label className="label">Phone</label>
                <input className="field" name="phone" autoComplete="tel" />
              </div>
              <div>
                <label className="label">Budget range</label>
                <select className="field" name="budgetRange" defaultValue="">
                  <option value="">Select…</option>
                  <option value="Under 40L">Under ₹40 lakh</option>
                  <option value="40-60L">₹40–60 lakh</option>
                  <option value="60-90L">₹60–90 lakh</option>
                  <option value="90L+">₹90 lakh+</option>
                </select>
              </div>
              <div>
                <label className="label">Preferred size</label>
                <select className="field" name="preferredSize" defaultValue="">
                  <option value="">Select…</option>
                  <option value="1 BHK">1 BHK</option>
                  <option value="2 BHK">2 BHK</option>
                  <option value="3 BHK">3 BHK</option>
                  <option value="4 BHK+">4 BHK+</option>
                  <option value="Plot">Plot</option>
                </select>
              </div>
              <button className="btn-primary w-full" disabled={busy}>
                {busy ? "Sending…" : "Request details"}
              </button>
            </form>
          )}
        </div>
      </div>
    </div>
  );
}

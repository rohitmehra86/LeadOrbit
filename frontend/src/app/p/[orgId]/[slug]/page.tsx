"use client";

import { FormEvent, useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner, LoadingBlock } from "@/components/ui";
import { leadChatText, waChatUrl } from "@/lib/whatsapp";

type LandingPage = {
  id: string;
  orgId: string;
  campaignId: string;
  slug: string;
  title: string;
  headline: string;
  bodyText: string;
  /** Business WhatsApp (wa.me digits); empty = no chat button. */
  whatsappNumber?: string;
};

export default function PublicLandingPage() {
  const { orgId, slug } = useParams<{ orgId: string; slug: string }>();
  const [page, setPage] = useState<LandingPage | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);
  const [leadName, setLeadName] = useState("");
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
      setLeadName(String(fd.get("fullName") || ""));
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
            <div className="mt-6 space-y-4">
              <p className="text-sm font-semibold text-signal-dim">
                Thanks — we received your details and will follow up soon.
              </p>
              {page?.whatsappNumber ? (
                <>
                  <a
                    className="flex w-full items-center justify-center gap-2 rounded-xl bg-[#25D366] px-4 py-3 font-semibold text-white transition hover:bg-[#1ebe5b]"
                    href={waChatUrl(page.whatsappNumber, leadChatText(leadName, page.title || page.headline || ""))}
                    target="_blank"
                    rel="noopener noreferrer"
                  >
                    <svg viewBox="0 0 24 24" className="h-5 w-5 fill-current" aria-hidden>
                      <path d="M12 2a10 10 0 0 0-8.6 15.1L2 22l5-1.3A10 10 0 1 0 12 2Zm0 18.2a8.2 8.2 0 0 1-4.2-1.2l-.3-.2-3 .8.8-2.9-.2-.3A8.2 8.2 0 1 1 12 20.2Zm4.5-6.1c-.2-.1-1.5-.7-1.7-.8-.2-.1-.4-.1-.6.1l-.8 1c-.1.2-.3.2-.5.1a6.7 6.7 0 0 1-3.3-2.9c-.2-.4.3-.4.8-1.3.1-.2 0-.3 0-.4l-.8-1.8c-.2-.5-.4-.4-.6-.4h-.5a1 1 0 0 0-.7.3 3 3 0 0 0-.9 2.2 5.2 5.2 0 0 0 1.1 2.8 11.9 11.9 0 0 0 4.6 4c1.7.7 2.4.8 3.2.7a2.8 2.8 0 0 0 1.8-1.3 2.3 2.3 0 0 0 .2-1.3c-.1-.1-.2-.2-.5-.3Z" />
                    </svg>
                    Chat with us on WhatsApp
                  </a>
                  <p className="text-center text-xs text-ink-mute">Get prices and the brochure faster on WhatsApp.</p>
                </>
              ) : null}
            </div>
          ) : (
            <form onSubmit={onSubmit} className="mt-6 space-y-3">
              <div>
                <label className="label" htmlFor="lp-name">Full name</label>
                <input id="lp-name" className="field" name="fullName" required autoComplete="name" />
              </div>
              <div>
                <label className="label" htmlFor="lp-phone">Mobile number</label>
                <input
                  id="lp-phone"
                  className="field"
                  name="phone"
                  type="tel"
                  inputMode="tel"
                  required
                  autoComplete="tel"
                  placeholder="98765 43210"
                  pattern="[+]?[0-9 ()-]{10,20}"
                  title="Enter a 10-digit mobile number"
                />
              </div>
              <div>
                <label className="label" htmlFor="lp-email">
                  Email <span className="font-normal normal-case text-ink-mute">(optional)</span>
                </label>
                <input id="lp-email" className="field" name="email" type="email" autoComplete="email" />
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

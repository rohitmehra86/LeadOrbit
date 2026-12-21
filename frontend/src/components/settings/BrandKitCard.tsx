"use client";

import { useRef, useState } from "react";
import { api, ApiError } from "@/lib/api";
import {
  BRAND_NAME_MAX,
  EMPTY_BRAND,
  type BrandKit,
  brandLine,
  displayPhone,
  logoFileToDataUrl,
  useBrandKit,
} from "@/lib/brand";
import { ErrorBanner } from "@/components/ui";

/**
 * Brand kit: business name, phone and logo, set once and drawn on every ad design, Stories
 * version and Reel end card. Managers and above can save.
 */
export function BrandKitCard({ orgId, token, canEdit }: { orgId: string; token: string; canEdit: boolean }) {
  const { brand, setBrand } = useBrandKit(orgId, token);
  const [form, setForm] = useState<BrandKit | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [saved, setSaved] = useState(false);
  const fileRef = useRef<HTMLInputElement>(null);

  const f = form || brand || EMPTY_BRAND;
  const dirty = !!form && JSON.stringify(form) !== JSON.stringify(brand || EMPTY_BRAND);

  function patch(p: Partial<BrandKit>) {
    setSaved(false);
    setForm({ ...f, ...p });
  }

  async function pickLogo(file: File | undefined) {
    if (!file) return;
    setError("");
    try {
      patch({ logoData: await logoFileToDataUrl(file) });
    } catch (e) {
      setError(e instanceof Error ? e.message : "This image could not be used.");
    }
  }

  async function save() {
    setBusy(true);
    setError("");
    try {
      const out = await api<BrandKit>(`/api/v1/orgs/${orgId}/brand`, { method: "PUT", token, body: f });
      setBrand(out);
      setForm(null);
      setSaved(true);
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Couldn't save the brand kit. Try again.");
    } finally {
      setBusy(false);
    }
  }

  const line = brandLine(f);
  return (
    <section className="panel space-y-4 p-5" aria-labelledby="brand-kit-title">
      <div>
        <h2 id="brand-kit-title" className="font-display text-xl font-semibold">
          Brand kit
        </h2>
        <p className="muted mt-0.5 text-sm">
          Your logo, name and phone go on every ad design, Stories version and Reel. Set them once.
        </p>
      </div>
      {error ? <ErrorBanner message={error} /> : null}
      {!brand ? (
        <p className="text-sm text-ink-mute">Loading…</p>
      ) : (
        <>
          <div className="flex items-center gap-4">
            <div className="flex h-20 w-20 shrink-0 items-center justify-center overflow-hidden rounded-xl border border-ink/10 bg-white">
              {f.logoData ? (
                // eslint-disable-next-line @next/next/no-img-element -- local data URL
                <img src={f.logoData} alt="Your logo" className="max-h-full max-w-full object-contain p-1.5" />
              ) : (
                <span className="px-2 text-center text-xs text-ink-mute">No logo</span>
              )}
            </div>
            <div className="flex flex-wrap gap-2">
              <input
                ref={fileRef}
                type="file"
                accept="image/png,image/jpeg,image/webp"
                className="hidden"
                onChange={(e) => {
                  void pickLogo(e.target.files?.[0]);
                  e.target.value = "";
                }}
              />
              <button type="button" className="btn-ghost" disabled={!canEdit || busy} onClick={() => fileRef.current?.click()}>
                {f.logoData ? "Change logo" : "Upload logo"}
              </button>
              {f.logoData ? (
                <button type="button" className="btn-ghost" disabled={!canEdit || busy} onClick={() => patch({ logoData: "" })}>
                  Remove
                </button>
              ) : null}
            </div>
          </div>
          <p className="-mt-2 text-xs text-ink-mute">PNG with a transparent background looks best. Square or wide logos both work.</p>

          <label className="block text-sm">
            <span className="label">Business name</span>
            <input
              className="field mt-1 w-full"
              value={f.businessName}
              maxLength={BRAND_NAME_MAX}
              placeholder="e.g. Raj Property Consultants"
              disabled={!canEdit}
              onChange={(e) => patch({ businessName: e.target.value })}
            />
          </label>
          <label className="block text-sm">
            <span className="label">Phone for buyers</span>
            <input
              className="field mt-1 w-full"
              value={f.phone}
              inputMode="tel"
              maxLength={20}
              placeholder="+91 98765 43210"
              disabled={!canEdit}
              onChange={(e) => patch({ phone: e.target.value })}
              onBlur={() => f.phone && patch({ phone: displayPhone(f.phone) })}
            />
          </label>
          <label className="flex items-start gap-2 text-sm">
            <input
              type="checkbox"
              className="mt-0.5"
              checked={f.showPhone}
              disabled={!canEdit}
              onChange={(e) => patch({ showPhone: e.target.checked })}
            />
            <span>
              Show the phone number on ads
              <span className="block text-xs text-ink-mute">
                Untick to have every buyer come through your lead form or WhatsApp, so LeadOrbit tracks them all.
              </span>
            </span>
          </label>

          {line || f.logoData ? (
            <div>
              <p className="label">On your ads</p>
              <div className="mt-1 flex items-center gap-2 rounded-lg bg-ink px-3 py-2 text-sm font-semibold text-white">
                {f.logoData ? (
                  <span className="flex h-8 w-8 items-center justify-center rounded bg-white p-0.5">
                    {/* eslint-disable-next-line @next/next/no-img-element -- local data URL */}
                    <img src={f.logoData} alt="" className="max-h-full max-w-full object-contain" />
                  </span>
                ) : null}
                <span className="truncate">{line}</span>
              </div>
            </div>
          ) : null}

          <div className="flex flex-wrap items-center gap-3">
            <button type="button" className="btn-signal" disabled={!canEdit || busy || !dirty} onClick={() => void save()}>
              {busy ? "Saving…" : "Save brand kit"}
            </button>
            {saved && !dirty ? <span className="text-sm text-emerald-700">✓ Saved. New ads will use it.</span> : null}
            {!canEdit ? <span className="text-sm text-ink-mute">Ask an owner or manager to change this.</span> : null}
          </div>
        </>
      )}
    </section>
  );
}

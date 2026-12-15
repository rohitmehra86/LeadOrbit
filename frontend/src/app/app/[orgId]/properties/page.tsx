"use client";

import { FormEvent, useEffect, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Property } from "@/lib/types";
import {
  ConfirmDialog,
  EmptyState,
  ErrorBanner,
  LoadingBlock,
  PageHeader,
  StatusPill,
  ToastStack,
} from "@/components/ui";

export default function PropertiesPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Property[] | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [q, setQ] = useState("");
  const [status, setStatus] = useState("active");
  const [propertyType, setPropertyType] = useState("");
  const [archiveId, setArchiveId] = useState("");
  const [toasts, setToasts] = useState<
    Array<{ id: string; message: string; tone?: "ok" | "error" | "info" }>
  >([]);

  function toast(message: string, tone: "ok" | "error" | "info" = "ok") {
    const id = String(Date.now());
    setToasts((t) => [...t, { id, message, tone }]);
    setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), 4000);
  }

  async function load() {
    if (!token) return;
    try {
      const params = new URLSearchParams();
      if (q.trim()) params.set("q", q.trim());
      if (status) params.set("status", status);
      if (propertyType) params.set("propertyType", propertyType);
      const qs = params.toString();
      const res = await api<{ items: Property[] }>(
        `/api/v1/orgs/${orgId}/properties${qs ? `?${qs}` : ""}`,
        { token },
      );
      setItems(res.items);
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Failed to load properties");
    }
  }

  useEffect(() => {
    void load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, token, status, propertyType]);

  async function onCreate(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      await api(`/api/v1/orgs/${orgId}/properties`, {
        method: "POST",
        token,
        body: {
          name: String(fd.get("name")),
          propertyType: String(fd.get("propertyType") || "residential"),
          location: String(fd.get("location") || ""),
          addressLine: String(fd.get("addressLine") || ""),
          priceLabel: String(fd.get("priceLabel") || ""),
          description: String(fd.get("description") || ""),
          imageUrl: String(fd.get("imageUrl") || ""),
          bedrooms: fd.get("bedrooms") ? Number(fd.get("bedrooms")) : null,
          bathrooms: fd.get("bathrooms") ? Number(fd.get("bathrooms")) : null,
          areaLabel: String(fd.get("areaLabel") || ""),
          amenities: String(fd.get("amenities") || ""),
          developerName: String(fd.get("developerName") || ""),
          reraNumber: String(fd.get("reraNumber") || "") || null,
          projectStatus: String(fd.get("projectStatus") || "upcoming"),
        },
      });
      e.currentTarget.reset();
      toast("Property saved");
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Create failed");
    } finally {
      setBusy(false);
    }
  }

  async function confirmArchive() {
    if (!archiveId || !token) return;
    setBusy(true);
    try {
      await api(`/api/v1/orgs/${orgId}/properties/${archiveId}/archive`, {
        method: "POST",
        token,
      });
      toast("Property archived");
      setArchiveId("");
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Archive failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="animate-rise">
      <PageHeader
        title="Properties"
        subtitle="Inventory for campaigns, creatives and CRM attribution. Only enter verified facts — never invent RERA or amenities."
        actions={
          <Link className="btn-ghost" href={`/app/${orgId}/studio`}>
            Open Creative Studio
          </Link>
        }
      />
      {error ? <ErrorBanner message={error} /> : null}

      <form onSubmit={onCreate} className="panel mb-5 grid grid-cols-2 gap-3 p-4 sm:p-5 xl:grid-cols-3">
        <div className="col-span-2 md:col-span-1">
          <label className="label">Name</label>
          <input className="field" name="name" required />
        </div>
        <div>
          <label className="label">Type</label>
          <select className="field" name="propertyType" defaultValue="residential">
            <option value="residential">Residential</option>
            <option value="commercial">Commercial</option>
          </select>
        </div>
        <div className="col-span-2 md:col-span-1">
          <label className="label">Location / locality</label>
          <input className="field" name="location" />
        </div>
        <div className="col-span-2">
          <label className="label">Address</label>
          <input className="field" name="addressLine" />
        </div>
        <div>
          <label className="label">Price label</label>
          <input className="field" name="priceLabel" />
        </div>
        <div>
          <label className="label">Bedrooms</label>
          <input className="field" name="bedrooms" type="number" min={0} />
        </div>
        <div>
          <label className="label">Bathrooms</label>
          <input className="field" name="bathrooms" type="number" min={0} />
        </div>
        <div>
          <label className="label">Area</label>
          <input className="field" name="areaLabel" />
        </div>
        <div className="col-span-2 md:col-span-1">
          <label className="label">Developer</label>
          <input className="field" name="developerName" />
        </div>
        <div className="col-span-2 md:col-span-1">
          <label className="label">RERA (if supplied)</label>
          <input className="field" name="reraNumber" />
        </div>
        <div>
          <label className="label">Project status</label>
          <select className="field" name="projectStatus" defaultValue="upcoming">
            <option value="upcoming">Upcoming</option>
            <option value="under_construction">Under construction</option>
            <option value="ready">Ready to move</option>
          </select>
        </div>
        <div className="col-span-2 md:col-span-1">
          <label className="label">Hero image URL</label>
          <input className="field" name="imageUrl" />
        </div>
        <div className="col-span-2 xl:col-span-3">
          <label className="label">Amenities (comma-separated, verified only)</label>
          <input className="field" name="amenities" />
        </div>
        <div className="col-span-2 xl:col-span-3">
          <label className="label">Description</label>
          <textarea className="field min-h-24" name="description" />
        </div>
        <button className="btn-signal col-span-2 md:w-fit" disabled={busy}>
          {busy ? "Saving…" : "Add property"}
        </button>
      </form>

      <div className="mb-4 grid grid-cols-3 gap-2 sm:flex sm:flex-wrap">
        <input
          className="field col-span-3 sm:max-w-xs"
          value={q}
          onChange={(e) => setQ(e.target.value)}
          placeholder="Search name or location"
        />
        <button type="button" className="btn-ghost" onClick={() => void load()}>
          Search
        </button>
        <select className="field sm:w-auto" value={status} onChange={(e) => setStatus(e.target.value)}>
          <option value="active">Active</option>
          <option value="archived">Archived</option>
          <option value="">All statuses</option>
        </select>
        <select
          className="field sm:w-auto"
          value={propertyType}
          onChange={(e) => setPropertyType(e.target.value)}
        >
          <option value="">All types</option>
          <option value="residential">Residential</option>
          <option value="commercial">Commercial</option>
        </select>
      </div>

      {items === null ? (
        <LoadingBlock />
      ) : items.length === 0 ? (
        <EmptyState
          title="No properties yet"
          body="Add a project so campaigns and leads can be attributed correctly."
        />
      ) : (
        <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
          {items.map((p) => (
            <article key={p.id} className="panel overflow-hidden">
              <div
                className="h-40 bg-cover bg-center"
                style={{
                  backgroundImage: `linear-gradient(180deg,rgba(16,24,32,.1),rgba(16,24,32,.55)), url(${p.imageUrl || "/hero-grain.svg"})`,
                }}
              />
              <div className="p-4">
                <div className="mb-2 flex items-start justify-between gap-2">
                  <h3 className="text-base font-semibold text-ink">{p.name}</h3>
                  <StatusPill tone={p.status === "archived" ? "warn" : "info"}>
                    {p.status || "active"}
                  </StatusPill>
                </div>
                <p className="text-xs uppercase tracking-wide text-slate-mute">
                  {p.propertyType || "residential"}
                </p>
                <p className="text-sm text-slate-mute">{p.location || "Location TBD"}</p>
                <p className="mt-2 text-sm font-semibold text-electric-dim">{p.priceLabel || "—"}</p>
                <p className="mt-2 line-clamp-3 text-sm text-slate-mute">{p.description}</p>
                <div className="mt-3 flex flex-wrap gap-2">
                  <Link
                    className="text-sm font-semibold text-electric"
                    href={`/app/${orgId}/properties/${p.id}`}
                  >
                    Open →
                  </Link>
                  <Link className="text-sm font-semibold text-electric" href={`/app/${orgId}/wizard`}>
                    Campaign
                  </Link>
                  {p.status !== "archived" ? (
                    <button
                      type="button"
                      className="text-sm font-semibold text-slate-mute"
                      onClick={() => setArchiveId(p.id)}
                    >
                      Archive
                    </button>
                  ) : null}
                </div>
              </div>
            </article>
          ))}
        </div>
      )}

      <ConfirmDialog
        open={!!archiveId}
        title="Archive property?"
        body="Archived properties stay in history but are hidden from the default active list. You can still open them for campaign reuse."
        confirmLabel="Archive"
        danger
        busy={busy}
        onCancel={() => setArchiveId("")}
        onConfirm={() => void confirmArchive()}
      />
      <ToastStack items={toasts} onDismiss={(id) => setToasts((t) => t.filter((x) => x.id !== id))} />
    </div>
  );
}

"use client";

import { FormEvent, useEffect, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Property } from "@/lib/types";
import { EmptyState, ErrorBanner, LoadingBlock, PageHeader, StatusPill } from "@/components/ui";

export default function PropertiesPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Property[] | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function load() {
    if (!token) return;
    try {
      const res = await api<{ items: Property[] }>(`/api/v1/orgs/${orgId}/properties`, { token });
      setItems(res.items);
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Failed to load properties");
    }
  }

  useEffect(() => {
    void load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, token]);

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
          location: String(fd.get("location") || ""),
          priceLabel: String(fd.get("priceLabel") || ""),
          description: String(fd.get("description") || ""),
          imageUrl: String(fd.get("imageUrl") || ""),
        },
      });
      e.currentTarget.reset();
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Create failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="animate-rise">
      <PageHeader
        title="Properties"
        subtitle="Inventory and projects tied to campaigns, creatives and CRM."
        actions={
          <Link className="btn-ghost" href={`/app/${orgId}/studio`}>
            Open AI Studio
          </Link>
        }
      />
      {error ? <ErrorBanner message={error} /> : null}

      <form onSubmit={onCreate} className="panel mb-5 grid gap-3 p-5 md:grid-cols-2">
        <div>
          <label className="label">Name</label>
          <input className="field" name="name" required placeholder="Flat by VRS" />
        </div>
        <div>
          <label className="label">Location</label>
          <input className="field" name="location" placeholder="Rajpura" />
        </div>
        <div>
          <label className="label">Price label</label>
          <input className="field" name="priceLabel" placeholder="₹45L onwards" />
        </div>
        <div>
          <label className="label">Image URL</label>
          <input className="field" name="imageUrl" placeholder="https://…" />
        </div>
        <div className="md:col-span-2">
          <label className="label">Description</label>
          <textarea className="field min-h-24" name="description" />
        </div>
        <button className="btn-signal md:col-span-2 md:w-fit" disabled={busy}>
          {busy ? "Saving…" : "Add property"}
        </button>
      </form>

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
                  <StatusPill tone="info">{p.status || "active"}</StatusPill>
                </div>
                <p className="text-sm text-slate-mute">{p.location || "Location TBD"}</p>
                <p className="mt-2 text-sm font-semibold text-electric-dim">{p.priceLabel || "—"}</p>
                <p className="mt-2 line-clamp-3 text-sm text-slate-mute">{p.description}</p>
                <Link
                  className="mt-3 inline-flex text-sm font-semibold text-electric"
                  href={`/app/${orgId}/wizard`}
                >
                  Create campaign →
                </Link>
              </div>
            </article>
          ))}
        </div>
      )}
    </div>
  );
}

"use client";

import { FormEvent, useEffect, useState } from "react";
import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Property } from "@/lib/types";
import {
  ConfirmDialog,
  ErrorBanner,
  LoadingBlock,
  PageHeader,
  StatusPill,
} from "@/components/ui";

export default function PropertyDetailPage() {
  const { orgId, propertyId } = useParams<{ orgId: string; propertyId: string }>();
  const { token } = useAuth();
  const router = useRouter();
  const [item, setItem] = useState<Property | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);

  async function load() {
    if (!token) return;
    const res = await api<{ item: Property }>(
      `/api/v1/orgs/${orgId}/properties/${propertyId}`,
      { token },
    );
    setItem(res.item);
  }

  useEffect(() => {
    load().catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load property"));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, propertyId, token]);

  async function onSave(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!item) return;
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      const res = await api<{ item: Property }>(`/api/v1/orgs/${orgId}/properties/${propertyId}`, {
        method: "PUT",
        token,
        body: {
          name: String(fd.get("name")),
          propertyType: String(fd.get("propertyType") || "residential"),
          location: String(fd.get("location") || ""),
          addressLine: String(fd.get("addressLine") || ""),
          priceLabel: String(fd.get("priceLabel") || ""),
          description: String(fd.get("description") || ""),
          imageUrl: String(fd.get("imageUrl") || ""),
          status: String(fd.get("status") || "active"),
          bedrooms: fd.get("bedrooms") ? Number(fd.get("bedrooms")) : null,
          bathrooms: fd.get("bathrooms") ? Number(fd.get("bathrooms")) : null,
          areaLabel: String(fd.get("areaLabel") || ""),
          amenities: String(fd.get("amenities") || ""),
          developerName: String(fd.get("developerName") || ""),
          reraNumber: String(fd.get("reraNumber") || "") || null,
          projectStatus: String(fd.get("projectStatus") || ""),
          brochureUrl: String(fd.get("brochureUrl") || ""),
          videoUrl: String(fd.get("videoUrl") || ""),
        },
      });
      setItem(res.item);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Save failed");
    } finally {
      setBusy(false);
    }
  }

  async function onDelete() {
    setBusy(true);
    try {
      await api(`/api/v1/orgs/${orgId}/properties/${propertyId}`, { method: "DELETE", token });
      router.push(`/app/${orgId}/properties`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Delete failed");
      setBusy(false);
    }
  }

  if (!item && !error) return <LoadingBlock label="Loading property…" />;
  if (!item) return <ErrorBanner message={error || "Not found"} />;

  return (
    <div className="animate-rise">
      <PageHeader
        title={item.name}
        subtitle="Edit verified inventory details. Leave RERA blank unless you have the registration number."
        actions={
          <div className="flex flex-wrap gap-2">
            <StatusPill tone="info">{item.status}</StatusPill>
            <Link className="btn-ghost" href={`/app/${orgId}/studio`}>
              Use in Studio
            </Link>
            <Link className="btn-signal" href={`/app/${orgId}/wizard`}>
              Campaign wizard
            </Link>
          </div>
        }
      />
      {error ? <ErrorBanner message={error} /> : null}

      <form onSubmit={onSave} className="panel grid gap-3 p-5 md:grid-cols-2">
        <div>
          <label className="label">Name</label>
          <input className="field" name="name" defaultValue={item.name} required key={item.id} />
        </div>
        <div>
          <label className="label">Type</label>
          <select
            className="field"
            name="propertyType"
            defaultValue={item.propertyType || "residential"}
          >
            <option value="residential">Residential</option>
            <option value="commercial">Commercial</option>
          </select>
        </div>
        <div>
          <label className="label">Status</label>
          <select className="field" name="status" defaultValue={item.status || "active"}>
            <option value="active">Active</option>
            <option value="archived">Archived</option>
          </select>
        </div>
        <div>
          <label className="label">Location</label>
          <input className="field" name="location" defaultValue={item.location || ""} />
        </div>
        <div className="md:col-span-2">
          <label className="label">Address</label>
          <input className="field" name="addressLine" defaultValue={item.addressLine || ""} />
        </div>
        <div>
          <label className="label">Price label</label>
          <input className="field" name="priceLabel" defaultValue={item.priceLabel || ""} />
        </div>
        <div>
          <label className="label">Developer</label>
          <input className="field" name="developerName" defaultValue={item.developerName || ""} />
        </div>
        <div>
          <label className="label">Bedrooms</label>
          <input
            className="field"
            name="bedrooms"
            type="number"
            defaultValue={item.bedrooms ?? ""}
          />
        </div>
        <div>
          <label className="label">Bathrooms</label>
          <input
            className="field"
            name="bathrooms"
            type="number"
            defaultValue={item.bathrooms ?? ""}
          />
        </div>
        <div>
          <label className="label">Area</label>
          <input className="field" name="areaLabel" defaultValue={item.areaLabel || ""} />
        </div>
        <div>
          <label className="label">RERA number</label>
          <input className="field" name="reraNumber" defaultValue={item.reraNumber || ""} />
        </div>
        <div>
          <label className="label">Project status</label>
          <input className="field" name="projectStatus" defaultValue={item.projectStatus || ""} />
        </div>
        <div>
          <label className="label">Image URL</label>
          <input className="field" name="imageUrl" defaultValue={item.imageUrl || ""} />
        </div>
        <div>
          <label className="label">Brochure URL</label>
          <input className="field" name="brochureUrl" defaultValue={item.brochureUrl || ""} />
        </div>
        <div>
          <label className="label">Video URL</label>
          <input className="field" name="videoUrl" defaultValue={item.videoUrl || ""} />
        </div>
        <div className="md:col-span-2">
          <label className="label">Amenities</label>
          <input className="field" name="amenities" defaultValue={item.amenities || ""} />
        </div>
        <div className="md:col-span-2">
          <label className="label">Description</label>
          <textarea
            className="field min-h-28"
            name="description"
            defaultValue={item.description || ""}
          />
        </div>
        <div className="flex flex-wrap gap-2 md:col-span-2">
          <button className="btn-signal" disabled={busy}>
            {busy ? "Saving…" : "Save changes"}
          </button>
          <button
            type="button"
            className="btn-ghost text-danger"
            onClick={() => setConfirmDelete(true)}
          >
            Delete permanently
          </button>
          <Link className="btn-ghost" href={`/app/${orgId}/properties`}>
            Back
          </Link>
        </div>
      </form>

      <ConfirmDialog
        open={confirmDelete}
        title="Delete property?"
        body="This permanently removes the property record. Campaign history is kept, but attribution links may break."
        confirmLabel="Delete"
        danger
        busy={busy}
        onCancel={() => setConfirmDelete(false)}
        onConfirm={() => void onDelete()}
      />
    </div>
  );
}

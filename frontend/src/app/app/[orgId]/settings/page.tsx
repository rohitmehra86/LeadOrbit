"use client";

import { FormEvent, useEffect, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { api, ApiError, apiBase } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";
import { BrandKitCard } from "@/components/settings/BrandKitCard";

type OrganizationProfile = {
  id: string;
  name: string;
  slug?: string | null;
  logoUrl?: string | null;
  businessType?: string | null;
};

export default function SettingsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token, user } = useAuth();
  const [settings, setSettings] = useState<Record<string, unknown> | null>(null);
  const [profile, setProfile] = useState<OrganizationProfile | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (!token) return;
    Promise.all([
      api<Record<string, unknown>>(`/api/v1/orgs/${orgId}/settings`, { token }),
      api<OrganizationProfile>(`/api/v1/orgs/${orgId}/profile`, { token }),
    ])
      .then(([nextSettings, nextProfile]) => {
        setSettings(nextSettings);
        setProfile(nextProfile);
      })
      .catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load settings"));
  }, [orgId, token]);

  async function saveProfile(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!token) return;
    setSaving(true);
    setError("");
    setNotice("");
    const fd = new FormData(e.currentTarget);
    try {
      const updated = await api<OrganizationProfile>(`/api/v1/orgs/${orgId}/profile`, {
        method: "PUT",
        token,
        body: {
          name: String(fd.get("name")),
          slug: String(fd.get("slug")),
          logoUrl: String(fd.get("logoUrl")),
          businessType: String(fd.get("businessType")),
        },
      });
      setProfile(updated);
      setNotice("Organization profile updated.");
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Could not update organization profile");
    } finally {
      setSaving(false);
    }
  }

  return (
    <div>
      <PageHeader
        title="Organization settings"
        subtitle="Your organization profile, brand kit and settings shortcuts."
      />
      {error ? <ErrorBanner message={error} /> : null}
      {notice ? <p className="mb-4 text-sm text-success">{notice}</p> : null}
      {!settings || !profile ? (
        <LoadingBlock />
      ) : (
        <div className="grid gap-4 lg:grid-cols-2">
          <div className="panel space-y-4 p-5 lg:col-span-2">
            <h2 className="font-display text-xl font-semibold">Organization profile</h2>
            <form onSubmit={saveProfile} className="grid gap-3 md:grid-cols-2">
              <div>
                <label className="label" htmlFor="orgName">Organization name</label>
                <input id="orgName" className="field" name="name" defaultValue={profile.name} required minLength={2} maxLength={120} />
              </div>
              <div>
                <label className="label" htmlFor="orgSlug">Organization slug</label>
                <input id="orgSlug" className="field" name="slug" defaultValue={profile.slug || ""} maxLength={80} pattern="[a-zA-Z0-9]+(-[a-zA-Z0-9]+)*" />
              </div>
              <div>
                <label className="label" htmlFor="orgLogoUrl">Logo URL</label>
                <input id="orgLogoUrl" className="field" name="logoUrl" type="url" defaultValue={profile.logoUrl || ""} maxLength={2048} />
              </div>
              <div>
                <label className="label" htmlFor="orgBusinessType">Business type</label>
                <select id="orgBusinessType" className="field" name="businessType" defaultValue={profile.businessType || ""}>
                  <option value="">Select business type</option>
                  <option value="real_estate">Real Estate</option>
                  <option value="agency">Marketing Agency</option>
                  <option value="ecommerce">E-commerce</option>
                  <option value="other">Other</option>
                </select>
              </div>
              <div className="md:col-span-2">
                <button className="btn-primary" disabled={saving}>{saving ? "Saving…" : "Save organization profile"}</button>
              </div>
            </form>
          </div>
          {token ? (
            <div className="lg:col-span-2">
              <BrandKitCard
                orgId={orgId}
                token={token}
                canEdit={["owner", "admin", "manager"].includes(String(settings.role).toLowerCase())}
              />
            </div>
          ) : null}
          <div className="panel space-y-3 p-5 text-sm">
            <p><span className="label">Signed in as</span>{user?.fullName} ({user?.email})</p>
            <p><span className="label">Organization ID</span><code className="text-xs">{orgId}</code></p>
            <p><span className="label">Your role</span>{String(settings.role)}</p>
            <p><span className="label">API base</span><code className="text-xs">{apiBase()}</code></p>
          </div>
          <div className="panel space-y-3 p-5">
            <h2 className="font-display text-xl font-semibold">Shortcuts</h2>
            <Link className="btn-ghost w-full" href={`/app/${orgId}/settings/ai`}>AI Providers (BYOK)</Link>
            <Link className="btn-ghost w-full" href={`/app/${orgId}/meta`}>Meta connection</Link>
            <Link className="btn-ghost w-full" href={`/app/${orgId}/team`}>Team & roles</Link>
            <Link className="btn-ghost w-full" href={`/app/${orgId}/settings/users`}>Users</Link>
            <Link className="btn-ghost w-full" href={`/app/${orgId}/settings/roles`}>Roles</Link>
            <Link className="btn-ghost w-full" href={`/app/${orgId}/settings/security`}>Security</Link>
            <Link className="btn-ghost w-full" href="/onboarding">Create another organization</Link>
          </div>
        </div>
      )}
    </div>
  );
}

"use client";

import Link from "next/link";
import { ShieldCheck } from "lucide-react";
import type { ReactNode } from "react";

const POINTS = [
  {
    title: "Organization isolation",
    body: "Every lead, campaign, and integration stays inside the customer workspace that owns it.",
  },
  {
    title: "Permission-based access",
    body: "Roles are templates. Access is decided by permissions and data scope on the server.",
  },
  {
    title: "Audited administration",
    body: "Invites, role changes, exports, and support access are recorded without storing secrets.",
  },
];

export function AuthLayout({
  title,
  subtitle,
  children,
  footer,
  headerAction,
}: {
  title: string;
  subtitle?: ReactNode;
  children: ReactNode;
  footer?: ReactNode;
  headerAction?: ReactNode;
}) {
  return (
    <div className="grid min-h-screen bg-orbit lg:grid-cols-[minmax(0,1fr)_minmax(0,1.05fr)]">
      <aside className="relative hidden flex-col justify-between overflow-hidden bg-graphite p-10 text-white lg:flex xl:p-14">
        <div
          aria-hidden
          className="pointer-events-none absolute inset-0 bg-[radial-gradient(ellipse_at_top_left,rgba(8,120,249,0.35),transparent_55%)]"
        />
        <Link href="/" className="relative text-lg font-semibold tracking-tight">
          Lead<span className="text-electric">Orbit</span>
        </Link>
        <div className="relative mx-auto w-full max-w-md space-y-8">
          <div>
            <h2 className="text-[2rem] font-semibold leading-tight tracking-tight">
              Real estate growth, with accountable access.
            </h2>
            <p className="mt-3 text-sm leading-relaxed text-white/70">
              Campaigns, leads, and CRM for brokerage teams. Sign in to the workspace you belong to.
            </p>
          </div>
          <ul className="space-y-4">
            {POINTS.map((p) => (
              <li key={p.title}>
                <div className="text-sm font-medium">{p.title}</div>
                <div className="text-sm leading-relaxed text-white/60">{p.body}</div>
              </li>
            ))}
          </ul>
        </div>
        <p className="relative inline-flex items-center gap-1.5 text-xs text-white/55">
          <ShieldCheck className="size-3.5" aria-hidden />
          Encrypted sessions · Tenant isolation · Audit trail
        </p>
      </aside>
      <main className="flex min-h-screen flex-col px-5 py-6 sm:px-10">
        <div className="flex items-center justify-between gap-4">
          <Link href="/" className="text-lg font-semibold lg:invisible">
            Lead<span className="text-electric">Orbit</span>
          </Link>
          {headerAction ? <div className="text-sm text-slate-mute">{headerAction}</div> : null}
        </div>
        <div className="flex flex-1 items-center justify-center py-10">
          <div className="w-full max-w-[400px]">
            <h1 className="text-[1.75rem] font-semibold tracking-tight">{title}</h1>
            {subtitle ? <p className="mt-2 text-sm text-slate-mute">{subtitle}</p> : null}
            <div className="mt-8">{children}</div>
            {footer ? <div className="mt-8 text-sm text-slate-mute">{footer}</div> : null}
          </div>
        </div>
        <p className="text-center text-xs text-slate-mute">© {new Date().getFullYear()} LeadOrbit</p>
      </main>
    </div>
  );
}

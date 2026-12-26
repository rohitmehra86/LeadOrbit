"use client";

import Link from "next/link";
import { Building2, CheckCircle2, KeyRound, Lock, ShieldCheck } from "lucide-react";
import type { ReactNode } from "react";

const PILLARS = [
  {
    icon: Building2,
    title: "Strict tenant isolation",
    body: "Campaigns, leads, Meta tokens, and billing stay isolated inside your organization workspace.",
  },
  {
    icon: KeyRound,
    title: "Role & permission control",
    body: "7 built-in roles plus custom permissions enforced on every server request and audit trail.",
  },
  {
    icon: ShieldCheck,
    title: "Enterprise session security",
    body: "HttpOnly session cookies, TOTP two-step verification, and instant session revocation.",
  },
];

const WORKFLOW_STEPS = [
  { label: "Property & Creative Studio", status: "Ready" },
  { label: "Paused Meta Launch & QA", status: "Verified" },
  { label: "Lead Capture & CRM Pipeline", status: "Live" },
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
    <div className="grid min-h-screen bg-orbit text-ink lg:grid-cols-[minmax(0,1.04fr)_minmax(0,1fr)]">
      {/* Left enterprise brand panel (Graphite #101820 + Enterprise Blue #0878F9) */}
      <aside className="relative hidden flex-col justify-between overflow-hidden bg-graphite px-10 py-10 text-white lg:flex xl:px-14 xl:py-12">
        <div
          aria-hidden
          className="pointer-events-none absolute inset-0 bg-[radial-gradient(ellipse_at_top_left,rgba(8,120,249,0.34),transparent_55%),radial-gradient(ellipse_at_bottom_right,rgba(8,120,249,0.16),transparent_52%)]"
        />
        <div
          aria-hidden
          className="pointer-events-none absolute inset-0 opacity-[0.07]"
          style={{
            backgroundImage:
              "linear-gradient(to right, #ffffff 1px, transparent 1px), linear-gradient(to bottom, #ffffff 1px, transparent 1px)",
            backgroundSize: "40px 40px",
          }}
        />

        <div className="relative flex items-center justify-between">
          <Link href="/" className="inline-flex items-center gap-2.5 focus:outline-none">
            <span className="inline-flex h-9 w-9 items-center justify-center rounded-xl bg-electric text-sm font-bold text-white shadow-[0_0_24px_rgba(8,120,249,0.45)]">
              LO
            </span>
            <span className="text-lg font-semibold tracking-tight">
              Lead<span className="text-electric">Orbit</span>
            </span>
          </Link>
          <span className="inline-flex items-center gap-1.5 rounded-full border border-white/15 bg-white/5 px-3 py-1 text-[11px] font-medium text-white/80">
            <Lock className="size-3 text-electric" aria-hidden />
            Enterprise Cloud
          </span>
        </div>

        <div className="relative mx-auto my-8 w-full max-w-md space-y-7">
          <div>
            <p className="text-xs font-semibold uppercase tracking-[0.14em] text-electric">
              Real estate revenue operating system
            </p>
            <h2 className="mt-3 text-[2rem] font-semibold leading-[1.15] tracking-tight text-white">
              From Meta ads to booked site visits — with accountable access.
            </h2>
            <p className="mt-3 text-sm leading-relaxed text-white/70">
              Manage AI creatives, paused Meta launches, lead routing, and multi-team brokerages in
              one isolated workspace.
            </p>
          </div>

          <div className="rounded-xl border border-white/10 bg-white/[0.04] p-4 backdrop-blur-sm">
            <div className="mb-3 flex items-center justify-between text-[11px] font-semibold uppercase tracking-[0.1em] text-white/55">
              <span>Workspace pipeline</span>
              <span className="text-electric">Active</span>
            </div>
            <ul className="space-y-2.5">
              {WORKFLOW_STEPS.map((step) => (
                <li
                  key={step.label}
                  className="flex items-center justify-between rounded-lg border border-white/[0.07] bg-white/[0.03] px-3 py-2 text-xs"
                >
                  <span className="inline-flex items-center gap-2 font-medium text-white/90">
                    <CheckCircle2 className="size-3.5 shrink-0 text-electric" aria-hidden />
                    {step.label}
                  </span>
                  <span className="rounded-full bg-electric/15 px-2 py-0.5 text-[10px] font-semibold text-electric">
                    {step.status}
                  </span>
                </li>
              ))}
            </ul>
          </div>

          <ul className="space-y-3.5">
            {PILLARS.map((p) => {
              const Icon = p.icon;
              return (
                <li key={p.title} className="flex items-start gap-3">
                  <span className="mt-0.5 inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-lg border border-white/10 bg-white/[0.06] text-electric">
                    <Icon className="size-3.5" aria-hidden />
                  </span>
                  <div>
                    <div className="text-sm font-medium text-white">{p.title}</div>
                    <div className="mt-0.5 text-xs leading-relaxed text-white/60">{p.body}</div>
                  </div>
                </li>
              );
            })}
          </ul>
        </div>

        <div className="relative flex flex-wrap items-center justify-between gap-2 border-t border-white/10 pt-5 text-xs text-white/55">
          <span className="inline-flex items-center gap-1.5">
            <ShieldCheck className="size-3.5 text-electric" aria-hidden />
            Encrypted HttpOnly sessions · MFA · Audit log
          </span>
          <span>SOC-ready tenancy</span>
        </div>
      </aside>

      {/* Right elevated auth card panel */}
      <main className="flex min-h-screen flex-col px-4 py-6 sm:px-8 lg:px-12">
        <header className="flex items-center justify-between gap-4">
          <Link href="/" className="inline-flex items-center gap-2 lg:invisible">
            <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-electric text-xs font-bold text-white">
              LO
            </span>
            <span className="text-base font-semibold tracking-tight text-graphite">
              Lead<span className="text-electric">Orbit</span>
            </span>
          </Link>
          {headerAction ? (
            <div className="text-right text-sm text-slate-mute">{headerAction}</div>
          ) : null}
        </header>

        <div className="flex flex-1 items-center justify-center py-8 sm:py-12">
          <div className="w-full max-w-[440px] animate-rise">
            <div className="rounded-2xl border border-slate-line bg-white p-6 shadow-panel sm:p-8">
              <div className="mb-6">
                <h1 className="text-2xl font-semibold tracking-tight text-graphite">{title}</h1>
                {subtitle ? (
                  <p className="mt-1.5 text-sm leading-relaxed text-slate-mute">{subtitle}</p>
                ) : null}
              </div>

              <div>{children}</div>

              {footer ? (
                <div className="mt-6 border-t border-slate-line/70 pt-5 text-center text-sm text-slate-mute">
                  {footer}
                </div>
              ) : null}
            </div>
          </div>
        </div>

        <footer className="flex flex-wrap items-center justify-center gap-x-4 gap-y-1 text-xs text-slate-mute">
          <span>© {new Date().getFullYear()} LeadOrbit</span>
          <span aria-hidden>·</span>
          <Link href="/privacy" className="hover:text-ink">
            Privacy
          </Link>
          <span aria-hidden>·</span>
          <Link href="/terms" className="hover:text-ink">
            Terms
          </Link>
        </footer>
      </main>
    </div>
  );
}

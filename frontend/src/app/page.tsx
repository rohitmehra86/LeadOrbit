"use client";

import Link from "next/link";
import { ArrowRight, CheckCircle2, ShieldCheck } from "lucide-react";
import { RedirectIfAuthenticated } from "@/components/auth/RedirectIfAuthenticated";

const STEPS = [
  "List the property & brand kit",
  "Generate Meta-safe AI creatives",
  "Launch paused campaigns for review",
  "Capture, score & assign leads",
  "Move pipeline to booked site visits",
];

export default function MarketingHome() {
  return (
    <RedirectIfAuthenticated>
      <div className="min-h-screen bg-orbit text-ink">
        <header className="mx-auto flex max-w-6xl items-center justify-between px-6 py-5">
          <Link href="/" className="inline-flex items-center gap-2.5">
            <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-electric text-xs font-bold text-white">
              LO
            </span>
            <span className="text-lg font-semibold tracking-tight text-graphite">
              Lead<span className="text-electric">Orbit</span>
            </span>
          </Link>
          <div className="flex items-center gap-2.5">
            <Link href="/login" className="btn-ghost">
              Sign in
            </Link>
            <Link href="/signup" className="btn-signal">
              Start free
            </Link>
          </div>
        </header>

        <section className="mx-auto grid max-w-6xl gap-10 px-6 pb-20 pt-10 lg:grid-cols-[1.15fr_0.85fr] lg:items-center">
          <div className="animate-rise">
            <p className="inline-flex items-center gap-1.5 rounded-full border border-electric/20 bg-white px-3 py-1 text-xs font-semibold text-electric">
              <ShieldCheck className="size-3.5" aria-hidden />
              Real estate growth platform
            </p>
            <h1 className="mt-4 max-w-xl text-4xl font-semibold leading-[1.1] tracking-tight text-graphite md:text-5xl">
              Meta ads to pipeline revenue — with enterprise clarity.
            </h1>
            <p className="mt-4 max-w-lg text-base leading-relaxed text-slate-mute md:text-lg">
              LeadOrbit helps brokerages and developers run Campaign Wizard, AI creatives, paused
              Meta launches, and CRM follow-ups in one isolated organization workspace.
            </p>
            <div className="mt-8 flex flex-wrap gap-3">
              <Link href="/signup" className="btn-signal px-5 py-2.5">
                Create organization
                <ArrowRight className="size-4" aria-hidden />
              </Link>
              <Link href="/login" className="btn-ghost px-5 py-2.5">
                I already have an account
              </Link>
            </div>
          </div>

          <div className="panel overflow-hidden shadow-panel">
            <div className="bg-hero px-6 py-5 text-white">
              <p className="text-xs font-semibold uppercase tracking-[0.14em] text-white/60">
                Operating system
              </p>
              <p className="mt-2 text-xl font-semibold">From brief to booked visit</p>
            </div>
            <ol className="space-y-0 divide-y divide-slate-line p-2 text-sm">
              {STEPS.map((step, i) => (
                <li key={step} className="flex items-center gap-3 px-4 py-3.5">
                  <span className="inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-md bg-electric-soft text-xs font-bold text-electric">
                    {i + 1}
                  </span>
                  <span className="font-medium text-ink">{step}</span>
                  <CheckCircle2 className="ml-auto size-4 shrink-0 text-electric/70" aria-hidden />
                </li>
              ))}
            </ol>
          </div>
        </section>
      </div>
    </RedirectIfAuthenticated>
  );
}

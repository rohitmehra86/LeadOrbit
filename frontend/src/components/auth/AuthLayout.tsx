"use client";

import Link from "next/link";
import type { ReactNode } from "react";

export function AuthLayout({
  title,
  subtitle,
  children,
  footer,
}: {
  title: string;
  subtitle?: string;
  children: ReactNode;
  footer?: ReactNode;
}) {
  return (
    <div className="flex min-h-screen flex-col bg-[#F7F9FC] px-4 py-8 text-ink sm:px-6 sm:py-12">
      <div className="mx-auto flex w-full max-w-[420px] flex-1 flex-col justify-center">
        <div className="mb-7 text-center">
          <Link
            href="/"
            className="inline-flex items-center justify-center gap-2.5 focus:outline-none focus-visible:ring-2 focus-visible:ring-electric/40 rounded-lg"
          >
            <span className="inline-flex h-10 w-10 items-center justify-center rounded-xl bg-electric text-sm font-bold tracking-tight text-white shadow-[0_6px_16px_rgba(8,120,249,0.28)]">
              LO
            </span>
            <span className="text-[22px] font-bold tracking-tight text-graphite">
              Lead<span className="text-electric">Orbit</span>
            </span>
          </Link>

          <h1 className="mt-5 text-2xl font-semibold tracking-tight text-graphite sm:text-[26px]">
            {title}
          </h1>
          {subtitle ? (
            <p className="mt-1.5 text-sm leading-relaxed text-slate-mute">{subtitle}</p>
          ) : null}
        </div>

        <div className="rounded-2xl border border-slate-line/90 bg-white px-6 py-7 shadow-[0_12px_36px_-18px_rgba(16,24,32,0.14)] sm:px-8 sm:py-8">
          {children}
        </div>

        {footer ? (
          <div className="mt-6 text-center text-sm text-slate-mute">{footer}</div>
        ) : null}
      </div>

      <footer className="mt-10 flex items-center justify-center gap-4 text-xs text-slate-mute">
        <span>© {new Date().getFullYear()} LeadOrbit</span>
        <span aria-hidden>·</span>
        <Link href="/privacy" className="transition hover:text-graphite">
          Privacy
        </Link>
        <span aria-hidden>·</span>
        <Link href="/terms" className="transition hover:text-graphite">
          Terms
        </Link>
      </footer>
    </div>
  );
}

"use client";

import { KeyRound } from "lucide-react";

export type AuthProviderFlags = {
  google: boolean;
  facebook: boolean;
  sso: boolean;
};

function FacebookMark() {
  return (
    <svg className="size-4 shrink-0" viewBox="0 0 24 24" fill="currentColor" aria-hidden>
      <path d="M22 12.06C22 6.5 17.52 2 12 2S2 6.5 2 12.06c0 5.02 3.66 9.18 8.44 9.94v-7.03H7.9v-2.91h2.54V9.84c0-2.52 1.49-3.91 3.78-3.91 1.09 0 2.24.2 2.24.2v2.47h-1.26c-1.24 0-1.63.77-1.63 1.56v1.9h2.78l-.44 2.91h-2.34V22c4.78-.76 8.43-4.92 8.43-9.94z" />
    </svg>
  );
}

function GoogleMark() {
  return (
    <svg className="size-4 shrink-0" viewBox="0 0 24 24" aria-hidden>
      <path
        fill="#4285F4"
        d="M21.8 12.2c0-.7-.1-1.4-.2-2H12v3.8h5.5c-.2 1.2-1 2.3-2.1 3v2.5h3.4c2-1.8 3-4.5 3-7.3z"
      />
      <path
        fill="#34A853"
        d="M12 22c2.8 0 5.1-.9 6.8-2.5l-3.4-2.5c-.9.6-2.1 1-3.4 1-2.6 0-4.9-1.8-5.7-4.2H2.8v2.6C4.5 19.8 8 22 12 22z"
      />
      <path
        fill="#FBBC05"
        d="M6.3 13.8c-.2-.6-.3-1.2-.3-1.8s.1-1.2.3-1.8V7.6H2.8C2.1 9 1.7 10.5 1.7 12s.4 3 1.1 4.4l3.5-2.6z"
      />
      <path
        fill="#EA4335"
        d="M12 6c1.5 0 2.9.5 3.9 1.5l2.9-2.9C17.1 3 14.8 2 12 2 8 2 4.5 4.2 2.8 7.6l3.5 2.6C7.1 7.8 9.4 6 12 6z"
      />
    </svg>
  );
}

export function OAuthButtons({
  providers,
  busyProvider,
  disabled,
  ssoActive,
  onFacebook,
  onGoogle,
  onSso,
}: {
  providers: AuthProviderFlags;
  busyProvider: "facebook" | "google" | "sso" | null;
  disabled?: boolean;
  ssoActive?: boolean;
  onFacebook?: () => void;
  onGoogle?: () => void;
  onSso?: () => void;
}) {
  const showFacebook = Boolean(providers.facebook && onFacebook);
  const showGoogle = Boolean(providers.google && onGoogle);
  const showSso = Boolean(providers.sso && onSso);
  const count = [showFacebook, showGoogle, showSso].filter(Boolean).length;

  if (count === 0) return null;

  const gridClass =
    count === 3
      ? "grid-cols-3"
      : count === 2
        ? "grid-cols-2"
        : "grid-cols-1";

  return (
    <div className={`grid gap-2.5 ${gridClass}`}>
      {showFacebook ? (
        <button
          type="button"
          disabled={disabled || Boolean(busyProvider)}
          onClick={onFacebook}
          className="inline-flex h-11 items-center justify-center gap-1.5 rounded-lg bg-[#1877F2] px-2 text-[13px] font-semibold text-white shadow-sm transition hover:bg-[#166FE5] focus:outline-none focus-visible:ring-2 focus-visible:ring-electric/40 disabled:cursor-not-allowed disabled:opacity-60 sm:gap-2 sm:px-3 sm:text-sm"
        >
          <FacebookMark />
          <span>{busyProvider === "facebook" ? "…" : "Facebook"}</span>
        </button>
      ) : null}

      {showGoogle ? (
        <button
          type="button"
          disabled={disabled || Boolean(busyProvider)}
          onClick={onGoogle}
          className="inline-flex h-11 items-center justify-center gap-1.5 rounded-lg border border-slate-line bg-white px-2 text-[13px] font-semibold text-graphite shadow-sm transition hover:bg-orbit focus:outline-none focus-visible:ring-2 focus-visible:ring-electric/40 disabled:cursor-not-allowed disabled:opacity-60 sm:gap-2 sm:px-3 sm:text-sm"
        >
          <GoogleMark />
          <span>{busyProvider === "google" ? "…" : "Google"}</span>
        </button>
      ) : null}

      {showSso ? (
        <button
          type="button"
          disabled={disabled || Boolean(busyProvider)}
          aria-pressed={Boolean(ssoActive)}
          onClick={onSso}
          className={`inline-flex h-11 items-center justify-center gap-1.5 rounded-lg border px-2 text-[13px] font-semibold shadow-sm transition focus:outline-none focus-visible:ring-2 focus-visible:ring-electric/40 disabled:cursor-not-allowed disabled:opacity-60 sm:gap-2 sm:px-3 sm:text-sm ${
            ssoActive
              ? "border-electric bg-electric-soft text-electric"
              : "border-slate-line bg-white text-graphite hover:bg-orbit"
          }`}
        >
          <KeyRound className="size-4 shrink-0 text-electric" aria-hidden />
          <span>{busyProvider === "sso" ? "…" : "SSO"}</span>
        </button>
      ) : null}
    </div>
  );
}

"use client";

export function SessionCheckScreen({ label = "Checking session…" }: { label?: string }) {
  return (
    <div
      className="flex min-h-screen flex-col items-center justify-center bg-orbit px-6 text-ink"
      role="status"
      aria-live="polite"
    >
      <div className="flex flex-col items-center gap-4">
        <div className="flex items-center gap-2.5">
          <span className="inline-flex h-9 w-9 items-center justify-center rounded-xl bg-electric text-sm font-bold text-white shadow-sm">
            LO
          </span>
          <span className="text-lg font-semibold tracking-tight text-graphite">
            Lead<span className="text-electric">Orbit</span>
          </span>
        </div>
        <div className="flex items-center gap-2.5 text-sm text-slate-mute">
          <span
            aria-hidden
            className="inline-block h-4 w-4 animate-spin rounded-full border-2 border-slate-line border-t-electric"
          />
          <span>{label}</span>
        </div>
      </div>
    </div>
  );
}

import clsx from "clsx";

export function PageHeader({
  title,
  subtitle,
  actions,
}: {
  title: string;
  subtitle?: string;
  actions?: React.ReactNode;
}) {
  return (
    <div className="mb-6 flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
      <div className="animate-rise">
        <h1 className="font-display text-3xl font-bold tracking-tight text-ink md:text-4xl">
          {title}
        </h1>
        {subtitle ? <p className="mt-1 max-w-2xl text-sm text-ink-mute md:text-base">{subtitle}</p> : null}
      </div>
      {actions ? <div className="flex flex-wrap gap-2">{actions}</div> : null}
    </div>
  );
}

export function EmptyState({
  title,
  body,
  action,
}: {
  title: string;
  body: string;
  action?: React.ReactNode;
}) {
  return (
    <div className="panel flex flex-col items-start gap-3 p-8">
      <h3 className="font-display text-xl font-semibold">{title}</h3>
      <p className="max-w-lg text-sm text-ink-mute">{body}</p>
      {action}
    </div>
  );
}

export function ErrorBanner({ message }: { message: string }) {
  return (
    <div className="mb-4 rounded-xl border border-danger/30 bg-danger/10 px-4 py-3 text-sm text-danger">
      {message}
    </div>
  );
}

export function LoadingBlock({ label = "Loading…" }: { label?: string }) {
  return (
    <div className="panel animate-pulse p-8 text-sm text-ink-mute">{label}</div>
  );
}

export function Stat({
  label,
  value,
  hint,
}: {
  label: string;
  value: string | number;
  hint?: string;
}) {
  return (
    <div className="panel p-5">
      <p className="label mb-2">{label}</p>
      <p className="font-display text-3xl font-bold tracking-tight">{value}</p>
      {hint ? <p className="mt-2 text-xs text-ink-mute">{hint}</p> : null}
    </div>
  );
}

export function StageBadge({ stage }: { stage?: string | null }) {
  const tone =
    stage === "won"
      ? "bg-signal/15 text-signal-dim"
      : stage === "lost"
        ? "bg-danger/10 text-danger"
        : "bg-ink/5 text-ink-mute";
  return (
    <span className={clsx("rounded-full px-2.5 py-1 text-xs font-semibold capitalize", tone)}>
      {(stage || "new").replace("_", " ")}
    </span>
  );
}

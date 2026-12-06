import clsx from "clsx";

export function PageHeader({
  title,
  subtitle,
  actions,
  eyebrow,
}: {
  title: string;
  subtitle?: string;
  actions?: React.ReactNode;
  eyebrow?: string;
}) {
  return (
    <div className="mb-6 flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
      <div className="animate-rise">
        {eyebrow ? <p className="mb-1 text-xs font-semibold uppercase tracking-[0.08em] text-slate-mute">{eyebrow}</p> : null}
        <h1 className="text-2xl font-semibold tracking-tight text-ink md:text-[28px] md:leading-tight">
          {title}
        </h1>
        {subtitle ? <p className="mt-1 max-w-2xl text-sm text-slate-mute">{subtitle}</p> : null}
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
      <h3 className="text-lg font-semibold text-ink">{title}</h3>
      <p className="max-w-lg text-sm text-slate-mute">{body}</p>
      {action}
    </div>
  );
}

export function ErrorBanner({ message }: { message: string }) {
  return (
    <div className="mb-4 rounded-lg border border-danger/25 bg-danger-soft px-4 py-3 text-sm text-danger">
      {message}
    </div>
  );
}

export function LoadingBlock({ label = "Loading…" }: { label?: string }) {
  return (
    <div className="panel p-6">
      <div className="skeleton mb-3 h-4 w-40" />
      <div className="skeleton mb-2 h-3 w-full" />
      <div className="skeleton h-3 w-2/3" />
      <p className="mt-4 text-sm text-slate-mute">{label}</p>
    </div>
  );
}

export function Stat({
  label,
  value,
  hint,
  icon,
}: {
  label: string;
  value: string | number;
  hint?: string;
  icon?: React.ReactNode;
}) {
  return (
    <div className="kpi-card">
      <div className="mb-3 flex items-center justify-between gap-2">
        <p className="text-xs font-semibold uppercase tracking-[0.06em] text-slate-mute">{label}</p>
        {icon ? (
          <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-electric-soft text-electric">
            {icon}
          </span>
        ) : null}
      </div>
      <p className="text-[28px] font-semibold tracking-tight text-ink">{value}</p>
      {hint ? <p className="mt-2 text-xs text-slate-mute">{hint}</p> : null}
    </div>
  );
}

export function StageBadge({ stage }: { stage?: string | null }) {
  const s = (stage || "new").toLowerCase();
  const tone =
    s === "won"
      ? "bg-success-soft text-success"
      : s === "lost"
        ? "bg-danger-soft text-danger"
        : s === "qualified" || s === "site_visit" || s === "negotiation"
          ? "bg-electric-soft text-electric-dim"
          : "bg-electric-mist text-slate-mute";
  return (
    <span className={clsx("inline-flex rounded-md px-2 py-0.5 text-xs font-semibold capitalize", tone)}>
      {s.replace("_", " ")}
    </span>
  );
}

export function StatusPill({
  children,
  tone = "neutral",
}: {
  children: React.ReactNode;
  tone?: "neutral" | "success" | "warn" | "danger" | "info";
}) {
  const map = {
    neutral: "bg-electric-mist text-slate-mute",
    success: "bg-success-soft text-success",
    warn: "bg-warn-soft text-warn",
    danger: "bg-danger-soft text-danger",
    info: "bg-electric-soft text-electric-dim",
  };
  return (
    <span className={clsx("inline-flex rounded-md px-2 py-0.5 text-xs font-semibold", map[tone])}>
      {children}
    </span>
  );
}

export function Panel({
  title,
  action,
  children,
  className,
}: {
  title?: string;
  action?: React.ReactNode;
  children: React.ReactNode;
  className?: string;
}) {
  return (
    <section className={clsx("panel", className)}>
      {title ? (
        <div className="flex items-center justify-between gap-3 border-b border-slate-line px-5 py-3.5">
          <h2 className="section-title">{title}</h2>
          {action}
        </div>
      ) : null}
      <div className={title ? "p-5" : "p-5"}>{children}</div>
    </section>
  );
}

export function ConfirmDialog({
  open,
  title,
  body,
  confirmLabel = "Confirm",
  danger,
  busy,
  onConfirm,
  onCancel,
}: {
  open: boolean;
  title: string;
  body: string;
  confirmLabel?: string;
  danger?: boolean;
  busy?: boolean;
  onConfirm: () => void;
  onCancel: () => void;
}) {
  if (!open) return null;
  return (
    <div className="fixed inset-0 z-[80] flex items-center justify-center bg-graphite/50 p-4">
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby="confirm-title"
        className="w-full max-w-md rounded-xl border border-slate-line bg-white p-5 shadow-lg"
      >
        <h3 id="confirm-title" className="text-lg font-semibold text-ink">
          {title}
        </h3>
        <p className="mt-2 text-sm text-slate-mute">{body}</p>
        <div className="mt-5 flex justify-end gap-2">
          <button type="button" className="btn-ghost" onClick={onCancel} disabled={busy}>
            Cancel
          </button>
          <button
            type="button"
            className={danger ? "btn-signal bg-danger hover:bg-danger" : "btn-signal"}
            onClick={onConfirm}
            disabled={busy}
          >
            {busy ? "Working…" : confirmLabel}
          </button>
        </div>
      </div>
    </div>
  );
}

export function ToastStack({
  items,
  onDismiss,
}: {
  items: Array<{ id: string; message: string; tone?: "ok" | "error" | "info" }>;
  onDismiss: (id: string) => void;
}) {
  if (!items.length) return null;
  return (
    <div className="pointer-events-none fixed bottom-4 right-4 z-[90] flex w-[min(360px,calc(100vw-2rem))] flex-col gap-2">
      {items.map((t) => (
        <div
          key={t.id}
          className={clsx(
            "pointer-events-auto rounded-lg border px-4 py-3 text-sm shadow-lg",
            t.tone === "error"
              ? "border-danger/30 bg-danger-soft text-danger"
              : t.tone === "ok"
                ? "border-success/30 bg-success-soft text-success"
                : "border-slate-line bg-white text-ink",
          )}
        >
          <div className="flex items-start justify-between gap-3">
            <p>{t.message}</p>
            <button
              type="button"
              className="text-xs font-semibold opacity-70"
              onClick={() => onDismiss(t.id)}
            >
              Dismiss
            </button>
          </div>
        </div>
      ))}
    </div>
  );
}

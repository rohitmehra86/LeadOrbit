"use client";

import { useEffect, useRef, useState, type ReactNode } from "react";
import Link from "next/link";
import clsx from "clsx";
import { MoreHorizontal } from "lucide-react";

export type MenuItem =
  | { kind: "link"; label: string; href: string; icon?: ReactNode; external?: boolean }
  | { kind: "button"; label: string; onClick: () => void; icon?: ReactNode; danger?: boolean; disabled?: boolean }
  | { kind: "separator" };

/**
 * The "⋯" button on a campaign card: every less common action (edit, budget, Ads Manager,
 * delete) in one menu, so each card shows only its main next step. Closes on Escape, outside
 * click or after choosing.
 */
export function CampaignActionsMenu({ label, items }: { label: string; items: MenuItem[] }) {
  const [open, setOpen] = useState(false);
  const box = useRef<HTMLDivElement>(null);
  const button = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!open) return;
    const onDown = (e: MouseEvent) => {
      if (box.current && !box.current.contains(e.target as Node)) setOpen(false);
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        setOpen(false);
        button.current?.focus();
      }
      if (e.key === "ArrowDown" || e.key === "ArrowUp") {
        const all = Array.from(box.current?.querySelectorAll<HTMLElement>("[role=menuitem]:not([aria-disabled=true])") ?? []);
        if (!all.length) return;
        e.preventDefault();
        const i = all.indexOf(document.activeElement as HTMLElement);
        all[(i + (e.key === "ArrowDown" ? 1 : all.length - 1)) % all.length].focus();
      }
    };
    document.addEventListener("mousedown", onDown);
    document.addEventListener("keydown", onKey);
    box.current?.querySelector<HTMLElement>("[role=menuitem]")?.focus();
    return () => {
      document.removeEventListener("mousedown", onDown);
      document.removeEventListener("keydown", onKey);
    };
  }, [open]);

  const row = "flex w-full items-center gap-2.5 px-3 py-2 text-left text-sm outline-none focus:bg-mist hover:bg-mist";

  return (
    <div ref={box} className="relative">
      <button
        ref={button}
        type="button"
        className="btn-ghost h-full px-2.5"
        aria-label={label}
        aria-haspopup="menu"
        aria-expanded={open}
        onClick={() => setOpen((x) => !x)}
      >
        <MoreHorizontal size={18} aria-hidden />
      </button>
      {open ? (
        <div role="menu" className="absolute right-0 z-30 mt-1 w-60 overflow-hidden rounded-xl border border-ink/10 bg-white py-1 shadow-lg">
          {items.map((it, i) =>
            it.kind === "separator" ? (
              <div key={`sep-${i}`} role="separator" className="my-1 border-t border-ink/10" />
            ) : it.kind === "link" ? (
              it.external ? (
                <a
                  key={it.label}
                  role="menuitem"
                  href={it.href}
                  target="_blank"
                  rel="noopener noreferrer"
                  className={clsx(row, "text-ink")}
                  onClick={() => setOpen(false)}
                >
                  {it.icon}
                  {it.label}
                </a>
              ) : (
                <Link key={it.label} role="menuitem" href={it.href} className={clsx(row, "text-ink")} onClick={() => setOpen(false)}>
                  {it.icon}
                  {it.label}
                </Link>
              )
            ) : (
              <button
                key={it.label}
                type="button"
                role="menuitem"
                aria-disabled={it.disabled || undefined}
                disabled={it.disabled}
                className={clsx(row, it.danger ? "text-danger" : "text-ink", it.disabled && "opacity-50")}
                onClick={() => {
                  setOpen(false);
                  it.onClick();
                }}
              >
                {it.icon}
                {it.label}
              </button>
            ),
          )}
        </div>
      ) : null}
    </div>
  );
}

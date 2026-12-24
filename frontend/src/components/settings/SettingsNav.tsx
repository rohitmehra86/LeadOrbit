"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import clsx from "clsx";

const LINKS = [
  { href: "users", label: "Users" },
  { href: "roles", label: "Roles" },
  { href: "permissions", label: "Permissions" },
  { href: "teams", label: "Teams" },
  { href: "security", label: "Security" },
  { href: "audit-logs", label: "Audit logs" },
  { href: "approvals", label: "Approvals" },
];

export function SettingsNav({ orgId }: { orgId: string }) {
  const pathname = usePathname();
  return (
    <div className="mb-6 flex flex-wrap gap-2">
      {LINKS.map((link) => {
        const href = `/app/${orgId}/settings/${link.href}`;
        const active = pathname === href;
        return (
          <Link
            key={link.href}
            href={href}
            className={clsx(
              "rounded-full px-3 py-1.5 text-xs font-semibold",
              active ? "bg-electric text-white" : "bg-white text-ink ring-1 ring-slate-line",
            )}
          >
            {link.label}
          </Link>
        );
      })}
    </div>
  );
}

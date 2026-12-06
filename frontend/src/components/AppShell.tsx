"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import {
  BarChart3,
  Building2,
  CreditCard,
  LayoutDashboard,
  LineChart,
  Megaphone,
  MessageSquareText,
  Settings,
  Sparkles,
  Users,
  Workflow,
  Link2,
  LogOut,
  Menu,
  Wand2,
  X,
} from "lucide-react";
import { useState } from "react";
import { useAuth } from "@/lib/auth";
import clsx from "clsx";

const links = [
  { href: "dashboard", label: "Dashboard", icon: LayoutDashboard },
  { href: "properties", label: "Properties", icon: Building2 },
  { href: "meta", label: "Meta Connect", icon: Link2 },
  { href: "wizard", label: "Campaign Wizard", icon: Wand2 },
  { href: "studio", label: "Creative Studio", icon: Sparkles },
  { href: "marketing", label: "Campaign Builder", icon: Megaphone },
  { href: "campaigns", label: "Campaigns", icon: Workflow },
  { href: "leads", label: "Lead inbox", icon: Users },
  { href: "copilot", label: "AI Copilot", icon: Sparkles },
  { href: "crm", label: "CRM Pipeline", icon: Workflow },
  { href: "sales-copilot", label: "Sales Copilot", icon: MessageSquareText },
  { href: "analyst", label: "Marketing Analyst", icon: LineChart },
  { href: "team", label: "Team", icon: Users },
  { href: "reports", label: "Reports", icon: BarChart3 },
  { href: "billing", label: "Billing", icon: CreditCard },
  { href: "settings", label: "Settings", icon: Settings },
];

export function AppShell({
  orgId,
  children,
}: {
  orgId: string;
  children: React.ReactNode;
}) {
  const pathname = usePathname();
  const router = useRouter();
  const { user, organizations, setOrgId, logout } = useAuth();
  const [open, setOpen] = useState(false);

  return (
    <div className="min-h-screen bg-orbit text-ink">
      <div className="mx-auto flex min-h-screen max-w-[1440px]">
        <aside
          className={clsx(
            "fixed inset-y-0 left-0 z-40 w-72 border-r border-ink/10 bg-white/80 p-5 backdrop-blur-xl transition lg:static lg:translate-x-0",
            open ? "translate-x-0" : "-translate-x-full",
          )}
        >
          <div className="mb-8 flex items-center justify-between">
            <Link href={`/app/${orgId}/dashboard`} className="font-display text-2xl font-bold tracking-tight">
              Lead<span className="text-signal">Orbit</span>
            </Link>
            <button className="lg:hidden" onClick={() => setOpen(false)} aria-label="Close menu">
              <X size={18} />
            </button>
          </div>

          <label className="label">Organization</label>
          <select
            className="field mb-6"
            value={orgId}
            onChange={(e) => {
              setOrgId(e.target.value);
              router.push(`/app/${e.target.value}/dashboard`);
            }}
          >
            {organizations.map((o) => (
              <option key={o.orgId} value={o.orgId}>
                {o.orgName} ({o.role})
              </option>
            ))}
          </select>

          <nav className="space-y-1">
            {links.map((link) => {
              const href = `/app/${orgId}/${link.href}`;
              const active = pathname?.startsWith(href);
              const Icon = link.icon;
              return (
                <Link
                  key={link.href}
                  href={href}
                  onClick={() => setOpen(false)}
                  className={clsx("nav-link", active && "nav-link-active")}
                >
                  <Icon size={16} />
                  {link.label}
                </Link>
              );
            })}
          </nav>

          <div className="mt-8 border-t border-ink/10 pt-4">
            <p className="truncate text-sm font-medium">{user?.fullName}</p>
            <p className="truncate text-xs text-ink-mute">{user?.email}</p>
            <button
              className="btn-ghost mt-3 w-full"
              onClick={() => {
                logout();
                router.push("/login");
              }}
            >
              <LogOut size={14} /> Sign out
            </button>
          </div>
        </aside>

        <div className="flex min-h-screen flex-1 flex-col">
          <header className="sticky top-0 z-30 flex items-center justify-between border-b border-ink/10 bg-white/70 px-4 py-3 backdrop-blur-md lg:px-8">
            <button className="btn-ghost lg:hidden" onClick={() => setOpen(true)} aria-label="Open menu">
              <Menu size={16} /> Menu
            </button>
            <p className="hidden text-sm text-ink-mute lg:block">
              Real estate ads → leads → revenue
            </p>
            <span className="rounded-full bg-signal/15 px-3 py-1 text-xs font-semibold text-signal-dim">
              Org {orgId.slice(0, 8)}…
            </span>
          </header>
          <main className="flex-1 px-4 py-6 lg:px-8 lg:py-8">{children}</main>
        </div>
      </div>
      {open && (
        <button
          className="fixed inset-0 z-30 bg-ink/40 lg:hidden"
          aria-label="Close overlay"
          onClick={() => setOpen(false)}
        />
      )}
    </div>
  );
}

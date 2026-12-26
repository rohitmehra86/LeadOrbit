"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import {
  BarChart3,
  Bell,
  Building2,
  ChevronLeft,
  ChevronRight,
  CreditCard,
  LayoutDashboard,
  LineChart,
  Link2,
  LogOut,
  Menu,
  MessageCircle,
  MessageSquareText,
  Search,
  Settings,
  Sparkles,
  Users,
  Wand2,
  Workflow,
  X,
} from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import { useAuth } from "@/lib/auth";
import { api } from "@/lib/api";
import { can, type AccessPayload } from "@/lib/permissions";
import clsx from "clsx";

type NavItem = {
  href: string;
  label: string;
  icon: React.ComponentType<{ size?: number; className?: string }>;
  permission?: string;
};

type NavGroup = { title: string; items: NavItem[] };

const NAV: NavGroup[] = [
  {
    title: "Overview",
    items: [{ href: "dashboard", label: "Dashboard", icon: LayoutDashboard }],
  },
  {
    title: "AI & Marketing",
    items: [
      { href: "studio", label: "Creative Studio", icon: Sparkles, permission: "ads.manage_creatives" },
      { href: "wizard", label: "Campaign Wizard", icon: Wand2, permission: "ads.create" },
      { href: "campaigns", label: "Campaigns", icon: Workflow, permission: "ads.view" },
      { href: "analyst", label: "Marketing Analytics", icon: LineChart, permission: "analytics.view" },
    ],
  },
  {
    title: "Sales",
    items: [
      { href: "leads", label: "Leads", icon: Users, permission: "leads.view" },
      { href: "comments", label: "Ad comments", icon: MessageCircle, permission: "ads.view" },
      { href: "crm", label: "CRM Pipeline", icon: Workflow, permission: "leads.view" },
      { href: "sales-copilot", label: "Follow-ups", icon: MessageSquareText },
      { href: "properties", label: "Properties", icon: Building2 },
    ],
  },
  {
    title: "Management",
    items: [
      { href: "team", label: "Team", icon: Users, permission: "users.view" },
      { href: "reports", label: "Reports", icon: BarChart3, permission: "reports.view" },
      { href: "meta", label: "Integrations", icon: Link2, permission: "integrations.view" },
    ],
  },
  {
    title: "Configuration",
    items: [
      { href: "billing", label: "Billing", icon: CreditCard, permission: "billing.view" },
      { href: "settings", label: "Settings", icon: Settings },
    ],
  },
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
  const { user, token, organizations, setOrgId, logout } = useAuth();
  const [mobileOpen, setMobileOpen] = useState(false);
  const [collapsed, setCollapsed] = useState(false);
  const [search, setSearch] = useState("");
  const [notifOpen, setNotifOpen] = useState(false);
  const [unread, setUnread] = useState(0);
  const [access, setAccess] = useState<AccessPayload | null>(null);
  const [notifs, setNotifs] = useState<
    Array<{ id: string; title: string; body: string; kind: string; readAt?: string | null }>
  >([]);

  const org = useMemo(
    () => organizations.find((o) => o.orgId === orgId),
    [organizations, orgId],
  );

  useEffect(() => {
    if (!token || !orgId) return;
    api<AccessPayload>(`/api/v1/orgs/${orgId}/access`, { token })
      .then(setAccess)
      .catch(() => setAccess(null));
  }, [token, orgId]);

  useEffect(() => {
    if (!token || !orgId) return;
    api<{ items: typeof notifs; unread: number }>(`/api/v1/orgs/${orgId}/notifications`, {
      token,
    })
      .then((r) => {
        setNotifs(r.items || []);
        setUnread(r.unread || 0);
      })
      .catch(() => undefined);
  }, [token, orgId, pathname]);

  function onSearchSubmit(e: React.FormEvent) {
    e.preventDefault();
    const q = search.trim().toLowerCase();
    if (!q) return;
    if (q.includes("lead")) router.push(`/app/${orgId}/leads`);
    else if (q.includes("campaign") || q.includes("wizard")) router.push(`/app/${orgId}/wizard`);
    else if (q.includes("crm") || q.includes("pipeline")) router.push(`/app/${orgId}/crm`);
    else if (q.includes("propert")) router.push(`/app/${orgId}/properties`);
    else if (q.includes("meta") || q.includes("integrat")) router.push(`/app/${orgId}/meta`);
    else if (q.includes("bill")) router.push(`/app/${orgId}/billing`);
    else if (q.includes("ai") || q.includes("studio")) router.push(`/app/${orgId}/studio`);
    else router.push(`/app/${orgId}/leads`);
  }

  // The collapsed rail is a desktop-only preference; the mobile drawer is always full width.
  const isCollapsed = collapsed && !mobileOpen;
  const sidebarWidth = isCollapsed ? "w-[72px]" : "w-[260px]";

  // Mobile drawer: lock page scroll behind it and close it with Escape.
  useEffect(() => {
    if (!mobileOpen) return;
    const prev = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") setMobileOpen(false);
    };
    window.addEventListener("keydown", onKey);
    return () => {
      document.body.style.overflow = prev;
      window.removeEventListener("keydown", onKey);
    };
  }, [mobileOpen]);

  // Close the drawer and notification panel whenever the route changes.
  useEffect(() => {
    setMobileOpen(false);
    setNotifOpen(false);
  }, [pathname]);

  return (
    <div className="min-h-screen bg-orbit text-ink">
      <div className="flex min-h-screen">
        <aside
          className={clsx(
            "fixed inset-y-0 left-0 z-40 flex max-w-[85vw] flex-col bg-graphite text-white transition-all duration-200 lg:sticky lg:top-0 lg:h-screen lg:max-w-none lg:shrink-0",
            sidebarWidth,
            mobileOpen ? "translate-x-0" : "-translate-x-full lg:translate-x-0",
          )}
        >
          <div className={clsx("flex h-14 items-center border-b border-white/10", isCollapsed ? "justify-center px-2" : "justify-between px-4")}>
            <Link href={`/app/${orgId}/dashboard`} className="flex items-center gap-2.5">
              <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-electric text-sm font-bold">
                LO
              </span>
              {!isCollapsed ? (
                <span className="text-[15px] font-semibold tracking-tight">
                  Lead<span className="text-electric">Orbit</span>
                </span>
              ) : null}
            </Link>
            <button
              type="button"
              className="rounded-md p-1 text-white/60 hover:bg-white/5 hover:text-white lg:hidden"
              onClick={() => setMobileOpen(false)}
              aria-label="Close menu"
            >
              <X size={18} />
            </button>
          </div>

          {!isCollapsed ? (
            <div className="border-b border-white/10 px-3 py-3">
              <label className="mb-1.5 block text-[10px] font-semibold uppercase tracking-[0.08em] text-white/40">
                Organization
              </label>
              <select
                className="w-full rounded-lg border border-white/10 bg-white/5 px-2.5 py-2 text-xs text-white outline-none focus:border-electric"
                value={orgId}
                onChange={(e) => {
                  if (e.target.value === "__create__") {
                    router.push("/onboarding");
                    return;
                  }
                  setOrgId(e.target.value);
                  router.push(`/app/${e.target.value}/dashboard`);
                }}
              >
                {organizations.map((o) => (
                  <option key={o.orgId} value={o.orgId} className="text-ink">
                    {o.orgName} ({o.role})
                  </option>
                ))}
                <option value="__create__" className="text-ink">
                  + Create new organization
                </option>
              </select>
            </div>
          ) : null}

          <nav className="flex-1 space-y-5 overflow-y-auto px-2 py-4">
            {NAV.map((group) => {
              const items = group.items.filter(
                (link) => !link.permission || !access || can(access, link.permission),
              );
              if (items.length === 0) return null;
              return (
              <div key={group.title}>
                {!isCollapsed ? (
                  <p className="mb-1.5 px-3 text-[10px] font-semibold uppercase tracking-[0.1em] text-white/35">
                    {group.title}
                  </p>
                ) : null}
                <div className="space-y-0.5">
                  {items.map((link) => {
                    const href = `/app/${orgId}/${link.href}`;
                    const active = Boolean(pathname?.startsWith(href));
                    const Icon = link.icon;
                    return (
                      <Link
                        key={link.href}
                        href={href}
                        title={link.label}
                        onClick={() => setMobileOpen(false)}
                        className={clsx(
                          "nav-link",
                          active && "nav-link-active",
                          isCollapsed && "justify-center px-0",
                        )}
                      >
                        <Icon size={16} className="shrink-0" />
                        {!isCollapsed ? <span>{link.label}</span> : null}
                      </Link>
                    );
                  })}
                </div>
              </div>
            );
            })}
          </nav>

          <div className="border-t border-white/10 p-3">
            <button
              type="button"
              className="mb-2 hidden w-full items-center justify-center gap-2 rounded-lg border border-white/10 px-2 py-2 text-xs text-white/70 hover:bg-white/5 lg:flex"
              onClick={() => setCollapsed((c) => !c)}
            >
              {collapsed ? <ChevronRight size={14} /> : <ChevronLeft size={14} />}
              {!collapsed ? "Collapse" : null}
            </button>
            {!isCollapsed ? (
              <div className="rounded-lg bg-white/5 px-3 py-2.5">
                <p className="truncate text-sm font-medium">{user?.fullName}</p>
                <p className="truncate text-xs text-white/50">{user?.email}</p>
                <p className="mt-1 text-[11px] text-white/40">
                  {org?.role ? `${org.role} · ` : ""}
                  {org?.orgName || "Organization"}
                </p>
                <button
                  className="mt-3 inline-flex w-full items-center justify-center gap-2 rounded-lg border border-white/10 px-2 py-1.5 text-xs font-medium text-white/80 hover:bg-white/5"
                  onClick={async () => {
                    await logout();
                    router.replace("/login");
                  }}
                >
                  <LogOut size={13} /> Sign out
                </button>
              </div>
            ) : (
              <button
                className="mx-auto flex h-9 w-9 items-center justify-center rounded-lg border border-white/10 text-white/70 hover:bg-white/5"
                onClick={async () => {
                  await logout();
                  router.replace("/login");
                }}
                aria-label="Sign out"
              >
                <LogOut size={14} />
              </button>
            )}
          </div>
        </aside>

        <div className="flex min-h-screen min-w-0 flex-1 flex-col">
          <header className="sticky top-0 z-30 flex h-14 items-center gap-3 border-b border-slate-line bg-white/95 px-3 backdrop-blur lg:px-6">
            <button
              type="button"
              className="btn-ghost lg:hidden"
              onClick={() => setMobileOpen(true)}
              aria-label="Open menu"
            >
              <Menu size={16} />
            </button>
            <Link
              href={`/app/${orgId}/dashboard`}
              className="flex shrink-0 items-center gap-2 md:hidden"
              aria-label="LeadOrbit dashboard"
            >
              <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-electric text-xs font-bold text-white">
                LO
              </span>
              <span className="hidden text-[15px] font-semibold tracking-tight min-[400px]:inline">
                Lead<span className="text-electric">Orbit</span>
              </span>
            </Link>

            <form onSubmit={onSearchSubmit} className="relative mx-auto hidden w-full min-w-0 max-w-xl md:block">
              <Search size={15} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-slate-mute" />
              <input
                className="field h-9 pl-9 pr-16"
                placeholder="Search properties, leads, campaigns…"
                value={search}
                onChange={(e) => setSearch(e.target.value)}
              />
              <span className="pointer-events-none absolute right-2.5 top-1/2 hidden -translate-y-1/2 rounded border lg:inline border-slate-line px-1.5 py-0.5 text-[10px] font-medium text-slate-mute">
                ⌘ K
              </span>
            </form>

            <div className="ml-auto flex shrink-0 items-center gap-2">
              <div className="relative">
                <button
                  type="button"
                  className="btn-ghost relative h-9 w-9 px-0"
                  aria-label="Notifications"
                  onClick={() => setNotifOpen((v) => !v)}
                >
                  <Bell size={15} />
                  {unread > 0 ? (
                    <span className="absolute right-1 top-1 inline-flex h-4 min-w-4 items-center justify-center rounded-full bg-electric px-1 text-[10px] font-bold text-white">
                      {unread > 9 ? "9+" : unread}
                    </span>
                  ) : null}
                </button>
                {notifOpen ? (
                  <div className="fixed inset-x-3 top-16 z-50 rounded-xl border border-slate-line bg-white p-2 shadow-lg sm:absolute sm:inset-x-auto sm:right-0 sm:top-11 sm:w-80">
                    <div className="mb-2 flex items-center justify-between px-2 py-1">
                      <p className="text-xs font-semibold uppercase tracking-wide text-slate-mute">
                        Notifications
                      </p>
                      <button
                        type="button"
                        className="text-xs font-semibold text-electric"
                        onClick={() => {
                          if (!token) return;
                          api(`/api/v1/orgs/${orgId}/notifications/read-all`, {
                            method: "POST",
                            token,
                          })
                            .then(() => {
                              setUnread(0);
                              setNotifs((n) => n.map((x) => ({ ...x, readAt: "now" })));
                            })
                            .catch(() => undefined);
                        }}
                      >
                        Mark all read
                      </button>
                    </div>
                    <ul className="max-h-72 space-y-1 overflow-y-auto">
                      {notifs.length === 0 ? (
                        <li className="px-2 py-6 text-center text-xs text-slate-mute">
                          No notifications yet
                        </li>
                      ) : (
                        notifs.slice(0, 12).map((n) => (
                          <li
                            key={n.id}
                            className={clsx(
                              "rounded-lg px-2 py-2 text-sm",
                              n.readAt ? "opacity-70" : "bg-electric-mist/50",
                            )}
                          >
                            <p className="font-medium text-ink">{n.title}</p>
                            <p className="text-xs text-slate-mute">{n.body}</p>
                          </li>
                        ))
                      )}
                    </ul>
                    <p className="mt-2 px-2 text-[11px] text-slate-mute">
                      In-app only. Email/WhatsApp delivery requires a configured provider.
                    </p>
                  </div>
                ) : null}
              </div>
              <div className="hidden max-w-[200px] items-center gap-2 rounded-lg border border-slate-line px-2 py-1 lg:flex">
                <span className="inline-flex h-7 w-7 items-center justify-center rounded-full bg-electric-soft text-xs font-semibold text-electric-dim">
                  {(user?.fullName || "U").slice(0, 1).toUpperCase()}
                </span>
                <div className="min-w-0">
                  <p className="truncate text-xs font-semibold">{user?.fullName}</p>
                  <p className="truncate text-[10px] text-slate-mute">{org?.orgName}</p>
                </div>
              </div>
            </div>
          </header>

          <main className="min-w-0 flex-1 px-4 py-5 lg:px-6 lg:py-6">{children}</main>
        </div>
      </div>

      {mobileOpen ? (
        <button
          type="button"
          className="fixed inset-0 z-30 bg-graphite/50 lg:hidden"
          aria-label="Close overlay"
          onClick={() => setMobileOpen(false)}
        />
      ) : null}
    </div>
  );
}

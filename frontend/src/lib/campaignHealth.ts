/**
 * Campaign health for dealers: the numbers from GET /campaigns/{id}/performance turned into
 * "results", "cost per lead", "budget left", "days of money left" and plain suggestions.
 */

export type PerfStats = {
  impressions: number;
  reach: number;
  frequency: number;
  /** Meta insights spend. Null when Meta has not reported spend. */
  spend: number | null;
  clicks: number;
  /** Link click-through rate, in percent. */
  ctr: number;
  cpm: number;
  metaLeads: number;
  chats: number;
};

export type PerfBudget = {
  type: "daily" | "lifetime";
  amount: number;
  /** Daily: left today. Lifetime: left overall. Null when Meta didn't say. */
  remaining: number | null;
  startTime: string | null;
  endTime: string | null;
  deliveryStatus: string | null;
  /** LEARNING, SUCCESS or FAIL ("learning limited"). */
  learning: string | null;
};

export type PerfAccount = {
  currency: string;
  status: "ok" | "payment" | "review" | "disabled" | "closed";
  statusText: string;
  amountSpent: number;
  spendCap: number | null;
  spendCapLeft: number | null;
  balanceDue: number;
  prepaid: boolean;
  funding: string | null;
  hasPaymentMethod: boolean;
  /** Prepaid funds left, when Meta shows them. */
  available: number | null;
  billingUrl: string | null;
};

export type Performance = {
  /** When these numbers were read from Meta (LeadOrbit saves them for up to 15 minutes). */
  cachedAt?: string;
  fromCache?: boolean;
  /** Meta couldn't be reached, so older saved numbers are shown. */
  staleWarning?: string;
  demo: boolean;
  live: boolean;
  currency: string;
  /** Leads saved in LeadOrbit for this campaign. */
  leads: number;
  /** What happened to the leads afterwards (CRM stages). */
  funnel?: import("./leadFunnel").LeadFunnel;
  totals: PerfStats | null;
  today: PerfStats | null;
  days: (PerfStats & { date: string })[];
  /** Results split by Facebook / Instagram. */
  platforms?: PlatformStats[];
  /** One row per ad (photo design). */
  designs?: DesignStats[];
  budget?: PerfBudget;
  account?: PerfAccount;
  warnings: string[];
};

export type PlatformStats = PerfStats & { platform: string };
export type DesignStats = PerfStats & { adId: string; name: string; status: string; imageUrl: string };

/** Leads (the larger of LeadOrbit's count and Meta's) plus WhatsApp chats started. */
export function results(leadsInApp: number, s: PerfStats | null | undefined): number {
  if (!s) return leadsInApp;
  return Math.max(leadsInApp, s.metaLeads) + s.chats;
}

export function costPerResult(spend: number, n: number): number | null {
  return n > 0 && spend > 0 ? spend / n : null;
}

/** Meta spend for health math. Unknown spend is not treated as a made-up amount on screen. */
export function knownSpend(spend: number | null | undefined): number {
  return spend != null && Number.isFinite(spend) ? spend : 0;
}

/** Show Meta spend, or — when Meta has not reported it. Never substitutes a budget. */
export function formatSpend(amount: number | null | undefined, currency = "INR"): string {
  if (amount == null || !Number.isFinite(amount)) return "—";
  return formatAmount(amount, currency);
}

/** Whole days until `end` (rounded up), or null for no end date. */
export function daysLeft(end: string | null | undefined, now = new Date()): number | null {
  if (!end) return null;
  const t = Date.parse(end);
  if (!Number.isFinite(t)) return null;
  return Math.max(0, Math.ceil((t - now.getTime()) / 86_400_000));
}

/**
 * Money the campaign still needs to run to its end date (daily × days left, or what's left of
 * a lifetime budget). Null when it has no end date and a daily budget (runs until stopped).
 */
export function moneyStillNeeded(b: PerfBudget | undefined, spent: number, now = new Date()): number | null {
  if (!b) return null;
  if (b.type === "lifetime") return Math.max(0, b.remaining ?? b.amount - spent);
  const d = daysLeft(b.endTime, now);
  return d == null ? null : d * b.amount;
}

/** How many days of ads the prepaid balance pays for at the daily rate. */
export function daysOfFunds(a: PerfAccount | undefined, b: PerfBudget | undefined, now = new Date()): number | null {
  if (!a || a.available == null || !b) return null;
  const perDay = b.type === "daily" ? b.amount : lifetimePerDay(b, now);
  return perDay > 0 ? Math.floor(a.available / perDay) : null;
}

function lifetimePerDay(b: PerfBudget, now: Date): number {
  const d = daysLeft(b.endTime, now);
  return d && d > 0 ? (b.remaining ?? b.amount) / d : 0;
}

export type HealthTone = "good" | "info" | "warn" | "bad";
export type HealthAction = "billing" | "budget" | "dates" | "audience" | "creative" | "leads" | "comments";

export type HealthTip = { id: string; tone: HealthTone; title: string; body: string; action?: HealthAction };

/** Rough Indian real-estate cost per lead bands (₹), used only to say "good" or "costly". */
export const CPL_GOOD = 200;
export const CPL_HIGH = 700;

/**
 * Suggestions from the numbers, most urgent first. `active` = the campaign is switched on.
 */
export function healthTips(p: Performance, active: boolean, now = new Date()): HealthTip[] {
  const tips: HealthTip[] = [];
  const t = p.totals;
  const a = p.account;
  const b = p.budget;
  const n = results(p.leads, t);
  const spend = knownSpend(t?.spend);
  const cpl = costPerResult(spend, n);
  const inr = (p.currency || "INR").toUpperCase() === "INR";
  const money = (x: number) => formatAmount(x, p.currency);

  if (a && a.status !== "ok") {
    tips.push({
      id: "account",
      tone: "bad",
      title: a.status === "payment" ? "Payment problem: your ads may stop" : a.statusText,
      body:
        a.status === "payment"
          ? `${a.statusText}.${a.balanceDue > 0 ? ` Amount due: ${money(a.balanceDue)}.` : ""} Pay it in Meta billing to keep ads running.`
          : "Meta has limited this ad account. Open Meta's Account Quality page to ask for a review.",
      action: "billing",
    });
  } else if (a && !a.hasPaymentMethod && !a.prepaid) {
    tips.push({
      id: "no-payment",
      tone: active ? "bad" : "warn",
      title: "No payment method on your ad account",
      body: "Meta can't charge for your ads. Add a card, UPI or prepaid funds in Meta billing.",
      action: "billing",
    });
  }

  const fundDays = daysOfFunds(a, b, now);
  const needed = moneyStillNeeded(b, spend, now);
  // Skip when the balance already covers everything until the end date.
  const coversToEnd = a?.available != null && needed != null && a.available >= needed;
  if (a?.available != null && fundDays != null && fundDays < 3 && !coversToEnd) {
    tips.push({
      id: "funds",
      tone: fundDays < 1 ? "bad" : "warn",
      title: fundDays < 1 ? "Prepaid balance runs out today" : `Prepaid balance lasts about ${fundDays} more day${fundDays === 1 ? "" : "s"}`,
      body: `You have ${money(a.available)} left.${needed ? ` Add about ${money(Math.max(0, needed - a.available))} to run until the end date.` : " Add funds so ads don't stop."}`,
      action: "billing",
    });
  }
  if (a?.spendCapLeft != null && b && a.spendCapLeft < (b.type === "daily" ? b.amount * 2 : 500)) {
    tips.push({
      id: "cap",
      tone: a.spendCapLeft <= 0 ? "bad" : "warn",
      title: a.spendCapLeft <= 0 ? "Account spending limit reached" : "Account spending limit almost reached",
      body: `Only ${money(a.spendCapLeft)} left before your ad account's limit stops all ads. Raise the limit in Meta billing.`,
      action: "billing",
    });
  }

  if (!active) return tips;

  const started = b?.startTime ? Date.parse(b.startTime) : NaN;
  const hoursOn = Number.isFinite(started) ? (now.getTime() - started) / 3_600_000 : 0;
  if (t && t.impressions === 0 && hoursOn > 6) {
    tips.push({
      id: "no-delivery",
      tone: "warn",
      title: "Your ad isn't being shown yet",
      body: "Check that Meta approved the ad and your payment works. Very small areas can also stop delivery; try a larger radius.",
      action: "audience",
    });
  }
  if (b?.learning === "LEARNING" && spend > 0) {
    tips.push({
      id: "learning",
      tone: "info",
      title: "Meta is still learning who to show your ad to",
      body: "This takes 3–5 days. Avoid big changes now; editing restarts the learning.",
    });
  } else if (b?.learning === "FAIL") {
    tips.push({
      id: "learning-limited",
      tone: "warn",
      title: "Too few leads for Meta to improve delivery",
      body: "Widen the area or raise the daily budget a little, so Meta gets enough leads to learn from.",
      action: "audience",
    });
  }
  if (t && t.impressions >= 1500 && t.ctr < 0.6) {
    tips.push({
      id: "low-ctr",
      tone: "warn",
      title: "People see the ad but few tap it",
      body: `Only ${t.ctr.toFixed(2)}% tap. A brighter photo, the price on the image, or a clearer headline usually helps.`,
      action: "creative",
    });
  }
  if (t && t.clicks >= 40 && n === 0) {
    tips.push({
      id: "clicks-no-leads",
      tone: "warn",
      title: "Clicks but no leads",
      body: "People open the ad but don't send their details. Keep the form short and make sure the price and location are clear.",
      action: "leads",
    });
  }
  if (t && t.frequency >= 3.5) {
    tips.push({
      id: "frequency",
      tone: "warn",
      title: "The same people are seeing it again and again",
      body: `Each person saw it about ${t.frequency.toFixed(1)} times. Add a fresh design or widen the area to reach new buyers.`,
      action: "creative",
    });
  }
  if (inr && cpl != null && n >= 3) {
    if (cpl > CPL_HIGH) {
      tips.push({
        id: "cpl-high",
        tone: "warn",
        title: `Leads cost ${money(cpl)} each, which is high`,
        body: "Try another design, a clear offer, or a slightly larger area. Leads for most projects cost ₹150–600.",
        action: "creative",
      });
    } else if (cpl <= CPL_GOOD) {
      tips.push({
        id: "cpl-good",
        tone: "good",
        title: `Doing well: ${money(cpl)} per lead`,
        body: "This ad is working. Raising the daily budget by about 20% can bring more leads at a similar cost.",
        action: "budget",
      });
    }
  }
  const d = daysLeft(b?.endTime, now);
  if (d != null && d <= 2 && (cpl == null || cpl <= CPL_HIGH)) {
    tips.push({
      id: "ending",
      tone: "info",
      title: d === 0 ? "Ends today" : `Ends in ${d} day${d === 1 ? "" : "s"}`,
      body: "If leads are coming in, extend the end date so the ad keeps running.",
      action: "dates",
    });
  }
  if (n > 0) {
    tips.push({
      id: "follow-up",
      tone: "info",
      title: "Call new leads within 5 minutes",
      body: "Buyers enquire with several builders. The first to call usually gets the site visit.",
      action: "leads",
    });
  }
  const order: Record<HealthTone, number> = { bad: 0, warn: 1, good: 2, info: 3 };
  return tips.sort((x, y) => order[x.tone] - order[y.tone]);
}

/** "₹3,150" / "₹1,234.50" for INR, else "USD 12.50". */
export function formatAmount(x: number, currency = "INR"): string {
  const c = (currency || "INR").toUpperCase();
  const whole = Math.abs(x - Math.round(x)) < 0.005;
  const num = x.toLocaleString("en-IN", { minimumFractionDigits: whole ? 0 : 2, maximumFractionDigits: whole ? 0 : 2 });
  return c === "INR" ? `₹${num}` : `${c} ${num}`;
}

/** 18400 → "18.4K", 1250000 → "12.5L" (Indian style for big counts). */
export function compactCount(n: number): string {
  if (n >= 100_000) return `${(n / 100_000).toFixed(n >= 1_000_000 ? 0 : 1).replace(/\.0$/, "")}L`;
  if (n >= 1_000) return `${(n / 1_000).toFixed(1).replace(/\.0$/, "")}K`;
  return String(n);
}

// ---- The simple story for dealers

export type Verdict = { tone: HealthTone; title: string; detail: string };

function hoursRunning(b: PerfBudget | undefined, now: Date): number {
  const t = b?.startTime ? Date.parse(b.startTime) : NaN;
  return Number.isFinite(t) ? Math.max(0, (now.getTime() - t) / 3_600_000) : 0;
}

const leadWord = (k: number) => `${k} lead${k === 1 ? "" : "s"}`;

/**
 * One sentence answering "is my ad working?". Early on it says it's too soon to judge, so
 * dealers don't panic and change everything on day one.
 */
export function verdict(p: Performance, active: boolean, now = new Date()): Verdict {
  const t = p.totals;
  const b = p.budget;
  const n = results(p.leads, t);
  const spend = knownSpend(t?.spend);
  const cpl = costPerResult(spend, n);
  const money = (x: number) => formatAmount(x, p.currency);
  const shown = compactCount(t?.impressions ?? 0);
  const spentText = t?.spend == null ? "an unknown amount" : money(spend);
  const so = `So far: shown ${shown} times, ${leadWord(n)} for ${spentText}.`;

  if (p.account && p.account.status !== "ok") {
    return { tone: "bad", title: "Your ads may stop: there is a payment problem", detail: `${p.account.statusText}. Fix it in Meta billing.` };
  }
  const end = b?.endTime ? Date.parse(b.endTime) : NaN;
  if (Number.isFinite(end) && end < now.getTime()) {
    return n && cpl != null
      ? { tone: "info", title: `Finished: ${leadWord(n)} for ${money(spend)}`, detail: `That's ${money(cpl)} per lead. Run it again, or make a new ad for your next project.` }
      : { tone: "info", title: "Finished without leads", detail: "Next time try a brighter photo, the price on the image, and a wider area." };
  }
  if (!active) {
    return spend > 0
      ? { tone: "info", title: "Paused: nothing is spending", detail: `${so} Turn it back on when you want more leads.` }
      : { tone: "info", title: "Not live yet", detail: "Nothing is spending. Go live when the checks below are green." };
  }
  const hours = hoursRunning(b, now);
  if ((t?.impressions ?? 0) === 0) {
    return hours > 6
      ? { tone: "warn", title: "Your ad isn't being shown", detail: "Meta hasn't shown it to anyone yet. See what to do below." }
      : { tone: "info", title: "Starting up", detail: "Meta is checking and preparing your ad. People usually start seeing it within a few hours." };
  }
  const daily = b?.type === "daily" ? b.amount : 0;
  if (hours < 48 || (daily > 0 && spend < daily * 1.5)) {
    return { tone: "info", title: "Just started: too early to judge", detail: `${so} Give it 2–3 days before changing anything.` };
  }
  if (n === 0 || cpl == null) {
    return {
      tone: spend > CPL_HIGH ? "bad" : "warn",
      title: `No leads yet after ${money(spend)}`,
      detail: `People saw it ${shown} times but nobody sent their details. It needs a change.`,
    };
  }
  if (cpl > CPL_HIGH) {
    return { tone: "warn", title: `Getting leads, but they cost ${money(cpl)} each`, detail: `${leadWord(n)} so far. Most property ads get leads for ₹150–600.` };
  }
  if (cpl <= CPL_GOOD) {
    return { tone: "good", title: `Working well: ${leadWord(n)} at ${money(cpl)} each`, detail: "That's cheaper than most property ads. Keep it running." };
  }
  return { tone: "good", title: `Working: ${leadWord(n)} at ${money(cpl)} each`, detail: "That's normal for property ads (₹150–600 per lead)." };
}

export type FunnelStep = { value: number; label: string; hint: string };

function pct(a: number, b: number): string {
  if (!b) return "0%";
  const v = (a / b) * 100;
  return `${v < 10 ? v.toFixed(1).replace(/\.0$/, "") : Math.round(v)}%`;
}

/** Saw → tapped → enquired, in plain words. */
export function funnel(p: Performance): FunnelStep[] {
  const t = p.totals;
  const n = results(p.leads, t);
  const people = t?.reach ?? 0;
  const tapped = t?.clicks ?? 0;
  const chatsOnly = (t?.chats ?? 0) > 0 && n === t?.chats;
  return [
    { value: people, label: "people saw your ad", hint: t?.impressions ? `${compactCount(t.impressions)} views in total` : "" },
    { value: tapped, label: "tapped to know more", hint: people ? `${pct(tapped, people)} of people` : "" },
    { value: n, label: chatsOnly ? "started a WhatsApp chat" : "sent their details", hint: tapped ? `${pct(n, tapped)} of those who tapped` : "" },
  ];
}

export type Trend = { direction: "better" | "worse" | "steady"; text: string };

/**
 * Last 3 days against the days before, by leads per rupee (so budget changes don't fool it).
 * Null until there is enough to compare.
 */
export function trend(p: Performance): Trend | null {
  const days = p.days || [];
  if (days.length < 5) return null;
  const sum = (rows: PerfStats[]) => rows.reduce((a, r) => ({ spend: a.spend + knownSpend(r.spend), res: a.res + r.metaLeads + r.chats }), { spend: 0, res: 0 });
  const r = sum(days.slice(-3));
  const o = sum(days.slice(0, -3));
  if (r.spend <= 0 || o.spend <= 0 || r.res + o.res < 3) return null;
  const money = (x: number) => formatAmount(x, p.currency);
  const cpl = (x: { spend: number; res: number }) => (x.res ? `${money(Math.round(x.spend / x.res))} per lead` : "no leads");
  const rate = (x: { spend: number; res: number }) => x.res / x.spend;
  if (o.res === 0 || rate(r) > rate(o) * 1.2) {
    return { direction: "better", text: `Getting better: last 3 days ${cpl(r)}, earlier ${cpl(o)}.` };
  }
  if (rate(r) < rate(o) * 0.8) {
    return { direction: "worse", text: `Slowing down: last 3 days ${cpl(r)}, earlier ${cpl(o)}. A fresh design usually helps.` };
  }
  return { direction: "steady", text: `Steady: about ${cpl({ spend: r.spend + o.spend, res: r.res + o.res })} all week.` };
}

const PLATFORM_NAME: Record<string, string> = { facebook: "Facebook", instagram: "Instagram", messenger: "Messenger" };
export const platformName = (x: string) => PLATFORM_NAME[x] || "Other apps";

/** "Instagram brought the most leads (9 of 14)." from the platform split, or null. */
export function platformSummary(p: Performance): string | null {
  const rows = (p.platforms || []).filter((r) => knownSpend(r.spend) > 0 || r.impressions > 0);
  if (rows.length < 2) return null;
  const res = (r: PerfStats) => r.metaLeads + r.chats;
  const total = rows.reduce((a, r) => a + res(r), 0);
  if (total === 0) return `Shown on ${rows.map((r) => platformName(r.platform)).join(" and ")}. No leads from either yet.`;
  const top = [...rows].sort((x, y) => res(y) - res(x) || y.clicks - x.clicks)[0];
  return `${platformName(top.platform)} brought the most leads (${res(top)} of ${total}).`;
}

/** The design with the most leads (then clicks), when 2+ designs have been shown. */
export function bestDesign(p: Performance): DesignStats | null {
  const rows = (p.designs || []).filter((d) => d.impressions > 0);
  if (rows.length < 2) return null;
  return [...rows].sort((x, y) => y.metaLeads + y.chats - (x.metaLeads + x.chats) || y.clicks - x.clicks)[0];
}

/** "Cheap" / "Normal" / "Costly" for a cost per lead; null until there are 3+ leads to judge. */
export function costRating(cpl: number | null, leads: number): { tone: HealthTone; word: string } | null {
  if (cpl == null || leads < 3) return null;
  if (cpl <= CPL_GOOD) return { tone: "good", word: "Cheap" };
  if (cpl <= CPL_HIGH) return { tone: "good", word: "Normal" };
  return { tone: "warn", word: "Costly" };
}

/** One plain line about payments: can the ads keep running? */
export function moneyStatus(p: Performance, now = new Date()): { tone: HealthTone; text: string } | null {
  const a = p.account;
  if (!a) return null;
  const money = (x: number) => formatAmount(x, p.currency);
  if (a.status !== "ok") return { tone: "bad", text: `${a.statusText}. Your ads may stop until it's fixed.` };
  if (!a.hasPaymentMethod && !a.prepaid) return { tone: "bad", text: "No payment method added. Add a card or UPI so the ad can run." };
  if (a.available != null) {
    const d = daysOfFunds(a, p.budget, now);
    if (d === 0 && p.budget) {
      return { tone: "bad", text: `Only ${money(a.available)} balance left. That's less than one day of ads (${money(p.budget.amount)}${p.budget.type === "daily" ? " a day" : ""}).` };
    }
    return {
      tone: d != null && d < 3 ? "warn" : "good",
      text: `${money(a.available)} balance left${d != null ? `: enough for about ${d} day${d === 1 ? "" : "s"} of ads` : ""}.`,
    };
  }
  if (a.balanceDue > 0) return { tone: "good", text: `Payments fine. ${money(a.balanceDue)} will be charged${a.funding ? ` to ${a.funding}` : ""}.` };
  return { tone: "good", text: `Payments fine${a.funding ? `: pays with ${a.funding}` : ""}.` };
}

/** A one-tap change the dealer can apply from the stats panel. */
export type QuickAction =
  | { kind: "budget"; label: string; budgetAmount: number }
  | { kind: "extend"; label: string; endTime: string };

/**
 * One-tap fixes: raise the daily budget ~20% when leads are cheap and the budget runs out, or
 * run 7 more days when a working ad is about to end.
 */
export function quickActions(p: Performance, active: boolean, now = new Date()): QuickAction[] {
  if (!active || !p.budget) return [];
  const out: QuickAction[] = [];
  const b = p.budget;
  const n = results(p.leads, p.totals);
  const cpl = costPerResult(knownSpend(p.totals?.spend), n);
  const working = cpl != null && cpl <= CPL_HIGH && n >= 3;
  if (working && b.type === "daily" && b.remaining != null && b.remaining <= b.amount * 0.15) {
    const next = Math.max(b.amount + 50, Math.round((b.amount * 1.2) / 50) * 50);
    out.push({ kind: "budget", label: `Raise daily budget to ${formatAmount(next, p.currency)}`, budgetAmount: next });
  }
  const d = daysLeft(b.endTime, now);
  if (working && b.endTime && d != null && d <= 2) {
    const end = new Date(Math.max(Date.parse(b.endTime), now.getTime()) + 7 * 86_400_000);
    out.push({
      kind: "extend",
      label: `Run 7 more days (till ${end.toLocaleDateString("en-IN", { day: "numeric", month: "short" })})`,
      endTime: end.toISOString(),
    });
  }
  return out;
}

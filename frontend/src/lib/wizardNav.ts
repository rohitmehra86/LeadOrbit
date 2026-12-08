/**
 * Campaign Wizard URL bookkeeping.
 *
 * The editor rewrites its own address (new=1 → new=<token> → draft=<id> → launched=<id>) and
 * must keep its state across those rewrites. Any other URL change (sidebar, "New campaign",
 * Resume, back button) must start a fresh editor. `n` is the editor's React key.
 */
export type WizardNav = {
  /** URL search string this state was computed for. */
  search: string;
  /** Editor instance number (React key). */
  n: number;
  /** URL the current editor put in the address bar itself (keeps it shown without draft/new). */
  owned: string;
  /** URL the editor has asked for but the router hasn't applied yet. */
  pending: string;
};

export function initialNav(search: string): WizardNav {
  return { search, n: 0, owned: "", pending: "" };
}

/** Call when the URL search string may have changed. Returns the same object when it didn't. */
export function onUrl(nav: WizardNav, search: string): WizardNav {
  if (nav.search === search) return nav;
  const mine = nav.pending !== "" && search === nav.pending;
  return { search, n: mine ? nav.n : nav.n + 1, owned: mine ? search : "", pending: "" };
}

/** Call before the editor replaces the URL with `next`. */
export function adopt(nav: WizardNav, next: string): WizardNav {
  return { ...nav, pending: next };
}

/** What to render for the current URL. */
export function wizardView(nav: WizardNav, params: URLSearchParams): "drafts" | "editor" {
  if (params.get("draft") || params.has("new")) return "editor";
  return nav.owned === nav.search && nav.owned !== "" ? "editor" : "drafts";
}

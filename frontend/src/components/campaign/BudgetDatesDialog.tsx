"use client";

import { useState } from "react";
import { api, ApiError } from "@/lib/api";

/** ISO time → value for <input type="datetime-local"> in the browser's time zone. */
export function toLocalInput(iso: string | null | undefined): string {
  if (!iso) return "";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return "";
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

/** Only the fields the dealer actually changed, as the campaign edit API expects them. */
export function budgetDatesChanges(
  before: { amount: number | null; endTime: string | null },
  amountText: string,
  endLocal: string,
): { body: { budgetAmount?: number; endTime?: string }; error: string } {
  const body: { budgetAmount?: number; endTime?: string } = {};
  const amount = Number(amountText);
  if (!Number.isFinite(amount) || amount < 1) return { body, error: "Enter a budget in rupees." };
  if (amount !== before.amount) body.budgetAmount = Math.round(amount);
  if (endLocal && endLocal !== toLocalInput(before.endTime)) {
    const end = new Date(endLocal);
    if (Number.isNaN(end.getTime())) return { body, error: "Pick a valid end date." };
    if (end.getTime() < Date.now() + 3_600_000) return { body, error: "The end date must be at least an hour from now." };
    body.endTime = end.toISOString();
  }
  return { body, error: "" };
}

/**
 * Change a campaign's budget and end date from the campaign list, without opening the
 * campaign. Saved straight to Meta.
 */
export function BudgetDatesDialog({
  orgId,
  token,
  metaCampaignId,
  name,
  budgetType,
  amount,
  endTime,
  onClose,
  onSaved,
}: {
  orgId: string;
  token: string;
  metaCampaignId: string;
  name: string;
  budgetType: "daily" | "lifetime";
  amount: number | null;
  endTime: string | null;
  onClose: () => void;
  onSaved: (message: string) => void;
}) {
  const [amountText, setAmountText] = useState(amount != null ? String(amount) : "");
  const [endLocal, setEndLocal] = useState(toLocalInput(endTime));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function save() {
    const { body, error: problem } = budgetDatesChanges({ amount, endTime }, amountText, endLocal);
    if (problem) return setError(problem);
    if (!Object.keys(body).length) return onClose();
    setBusy(true);
    setError("");
    try {
      await api(`/api/v1/orgs/${orgId}/campaigns/${encodeURIComponent(metaCampaignId)}`, { method: "PUT", token, body });
      onSaved("Budget and dates saved on Meta");
    } catch (e) {
      setError(
        e instanceof ApiError && e.status === 403
          ? "Only an owner or manager can change budget and dates."
          : e instanceof ApiError
            ? e.message
            : "Couldn't save. Try again.",
      );
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="fixed inset-0 z-[80] flex items-center justify-center bg-graphite/50 p-4">
      <div role="dialog" aria-modal="true" aria-labelledby="budget-title" className="w-full max-w-md rounded-xl border border-slate-line bg-white p-5 shadow-lg">
        <h3 id="budget-title" className="text-lg font-semibold text-ink">
          Budget and dates
        </h3>
        <p className="mt-1 break-words text-sm text-slate-mute">{name}</p>

        <div className="mt-4 space-y-4">
          <div>
            <label className="label" htmlFor="qb-amount">
              {budgetType === "lifetime" ? "Total budget (₹)" : "Daily budget (₹)"}
            </label>
            <input
              id="qb-amount"
              className="field"
              type="number"
              inputMode="numeric"
              min={1}
              step={50}
              value={amountText}
              onChange={(e) => setAmountText(e.target.value)}
            />
          </div>
          <div>
            <label className="label" htmlFor="qb-end">
              End date and time
            </label>
            <input id="qb-end" className="field" type="datetime-local" value={endLocal} onChange={(e) => setEndLocal(e.target.value)} />
            <p className="mt-1 text-xs text-slate-mute">
              {endTime ? "Move it later to run longer, or earlier to stop sooner." : "Leave empty to run until you pause it."}
            </p>
          </div>
          {error ? (
            <p role="alert" className="rounded-lg bg-danger-soft px-3 py-2 text-sm text-danger">
              {error}
            </p>
          ) : null}
        </div>

        <div className="mt-5 flex justify-end gap-2">
          <button type="button" className="btn-ghost" disabled={busy} onClick={onClose}>
            Cancel
          </button>
          <button type="button" className="btn-signal" disabled={busy} onClick={() => void save()}>
            {busy ? "Saving…" : "Save"}
          </button>
        </div>
      </div>
    </div>
  );
}

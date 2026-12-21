"use client";

import {
  type AdText,
  type AdTextEdits,
  HIGHLIGHTS_MAX,
  HIGHLIGHT_LEN,
  TEXT_FIELDS,
  applyTextEdits,
} from "@/lib/adImage";
import { checkTexts } from "@/lib/adRules";
import { AdRulesPanel } from "./AdRulesPanel";

type Props = {
  /** The campaign's text (before the user's changes). */
  base: AdText;
  edits?: AdTextEdits;
  onEditsChange: (edits: AdTextEdits | undefined) => void;
  /** e.g. "your “Family” ad text", to say where the headline came from. */
  copyName?: string;
  title?: string;
  hint?: string;
};

/** "Text on the image / video": every line editable, kept with the draft. Shared by the photo and Reel makers. */
export function AdTextEditor({
  base,
  edits,
  onEditsChange,
  copyName,
  title = "Text on the image",
  hint = "Change any line. Clear a box to remove that line from the image.",
}: Props) {
  function setField(key: (typeof TEXT_FIELDS)[number]["key"], value: string) {
    const next: AdTextEdits = { ...(edits || {}) };
    if (value === base[key]) delete next[key];
    else next[key] = value;
    onEditsChange(Object.keys(next).length ? next : undefined);
  }

  function resetField(key: keyof AdTextEdits) {
    const next: AdTextEdits = { ...(edits || {}) };
    delete next[key];
    onEditsChange(Object.keys(next).length ? next : undefined);
  }

  // Only what the dealer changed: the campaign text itself is checked on the Review screen.
  const shown = applyTextEdits(base, edits);
  const ruleHits = checkTexts([
    ...TEXT_FIELDS.filter((f) => edits?.[f.key] !== undefined).map((f) => ({ field: f.label, text: shown[f.key] })),
    ...(edits?.highlights ? shown.highlights.map((h, i) => ({ field: `Feature ${i + 1}`, text: h })) : []),
  ]);

  const featureInputs = Array.from({ length: HIGHLIGHTS_MAX }, (_, i) =>
    edits?.highlights ? edits.highlights[i] || "" : base.highlights[i] || "",
  );

  function setFeature(i: number, value: string) {
    const list = [...featureInputs];
    list[i] = value;
    const next: AdTextEdits = { ...(edits || {}) };
    if (
      list
        .map((x) => x.trim())
        .filter(Boolean)
        .join("|") === base.highlights.join("|")
    )
      delete next.highlights;
    else next.highlights = list;
    onEditsChange(Object.keys(next).length ? next : undefined);
  }

  return (
    <fieldset className="min-w-0 space-y-2.5">
      <div className="flex items-center justify-between gap-2">
        <legend className="text-sm font-semibold">{title}</legend>
        {edits ? (
          <button
            type="button"
            className="text-xs font-semibold text-signal-dim hover:underline"
            onClick={() => onEditsChange(undefined)}
          >
            ↺ Use campaign text
          </button>
        ) : null}
      </div>
      <p className="text-xs text-ink-mute">{hint}</p>
      {TEXT_FIELDS.map(({ key, label, max }) => {
        const value = edits?.[key] ?? base[key];
        const changed = edits?.[key] !== undefined;
        const name =
          key === "headline" && copyName
            ? `Headline (from ${copyName})`
            : label;
        return (
          <label key={key} className="block">
            <span className="flex items-center justify-between text-xs font-semibold text-ink-mute">
              <span>{name}</span>
              {changed ? (
                <button
                  type="button"
                  className="font-semibold text-signal-dim hover:underline"
                  onClick={(e) => {
                    e.preventDefault();
                    resetField(key);
                  }}
                >
                  ↺ Reset
                </button>
              ) : null}
            </span>
            <input
              className="field mt-0.5 w-full"
              value={value}
              maxLength={max}
              placeholder="Not shown"
              onChange={(e) => setField(key, e.target.value)}
            />
          </label>
        );
      })}
      <div>
        <span className="flex items-center justify-between text-xs font-semibold text-ink-mute">
          <span>Features (up to {HIGHLIGHTS_MAX})</span>
          {edits?.highlights ? (
            <button
              type="button"
              className="font-semibold text-signal-dim hover:underline"
              onClick={() => resetField("highlights")}
            >
              ↺ Reset
            </button>
          ) : null}
        </span>
        <div className="mt-0.5 grid gap-1.5">
          {featureInputs.map((v, i) => (
            <input
              key={i}
              className="field w-full"
              value={v}
              maxLength={HIGHLIGHT_LEN}
              placeholder={`Feature ${i + 1} (e.g. Gated society)`}
              aria-label={`Feature ${i + 1}`}
              onChange={(e) => setFeature(i, e.target.value)}
            />
          ))}
        </div>
      </div>
      <AdRulesPanel hits={ruleHits} compact showPassed={false} />
    </fieldset>
  );
}

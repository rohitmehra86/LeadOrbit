"use client";

import {
  DESCRIPTION_MAX,
  HEADLINE_MAX,
  PRIMARY_TEXT_MAX,
  type AdVariant,
  type CopyEdit,
} from "@/lib/campaignWizard";
import { checkTexts } from "@/lib/adRules";
import { AdRulesPanel } from "@/components/creative/AdRulesPanel";

type Props = {
  generated: AdVariant;
  shown: AdVariant;
  edits?: CopyEdit;
  onChange: (field: keyof CopyEdit, value: string) => void;
  onReset: () => void;
};

/** Edit the primary text and headline the live preview shows, before Review & publish. */
export function WizardAdCopyEditor({ generated, shown, edits, onChange, onReset }: Props) {
  const changed = Boolean(edits && Object.keys(edits).length);
  const ruleHits = checkTexts([
    { field: "Ad text", text: shown.primaryText },
    { field: "Headline", text: shown.headline },
    { field: "Description", text: shown.description },
  ]);

  return (
    <fieldset className="panel min-w-0 space-y-3 p-4">
      <div className="flex items-start justify-between gap-2">
        <div>
          <legend className="text-sm font-semibold">Ad text</legend>
          <p className="mt-1 text-xs text-ink-mute">
            Starts from the generated copy. Change the primary text or headline before you review and
            publish. The preview updates as you type.
          </p>
        </div>
        {changed ? (
          <button type="button" className="shrink-0 text-xs font-semibold text-signal-dim hover:underline" onClick={onReset}>
            Use generated copy
          </button>
        ) : null}
      </div>

      <label className="block">
        <span className="flex items-center justify-between text-xs font-semibold text-ink-mute">
          <span>Primary text</span>
          <span>
            {shown.primaryText.length}/{PRIMARY_TEXT_MAX}
          </span>
        </span>
        <textarea
          className="field mt-0.5 min-h-[140px] w-full resize-y"
          value={shown.primaryText}
          maxLength={PRIMARY_TEXT_MAX}
          onChange={(e) => onChange("primaryText", e.target.value)}
        />
        {edits?.primaryText !== undefined && edits.primaryText !== generated.primaryText ? (
          <span className="mt-1 block text-xs text-ink-mute">Edited from the generated caption.</span>
        ) : null}
      </label>

      <label className="block">
        <span className="flex items-center justify-between text-xs font-semibold text-ink-mute">
          <span>Headline</span>
          <span>
            {shown.headline.length}/{HEADLINE_MAX}
          </span>
        </span>
        <input
          className="field mt-0.5 w-full"
          value={shown.headline}
          maxLength={HEADLINE_MAX}
          onChange={(e) => onChange("headline", e.target.value)}
        />
      </label>

      <label className="block">
        <span className="flex items-center justify-between text-xs font-semibold text-ink-mute">
          <span>Description</span>
          <span>
            {shown.description.length}/{DESCRIPTION_MAX}
          </span>
        </span>
        <input
          className="field mt-0.5 w-full"
          value={shown.description}
          maxLength={DESCRIPTION_MAX}
          onChange={(e) => onChange("description", e.target.value)}
        />
      </label>

      <AdRulesPanel hits={ruleHits} compact showPassed={false} />
    </fieldset>
  );
}

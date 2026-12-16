"use client";

import clsx from "clsx";
import { FileText, MessageCircle, Smartphone } from "lucide-react";
import {
  WA_MAX_GREETING,
  WA_MAX_QUESTION,
  WA_MAX_QUESTIONS,
  defaultWaGreeting,
  type LeadDestination,
} from "@/lib/campaignWizard";

type Props = {
  value: LeadDestination;
  onChange: (d: LeadDestination) => void;
  greeting: string;
  onGreeting: (g: string) => void;
  questions: string[];
  onQuestions: (q: string[]) => void;
  /** Project name, for the default greeting. */
  project: string;
};

const OPTIONS: { id: LeadDestination; title: string; body: string; Icon: typeof FileText; badge?: string }[] = [
  {
    id: "instant_form",
    title: "Instant form",
    body: "A form opens inside Facebook or Instagram with name and phone filled in. Leads appear in LeadOrbit.",
    Icon: Smartphone,
    badge: "Most leads",
  },
  {
    id: "website",
    title: "Lead form page",
    body: "People open your page and fill in their name and phone. Leads appear in LeadOrbit.",
    Icon: FileText,
  },
  {
    id: "whatsapp",
    title: "WhatsApp chat",
    body: "The ad's button opens a WhatsApp chat with your number. Leads arrive as chats on your phone.",
    Icon: MessageCircle,
  },
];

/** Where the ad sends people: our lead page, or a WhatsApp chat (click-to-WhatsApp ad). */
export function LeadDestinationChoice({
  value,
  onChange,
  greeting,
  onGreeting,
  questions,
  onQuestions,
  project,
}: Props) {
  const slots = Array.from({ length: WA_MAX_QUESTIONS }, (_, i) => questions[i] ?? "");
  return (
    <fieldset className="space-y-3">
      <legend className="label">Where should leads go?</legend>
      <div className="grid gap-3" role="radiogroup" aria-label="Lead destination">
        {OPTIONS.map(({ id, title, body, Icon, badge }) => {
          const on = value === id;
          return (
            <button
              key={id}
              type="button"
              role="radio"
              aria-checked={on}
              onClick={() => onChange(id)}
              className={clsx(
                "flex gap-3 rounded-2xl border-2 p-4 text-left transition",
                on ? "border-signal-dim bg-signal/10" : "border-ink/10 bg-white hover:border-signal/50",
              )}
            >
              <Icon className="mt-0.5 h-5 w-5 shrink-0 text-signal-dim" aria-hidden />
              <span className="min-w-0">
                <span className="flex flex-wrap items-center gap-x-2 gap-y-1 font-semibold">
                  {title}
                  {badge ? (
                    <span className="whitespace-nowrap rounded-full bg-signal-dim px-2 py-0.5 text-[10px] font-bold uppercase text-white">
                      {badge}
                    </span>
                  ) : null}
                </span>
                <span className="mt-0.5 block text-sm text-ink-mute">{body}</span>
              </span>
            </button>
          );
        })}
      </div>

      {value === "instant_form" ? (
        <div className="rounded-xl bg-amber-50 px-3 py-2 text-sm text-amber-950">
          <p className="font-semibold">Before you publish</p>
          <p className="mt-0.5">
            Accept Meta&apos;s Lead Ads terms for your Page once at{" "}
            <a
              className="font-semibold underline"
              href="https://www.facebook.com/ads/leadgen/tos"
              target="_blank"
              rel="noopener noreferrer"
            >
              facebook.com/ads/leadgen/tos
            </a>
            . The form asks for name, phone and when they plan to buy, with a review step that cuts junk
            leads.
          </p>
        </div>
      ) : null}

      {value === "whatsapp" ? (
        <div className="space-y-4 rounded-2xl border border-ink/10 bg-white p-4">
          <div className="rounded-xl bg-amber-50 px-3 py-2 text-sm text-amber-950">
            <p className="font-semibold">Before you publish</p>
            <p className="mt-0.5">
              Link a <strong>WhatsApp Business</strong> number to your Facebook Page: Page settings → Linked
              accounts → WhatsApp. Meta rejects personal WhatsApp numbers. The ad opens a chat with that number. These chats stay on WhatsApp and don&apos;t
              appear in LeadOrbit&apos;s lead list.
            </p>
          </div>
          <div>
            <label className="label" htmlFor="wa-greeting">
              Greeting when the chat opens
            </label>
            <textarea
              id="wa-greeting"
              className="field min-h-20"
              maxLength={WA_MAX_GREETING}
              placeholder={defaultWaGreeting(project)}
              value={greeting}
              onChange={(e) => onGreeting(e.target.value)}
            />
            <p className="mt-1 text-xs text-ink-mute">Leave blank to use the text shown.</p>
          </div>
          <div>
            <p className="label">Quick questions (people tap one to start the chat)</p>
            <div className="space-y-2">
              {slots.map((q, i) => (
                <input
                  key={i}
                  aria-label={`Quick question ${i + 1}`}
                  className="field"
                  maxLength={WA_MAX_QUESTION}
                  placeholder={i === 0 ? "e.g. What is the price?" : "Optional"}
                  value={q}
                  onChange={(e) => {
                    const next = [...slots];
                    next[i] = e.target.value;
                    onQuestions(next);
                  }}
                />
              ))}
            </div>
          </div>
        </div>
      ) : null}
    </fieldset>
  );
}

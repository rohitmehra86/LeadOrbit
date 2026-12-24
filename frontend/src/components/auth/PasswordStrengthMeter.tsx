"use client";

import { scorePassword } from "@/lib/passwordStrength";

export function PasswordStrengthMeter({ password }: { password: string }) {
  const strength = scorePassword(password);
  return (
    <div className="mt-2 space-y-2" aria-live="polite">
      <div className="flex items-center gap-2">
        <div className="grid flex-1 grid-cols-4 gap-1">
          {[1, 2, 3, 4].map((i) => (
            <span
              key={i}
              className={`h-1 rounded-full ${i <= strength.score ? "bg-electric" : "bg-slate-line"}`}
            />
          ))}
        </div>
        <span className="w-12 text-right text-xs text-slate-mute">{strength.label}</span>
      </div>
    </div>
  );
}

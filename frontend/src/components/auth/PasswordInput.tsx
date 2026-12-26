"use client";

import { AlertTriangle, Eye, EyeOff } from "lucide-react";
import { forwardRef, useState } from "react";

export const PasswordInput = forwardRef<
  HTMLInputElement,
  React.InputHTMLAttributes<HTMLInputElement>
>(function PasswordInput({ className, onKeyUp, onBlur, ...props }, ref) {
  const [visible, setVisible] = useState(false);
  const [capsLock, setCapsLock] = useState(false);
  return (
    <div className="space-y-1.5">
      <div className="relative">
        <input
          ref={ref}
          type={visible ? "text" : "password"}
          className={`field pr-11 ${className || ""}`}
          onKeyUp={(e) => {
            setCapsLock(e.getModifierState("CapsLock"));
            onKeyUp?.(e);
          }}
          onBlur={(e) => {
            setCapsLock(false);
            onBlur?.(e);
          }}
          {...props}
        />
        <button
          type="button"
          onClick={() => setVisible((v) => !v)}
          className="absolute inset-y-0 right-0 grid w-10 place-items-center rounded-r-lg text-slate-mute transition hover:text-ink focus:outline-none focus-visible:ring-2 focus-visible:ring-electric/40"
          aria-label={visible ? "Hide password" : "Show password"}
          aria-pressed={visible}
        >
          {visible ? <EyeOff className="size-4" /> : <Eye className="size-4" />}
        </button>
      </div>
      {capsLock ? (
        <p className="inline-flex items-center gap-1.5 text-xs font-medium text-warn" role="status">
          <AlertTriangle className="size-3.5 shrink-0" aria-hidden />
          Caps Lock is on.
        </p>
      ) : null}
    </div>
  );
});

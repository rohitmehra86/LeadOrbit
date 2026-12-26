"use client";

import { AlertTriangle, Eye, EyeOff, Lock } from "lucide-react";
import { forwardRef, useState } from "react";

type PasswordInputProps = React.InputHTMLAttributes<HTMLInputElement> & {
  leadingIcon?: boolean;
};

export const PasswordInput = forwardRef<HTMLInputElement, PasswordInputProps>(
  function PasswordInput({ className, leadingIcon = false, onKeyUp, onBlur, ...props }, ref) {
    const [visible, setVisible] = useState(false);
    const [capsLock, setCapsLock] = useState(false);
    return (
      <div className="space-y-1.5">
        <div className="relative">
          {leadingIcon ? (
            <Lock
              className="pointer-events-none absolute left-3.5 top-1/2 size-4 -translate-y-1/2 text-slate-mute"
              aria-hidden
            />
          ) : null}
          <input
            ref={ref}
            type={visible ? "text" : "password"}
            className={`field h-11 pr-11 ${leadingIcon ? "pl-10" : ""} ${className || ""}`}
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
            className="absolute inset-y-0 right-0 grid w-10 place-items-center rounded-r-lg text-slate-mute transition hover:text-graphite focus:outline-none focus-visible:ring-2 focus-visible:ring-electric/40"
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
  },
);

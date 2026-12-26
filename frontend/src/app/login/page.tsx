"use client";

import { Suspense } from "react";
import { LoginForm } from "@/components/auth/LoginForm";
import { SessionCheckScreen } from "@/components/auth/SessionCheckScreen";

export default function LoginPage() {
  return (
    <Suspense fallback={<SessionCheckScreen label="Loading sign-in…" />}>
      <LoginForm />
    </Suspense>
  );
}

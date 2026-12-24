import Link from "next/link";
import { AuthLayout } from "@/components/auth/AuthLayout";

export default function UnauthorizedPage() {
  return (
    <AuthLayout
      title="You do not have access"
      subtitle="This page or action is outside your permissions for the current organization."
    >
      <Link className="btn-signal inline-flex" href="/login">
        Sign in
      </Link>
    </AuthLayout>
  );
}

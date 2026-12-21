"use client";

import { useParams } from "next/navigation";
import { useAuth } from "@/lib/auth";
import { PageHeader } from "@/components/ui";
import { CommentsInbox } from "@/components/campaign/CommentsInbox";

export default function CommentsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  return (
    <div>
      <PageHeader
        eyebrow="Sales"
        title="Ad comments"
        subtitle="Comments people leave on your Facebook ads, with a ready reply for each. Answer fast: a quick reply turns a “price?” into a lead."
      />
      {token ? <CommentsInbox orgId={orgId} token={token} /> : null}
    </div>
  );
}

import type { Metadata } from "next";
import Link from "next/link";

export const metadata: Metadata = {
  title: "Data deletion — LeadOrbit",
  description:
    "How to delete Meta / Facebook connected data from LeadOrbit, and how automated Meta deletion callbacks work.",
};

export default function DataDeletionPage() {
  return (
    <main className="min-h-screen bg-orbit px-4 py-12">
      <article className="panel mx-auto max-w-2xl animate-rise p-8 leading-relaxed">
        <p className="font-display text-2xl font-bold">
          Lead<span className="text-signal">Orbit</span>
        </p>
        <h1 className="mt-4 font-display text-3xl font-bold tracking-tight">Data deletion</h1>
        <p className="mt-2 text-sm text-ink-mute">
          Use this page as the Meta App “Data deletion instructions URL”.
        </p>

        <h2 className="mt-8 font-display text-xl font-semibold">Delete Meta-linked data in LeadOrbit</h2>
        <ol className="mt-2 list-decimal space-y-2 pl-5 text-sm">
          <li>Sign in to LeadOrbit.</li>
          <li>
            Open <strong>Integrations → Meta</strong>.
          </li>
          <li>
            Click <strong>Disconnect</strong> (or <strong>Disconnect & reconnect Meta</strong> if
            tokens are unreadable).
          </li>
        </ol>
        <p className="mt-3 text-sm">
          That removes encrypted Meta access tokens and linked Business / Ad Account / Page / Pixel /
          Instant Form IDs for your organization. Your LeadOrbit login can remain unless you delete
          the account separately.
        </p>

        <h2 className="mt-8 font-display text-xl font-semibold">Delete via Facebook</h2>
        <p className="mt-2 text-sm">
          On Facebook → Settings → Apps and websites, remove LeadOrbit. Meta then POSTs a signed
          deletion request to our callback. We disconnect Meta data for that Facebook user and return
          a confirmation code with a status URL.
        </p>

        <h2 className="mt-8 font-display text-xl font-semibold">Technical callback (Meta servers)</h2>
        <p className="mt-2 break-all font-mono text-xs text-ink-mute">
          POST https://leadorbit-tsaf.onrender.com/api/v1/meta/facebook/data-deletion
        </p>
        <p className="mt-2 text-sm">
          Status:{" "}
          <code className="text-xs">
            /api/v1/meta/facebook/data-deletion/status/&#123;confirmation_code&#125;
          </code>
        </p>

        <h2 className="mt-8 font-display text-xl font-semibold">Contact</h2>
        <p className="mt-2 text-sm">
          Privacy questions:{" "}
          <a className="font-semibold text-signal-dim" href="mailto:mehr.rohit86@gmail.com">
            mehr.rohit86@gmail.com
          </a>
        </p>

        <p className="mt-10 flex flex-wrap gap-4 text-sm">
          <Link href="/privacy" className="font-semibold text-signal-dim">
            Privacy Policy
          </Link>
          <Link href="/terms" className="font-semibold text-signal-dim">
            Terms of Service
          </Link>
          <Link href="/" className="font-semibold text-signal-dim">
            ← Back to LeadOrbit
          </Link>
        </p>
      </article>
    </main>
  );
}

import type { Metadata } from "next";
import Link from "next/link";

export const metadata: Metadata = {
  title: "Privacy Policy — LeadOrbit",
  description: "LeadOrbit privacy policy for account, lead, and Meta advertising integrations.",
};

export default function PrivacyPage() {
  return (
    <main className="min-h-screen bg-orbit px-4 py-12">
      <article className="panel mx-auto max-w-2xl animate-rise p-8 leading-relaxed">
        <p className="font-display text-2xl font-bold">
          Lead<span className="text-signal">Orbit</span>
        </p>
        <h1 className="mt-4 font-display text-3xl font-bold tracking-tight">Privacy Policy</h1>
        <p className="mt-2 text-sm text-ink-mute">Last updated: 3 December 2026</p>

        <h2 className="mt-8 font-display text-xl font-semibold">Who we are</h2>
        <p className="mt-2 text-sm">
          LeadOrbit provides a real-estate marketing, lead capture, and CRM workspace for builders
          and agencies, including optional Meta (Facebook) ads features.
        </p>

        <h2 className="mt-8 font-display text-xl font-semibold">Data we collect</h2>
        <ul className="mt-2 list-disc space-y-1 pl-5 text-sm">
          <li>Account and organization details you provide</li>
          <li>Lead form submissions (name, email, phone, and related fields)</li>
          <li>Meta connection identifiers and OAuth tokens you authorize</li>
          <li>Technical logs needed to operate and secure the service</li>
        </ul>

        <h2 className="mt-8 font-display text-xl font-semibold">How we use data</h2>
        <p className="mt-2 text-sm">
          We use data to provide Meta Connect, campaign launch, and lead capture features you
          request, to keep the service secure, and to comply with law. We do not sell personal data.
        </p>

        <h2 className="mt-8 font-display text-xl font-semibold">Meta / Facebook</h2>
        <p className="mt-2 text-sm">
          When you connect Meta, LeadOrbit uses Facebook Login for Business and the Marketing API
          with permissions you approve. Advertising spend is billed by Meta to your own Ad Account.
          You can disconnect Meta in LeadOrbit settings. See{" "}
          <Link href="/data-deletion" className="font-semibold text-signal-dim">
            data deletion instructions
          </Link>{" "}
          for how Meta-linked tokens and asset IDs are removed.
        </p>

        <h2 className="mt-8 font-display text-xl font-semibold">Contact</h2>
        <p className="mt-2 text-sm">
          Privacy questions:{" "}
          <a className="font-semibold text-signal-dim" href="mailto:mehr.rohit86@gmail.com">
            mehr.rohit86@gmail.com
          </a>
        </p>

        <p className="mt-10 flex flex-wrap gap-4 text-sm">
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

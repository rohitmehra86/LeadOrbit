import type { Metadata } from "next";
import Link from "next/link";

export const metadata: Metadata = {
  title: "Terms of Service — LeadOrbit",
  description:
    "LeadOrbit terms of service for account use, Meta advertising integrations, and customer responsibilities.",
};

export default function TermsPage() {
  return (
    <main className="min-h-screen bg-orbit px-4 py-12">
      <article className="panel mx-auto max-w-2xl animate-rise p-8 leading-relaxed">
        <p className="font-display text-2xl font-bold">
          Lead<span className="text-signal">Orbit</span>
        </p>
        <h1 className="mt-4 font-display text-3xl font-bold tracking-tight">Terms of Service</h1>
        <p className="mt-2 text-sm text-ink-mute">Last updated: 3 December 2026</p>

        <h2 className="mt-8 font-display text-xl font-semibold">Agreement</h2>
        <p className="mt-2 text-sm">
          By creating a LeadOrbit account or using the service, you agree to these Terms of Service.
          If you use LeadOrbit on behalf of an organization, you confirm you are authorized to bind
          that organization.
        </p>

        <h2 className="mt-8 font-display text-xl font-semibold">The service</h2>
        <p className="mt-2 text-sm">
          LeadOrbit provides a real-estate marketing, lead capture, and CRM workspace, including
          optional Meta (Facebook) ads features. Features may change as we improve the product.
        </p>

        <h2 className="mt-8 font-display text-xl font-semibold">Accounts and organizations</h2>
        <ul className="mt-2 list-disc space-y-1 pl-5 text-sm">
          <li>You are responsible for account credentials and activity under your organization.</li>
          <li>Keep contact and billing details accurate.</li>
          <li>You must have authority to connect advertising assets for your organization.</li>
        </ul>

        <h2 className="mt-8 font-display text-xl font-semibold">Meta / Facebook integrations</h2>
        <p className="mt-2 text-sm">
          When you connect Meta, you authorize LeadOrbit to use Facebook Login for Business and the
          Marketing API with the permissions you approve. Advertising spend is billed by Meta to
          your own Ad Account. You remain responsible for campaign content, targeting, spend limits,
          and compliance with Meta and applicable advertising laws. You can disconnect Meta in
          LeadOrbit settings.
        </p>

        <h2 className="mt-8 font-display text-xl font-semibold">Acceptable use</h2>
        <p className="mt-2 text-sm">
          Do not misuse the service, attempt unauthorized access, interfere with other customers, or
          use LeadOrbit for unlawful advertising, spam, or deceptive lead generation.
        </p>

        <h2 className="mt-8 font-display text-xl font-semibold">Data and privacy</h2>
        <p className="mt-2 text-sm">
          How we handle personal data is described in our{" "}
          <Link className="font-semibold text-signal-dim" href="/privacy">
            Privacy Policy
          </Link>
          .
        </p>

        <h2 className="mt-8 font-display text-xl font-semibold">Disclaimer</h2>
        <p className="mt-2 text-sm">
          The service is provided &quot;as is.&quot; To the fullest extent permitted by law, LeadOrbit
          disclaims warranties of merchantability, fitness for a particular purpose, and
          non-infringement. We do not guarantee uninterrupted availability or specific advertising
          results.
        </p>

        <h2 className="mt-8 font-display text-xl font-semibold">Limitation of liability</h2>
        <p className="mt-2 text-sm">
          To the fullest extent permitted by law, LeadOrbit is not liable for indirect, incidental,
          special, consequential, or lost-profit damages arising from use of the service or Meta
          advertising outcomes.
        </p>

        <h2 className="mt-8 font-display text-xl font-semibold">Contact</h2>
        <p className="mt-2 text-sm">
          Questions about these terms:{" "}
          <a className="font-semibold text-signal-dim" href="mailto:mehr.rohit86@gmail.com">
            mehr.rohit86@gmail.com
          </a>
        </p>

        <p className="mt-10 flex flex-wrap gap-4 text-sm">
          <Link href="/privacy" className="font-semibold text-signal-dim">
            Privacy Policy
          </Link>
          <Link href="/" className="font-semibold text-signal-dim">
            ← Back to LeadOrbit
          </Link>
        </p>
      </article>
    </main>
  );
}

import Link from "next/link";

export default function MarketingHome() {
  return (
    <div className="min-h-screen bg-orbit text-ink">
      <header className="mx-auto flex max-w-6xl items-center justify-between px-6 py-5">
        <p className="text-lg font-semibold tracking-tight">
          Lead<span className="text-electric">Orbit</span>
        </p>
        <div className="flex gap-2">
          <Link href="/login" className="btn-ghost">
            Sign in
          </Link>
          <Link href="/register" className="btn-signal">
            Start free
          </Link>
        </div>
      </header>

      <section className="mx-auto grid max-w-6xl gap-10 px-6 pb-20 pt-10 lg:grid-cols-[1.15fr_0.85fr] lg:items-center">
        <div className="animate-rise">
          <p className="text-xs font-semibold uppercase tracking-[0.12em] text-slate-mute">
            Real estate growth platform
          </p>
          <h1 className="mt-3 max-w-xl text-4xl font-semibold leading-[1.1] tracking-tight text-ink md:text-5xl">
            Meta ads to pipeline revenue — with enterprise clarity.
          </h1>
          <p className="mt-4 max-w-lg text-base text-slate-mute md:text-lg">
            LeadOrbit helps dealers run Campaign Wizard, AI creatives, paused Meta launches, and
            CRM follow-ups in one organization workspace.
          </p>
          <div className="mt-8 flex flex-wrap gap-3">
            <Link href="/register" className="btn-signal">
              Create organization
            </Link>
            <Link href="/login" className="btn-ghost">
              I already have an account
            </Link>
          </div>
        </div>

        <div className="panel overflow-hidden">
          <div className="bg-hero px-6 py-5 text-white">
            <p className="text-xs font-semibold uppercase tracking-[0.14em] text-white/60">
              Operating system
            </p>
            <p className="mt-2 text-xl font-semibold">From brief to booked visit</p>
          </div>
          <ol className="space-y-0 divide-y divide-slate-line p-2 text-sm">
            {[
              "List the property",
              "Generate Meta-safe creatives",
              "Launch paused ads for review",
              "Capture & assign leads",
              "Move pipeline to won",
            ].map((step, i) => (
              <li key={step} className="flex items-center gap-3 px-4 py-3.5">
                <span className="inline-flex h-7 w-7 items-center justify-center rounded-md bg-electric-soft text-xs font-bold text-electric">
                  {i + 1}
                </span>
                <span className="font-medium text-ink">{step}</span>
              </li>
            ))}
          </ol>
        </div>
      </section>
    </div>
  );
}

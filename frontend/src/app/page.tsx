import Link from "next/link";

export default function MarketingHome() {
  return (
    <div className="min-h-screen bg-orbit text-ink">
      <header className="mx-auto flex max-w-6xl items-center justify-between px-6 py-6">
        <p className="font-display text-2xl font-bold tracking-tight">
          Lead<span className="text-signal">Orbit</span>
        </p>
        <div className="flex gap-2">
          <Link href="/login" className="btn-ghost">
            Sign in
          </Link>
          <Link href="/register" className="btn-primary">
            Start free
          </Link>
        </div>
      </header>

      <section className="relative mx-auto grid max-w-6xl gap-10 px-6 pb-20 pt-8 lg:grid-cols-[1.1fr_0.9fr] lg:items-center">
        <div className="animate-rise">
          <p className="font-display text-5xl font-extrabold leading-[1.05] tracking-tight md:text-6xl lg:text-7xl">
            Lead<span className="text-signal">Orbit</span>
          </p>
          <h1 className="mt-5 max-w-xl text-2xl font-semibold leading-snug text-ink-soft md:text-3xl">
            Turn Meta property ads into assigned, stage-tracked revenue.
          </h1>
          <p className="mt-4 max-w-lg text-base text-ink-mute md:text-lg">
            Connect Meta, generate housing-safe creatives, launch website lead campaigns, and run
            your CRM — one org at a time.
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

        <div className="relative animate-drift overflow-hidden rounded-[2rem] border border-white/20 bg-hero p-8 text-white shadow-panel min-h-[340px]">
          <p className="text-sm uppercase tracking-[0.2em] text-white/70">Journey</p>
          <ol className="mt-6 space-y-4 text-lg font-medium">
            <li>1. List the property</li>
            <li>2. Generate Meta-safe creatives</li>
            <li>3. Launch paused ads for review</li>
            <li>4. Capture &amp; assign leads</li>
            <li>5. Move pipeline to won</li>
          </ol>
        </div>
      </section>

      <footer className="mx-auto flex max-w-6xl flex-wrap gap-4 px-6 pb-10 text-sm text-ink-mute">
        <Link href="/privacy" className="hover:text-signal-dim">
          Privacy
        </Link>
        <Link href="/terms" className="hover:text-signal-dim">
          Terms
        </Link>
      </footer>
    </div>
  );
}

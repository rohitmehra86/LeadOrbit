"use client";

import { useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { type AdBrand, loadImage } from "@/lib/adImage";
import { brandLine, hasBrand, useBrandKit } from "@/lib/brand";

/**
 * The org's brand kit ready for drawing: the logo loaded as an image and the "Name · phone" line.
 * `on` is the per-ad switch; `brand` is null when it's off or there is no brand kit.
 */
export function useAdBrand(orgId: string, token: string | null | undefined) {
  const { brand: kit } = useBrandKit(orgId, token);
  const [logo, setLogo] = useState<HTMLImageElement | null>(null);
  const [on, setOn] = useState(true);
  const logoData = kit?.logoData || "";

  useEffect(() => {
    let live = true;
    if (!logoData) {
      setLogo(null);
      return;
    }
    loadImage(logoData)
      .then((img) => live && setLogo(img))
      .catch(() => live && setLogo(null));
    return () => {
      live = false;
    };
  }, [logoData]);

  const line = brandLine(kit);
  const brand: AdBrand | null = useMemo(
    () => (on && hasBrand(kit) && (line || logo) ? { line, logo } : null),
    [on, kit, line, logo],
  );
  return { kit, brand, on, setOn, has: hasBrand(kit) };
}

/** Under the ad preview: shows the brand kit with a switch, or invites the dealer to set one up. */
export function BrandStrip({
  orgId,
  has,
  on,
  onChange,
  line,
  logoData,
}: {
  orgId: string;
  has: boolean;
  on: boolean;
  onChange: (on: boolean) => void;
  line: string;
  logoData: string;
}) {
  const settings = `/app/${orgId}/settings`;
  if (!has) {
    return (
      <p className="rounded-xl bg-signal/5 px-3 py-2 text-sm">
        <span className="font-semibold">Add your logo and phone to every ad.</span>{" "}
        <Link href={settings} target="_blank" rel="noopener" className="font-semibold text-signal-dim underline">
          Set up your brand kit ↗
        </Link>{" "}
        <span className="text-ink-mute">(opens in a new tab; come back and it appears here)</span>
      </p>
    );
  }
  return (
    <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5 rounded-xl bg-signal/5 px-3 py-2 text-sm">
      <label className="flex items-center gap-2">
        <input type="checkbox" checked={on} onChange={(e) => onChange(e.target.checked)} />
        <span className="font-semibold">Show my brand</span>
      </label>
      <span className="flex min-w-0 items-center gap-1.5 text-ink-mute">
        {logoData ? (
          // eslint-disable-next-line @next/next/no-img-element -- local data URL
          <img src={logoData} alt="" className="h-6 w-auto max-w-[64px] rounded bg-white object-contain p-0.5" />
        ) : null}
        <span className="truncate">{line}</span>
      </span>
      <Link href={settings} target="_blank" rel="noopener" className="text-signal-dim underline">
        Edit ↗
      </Link>
    </div>
  );
}

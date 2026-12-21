"use client";

import { useCallback, useEffect, useState } from "react";
import { api } from "./api";

/** Brand kit as stored on the server. Empty strings = not set. */
export type BrandKit = {
  businessName: string;
  phone: string;
  showPhone: boolean;
  /** PNG / JPEG / WebP data URL, or "". */
  logoData: string;
};

export const EMPTY_BRAND: BrandKit = { businessName: "", phone: "", showPhone: true, logoData: "" };

export const BRAND_NAME_MAX = 60;
/** Logos are scaled down to fit this box before saving. */
export const LOGO_MAX_SIDE = 512;
/** Matches the server cap (characters of the data URL). */
export const LOGO_MAX_CHARS = 400_000;

export function hasBrand(b: BrandKit | null | undefined): boolean {
  return !!b && !!(b.businessName.trim() || b.logoData || (b.showPhone && b.phone.trim()));
}

/** "+91 98765 43210" style; keeps what the dealer typed if it isn't an Indian mobile. */
export function displayPhone(raw: string): string {
  const d = raw.replace(/[^\d]/g, "");
  const ten = d.length === 12 && d.startsWith("91") ? d.slice(2) : d.length === 11 && d.startsWith("0") ? d.slice(1) : d;
  if (ten.length === 10 && /^[6-9]/.test(ten)) return `+91 ${ten.slice(0, 5)} ${ten.slice(5)}`;
  return raw.trim();
}

/** The line drawn on ads: "Raj Property · +91 98765 43210". */
export function brandLine(b: BrandKit | null | undefined): string {
  if (!b) return "";
  const phone = b.showPhone && b.phone.trim() ? displayPhone(b.phone) : "";
  return [b.businessName.trim(), phone].filter(Boolean).join("  ·  ");
}

/** Size to draw a logo of w×h inside a box, keeping its shape. */
export function fitLogo(w: number, h: number, boxW: number, boxH: number): { w: number; h: number } {
  if (w <= 0 || h <= 0) return { w: 0, h: 0 };
  const k = Math.min(boxW / w, boxH / h);
  return { w: Math.round(w * k), h: Math.round(h * k) };
}

/** Reads an image file and returns a PNG data URL no larger than {@link LOGO_MAX_SIDE}. */
export async function logoFileToDataUrl(file: File): Promise<string> {
  if (!/^image\/(png|jpeg|webp)$/.test(file.type)) {
    throw new Error("Use a PNG, JPG or WebP image for the logo.");
  }
  const url = URL.createObjectURL(file);
  try {
    const img = await new Promise<HTMLImageElement>((resolve, reject) => {
      const i = new Image();
      i.onload = () => resolve(i);
      i.onerror = () => reject(new Error("This image could not be opened. Try another file."));
      i.src = url;
    });
    const { w } = fitLogo(img.naturalWidth, img.naturalHeight, LOGO_MAX_SIDE, LOGO_MAX_SIDE);
    const scale = Math.min(1, w / img.naturalWidth);
    const canvas = document.createElement("canvas");
    canvas.width = Math.max(1, Math.round(img.naturalWidth * scale));
    canvas.height = Math.max(1, Math.round(img.naturalHeight * scale));
    const ctx = canvas.getContext("2d");
    if (!ctx) throw new Error("Your browser couldn't read the image.");
    ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
    let out = canvas.toDataURL("image/png");
    // Photos as logos can be big as PNG: fall back to JPEG.
    if (out.length > LOGO_MAX_CHARS) out = canvas.toDataURL("image/jpeg", 0.85);
    if (out.length > LOGO_MAX_CHARS) throw new Error("The logo is too large. Use a simpler or smaller image.");
    return out;
  } finally {
    URL.revokeObjectURL(url);
  }
}

/** Loads the org's brand kit; reloads when the tab regains focus (it may be edited in another tab). */
export function useBrandKit(orgId: string, token: string | null | undefined) {
  const [brand, setBrand] = useState<BrandKit | null>(null);
  const reload = useCallback(async () => {
    if (!token || !orgId) return;
    try {
      setBrand(await api<BrandKit>(`/api/v1/orgs/${orgId}/brand`, { token }));
    } catch {
      setBrand((b) => b || EMPTY_BRAND);
    }
  }, [orgId, token]);
  useEffect(() => {
    void reload();
    const onFocus = () => void reload();
    window.addEventListener("focus", onFocus);
    return () => window.removeEventListener("focus", onFocus);
  }, [reload]);
  return { brand, reload, setBrand };
}

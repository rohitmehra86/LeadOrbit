/** Audience targeting regions for Campaign Wizard Step 3 (GeoJSON FeatureCollection). */

export type RegionType = "radius" | "polygon";
export type RadiusUnit = "km" | "mi";

export type GeoPoint = { type: "Point"; coordinates: [number, number] };
export type GeoPolygon = { type: "Polygon"; coordinates: Array<Array<[number, number]>> };
export type GeoGeometry = GeoPoint | GeoPolygon;

export type AudienceRegion = {
  id: string;
  name: string;
  regionType: RegionType;
  /** Center for radius regions */
  center?: { lat: number; lng: number };
  radiusKm?: number;
  radiusUnit?: RadiusUnit;
  /** GeoJSON geometry */
  geometry: GeoGeometry;
  placeId?: string;
  address?: string;
  createdAt: string;
  updatedAt: string;
};

export type AudienceFeatureCollection = {
  type: "FeatureCollection";
  features: Array<{
    type: "Feature";
    id: string;
    properties: {
      id: string;
      name: string;
      regionType: RegionType;
      center?: { lat: number; lng: number };
      radiusKm?: number;
      radiusUnit?: RadiusUnit;
      placeId?: string;
      address?: string;
      createdAt: string;
      updatedAt: string;
    };
    geometry: GeoGeometry;
  }>;
};

/** Meta Marketing API custom_locations radius clamp (km). */
export const META_RADIUS_MIN_KM = 1;
export const META_RADIUS_MAX_KM = 80;
export const DEFAULT_RADIUS_KM = 5;

export function emptyAudience(): AudienceFeatureCollection {
  return { type: "FeatureCollection", features: [] };
}

export function regionsFromFc(fc: AudienceFeatureCollection | null | undefined): AudienceRegion[] {
  if (!fc?.features?.length) return [];
  return fc.features.map((f) => ({
    id: f.properties.id || String(f.id),
    name: f.properties.name,
    regionType: f.properties.regionType,
    center: f.properties.center,
    radiusKm: f.properties.radiusKm,
    radiusUnit: f.properties.radiusUnit || "km",
    geometry: f.geometry,
    placeId: f.properties.placeId,
    address: f.properties.address,
    createdAt: f.properties.createdAt,
    updatedAt: f.properties.updatedAt,
  }));
}

export function fcFromRegions(regions: AudienceRegion[]): AudienceFeatureCollection {
  return {
    type: "FeatureCollection",
    features: regions.map((r) => ({
      type: "Feature",
      id: r.id,
      properties: {
        id: r.id,
        name: r.name,
        regionType: r.regionType,
        center: r.center,
        radiusKm: r.radiusKm,
        radiusUnit: r.radiusUnit || "km",
        placeId: r.placeId,
        address: r.address,
        createdAt: r.createdAt,
        updatedAt: r.updatedAt,
      },
      geometry: r.geometry,
    })),
  };
}

export function newId(): string {
  if (typeof crypto !== "undefined" && "randomUUID" in crypto) {
    return crypto.randomUUID();
  }
  return `reg_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`;
}

export function kmToMi(km: number): number {
  return km * 0.621371;
}

export function miToKm(mi: number): number {
  return mi / 0.621371;
}

export function displayRadius(radiusKm: number, unit: RadiusUnit = "km"): number {
  const v = unit === "mi" ? kmToMi(radiusKm) : radiusKm;
  return Math.round(v * 10) / 10;
}

export function radiusFromDisplay(value: number, unit: RadiusUnit): number {
  const km = unit === "mi" ? miToKm(value) : value;
  return clampRadiusKm(km);
}

export function clampRadiusKm(km: number): number {
  if (!Number.isFinite(km)) return DEFAULT_RADIUS_KM;
  return Math.min(META_RADIUS_MAX_KM, Math.max(META_RADIUS_MIN_KM, km));
}

export function validateRadiusKm(km: number): string | null {
  if (!Number.isFinite(km)) return "Radius must be a number.";
  if (km < META_RADIUS_MIN_KM || km > META_RADIUS_MAX_KM) {
    return `Radius must be between ${META_RADIUS_MIN_KM} and ${META_RADIUS_MAX_KM} km (Meta limit).`;
  }
  return null;
}

/** Approximate circle area in km² (no overlap accounting — use unionCoverageKm2 for totals). */
export function circleAreaKm2(radiusKm: number): number {
  return Math.PI * radiusKm * radiusKm;
}

/**
 * Rough union coverage for circles using pairwise inclusion-exclusion.
 * Polygons contribute equirectangular shoelace area.
 */
export function unionCoverageKm2(regions: AudienceRegion[]): number {
  const circles = regions.filter((r) => r.regionType === "radius" && r.center && r.radiusKm);
  const polys = regions.filter((r) => r.regionType === "polygon");

  let area = 0;
  if (circles.length === 0) {
    area = 0;
  } else if (circles.length === 1) {
    area = circleAreaKm2(circles[0].radiusKm!);
  } else {
    let sum = 0;
    let pairOverlap = 0;
    for (let i = 0; i < circles.length; i++) {
      sum += circleAreaKm2(circles[i].radiusKm!);
      for (let j = i + 1; j < circles.length; j++) {
        pairOverlap += twoCircleOverlapKm2(
          circles[i].center!,
          circles[i].radiusKm!,
          circles[j].center!,
          circles[j].radiusKm!,
        );
      }
    }
    area = Math.max(0, sum - pairOverlap);
  }

  for (const p of polys) {
    area += polygonAreaKm2(p.geometry);
  }
  return Math.round(area);
}

function haversineKm(
  a: { lat: number; lng: number },
  b: { lat: number; lng: number },
): number {
  const R = 6371;
  const dLat = ((b.lat - a.lat) * Math.PI) / 180;
  const dLng = ((b.lng - a.lng) * Math.PI) / 180;
  const lat1 = (a.lat * Math.PI) / 180;
  const lat2 = (b.lat * Math.PI) / 180;
  const h =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.min(1, Math.sqrt(h)));
}

function twoCircleOverlapKm2(
  c1: { lat: number; lng: number },
  r1: number,
  c2: { lat: number; lng: number },
  r2: number,
): number {
  const d = haversineKm(c1, c2);
  if (d >= r1 + r2) return 0;
  if (d <= Math.abs(r1 - r2)) {
    const r = Math.min(r1, r2);
    return Math.PI * r * r;
  }
  const r1sq = r1 * r1;
  const r2sq = r2 * r2;
  const alpha = Math.acos((d * d + r1sq - r2sq) / (2 * d * r1));
  const beta = Math.acos((d * d + r2sq - r1sq) / (2 * d * r2));
  return (
    r1sq * alpha +
    r2sq * beta -
    0.5 *
      (2 * alpha * r1sq -
        2 * d * r1 * Math.sin(alpha) +
        2 * beta * r2sq -
        2 * d * r2 * Math.sin(beta)) /
      2
  );
}

function polygonAreaKm2(geometry: GeoGeometry): number {
  if (geometry.type !== "Polygon") return 0;
  const ring = geometry.coordinates[0];
  if (!ring || ring.length < 4) return 0;
  const lat0 = (ring.reduce((s, c) => s + c[1], 0) / ring.length) * (Math.PI / 180);
  const mPerDegLat = 111_320;
  const mPerDegLng = 111_320 * Math.cos(lat0);
  let sum = 0;
  for (let i = 0; i < ring.length - 1; i++) {
    const x1 = ring[i][0] * mPerDegLng;
    const y1 = ring[i][1] * mPerDegLat;
    const x2 = ring[i + 1][0] * mPerDegLng;
    const y2 = ring[i + 1][1] * mPerDegLat;
    sum += x1 * y2 - x2 * y1;
  }
  return Math.abs(sum) / 2 / 1_000_000;
}

export function validatePolygon(coords: Array<[number, number]>): string | null {
  if (coords.length < 4) return "Polygon needs at least 3 distinct vertices (closed ring).";
  const unique = new Set(coords.slice(0, -1).map((c) => `${c[0]},${c[1]}`));
  if (unique.size < 3) return "Polygon needs at least 3 distinct vertices.";
  for (const [lng, lat] of coords) {
    if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
      return "Coordinates out of range.";
    }
  }
  const ring = coords;
  for (let i = 0; i < ring.length - 1; i++) {
    for (let j = i + 1; j < ring.length - 1; j++) {
      if (Math.abs(i - j) <= 1) continue;
      if (i === 0 && j === ring.length - 2) continue;
      if (segmentsIntersect(ring[i], ring[i + 1], ring[j], ring[j + 1])) {
        return "Polygon edges intersect — self-intersecting shapes are not allowed.";
      }
    }
  }
  return null;
}

function segmentsIntersect(
  a: [number, number],
  b: [number, number],
  c: [number, number],
  d: [number, number],
): boolean {
  const orient = (p: [number, number], q: [number, number], r: [number, number]) => {
    const v = (q[1] - p[1]) * (r[0] - q[0]) - (q[0] - p[0]) * (r[1] - q[1]);
    if (Math.abs(v) < 1e-12) return 0;
    return v > 0 ? 1 : 2;
  };
  const o1 = orient(a, b, c);
  const o2 = orient(a, b, d);
  const o3 = orient(c, d, a);
  const o4 = orient(c, d, b);
  return o1 !== o2 && o3 !== o4;
}

export function createRadiusRegion(input: {
  name: string;
  lat: number;
  lng: number;
  radiusKm: number;
  radiusUnit?: RadiusUnit;
  placeId?: string;
  address?: string;
}): AudienceRegion {
  const now = new Date().toISOString();
  const id = newId();
  const radiusKm = clampRadiusKm(input.radiusKm);
  return {
    id,
    name: input.name,
    regionType: "radius",
    center: { lat: input.lat, lng: input.lng },
    radiusKm,
    radiusUnit: input.radiusUnit || "km",
    placeId: input.placeId,
    address: input.address,
    geometry: { type: "Point", coordinates: [input.lng, input.lat] },
    createdAt: now,
    updatedAt: now,
  };
}

export function createPolygonRegion(input: {
  name: string;
  coordinates: Array<[number, number]>;
}): AudienceRegion {
  const err = validatePolygon(input.coordinates);
  if (err) throw new Error(err);
  const now = new Date().toISOString();
  const id = newId();
  return {
    id,
    name: input.name,
    regionType: "polygon",
    geometry: { type: "Polygon", coordinates: [input.coordinates] },
    createdAt: now,
    updatedAt: now,
  };
}

export function duplicateRegion(region: AudienceRegion): AudienceRegion {
  const now = new Date().toISOString();
  const id = newId();
  if (region.regionType === "radius" && region.center && region.radiusKm) {
    return {
      ...region,
      id,
      name: `${region.name} (copy)`,
      center: { ...region.center },
      geometry: {
        type: "Point",
        coordinates: [region.center.lng, region.center.lat],
      },
      createdAt: now,
      updatedAt: now,
    };
  }
  if (region.geometry.type === "Polygon") {
    const coords = region.geometry.coordinates.map((ring) =>
      ring.map(([lng, lat]) => [lng, lat] as [number, number]),
    );
    return {
      ...region,
      id,
      name: `${region.name} (copy)`,
      geometry: { type: "Polygon", coordinates: coords },
      createdAt: now,
      updatedAt: now,
    };
  }
  return { ...region, id, name: `${region.name} (copy)`, createdAt: now, updatedAt: now };
}

/** Near-duplicate radius centers within ~150m with same placeId or name. */
export function findNearDuplicateRadius(
  regions: AudienceRegion[],
  lat: number,
  lng: number,
  placeId?: string,
): AudienceRegion | undefined {
  return regions.find((r) => {
    if (r.regionType !== "radius" || !r.center) return false;
    if (placeId && r.placeId && placeId === r.placeId) return true;
    return haversineKm(r.center, { lat, lng }) < 0.15;
  });
}

/** Seed demo regions matching the product mock (Pune) when map key is absent. */
export function seedPuneDemoRegions(): AudienceRegion[] {
  return [
    createRadiusRegion({ name: "Baner", lat: 18.559, lng: 73.7867, radiusKm: 5 }),
    createRadiusRegion({ name: "Hinjawadi", lat: 18.5912, lng: 73.7389, radiusKm: 8 }),
    createRadiusRegion({ name: "Wakad", lat: 18.5975, lng: 73.7631, radiusKm: 3 }),
    createPolygonRegion({
      name: "Aundh-Pashan",
      coordinates: [
        [73.8, 18.55],
        [73.82, 18.56],
        [73.81, 18.58],
        [73.79, 18.57],
        [73.8, 18.55],
      ],
    }),
  ];
}

/** Known city centres so step 3 can start with one default location without a Maps key. */
const CITY_CENTERS: Record<string, { lat: number; lng: number }> = {
  rajpura: { lat: 30.4846, lng: 76.5941 },
  patiala: { lat: 30.3398, lng: 76.3869 },
  zirakpur: { lat: 30.6425, lng: 76.8173 },
  mohali: { lat: 30.7046, lng: 76.7179 },
  chandigarh: { lat: 30.7333, lng: 76.7794 },
  ambala: { lat: 30.3782, lng: 76.7767 },
  ludhiana: { lat: 30.901, lng: 75.8573 },
  pune: { lat: 18.5204, lng: 73.8567 },
};

/**
 * Name for a searched place: what the user typed or clicked ("mohali, punjab" → "Mohali"),
 * falling back to Google's name. Google's official names ("Sahibzada Ajit Singh Nagar")
 * are often not what buyers call the place, and this name is used in the ad copy.
 */
export function placeLabel(typed: string, fallback: string): string {
  const first = (typed || "").split(",")[0].trim().replace(/\s+/g, " ");
  if (!first || /^-?\d+(\.\d+)?\s/.test(first)) return fallback;
  return first.replace(/\b([a-z])/g, (c) => c.toUpperCase());
}

/**
 * One default radius region for the dealer's main city. Returns [] when the city is unknown,
 * so the dealer searches for a location instead. More regions can be added afterwards.
 */
export function defaultCityRegions(city: string, radiusKm: number): AudienceRegion[] {
  const name = city.split(",")[0].trim();
  const c = CITY_CENTERS[name.toLowerCase()];
  if (!c) return [];
  return [createRadiusRegion({ name, lat: c.lat, lng: c.lng, radiusKm: radiusKm || DEFAULT_RADIUS_KM })];
}

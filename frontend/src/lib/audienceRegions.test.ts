import { describe, expect, it } from "vitest";
import {
  clampRadiusKm,
  createPolygonRegion,
  createRadiusRegion,
  displayRadius,
  duplicateRegion,
  fcFromRegions,
  findNearDuplicateRadius,
  META_RADIUS_MAX_KM,
  META_RADIUS_MIN_KM,
  radiusFromDisplay,
  regionsFromFc,
  unionCoverageKm2,
  validatePolygon,
  validateRadiusKm,
} from "./audienceRegions";

describe("audienceRegions", () => {
  it("clamps radius to Meta 1–80 km", () => {
    expect(clampRadiusKm(0)).toBe(META_RADIUS_MIN_KM);
    expect(clampRadiusKm(999)).toBe(META_RADIUS_MAX_KM);
    expect(clampRadiusKm(12.34)).toBe(12.34);
  });

  it("validates radius bounds", () => {
    expect(validateRadiusKm(5)).toBeNull();
    expect(validateRadiusKm(0.5)).toMatch(/between/);
    expect(validateRadiusKm(100)).toMatch(/between/);
  });

  it("converts display units without inventing values", () => {
    expect(displayRadius(8, "km")).toBe(8);
    expect(displayRadius(8, "mi")).toBeCloseTo(5, 0);
    expect(radiusFromDisplay(5, "mi")).toBeGreaterThan(7);
  });

  it("creates independent radius regions with stable ids", () => {
    const a = createRadiusRegion({
      name: "Baner",
      lat: 18.559,
      lng: 73.7867,
      radiusKm: 5,
      placeId: "place_a",
    });
    const b = createRadiusRegion({
      name: "Wakad",
      lat: 18.5975,
      lng: 73.7631,
      radiusKm: 3,
    });
    expect(a.id).not.toBe(b.id);
    expect(a.geometry.type).toBe("Point");
    expect(a.geometry.coordinates).toEqual([73.7867, 18.559]);
    expect(a.radiusUnit).toBe("km");
  });

  it("detects near-duplicate radius centers", () => {
    const regions = [
      createRadiusRegion({ name: "Baner", lat: 18.559, lng: 73.7867, radiusKm: 5, placeId: "x" }),
    ];
    expect(findNearDuplicateRadius(regions, 18.5591, 73.7868, "x")?.name).toBe("Baner");
    expect(findNearDuplicateRadius(regions, 18.7, 73.9)).toBeUndefined();
  });

  it("duplicates without sharing identity", () => {
    const original = createRadiusRegion({
      name: "Hinjawadi",
      lat: 18.5912,
      lng: 73.7389,
      radiusKm: 8,
    });
    const copy = duplicateRegion(original);
    expect(copy.id).not.toBe(original.id);
    expect(copy.name).toContain("copy");
    expect(copy.center).toEqual(original.center);
    copy.center!.lat = 99;
    expect(original.center!.lat).toBe(18.5912);
  });

  it("round-trips FeatureCollection", () => {
    const regions = [
      createRadiusRegion({ name: "A", lat: 18.5, lng: 73.8, radiusKm: 4 }),
      createPolygonRegion({
        name: "Poly",
        coordinates: [
          [73.8, 18.55],
          [73.81, 18.56],
          [73.8, 18.57],
          [73.8, 18.55],
        ],
      }),
    ];
    const fc = fcFromRegions(regions);
    const back = regionsFromFc(fc);
    expect(back).toHaveLength(2);
    expect(back[0].name).toBe("A");
    expect(back[1].regionType).toBe("polygon");
  });

  it("rejects invalid polygons", () => {
    expect(validatePolygon([[1, 1], [2, 2]])).toMatch(/3/);
    expect(
      validatePolygon([
        [73.8, 18.55],
        [73.81, 18.56],
        [73.8, 18.57],
        [73.8, 18.55],
      ]),
    ).toBeNull();
  });

  it("computes overlapping circle coverage without simple addition", () => {
    const a = createRadiusRegion({ name: "A", lat: 18.55, lng: 73.78, radiusKm: 5 });
    const b = createRadiusRegion({ name: "B", lat: 18.55, lng: 73.78, radiusKm: 5 });
    const separate = createRadiusRegion({ name: "C", lat: 19.5, lng: 74.5, radiusKm: 5 });
    const overlap = unionCoverageKm2([a, b]);
    const one = unionCoverageKm2([a]);
    const far = unionCoverageKm2([a, separate]);
    expect(overlap).toBe(one);
    expect(far).toBeGreaterThan(one);
    expect(far).toBeLessThan(one * 2 + 1);
  });
});

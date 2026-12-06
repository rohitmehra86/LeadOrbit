package com.leadorbit.meta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Converts LeadOrbit audience GeoJSON into Meta Marketing API custom_locations.
 *
 * <p>Circles map to coordinate+radius targeting. Polygons are <strong>not</strong> sent to Meta —
 * they are preserved in LeadOrbit and returned with a conversion proposal requiring approval.
 */
@Component
public class MetaTargetingAdapter {

  private final ObjectMapper mapper;

  public MetaTargetingAdapter(ObjectMapper mapper) {
    this.mapper = mapper;
  }

  public Map<String, Object> adapt(String audienceJson, boolean approvePolygonConversion) throws Exception {
    JsonNode root = mapper.readTree(audienceJson == null || audienceJson.isBlank() ? "{}" : audienceJson);
    JsonNode features = root.path("features");
    List<Map<String, Object>> customLocations = new ArrayList<>();
    List<Map<String, Object>> unsupportedPolygons = new ArrayList<>();
    List<Map<String, Object>> proposedConversions = new ArrayList<>();

    if (features.isArray()) {
      for (JsonNode f : features) {
        String type = f.path("properties").path("regionType").asText("");
        String name = f.path("properties").path("name").asText("Region");
        String id = f.path("properties").path("id").asText(f.path("id").asText(""));
        if ("radius".equalsIgnoreCase(type) || "circle".equalsIgnoreCase(type)) {
          double lat = f.path("properties").path("center").path("lat").asDouble(Double.NaN);
          double lng = f.path("properties").path("center").path("lng").asDouble(Double.NaN);
          if (Double.isNaN(lat)) {
            // GeoJSON Point geometry fallback
            JsonNode coords = f.path("geometry").path("coordinates");
            if (coords.isArray() && coords.size() >= 2) {
              lng = coords.get(0).asDouble();
              lat = coords.get(1).asDouble();
            }
          }
          double radiusKm = f.path("properties").path("radiusKm").asDouble(5);
          if (!Double.isNaN(lat) && !Double.isNaN(lng)) {
            Map<String, Object> loc = new LinkedHashMap<>();
            loc.put("latitude", lat);
            loc.put("longitude", lng);
            loc.put("radius", Math.max(1, Math.min(80, radiusKm)));
            loc.put("distance_unit", "kilometer");
            loc.put("name", name);
            loc.put("leadorbitRegionId", id);
            customLocations.add(loc);
          }
        } else if ("polygon".equalsIgnoreCase(type)) {
          Map<String, Object> poly = new LinkedHashMap<>();
          poly.put("id", id);
          poly.put("name", name);
          poly.put("geometry", mapper.convertValue(f.path("geometry"), Object.class));
          unsupportedPolygons.add(poly);

          // Bounding circle proposal — never applied silently
          double[] centroid = polygonCentroid(f.path("geometry"));
          double autoKm = enclosingRadiusKm(f.path("geometry"), centroid);
          double proposedKm = f.path("properties").path("proposedRadiusKm").asDouble(Double.NaN);
          if (Double.isNaN(proposedKm) || proposedKm <= 0) {
            proposedKm = autoKm;
          }
          proposedKm = Math.max(1, Math.min(80, proposedKm));
          Map<String, Object> proposal = new LinkedHashMap<>();
          proposal.put("regionId", id);
          proposal.put("name", name);
          proposal.put("proposedLatitude", centroid[1]);
          proposal.put("proposedLongitude", centroid[0]);
          proposal.put("proposedRadiusKm", proposedKm);
          proposal.put(
              "message",
              "Meta does not accept arbitrary polygons. Approve a radius approximation before publish.");
          proposedConversions.add(proposal);

          if (approvePolygonConversion) {
            Map<String, Object> loc = new LinkedHashMap<>();
            loc.put("latitude", centroid[1]);
            loc.put("longitude", centroid[0]);
            loc.put("radius", proposedKm);
            loc.put("distance_unit", "kilometer");
            loc.put("name", name + " (approx)");
            loc.put("leadorbitRegionId", id);
            loc.put("approximatedFromPolygon", true);
            customLocations.add(loc);
          }
        }
      }
    }

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("geoLocations", Map.of("custom_locations", customLocations));
    out.put("unsupportedPolygons", unsupportedPolygons);
    out.put("proposedConversions", proposedConversions);
    out.put(
        "readyForMeta",
        unsupportedPolygons.isEmpty() || approvePolygonConversion);
    out.put(
        "housingSpecialAdCategory",
        "HOUSING"); // Real estate campaigns must use Special Ad Categories where required
    return out;
  }

  private static double[] polygonCentroid(JsonNode geometry) {
    JsonNode rings = geometry.path("coordinates");
    if (!rings.isArray() || rings.isEmpty()) {
      return new double[] {0, 0};
    }
    JsonNode ring = rings.get(0);
    double sx = 0;
    double sy = 0;
    int n = 0;
    for (JsonNode c : ring) {
      if (c.isArray() && c.size() >= 2) {
        sx += c.get(0).asDouble();
        sy += c.get(1).asDouble();
        n++;
      }
    }
    if (n == 0) return new double[] {0, 0};
    return new double[] {sx / n, sy / n};
  }

  /** Haversine max distance from centroid to any ring vertex, rounded up to 0.1 km. */
  private static double enclosingRadiusKm(JsonNode geometry, double[] centroidLngLat) {
    JsonNode rings = geometry.path("coordinates");
    if (!rings.isArray() || rings.isEmpty()) {
      return 5;
    }
    JsonNode ring = rings.get(0);
    double maxKm = 0;
    for (JsonNode c : ring) {
      if (c.isArray() && c.size() >= 2) {
        maxKm = Math.max(maxKm, haversineKm(centroidLngLat[1], centroidLngLat[0], c.get(1).asDouble(), c.get(0).asDouble()));
      }
    }
    if (maxKm <= 0) return 5;
    return Math.ceil(maxKm * 10) / 10.0;
  }

  private static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
    double R = 6371.0;
    double dLat = Math.toRadians(lat2 - lat1);
    double dLng = Math.toRadians(lng2 - lng1);
    double a =
        Math.sin(dLat / 2) * Math.sin(dLat / 2)
            + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2)
                * Math.sin(dLng / 2);
    return 2 * R * Math.asin(Math.min(1, Math.sqrt(a)));
  }
}

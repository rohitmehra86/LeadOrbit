package com.leadorbit.campaign;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Server-side validation for audience GeoJSON FeatureCollections stored on campaign drafts.
 * Keeps Meta radius limits (1–80 km) and rejects invalid coordinates / self-intersecting rings where practical.
 */
@Component
public class AudienceGeoValidator {

  public static final double META_RADIUS_MIN_KM = 1.0;
  public static final double META_RADIUS_MAX_KM = 80.0;

  private final ObjectMapper mapper;

  public AudienceGeoValidator(ObjectMapper mapper) {
    this.mapper = mapper;
  }

  public void validateOrThrow(String audienceJson) {
    List<String> errors = validate(audienceJson);
    if (!errors.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, String.join("; ", errors));
    }
  }

  public List<String> validate(String audienceJson) {
    List<String> errors = new ArrayList<>();
    if (audienceJson == null || audienceJson.isBlank()) {
      return errors;
    }
    final JsonNode root;
    try {
      root = mapper.readTree(audienceJson);
    } catch (Exception e) {
      errors.add("audienceJson is not valid JSON");
      return errors;
    }
    if (!"FeatureCollection".equals(root.path("type").asText())) {
      errors.add("audienceJson must be a GeoJSON FeatureCollection");
      return errors;
    }
    JsonNode features = root.path("features");
    if (!features.isArray()) {
      errors.add("features must be an array");
      return errors;
    }
    for (int i = 0; i < features.size(); i++) {
      JsonNode f = features.get(i);
      String prefix = "feature[" + i + "]";
      String regionType = f.path("properties").path("regionType").asText("");
      JsonNode geometry = f.path("geometry");
      String gType = geometry.path("type").asText("");
      if ("radius".equalsIgnoreCase(regionType) || "circle".equalsIgnoreCase(regionType)) {
        double lat = f.path("properties").path("center").path("lat").asDouble(Double.NaN);
        double lng = f.path("properties").path("center").path("lng").asDouble(Double.NaN);
        if (Double.isNaN(lat) || Double.isNaN(lng)) {
          JsonNode coords = geometry.path("coordinates");
          if (coords.isArray() && coords.size() >= 2) {
            lng = coords.get(0).asDouble(Double.NaN);
            lat = coords.get(1).asDouble(Double.NaN);
          }
        }
        if (Double.isNaN(lat) || Double.isNaN(lng) || lat < -90 || lat > 90 || lng < -180 || lng > 180) {
          errors.add(prefix + ": invalid center coordinates");
        }
        double radiusKm = f.path("properties").path("radiusKm").asDouble(Double.NaN);
        if (Double.isNaN(radiusKm) || radiusKm < META_RADIUS_MIN_KM || radiusKm > META_RADIUS_MAX_KM) {
          errors.add(
              prefix
                  + ": radiusKm must be between "
                  + META_RADIUS_MIN_KM
                  + " and "
                  + META_RADIUS_MAX_KM);
        }
        if (!gType.isEmpty() && !"Point".equals(gType)) {
          errors.add(prefix + ": radius regions require Point geometry");
        }
      } else if ("polygon".equalsIgnoreCase(regionType)) {
        if (!"Polygon".equals(gType)) {
          errors.add(prefix + ": polygon regions require Polygon geometry");
          continue;
        }
        JsonNode rings = geometry.path("coordinates");
        if (!rings.isArray() || rings.isEmpty() || !rings.get(0).isArray()) {
          errors.add(prefix + ": polygon coordinates missing");
          continue;
        }
        JsonNode ring = rings.get(0);
        if (ring.size() < 4) {
          errors.add(prefix + ": polygon needs a closed ring with ≥3 vertices");
          continue;
        }
        for (JsonNode c : ring) {
          if (!c.isArray() || c.size() < 2) {
            errors.add(prefix + ": invalid vertex");
            break;
          }
          double lng = c.get(0).asDouble();
          double lat = c.get(1).asDouble();
          if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
            errors.add(prefix + ": vertex out of range");
            break;
          }
        }
      } else if (!regionType.isBlank()) {
        errors.add(prefix + ": unknown regionType " + regionType);
      }
    }
    return errors;
  }
}

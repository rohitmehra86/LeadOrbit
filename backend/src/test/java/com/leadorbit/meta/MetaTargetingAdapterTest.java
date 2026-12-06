package com.leadorbit.meta;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MetaTargetingAdapterTest {

  private final MetaTargetingAdapter adapter = new MetaTargetingAdapter(new ObjectMapper());

  @Test
  void circlesBecomeCustomLocations() throws Exception {
    String json =
        """
        {"type":"FeatureCollection","features":[{
          "type":"Feature","id":"1",
          "properties":{"id":"1","name":"Baner","regionType":"radius","radiusKm":5,
            "center":{"lat":18.55,"lng":73.78}},
          "geometry":{"type":"Point","coordinates":[73.78,18.55]}
        }]}
        """;
    Map<String, Object> out = adapter.adapt(json, false);
    assertTrue((Boolean) out.get("readyForMeta"));
    @SuppressWarnings("unchecked")
    Map<String, Object> geo = (Map<String, Object>) out.get("geoLocations");
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> locs = (List<Map<String, Object>>) geo.get("custom_locations");
    assertEquals(1, locs.size());
    assertEquals(5.0, ((Number) locs.get(0).get("radius")).doubleValue());
  }

  @Test
  void polygonsRequireApproval() throws Exception {
    String json =
        """
        {"type":"FeatureCollection","features":[{
          "type":"Feature","id":"p1",
          "properties":{"id":"p1","name":"Aundh","regionType":"polygon","proposedRadiusKm":4},
          "geometry":{"type":"Polygon","coordinates":[[[73.8,18.55],[73.81,18.56],[73.8,18.57],[73.8,18.55]]]}
        }]}
        """;
    Map<String, Object> blocked = adapter.adapt(json, false);
    assertFalse((Boolean) blocked.get("readyForMeta"));
    @SuppressWarnings("unchecked")
    List<?> polys = (List<?>) blocked.get("unsupportedPolygons");
    assertEquals(1, polys.size());

    Map<String, Object> approved = adapter.adapt(json, true);
    assertTrue((Boolean) approved.get("readyForMeta"));
    @SuppressWarnings("unchecked")
    Map<String, Object> geo = (Map<String, Object>) approved.get("geoLocations");
    @SuppressWarnings("unchecked")
    List<?> locs = (List<?>) geo.get("custom_locations");
    assertEquals(1, locs.size());
  }
}

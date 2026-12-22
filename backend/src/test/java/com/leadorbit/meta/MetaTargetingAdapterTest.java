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

  @Test
  void autoProposesEnclosingRadiusWhenMissing() throws Exception {
    String json =
        """
        {"type":"FeatureCollection","features":[{
          "type":"Feature","id":"p1",
          "properties":{"id":"p1","name":"Wide","regionType":"polygon"},
          "geometry":{"type":"Polygon","coordinates":[[[73.8,18.55],[73.9,18.55],[73.9,18.65],[73.8,18.65],[73.8,18.55]]]}
        }]}
        """;
    Map<String, Object> out = adapter.adapt(json, false);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> proposals = (List<Map<String, Object>>) out.get("proposedConversions");
    assertEquals(1, proposals.size());
    double proposed = ((Number) proposals.get(0).get("proposedRadiusKm")).doubleValue();
    assertTrue(proposed >= 1 && proposed <= 80);
    assertTrue(proposed > 1);
  }

  @Test
  void clampsRadiusToMetaLimits() throws Exception {
    String json =
        """
        {"type":"FeatureCollection","features":[{
          "type":"Feature","id":"1",
          "properties":{"id":"1","name":"Far","regionType":"radius","radiusKm":999,
            "center":{"lat":18.55,"lng":73.78}},
          "geometry":{"type":"Point","coordinates":[73.78,18.55]}
        }]}
        """;
    Map<String, Object> out = adapter.adapt(json, false);
    @SuppressWarnings("unchecked")
    Map<String, Object> geo = (Map<String, Object>) out.get("geoLocations");
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> locs = (List<Map<String, Object>>) geo.get("custom_locations");
    assertEquals(80.0, ((Number) locs.get(0).get("radius")).doubleValue());
  }

  @Test
  void himachalCirclesBecomeCustomLocationsWithRadius() throws Exception {
    String json =
        """
        {"type":"FeatureCollection","features":[
          {"type":"Feature","id":"s","properties":{"id":"s","name":"Shimla","regionType":"radius","radiusKm":20,"center":{"lat":31.1048,"lng":77.1734}},"geometry":{"type":"Point","coordinates":[77.1734,31.1048]}},
          {"type":"Feature","id":"o","properties":{"id":"o","name":"Solan","regionType":"radius","radiusKm":20,"center":{"lat":30.9045,"lng":77.0967}},"geometry":{"type":"Point","coordinates":[77.0967,30.9045]}},
          {"type":"Feature","id":"d","properties":{"id":"d","name":"Dharamshala","regionType":"radius","radiusKm":20,"center":{"lat":32.2190,"lng":76.3234}},"geometry":{"type":"Point","coordinates":[76.3234,32.2190]}},
          {"type":"Feature","id":"k","properties":{"id":"k","name":"Kangra","regionType":"radius","radiusKm":20,"center":{"lat":32.0998,"lng":76.2691}},"geometry":{"type":"Point","coordinates":[76.2691,32.0998]}}
        ]}
        """;
    Map<String, Object> out = adapter.adapt(json, false);
    assertTrue((Boolean) out.get("readyForMeta"));
    @SuppressWarnings("unchecked")
    Map<String, Object> geo = (Map<String, Object>) out.get("geoLocations");
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> locs = (List<Map<String, Object>>) geo.get("custom_locations");
    assertEquals(4, locs.size());
    assertEquals("Shimla", locs.get(0).get("name"));
    assertEquals(20.0, ((Number) locs.get(0).get("radius")).doubleValue());
    assertEquals("kilometer", locs.get(0).get("distance_unit"));
    String targeting =
        MetaLaunchService.buildTargetingJson(Map.of("metaTargeting", out), "IN", true);
    assertTrue(targeting.contains("custom_locations"));
    assertTrue(targeting.contains("31.1048"));
    assertTrue(targeting.contains("32.0998"));
    assertTrue(!targeting.contains("countries"));
  }
}

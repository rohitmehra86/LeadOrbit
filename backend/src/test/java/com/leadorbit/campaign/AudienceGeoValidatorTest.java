package com.leadorbit.campaign;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class AudienceGeoValidatorTest {

  private final AudienceGeoValidator validator = new AudienceGeoValidator(new ObjectMapper());

  @Test
  void acceptsValidRadiusFeature() {
    String json =
        """
        {"type":"FeatureCollection","features":[{
          "type":"Feature","id":"1",
          "properties":{"id":"1","name":"Baner","regionType":"radius","radiusKm":5,
            "center":{"lat":18.55,"lng":73.78}},
          "geometry":{"type":"Point","coordinates":[73.78,18.55]}
        }]}
        """;
    assertTrue(validator.validate(json).isEmpty());
  }

  @Test
  void rejectsOutOfRangeRadius() {
    String json =
        """
        {"type":"FeatureCollection","features":[{
          "type":"Feature","id":"1",
          "properties":{"id":"1","name":"TooBig","regionType":"radius","radiusKm":120,
            "center":{"lat":18.55,"lng":73.78}},
          "geometry":{"type":"Point","coordinates":[73.78,18.55]}
        }]}
        """;
    List<String> errors = validator.validate(json);
    assertFalse(errors.isEmpty());
    assertTrue(errors.get(0).contains("radiusKm"));
  }

  @Test
  void rejectsInvalidCoordinates() {
    String json =
        """
        {"type":"FeatureCollection","features":[{
          "type":"Feature","id":"1",
          "properties":{"id":"1","name":"Bad","regionType":"radius","radiusKm":5,
            "center":{"lat":999,"lng":73.78}},
          "geometry":{"type":"Point","coordinates":[73.78,999]}
        }]}
        """;
    assertFalse(validator.validate(json).isEmpty());
  }

  @Test
  void acceptsValidPolygon() {
    String json =
        """
        {"type":"FeatureCollection","features":[{
          "type":"Feature","id":"p1",
          "properties":{"id":"p1","name":"Aundh","regionType":"polygon"},
          "geometry":{"type":"Polygon","coordinates":[[[73.8,18.55],[73.81,18.56],[73.8,18.57],[73.8,18.55]]]}
        }]}
        """;
    assertTrue(validator.validate(json).isEmpty());
  }

  @Test
  void rejectsMalformedJson() {
    assertFalse(validator.validate("{not-json").isEmpty());
  }

  @Test
  void blankIsOk() {
    assertTrue(validator.validate("").isEmpty());
    assertTrue(validator.validate(null).isEmpty());
  }
}

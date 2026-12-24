package com.leadorbit.web;

import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.PropertyStore;
import com.leadorbit.store.UserStore;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Validated
public class PropertyApiController {

  public record PropertyRequest(
      @NotBlank @Size(min = 2, max = 200) String name,
      String propertyType,
      String location,
      String addressLine,
      String priceLabel,
      String description,
      String imageUrl,
      String status,
      Integer bedrooms,
      Integer bathrooms,
      String areaLabel,
      String amenities,
      String developerName,
      String reraNumber,
      String projectStatus,
      String brochureUrl,
      String videoUrl,
      String photosJson,
      String documentsJson) {}

  private final OrgAccessService access;
  private final com.leadorbit.security.AuthorizationService authz;
  private final PropertyStore properties;
  private final UserStore users;

  public PropertyApiController(
      OrgAccessService access,
      com.leadorbit.security.AuthorizationService authz,
      PropertyStore properties,
      UserStore users) {
    this.access = access;
    this.authz = authz;
    this.properties = properties;
    this.users = users;
  }

  @GetMapping("/api/v1/orgs/{orgId}/properties")
  public Map<String, Object> list(
      @PathVariable String orgId,
      @RequestParam(required = false) String q,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String propertyType) {
    authz.requirePermission(orgId, "organization.view");
    return Map.of("items", properties.list(orgId, q, status, propertyType));
  }

  @GetMapping("/api/v1/orgs/{orgId}/properties/{propertyId}")
  public Map<String, Object> get(@PathVariable String orgId, @PathVariable String propertyId) {
    authz.requirePermission(orgId, "organization.view");
    var item =
        properties
            .find(orgId, propertyId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Property not found"));
    return Map.of("item", item);
  }

  @PostMapping("/api/v1/orgs/{orgId}/properties")
  public Map<String, Object> create(@PathVariable String orgId, @RequestBody PropertyRequest body) {
    String userId =
        authz
            .requireAnyPermission(
                orgId, "organization.settings.manage", "ads.create", "leads.manage_pipeline")
            .userId();
    var item =
        properties.create(
            orgId,
            body.name(),
            body.propertyType(),
            body.location(),
            body.addressLine(),
            body.priceLabel(),
            body.description(),
            body.imageUrl(),
            body.bedrooms(),
            body.bathrooms(),
            body.areaLabel(),
            body.amenities(),
            body.developerName(),
            body.reraNumber(),
            body.projectStatus(),
            body.brochureUrl(),
            body.videoUrl(),
            body.photosJson(),
            body.documentsJson());
    users.audit(orgId, userId, "property.create", item.name());
    return Map.of("item", item);
  }

  @PutMapping("/api/v1/orgs/{orgId}/properties/{propertyId}")
  public Map<String, Object> update(
      @PathVariable String orgId,
      @PathVariable String propertyId,
      @RequestBody PropertyRequest body) {
    String userId =
        authz
            .requireAnyPermission(
                orgId, "organization.settings.manage", "ads.create", "leads.manage_pipeline")
            .userId();
    properties
        .find(orgId, propertyId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Property not found"));
    var item =
        properties.update(
            orgId,
            propertyId,
            body.name(),
            body.propertyType(),
            body.location(),
            body.addressLine(),
            body.priceLabel(),
            body.description(),
            body.imageUrl(),
            body.status(),
            body.bedrooms(),
            body.bathrooms(),
            body.areaLabel(),
            body.amenities(),
            body.developerName(),
            body.reraNumber(),
            body.projectStatus(),
            body.brochureUrl(),
            body.videoUrl(),
            body.photosJson(),
            body.documentsJson());
    users.audit(orgId, userId, "property.update", item.name());
    return Map.of("item", item);
  }

  @PostMapping("/api/v1/orgs/{orgId}/properties/{propertyId}/archive")
  public Map<String, Object> archive(
      @PathVariable String orgId, @PathVariable String propertyId) {
    String userId =
        authz
            .requireAnyPermission(
                orgId, "organization.settings.manage", "ads.create", "leads.manage_pipeline")
            .userId();
    if (!properties.archive(orgId, propertyId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Property not found");
    }
    users.audit(orgId, userId, "property.archive", propertyId);
    return Map.of("ok", true, "status", "archived");
  }

  @DeleteMapping("/api/v1/orgs/{orgId}/properties/{propertyId}")
  public Map<String, Object> delete(@PathVariable String orgId, @PathVariable String propertyId) {
    String userId = authz.requirePermission(orgId, "organization.settings.manage").userId();
    if (!properties.delete(orgId, propertyId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Property not found");
    }
    users.audit(orgId, userId, "property.delete", propertyId);
    return Map.of("ok", true);
  }
}

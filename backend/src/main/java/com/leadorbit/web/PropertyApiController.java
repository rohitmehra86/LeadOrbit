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
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Validated
public class PropertyApiController {

  public record PropertyRequest(
      @NotBlank @Size(min = 2, max = 200) String name,
      String location,
      String priceLabel,
      String description,
      String imageUrl,
      String status) {}

  private final OrgAccessService access;
  private final PropertyStore properties;
  private final UserStore users;

  public PropertyApiController(
      OrgAccessService access, PropertyStore properties, UserStore users) {
    this.access = access;
    this.properties = properties;
    this.users = users;
  }

  @GetMapping("/api/v1/orgs/{orgId}/properties")
  public Map<String, Object> list(@PathVariable String orgId) {
    access.requireMembership(orgId);
    return Map.of("items", properties.list(orgId));
  }

  @PostMapping("/api/v1/orgs/{orgId}/properties")
  public Map<String, Object> create(@PathVariable String orgId, @RequestBody PropertyRequest body) {
    String userId = access.requireRole(orgId, "owner", "admin", "manager");
    var item =
        properties.create(
            orgId,
            body.name(),
            body.location(),
            body.priceLabel(),
            body.description(),
            body.imageUrl());
    users.audit(orgId, userId, "property.create", item.name());
    return Map.of("item", item);
  }

  @PutMapping("/api/v1/orgs/{orgId}/properties/{propertyId}")
  public Map<String, Object> update(
      @PathVariable String orgId,
      @PathVariable String propertyId,
      @RequestBody PropertyRequest body) {
    String userId = access.requireRole(orgId, "owner", "admin", "manager");
    properties
        .find(orgId, propertyId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Property not found"));
    var item =
        properties.update(
            orgId,
            propertyId,
            body.name(),
            body.location(),
            body.priceLabel(),
            body.description(),
            body.imageUrl(),
            body.status());
    users.audit(orgId, userId, "property.update", item.name());
    return Map.of("item", item);
  }

  @DeleteMapping("/api/v1/orgs/{orgId}/properties/{propertyId}")
  public Map<String, Object> delete(@PathVariable String orgId, @PathVariable String propertyId) {
    String userId = access.requireRole(orgId, "owner", "admin");
    if (!properties.delete(orgId, propertyId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Property not found");
    }
    users.audit(orgId, userId, "property.delete", propertyId);
    return Map.of("ok", true);
  }
}

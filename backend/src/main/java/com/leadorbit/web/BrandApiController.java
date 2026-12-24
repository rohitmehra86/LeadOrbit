package com.leadorbit.web;

import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.BrandStore;
import com.leadorbit.store.UserStore;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Brand kit: the dealer's business name, phone and logo, drawn on every ad design and Reel. */
@RestController
public class BrandApiController {

  static final int NAME_MAX = 60;
  /** Data URL length cap (~300 KB of image). The browser resizes logos to 512 px first. */
  static final int LOGO_MAX_CHARS = 400_000;

  private static final Pattern LOGO =
      Pattern.compile("^data:image/(?:png|jpeg|webp);base64,[A-Za-z0-9+/]+={0,2}$");
  private static final Pattern PHONE = Pattern.compile("^\\+?[0-9][0-9 -]{6,18}[0-9]$");

  private final OrgAccessService access;
  private final com.leadorbit.security.AuthorizationService authz;
  private final BrandStore brands;
  private final UserStore users;

  public BrandApiController(
      OrgAccessService access,
      com.leadorbit.security.AuthorizationService authz,
      BrandStore brands,
      UserStore users) {
    this.access = access;
    this.authz = authz;
    this.brands = brands;
    this.users = users;
  }

  @GetMapping("/api/v1/orgs/{orgId}/brand")
  public Map<String, Object> get(@PathVariable String orgId) {
    authz.requirePermission(orgId, "organization.view");
    return view(brands.get(orgId));
  }

  /** Replaces the brand kit. Blank fields clear that part. Managers and above. */
  @PutMapping("/api/v1/orgs/{orgId}/brand")
  public Map<String, Object> put(@PathVariable String orgId, @RequestBody Map<String, Object> body) {
    String userId =
        authz
            .requireAnyPermission(orgId, "organization.settings.manage", "ads.manage_creatives")
            .userId();
    access.requireUser();
    BrandStore.Brand b = parse(body);
    brands.save(orgId, b, userId);
    users.audit(orgId, userId, "org.brand.save", b.logoData() == null ? "no logo" : "with logo");
    return view(b);
  }

  public static BrandStore.Brand parse(Map<String, Object> body) {
    String name = blankToNull(body.get("businessName"));
    if (name != null && name.length() > NAME_MAX) {
      throw new IllegalArgumentException("Business name can be at most " + NAME_MAX + " characters.");
    }
    String phone = blankToNull(body.get("phone"));
    if (phone != null && !PHONE.matcher(phone).matches()) {
      throw new IllegalArgumentException("Enter the phone number with digits only, e.g. +91 98765 43210.");
    }
    String logo = blankToNull(body.get("logoData"));
    if (logo != null) {
      if (logo.length() > LOGO_MAX_CHARS) {
        throw new IllegalArgumentException("The logo is too large. Use a smaller image (under 300 KB).");
      }
      if (!LOGO.matcher(logo).matches()) {
        throw new IllegalArgumentException("The logo must be a PNG, JPG or WebP image.");
      }
    }
    boolean showPhone = !Boolean.FALSE.equals(body.get("showPhone"));
    return new BrandStore.Brand(name, phone, showPhone, logo);
  }

  private static Map<String, Object> view(BrandStore.Brand b) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("businessName", b.businessName() == null ? "" : b.businessName());
    out.put("phone", b.phone() == null ? "" : b.phone());
    out.put("showPhone", b.showPhone());
    out.put("logoData", b.logoData() == null ? "" : b.logoData());
    return out;
  }

  private static String blankToNull(Object o) {
    if (o == null) return null;
    String s = String.valueOf(o).trim();
    return s.isEmpty() ? null : s;
  }
}

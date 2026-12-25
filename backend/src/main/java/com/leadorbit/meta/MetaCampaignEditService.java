package com.leadorbit.meta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * View and edit a campaign after it was published from LeadOrbit. Reads the live state from Meta
 * (status, review result, budget, copy) and writes edits back. Ad creatives are immutable on Meta,
 * so a copy edit creates a new creative from the current one (same photo/video, Page and
 * Instagram account) and points the ad at it. Meta re-reviews the ad after such an edit.
 */
@Service
public class MetaCampaignEditService {

  static final int HEADLINE_MAX = 40;
  static final int DESCRIPTION_MAX = 30;
  static final int PRIMARY_TEXT_MAX = 2200;

  private final MetaConnectionStore connections;
  private final LeadStore leads;
  private final MetaGraphClient graph;
  private final ObjectMapper mapper;

  public MetaCampaignEditService(
      MetaConnectionStore connections, LeadStore leads, MetaGraphClient graph, ObjectMapper mapper) {
    this.connections = connections;
    this.leads = leads;
    this.graph = graph;
    this.mapper = mapper;
  }

  static final int AGE_MIN = 18;
  static final int AGE_MAX = 65;
  static final double RADIUS_MIN_KM = 1;
  static final double RADIUS_MAX_KM = 80;
  static final int MAX_LOCATIONS = 50;

  /** One radius area (Meta custom_location), always in kilometres. */
  public record Location(double latitude, double longitude, double radiusKm) {}

  /** Validated edit request. Null fields are left unchanged; an empty location list = whole country. */
  public record Edit(
      String name,
      Double budgetAmount,
      String endTime,
      String primaryText,
      String headline,
      String description,
      String callToAction,
      String landingPageUrl,
      String startTime,
      List<Location> locations,
      Integer ageMin,
      Integer ageMax) {

    boolean touchesCopy() {
      return primaryText != null
          || headline != null
          || description != null
          || callToAction != null
          || landingPageUrl != null;
    }

    boolean touchesAge() {
      return ageMin != null || ageMax != null;
    }

    boolean touchesTargeting() {
      return locations != null || touchesAge();
    }

    boolean touchesAdSet() {
      return budgetAmount != null || endTime != null || startTime != null || touchesTargeting();
    }

    /** Budget and schedule change what is spent and when (manager+). */
    public boolean touchesSpend() {
      return budgetAmount != null || endTime != null || startTime != null;
    }
  }

  public static Edit parseEdit(Map<String, Object> body) {
    String name = trimmed(body.get("name"));
    if (name != null && (name.isEmpty() || name.length() > 200)) {
      throw new IllegalArgumentException("Campaign name must be 1–200 characters");
    }
    Double budget = null;
    if (body.get("budgetAmount") != null && !String.valueOf(body.get("budgetAmount")).isBlank()) {
      try {
        budget = Double.parseDouble(String.valueOf(body.get("budgetAmount")).trim());
      } catch (NumberFormatException e) {
        throw new IllegalArgumentException("Budget must be a number");
      }
      if (!(budget >= 1)) {
        throw new IllegalArgumentException("Budget must be at least 1");
      }
    }
    String endTime = trimmed(body.get("endTime"));
    if (endTime != null && !endTime.isEmpty()) {
      Instant end = parseInstant(endTime);
      if (!end.isAfter(Instant.now().plusSeconds(3600))) {
        throw new IllegalArgumentException("End date must be at least an hour in the future");
      }
      endTime = end.toString();
    } else {
      endTime = null;
    }
    String primary = trimmed(body.get("primaryText"));
    if (primary != null && (primary.isEmpty() || primary.length() > PRIMARY_TEXT_MAX)) {
      throw new IllegalArgumentException("Ad text must be 1–" + PRIMARY_TEXT_MAX + " characters");
    }
    String headline = trimmed(body.get("headline"));
    if (headline != null && (headline.isEmpty() || headline.length() > HEADLINE_MAX)) {
      throw new IllegalArgumentException("Headline must be 1–" + HEADLINE_MAX + " characters");
    }
    String description = trimmed(body.get("description"));
    if (description != null && description.length() > DESCRIPTION_MAX) {
      throw new IllegalArgumentException("Description must be at most " + DESCRIPTION_MAX + " characters");
    }
    String cta = trimmed(body.get("callToAction"));
    if (cta != null) {
      cta = CreativeTemplates.normalizeCta(cta);
    }
    String link = trimmed(body.get("landingPageUrl"));
    if (link != null && !(link.startsWith("https://") || link.startsWith("http://"))) {
      throw new IllegalArgumentException("Website link must start with https://");
    }
    String startTime = trimmed(body.get("startTime"));
    if (startTime != null && !startTime.isEmpty()) {
      Instant start = parseInstant(startTime);
      if (!start.isAfter(Instant.now().plusSeconds(600))) {
        throw new IllegalArgumentException("Start must be at least 10 minutes in the future");
      }
      startTime = start.toString();
    } else {
      startTime = null;
    }
    if (startTime != null && endTime != null && !Instant.parse(endTime).isAfter(Instant.parse(startTime))) {
      throw new IllegalArgumentException("End date must be after the start date");
    }
    List<Location> locations = parseLocations(body.get("locations"));
    Integer ageMin = parseAge(body.get("ageMin"), "Minimum age");
    Integer ageMax = parseAge(body.get("ageMax"), "Maximum age");
    if (ageMin != null && ageMax != null && ageMin > ageMax) {
      throw new IllegalArgumentException("Minimum age can't be above maximum age");
    }
    return new Edit(
        name, budget, endTime, primary, headline, description, cta, link, startTime, locations,
        ageMin, ageMax);
  }

  private static List<Location> parseLocations(Object raw) {
    if (raw == null) return null;
    if (!(raw instanceof List<?> list)) {
      throw new IllegalArgumentException("locations must be a list");
    }
    if (list.size() > MAX_LOCATIONS) {
      throw new IllegalArgumentException("At most " + MAX_LOCATIONS + " areas");
    }
    List<Location> out = new ArrayList<>();
    for (Object item : list) {
      if (!(item instanceof Map<?, ?> m)) {
        throw new IllegalArgumentException("Each area needs latitude, longitude and radius");
      }
      double lat = number(m.get("latitude"), "latitude");
      double lng = number(m.get("longitude"), "longitude");
      double radius = number(m.get("radius"), "radius");
      if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
        throw new IllegalArgumentException("Area location is not a valid map point");
      }
      if (radius < RADIUS_MIN_KM || radius > RADIUS_MAX_KM) {
        throw new IllegalArgumentException(
            "Radius must be between " + (int) RADIUS_MIN_KM + " and " + (int) RADIUS_MAX_KM + " km (Meta limit)");
      }
      out.add(new Location(lat, lng, Math.round(radius * 10) / 10.0));
    }
    return out;
  }

  private static Integer parseAge(Object raw, String label) {
    if (raw == null || String.valueOf(raw).isBlank()) return null;
    int age = (int) number(raw, label);
    if (age < AGE_MIN || age > AGE_MAX) {
      throw new IllegalArgumentException(label + " must be between " + AGE_MIN + " and " + AGE_MAX + " (65 means 65+)");
    }
    return age;
  }

  private static double number(Object raw, String label) {
    try {
      return Double.parseDouble(String.valueOf(raw).trim());
    } catch (Exception e) {
      throw new IllegalArgumentException(label + " must be a number");
    }
  }

  /**
   * Returns the ad set targeting with new areas and/or age, keeping every other key (placements,
   * locales, automation) because Meta replaces the whole targeting spec on update.
   */
  static ObjectNode applyTargeting(ObjectNode targeting, Edit edit, String fallbackCountry) {
    if (edit.locations() != null) {
      ObjectNode geo =
          targeting.get("geo_locations") instanceof ObjectNode g ? g : targeting.putObject("geo_locations");
      // Meta rejects a country plus radius areas inside it (overlap), so it's one or the other.
      geo.remove(List.of("custom_locations", "countries", "regions", "cities", "zips", "places"));
      if (edit.locations().isEmpty()) {
        geo.putArray("countries").add(fallbackCountry);
      } else {
        var arr = geo.putArray("custom_locations");
        for (Location l : edit.locations()) {
          ObjectNode o = arr.addObject();
          o.put("latitude", l.latitude());
          o.put("longitude", l.longitude());
          o.put("radius", l.radiusKm());
          o.put("distance_unit", "kilometer");
        }
      }
    }
    if (edit.ageMin() != null) targeting.put("age_min", edit.ageMin());
    if (edit.ageMax() != null) targeting.put("age_max", edit.ageMax());
    if (edit.touchesAge()) {
      int min = targeting.path("age_min").asInt(AGE_MIN);
      int max = targeting.path("age_max").asInt(AGE_MAX);
      if (min > AGE_MIN || max < AGE_MAX) {
        targeting.put("user_age_unknown", false);
        // Advantage+ audience only allows age_min 18-25 and age_max 65; a narrower age needs it off.
        targeting.putObject("targeting_automation").put("advantage_audience", 0);
      }
    }
    return targeting;
  }

  /** Areas and age as shown on the campaign page (radius converted to km). */
  static Map<String, Object> readAudience(JsonNode targeting, boolean housing) {
    Map<String, Object> a = new LinkedHashMap<>();
    List<Map<String, Object>> locs = new ArrayList<>();
    for (JsonNode l : targeting.path("geo_locations").path("custom_locations")) {
      double r = l.path("radius").asDouble();
      if ("mile".equalsIgnoreCase(l.path("distance_unit").asText())) r = r * 1.609344;
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("latitude", l.path("latitude").asDouble());
      m.put("longitude", l.path("longitude").asDouble());
      m.put("radius", Math.round(r * 10) / 10.0);
      locs.add(m);
    }
    a.put("locations", locs);
    List<String> countries = new ArrayList<>();
    targeting.path("geo_locations").path("countries").forEach(c -> countries.add(c.asText()));
    a.put("countries", countries);
    int ageMin = targeting.path("age_min").asInt(AGE_MIN);
    int ageMax = targeting.path("age_max").asInt(AGE_MAX);
    a.put("ageMin", ageMin);
    a.put("ageMax", ageMax);
    a.put("housing", housing);
    // Housing stays locked only while Meta still has the open 18–65+ range. A stored custom age
    // means this ad set already accepted the dealer's range.
    a.put("ageLocked", housing && ageMin <= AGE_MIN && ageMax >= AGE_MAX);
    return a;
  }

  static boolean isHousing(JsonNode campaign) {
    for (JsonNode c : campaign.path("special_ad_categories")) {
      if ("HOUSING".equalsIgnoreCase(c.asText())) return true;
    }
    return false;
  }

  /** Live view of one published campaign. Falls back to our saved copy if Meta can't be read. */
  /** Status saved on a campaign LeadOrbit no longer shows (deleted here or in Ads Manager). */
  public static final String DELETED = "deleted";

  /**
   * True when Meta says the object doesn't exist. Meta uses the same error for "no permission",
   * so callers confirm the ad account is still readable before treating it as deleted.
   */
  public static boolean isGone(String message) {
    if (message == null) return false;
    String m = message.toLowerCase(java.util.Locale.ROOT);
    return m.contains("subcode=33") || m.contains("does not exist");
  }

  /**
   * Deletes the campaign on Meta (its ad sets and ads go with it), then hides it in LeadOrbit.
   * Leads already received stay. If Meta says it is already gone and the ad account is still
   * readable, it was deleted in Ads Manager: LeadOrbit just catches up.
   *
   * @return true when Meta deleted it now, false when it was already gone (or a demo campaign)
   */
  public boolean delete(String orgId, String metaCampaignId) throws Exception {
    Map<String, Object> plan = requirePlan(orgId, metaCampaignId);
    String id = metaCampaignId.trim();
    MetaConnectionStore.Connection conn = connection(orgId);
    if (DELETED.equals(plan.get("status")) || isDemo(id, conn)) {
      leads.updateLaunchPlanStatus(orgId, id, DELETED);
      return false;
    }
    boolean deletedNow = true;
    try {
      graph.deleteObjectOrThrow(id, conn.accessToken());
    } catch (Exception e) {
      if (!isGone(e.getMessage()) || !accountReadable(conn)) {
        throw new IllegalStateException(
            "Meta couldn't delete this campaign, so nothing was changed. " + e.getMessage(), e);
      }
      deletedNow = false;
    }
    leads.updateLaunchPlanStatus(orgId, id, DELETED);
    return deletedNow;
  }

  private boolean accountReadable(MetaConnectionStore.Connection conn) {
    String act = conn.adAccountId();
    if (act == null || act.isBlank()) return false;
    try {
      graph.getObject(act.startsWith("act_") ? act : "act_" + act, conn.accessToken(), "id");
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  public Map<String, Object> details(String orgId, String metaCampaignId) {
    Map<String, Object> plan = requirePlan(orgId, metaCampaignId);
    if (DELETED.equals(plan.get("status"))) {
      throw new IllegalArgumentException("This campaign was deleted");
    }
    Map<String, Object> out = baseView(plan);
    MetaConnectionStore.Connection conn = connection(orgId);
    if (isDemo(metaCampaignId, conn)) {
      out.put("live", false);
      out.put("demo", true);
      return out;
    }
    out.put("demo", false);
    out.put("instagram", conn.igUsername() == null ? conn.igUserId() : conn.igUsername());
    out.put("adsManagerUrl", adsManagerUrl(conn.adAccountId(), metaCampaignId));
    try {
      String token = conn.accessToken();
      JsonNode campaign =
          graph.getObject(metaCampaignId, token, "name,status,effective_status,special_ad_categories");
      boolean housing = isHousing(campaign);
      out.put("name", campaign.path("name").asText(String.valueOf(plan.get("name"))));
      out.put("status", campaign.path("status").asText(null));
      out.put("effectiveStatus", campaign.path("effective_status").asText(null));

      String adsetId = str(plan.get("metaAdsetId"));
      if (adsetId != null) {
        JsonNode adset =
            graph.getObject(
                adsetId, token, "daily_budget,lifetime_budget,start_time,end_time,targeting");
        boolean lifetime = adset.path("lifetime_budget").asLong(0) > 0;
        long minor = lifetime ? adset.path("lifetime_budget").asLong() : adset.path("daily_budget").asLong();
        Map<String, Object> budget = new LinkedHashMap<>();
        budget.put("type", lifetime ? "lifetime" : "daily");
        budget.put("amount", minor / 100.0);
        budget.put("currency", plan.get("currency"));
        out.put("budget", budget);
        out.put("startTime", isoOrNull(adset.path("start_time")));
        out.put("endTime", isoOrNull(adset.path("end_time")));
        out.put("startEditable", startEditable(textOrNull(adset.path("start_time"))));
        out.put("placements", describePlacements(adset.path("targeting")));
        out.put("audience", readAudience(adset.path("targeting"), housing));
      }

      String adId = str(plan.get("metaAdId"));
      if (adId != null) {
        JsonNode ad =
            graph.getObject(
                adId,
                token,
                "status,effective_status,ad_review_feedback,preview_shareable_link,"
                    + "creative{id,object_story_spec,image_url,thumbnail_url}");
        Map<String, Object> adView = new LinkedHashMap<>();
        adView.put("status", textOrNull(ad.path("status")));
        adView.put("effectiveStatus", textOrNull(ad.path("effective_status")));
        adView.put("review", reviewMessages(ad.path("ad_review_feedback")));
        adView.put("previewUrl", textOrNull(ad.path("preview_shareable_link")));
        out.put("ad", adView);
        Map<String, Object> copy = readCopy(ad.path("creative").path("object_story_spec"), plan);
        // Uploaded images are referenced by image_hash, so the spec has no picture URL.
        if (copy.get("imageUrl") == null) {
          String img = textOrNull(ad.path("creative").path("image_url"));
          copy.put("imageUrl", img != null ? img : textOrNull(ad.path("creative").path("thumbnail_url")));
        }
        out.put("creative", copy);
      }
      if (conn.pageId() != null && !conn.pageId().isBlank()) {
        try {
          JsonNode page = graph.getObject(conn.pageId(), token, "name");
          out.put("pageName", textOrNull(page.path("name")));
        } catch (Exception ignored) {
          // Preview falls back to a generic Page name.
        }
      }
      out.put("live", true);
    } catch (Exception e) {
      out.put("live", false);
      out.put(
          "warning",
          "Showing the copy saved in LeadOrbit — Meta could not be read right now. "
              + (e.getMessage() == null ? "" : e.getMessage()));
    }
    return out;
  }

  /** Applies an edit on Meta (live) or locally (demo), then mirrors it into our record. */
  public Map<String, Object> update(String orgId, String metaCampaignId, Edit edit) throws Exception {
    Map<String, Object> plan = requirePlan(orgId, metaCampaignId);
    MetaConnectionStore.Connection conn = connection(orgId);
    List<String> changed = new ArrayList<>();
    boolean reReview = false;

    if (!isDemo(metaCampaignId, conn)) {
      String token = conn.accessToken();
      // Copy first: it's the step Meta is most likely to reject, before budget/name change.
      if (edit.touchesCopy()) {
        String adId = str(plan.get("metaAdId"));
        if (adId == null) {
          throw new IllegalStateException("This campaign has no ad on Meta to edit");
        }
        JsonNode ad = graph.getObject(adId, token, "creative{id,name,object_story_spec}");
        JsonNode spec = ad.path("creative").path("object_story_spec");
        if (!spec.isObject()) {
          throw new IllegalStateException("Meta did not return this ad's creative — edit it in Ads Manager");
        }
        ObjectNode newSpec = applyCopy((ObjectNode) spec.deepCopy(), edit);
        Map<String, Object> creativeBody = new LinkedHashMap<>();
        creativeBody.put("name", str(plan.get("name")) + " creative (edited " + Instant.now() + ")");
        creativeBody.put("object_story_spec", mapper.writeValueAsString(newSpec));
        String act = MetaIds.normalizeActId(conn.adAccountId());
        String creativeId = graph.createObject(act + "/adcreatives", token, creativeBody);
        graph.updateObject(adId, token, Map.of("creative", "{\"creative_id\":\"" + creativeId + "\"}"));
        changed.add("ad copy");
        reReview = true;
      }
      String adsetId = str(plan.get("metaAdsetId"));
      if (edit.touchesAdSet() && adsetId == null) {
        throw new IllegalStateException("This campaign has no ad set on Meta to edit");
      }
      if (edit.touchesAdSet()) {
        JsonNode adset =
            graph.getObject(adsetId, token, "daily_budget,lifetime_budget,start_time,end_time,targeting");
        boolean lifetime = adset.path("lifetime_budget").asLong(0) > 0;
        Map<String, Object> body = new LinkedHashMap<>();
        if (edit.startTime() != null) {
          if (!startEditable(textOrNull(adset.path("start_time")))) {
            throw new IllegalArgumentException(
                "This campaign has already started, so Meta doesn't allow changing its start date");
          }
          String end = edit.endTime() != null ? edit.endTime() : textOrNull(adset.path("end_time"));
          if (end != null && !parseInstant(end).isAfter(Instant.parse(edit.startTime()))) {
            throw new IllegalArgumentException("Start date must be before the end date");
          }
          body.put("start_time", edit.startTime());
          changed.add("start date");
        }
        if (edit.touchesTargeting()) {
          if (edit.touchesAge()) {
            JsonNode campaign = graph.getObject(metaCampaignId, token, "special_ad_categories");
            if (isHousing(campaign)) {
              int storedMin = adset.path("targeting").path("age_min").asInt(AGE_MIN);
              int storedMax = adset.path("targeting").path("age_max").asInt(AGE_MAX);
              if (storedMin <= AGE_MIN && storedMax >= AGE_MAX) {
                throw new IllegalArgumentException(
                    "Age can't be changed: this is a Housing ad, and Meta fixes housing ads to ages 18–65+");
              }
            }
          }
          ObjectNode targeting =
              adset.get("targeting") instanceof ObjectNode t ? t.deepCopy() : mapper.createObjectNode();
          applyTargeting(
              targeting, edit, MetaLaunchService.guessCountry(String.valueOf(plan.getOrDefault("geo", "IN"))));
          body.put("targeting", mapper.writeValueAsString(targeting));
          if (edit.locations() != null) changed.add("audience areas");
          if (edit.touchesAge()) changed.add("age range");
        }
        if (edit.budgetAmount() != null) {
          long minor = Math.max(100L, Math.round(edit.budgetAmount() * 100));
          body.put(lifetime ? "lifetime_budget" : "daily_budget", String.valueOf(minor));
          changed.add("budget");
        }
        if (edit.endTime() != null) {
          body.put("end_time", edit.endTime());
          changed.add("end date");
        }
        if (!body.isEmpty()) {
          graph.updateObject(adsetId, token, body);
        }
      }
      if (edit.name() != null && !edit.name().equals(plan.get("name"))) {
        graph.updateObject(metaCampaignId, token, Map.of("name", edit.name()));
        changed.add("name");
      }
    } else {
      if (edit.startTime() != null || edit.touchesTargeting()) {
        throw new IllegalArgumentException(
            "Start date, audience areas and age can only be changed on a real Meta campaign (this one is demo)");
      }
      if (edit.touchesCopy()) changed.add("ad copy");
      if (edit.budgetAmount() != null) changed.add("budget");
      if (edit.name() != null) changed.add("name");
    }

    leads.updateLaunchPlanDetails(
        orgId,
        metaCampaignId,
        edit.name(),
        edit.budgetAmount(),
        edit.primaryText(),
        edit.headline(),
        edit.landingPageUrl());

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("ok", true);
    out.put("changed", changed);
    out.put("reReview", reReview);
    out.put(
        "message",
        changed.isEmpty()
            ? "Nothing to change"
            : "Saved " + String.join(", ", changed) + (isDemo(metaCampaignId, conn) ? " (demo — local only)" : " on Meta")
                + (reReview ? ". Meta reviews edited ads again, usually within 24 hours." : "."));
    out.put("item", details(orgId, metaCampaignId));
    return out;
  }

  /** Rewrites the copy fields of an image (link_data) or video (video_data) story spec. */
  static ObjectNode applyCopy(ObjectNode spec, Edit edit) {
    // Older reads may carry the pre-v22 identity field; creates only accept instagram_user_id.
    if (spec.has("instagram_actor_id") && !spec.has("instagram_user_id")) {
      spec.set("instagram_user_id", spec.get("instagram_actor_id"));
    }
    spec.remove("instagram_actor_id");
    boolean video = spec.has("video_data");
    ObjectNode data = (ObjectNode) (video ? spec.get("video_data") : spec.get("link_data"));
    if (data == null) {
      throw new IllegalStateException("Only photo and video ads can be edited here — use Ads Manager");
    }
    if (edit.primaryText() != null) data.put("message", edit.primaryText());
    if (edit.headline() != null) data.put(video ? "title" : "name", edit.headline());
    if (edit.description() != null) {
      String key = video ? "link_description" : "description";
      if (edit.description().isBlank()) data.remove(key);
      else data.put(key, edit.description());
    }
    if (!video && edit.landingPageUrl() != null) data.put("link", edit.landingPageUrl());
    // An image is given by hash or URL, never both.
    if (data.hasNonNull("image_hash")) {
      data.remove(video ? "image_url" : "picture");
    }
    ObjectNode cta =
        data.get("call_to_action") instanceof ObjectNode c ? c : data.putObject("call_to_action");
    if (edit.callToAction() != null) cta.put("type", edit.callToAction());
    if (!cta.has("type")) cta.put("type", "SIGN_UP");
    ObjectNode value = cta.get("value") instanceof ObjectNode v ? v : cta.putObject("value");
    if (edit.landingPageUrl() != null) value.put("link", edit.landingPageUrl());
    else if (!value.has("link") && data.has("link")) value.put("link", data.get("link").asText());
    return spec;
  }

  static Map<String, Object> readCopy(JsonNode spec, Map<String, Object> plan) {
    Map<String, Object> copy = new LinkedHashMap<>();
    boolean video = spec.has("video_data");
    JsonNode data = video ? spec.path("video_data") : spec.path("link_data");
    copy.put("kind", video ? "video" : "image");
    copy.put("primaryText", textOr(data.path("message"), plan.get("primaryText")));
    copy.put("headline", textOr(data.path(video ? "title" : "name"), plan.get("headline")));
    copy.put("description", textOr(data.path(video ? "link_description" : "description"), ""));
    copy.put("callToAction", textOr(data.path("call_to_action").path("type"), "SIGN_UP"));
    copy.put(
        "landingPageUrl",
        textOr(
            video ? data.path("call_to_action").path("value").path("link") : data.path("link"),
            plan.get("landingPageUrl")));
    copy.put("imageUrl", textOrNull(data.path(video ? "image_url" : "picture")));
    return copy;
  }

  /** Meta allows a new start time only while the ad set hasn't started yet. */
  static boolean startEditable(String currentStart) {
    if (currentStart == null) return true;
    try {
      return parseInstant(currentStart).isAfter(Instant.now());
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  static String describePlacements(JsonNode targeting) {
    JsonNode platforms = targeting.path("publisher_platforms");
    if (!platforms.isArray() || platforms.isEmpty()) {
      return "Automatic (Meta chooses Facebook, Instagram and more)";
    }
    List<String> names = new ArrayList<>();
    for (JsonNode p : platforms) {
      String s = p.asText();
      names.add(s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1).replace('_', ' '));
    }
    return String.join(" + ", names) + (reelsOnly(targeting) ? " · Reels only" : "");
  }

  /** True when the ad set targets only Reels positions (wizard "Reels only"). */
  static boolean reelsOnly(JsonNode targeting) {
    JsonNode fb = targeting.path("facebook_positions");
    JsonNode ig = targeting.path("instagram_positions");
    boolean fbReels = fb.size() == 1 && "facebook_reels".equals(fb.get(0).asText());
    boolean igReels = ig.size() == 1 && "reels".equals(ig.get(0).asText());
    boolean fbOk = fb.isMissingNode() || fbReels;
    boolean igOk = ig.isMissingNode() || igReels;
    return (fbReels || igReels) && fbOk && igOk;
  }

  static List<String> reviewMessages(JsonNode feedback) {
    List<String> out = new ArrayList<>();
    if (feedback == null || !feedback.isObject()) return out;
    feedback.fields().forEachRemaining(
        e -> {
          JsonNode v = e.getValue();
          if (v.isObject()) {
            v.fields().forEachRemaining(x -> out.add(x.getKey() + ": " + x.getValue().asText()));
          } else {
            out.add(v.asText());
          }
        });
    return out;
  }

  static String adsManagerUrl(String adAccountId, String metaCampaignId) {
    if (adAccountId == null || adAccountId.isBlank()) return null;
    String act = adAccountId.trim().replaceFirst("^act_", "");
    return "https://adsmanager.facebook.com/adsmanager/manage/campaigns?act="
        + act
        + "&selected_campaign_ids="
        + metaCampaignId;
  }

  private Map<String, Object> baseView(Map<String, Object> plan) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("metaCampaignId", plan.get("metaCampaignId"));
    out.put("name", plan.get("name"));
    out.put("status", "active".equalsIgnoreCase(str(plan.get("status"))) ? "ACTIVE" : "PAUSED");
    out.put("localStatus", plan.get("status"));
    out.put("geo", plan.get("geo"));
    out.put("createdAt", plan.get("createdAt"));
    Map<String, Object> budget = new LinkedHashMap<>();
    budget.put("type", "daily");
    budget.put("amount", plan.get("budgetAmount"));
    budget.put("currency", plan.get("currency"));
    out.put("budget", budget);
    Map<String, Object> copy = new LinkedHashMap<>();
    copy.put("kind", "image");
    copy.put("primaryText", plan.get("primaryText"));
    copy.put("headline", plan.get("headline"));
    copy.put("description", "");
    copy.put("callToAction", "SIGN_UP");
    copy.put("landingPageUrl", plan.get("landingPageUrl"));
    out.put("creative", copy);
    out.put("landingPageUrl", plan.get("landingPageUrl"));
    return out;
  }

  private Map<String, Object> requirePlan(String orgId, String metaCampaignId) {
    if (metaCampaignId == null || metaCampaignId.isBlank()) {
      throw new IllegalArgumentException("Campaign id required");
    }
    // Scoped to the org: another org's campaign id is simply "not found".
    return leads
        .findLaunchPlan(orgId, metaCampaignId.trim())
        .orElseThrow(() -> new IllegalArgumentException("Campaign not found in this organization"));
  }

  private MetaConnectionStore.Connection connection(String orgId) {
    try {
      return connections.findSecrets(orgId).orElse(null);
    } catch (Exception e) {
      throw new IllegalStateException("Meta connection unreadable — reconnect Meta, then try again");
    }
  }

  private static boolean isDemo(String metaCampaignId, MetaConnectionStore.Connection conn) {
    if (metaCampaignId.startsWith("demo_")) return true;
    if (conn == null) {
      throw new IllegalStateException(
          "Meta is not connected for this organization — reconnect in Integrations → Meta");
    }
    return MetaDemoSupport.isDemoToken(conn.accessToken());
  }

  /** Graph times look like 2026-12-20T10:00:00+0530 (offset without a colon). */
  private static final java.time.format.DateTimeFormatter META_TIME =
      java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXX");

  static Instant parseInstant(String value) {
    try {
      return Instant.parse(value);
    } catch (Exception ignored) {
      // fall through
    }
    try {
      return OffsetDateTime.parse(value).toInstant();
    } catch (Exception ignored) {
      // fall through
    }
    try {
      return OffsetDateTime.parse(value, META_TIME).toInstant();
    } catch (Exception e) {
      throw new IllegalArgumentException("Date is not a valid date-time: " + value);
    }
  }

  /** Meta time → ISO-8601 instant for the browser (Safari can't parse "+0530"). */
  private static String isoOrNull(JsonNode n) {
    String t = textOrNull(n);
    if (t == null) return null;
    try {
      return parseInstant(t).toString();
    } catch (IllegalArgumentException e) {
      return t;
    }
  }

  private static String trimmed(Object v) {
    return v == null ? null : String.valueOf(v).trim();
  }

  private static String str(Object v) {
    if (v == null) return null;
    String s = String.valueOf(v);
    return s.isBlank() ? null : s;
  }

  private static String textOrNull(JsonNode n) {
    return n == null || n.isMissingNode() || n.isNull() || n.asText().isBlank() ? null : n.asText();
  }

  private static Object textOr(JsonNode n, Object fallback) {
    String t = textOrNull(n);
    return t != null ? t : fallback;
  }
}

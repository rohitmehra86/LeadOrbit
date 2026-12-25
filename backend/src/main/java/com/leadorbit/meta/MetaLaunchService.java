package com.leadorbit.meta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.leadorbit.config.AppProperties;
import com.leadorbit.media.CreativeMediaService;
import com.leadorbit.media.CreativeMediaService.MediaAsset;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import com.leadorbit.store.NotificationStore;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class MetaLaunchService {

  private static final Set<String> INDIA_GEO_HINTS =
      Set.of(
          "IN",
          "INDIA",
          "BHARAT",
          "PUNJAB",
          "HARYANA",
          "DELHI",
          "NCR",
          "MOHALI",
          "RAJPURA",
          "CHANDIGARH",
          "LUDHIANA",
          "AMRITSAR",
          "PATIALA",
          "JALANDHAR",
          "GURUGRAM",
          "GURGAON",
          "NOIDA",
          "MUMBAI",
          "PUNE",
          "BANGALORE",
          "BENGALURU",
          "HYDERABAD",
          "CHENNAI",
          "KOLKATA",
          "JAIPUR",
          "AHMEDABAD");

  private final MetaConnectionStore connections;
  private final LeadStore leads;
  private final MetaGraphClient graph;
  private final MetaOAuthService oauth;
  private final AppProperties app;
  private final CreativeMediaService media;
  private final NotificationStore notifications;

  /** How long launch waits for Meta to finish processing an uploaded ad video. */
  static final long VIDEO_READY_TIMEOUT_MS = 240_000L;

  private static final long VIDEO_POLL_MS = 4_000L;

  public MetaLaunchService(
      MetaConnectionStore connections,
      LeadStore leads,
      MetaGraphClient graph,
      MetaOAuthService oauth,
      AppProperties app,
      CreativeMediaService media,
      NotificationStore notifications) {
    this.connections = connections;
    this.leads = leads;
    this.graph = graph;
    this.oauth = oauth;
    this.app = app;
    this.media = media;
    this.notifications = notifications;
  }

  /** In-app "your campaign is on Meta" notice for every org member. Never fails the launch. */
  private void notifyPublished(String orgId, String name, String metaCampaignId, boolean demo) {
    if (notifications == null) return;
    try {
      notifications.notifyOrg(
          orgId,
          "campaign",
          demo ? "Campaign saved (demo)" : "Campaign published to Meta (paused)",
          "\"" + name + "\" " + (demo ? "was saved in demo mode — no live ads." : "is on Meta (ID " + metaCampaignId + "). It spends nothing until you activate it in Campaigns."));
    } catch (Exception ignored) {
      // Notifications are best-effort.
    }
  }

  public Map<String, Object> prepare(String orgId, Map<String, Object> input) {
    String name = str(input.get("name"), "Lead campaign");
    String geo = str(input.get("geo"), "IN");
    double budget =
        input.get("budgetAmount") instanceof Number n
            ? n.doubleValue()
            : Double.parseDouble(str(input.get("budgetAmount"), "100"));

    String templateId = str(input.get("templateId"), "local_proof");
    Map<String, String> fromTemplate = CreativeTemplates.apply(templateId, name, geo);

    String headline = firstNonBlank(str(input.get("headline"), null), fromTemplate.get("headline"));
    String primary =
        firstNonBlank(str(input.get("primaryText"), null), fromTemplate.get("primaryText"));
    String description =
        firstNonBlank(str(input.get("description"), null), fromTemplate.get("description"));
    String cta =
        CreativeTemplates.normalizeCta(
            firstNonBlank(str(input.get("callToAction"), null), fromTemplate.get("callToAction")));
    String imageUrl = str(input.get("imageUrl"), null);
    String imageBase64 = str(input.get("imageBase64"), null);
    String imageName = str(input.get("imageName"), "ad-creative.jpg");

    // Preview placeholder stays UI-only. Meta needs a real photo upload or public JPG/PNG URL.
    String slug =
        name.toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-|-$", "");
    if (slug.isBlank()) {
      slug = "offer";
    }
    String localCampaignId = UUID.randomUUID().toString();
    LeadStore.LandingPage page =
        leads.upsertLandingPage(orgId, localCampaignId, slug, name, headline, primary);
    // Thank-you screen "Chat on WhatsApp" button (cleared when no valid number was given).
    leads.setLandingWhatsApp(orgId, page.slug(), str(input.get("whatsappNumber"), null));
    String landingUrl = app.appUrl() + "/p/" + orgId + "/" + page.slug();

    Map<String, Object> plan = new LinkedHashMap<>();
    plan.put("id", UUID.randomUUID().toString());
    plan.put("network", "meta");
    plan.put("name", name);
    plan.put("objective", "OUTCOME_LEADS");
    plan.put("geo", geo);
    plan.put(
        "budgetType", "lifetime".equals(str(input.get("budgetType"), "daily")) ? "lifetime" : "daily");
    // Schedule (IST date + "HH:MM"), applied to the ad set at approve time.
    for (String k : List.of("startDate", "startTime", "endDate", "endTime")) {
      String v = str(input.get(k), null);
      if (v != null) {
        plan.put(k, v);
      }
    }
    plan.put("budgetAmount", budget);
    plan.put("currency", "INR");
    plan.put("primaryText", primary);
    plan.put("headline", headline);
    plan.put("description", description);
    plan.put("callToAction", cta);
    plan.put("templateId", fromTemplate.get("templateId"));
    plan.put("templateName", fromTemplate.get("templateName"));
    plan.put("imageUrl", imageUrl);
    if (imageBase64 != null && !imageBase64.isBlank()) {
      // Keep for approve upload; strip data-URL prefix if present
      plan.put("imageBase64", stripDataUrl(imageBase64));
      plan.put("imageName", imageName);
    }
    // Customer-uploaded creative (wizard Option 1). Only asset ids travel in the plan; bytes are
    // fetched at approve time so large blobs never land in stored proposals.
    String creativeMediaType = str(input.get("creativeMediaType"), null);
    if (creativeMediaType != null) {
      plan.put("creativeMediaType", creativeMediaType);
      plan.put("creativeMediaId", str(input.get("creativeMediaId"), null));
      plan.put("creativeThumbnailId", str(input.get("creativeThumbnailId"), null));
      if ("video".equals(creativeMediaType) && "reels".equals(str(input.get("placementMode"), ""))) {
        plan.put("placementMode", "reels");
      }
      // Photo ads: up to 2 more designs (one ad each, Meta favours the best) and 9:16 Stories
      // versions lined up with the designs (main first).
      if (CreativeMediaService.KIND_IMAGE.equals(creativeMediaType)) {
        List<String> alternates =
            MetaAdVariants.ids(input.get("creativeAlternateIds"), MetaAdVariants.MAX_DESIGNS - 1, false);
        if (!alternates.isEmpty()) {
          plan.put("creativeAlternateIds", alternates);
        }
        List<String> stories =
            MetaAdVariants.ids(input.get("creativeStoryIds"), MetaAdVariants.MAX_DESIGNS, true);
        if (stories.stream().anyMatch(s -> !s.isBlank())) {
          plan.put("creativeStoryIds", stories);
        }
      }
    }
    // Where leads go: our landing page (website lead ads) or a WhatsApp chat (click-to-WhatsApp).
    if (MetaInstantForms.DESTINATION.equals(str(input.get("leadDestination"), ""))) {
      plan.put("leadDestination", MetaInstantForms.DESTINATION);
      plan.put("formLanguage", str(input.get("language"), "English"));
      String wa = LeadStore.normalizeWhatsApp(str(input.get("whatsappNumber"), null));
      if (wa != null) {
        plan.put("whatsappNumber", wa);
      }
    }
    if (MetaWhatsAppAds.DESTINATION.equals(str(input.get("leadDestination"), ""))) {
      plan.put("leadDestination", MetaWhatsAppAds.DESTINATION);
      plan.put("whatsappGreeting", MetaWhatsAppAds.greeting(str(input.get("whatsappGreeting"), null), name));
      plan.put("whatsappQuestions", MetaWhatsAppAds.questions(input.get("whatsappQuestions")));
    }
    plan.put("landingPageUrl", landingUrl);
    plan.put("localCampaignId", localCampaignId);
    plan.put("slug", page.slug());
    plan.put("status", "prepared");
    // Keep map targeting on the prepared plan. Approve reads plan.metaTargeting; dropping it
    // here would silently widen a local campaign to the whole country.
    if (input.get("metaTargeting") instanceof Map<?, ?> targeting) {
      plan.put("metaTargeting", targeting);
    }
    if (input.get("housingSpecialAdCategory") != null) {
      plan.put("housingSpecialAdCategory", input.get("housingSpecialAdCategory"));
    }
    MetaAudienceTargeting.copyOnto(plan, input);
    return plan;
  }

  private static final Logger log = LoggerFactory.getLogger(MetaLaunchService.class);

  /** Supported Advantage+ Creative enhancements only — not a prompt-to-image API. */
  static final String ADVANTAGE_PLUS_SPEC =
      "{\"creative_features_spec\":{"
          + "\"text_optimizations\":{\"enroll_status\":\"OPT_IN\"},"
          + "\"image_uncrop\":{\"enroll_status\":\"OPT_IN\"},"
          + "\"inline_comment\":{\"enroll_status\":\"OPT_IN\"}"
          + "}}";

  static final java.time.ZoneOffset IST = java.time.ZoneOffset.ofHoursMinutes(5, 30);

  /** Ad set budget kind and ISO-8601 start/end (null = start on activation / run until paused). */
  record AdSetSchedule(boolean lifetime, String startTime, String endTime) {}

  /**
   * Builds the ad set schedule from the wizard's IST date + "HH:MM" fields. A start in the past is
   * omitted (Meta starts on activation). Throws IllegalStateException (→ 409 with message) for
   * schedules Meta would reject, before anything is created.
   */
  static AdSetSchedule adSetSchedule(Map<String, Object> plan, java.time.Instant now) {
    boolean lifetime = "lifetime".equals(str(plan.get("budgetType"), "daily"));
    java.time.OffsetDateTime start =
        istDateTime(str(plan.get("startDate"), null), str(plan.get("startTime"), "09:00"), "start");
    java.time.OffsetDateTime end =
        istDateTime(str(plan.get("endDate"), null), str(plan.get("endTime"), "21:00"), "end");
    if (end == null && lifetime) {
      throw new IllegalStateException("A lifetime budget needs an end date");
    }
    java.time.Instant effectiveStart =
        start == null || !start.toInstant().isAfter(now) ? now : start.toInstant();
    if (end != null) {
      if (!end.toInstant().isAfter(now)) {
        throw new IllegalStateException("The campaign end time has already passed. Pick a later end date.");
      }
      long minutes = java.time.Duration.between(effectiveStart, end.toInstant()).toMinutes();
      // Meta: daily_budget is "allowed only for ad sets with a duration ... longer than 24 hours".
      if (!lifetime && minutes <= 24 * 60) {
        throw new IllegalStateException(
            "With a daily budget the campaign must run for more than 24 hours. Move the end later, clear the end date, or use a lifetime budget.");
      }
      if (minutes < 60) {
        throw new IllegalStateException("The campaign must run for at least 1 hour. Move the end time later.");
      }
    }
    java.time.format.DateTimeFormatter iso = java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME;
    String startIso = start != null && start.toInstant().isAfter(now) ? start.format(iso) : null;
    return new AdSetSchedule(lifetime, startIso, end == null ? null : end.format(iso));
  }

  private static java.time.OffsetDateTime istDateTime(String date, String time, String which) {
    if (date == null) {
      return null;
    }
    try {
      return java.time.LocalDateTime.of(
              java.time.LocalDate.parse(date), java.time.LocalTime.parse(time))
          .atOffset(IST);
    } catch (java.time.format.DateTimeParseException e) {
      throw new IllegalStateException("Invalid campaign " + which + " date or time");
    }
  }

  public Map<String, Object> approve(String orgId, Map<String, Object> plan) throws Exception {
    var pub = connections.toPublic(orgId);
    if (pub.tokenUnreadable()) {
      throw new IllegalStateException(
          "Meta tokens cannot be read — open Integrations → Meta and use Disconnect & reconnect Meta, then publish again");
    }
    MetaConnectionStore.Connection conn;
    try {
      conn =
          connections
              .findSecrets(orgId)
              .orElseThrow(
                  () ->
                      new IllegalStateException(
                          "Connect Meta for this organization first (Integrations → Meta → Connect Meta Account), then publish"));
    } catch (IllegalStateException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalStateException(
          "Meta connection unreadable — Disconnect & reconnect Meta, then publish again");
    }
    if (conn.adAccountId() == null || conn.pageId() == null) {
      throw new IllegalStateException("Select ad account and Page in Connect Meta");
    }
    boolean whatsapp = MetaWhatsAppAds.DESTINATION.equals(str(plan.get("leadDestination"), ""));
    boolean instantForm = MetaInstantForms.DESTINATION.equals(str(plan.get("leadDestination"), ""));
    // WhatsApp and Instant Form ads count chats / form submissions on Meta, so they need no Pixel.
    if (!whatsapp && !instantForm && (conn.pixelId() == null || conn.pixelId().isBlank())) {
      throw new IllegalStateException("Save a Pixel in Connect Meta for website lead ads");
    }
    // Validate the schedule before anything is created in the ad account.
    AdSetSchedule schedule = adSetSchedule(plan, java.time.Instant.now());

    if (MetaDemoSupport.isDemoToken(conn.accessToken())) {
      // Isolated local/demo only — production validator forbids demo mode + tokens.
      String name = String.valueOf(plan.get("name"));
      String landing = String.valueOf(plan.get("landingPageUrl"));
      String campaignId = "demo_camp_" + System.currentTimeMillis();
      String adsetId = "demo_adset_" + System.currentTimeMillis();
      String adId = "demo_ad_" + System.currentTimeMillis();
      Map<String, Object> saved = new LinkedHashMap<>(plan);
      saved.remove("imageBase64");
      saved.put("orgId", orgId);
      saved.put("metaCampaignId", campaignId);
      saved.put("metaAdsetId", adsetId);
      saved.put("metaAdId", adId);
      saved.put("status", "demo_paused");
      // Still verify the creative belongs to this org so demo mirrors production authorization.
      CreativeAssets demoAssets = resolveCreativeAssets(orgId, plan);
      if (demoAssets.image() != null) {
        resolveImageDesigns(orgId, plan, demoAssets.image());
      }
      leads.saveLaunchPlan(saved);
      Map<String, Object> result = new LinkedHashMap<>();
      result.put("status", "demo_paused");
      result.put("creativeMediaType", plan.get("creativeMediaType"));
      result.put("demoMode", true);
      result.put("meta_created", false);
      result.put("metaCampaignId", campaignId);
      result.put("metaAdsetId", adsetId);
      result.put("metaAdId", adId);
      result.put("campaign_id", campaignId);
      result.put("adset_id", adsetId);
      result.put("ad_id", adId);
      result.put("landingPageUrl", landing);
      result.put("name", name);
      result.put(
          "detail",
          "Demo only — no live Meta ads. Customer production uses their own Ad Account (Meta bills them).");
      result.put(
          "billingNotice",
          "Your advertising campaigns run through your own Meta Ad Account. Meta bills your account directly. LeadOrbit does not collect your advertising spend.");
      notifyPublished(orgId, name, campaignId, true);
      return result;
    }

    // Always the org's connected customer Ad Account — never a global LeadOrbit act_*.
    String act = MetaIds.normalizeActId(conn.adAccountId());
    String name = String.valueOf(plan.get("name"));
    String geo = String.valueOf(plan.getOrDefault("geo", "IN"));
    double budget =
        plan.get("budgetAmount") instanceof Number n
            ? n.doubleValue()
            : Double.parseDouble(String.valueOf(plan.getOrDefault("budgetAmount", 100)));
    String landing = String.valueOf(plan.get("landingPageUrl"));
    String primary = String.valueOf(plan.get("primaryText"));
    String headline = String.valueOf(plan.get("headline"));
    String description = str(plan.get("description"), "");
    String cta = CreativeTemplates.normalizeCta(str(plan.get("callToAction"), "SIGN_UP"));
    String imageUrl = str(plan.get("imageUrl"), null);
    String imageBase64 = str(plan.get("imageBase64"), null);
    String imageName = str(plan.get("imageName"), "ad-creative.jpg");

    String country = guessCountry(geo);
    long budgetMinor = Math.max(100L, Math.round(budget * 100));

    // Upload customer media FIRST: if Meta rejects or can't process it, nothing has been created
    // in the ad account yet (no orphan PAUSED campaigns).
    CreativeAssets assets = resolveCreativeAssets(orgId, plan);
    // Checked before anything exists in the ad account: every design must belong to this org.
    List<ImageDesign> designs =
        assets.image() != null ? resolveImageDesigns(orgId, plan, assets.image()) : List.of();
    // "Reels only" (wizard, videos only): Facebook + Instagram Reels; Meta's Reels rules enforced.
    boolean reelsOnly = "reels".equals(str(plan.get("placementMode"), "")) && assets.video() != null;
    String videoId = null;
    String videoThumbHash = null;
    String videoThumbUrl = null;
    if (assets.image() != null) {
      imageBase64 = Base64.getEncoder().encodeToString(media.readBytes(assets.image()));
      imageName = assets.image().fileName();
      imageUrl = null;
    } else if (assets.video() != null) {
      String fileUrl = media.signedUrl(assets.video(), 2 * 3600);
      if (!fileUrl.startsWith("http")) {
        throw new IllegalStateException(
            "Video ads need Supabase Storage so Meta can download the file. Local-only uploads"
                + " work for preview but cannot be sent to Meta.");
      }
      videoId = graph.uploadAdVideoFromUrl(act, conn.accessToken(), fileUrl, name + " video");
      if (assets.thumbnail() != null) {
        videoThumbHash =
            graph.uploadAdImage(
                act,
                conn.accessToken(),
                Base64.getEncoder().encodeToString(media.readBytes(assets.thumbnail())),
                assets.thumbnail().fileName());
      }
      waitForVideoReady(videoId, conn.accessToken());
      if (reelsOnly) {
        // Meta's Reels rules, on Meta's own measurement (the browser's can be missing or forged).
        // Nothing exists in the ad account yet apart from this library video.
        String videoForCheck = videoId;
        graph
            .getVideoShape(videoForCheck, conn.accessToken())
            .flatMap(s -> MetaReelsRules.videoProblem(s.width(), s.height(), s.lengthSec()))
            .ifPresent(
                msg -> {
                  throw new IllegalArgumentException(msg);
                });
      }
      if (videoThumbHash == null) {
        videoThumbUrl =
            graph
                .getPreferredVideoThumbnail(videoId, conn.accessToken())
                .orElseThrow(
                    () ->
                        new IllegalStateException(
                            "Meta did not return a thumbnail for the video. Re-upload it from the"
                                + " wizard so a cover image is captured."));
      }
    }

    // Instant Form ads: create the form before the campaign, so a refusal (e.g. Lead Ads terms not
    // accepted for the Page) leaves nothing behind in the ad account.
    String leadFormId = null;
    if (instantForm) {
      leadFormId = createInstantForm(orgId, conn, plan, name, landing);
    }

    // Real-estate campaigns must declare Housing Special Ad Category (Meta policy).
    boolean housingCategory =
        !"false".equalsIgnoreCase(str(plan.get("housingSpecialAdCategory"), "true"));
    Map<String, Object> campaignBody = new LinkedHashMap<>();
    campaignBody.put("name", name);
    campaignBody.put("objective", "OUTCOME_LEADS");
    campaignBody.put("status", "PAUSED");
    campaignBody.put(
        "special_ad_categories",
        housingCategory ? "[\"HOUSING\"]" : "[]");
    campaignBody.put("is_adset_budget_sharing_enabled", "false");
    String campaignId = graph.createObject(act + "/campaigns", conn.accessToken(), campaignBody);

    if (MetaAudienceTargeting.incomeLookupAllowed(
        housingCategory, country, str(plan.get("incomeBracket"), "all"))) {
      String incomeId = lookupIndiaIncomeId(conn.accessToken(), str(plan.get("incomeBracket"), "all"));
      if (incomeId != null) {
        plan.put("incomeTargetingId", incomeId);
      }
    }
    String baseTargeting = buildTargetingJson(plan, country, housingCategory);
    // WhatsApp ads: let Meta pick placements that support a WhatsApp button (naming whole
    // platforms could include positions Meta rejects for this destination). Reels only still applies.
    String targetingJson =
        whatsapp && !reelsOnly
            ? baseTargeting
            : withPlacements(baseTargeting, conn.igUserId(), reelsOnly);

    Map<String, Object> adsetBody = new LinkedHashMap<>();
    adsetBody.put("name", name + " - " + geo);
    adsetBody.put("campaign_id", campaignId);
    adsetBody.put("billing_event", "IMPRESSIONS");
    // Meta: OUTCOME_LEADS + destination WHATSAPP allows only the CONVERSATIONS goal.
    adsetBody.put(
        "optimization_goal",
        whatsapp ? "CONVERSATIONS" : instantForm ? "LEAD_GENERATION" : "OFFSITE_CONVERSIONS");
    adsetBody.put("bid_strategy", "LOWEST_COST_WITHOUT_CAP");
    // Meta: lifetime budgets need end_time; the amount is spread across the schedule.
    adsetBody.put(schedule.lifetime() ? "lifetime_budget" : "daily_budget", String.valueOf(budgetMinor));
    if (schedule.startTime() != null) {
      adsetBody.put("start_time", schedule.startTime());
    }
    if (schedule.endTime() != null) {
      adsetBody.put("end_time", schedule.endTime());
    }
    adsetBody.put("status", "PAUSED");
    adsetBody.put("destination_type", whatsapp ? "WHATSAPP" : instantForm ? "ON_AD" : "WEBSITE");
    adsetBody.put("targeting", targetingJson);
    adsetBody.put(
        "promoted_object",
        whatsapp || instantForm
            ? "{\"page_id\":\"" + escapeJson(conn.pageId()) + "\"}"
            : "{\"pixel_id\":\""
                + escapeJson(conn.pixelId())
                + "\",\"custom_event_type\":\"LEAD\"}");
    String adsetId;
    String imageHash = null;
    String adId;
    List<String> adIds = new java.util.ArrayList<>();
    boolean storiesUsed = false;
    boolean storiesRefused = false;
    // Anything failing after the campaign exists would leave an empty PAUSED campaign in the
    // customer's ad account (one per retry). Roll it back so a retry starts clean.
    try {
    adsetId =
        createAdSetSendingAge(
            act, campaignId, conn.accessToken(), adsetBody, plan, country, housingCategory);
    assertAdSetHonorsAge(
        adsetId, campaignId, conn.accessToken(), plan, country, housingCategory);

    String welcome =
        whatsapp
            ? MetaWhatsAppAds.welcomeMessage(
                str(plan.get("whatsappGreeting"), ""),
                MetaWhatsAppAds.questions(plan.get("whatsappQuestions")))
            : null;
    boolean advantagePlus =
        Boolean.TRUE.equals(plan.get("advantagePlusCreative"))
            || "true".equalsIgnoreCase(str(plan.get("advantagePlusCreative"), "false"));

    if (videoId == null) {
      // Photo ads: one ad per design in this ad set; Meta then favours the design that performs.
      int count = Math.max(1, designs.size());
      for (int i = 0; i < count; i++) {
        ImageDesign design = designs.isEmpty() ? null : designs.get(i);
        String feedBase64 =
            design == null || i == 0
                ? imageBase64
                : Base64.getEncoder().encodeToString(media.readBytes(design.feed()));
        String feedName = design == null ? imageName : design.feed().fileName();
        String hash =
            feedBase64 != null && !feedBase64.isBlank()
                ? graph.uploadAdImage(act, conn.accessToken(), feedBase64, feedName)
                : null;
        if (i == 0) {
          imageHash = hash;
        }
        String creativeId = null;
        // Website lead ads: 9:16 image in Stories via placement rules (documented for website
        // destinations only). If Meta refuses, fall back to the plain ad for every design.
        if (!whatsapp && !instantForm && !storiesRefused && hash != null && design != null
            && design.story() != null) {
          try {
            String storyHash =
                graph.uploadAdImage(
                    act,
                    conn.accessToken(),
                    Base64.getEncoder().encodeToString(media.readBytes(design.story())),
                    design.story().fileName());
            Map<String, Object> pac = new LinkedHashMap<>();
            pac.put("name", name + " creative" + MetaAdVariants.suffix(i));
            pac.put("object_story_spec", MetaAdVariants.identitySpec(conn.pageId(), conn.igUserId()));
            pac.put(
                "asset_feed_spec",
                MetaAdVariants.storiesAssetFeedSpec(
                    primary, headline, description, cta, landing, hash, storyHash));
            creativeId = graph.createObject(act + "/adcreatives", conn.accessToken(), pac);
            storiesUsed = true;
          } catch (Exception e) {
            storiesRefused = true;
            log.warn("Stories version not accepted by Meta; using the feed design everywhere: {}", e.getMessage());
          }
        }
        if (creativeId == null) {
          Map<String, Object> body = new LinkedHashMap<>();
          body.put("name", name + " creative" + MetaAdVariants.suffix(i));
          String linkData =
              whatsapp
                  ? MetaWhatsAppAds.linkData(primary, headline, description, hash, imageUrl, welcome)
                  : instantForm
                      ? MetaInstantForms.linkData(
                          primary, headline, description, cta, hash, imageUrl, leadFormId)
                      : buildLinkData(landing, primary, headline, description, cta, hash, imageUrl);
          body.put("object_story_spec", objectStorySpec(conn.pageId(), conn.igUserId(), "link_data", linkData));
          if (advantagePlus) {
            body.put("degrees_of_freedom_spec", ADVANTAGE_PLUS_SPEC);
          }
          creativeId = graph.createObject(act + "/adcreatives", conn.accessToken(), body);
        }
        adIds.add(
            graph.createObject(
                act + "/ads",
                conn.accessToken(),
                Map.of(
                    "name",
                    name + " ad" + MetaAdVariants.suffix(i),
                    "adset_id",
                    adsetId,
                    "creative",
                    "{\"creative_id\":\"" + creativeId + "\"}",
                    "status",
                    "PAUSED")));
      }
      adId = adIds.get(0);
    } else {
      // Video ads: one ad (unchanged).
      Map<String, Object> creativeBody = new LinkedHashMap<>();
      creativeBody.put("name", name + " creative");
      String videoData =
          whatsapp
              ? MetaWhatsAppAds.videoData(
                  primary, headline, description, videoId, videoThumbHash, videoThumbUrl, welcome)
              : instantForm
                  ? MetaInstantForms.videoData(
                      primary, headline, description, cta, videoId, videoThumbHash, videoThumbUrl, leadFormId)
                  : buildVideoData(
                  landing, primary, headline, description, cta, videoId, videoThumbHash, videoThumbUrl);
      creativeBody.put(
          "object_story_spec",
          objectStorySpec(conn.pageId(), conn.igUserId(), "video_data", videoData));
      if (advantagePlus) {
        creativeBody.put("degrees_of_freedom_spec", ADVANTAGE_PLUS_SPEC);
      }
      String creativeId = graph.createObject(act + "/adcreatives", conn.accessToken(), creativeBody);
      adId =
          graph.createObject(
              act + "/ads",
              conn.accessToken(),
              Map.of(
                  "name",
                  name + " ad",
                  "adset_id",
                  adsetId,
                  "creative",
                  "{\"creative_id\":\"" + creativeId + "\"}",
                  "status",
                  "PAUSED"));
      adIds.add(adId);
    }
    } catch (Exception e) {
      if (!graph.deleteObject(campaignId, conn.accessToken())) {
        throw new IllegalStateException(
            e.getMessage()
                + " — Note: an empty paused campaign may remain in Ads Manager (ID "
                + campaignId
                + "). You can delete it there.",
            e);
      }
      throw e;
    }

    Map<String, Object> saved = new LinkedHashMap<>(plan);
    saved.remove("imageBase64"); // don't persist large blobs
    saved.put("orgId", orgId);
    saved.put("metaCampaignId", campaignId);
    saved.put("metaAdsetId", adsetId);
    saved.put("metaAdId", adId);
    saved.put("metaAdIds", adIds);
    saved.put("metaImageHash", imageHash);
    saved.put("metaVideoId", videoId);
    saved.put("metaLeadFormId", leadFormId);
    saved.put("status", "created_paused");
    leads.saveLaunchPlan(saved);

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("status", "created_paused");
    result.put("meta_created", true);
    result.put(
        "detail",
        "Meta created PAUSED campaign_id="
            + campaignId
            + " adset_id="
            + adsetId
            + " ad_id="
            + adId
            + (videoId != null
                ? " with uploaded video"
                : imageHash != null
                    ? " with uploaded photo"
                    : imageUrl != null ? " with image URL" : "")
            + ". Confirm in Ads Manager (filter PAUSED).");
    result.put("campaign_id", campaignId);
    result.put("adset_id", adsetId);
    result.put("ad_id", adId);
    result.put("metaAdIds", adIds);
    // Designs Meta will test (one ad each) and whether Stories got the 9:16 version.
    result.put("designs", adIds.size());
    result.put("storiesVersion", storiesUsed);
    result.put("metaCampaignId", campaignId);
    result.put("metaAdsetId", adsetId);
    result.put("metaAdId", adId);
    result.put("name", name);
    result.put(
        "placements",
        whatsapp && !reelsOnly
            ? "Automatic (Meta chooses)"
            : conn.igUserId() != null && !conn.igUserId().isBlank()
                ? "Facebook + Instagram"
                : "Automatic (Meta chooses)");
    result.put(
        "leadDestination",
        whatsapp ? MetaWhatsAppAds.DESTINATION : instantForm ? MetaInstantForms.DESTINATION : "website");
    if (leadFormId != null) {
      result.put("metaLeadFormId", leadFormId);
    }
    result.put("instagram", conn.igUsername() == null ? conn.igUserId() : conn.igUsername());
    String actNumber = act.replaceFirst("^act_", "");
    result.put(
        "adsManagerUrl",
        "https://adsmanager.facebook.com/adsmanager/manage/campaigns?act="
            + actNumber
            + "&selected_campaign_ids="
            + campaignId);
    result.put(
        "meta",
        Map.of(
            "campaign_id",
            campaignId,
            "adset_id",
            adsetId,
            "ad_id",
            adId,
            "image_hash",
            imageHash == null ? "" : imageHash,
            "video_id",
            videoId == null ? "" : videoId));
    result.put(
        "local",
        Map.of("campaign_id", plan.get("localCampaignId"), "status", "paused"));
    result.put("setupHints", oauth.setupHints());
    result.put(
        "present",
        Map.of(
            "ORG_META_CONNECTION",
            true,
            "ORG_META_PIXEL",
            true,
            "ORG_META_LEAD_FORM",
            conn.leadGenFormId() != null));
    result.put("landingPageUrl", landing);
    notifyPublished(orgId, name, campaignId, false);
    return result;
  }

  /**
   * Explicit activation / pause / resume. Activation requires {@code confirmActivate=true} so
   * campaigns never leave PAUSED accidentally.
   */
  public Map<String, Object> setCampaignStatus(
      String orgId, String metaCampaignId, String status, boolean confirmActivate)
      throws Exception {
    if (metaCampaignId == null || metaCampaignId.isBlank() || metaCampaignId.startsWith("demo_")) {
      throw new IllegalArgumentException("Valid Meta campaign id required");
    }
    String normalized = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
    if (!List.of("PAUSED", "ACTIVE").contains(normalized)) {
      throw new IllegalArgumentException("status must be PAUSED or ACTIVE");
    }
    if ("ACTIVE".equals(normalized) && !confirmActivate) {
      throw new IllegalArgumentException(
          "confirmActivate=true is required to activate a campaign (explicit customer approval)");
    }
    MetaConnectionStore.Connection conn =
        connections
            .findSecrets(orgId)
            .orElseThrow(() -> new IllegalStateException("Meta not connected"));
    if ("ACTIVE".equals(normalized)) {
      // The ad set and ad are created PAUSED too; a campaign switched on alone never delivers.
      // Turn them on first so the campaign is the single switch that controls spend.
      var plan = leads.findLaunchPlan(orgId, metaCampaignId).orElse(Map.of());
      String adsetId = str(plan.get("metaAdsetId"), null);
      java.util.LinkedHashSet<String> ads = new java.util.LinkedHashSet<>();
      String savedAd = str(plan.get("metaAdId"), null);
      if (savedAd != null) {
        ads.add(savedAd);
      }
      if (adsetId != null) {
        graph.updateObject(adsetId, conn.accessToken(), Map.of("status", "ACTIVE"));
        // Photo campaigns can have up to 3 ads (one per design); only the first id is stored,
        // so ask Meta for all ads in the ad set.
        try {
          ads.addAll(MetaAdVariants.adIdsFrom(graph.getObject(adsetId, conn.accessToken(), "ads.limit(25){id}")));
        } catch (Exception e) {
          log.warn("Could not list ads in ad set {}; activating the saved ad only: {}", adsetId, e.getMessage());
        }
      }
      for (String ad : ads) {
        graph.updateObject(ad, conn.accessToken(), Map.of("status", "ACTIVE"));
      }
    }
    // Pausing only the campaign is enough to stop all spend underneath it.
    graph.updateObject(
        metaCampaignId, conn.accessToken(), Map.of("status", normalized));
    leads.updateLaunchPlanStatus(
        orgId, metaCampaignId, "ACTIVE".equals(normalized) ? "active" : "paused");
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("ok", true);
    out.put("metaCampaignId", metaCampaignId);
    out.put("status", normalized);
    out.put(
        "note",
        "ACTIVE".equals(normalized)
            ? "Campaign activated after explicit approval"
            : "Campaign paused");
    return out;
  }

  /** Creates this campaign's Instant Form on the customer's Page and returns its id. */
  private String createInstantForm(
      String orgId, MetaConnectionStore.Connection conn, Map<String, Object> plan, String name, String landing)
      throws Exception {
    String pageToken = connections.findPageAccessToken(orgId).orElse(null);
    if (pageToken == null || pageToken.isBlank()) {
      pageToken = graph.resolvePageAccessToken(conn.accessToken(), conn.pageId()).orElse(null);
    }
    if (pageToken == null || pageToken.isBlank()) {
      throw new IllegalStateException(
          "Instant Forms need Page access. Open Integrations → Meta and reconnect, then publish again");
    }
    String formName =
        name + " form " + java.time.LocalDate.now(IST) + " " + UUID.randomUUID().toString().substring(0, 4);
    Map<String, Object> body =
        MetaInstantForms.formBody(
            formName,
            name,
            str(plan.get("formLanguage"), "English"),
            app.appUrl() + "/privacy",
            str(plan.get("whatsappNumber"), null),
            landing);
    // Meta's errors pass through as-is; MetaLaunchProblem explains them (e.g. Lead Ads terms).
    return graph.createObject(conn.pageId() + "/leadgen_forms", pageToken, body);
  }

  record CreativeAssets(MediaAsset image, MediaAsset video, MediaAsset thumbnail) {}

  /** One photo design: the 4:5 feed image and, optionally, its 9:16 Stories version. */
  record ImageDesign(MediaAsset feed, MediaAsset story) {}

  /**
   * The main photo plus any extra designs, each with its Stories image when given. Every id must
   * be an image of this org ({@link CreativeMediaService#require} throws otherwise).
   */
  List<ImageDesign> resolveImageDesigns(String orgId, Map<String, Object> plan, MediaAsset main) {
    List<MediaAsset> feeds = new java.util.ArrayList<>();
    feeds.add(main);
    for (String id :
        MetaAdVariants.ids(plan.get("creativeAlternateIds"), MetaAdVariants.MAX_DESIGNS - 1, false)) {
      if (!id.equals(main.id())) {
        feeds.add(media.require(orgId, id, CreativeMediaService.KIND_IMAGE));
      }
    }
    List<String> stories =
        MetaAdVariants.ids(plan.get("creativeStoryIds"), MetaAdVariants.MAX_DESIGNS, true);
    List<ImageDesign> out = new java.util.ArrayList<>();
    for (int i = 0; i < feeds.size(); i++) {
      String storyId = i < stories.size() ? stories.get(i) : "";
      MediaAsset story =
          storyId.isBlank() ? null : media.require(orgId, storyId, CreativeMediaService.KIND_IMAGE);
      out.add(new ImageDesign(feeds.get(i), story));
    }
    return out;
  }

  /**
   * Resolves the plan's uploaded creative to org-owned assets. Asset ids from another org are
   * rejected as "not found" by {@link CreativeMediaService#require}.
   */
  CreativeAssets resolveCreativeAssets(String orgId, Map<String, Object> plan) {
    String type = str(plan.get("creativeMediaType"), null);
    if (type == null) {
      return new CreativeAssets(null, null, null);
    }
    String id = str(plan.get("creativeMediaId"), null);
    if (id == null) {
      throw new IllegalArgumentException("Upload a photo or video before publishing");
    }
    if (CreativeMediaService.KIND_IMAGE.equals(type)) {
      return new CreativeAssets(
          media.require(orgId, id, CreativeMediaService.KIND_IMAGE), null, null);
    }
    if (CreativeMediaService.KIND_VIDEO.equals(type)) {
      String thumbId = str(plan.get("creativeThumbnailId"), null);
      MediaAsset thumb =
          thumbId == null ? null : media.require(orgId, thumbId, CreativeMediaService.KIND_THUMBNAIL);
      return new CreativeAssets(
          null, media.require(orgId, id, CreativeMediaService.KIND_VIDEO), thumb);
    }
    throw new IllegalArgumentException("creativeMediaType must be image or video");
  }

  private void waitForVideoReady(String videoId, String accessToken) throws Exception {
    long deadline = System.currentTimeMillis() + VIDEO_READY_TIMEOUT_MS;
    while (true) {
      String status = graph.getVideoStatus(videoId, accessToken);
      if ("ready".equalsIgnoreCase(status)) {
        return;
      }
      if ("error".equalsIgnoreCase(status)) {
        throw new IllegalStateException(
            "Meta could not process this video. Export it again as MP4 (H.264) and re-upload it.");
      }
      if (System.currentTimeMillis() >= deadline) {
        throw new IllegalStateException(
            "Meta is still processing your video. Nothing was created yet — wait a minute and"
                + " publish again.");
      }
      Thread.sleep(VIDEO_POLL_MS);
    }
  }

  /** Video ad story spec. Meta requires a cover image: our uploaded frame, else Meta's own. */
  static String buildVideoData(
      String landing,
      String primary,
      String headline,
      String description,
      String cta,
      String videoId,
      String thumbHash,
      String thumbUrl) {
    StringBuilder vd = new StringBuilder("{");
    vd.append("\"video_id\":\"").append(escapeJson(videoId)).append("\"");
    vd.append(",\"message\":\"").append(escapeJson(primary)).append("\"");
    vd.append(",\"title\":\"").append(escapeJson(headline)).append("\"");
    if (description != null && !description.isBlank()) {
      vd.append(",\"link_description\":\"").append(escapeJson(description)).append("\"");
    }
    if (thumbHash != null && !thumbHash.isBlank()) {
      vd.append(",\"image_hash\":\"").append(escapeJson(thumbHash)).append("\"");
    } else if (thumbUrl != null && !thumbUrl.isBlank()) {
      vd.append(",\"image_url\":\"").append(escapeJson(thumbUrl)).append("\"");
    }
    vd.append(",\"call_to_action\":{\"type\":\"")
        .append(escapeJson(cta))
        .append("\",\"value\":{\"link\":\"")
        .append(escapeJson(landing))
        .append("\"}}");
    vd.append('}');
    return vd.toString();
  }

  static String buildLinkData(
      String landing,
      String primary,
      String headline,
      String description,
      String cta,
      String imageHash,
      String imageUrl) {
    StringBuilder ld = new StringBuilder("{");
    ld.append("\"link\":\"").append(escapeJson(landing)).append("\"");
    ld.append(",\"message\":\"").append(escapeJson(primary)).append("\"");
    ld.append(",\"name\":\"").append(escapeJson(headline)).append("\"");
    if (description != null && !description.isBlank()) {
      ld.append(",\"description\":\"").append(escapeJson(description)).append("\"");
    }
    if (imageHash != null && !imageHash.isBlank()) {
      ld.append(",\"image_hash\":\"").append(escapeJson(imageHash)).append("\"");
    } else if (imageUrl != null && !imageUrl.isBlank()) {
      ld.append(",\"picture\":\"").append(escapeJson(imageUrl)).append("\"");
    }
    ld.append(",\"call_to_action\":{\"type\":\"")
        .append(escapeJson(cta))
        .append("\",\"value\":{\"link\":\"")
        .append(escapeJson(landing))
        .append("\"}}");
    ld.append('}');
    return ld.toString();
  }

  /**
   * Facebook + Instagram placements. With an Instagram account linked in Connect Meta, the ad set
   * names both platforms explicitly (all their feeds, Stories and Reels). Without one, targeting is
   * left as-is so Meta's automatic placements decide — the previous behaviour.
   */
  public static String withPlacements(String targetingJson, String igUserId) {
    return withPlacements(targetingJson, igUserId, false);
  }

  /**
   * As above; {@code reelsOnly} limits delivery to Facebook Reels (+ Instagram Reels when an
   * Instagram account is linked). Reels exist only in the mobile apps, so mobile devices only.
   */
  public static String withPlacements(String targetingJson, String igUserId, boolean reelsOnly) {
    boolean ig = igUserId != null && !igUserId.isBlank();
    if (!targetingJson.endsWith("}") || (!ig && !reelsOnly)) {
      return targetingJson;
    }
    String head = targetingJson.substring(0, targetingJson.length() - 1);
    if (!reelsOnly) {
      return head + ",\"publisher_platforms\":[\"facebook\",\"instagram\"]}";
    }
    return head
        + (ig
            ? ",\"publisher_platforms\":[\"facebook\",\"instagram\"]"
                + ",\"facebook_positions\":[\"facebook_reels\"]"
                + ",\"instagram_positions\":[\"reels\"]"
            : ",\"publisher_platforms\":[\"facebook\"],\"facebook_positions\":[\"facebook_reels\"]")
        + ",\"device_platforms\":[\"mobile\"]}";
  }

  /**
   * object_story_spec for the ad creative. instagram_user_id (Graph v22+, replaces
   * instagram_actor_id) makes Instagram placements run as the customer's Instagram account
   * instead of only the Facebook Page identity.
   */
  public static String objectStorySpec(
      String pageId, String igUserId, String dataKey, String dataJson) {
    StringBuilder spec = new StringBuilder("{\"page_id\":\"").append(escapeJson(pageId)).append('"');
    if (igUserId != null && !igUserId.isBlank()) {
      spec.append(",\"instagram_user_id\":\"").append(escapeJson(igUserId.trim())).append('"');
    }
    return spec.append(",\"").append(dataKey).append("\":").append(dataJson).append('}').toString();
  }

  /**
   * Builds Meta targeting JSON. Custom radius locations from the LeadOrbit adapter are included
   * when approved. The saved min/max age is sent when Meta allows a custom age: always when Housing
   * is off, and for Housing campaigns whose audience is outside the United States, Canada, and
   * Europe. A narrowed age also sets {@code user_age_unknown} to false so WhatsApp does not include
   * people of unknown age. Housing campaigns still omit gender and income.
   */
  @SuppressWarnings("unchecked")
  public static String buildTargetingJson(
      Map<String, Object> plan, String country, boolean housingCategory) {
    // Meta rejects overlapping locations (error 100 / 1487756): a country plus a radius inside it
    // overlaps. So the map's areas are sent alone; the whole country only when no areas exist.
    java.util.List<Map<?, ?>> customs = new java.util.ArrayList<>();
    if (plan.get("metaTargeting") instanceof Map<?, ?> tm
        && tm.get("geoLocations") instanceof Map<?, ?> gl
        && gl.get("custom_locations") instanceof java.util.List<?> list) {
      for (Object item : list) {
        if (item instanceof Map<?, ?> loc && loc.get("latitude") != null && loc.get("longitude") != null) {
          customs.add(loc);
        }
      }
    }
    StringBuilder geo = new StringBuilder("{");
    if (customs.isEmpty()) {
      geo.append("\"countries\":[\"").append(escapeJson(country)).append("\"]");
    } else {
      geo.append("\"custom_locations\":[");
      boolean first = true;
      for (Map<?, ?> loc : customs) {
        if (!first) geo.append(',');
        first = false;
        geo.append('{')
            .append("\"latitude\":")
            .append(loc.get("latitude"))
            .append(",\"longitude\":")
            .append(loc.get("longitude"))
            .append(",\"radius\":")
            .append(loc.get("radius"))
            .append(",\"distance_unit\":\"")
            .append(
                escapeJson(
                    String.valueOf(
                        loc.get("distance_unit") == null ? "kilometer" : loc.get("distance_unit"))))
            .append("\"}");
      }
      geo.append(']');
    }
    geo.append('}');
    MetaAudienceTargeting.Choice choice = MetaAudienceTargeting.from(plan);
    boolean sendAge = MetaAudienceTargeting.customAgeAllowed(housingCategory, country);
    StringBuilder json = new StringBuilder("{\"geo_locations\":").append(geo);
    if (sendAge) {
      json.append(",\"age_min\":").append(choice.ageMin());
      json.append(",\"age_max\":").append(choice.ageMax());
      // WhatsApp Status includes unknown-age people unless this is explicitly false.
      if (MetaAudienceTargeting.narrowedAge(choice)) {
        json.append(",\"user_age_unknown\":false");
        // Since Graph v23 new ad sets default to Advantage+ audience, which only accepts age_min
        // 18-25 and age_max 65. Turn it off so the dealer's age is a strict limit.
        json.append(",\"targeting_automation\":{\"advantage_audience\":0}");
      }
    }
    if (!housingCategory) {
      if ("male".equals(choice.gender())) {
        json.append(",\"genders\":[1]");
      } else if ("female".equals(choice.gender())) {
        json.append(",\"genders\":[2]");
      }
      String incomeId = str(plan.get("incomeTargetingId"), null);
      if (incomeId != null && incomeId.matches("[0-9]{5,20}")) {
        json.append(",\"income\":[{\"id\":\"").append(escapeJson(incomeId)).append("\"}]");
      }
    }
    List<Map<String, String>> interests = MetaAudienceTargeting.interests(plan);
    if (MetaAudienceTargeting.detailedTargetingAllowed(housingCategory, country) && !interests.isEmpty()) {
      json.append(",\"flexible_spec\":[{\"interests\":[");
      for (int i = 0; i < interests.size(); i++) {
        if (i > 0) {
          json.append(',');
        }
        Map<String, String> interest = interests.get(i);
        json.append("{\"id\":\"")
            .append(escapeJson(interest.get("id")))
            .append("\",\"name\":\"")
            .append(escapeJson(interest.get("name")))
            .append("\"}");
      }
      json.append("]}]");
    }
    json.append('}');
    return json.toString();
  }

  /** Interest ids Meta stored on the ad set, from flexible_spec or the older interests field. */
  static java.util.Set<String> storedInterestIds(JsonNode targeting) {
    java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
    if (targeting == null) {
      return ids;
    }
    collectInterestIds(targeting.path("interests"), ids);
    for (JsonNode spec : targeting.path("flexible_spec")) {
      collectInterestIds(spec.path("interests"), ids);
    }
    return ids;
  }

  private static void collectInterestIds(JsonNode interests, java.util.Set<String> ids) {
    if (interests == null || !interests.isArray()) {
      return;
    }
    for (JsonNode item : interests) {
      String id = item.isObject() ? item.path("id").asText("") : item.asText("");
      if (id.matches("[0-9]{1,25}")) {
        ids.add(id);
      }
    }
  }

  /**
   * Creates the ad set, and if Meta rejects a custom age on an India Housing campaign, retries once
   * after opting that paused campaign out of Housing audience restrictions. Meta documents that
   * opt-out as {@code special_ad_categories} empty / NONE for businesses outside the restricted
   * countries. The saved age stays on the plan either way.
   */
  String createAdSetSendingAge(
      String act,
      String campaignId,
      String accessToken,
      Map<String, Object> adsetBody,
      Map<String, Object> plan,
      String country,
      boolean housingCategory)
      throws Exception {
    try {
      return graph.createObject(act + "/adsets", accessToken, adsetBody);
    } catch (Exception first) {
      if (!housingCategory
          || !"IN".equalsIgnoreCase(country)
          || !MetaAudienceTargeting.housingAudienceRejected(first.getMessage())) {
        throw first;
      }
      log.warn(
          "Meta rejected a Housing audience choice on campaign {}; retrying with India audience opt-out: {}",
          campaignId,
          first.getMessage());
      plan.put("housingAgeRejectMessage", first.getMessage());
      graph.updateObject(campaignId, accessToken, Map.of("special_ad_categories", "[]"));
      plan.put("housingAudienceOptOut", true);
      try {
        return graph.createObject(act + "/adsets", accessToken, adsetBody);
      } catch (Exception retry) {
        throw new IllegalStateException(
            "Meta did not accept the saved audience. First response: "
                + first.getMessage()
                + " Retry response: "
                + retry.getMessage(),
            retry);
      }
    }
  }

  /**
   * Reads the ad set Meta stored. Fails the launch when the saved age or the WhatsApp unknown-age
   * choice is missing, so publish does not report a range Meta did not keep.
   */
  void assertAdSetHonorsAge(
      String adsetId,
      String campaignId,
      String accessToken,
      Map<String, Object> plan,
      String country,
      boolean housingCategory)
      throws Exception {
    MetaAudienceTargeting.Choice choice = MetaAudienceTargeting.from(plan);
    boolean optedOut = Boolean.TRUE.equals(plan.get("housingAudienceOptOut"));
    if (!MetaAudienceTargeting.customAgeAllowed(housingCategory, country) && !optedOut) {
      return;
    }
    JsonNode targeting;
    try {
      targeting = graph.getObject(adsetId, accessToken, "targeting").path("targeting");
    } catch (Exception readFailed) {
      log.warn("Could not read back ad set {} age after create: {}", adsetId, readFailed.getMessage());
      return;
    }
    int storedMin = targeting.path("age_min").asInt(MetaAudienceTargeting.AGE_MIN);
    int storedMax = targeting.path("age_max").asInt(MetaAudienceTargeting.AGE_MAX);
    boolean ageMismatch = storedMin != choice.ageMin() || storedMax != choice.ageMax();
    boolean unknownMismatch =
        MetaAudienceTargeting.narrowedAge(choice)
            && targeting.has("user_age_unknown")
            && targeting.path("user_age_unknown").asBoolean(false);
    List<Map<String, String>> interests = MetaAudienceTargeting.interests(plan);
    boolean interestsSent =
        MetaAudienceTargeting.detailedTargetingAllowed(housingCategory, country) || optedOut;
    java.util.Set<String> storedInterests = storedInterestIds(targeting);
    final java.util.Set<String> firstStoredInterests = storedInterests;
    boolean interestMismatch =
        interestsSent
            && interests.stream().anyMatch(interest -> !firstStoredInterests.contains(interest.get("id")));
    if (!ageMismatch && !unknownMismatch && !interestMismatch) {
      return;
    }
    if ("IN".equalsIgnoreCase(country) && housingCategory && !optedOut) {
      graph.updateObject(campaignId, accessToken, Map.of("special_ad_categories", "[]"));
      plan.put("housingAudienceOptOut", true);
      if (!(targeting instanceof ObjectNode node)) {
        throw new IllegalStateException("Meta ad set targeting could not be read back");
      }
      ObjectNode updated = node.deepCopy();
      updated.put("age_min", choice.ageMin());
      updated.put("age_max", choice.ageMax());
      if (MetaAudienceTargeting.narrowedAge(choice)) {
        updated.put("user_age_unknown", false);
        updated.putObject("targeting_automation").put("advantage_audience", 0);
      }
      if (!interests.isEmpty()) {
        var specs = updated.putArray("flexible_spec");
        var spec = specs.addObject();
        var arr = spec.putArray("interests");
        for (Map<String, String> interest : interests) {
          var row = arr.addObject();
          row.put("id", interest.get("id"));
          row.put("name", interest.get("name"));
        }
      }
      graph.updateObject(adsetId, accessToken, Map.of("targeting", updated.toString()));
      targeting = graph.getObject(adsetId, accessToken, "targeting").path("targeting");
      storedMin = targeting.path("age_min").asInt(MetaAudienceTargeting.AGE_MIN);
      storedMax = targeting.path("age_max").asInt(MetaAudienceTargeting.AGE_MAX);
      ageMismatch = storedMin != choice.ageMin() || storedMax != choice.ageMax();
      unknownMismatch =
          MetaAudienceTargeting.narrowedAge(choice)
              && targeting.has("user_age_unknown")
              && targeting.path("user_age_unknown").asBoolean(false);
      storedInterests = storedInterestIds(targeting);
      final java.util.Set<String> retryStoredInterests = storedInterests;
      interestMismatch =
          interests.stream().anyMatch(interest -> !retryStoredInterests.contains(interest.get("id")));
      if (!ageMismatch && !unknownMismatch && !interestMismatch) {
        return;
      }
    }
    final JsonNode storedTargeting = targeting;
    String missingInterests =
        interests.stream()
            .filter(interest -> !storedInterestIds(storedTargeting).contains(interest.get("id")))
            .map(interest -> interest.get("name"))
            .reduce((a, b) -> a + ", " + b)
            .orElse("");
    throw new IllegalStateException(
        "Meta stored minimum age "
            + storedMin
            + " and maximum age "
            + storedMax
            + (targeting.has("user_age_unknown")
                ? ", user_age_unknown=" + targeting.path("user_age_unknown").asBoolean()
                : ", user_age_unknown missing")
            + (missingInterests.isBlank() ? "" : ". Meta did not keep interests: " + missingInterests)
            + ". The saved choice "
            + choice.ageMin()
            + " to "
            + choice.ageMax()
            + " was kept on the draft and was not applied to the ad set.");
  }

  /** Looks up the India household-income id on this ad account. Missing options are skipped. */
  private String lookupIndiaIncomeId(String accessToken, String incomeBracket) {
    try {
      List<Map<String, String>> options = graph.listIncomeTargeting(accessToken);
      return MetaAudienceTargeting.resolveIncomeId(incomeBracket, options);
    } catch (Exception e) {
      log.warn("Income targeting lookup skipped: {}", e.getMessage());
      return null;
    }
  }

  static String guessCountry(String geo) {
    if (geo == null || geo.isBlank()) {
      return "IN";
    }
    String g = geo.trim().toUpperCase(Locale.ROOT);
    if (g.length() == 2 && Character.isLetter(g.charAt(0)) && Character.isLetter(g.charAt(1))) {
      return g;
    }
    for (String hint : INDIA_GEO_HINTS) {
      if (g.equals(hint) || g.contains(hint)) {
        return "IN";
      }
    }
    if (g.contains("USA") || g.contains("UNITED STATES") || g.equals("US")) {
      return "US";
    }
    return "IN";
  }

  private static String stripDataUrl(String value) {
    String v = value.trim();
    int idx = v.indexOf("base64,");
    if (idx >= 0) {
      return v.substring(idx + "base64,".length()).trim();
    }
    // validate it's roughly base64
    try {
      Base64.getDecoder().decode(v.substring(0, Math.min(64, v.length())));
    } catch (IllegalArgumentException ignored) {
      // still pass through; Meta will reject if invalid
    }
    return v;
  }

  private static String str(Object value, String fallback) {
    if (value == null) {
      return fallback;
    }
    String s = String.valueOf(value).trim();
    return s.isBlank() || "null".equals(s) ? fallback : s;
  }

  private static String firstNonBlank(String a, String b) {
    if (a != null && !a.isBlank()) {
      return a;
    }
    return b;
  }

  private static String escapeJson(String value) {
    return value == null
        ? ""
        : value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
  }
}

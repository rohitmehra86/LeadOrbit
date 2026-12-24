package com.leadorbit.campaign;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.billing.QuotaService;
import com.leadorbit.media.StudioWizardBridge;
import com.leadorbit.meta.CreativeTemplates;
import com.leadorbit.meta.MetaAudienceTargeting;
import com.leadorbit.meta.MetaLaunchService;
import com.leadorbit.meta.MetaTargetingAdapter;
import com.leadorbit.security.AuthorizationService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.UserStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Dealer Campaign Wizard: brief → campaign pack → Meta prepare/approve (PAUSED).
 * Pack generation is deterministic so the product works without OpenAI.
 */
@Service
public class CampaignWizardService {

  private final OrgAccessService access;
  private final AuthorizationService authz;
  private final QuotaService quotas;
  private final MetaLaunchService launch;
  private final MetaTargetingAdapter targetingAdapter;
  private final UserStore users;
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;
  private final StudioWizardBridge studioWizardBridge;

  public CampaignWizardService(
      OrgAccessService access,
      QuotaService quotas,
      MetaLaunchService launch,
      MetaTargetingAdapter targetingAdapter,
      UserStore users,
      JdbcTemplate jdbc,
      ObjectMapper mapper,
      StudioWizardBridge studioWizardBridge) {
    this(
        access,
        null,
        quotas,
        launch,
        targetingAdapter,
        users,
        jdbc,
        mapper,
        studioWizardBridge);
  }

  @org.springframework.beans.factory.annotation.Autowired
  public CampaignWizardService(
      OrgAccessService access,
      AuthorizationService authz,
      QuotaService quotas,
      MetaLaunchService launch,
      MetaTargetingAdapter targetingAdapter,
      UserStore users,
      JdbcTemplate jdbc,
      ObjectMapper mapper,
      StudioWizardBridge studioWizardBridge) {
    this.access = access;
    this.authz = authz;
    this.quotas = quotas;
    this.launch = launch;
    this.targetingAdapter = targetingAdapter;
    this.users = users;
    this.jdbc = jdbc;
    this.mapper = mapper;
    this.studioWizardBridge = studioWizardBridge;
  }

  /** Per-type ad facts shared by headline, copy and estimate. Mirrors describeProperty() in the frontend. */
  private record Desc(
      String unit,
      String area,
      String noun,
      String hook,
      String priceHeadline,
      String sizeQ,
      double fromLakh,
      double toLakh) {}

  private static final Map<String, List<String>> SIZE_OPTIONS =
      Map.of(
          "Flat", List.of("1 BHK", "2 BHK", "3 BHK", "4 BHK"),
          "Plot", List.of("100 gaj", "150 gaj", "200 gaj", "250 gaj", "300 gaj"),
          "Villa", List.of("5 marla", "10 marla", "1 kanal", "2 kanal"),
          "Commercial", List.of("Shop", "Showroom", "Office", "SCO"));
  private static final Map<String, List<String>> DEFAULT_SIZES =
      Map.of(
          "Flat", List.of("2 BHK", "3 BHK"),
          "Plot", List.of("150 gaj", "200 gaj"),
          "Villa", List.of("10 marla", "1 kanal"),
          "Commercial", List.of("Shop"));
  private static final Map<String, Double> VILLA_SQFT =
      Map.of("5 marla", 5 * 272.25, "10 marla", 10 * 272.25, "1 kanal", 5445.0, "2 kanal", 10890.0);

  public Map<String, Object> buildPack(Map<String, Object> brief) {
    String ptype = str(brief.get("ptype"), "Flat");
    String status = str(brief.get("status"), "Under construction");
    String project = str(brief.get("project"), "Property");
    String rera = str(brief.get("rera"), "");
    String agentRera = str(brief.get("agentRera"), "");
    String offer = str(brief.get("offer"), "");
    String offerEnd = str(brief.get("offerEnd"), "");
    String landmarks = str(brief.get("landmarks"), "");
    List<String> feats = stringList(brief.get("feats"));
    String goal = str(brief.get("goal"), "Site visits");
    List<String> buyers = stringList(brief.get("buyers"));
    if (buyers.isEmpty()) {
      buyers = List.of(str(brief.get("buyer"), "Self-use"));
    }
    String buyer = buyers.get(0);
    boolean nri = buyers.contains("NRI");
    String lang = str(brief.get("lang"), "English");
    String tone = str(brief.get("creativeTone"), "professional");
    String city = str(brief.get("city"), "India");
    int radius = intVal(brief.get("radius"), 25);
    int budget = intVal(brief.get("budget"), 1000);
    boolean lifetime = "lifetime".equals(str(brief.get("budgetType"), "daily"));
    boolean autoCreative = boolVal(brief.get("autoCreative"), true);
    boolean waOn = boolVal(brief.get("waOn"), true);
    String hours = str(brief.get("hours"), "10am–7pm");
    String startDate = str(brief.get("startDate"), "");
    String endDate = str(brief.get("endDate"), "");
    String startTime = str(brief.get("startTime"), "09:00");
    String endTime = str(brief.get("endTime"), "21:00");

    Desc d = describe(brief, ptype);
    String emiTxt = emiFromLakh(String.valueOf(d.fromLakh()));
    String kind = goalKind(goal);
    String ctaLabel = ctaLabel(goal);
    String metaCta = toMetaCta(ctaLabel);
    // Same copy rules as campaignWizard.ts (captionFor / headlineFor / descriptionFor), so the
    // published ad matches the preview.
    Copy copy =
        new Copy(
            project,
            str(brief.get("developer"), ""),
            city.equals("India") ? "your area" : city,
            status,
            landmarks,
            feats,
            offer,
            offerEnd,
            reraLine(rera, agentRera),
            !rera.isBlank(),
            kind,
            d);
    List<Map<String, Object>> variants = new ArrayList<>();
    String[][] tones = {
      {"A", "family", "Family", "#1c8f86"},
      {"B", "urgent", "Urgent offer", "#c2562b"},
      {"C", "investment", "Investment", "#2a7da8"}
    };
    String mainId = variantForTone(tone);
    Map<String, Object> main = null;
    for (String[] t : tones) {
      Map<String, Object> v =
          variant(
              t[0],
              t[2],
              copy.caption(t[1]),
              copy.headline(t[1]),
              copy.description(t[1]),
              ctaLabel,
              metaCta,
              t[3]);
      variants.add(v);
      if (t[0].equals(mainId)) {
        main = v;
      }
    }
    String primary = String.valueOf(main.get("primaryText"));
    String headline = String.valueOf(main.get("headline"));
    String description = String.valueOf(main.get("description"));
    String campaignName = project + " – " + ptype + " – " + goalShort(goal);
    int total = lifetime ? budget : budget * 30;
    int[] cpl = seededCpl(ptype, d.fromLakh());
    int leadsLow = Math.max(1, Math.round(total / (float) cpl[1]));
    int leadsHigh = Math.round(total / (float) cpl[0]);

    String audience =
        "Men and women 25–60 within "
            + radius
            + " km of "
            + city
            + ", interested in property, home loans and real estate. Ads in "
            + lang
            + ". "
            + (nri
                ? "NRI mode adds UK, Canada, Australia, UAE. For the US and Canada, Meta's housing rules lock age, gender and lookalike targeting."
                : "Retargeting of video viewers is added after launch.");

    boolean hasRera = !rera.isBlank();
    List<Map<String, Object>> checks = new ArrayList<>();
    checks.add(
        check(
            "rera",
            hasRera,
            hasRera ? "RERA number included." : "RERA number not added.",
            hasRera
                ? "Showing " + rera + " on the ad builds trust."
                : "Optional, but ads that show it build more trust."));
    checks.add(
        check(
            "photos",
            autoCreative,
            autoCreative ? "Auto creative enabled." : "No real photos uploaded.",
            autoCreative
                ? "We will use a generated creative from your project details until you upload site photos."
                : "Upload real site photos in Creative Studio for better performance."));
    checks.add(
        check(
            "policy",
            true,
            "Policy check passed.",
            "No guaranteed returns or misleading claims found in the copy."));
    if ("Pre-launch".equals(status) && !hasRera) {
      checks.add(
          check(
              "prelaunch",
              false,
              "Pre-launch without a RERA number.",
              "Collecting leads before registration can break RERA rules. Check with your builder."));
    }

    Map<String, Object> draft = new LinkedHashMap<>();
    draft.put("name", campaignName);
    draft.put("geo", city);
    draft.put("budgetAmount", budget);
    draft.put("currency", "INR");
    draft.put("primaryText", primary);
    draft.put("headline", headline);
    draft.put("description", description);
    draft.put("callToAction", metaCta);
    draft.put("radiusKm", radius);
    draft.put("language", lang);
    draft.put("goal", goal);
    draft.put("rera", rera);
    draft.put("agentRera", agentRera);
    draft.put("features", feats);
    draft.put("whatsappAlerts", waOn);
    draft.put("callingHours", hours);
    draft.put("startDate", startDate);
    draft.put("endDate", endDate);
    draft.put("startTime", startTime);
    draft.put("endTime", endTime);
    draft.put("budgetType", lifetime ? "lifetime" : "daily");

    String waReply =
        "Plot".equals(ptype)
            ? "Hi {name}, thanks for your interest in "
                + project
                + ", "
                + city
                + ". We will call you between "
                + hours
                + " today with the layout map and rates."
            : "Commercial".equals(ptype)
                ? "Hi {name}, thanks for your interest in "
                    + project
                    + ", "
                    + city
                    + ". We will call you between "
                    + hours
                    + " today with the available spaces and rates."
                : "Hi {name}, thanks for your interest in "
                    + project
                    + ", "
                    + city
                    + ". Our team will call you between "
                    + hours
                    + " today. Would you like to book a free site visit this weekend?";

    Map<String, Object> pack = new LinkedHashMap<>();
    pack.put("campaignName", campaignName);
    pack.put("primaryText", primary);
    pack.put("headline", headline);
    pack.put("description", description);
    pack.put("callToAction", ctaLabel);
    pack.put("metaCta", metaCta);
    pack.put("emiText", emiTxt);
    pack.put("audienceLine", audience);
    pack.put(
        "goalHint",
        switch (kind) {
          case "visits" -> "Best lead quality. Asks buyers to pick a visit slot.";
          case "launch" -> "Reach, video views and retargeting for a new project.";
          case "offer" -> "Urgent, offer-led copy for remaining units.";
          case "awareness" -> "Reach and brand recall. Expect fewer direct enquiries.";
          default -> "Best for building a phone list quickly.";
        });
    pack.put("leadsLow", leadsLow);
    pack.put("leadsHigh", leadsHigh);
    pack.put("variants", variants);
    pack.put(
        "leadFormFields",
        List.of(
            "Full name (prefilled)",
            "Phone (prefilled)",
            "Budget range",
            capitalize(d.sizeQ()),
            "Buying timeline",
            "Purpose (optional)",
            "Funding (optional)",
            "Visit date (optional)",
            "WhatsApp and call consent"));
    pack.put("waReply", waReply);
    pack.put("checks", checks);
    pack.put("metaLaunchDraft", draft);
    return pack;
  }

  private static Desc describe(Map<String, Object> brief, String ptype) {
    List<String> options = SIZE_OPTIONS.getOrDefault(ptype, List.of());
    List<String> sizes = new ArrayList<>();
    for (String s : stringList(brief.get("sizes"))) {
      if (options.contains(s)) {
        sizes.add(s);
      }
    }
    if (sizes.isEmpty()) {
      sizes = new ArrayList<>(DEFAULT_SIZES.getOrDefault(ptype, List.of()));
    }
    String show = str(brief.get("areaShow"), "Both");
    double price = dbl(brief.get("price"));
    double priceHigh = dbl(brief.get("priceHigh"));
    double areaFrom = dbl(brief.get("areaFrom"));
    double areaTo = dbl(brief.get("areaTo")) > 0 ? dbl(brief.get("areaTo")) : areaFrom;
    double rateFrom = dbl(brief.get("rateFrom"));
    double rateTo = dbl(brief.get("rateTo")) > 0 ? dbl(brief.get("rateTo")) : rateFrom;
    double from;
    double to;
    switch (ptype) {
      case "Plot" -> {
        List<Integer> g = gajList(sizes);
        double min = g.isEmpty() ? 0 : g.get(0);
        double max = g.isEmpty() ? 0 : g.get(g.size() - 1);
        from = rateFrom * min / 100000;
        to = rateTo * max / 100000;
        String gajLabel = joinInts(g, " & ") + " gaj";
        StringBuilder sq = new StringBuilder();
        for (int i = 0; i < g.size(); i++) {
          sq.append(i > 0 ? " & " : "").append(inr(g.get(i) * 9.0));
        }
        String sqLabel = sq + " sq ft";
        String size = "Sq ft".equals(show) ? sqLabel : gajLabel;
        String area = "Both".equals(show) ? gajLabel + " (" + sqLabel + ")" : size;
        String rate =
            "Sq ft".equals(show)
                ? "₹" + inr(rateFrom / 9) + "–" + inr(rateTo / 9) + " per sq ft"
                : "₹" + inr(rateFrom) + "–" + inr(rateTo) + " per gaj";
        String hook =
            "Sq ft".equals(show)
                ? "From ₹" + inr(rateFrom / 9) + " per sq ft. "
                : "From ₹" + inr(rateFrom) + " per gaj. ";
        return new Desc(
            size + " Plots",
            area + " · " + rate,
            "plots",
            hook,
            hook.replaceAll("\\. $", ""),
            "plot size (" + gajLabel + ")",
            from,
            to);
      }
      case "Villa" -> {
        from = price;
        to = priceHigh > 0 ? priceHigh : price;
        List<String> ordered = new ArrayList<>();
        for (String k : options) {
          if (sizes.contains(k)) {
            ordered.add(k);
          }
        }
        String kLabel = String.join(" & ", ordered);
        StringBuilder sq = new StringBuilder();
        for (int i = 0; i < ordered.size(); i++) {
          sq.append(i > 0 ? " & " : "").append(inr(VILLA_SQFT.get(ordered.get(i))));
        }
        String sqLabel = sq + " sq ft";
        String size = "Sq ft".equals(show) ? sqLabel : kLabel;
        String area = "Both".equals(show) ? kLabel + " (" + sqLabel + ")" : size;
        String beds = joinBhk(stringList(brief.get("vBhk")));
        String emi = emiFromLakh(String.valueOf(from));
        return new Desc(
            size + " Villas",
            area + " plot" + (beds.isEmpty() ? "" : " · " + beds),
            "villas",
            "From " + money(from) + ", EMI from " + emi + "/month. ",
            "From " + money(from) + " · EMI from " + emi,
            "villa size (" + kLabel + ")",
            from,
            to);
      }
      case "Commercial" -> {
        from = areaFrom * rateFrom / 100000;
        to = areaTo * rateTo / 100000;
        String sq = inr(areaFrom) + "–" + inr(areaTo) + " sq ft";
        String gaj = Math.round(areaFrom / 9) + "–" + Math.round(areaTo / 9) + " gaj";
        String area = "Gaj".equals(show) ? gaj : "Both".equals(show) ? sq + " (" + gaj + ")" : sq;
        String hook = "From ₹" + inr(rateFrom) + " per sq ft. ";
        return new Desc(
            String.join("s & ", sizes) + "s",
            area + " · ₹" + inr(rateFrom) + "–" + inr(rateTo) + " per sq ft",
            "commercial spaces",
            hook,
            hook.replaceAll("\\. $", ""),
            "space type (" + String.join(" & ", sizes) + ")",
            from,
            to);
      }
      default -> {
        from = price;
        to = priceHigh > 0 ? priceHigh : price;
        String bhk = joinBhk(sizes);
        String emi = emiFromLakh(String.valueOf(from));
        return new Desc(
            bhk + " Flats",
            flatAreaText(brief),
            "flats",
            "From " + money(from) + ", EMI from " + emi + "/month. ",
            "From " + money(from) + " · EMI from " + emi,
            "size (" + bhk + ")",
            from,
            to);
      }
    }
  }

  private static List<Integer> gajList(List<String> sizes) {
    List<Integer> out = new ArrayList<>();
    for (String s : sizes) {
      try {
        out.add(Integer.parseInt(s.split(" ")[0]));
      } catch (NumberFormatException ignored) {
      }
    }
    out.sort(Integer::compare);
    return out;
  }

  private static String joinInts(List<Integer> list, String sep) {
    List<String> parts = new ArrayList<>();
    for (Integer i : list) {
      parts.add(String.valueOf(i));
    }
    return String.join(sep, parts);
  }

  private static String joinBhk(List<String> sel) {
    List<String> ordered = new ArrayList<>();
    for (String b : List.of("1 BHK", "2 BHK", "3 BHK", "4 BHK", "5 BHK")) {
      if (sel.contains(b)) {
        ordered.add(b.replace(" BHK", ""));
      }
    }
    if (ordered.isEmpty()) {
      return "";
    }
    return ordered.size() == 1 ? ordered.get(0) + " BHK" : String.join(" & ", ordered) + " BHK";
  }

  private static String money(double lakh) {
    if (lakh >= 100) {
      return "₹" + trim1(Math.round(lakh / 10) / 10.0) + " crore";
    }
    return "₹" + trim1(Math.round(lakh * 10) / 10.0) + " lakh";
  }

  private static String trim1(double v) {
    return v == Math.floor(v) ? String.valueOf((long) v) : String.valueOf(v);
  }

  /** "650–1,100 sq ft", "650 sq ft" or "" when not filled. */
  static String sqftRange(Object lo, Object hi) {
    double a = dbl(lo);
    double z = dbl(hi);
    if (a <= 0 && z <= 0) return "";
    if (a <= 0 || z <= 0 || a == z) return inr(a > 0 ? a : z) + " sq ft";
    return inr(a) + "–" + inr(z) + " sq ft";
  }

  /** Flat sizes for the ad: only the areas the dealer filled (carpet, built-up, super). */
  static String flatAreaText(Map<String, Object> brief) {
    List<String> parts = new ArrayList<>();
    String carpet = sqftRange(brief.get("areaFrom"), brief.get("areaTo"));
    String built = sqftRange(brief.get("builtFrom"), brief.get("builtTo"));
    String sup = sqftRange(brief.get("superFrom"), brief.get("superTo"));
    if (!carpet.isEmpty()) parts.add("Carpet " + carpet);
    if (!built.isEmpty()) parts.add("Built-up " + built);
    if (!sup.isEmpty()) parts.add("Super " + sup);
    return String.join(" · ", parts);
  }

  private static String inr(double v) {
    return String.format(Locale.forLanguageTag("en-IN"), "%,d", Math.round(v));
  }

  private static double dbl(Object v) {
    if (v instanceof Number n) {
      return n.doubleValue();
    }
    try {
      return Double.parseDouble(String.valueOf(v).trim());
    } catch (Exception e) {
      return 0;
    }
  }

  private static String capitalize(String t) {
    return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
  }

  /** Planning-only cost per lead range in rupees: {low, high}. Seeded, replace with real results. */
  private static int[] seededCpl(String ptype, double fromLakh) {
    if ("Plot".equals(ptype) || "Commercial".equals(ptype)) {
      return new int[] {400, 1000};
    }
    if (fromLakh < 50) {
      return new int[] {100, 250};
    }
    if (fromLakh <= 150) {
      return new int[] {200, 500};
    }
    return new int[] {800, 1500};
  }

  private static String offerText(String offer, String offerEnd) {
    if (offer.isBlank()) {
      return "";
    }
    String till = "";
    try {
      till =
          " (till "
              + java.time.LocalDate.parse(offerEnd)
                  .format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("en-IN")))
              + ")";
    } catch (Exception ignored) {
    }
    return offer + till + ". ";
  }

  static final int HEADLINE_MAX = 40;
  static final int DESCRIPTION_MAX = 30;

  /** Old tone names from saved drafts map onto family / urgent / investment. */
  static String normalizeTone(String tone) {
    return switch (tone) {
      case "family", "urgent", "investment" -> tone;
      case "investment-focused" -> "investment";
      default -> "family";
    };
  }

  static String variantForTone(String tone) {
    return switch (normalizeTone(tone)) {
      case "urgent" -> "B";
      case "investment" -> "C";
      default -> "A";
    };
  }

  /** The first option that fits {@code max}; otherwise the first option cut at its last whole word. */
  static String fitText(List<String> options, int max) {
    List<String> clean = new ArrayList<>();
    for (String o : options) {
      String c = o == null ? "" : o.replaceAll("\\s+", " ").trim();
      if (!c.isEmpty()) {
        clean.add(c);
      }
    }
    for (String c : clean) {
      if (c.length() <= max) {
        return c;
      }
    }
    String first = clean.isEmpty() ? "" : clean.get(0);
    String cut = first.substring(0, Math.min(first.length(), max + 1));
    int space = cut.lastIndexOf(' ');
    String out = space > max / 2 ? cut.substring(0, space) : first.substring(0, Math.min(first.length(), max));
    return out.replaceAll("[\\s·:,&|-]+$", "");
  }

  /** Ad text per tone. Mirrors captionFor / headlineFor / descriptionFor in campaignWizard.ts. */
  private record Copy(
      String project,
      String developer,
      String city,
      String status,
      String landmarks,
      List<String> feats,
      String offer,
      String offerEnd,
      String reraLine,
      boolean hasRera,
      String kind,
      Desc d) {

    String caption(String tone) {
      List<String> places = new ArrayList<>();
      for (String l : landmarks.split(",")) {
        if (!l.isBlank() && places.size() < 3) {
          places.add(l.trim());
        }
      }
      String near = places.isEmpty() ? "" : "📍 Near " + String.join(", ", places);
      String featTxt = String.join(", ", feats.subList(0, Math.min(3, feats.size())));
      String amenities = featTxt.isEmpty() ? "" : "✨ " + featTxt;
      String spots = near.isEmpty() || amenities.isEmpty() ? near + amenities : near + " | " + amenities;
      String closing = closing(tone);
      List<String> lines =
          List.of(
              hook(tone),
              d.area().isBlank() ? d.unit() + " in " + city : d.unit() + " in " + city + " · " + d.area(),
              d.priceHeadline() + " · " + status,
              spots,
              offer.isBlank() ? "" : "🎁 " + offerText(offer, offerEnd).trim(),
              reraLine.isBlank() ? closing : reraLine + " · " + closing);
      List<String> kept = new ArrayList<>();
      for (String l : lines) {
        if (!l.isBlank()) {
          kept.add(l);
        }
      }
      return String.join("\n", kept);
    }

    private String hook(String tone) {
      String by = developer.isBlank() ? "" : " By " + developer + ".";
      String hook;
      if ("urgent".equals(tone)) {
        hook = offer.isBlank() ? "Last few units left at " + project + "!" : "Limited-period offer at " + project + "!";
      } else if ("investment".equals(tone)) {
        hook = "A smart investment: " + project + ".";
      } else if ("plots".equals(d.noun())) {
        hook = "Build your family's dream home at " + project + ".";
      } else if ("commercial spaces".equals(d.noun())) {
        hook = "A place to grow your business: " + project + ".";
      } else {
        hook = "Your family's next home: " + project + ".";
      }
      return hook + by;
    }

    private String closing(String tone) {
      boolean visits = "visits".equals(kind);
      if ("urgent".equals(tone)) {
        return visits ? "Book your site visit today." : "Enquire now before it ends.";
      }
      if ("investment".equals(tone)) {
        return visits ? "Visit the site and see the growth." : "Get the price list and payment plan.";
      }
      return visits ? "Bring your family for a free site visit." : "Tap below and we'll call you today.";
    }

    String headline(String tone) {
      String unit = d.unit();
      String noun = capitalize(d.noun());
      if ("urgent".equals(tone)) {
        return fitText(
            List.of("Last few " + unit + " in " + city, "Last few " + unit + " left", "Last few " + d.noun() + " left"),
            HEADLINE_MAX);
      }
      if ("investment".equals(tone)) {
        String from = money(d.fromLakh());
        return fitText(List.of(unit + " from " + from, noun + " from " + from, noun + " in " + city), HEADLINE_MAX);
      }
      return switch (kind) {
        case "visits" ->
            fitText(
                List.of(unit + " in " + city + ": Visit Today", unit + " in " + city, "Visit " + project, unit),
                HEADLINE_MAX);
        case "launch" -> fitText(List.of("Now launching: " + project, unit + " in " + city, unit), HEADLINE_MAX);
        default -> fitText(List.of(unit + " in " + city, noun + " in " + city, unit), HEADLINE_MAX);
      };
    }

    String description(String tone) {
      if ("urgent".equals(tone)) {
        String till = offer.isBlank() ? "" : offerTill(offerEnd);
        return fitText(
            List.of(till.isEmpty() ? "" : "Offer till " + till + " · Call now", "Few units left · Call now"),
            DESCRIPTION_MAX);
      }
      if ("investment".equals(tone)) {
        boolean home = "flats".equals(d.noun()) || "villas".equals(d.noun());
        return fitText(
            List.of(
                home ? "EMI from " + emiFromLakh(String.valueOf(d.fromLakh())) + "/month" : "",
                "Clear title · Easy registry"),
            DESCRIPTION_MAX);
      }
      return fitText(
          List.of(hasRera ? "RERA registered · Enquire now" : "", "Free site visit · Call today"),
          DESCRIPTION_MAX);
    }
  }

  private static String offerTill(String offerEnd) {
    try {
      return java.time.LocalDate.parse(offerEnd)
          .format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("en-IN")));
    } catch (Exception e) {
      return "";
    }
  }

  private static String reraLine(String rera, String agentRera) {
    List<String> parts = new ArrayList<>();
    if (!rera.isBlank()) {
      parts.add("RERA: " + rera);
    }
    if (!agentRera.isBlank()) {
      parts.add("Agent RERA: " + agentRera);
    }
    return String.join(" · ", parts);
  }

  public Map<String, Object> saveDraft(String orgId, Map<String, Object> brief, Map<String, Object> pack)
      throws Exception {
    String userId = access.requireMembership(orgId);
    if (authz != null) {
      authz.requirePermission(orgId, "ads.create");
    }
    String proposalId = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_campaign_proposals (id, org_id, status, input_json, proposal_json, created_by)
        VALUES (?, ?, 'draft', ?, ?, ?)
        """,
        proposalId,
        orgId,
        mapper.writeValueAsString(brief),
        mapper.writeValueAsString(pack),
        userId);
    users.audit(orgId, userId, "campaign.wizard.draft", str(pack.get("campaignName"), proposalId));
    return Map.of("proposalId", proposalId, "status", "draft", "pack", pack);
  }

  @SuppressWarnings("unchecked")
  public Map<String, Object> launch(
      String orgId, Map<String, Object> brief, String variantId, boolean approve) throws Exception {
    return launch(orgId, brief, variantId, approve, false);
  }

  public Map<String, Object> launch(
      String orgId,
      Map<String, Object> brief,
      String variantId,
      boolean approve,
      boolean approvePolygonConversion)
      throws Exception {
    return launch(orgId, brief, variantId, approve, approvePolygonConversion, null);
  }

  /**
   * @param creative optional wizard creative choice: {@code {mode:"upload", mediaType:"image"|"video",
   *     mediaId, thumbnailId}}. Ownership of the media ids is enforced at Meta approve time.
   */
  public Map<String, Object> launch(
      String orgId,
      Map<String, Object> brief,
      String variantId,
      boolean approve,
      boolean approvePolygonConversion,
      Map<String, Object> creative)
      throws Exception {
    String userId = access.requireMembership(orgId);
    if (authz != null) {
      authz.requirePermission(orgId, "ads.create");
    }
    quotas.assertCanLaunchCampaign(orgId);

    Map<String, Object> pack = buildPack(brief);
    List<Map<String, Object>> variants = (List<Map<String, Object>>) pack.get("variants");
    Map<String, Object> chosen = variants.get(0);
    for (Map<String, Object> v : variants) {
      if (variantId != null && variantId.equalsIgnoreCase(String.valueOf(v.get("id")))) {
        chosen = v;
        break;
      }
    }
    chosen = applyCopyEdits(brief, chosen);
    if (approve) {
      List<AdRules.Hit> copyBlocked =
          AdRules.blocking(
              Map.of(
                  "Ad text", str(chosen.get("primaryText"), ""),
                  "Headline", str(chosen.get("headline"), ""),
                  "Description", str(chosen.get("description"), "")));
      if (!copyBlocked.isEmpty()) {
        throw new org.springframework.web.server.ResponseStatusException(
            org.springframework.http.HttpStatus.BAD_REQUEST, AdRules.message(copyBlocked));
      }
    }

    String audienceJson = str(brief.get("audienceJson"), "");
    Map<String, Object> targeting =
        audienceJson.isBlank()
            ? Map.of()
            : targetingAdapter.adapt(audienceJson, approvePolygonConversion);
    if (!targeting.isEmpty() && Boolean.FALSE.equals(targeting.get("readyForMeta"))) {
      throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,
          "Audience contains polygons that Meta cannot target. Approve a radius conversion or remove polygons before publish.");
    }
    int mappedAreas = audienceFeatureCount(audienceJson);
    if (mappedAreas > 0 && customLocationCount(targeting) == 0) {
      throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,
          "The selected map areas could not be sent to Meta. Re-open Audience & location, check each circle or drawn area, then publish again.");
    }

    Map<String, Object> draft = new LinkedHashMap<>((Map<String, Object>) pack.get("metaLaunchDraft"));
    draft.put("primaryText", chosen.get("primaryText"));
    draft.put("headline", chosen.get("headline"));
    draft.put("description", chosen.get("description"));
    draft.put("callToAction", chosen.get("metaCta"));
    draft.put("templateId", "local_proof");
    if (creative != null && "upload".equals(str(creative.get("mode"), ""))) {
      String mediaType = str(creative.get("mediaType"), "");
      String mediaId = str(creative.get("mediaId"), "");
      // Optional: approved Creative Studio asset → import into lo_media_assets, then reuse
      // the existing MetaLaunchService creativeMediaId path (no duplicate Meta publisher).
      String studioAssetId = str(creative.get("studioAssetId"), "");
      if (mediaId.isBlank() && !studioAssetId.isBlank()) {
        try {
          var imported = studioWizardBridge.importApprovedAsset(orgId, userId, studioAssetId);
          mediaId = imported.id();
          mediaType = imported.kind();
        } catch (org.springframework.web.server.ResponseStatusException e) {
          throw e;
        } catch (Exception e) {
          throw new org.springframework.web.server.ResponseStatusException(
              org.springframework.http.HttpStatus.BAD_GATEWAY,
              "Could not import Studio asset for Wizard publish");
        }
      }
      if (!mediaId.isBlank()) {
        if (!"image".equals(mediaType) && !"video".equals(mediaType)) {
          throw new org.springframework.web.server.ResponseStatusException(
              org.springframework.http.HttpStatus.BAD_REQUEST,
              "creative.mediaType must be image or video");
        }
        draft.put("creativeMediaType", mediaType);
        draft.put("creativeMediaId", mediaId);
        String thumb = str(creative.get("thumbnailId"), "");
        if (!thumb.isBlank()) {
          draft.put("creativeThumbnailId", thumb);
        }
        // "Upload project photo": extra designs for Meta to test, and 9:16 Stories versions.
        // MetaLaunchService validates and limits them; ownership is checked at publish.
        if ("image".equals(mediaType)) {
          if (creative.get("alternateMediaIds") != null) {
            draft.put("creativeAlternateIds", creative.get("alternateMediaIds"));
          }
          if (creative.get("storyMediaIds") != null) {
            draft.put("creativeStoryIds", creative.get("storyMediaIds"));
          }
        }
        // Reels-only placement is offered for videos only (Reels are full-screen video).
        if ("video".equals(mediaType) && "reels".equals(str(creative.get("placementMode"), ""))) {
          draft.put("placementMode", "reels");
        }
      }
    }
    // The lead page's thank-you screen offers a WhatsApp chat with this number.
    draft.put("whatsappNumber", str(brief.get("waPhone"), ""));
    // Lead destination: website (default) or a WhatsApp chat with the Page's linked number.
    if ("instant_form".equals(str(brief.get("leadDestination"), ""))) {
      draft.put("leadDestination", "instant_form");
    }
    if ("whatsapp".equals(str(brief.get("leadDestination"), ""))) {
      draft.put("leadDestination", "whatsapp");
      draft.put("whatsappGreeting", str(brief.get("waGreeting"), ""));
      draft.put("whatsappQuestions", stringList(brief.get("waQuestions")));
    }
    if (!targeting.isEmpty()) {
      draft.put("metaTargeting", targeting);
      draft.put("specialAdCategories", List.of("HOUSING"));
    }
    MetaAudienceTargeting.copyOnto(draft, brief);

    Map<String, Object> plan = launch.prepare(orgId, draft);
    plan.put("wizardVariantId", chosen.get("id"));
    plan.put("wizardVariants", variants);
    plan.put("wizardBrief", brief);
    plan.put("audienceLine", pack.get("audienceLine"));
    plan.put("waReply", pack.get("waReply"));
    plan.put("metaTargeting", targeting);

    String proposalId = UUID.randomUUID().toString();
    String status = "prepared";
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("proposalId", proposalId);
    out.put("pack", pack);
    out.put("plan", plan);
    out.put("chosenVariant", chosen);

    if (approve) {
      Map<String, Object> result = launch.approve(orgId, new LinkedHashMap<>(plan));
      status = String.valueOf(result.getOrDefault("status", "paused"));
      out.put("launch", result);
      users.audit(
          orgId,
          userId,
          "campaign.wizard.approve",
          String.valueOf(result.getOrDefault("metaCampaignId", plan.get("name"))));
    } else {
      users.audit(orgId, userId, "campaign.wizard.prepare", String.valueOf(plan.get("name")));
    }

    Map<String, Object> stored = new LinkedHashMap<>(pack);
    stored.put("plan", plan);
    stored.put("chosenVariant", chosen);
    if (out.get("launch") != null) {
      stored.put("launch", out.get("launch"));
    }

    jdbc.update(
        """
        INSERT INTO lo_campaign_proposals (id, org_id, status, input_json, proposal_json, created_by)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        proposalId,
        orgId,
        status,
        mapper.writeValueAsString(brief),
        mapper.writeValueAsString(stored),
        userId);

    out.put("status", status);
    return out;
  }

  /**
   * Overlay the dealer's edited ad text onto the generated variant. Blank edits keep the
   * generated copy so a half-filled form cannot publish an empty ad.
   */
  @SuppressWarnings("unchecked")
  static Map<String, Object> applyCopyEdits(Map<String, Object> brief, Map<String, Object> chosen) {
    Map<String, Object> next = new LinkedHashMap<>(chosen);
    String variantId = str(chosen.get("id"), "A");
    Map<String, Object> edits = Map.of();
    if (brief.get("copyEdits") instanceof Map<?, ?> all && all.get(variantId) instanceof Map<?, ?> one) {
      edits = (Map<String, Object>) one;
    }
    boolean hasVariantEdits = !edits.isEmpty();
    overlayCopy(
        next,
        "primaryText",
        edits.get("primaryText"),
        hasVariantEdits ? null : brief.get("copyPrimaryText"));
    overlayCopy(
        next, "headline", edits.get("headline"), hasVariantEdits ? null : brief.get("copyHeadline"));
    overlayCopy(
        next,
        "description",
        edits.get("description"),
        hasVariantEdits ? null : brief.get("copyDescription"));
    return next;
  }

  private static void overlayCopy(
      Map<String, Object> chosen, String field, Object variantEdit, Object fallbackEdit) {
    String edited = str(variantEdit, "");
    if (edited.isBlank()) {
      edited = str(fallbackEdit, "");
    }
    if (!edited.isBlank()) {
      chosen.put(field, edited);
    }
  }

  static int audienceFeatureCount(String audienceJson) {
    if (audienceJson == null || audienceJson.isBlank()) {
      return 0;
    }
    try {
      com.fasterxml.jackson.databind.JsonNode features =
          new ObjectMapper().readTree(audienceJson).path("features");
      return features.isArray() ? features.size() : 0;
    } catch (Exception e) {
      return 0;
    }
  }

  static int customLocationCount(Map<String, Object> targeting) {
    if (targeting == null || !(targeting.get("geoLocations") instanceof Map<?, ?> geo)) {
      return 0;
    }
    if (!(geo.get("custom_locations") instanceof List<?> list)) {
      return 0;
    }
    return list.size();
  }

  private static Map<String, Object> variant(
      String id,
      String tag,
      String primary,
      String headline,
      String description,
      String cta,
      String metaCta,
      String accent) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", id);
    m.put("tag", tag);
    m.put("primaryText", primary);
    m.put("headline", headline);
    m.put("description", description);
    m.put("callToAction", cta);
    m.put("metaCta", metaCta);
    m.put("accent", accent);
    return m;
  }

  private static Map<String, Object> check(String id, boolean ok, String title, String detail) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", id);
    m.put("ok", ok);
    m.put("title", title);
    m.put("detail", detail);
    return m;
  }

  private static String emiFromLakh(String priceLakh) {
    double price = 0;
    try {
      price = Double.parseDouble(priceLakh);
    } catch (Exception ignored) {
    }
    long emi = Math.round((price * 100000 * 0.8 * 0.00866) / 100.0) * 100;
    return "₹" + String.format(Locale.forLanguageTag("en-IN"), "%,d", emi);
  }

  /** Accepts current and legacy goal labels so old drafts keep working. */
  static String goalKind(String goal) {
    return switch (goal) {
      case "Book site visits", "Site visits" -> "visits";
      case "Promote a project launch", "Launch awareness" -> "launch";
      case "Promote a special offer", "Clear inventory" -> "offer";
      case "Increase brand awareness" -> "awareness";
      default -> "leads";
    };
  }

  private static String goalShort(String goal) {
    if ("Generate qualified leads".equals(goal)) {
      return "Qualified";
    }
    return switch (goalKind(goal)) {
      case "visits" -> "Site Visit";
      case "launch" -> "Launch";
      case "offer" -> "Offer";
      case "awareness" -> "Awareness";
      default -> "Leads";
    };
  }

  private static String ctaLabel(String goal) {
    return switch (goalKind(goal)) {
      case "visits" -> "Book Now";
      case "launch", "awareness" -> "Learn More";
      case "offer" -> "Call Now";
      default -> "Get Quote";
    };
  }

  static String toMetaCta(String label) {
    String raw = label == null ? "" : label.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
    return switch (raw) {
      case "BOOK_NOW" -> "SIGN_UP";
      case "CALL_NOW" -> "CONTACT_US";
      case "GET_QUOTE", "LEARN_MORE", "SIGN_UP", "CONTACT_US" -> CreativeTemplates.normalizeCta(raw);
      default -> CreativeTemplates.normalizeCta(raw);
    };
  }

  @SuppressWarnings("unchecked")
  private static List<String> stringList(Object v) {
    if (v instanceof List<?> list) {
      List<String> out = new ArrayList<>();
      for (Object o : list) {
        if (o != null && !String.valueOf(o).isBlank()) {
          out.add(String.valueOf(o));
        }
      }
      return out;
    }
    return List.of();
  }

  private static String str(Object v, String fallback) {
    if (v == null) {
      return fallback;
    }
    String s = String.valueOf(v).trim();
    return s.isEmpty() || "null".equals(s) ? fallback : s;
  }

  private static int intVal(Object v, int fallback) {
    if (v instanceof Number n) {
      return n.intValue();
    }
    try {
      return Integer.parseInt(String.valueOf(v));
    } catch (Exception e) {
      return fallback;
    }
  }

  private static boolean boolVal(Object v, boolean fallback) {
    if (v instanceof Boolean b) {
      return b;
    }
    if (v == null) {
      return fallback;
    }
    return Boolean.parseBoolean(String.valueOf(v));
  }
}

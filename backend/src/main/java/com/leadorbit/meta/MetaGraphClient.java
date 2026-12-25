package com.leadorbit.meta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.config.MetaProperties;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class MetaGraphClient {

  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
  private final ObjectMapper mapper;
  private final MetaProperties meta;

  public MetaGraphClient(ObjectMapper mapper, MetaProperties meta) {
    this.mapper = mapper;
    this.meta = meta;
  }

  private String graphRoot() {
    return "https://graph.facebook.com/" + meta.graphVersion();
  }

  public record NamedId(String id, String name) {}

  public record PageOption(String id, String name, String accessToken) {}

  public record TokenExchange(boolean ok, String accessToken, Long expiresIn, String error) {}

  public TokenExchange exchangeCode(
      String appId, String appSecret, String redirectUri, String code) {
    Map<String, String> q = new LinkedHashMap<>();
    q.put("client_id", appId);
    q.put("client_secret", appSecret);
    q.put("redirect_uri", redirectUri);
    q.put("code", code);
    return tokenGet(graphRoot() + "/oauth/access_token?" + encode(q));
  }

  public TokenExchange exchangeLongLived(String appId, String appSecret, String shortLived) {
    Map<String, String> q = new LinkedHashMap<>();
    q.put("grant_type", "fb_exchange_token");
    q.put("client_id", appId);
    q.put("client_secret", appSecret);
    q.put("fb_exchange_token", shortLived);
    return tokenGet(graphRoot() + "/oauth/access_token?" + encode(q));
  }

  public List<NamedId> listBusinesses(String accessToken) throws Exception {
    return paginateNamed(
        graphRoot() + "/me/businesses?fields=id,name&limit=50", accessToken);
  }

  public List<NamedId> listAdAccounts(String accessToken) throws Exception {
    return paginateNamed(
        graphRoot() + "/me/adaccounts?fields=id,name,account_id&limit=50", accessToken);
  }

  public List<NamedId> listAdAccountsForBusiness(String accessToken, String businessId)
      throws Exception {
    Map<String, NamedId> byId = new LinkedHashMap<>();
    for (String edge : List.of("owned_ad_accounts", "client_ad_accounts")) {
      for (NamedId a :
          paginateNamed(
              graphRoot()
                  + "/"
                  + businessId
                  + "/"
                  + edge
                  + "?fields=id,name,account_id&limit=50",
              accessToken)) {
        byId.putIfAbsent(a.id(), a);
      }
    }
    return new ArrayList<>(byId.values());
  }

  public List<PageOption> listPages(String accessToken) throws Exception {
    List<PageOption> out = new ArrayList<>();
    String url = graphRoot() + "/me/accounts?fields=id,name,access_token&limit=50";
    while (url != null) {
      JsonNode root = getAuthed(url, accessToken);
      throwIfError(root, "pages");
      JsonNode data = root.path("data");
      if (data.isArray()) {
        for (JsonNode n : data) {
          out.add(
              new PageOption(
                  n.path("id").asText(),
                  n.path("name").asText(""),
                  textOrNull(n.path("access_token"))));
        }
      }
      url = nextPage(root);
    }
    return out;
  }

  public Optional<String> resolvePageAccessToken(String userToken, String pageId) throws Exception {
    return listPages(userToken).stream()
        .filter(p -> pageId.equals(p.id()) && p.accessToken() != null && !p.accessToken().isBlank())
        .map(PageOption::accessToken)
        .findFirst();
  }

  public Optional<NamedId> resolveInstagramForPage(String accessToken, String pageId)
      throws Exception {
    // Curly braces in Graph field expansion must be URL-encoded — URI.create rejects raw `{`.
    String url =
        graphRoot()
            + "/"
            + enc(pageId.trim())
            + "?"
            + encode(Map.of("fields", "instagram_business_account{id,username}"));
    JsonNode root = getAuthed(url, accessToken);
    if (root.has("error")) {
      // Surface the reason (usually a missing instagram_basic grant) instead of "not linked".
      throw new IllegalStateException(formatMetaError(pageId.trim(), root.path("error")));
    }
    JsonNode ig = root.path("instagram_business_account");
    String id = textOrNull(ig.path("id"));
    if (id == null) {
      return Optional.empty();
    }
    return Optional.of(
        new NamedId(
            id, textOrNull(ig.path("username")) == null ? id : ig.path("username").asText()));
  }

  public List<NamedId> listPixels(String accessToken, String adAccountId) throws Exception {
    String act = MetaIds.normalizeActId(adAccountId);
    List<NamedId> fromAct =
        paginateNamed(graphRoot() + "/" + act + "/adspixels?fields=id,name&limit=50", accessToken);
    if (!fromAct.isEmpty()) {
      return fromAct;
    }
    JsonNode biz =
        getAuthed(
            graphRoot() + "/" + act + "?" + encode(Map.of("fields", "business{id,name}")),
            accessToken);
    String businessId = textOrNull(biz.path("business").path("id"));
    if (businessId == null) {
      return List.of();
    }
    Map<String, NamedId> byId = new LinkedHashMap<>();
    for (String edge : List.of("owned_pixels", "client_pixels")) {
      for (NamedId p :
          paginateNamed(
              graphRoot() + "/" + businessId + "/" + edge + "?fields=id,name&limit=50",
              accessToken)) {
        byId.putIfAbsent(p.id(), p);
      }
    }
    return new ArrayList<>(byId.values());
  }

  public List<NamedId> listLeadForms(String pageAccessToken, String pageId) throws Exception {
    return paginateNamed(
        graphRoot()
            + "/"
            + pageId.trim()
            + "/leadgen_forms?fields=id,name,status&limit=50",
        pageAccessToken);
  }

  public record PageSubscriptionResult(
      boolean success, boolean leadgenSubscribed, String rawMessage, Integer errorCode) {}

  /** POST /{page-id}/subscribed_apps with subscribed_fields=leadgen. */
  public PageSubscriptionResult subscribePageLeadgen(String pageId, String pageAccessToken)
      throws Exception {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("subscribed_fields", "leadgen");
    JsonNode root =
        postForm(graphRoot() + "/" + pageId.trim() + "/subscribed_apps", pageAccessToken, body);
    if (root.has("error")) {
      JsonNode err = root.path("error");
      return new PageSubscriptionResult(
          false,
          false,
          formatMetaError(pageId + "/subscribed_apps", err),
          err.path("code").asInt(0));
    }
    boolean ok = root.path("success").asBoolean(false) || !root.has("error");
    return new PageSubscriptionResult(ok, ok, ok ? "subscribed" : "unexpected response", null);
  }

  /** GET /{page-id}/subscribed_apps — verify LeadOrbit app has leadgen. */
  public PageSubscriptionResult verifyPageLeadgenSubscription(
      String pageId, String pageAccessToken, String appId) throws Exception {
    JsonNode root =
        getAuthed(
            graphRoot()
                + "/"
                + pageId.trim()
                + "/subscribed_apps?fields=id,name,subscribed_fields",
            pageAccessToken);
    if (root.has("error")) {
      JsonNode err = root.path("error");
      return new PageSubscriptionResult(
          false,
          false,
          formatMetaError(pageId + "/subscribed_apps", err),
          err.path("code").asInt(0));
    }
    String wantApp = appId == null ? "" : appId.trim();
    JsonNode data = root.path("data");
    if (data.isArray()) {
      for (JsonNode app : data) {
        String id = textOrNull(app.path("id"));
        if (wantApp.isBlank() || wantApp.equals(id)) {
          JsonNode fields = app.path("subscribed_fields");
          boolean leadgen = false;
          if (fields.isArray()) {
            for (JsonNode f : fields) {
              if ("leadgen".equalsIgnoreCase(f.asText())) {
                leadgen = true;
                break;
              }
            }
          } else if (fields.isTextual()) {
            leadgen = fields.asText().toLowerCase().contains("leadgen");
          }
          if (leadgen) {
            return new PageSubscriptionResult(true, true, "leadgen", null);
          }
        }
      }
    }
    return new PageSubscriptionResult(
        false, false, "LeadOrbit app is not subscribed to leadgen on this Page", null);
  }

  /** Granted scopes from debug_token (empty if unavailable). */
  public java.util.Set<String> listGrantedScopes(
      String appId, String appSecret, String userAccessToken) throws Exception {
    JsonNode root = debugToken(appId, appSecret, userAccessToken);
    java.util.LinkedHashSet<String> scopes = new java.util.LinkedHashSet<>();
    JsonNode data = root.path("data");
    JsonNode arr = data.path("scopes");
    if (arr.isArray()) {
      for (JsonNode n : arr) {
        String s = textOrNull(n);
        if (s != null) scopes.add(s);
      }
    }
    JsonNode granular = data.path("granular_scopes");
    if (granular.isArray()) {
      for (JsonNode g : granular) {
        String s = textOrNull(g.path("scope"));
        if (s != null) scopes.add(s);
      }
    }
    return scopes;
  }

  public boolean ownsAdAccount(String accessToken, String adAccountId) throws Exception {
    String want = MetaIds.normalizeActId(adAccountId);
    return listAdAccounts(accessToken).stream()
        .map(a -> MetaIds.normalizeActId(a.id()))
        .anyMatch(want::equals);
  }

  public boolean ownsPage(String accessToken, String pageId) throws Exception {
    return listPages(accessToken).stream().anyMatch(p -> pageId.equals(p.id()));
  }

  public boolean ownsPixel(String accessToken, String adAccountId, String pixelId) throws Exception {
    if (pixelId == null || pixelId.isBlank()) {
      return true;
    }
    return listPixels(accessToken, adAccountId).stream().anyMatch(p -> pixelId.equals(p.id()));
  }

  public boolean ownsLeadForm(String pageToken, String pageId, String formId) throws Exception {
    if (formId == null || formId.isBlank()) {
      return true;
    }
    return listLeadForms(pageToken, pageId).stream().anyMatch(f -> formId.equals(f.id()));
  }

  public String createObject(String path, String accessToken, Map<String, Object> body)
      throws Exception {
    JsonNode root = postForm(graphRoot() + "/" + path, accessToken, body);
    if (root.has("error")) {
      throw new IllegalStateException(formatMetaError(path, root.path("error")));
    }
    String id = textOrNull(root.path("id"));
    if (id == null) {
      throw new IllegalStateException("Meta create returned no id");
    }
    return id;
  }

  /** Sends server events (JSON array in {@code dataJson}) to a Meta dataset / Pixel. */
  public JsonNode sendDatasetEvents(String datasetId, String accessToken, String dataJson)
      throws Exception {
    String path = datasetId + "/events";
    JsonNode root = postForm(graphRoot() + "/" + path, accessToken, Map.of("data", dataJson));
    if (root.has("error")) {
      throw new IllegalStateException(formatMetaError(path, root.path("error")));
    }
    return root;
  }

  /** Updates an existing Graph object (e.g. campaign status). */
  public JsonNode updateObject(String objectId, String accessToken, Map<String, Object> body)
      throws Exception {
    JsonNode root = postForm(graphRoot() + "/" + objectId, accessToken, body);
    if (root.has("error")) {
      throw new IllegalStateException(formatMetaError(objectId, root.path("error")));
    }
    return root;
  }

  /**
   * Income detailed-targeting options for the token's home country. Results differ by account geo;
   * India returns Household income (India) bands when the account has them.
   */
  public List<Map<String, String>> listIncomeTargeting(String accessToken) throws Exception {
    String url =
        graphRoot()
            + "/search?"
            + encode(Map.of("type", "adTargetingCategory", "class", "income", "limit", "100"));
    JsonNode root = getAuthed(url, accessToken);
    if (root.has("error")) {
      throw new IllegalStateException(formatMetaError("search", root.path("error")));
    }
    List<Map<String, String>> out = new ArrayList<>();
    for (JsonNode n : root.path("data")) {
      String id = textOrNull(n.path("id"));
      String name = textOrNull(n.path("name"));
      if (id != null && name != null) {
        Map<String, String> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("name", name);
        out.add(row);
      }
    }
    return out;
  }

  /**
   * Interest autocomplete for Detailed targeting. Meta search type {@code adinterest} is the same
   * lookup Ads Manager uses for “Include people who match”.
   */
  public List<Map<String, Object>> searchInterests(String accessToken, String query) throws Exception {
    String url =
        graphRoot()
            + "/search?"
            + encode(Map.of("type", "adinterest", "q", query, "limit", "12"));
    JsonNode root = getAuthed(url, accessToken);
    if (root.has("error")) {
      throw new IllegalStateException(formatMetaError("search", root.path("error")));
    }
    return interestRows(root);
  }

  /** Turns a Targeting Search response into id, name, path, and audience size when Meta sent them. */
  public static List<Map<String, Object>> interestRows(JsonNode root) {
    List<Map<String, Object>> out = new ArrayList<>();
    if (root == null) {
      return out;
    }
    for (JsonNode n : root.path("data")) {
      String id = textOrNull(n.path("id"));
      String name = textOrNull(n.path("name"));
      if (id == null || name == null || !id.matches("[0-9]{1,25}")) {
        continue;
      }
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("id", id);
      row.put("name", name);
      if (n.path("path").isArray()) {
        List<String> path = new ArrayList<>();
        n.path("path").forEach(p -> path.add(p.asText()));
        row.put("path", path);
      }
      if (n.has("audience_size_lower_bound")) {
        row.put("audienceSizeLower", n.path("audience_size_lower_bound").asLong());
      }
      if (n.has("audience_size_upper_bound")) {
        row.put("audienceSizeUpper", n.path("audience_size_upper_bound").asLong());
      }
      out.add(row);
    }
    return out;
  }

  /** Reads a Graph object's fields (e.g. a launched ad set's budget). Throws on Meta errors. */
  public JsonNode getObject(String objectId, String accessToken, String fields) throws Exception {
    String url = graphRoot() + "/" + enc(objectId.trim()) + "?" + encode(Map.of("fields", fields));
    JsonNode root = getAuthed(url, accessToken);
    if (root.has("error")) {
      throw new IllegalStateException(formatMetaError(objectId, root.path("error")));
    }
    return root;
  }

  /**
   * Reads several Graph objects in one request (`?ids=a,b`). Returns an object keyed by id. Meta
   * fails the whole call if any id fails, so callers should fall back to {@link #getObject}.
   */
  public JsonNode getMany(List<String> ids, String accessToken, String fields) throws Exception {
    String url =
        graphRoot()
            + "/?"
            + encode(Map.of("ids", String.join(",", ids), "fields", fields));
    JsonNode root = getAuthed(url, accessToken);
    if (root.has("error")) {
      throw new IllegalStateException(formatMetaError("ids", root.path("error")));
    }
    return root;
  }

  public String uploadAdImage(String actId, String accessToken, String bytesBase64, String filename)
      throws Exception {
    String act = MetaIds.normalizeActId(actId);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("bytes", bytesBase64);
    if (filename != null && !filename.isBlank()) {
      body.put("name", filename);
    }
    JsonNode root = postForm(graphRoot() + "/" + act + "/adimages", accessToken, body);
    if (root.has("error")) {
      throw new IllegalStateException(formatMetaError(act + "/adimages", root.path("error")));
    }
    JsonNode images = root.path("images");
    if (images.isObject()) {
      var fields = images.fields();
      if (fields.hasNext()) {
        String hash = textOrNull(fields.next().getValue().path("hash"));
        if (hash != null) {
          return hash;
        }
      }
    }
    String hash = textOrNull(root.path("hash"));
    if (hash != null) {
      return hash;
    }
    throw new IllegalStateException("Meta adimages returned no hash");
  }

  /**
   * Uploads an ad video by URL: Meta downloads {@code fileUrl} itself (a short-lived signed
   * Storage link), so the video never passes through LeadOrbit memory. Returns the video id.
   */
  public String uploadAdVideoFromUrl(String actId, String accessToken, String fileUrl, String name)
      throws Exception {
    String act = MetaIds.normalizeActId(actId);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("file_url", fileUrl);
    if (name != null && !name.isBlank()) {
      body.put("name", name);
    }
    JsonNode root = postForm(graphRoot() + "/" + act + "/advideos", accessToken, body);
    if (root.has("error")) {
      throw new IllegalStateException(formatMetaError(act + "/advideos", root.path("error")));
    }
    String id = textOrNull(root.path("id"));
    if (id == null) {
      throw new IllegalStateException("Meta advideos returned no id");
    }
    return id;
  }

  /** Meta video processing state: {@code ready}, {@code processing}, {@code error} (or other). */
  public String getVideoStatus(String videoId, String accessToken) throws Exception {
    JsonNode root = getAuthed(graphRoot() + "/" + enc(videoId) + "?fields=status", accessToken);
    throwIfError(root, videoId);
    String s = textOrNull(root.path("status").path("video_status"));
    return s == null ? "processing" : s;
  }

  /** Size and length of a processed ad video, as Meta measured it. */
  public record VideoShape(int width, int height, double lengthSec) {}

  /**
   * Reads a processed video's real dimensions and length ({@code length}, {@code format}). The
   * native encoding is preferred; else the widest one. Empty when Meta doesn't report them.
   */
  public Optional<VideoShape> getVideoShape(String videoId, String accessToken) {
    try {
      JsonNode root =
          getAuthed(graphRoot() + "/" + enc(videoId) + "?fields=length,format", accessToken);
      return videoShape(root);
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  static Optional<VideoShape> videoShape(JsonNode root) {
    if (root == null || root.has("error")) {
      return Optional.empty();
    }
    JsonNode best = null;
    for (JsonNode f : root.path("format")) {
      if (f.path("width").asInt(0) <= 0 || f.path("height").asInt(0) <= 0) continue;
      if ("native".equals(f.path("filter").asText())) {
        best = f;
        break;
      }
      if (best == null || f.path("width").asInt() > best.path("width").asInt()) best = f;
    }
    if (best == null) {
      return Optional.empty();
    }
    return Optional.of(
        new VideoShape(
            best.path("width").asInt(), best.path("height").asInt(), root.path("length").asDouble(0)));
  }

  /** Preferred Meta-generated thumbnail URL for a processed video, if any. */
  public Optional<String> getPreferredVideoThumbnail(String videoId, String accessToken)
      throws Exception {
    JsonNode root =
        getAuthed(graphRoot() + "/" + enc(videoId) + "/thumbnails?fields=uri,is_preferred", accessToken);
    if (root.has("error")) {
      return Optional.empty();
    }
    String first = null;
    for (JsonNode t : root.path("data")) {
      String uri = textOrNull(t.path("uri"));
      if (uri == null) {
        continue;
      }
      if (t.path("is_preferred").asBoolean(false)) {
        return Optional.of(uri);
      }
      if (first == null) {
        first = uri;
      }
    }
    return Optional.ofNullable(first);
  }

  public static String formatMetaError(String path, JsonNode err) {
    StringBuilder sb = new StringBuilder();
    String msg = textOrNull(err.path("message"));
    String user = textOrNull(err.path("error_user_msg"));
    String title = textOrNull(err.path("error_user_title"));
    int code = err.path("code").asInt(0);
    int sub = err.path("error_subcode").asInt(0);
    sb.append("Meta ").append(path).append(": ");
    if (user != null) {
      sb.append(user);
    } else if (msg != null) {
      sb.append(msg);
    } else {
      sb.append("API error");
    }
    if (title != null && (user == null || !user.contains(title))) {
      sb.append(" [").append(title).append(']');
    }
    if (code != 0 || sub != 0) {
      sb.append(" (code=").append(code);
      if (sub != 0) {
        sb.append(" subcode=").append(sub);
      }
      sb.append(')');
    }
    return sb.toString();
  }

  public JsonNode getInsights(String accessToken, String adAccountId, String datePreset)
      throws Exception {
    String act = MetaIds.normalizeActId(adAccountId);
    String preset = datePreset == null || datePreset.isBlank() ? "last_30d" : datePreset;
    return getAuthed(
        graphRoot()
            + "/"
            + act
            + "/insights?fields=campaign_name,campaign_id,spend,impressions,clicks,ctr,cpc,actions,cost_per_action_type&level=campaign&date_preset="
            + enc(preset)
            + "&limit=50",
        accessToken);
  }

  public JsonNode getLeadById(String accessToken, String leadgenId) throws Exception {
    return getAuthed(
        graphRoot()
            + "/"
            + leadgenId
            + "?fields=id,created_time,ad_id,ad_name,adset_id,campaign_id,form_id,field_data",
        accessToken);
  }

  public JsonNode debugToken(String appId, String appSecret, String inputToken) throws Exception {
    return getAuthed(
        graphRoot() + "/debug_token?input_token=" + enc(inputToken),
        appId + "|" + appSecret);
  }

  /** Facebook user identity for the authorized person (deauth / data deletion / connection). */
  public record FacebookUser(String id, String name) {}

  public Optional<FacebookUser> getFacebookUser(String accessToken) throws Exception {
    if (MetaDemoSupport.isDemoToken(accessToken)) {
      return Optional.of(new FacebookUser("demo_meta_user", "Demo Meta User"));
    }
    JsonNode me = getAuthed(graphRoot() + "/me?fields=id,name", accessToken);
    if (me.has("error")) {
      return Optional.empty();
    }
    String id = textOrNull(me.path("id"));
    if (id == null) {
      return Optional.empty();
    }
    // Never treat the platform App ID as a customer Facebook user id.
    if (meta.appId() != null && !meta.appId().isBlank() && meta.appId().equals(id)) {
      return Optional.empty();
    }
    String name = textOrNull(me.path("name"));
    return Optional.of(new FacebookUser(id, name));
  }

  /** Facebook user id for the authorized person (used by deauth / data deletion). */
  public Optional<String> getFacebookUserId(String accessToken) throws Exception {
    return getFacebookUser(accessToken).map(FacebookUser::id);
  }

  private List<NamedId> paginateNamed(String startUrl, String accessToken) throws Exception {
    List<NamedId> out = new ArrayList<>();
    String url = startUrl;
    while (url != null) {
      JsonNode root = getAuthed(url, accessToken);
      if (root.has("error")) {
        // Permission / unavailable — return what we have rather than hard-fail listing.
        break;
      }
      out.addAll(namedList(root.path("data")));
      url = nextPage(root);
    }
    return out;
  }

  private String nextPage(JsonNode root) {
    return textOrNull(root.path("paging").path("next"));
  }

  private TokenExchange tokenGet(String url) {
    try {
      JsonNode root = getRaw(url, null);
      if (root.has("error") || !root.has("access_token")) {
        return new TokenExchange(
            false,
            null,
            null,
            root.path("error").path("message").asText("Token exchange failed"));
      }
      Long expires =
          root.has("expires_in") && root.get("expires_in").canConvertToLong()
              ? root.get("expires_in").asLong()
              : null;
      return new TokenExchange(true, root.path("access_token").asText(), expires, null);
    } catch (Exception e) {
      return new TokenExchange(false, null, null, e.getMessage());
    }
  }

  private JsonNode getAuthed(String url, String accessToken) throws Exception {
    return getRaw(url, accessToken);
  }

  private JsonNode getRaw(String url, String accessToken) throws Exception {
    Exception last = null;
    for (int attempt = 1; attempt <= 3; attempt++) {
      try {
        HttpRequest.Builder b =
            HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(45))
                .GET()
                .header("Accept", "application/json");
        if (accessToken != null && !accessToken.isBlank()) {
          b.header("Authorization", "Bearer " + accessToken);
        }
        HttpResponse<String> res = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        JsonNode root = mapper.readTree(res.body() == null ? "{}" : res.body());
        int code = root.path("error").path("code").asInt(0);
        // 4 = app rate limit, 17 = user request limit, 613 = rate
        if ((code == 4 || code == 17 || code == 613 || res.statusCode() == 429) && attempt < 3) {
          Thread.sleep(250L * attempt * attempt);
          continue;
        }
        return root;
      } catch (InterruptedException ie) {
        Thread.currentThread().interrupt();
        throw ie;
      } catch (Exception e) {
        last = e;
        if (attempt < 3) {
          Thread.sleep(200L * attempt);
          continue;
        }
      }
    }
    throw last == null ? new IllegalStateException("Meta Graph request failed") : last;
  }

  private JsonNode postForm(String url, String accessToken, Map<String, Object> body)
      throws Exception {
    StringBuilder form = new StringBuilder();
    for (Map.Entry<String, Object> e : body.entrySet()) {
      if (e.getValue() == null) {
        continue;
      }
      if (form.length() > 0) {
        form.append('&');
      }
      form.append(enc(e.getKey())).append('=').append(enc(String.valueOf(e.getValue())));
    }
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(60))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("Authorization", "Bearer " + accessToken)
            .POST(HttpRequest.BodyPublishers.ofString(form.toString()))
            .build();
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    return mapper.readTree(res.body());
  }

  /**
   * Best-effort delete (used to roll back a half-created launch). Returns false instead of
   * throwing, so a cleanup problem never hides the original error.
   */
  public boolean deleteObject(String objectId, String accessToken) {
    try {
      HttpRequest req =
          HttpRequest.newBuilder(URI.create(graphRoot() + "/" + objectId))
              .timeout(Duration.ofSeconds(30))
              .header("Authorization", "Bearer " + accessToken)
              .DELETE()
              .build();
      HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
      JsonNode root = mapper.readTree(res.body() == null ? "{}" : res.body());
      return !root.has("error") && root.path("success").asBoolean(res.statusCode() < 300);
    } catch (InterruptedException ie) {
      Thread.currentThread().interrupt();
      return false;
    } catch (Exception e) {
      return false;
    }
  }

  /** DELETE on a Graph object; throws Meta's error (deleting a campaign also deletes its ad sets and ads). */
  public void deleteObjectOrThrow(String objectId, String accessToken) throws Exception {
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(graphRoot() + "/" + objectId))
            .timeout(Duration.ofSeconds(30))
            .header("Authorization", "Bearer " + accessToken)
            .DELETE()
            .build();
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    JsonNode root = mapper.readTree(res.body() == null || res.body().isBlank() ? "{}" : res.body());
    throwIfError(root, objectId);
  }

  private static void throwIfError(JsonNode root, String path) {
    if (root.has("error")) {
      throw new IllegalStateException(formatMetaError(path, root.path("error")));
    }
  }

  private static List<NamedId> namedList(JsonNode data) {
    List<NamedId> out = new ArrayList<>();
    if (data != null && data.isArray()) {
      for (JsonNode n : data) {
        out.add(new NamedId(n.path("id").asText(), n.path("name").asText("")));
      }
    }
    return out;
  }

  private static String textOrNull(JsonNode n) {
    if (n == null || n.isMissingNode() || n.isNull()) {
      return null;
    }
    String t = n.asText();
    return t == null || t.isBlank() ? null : t;
  }

  private static String enc(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  private static String encode(Map<String, String> q) {
    StringBuilder sb = new StringBuilder();
    for (Map.Entry<String, String> e : q.entrySet()) {
      if (sb.length() > 0) {
        sb.append('&');
      }
      sb.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
    }
    return sb.toString();
  }
}

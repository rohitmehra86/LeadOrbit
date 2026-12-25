package com.leadorbit.meta;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaCacheStore;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Meta results served from LeadOrbit's database. Campaign pages read the saved copy when it is
 * younger than {@link #fresh}; otherwise (or on Refresh) they read Meta and save the answer. A
 * background job refreshes saved copies, so most page views never wait for Facebook. Edits,
 * pause and delete clear the copy, so a status change shows at once. Lead counts always come
 * fresh from our own database. If Meta can't be reached, an older copy is shown with a note.
 */
@Service
public class MetaResultsCache {

  private static final Logger log = LoggerFactory.getLogger(MetaResultsCache.class);
  static final String OVERVIEW = "overview";
  private static final TypeReference<LinkedHashMap<String, Object>> MAP = new TypeReference<>() {};

  private final CampaignOverviewService overview;
  private final MetaPerformanceService performance;
  private final MetaCacheStore store;
  private final LeadStore leads;
  private final ObjectMapper mapper;
  private final Duration fresh;
  private final int maxCampaignsPerOrg;

  public MetaResultsCache(
      CampaignOverviewService overview,
      MetaPerformanceService performance,
      MetaCacheStore store,
      LeadStore leads,
      ObjectMapper mapper,
      @Value("${leadorbit.meta.cache.fresh-minutes:15}") long freshMinutes,
      @Value("${leadorbit.meta.cache.max-campaigns-per-org:20}") int maxCampaignsPerOrg) {
    this.overview = overview;
    this.performance = performance;
    this.store = store;
    this.leads = leads;
    this.mapper = mapper;
    this.fresh = Duration.ofMinutes(Math.max(1, freshMinutes));
    this.maxCampaignsPerOrg = maxCampaignsPerOrg;
  }

  static String perfKey(String metaCampaignId) {
    return "perf:" + metaCampaignId;
  }

  /** The campaign list summary. {@code refresh} = the user pressed Refresh. */
  public Map<String, Object> overview(String orgId, boolean refresh) throws Exception {
    Map<String, Object> out =
        cached(
            orgId,
            OVERVIEW,
            refresh,
            () -> overview.overview(orgId),
            o -> Boolean.TRUE.equals(o.get("live")),
            cachedCopy -> sameCampaigns(orgId, cachedCopy));
    freshLeadCounts(orgId, out);
    return out;
  }

  /** One campaign's results. {@code refresh} = the user pressed Refresh. */
  public Map<String, Object> performance(String orgId, String metaCampaignId, boolean refresh)
      throws Exception {
    Map<String, Object> out =
        cached(
            orgId,
            perfKey(metaCampaignId),
            refresh,
            () -> performance.performance(orgId, metaCampaignId),
            p -> !Boolean.TRUE.equals(p.get("demo")),
            cachedCopy -> true);
    LeadStore.Funnel f = leads.funnelByCampaign(orgId).get(metaCampaignId);
    out.put("leads", f == null ? 0 : f.leads());
    out.put("funnel", funnelMap(f));
    return out;
  }

  /** Clears saved results after LeadOrbit changed the campaign on Meta. */
  public void invalidate(String orgId, String metaCampaignId) {
    store.remove(orgId, OVERVIEW, perfKey(metaCampaignId == null ? "" : metaCampaignId.trim()));
  }

  /**
   * Background refresh: every org's campaign list, then results of its running campaigns. Copies
   * a page view saved recently are skipped. Runs every 15 minutes while the server is up.
   */
  @Scheduled(
      initialDelayString = "${leadorbit.meta.cache.initial-delay-ms:120000}",
      fixedDelayString = "${leadorbit.meta.cache.refresh-ms:900000}")
  public void refreshAll() {
    for (String orgId : safeOrgs()) {
      try {
        refreshOrg(orgId);
      } catch (Exception e) {
        log.warn("Background Meta refresh failed for org {}: {}", orgId, e.getMessage());
      }
    }
  }

  void refreshOrg(String orgId) throws Exception {
    Duration skipIfYounger = fresh.dividedBy(3);
    Map<String, Object> list =
        recentlySaved(orgId, OVERVIEW, skipIfYounger)
            ? overview(orgId, false)
            : overview(orgId, true);
    if (!(list.get("items") instanceof Map<?, ?> items)) return;
    int done = 0;
    for (var e : items.entrySet()) {
      if (done >= maxCampaignsPerOrg) break;
      String id = String.valueOf(e.getKey());
      Object phase = e.getValue() instanceof Map<?, ?> s ? s.get("phase") : null;
      boolean running = "live".equals(phase) || "in_review".equals(phase);
      if (!running || id.startsWith("demo_") || recentlySaved(orgId, perfKey(id), skipIfYounger)) continue;
      try {
        performance(orgId, id, true);
      } catch (Exception ex) {
        log.debug("Background results refresh skipped for {}: {}", id, ex.getMessage());
      }
      done++;
    }
  }

  // ---- internals

  private Map<String, Object> cached(
      String orgId,
      String key,
      boolean refresh,
      Callable<Map<String, Object>> live,
      java.util.function.Predicate<Map<String, Object>> worthSaving,
      java.util.function.Predicate<Map<String, Object>> stillValid)
      throws Exception {
    Optional<MetaCacheStore.Entry> saved = store.get(orgId, key);
    Optional<Map<String, Object>> savedMap = saved.flatMap(this::parse);
    if (!refresh
        && savedMap.isPresent()
        && Duration.between(saved.get().fetchedAt(), Instant.now()).compareTo(fresh) < 0
        && stillValid.test(savedMap.get())) {
      return withTime(savedMap.get(), saved.get().fetchedAt(), true);
    }
    Map<String, Object> answer;
    try {
      answer = new LinkedHashMap<>(live.call());
    } catch (Exception e) {
      if (savedMap.isEmpty()) throw e;
      Map<String, Object> old = withTime(savedMap.get(), saved.get().fetchedAt(), true);
      old.put("staleWarning", "Couldn't reach Meta just now. Showing results saved earlier.");
      return old;
    }
    Instant now = Instant.now();
    if (worthSaving.test(answer)) {
      try {
        Map<String, Object> toSave = new LinkedHashMap<>(answer);
        toSave.remove("removed"); // a one-time note, not part of the saved results
        store.put(orgId, key, mapper.writeValueAsString(toSave), now);
      } catch (Exception e) {
        log.debug("Meta results not saved: {}", e.getMessage());
      }
    }
    return withTime(answer, now, false);
  }

  private Optional<Map<String, Object>> parse(MetaCacheStore.Entry e) {
    try {
      return Optional.of(mapper.readValue(e.payload(), MAP));
    } catch (Exception ex) {
      return Optional.empty();
    }
  }

  private static Map<String, Object> withTime(Map<String, Object> m, Instant at, boolean fromCache) {
    Map<String, Object> out = new LinkedHashMap<>(m);
    out.put("cachedAt", at.toString());
    out.put("fromCache", fromCache);
    return out;
  }

  private boolean recentlySaved(String orgId, String key, Duration within) {
    return store
        .get(orgId, key)
        .map(e -> Duration.between(e.fetchedAt(), Instant.now()).compareTo(within) < 0)
        .orElse(false);
  }

  /** A saved list is only reused while it covers exactly the campaigns LeadOrbit has now. */
  private boolean sameCampaigns(String orgId, Map<String, Object> cachedCopy) {
    Set<String> now = new LinkedHashSet<>();
    for (LeadStore.LaunchPlan p : leads.listLaunchPlans(orgId)) {
      if (p.metaCampaignId() != null && !p.metaCampaignId().isBlank()) now.add(p.metaCampaignId());
    }
    return cachedCopy.get("items") instanceof Map<?, ?> items && items.keySet().equals(now);
  }

  /** New leads arrive all the time: counts always come from our database, not the saved copy. */
  @SuppressWarnings("unchecked")
  private void freshLeadCounts(String orgId, Map<String, Object> out) {
    if (!(out.get("items") instanceof Map<?, ?> items)) return;
    Map<String, LeadStore.Funnel> funnels = leads.funnelByCampaign(orgId);
    Map<String, Object> copy = new LinkedHashMap<>();
    for (var e : items.entrySet()) {
      if (e.getValue() instanceof Map<?, ?> s) {
        Map<String, Object> row = new LinkedHashMap<>((Map<String, Object>) s);
        LeadStore.Funnel f = funnels.get(String.valueOf(e.getKey()));
        row.put("leads", f == null ? 0 : f.leads());
        row.put("funnel", funnelMap(f));
        copy.put(String.valueOf(e.getKey()), row);
      }
    }
    out.put("items", copy);
  }

  /** Leads → talked to → site visits → deals, from the CRM. */
  static Map<String, Object> funnelMap(LeadStore.Funnel f) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("leads", f == null ? 0 : f.leads());
    m.put("contacted", f == null ? 0 : f.contacted());
    m.put("siteVisits", f == null ? 0 : f.siteVisits());
    m.put("deals", f == null ? 0 : f.deals());
    return m;
  }

  private java.util.List<String> safeOrgs() {
    try {
      return leads.orgsWithCampaigns();
    } catch (Exception e) {
      log.warn("Background Meta refresh couldn't list orgs: {}", e.getMessage());
      return java.util.List.of();
    }
  }
}

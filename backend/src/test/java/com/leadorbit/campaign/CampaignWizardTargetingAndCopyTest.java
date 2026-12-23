package com.leadorbit.campaign;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.billing.QuotaService;
import com.leadorbit.media.StudioWizardBridge;
import com.leadorbit.meta.MetaLaunchService;
import com.leadorbit.meta.MetaTargetingAdapter;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.UserStore;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class CampaignWizardTargetingAndCopyTest {

  private static final String HIMACHAL =
      """
      {"type":"FeatureCollection","features":[
        {"type":"Feature","id":"s","properties":{"id":"s","name":"Shimla","regionType":"radius","radiusKm":20,"center":{"lat":31.1048,"lng":77.1734}},"geometry":{"type":"Point","coordinates":[77.1734,31.1048]}},
        {"type":"Feature","id":"o","properties":{"id":"o","name":"Solan","regionType":"radius","radiusKm":20,"center":{"lat":30.9045,"lng":77.0967}},"geometry":{"type":"Point","coordinates":[77.0967,30.9045]}},
        {"type":"Feature","id":"d","properties":{"id":"d","name":"Dharamshala","regionType":"radius","radiusKm":20,"center":{"lat":32.2190,"lng":76.3234}},"geometry":{"type":"Point","coordinates":[76.3234,32.2190]}},
        {"type":"Feature","id":"k","properties":{"id":"k","name":"Kangra","regionType":"radius","radiusKm":20,"center":{"lat":32.0998,"lng":76.2691}},"geometry":{"type":"Point","coordinates":[76.2691,32.0998]}}
      ]}
      """;

  @Mock OrgAccessService access;
  @Mock QuotaService quotas;
  @Mock MetaLaunchService launch;
  @Mock UserStore users;
  @Mock JdbcTemplate jdbc;
  @Mock StudioWizardBridge bridge;

  CampaignWizardService wizard;

  @BeforeEach
  void setUp() {
    wizard =
        new CampaignWizardService(
            access,
            quotas,
            launch,
            new MetaTargetingAdapter(new ObjectMapper()),
            users,
            jdbc,
            new ObjectMapper(),
            bridge);
    doNothing().when(quotas).assertCanLaunchCampaign(anyString());
    lenient()
        .doAnswer(inv -> 1)
        .when(jdbc)
        .update(anyString(), any(), any(), any(), any(), any(), any());
  }

  @Test
  void publishSendsEveryMappedCircleAndTheEditedAdText() throws Exception {
    when(access.requireMembership("org1")).thenReturn("user1");
    when(launch.prepare(eq("org1"), anyMap()))
        .thenAnswer(
            inv -> {
              @SuppressWarnings("unchecked")
              Map<String, Object> draft = new LinkedHashMap<>(inv.getArgument(1));
              draft.put("status", "prepared");
              return draft;
            });

    Map<String, Object> brief = baseBrief();
    brief.put("audienceJson", HIMACHAL);
    brief.put("ageMin", 28);
    brief.put("ageMax", 48);
    brief.put("gender", "male");
    brief.put("incomeBracket", "in_top_10");
    brief.put("detailedTargeting", List.of(Map.of("id", "6003139266461", "name", "Property")));
    brief.put(
        "copyEdits",
        Map.of("A", Map.of("primaryText", "Edited Chirag caption", "headline", "Homes in Shimla")));

    wizard.launch("org1", brief, "A", false, false, null);

    ArgumentCaptor<Map<String, Object>> draftCap = ArgumentCaptor.forClass(Map.class);
    org.mockito.Mockito.verify(launch).prepare(eq("org1"), draftCap.capture());
    Map<String, Object> draft = draftCap.getValue();
    assertThat(draft.get("primaryText")).isEqualTo("Edited Chirag caption");
    assertThat(draft.get("headline")).isEqualTo("Homes in Shimla");

    @SuppressWarnings("unchecked")
    Map<String, Object> targeting = (Map<String, Object>) draft.get("metaTargeting");
    @SuppressWarnings("unchecked")
    Map<String, Object> geo = (Map<String, Object>) targeting.get("geoLocations");
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> locs = (List<Map<String, Object>>) geo.get("custom_locations");
    assertThat(locs).hasSize(4);
    assertThat(locs.stream().map(l -> l.get("name")).toList())
        .containsExactly("Shimla", "Solan", "Dharamshala", "Kangra");
    String targetingJson = MetaLaunchService.buildTargetingJson(draft, "IN", true);
    assertThat(targetingJson).contains("custom_locations").doesNotContain("countries");
    assertThat(targetingJson).contains("31.1048").contains("32.0998");
    assertThat(draft.get("ageMin")).isEqualTo(28);
    assertThat(draft.get("gender")).isEqualTo("male");
    assertThat(draft.get("incomeBracket")).isEqualTo("in_top_10");
    assertThat(targetingJson).contains("\"age_min\":28").contains("\"age_max\":48");
    assertThat(targetingJson).contains("\"user_age_unknown\":false");
    assertThat(draft.get("detailedTargeting")).isEqualTo(List.of(Map.of("id", "6003139266461", "name", "Property")));
    assertThat(targetingJson).contains("\"id\":\"6003139266461\"").contains("Property");
    assertThat(targetingJson).doesNotContain("genders").doesNotContain("income");
  }

  @Test
  void mappedAreasThatProduceNoMetaLocationsAreRejected() {
    when(access.requireMembership("org1")).thenReturn("user1");
    Map<String, Object> brief = baseBrief();
    brief.put(
        "audienceJson",
        """
        {"type":"FeatureCollection","features":[
          {"type":"Feature","id":"bad","properties":{"id":"bad","name":"Nowhere","regionType":"pin"},
           "geometry":{"type":"Point","coordinates":[77.1,31.1]}}
        ]}
        """);

    assertThatThrownBy(() -> wizard.launch("org1", brief, "A", false, false, null))
        .isInstanceOf(ResponseStatusException.class)
        .hasMessageContaining("could not be sent to Meta");
  }

  private static Map<String, Object> baseBrief() {
    Map<String, Object> brief = new LinkedHashMap<>();
    brief.put("project", "Chirag Premium Heights");
    brief.put("developer", "Chirag Group");
    brief.put("ptype", "Flat");
    brief.put("city", "Shimla");
    brief.put("goal", "Site visits");
    brief.put("budget", 1000);
    brief.put("price", "158");
    return brief;
  }
}

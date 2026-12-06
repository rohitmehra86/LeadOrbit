package com.leadorbit.meta;

import com.leadorbit.store.MetaWebhookEventStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class MetaLeadgenJobProcessor {

  private static final Logger log = LoggerFactory.getLogger(MetaLeadgenJobProcessor.class);

  private final MetaWebhookEventStore events;
  private final MetaLeadgenIngestService ingest;
  private final long abandonedSeconds;

  public MetaLeadgenJobProcessor(
      MetaWebhookEventStore events,
      MetaLeadgenIngestService ingest,
      @Value("${leadorbit.meta.leadgen.abandoned-seconds:300}") long abandonedSeconds) {
    this.events = events;
    this.ingest = ingest;
    this.abandonedSeconds = abandonedSeconds;
  }

  @Scheduled(fixedDelayString = "${leadorbit.meta.leadgen.poll-ms:4000}")
  public void poll() {
    try {
      events.recoverAbandoned(new MetaWebhookEventStore.DurationLike(abandonedSeconds));
      for (var ev : events.claimDue(20)) {
        ingest.processLeadgenId(ev.leadgenId());
      }
    } catch (Exception e) {
      log.warn("Leadgen job poll failed: {}", e.getMessage());
    }
  }
}

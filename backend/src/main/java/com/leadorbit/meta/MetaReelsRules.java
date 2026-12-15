package com.leadorbit.meta;

import java.util.Optional;

/**
 * Meta's Reels ad video rules (Ads Guide → Instagram Reels; Reels-only ads also run on Facebook
 * Reels). Mirrors frontend/src/lib/metaReels.ts. Checked at publish for "Reels only" ads, on the
 * size and length Meta itself measured, so a wrong file stops before any campaign is created.
 */
final class MetaReelsRules {

  static final double RATIO = 9.0 / 16.0;
  /** Meta's aspect-ratio tolerance. */
  static final double RATIO_TOLERANCE = 0.01;
  static final double MAX_SEC = 15 * 60;
  static final int MIN_WIDTH_SHORT = 250;
  static final int MIN_WIDTH_LONG = 500;
  static final double LONG_FROM_SEC = 30;

  private MetaReelsRules() {}

  static boolean nineBySixteen(int width, int height) {
    if (width <= 0 || height <= 0) return false;
    return Math.abs((double) width / height - RATIO) / RATIO <= RATIO_TOLERANCE;
  }

  /** First rule the video breaks, as a message for the customer; empty when it fits Reels. */
  static Optional<String> videoProblem(int width, int height, double lengthSec) {
    if (!nineBySixteen(width, height)) {
      return Optional.of(
          "Reels need a 9:16 vertical video (e.g. 1080×1920), but Meta measured this one at "
              + width
              + "×"
              + height
              + ". Upload a 9:16 video, or choose Everywhere in the wizard.");
    }
    int minWidth = lengthSec >= LONG_FROM_SEC ? MIN_WIDTH_LONG : MIN_WIDTH_SHORT;
    if (width < minWidth) {
      return Optional.of(
          "Meta needs Reels videos"
              + (lengthSec >= LONG_FROM_SEC ? " of 30 seconds or longer" : "")
              + " to be at least "
              + minWidth
              + "px wide. This one is "
              + width
              + "px.");
    }
    if (lengthSec > MAX_SEC) {
      return Optional.of("Reels ads can be at most 15 minutes. Trim the video and upload it again.");
    }
    return Optional.empty();
  }
}

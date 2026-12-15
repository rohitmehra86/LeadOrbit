package com.leadorbit.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class FfmpegVideoComposerTest {

  @Test
  void sanitizeEscapesDrawText() {
    assertEquals("O\\'Reilly\\: sale", FfmpegVideoComposer.sanitizeDrawText("O'Reilly: sale"));
  }

  @Test
  void aspectDefaults() {
    assertEquals(720, FfmpegVideoComposer.defaultWidth("9:16"));
    assertEquals(1280, FfmpegVideoComposer.defaultHeight("9:16"));
    assertEquals(1280, FfmpegVideoComposer.defaultWidth("16:9"));
    assertEquals(720, FfmpegVideoComposer.defaultHeight("16:9"));
  }

  @Test
  void availableDetectsLocalFfmpeg() {
    FfmpegVideoComposer composer = new FfmpegVideoComposer("ffmpeg");
    assumeTrue(composer.available(), "ffmpeg not installed on this runner");
    assertTrue(composer.available());
  }

  @Test
  void burnCaptionsOnGeneratedClip() throws Exception {
    FfmpegVideoComposer composer = new FfmpegVideoComposer("ffmpeg");
    assumeTrue(composer.available(), "ffmpeg not installed on this runner");

    Path work = Files.createTempDirectory("lo-ff-test-");
    Path src = work.resolve("src.mp4");
    // Generate a tiny silent clip with ffmpeg itself.
    Process gen =
        new ProcessBuilder(
                "ffmpeg",
                "-y",
                "-f",
                "lavfi",
                "-i",
                "color=c=blue:s=320x560:d=1",
                "-f",
                "lavfi",
                "-i",
                "anullsrc=r=44100:cl=stereo",
                "-shortest",
                "-c:v",
                "libx264",
                "-pix_fmt",
                "yuv420p",
                "-c:a",
                "aac",
                src.toAbsolutePath().toString())
            .redirectErrorStream(true)
            .start();
    assumeTrue(gen.waitFor(30, TimeUnit.SECONDS) && gen.exitValue() == 0, "could not seed test mp4");

    byte[] bytes = Files.readAllBytes(src);
    var result = composer.burnCaptions(bytes, "Skyline Residences", "Book a visit", "9:16");
    assertTrue(result.bytes().length > 500);
    assertEquals("video/mp4", result.contentType());
    assertTrue(result.filterSummary().contains("captions"));
    assertTrue(result.filterSummary().contains("cta"));
  }

  @Test
  void buildCommandIncludesLayers() throws Exception {
    Path base = Files.createTempFile("base", ".mp4");
    Path avatar = Files.createTempFile("av", ".mp4");
    Path logo = Files.createTempFile("lg", ".png");
    Path out = Files.createTempFile("out", ".mp4");
    var req =
        new FfmpegVideoComposer.ComposeRequest(
            null, null, "http://a", "http://l", null, "Cap", "CTA", "9:16", 720, 1280);
    List<String> cmd =
        FfmpegVideoComposer.buildCommand("ffmpeg", base, avatar, logo, null, out, 720, 1280, req);
    String joined = String.join(" ", cmd);
    assertTrue(joined.contains("filter_complex"));
    assertTrue(joined.contains("drawtext"));
    assertTrue(joined.contains("overlay"));
    assertFalse(joined.contains("amix")); // no music input
  }
}

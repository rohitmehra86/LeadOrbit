package com.leadorbit.media;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Final-pass video composition with FFmpeg: base footage/clip + optional avatar PiP, burned
 * captions, logo watermark, background music, and CTA end badge. Requires a local {@code ffmpeg}
 * binary.
 */
@Component
public class FfmpegVideoComposer {

  private static final Logger log = LoggerFactory.getLogger(FfmpegVideoComposer.class);

  public record ComposeRequest(
      byte[] baseVideoBytes,
      String baseVideoUrl,
      /** Prefer a local file over {@code baseVideoBytes} to avoid holding duplicate arrays. */
      Path baseVideoFile,
      String avatarVideoUrl,
      String logoImageUrl,
      String musicUrl,
      String captionText,
      String ctaText,
      String aspectRatio,
      int targetWidth,
      int targetHeight) {
    /** Convenience for callers that only have in-memory bytes (tests / legacy). */
    public ComposeRequest(
        byte[] baseVideoBytes,
        String baseVideoUrl,
        String avatarVideoUrl,
        String logoImageUrl,
        String musicUrl,
        String captionText,
        String ctaText,
        String aspectRatio,
        int targetWidth,
        int targetHeight) {
      this(
          baseVideoBytes,
          baseVideoUrl,
          null,
          avatarVideoUrl,
          logoImageUrl,
          musicUrl,
          captionText,
          ctaText,
          aspectRatio,
          targetWidth,
          targetHeight);
    }
  }

  public record ComposeResult(byte[] bytes, String contentType, String filterSummary) {}

  /**
   * File-backed compose result. Caller must {@link #close()} to delete the work directory (and
   * output) after uploading.
   */
  public record ComposeFileResult(Path outputFile, Path workDir, String contentType, String filterSummary)
      implements AutoCloseable {
    @Override
    public void close() {
      deleteRecursive(workDir);
    }
  }

  private final String ffmpegPath;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
  private final AtomicReference<Process> activeProcess = new AtomicReference<>();

  public FfmpegVideoComposer(@Value("${leadorbit.ffmpeg.path:ffmpeg}") String ffmpegPath) {
    this.ffmpegPath = ffmpegPath == null || ffmpegPath.isBlank() ? "ffmpeg" : ffmpegPath.trim();
  }

  /** Best-effort interrupt of the in-flight FFmpeg process (graceful shutdown). */
  public void cancelActive() {
    Process p = activeProcess.get();
    if (p != null && p.isAlive()) {
      p.destroyForcibly();
    }
  }

  public boolean available() {
    try {
      Process p = new ProcessBuilder(ffmpegPath, "-version").redirectErrorStream(true).start();
      boolean finished = p.waitFor(5, TimeUnit.SECONDS);
      return finished && p.exitValue() == 0;
    } catch (Exception e) {
      return false;
    }
  }

  public ComposeResult compose(ComposeRequest req) throws Exception {
    return compose(req, null);
  }

  /**
   * Runs FFmpeg composition. When {@code cancelled} flips to true (or {@link #cancelActive()} is
   * called), the process is destroyed and an exception is thrown without inventing output.
   */
  public ComposeResult compose(ComposeRequest req, AtomicBoolean cancelled) throws Exception {
    try (ComposeFileResult file = composeToFile(req, cancelled)) {
      byte[] bytes = Files.readAllBytes(file.outputFile());
      if (bytes.length < 100) {
        throw new IllegalStateException("ffmpeg produced empty output");
      }
      return new ComposeResult(bytes, file.contentType(), file.filterSummary());
    }
  }

  /**
   * Runs FFmpeg and leaves the output on disk so callers can stream-upload without a second
   * in-memory copy of the finished MP4. Closes the result to delete temps.
   */
  public ComposeFileResult composeToFile(ComposeRequest req, AtomicBoolean cancelled)
      throws Exception {
    if (!available()) {
      throw new IllegalStateException("ffmpeg binary not available at path: " + ffmpegPath);
    }
    Path work = Files.createTempDirectory("lo-compose-");
    Process proc = null;
    boolean success = false;
    try {
      Path base = work.resolve("base.mp4");
      if (req.baseVideoFile() != null && Files.isRegularFile(req.baseVideoFile())) {
        Files.copy(req.baseVideoFile(), base);
      } else if (req.baseVideoBytes() != null && req.baseVideoBytes().length > 0) {
        Files.write(base, req.baseVideoBytes());
      } else if (req.baseVideoUrl() != null && !req.baseVideoUrl().isBlank()) {
        downloadToFile(req.baseVideoUrl(), base);
      } else {
        throw new IllegalArgumentException("base video bytes, file, or URL required");
      }

      Path avatar = null;
      if (req.avatarVideoUrl() != null && !req.avatarVideoUrl().isBlank()) {
        avatar = work.resolve("avatar.mp4");
        downloadToFile(req.avatarVideoUrl(), avatar);
      }
      Path logo = null;
      if (req.logoImageUrl() != null && !req.logoImageUrl().isBlank()) {
        logo = work.resolve("logo.png");
        downloadToFile(req.logoImageUrl(), logo);
      }
      Path music = null;
      if (req.musicUrl() != null && !req.musicUrl().isBlank()) {
        music = work.resolve("music.mp3");
        downloadToFile(req.musicUrl(), music);
      }

      int width = req.targetWidth() > 0 ? req.targetWidth() : defaultWidth(req.aspectRatio());
      int height = req.targetHeight() > 0 ? req.targetHeight() : defaultHeight(req.aspectRatio());
      Path out = work.resolve("out.mp4");

      List<String> cmd =
          buildCommand(ffmpegPath, base, avatar, logo, music, out, width, height, req);
      ProcessBuilder pb = new ProcessBuilder(cmd);
      pb.redirectErrorStream(true);
      final Process running = pb.start();
      proc = running;
      activeProcess.set(running);
      StringBuilder logBuf = new StringBuilder();
      Thread drain =
          Thread.ofVirtual()
              .name("ffmpeg-drain")
              .start(
                  () -> {
                    try (var in = running.getInputStream()) {
                      byte[] buf = new byte[4096];
                      int n;
                      while ((n = in.read(buf)) >= 0) {
                        if (logBuf.length() < 8_000) {
                          logBuf.append(new String(buf, 0, n, StandardCharsets.UTF_8));
                        }
                      }
                    } catch (IOException ignored) {
                    }
                  });
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(180);
      while (true) {
        if (cancelled != null && cancelled.get()) {
          proc.destroyForcibly();
          throw new IllegalStateException("ffmpeg cancelled");
        }
        boolean finished = proc.waitFor(1, TimeUnit.SECONDS);
        if (finished) {
          break;
        }
        if (System.nanoTime() > deadline) {
          proc.destroyForcibly();
          throw new IllegalStateException("ffmpeg timed out");
        }
      }
      drain.join(TimeUnit.SECONDS.toMillis(5));
      String logOut = logBuf.toString();
      if (proc.exitValue() != 0) {
        log.warn("ffmpeg failed: {}", truncate(logOut));
        throw new IllegalStateException("ffmpeg exit " + proc.exitValue() + ": " + truncate(logOut));
      }
      if (!Files.isRegularFile(out) || Files.size(out) < 100) {
        throw new IllegalStateException("ffmpeg produced empty output");
      }
      success = true;
      return new ComposeFileResult(out, work, "video/mp4", summarize(req));
    } finally {
      if (proc != null) {
        activeProcess.compareAndSet(proc, null);
      }
      if (!success) {
        deleteRecursive(work);
      }
    }
  }

  /** Caption/CTA-only pass on an already-generated clip. */
  public ComposeResult burnCaptions(
      byte[] baseVideoBytes, String captionText, String ctaText, String aspectRatio)
      throws Exception {
    return compose(
        new ComposeRequest(
            baseVideoBytes,
            null,
            null,
            null,
            null,
            captionText,
            ctaText,
            aspectRatio,
            defaultWidth(aspectRatio),
            defaultHeight(aspectRatio)));
  }

  static List<String> buildCommand(
      String ffmpegPath,
      Path base,
      Path avatar,
      Path logo,
      Path music,
      Path out,
      int width,
      int height,
      ComposeRequest req) {
    List<String> cmd = new ArrayList<>();
    cmd.add(ffmpegPath);
    cmd.add("-y");
    cmd.add("-i");
    cmd.add(base.toAbsolutePath().toString());
    Integer avatarIdx = null;
    Integer logoIdx = null;
    Integer musicIdx = null;
    int idx = 1;
    if (avatar != null) {
      cmd.add("-i");
      cmd.add(avatar.toAbsolutePath().toString());
      avatarIdx = idx++;
    }
    if (logo != null) {
      cmd.add("-i");
      cmd.add(logo.toAbsolutePath().toString());
      logoIdx = idx++;
    }
    if (music != null) {
      cmd.add("-i");
      cmd.add(music.toAbsolutePath().toString());
      musicIdx = idx;
    }

    StringBuilder fc = new StringBuilder();
    fc.append(
        String.format(
            Locale.ROOT,
            "[0:v]scale=%d:%d:force_original_aspect_ratio=decrease,"
                + "pad=%d:%d:(ow-iw)/2:(oh-ih)/2,setsar=1[base]",
            width,
            height,
            width,
            height));
    String current = "base";
    if (avatarIdx != null) {
      int pipW = Math.max(160, width / 3);
      fc.append(
          String.format(
              Locale.ROOT,
              ";[%d:v]scale=%d:-1[av];[%s][av]overlay=W-w-24:H-h-24[v1]",
              avatarIdx,
              pipW,
              current));
      current = "v1";
    }
    if (logoIdx != null) {
      int logoW = Math.max(64, width / 8);
      fc.append(
          String.format(
              Locale.ROOT,
              ";[%d:v]scale=%d:-1[lg];[%s][lg]overlay=24:24[v2]",
              logoIdx,
              logoW,
              current));
      current = "v2";
    }
    String caption = sanitizeDrawText(req.captionText());
    if (!caption.isBlank()) {
      fc.append(
          String.format(
              Locale.ROOT,
              ";[%s]drawtext=text='%s':fontcolor=white:fontsize=%d:box=1:boxcolor=black@0.45:"
                  + "boxborderw=12:x=(w-text_w)/2:y=h*0.08[v3]",
              current,
              caption,
              Math.max(18, height / 28)));
      current = "v3";
    }
    String cta = sanitizeDrawText(req.ctaText());
    if (!cta.isBlank()) {
      fc.append(
          String.format(
              Locale.ROOT,
              ";[%s]drawtext=text='%s':fontcolor=white:fontsize=%d:box=1:boxcolor=0xE11D48@0.85:"
                  + "boxborderw=14:x=(w-text_w)/2:y=h-text_h-48[vout]",
              current,
              cta,
              Math.max(20, height / 24)));
    } else {
      fc.append(String.format(Locale.ROOT, ";[%s]null[vout]", current));
    }

    if (musicIdx != null) {
      fc.append(
          String.format(
              Locale.ROOT,
              ";[0:a]volume=1.0[a0];[%d:a]volume=0.25[a1];"
                  + "[a0][a1]amix=inputs=2:duration=first:dropout_transition=2[aout]",
              musicIdx));
    }

    cmd.add("-filter_complex");
    cmd.add(fc.toString());
    cmd.add("-map");
    cmd.add("[vout]");
    if (musicIdx != null) {
      cmd.add("-map");
      cmd.add("[aout]");
    } else {
      cmd.add("-map");
      cmd.add("0:a?");
    }
    cmd.add("-c:v");
    cmd.add("libx264");
    cmd.add("-preset");
    cmd.add("veryfast");
    cmd.add("-crf");
    cmd.add("28");
    // Cap encode threads on small Free instances to reduce peak RSS.
    cmd.add("-threads");
    cmd.add("1");
    cmd.add("-filter_threads");
    cmd.add("1");
    cmd.add("-c:a");
    cmd.add("aac");
    cmd.add("-b:a");
    cmd.add("96k");
    cmd.add("-shortest");
    cmd.add("-movflags");
    cmd.add("+faststart");
    cmd.add(out.toAbsolutePath().toString());
    return cmd;
  }

  private void downloadToFile(String url, Path dest) throws IOException, InterruptedException {
    HttpResponse<Path> res =
        http.send(
            HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(2)).GET().build(),
            HttpResponse.BodyHandlers.ofFile(dest));
    if (res.statusCode() >= 300) {
      Files.deleteIfExists(dest);
      throw new IOException("Download failed HTTP " + res.statusCode() + " for " + truncate(url));
    }
  }

  static int defaultWidth(String aspect) {
    if ("16:9".equals(aspect) || "landscape".equals(aspect)) return 1280;
    return 720;
  }

  static int defaultHeight(String aspect) {
    if ("16:9".equals(aspect) || "landscape".equals(aspect)) return 720;
    return 1280;
  }

  static String sanitizeDrawText(String raw) {
    if (raw == null) return "";
    String s =
        raw.replace("\\", "\\\\")
            .replace("'", "\\'")
            .replace(":", "\\:")
            .replace("%", "\\%")
            .replace("\n", " ")
            .replace("\r", " ")
            .trim();
    if (s.length() > 120) s = s.substring(0, 117) + "...";
    return s;
  }

  private static String summarize(ComposeRequest req) {
    List<String> parts = new ArrayList<>();
    parts.add("base");
    if (req.avatarVideoUrl() != null && !req.avatarVideoUrl().isBlank()) parts.add("avatar-pip");
    if (req.logoImageUrl() != null && !req.logoImageUrl().isBlank()) parts.add("logo");
    if (req.musicUrl() != null && !req.musicUrl().isBlank()) parts.add("music");
    if (req.captionText() != null && !req.captionText().isBlank()) parts.add("captions");
    if (req.ctaText() != null && !req.ctaText().isBlank()) parts.add("cta");
    return String.join("+", parts);
  }

  private static void deleteRecursive(Path dir) {
    try {
      if (dir == null || !Files.exists(dir)) return;
      try (var walk = Files.walk(dir)) {
        walk.sorted((a, b) -> b.compareTo(a))
            .forEach(
                p -> {
                  try {
                    Files.deleteIfExists(p);
                  } catch (IOException ignored) {
                  }
                });
      }
    } catch (IOException ignored) {
    }
  }

  private static String truncate(String s) {
    if (s == null) return "";
    return s.length() > 400 ? s.substring(0, 400) + "…" : s;
  }
}

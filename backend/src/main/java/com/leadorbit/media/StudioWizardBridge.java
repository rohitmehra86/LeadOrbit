package com.leadorbit.media;

import com.leadorbit.store.CreativeAssetStore;
import com.leadorbit.store.CreativeAssetStore.Asset;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Bridges approved Creative Studio assets into {@code lo_media_assets} so the existing Campaign
 * Wizard + {@link com.leadorbit.meta.MetaLaunchService} publish path can use {@code creativeMediaId}.
 * Does not call Meta Graph itself.
 */
@Service
public class StudioWizardBridge {

  private final CreativeAssetStore assets;
  private final SupabaseStorageService storage;
  private final CreativeMediaService media;
  private final JdbcTemplate jdbc;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();

  public StudioWizardBridge(
      CreativeAssetStore assets,
      SupabaseStorageService storage,
      CreativeMediaService media,
      JdbcTemplate jdbc) {
    this.assets = assets;
    this.storage = storage;
    this.media = media;
    this.jdbc = jdbc;
  }

  public CreativeMediaService.MediaAsset importApprovedAsset(
      String orgId, String userId, String studioAssetId) throws Exception {
    Asset asset =
        assets
            .find(orgId, studioAssetId)
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Studio asset not found"));
    if (!"approved".equalsIgnoreCase(asset.status())) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Approve the creative in Studio before exporting to the Wizard");
    }
    if (!storage.configured()) {
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE, "Supabase Storage required to export Studio assets");
    }
    boolean video =
        asset.mediaKind() != null
            && (asset.mediaKind().toLowerCase(Locale.ROOT).contains("video")
                || "presenter_video".equalsIgnoreCase(asset.mediaKind()));
    String kind = video ? CreativeMediaService.KIND_VIDEO : CreativeMediaService.KIND_IMAGE;
    String contentType = video ? "video/mp4" : "image/png";
    byte[] bytes = loadBytes(orgId, asset, video);
    if (bytes == null || bytes.length == 0) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not load studio media bytes");
    }
    long maxBytes = video ? media.videoMaxBytes() : CreativeMediaService.MAX_IMAGE_BYTES;
    if (bytes.length > maxBytes) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST,
          "Studio media exceeds " + (maxBytes / (1024 * 1024)) + "MB limit");
    }
    String safeName =
        (video ? "studio-video-" : "studio-image-")
            + studioAssetId.replaceAll("[^a-zA-Z0-9-]", "")
            + (video ? ".mp4" : ".png");
    String folder = "creatives/" + kind;
    var uploaded = storage.upload(orgId, folder, safeName, contentType, bytes);
    if (!uploaded.ok() || uploaded.path() == null) {
      throw new ResponseStatusException(
          HttpStatus.BAD_GATEWAY,
          "Storage upload failed: " + (uploaded.error() == null ? "unknown" : uploaded.error()));
    }
    String id = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_media_assets
          (id, org_id, property_id, path, public_url, content_type, created_by,
           kind, size_bytes, file_name, storage_backend)
        VALUES (?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, ?)
        """,
        id,
        orgId,
        asset.propertyId(),
        uploaded.path(),
        contentType,
        userId,
        kind,
        (long) bytes.length,
        safeName,
        "supabase");
    return new CreativeMediaService.MediaAsset(
        id,
        orgId,
        asset.propertyId(),
        uploaded.path(),
        contentType,
        kind,
        bytes.length,
        safeName,
        "supabase");
  }

  private byte[] loadBytes(String orgId, Asset asset, boolean video) throws Exception {
    String path = asset.imageStoragePath();
    if (path != null && !path.isBlank()) {
      return storage.downloadForOrg(orgId, path);
    }
    String url = video ? asset.videoUrl() : asset.imageUrl();
    if (url == null || url.isBlank()) {
      url = asset.imageUrl();
    }
    if (url == null || url.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Studio asset has no media URL");
    }
    HttpResponse<byte[]> res =
        http.send(
            HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(2)).GET().build(),
            HttpResponse.BodyHandlers.ofByteArray());
    if (res.statusCode() >= 300) {
      throw new ResponseStatusException(
          HttpStatus.BAD_GATEWAY, "Failed to download studio media (HTTP " + res.statusCode() + ")");
    }
    return res.body();
  }
}

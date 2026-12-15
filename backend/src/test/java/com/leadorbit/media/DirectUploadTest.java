package com.leadorbit.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;

/** Browser → Storage direct upload: ticket signing, byte checks and cleanup. */
class DirectUploadTest {

  static final byte[] MP4 = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
  static final byte[] MOV = {0, 0, 0, 0x14, 'f', 't', 'y', 'p', 'q', 't', ' ', ' '};
  static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1};

  /** Storage stand-in: "uploads" are whatever the test puts in {@code objects}. */
  static class FakeStorage extends SupabaseStorageService {
    final Map<String, SupabaseStorageService.ObjectHead> objects = new HashMap<>();
    final List<String> signed = new ArrayList<>();
    final List<String> deleted = new ArrayList<>();

    FakeStorage() {
      super(new ObjectMapper(), "https://p.supabase.co", "sb_secret_x", "leadorbit-media", true);
    }

    @Override
    public Optional<String> createSignedUploadUrl(String path) {
      signed.add(path);
      return Optional.of(absoluteStorageUrl("/object/upload/sign/leadorbit-media/" + path + "?token=t"));
    }

    @Override
    public Optional<ObjectHead> readHead(String path, int n) {
      return Optional.ofNullable(objects.get(path));
    }

    @Override
    public boolean delete(String path) {
      deleted.add(path);
      objects.remove(path);
      return true;
    }
  }

  FakeStorage storage;
  JdbcTemplate jdbc;
  CreativeMediaService media;

  @BeforeEach
  void setUp() {
    DriverManagerDataSource ds =
        new DriverManagerDataSource(
            "jdbc:h2:mem:direct_" + System.nanoTime() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
    jdbc = new JdbcTemplate(ds);
    jdbc.execute(
        "CREATE TABLE lo_media_assets (id VARCHAR(64) PRIMARY KEY, org_id VARCHAR(64), property_id"
            + " VARCHAR(64), path VARCHAR(1024), public_url VARCHAR(2048), content_type"
            + " VARCHAR(128), created_by VARCHAR(64), kind VARCHAR(32), size_bytes BIGINT,"
            + " file_name VARCHAR(255), storage_backend VARCHAR(32))");
    storage = new FakeStorage();
    media = new CreativeMediaService(jdbc, storage, "", "jwt-secret", 50);
  }

  private String upload(CreativeMediaService.DirectUpload d, byte[] head, long size) {
    String path = storage.signed.get(storage.signed.size() - 1);
    storage.objects.put(path, new SupabaseStorageService.ObjectHead(head, size));
    return path;
  }

  @Test
  void largeMovUploadsDirectlyAndIsRecorded() throws Exception {
    long size = 40L * 1024 * 1024;
    CreativeMediaService.DirectUpload d =
        media.startDirectUpload("org1", "video", "prop-1", "IMG_0042.MOV", "video/quicktime", size);
    assertThat(d.uploadUrl())
        .startsWith("https://p.supabase.co/storage/v1/object/upload/sign/leadorbit-media/org1/creatives/video/")
        .contains("IMG_0042.MOV");
    assertThat(d.contentType()).isEqualTo("video/quicktime");
    assertThat(d.maxBytes()).isEqualTo(50L * 1024 * 1024);
    String path = upload(d, MOV, size);

    CreativeMediaService.MediaAsset a = media.completeDirectUpload("org1", "user1", d.ticket());
    assertThat(a.path()).isEqualTo(path);
    assertThat(a.kind()).isEqualTo("video");
    assertThat(a.contentType()).isEqualTo("video/quicktime");
    assertThat(a.sizeBytes()).isEqualTo(size);
    assertThat(a.propertyId()).isEqualTo("prop-1");
    assertThat(a.storageBackend()).isEqualTo("supabase");
    assertThat(media.find("org1", a.id())).isPresent();

    // Retrying completion (e.g. a dropped response) returns the same asset, no duplicate row.
    assertThat(media.completeDirectUpload("org1", "user1", d.ticket()).id()).isEqualTo(a.id());
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM lo_media_assets", Integer.class)).isEqualTo(1);
  }

  @Test
  void rejectsOversizeAndWrongTypeBeforeIssuingALink() {
    assertThatThrownBy(
            () -> media.startDirectUpload("org1", "video", null, "a.mp4", "video/mp4", 50L * 1024 * 1024 + 1))
        .isInstanceOfSatisfying(
            ResponseStatusException.class,
            e -> {
              assertThat(e.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
              assertThat(e.getReason()).contains("50 MB");
            });
    assertThatThrownBy(() -> media.startDirectUpload("org1", "video", null, "a.avi", "video/x-msvideo", 10))
        .hasMessageContaining("MP4 or MOV");
    assertThatThrownBy(() -> media.startDirectUpload("org1", "video", "../x", "a.mp4", "video/mp4", 10))
        .hasMessageContaining("Invalid property");
    assertThat(storage.signed).isEmpty();
  }

  @Test
  void deletesFilesWhoseBytesAreNotAVideoOrTooBig() {
    CreativeMediaService.DirectUpload d =
        media.startDirectUpload("org1", "video", null, "a.mp4", "video/mp4", 100);
    String path = upload(d, JPEG, 100);
    assertThatThrownBy(() -> media.completeDirectUpload("org1", "u", d.ticket()))
        .hasMessageContaining("MP4 or MOV");
    assertThat(storage.deleted).containsExactly(path);

    // Browser declared 100 bytes but actually stored more than the limit.
    CreativeMediaService.DirectUpload d2 =
        media.startDirectUpload("org1", "video", null, "b.mp4", "video/mp4", 100);
    String path2 = upload(d2, MP4, 60L * 1024 * 1024);
    assertThatThrownBy(() -> media.completeDirectUpload("org1", "u", d2.ticket()))
        .hasMessageContaining("50 MB");
    assertThat(storage.deleted).contains(path2);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM lo_media_assets", Integer.class)).isZero();
  }

  @Test
  void ticketIsBoundToTheOrgAndTamperProof() {
    CreativeMediaService.DirectUpload d =
        media.startDirectUpload("org1", "video", null, "a.mp4", "video/mp4", 100);
    upload(d, MP4, 100);
    assertThatThrownBy(() -> media.completeDirectUpload("org2", "u", d.ticket()))
        .hasMessageContaining("expired");
    String forged = d.ticket().substring(0, d.ticket().lastIndexOf('.')) + ".AAAA";
    assertThatThrownBy(() -> media.completeDirectUpload("org1", "u", forged))
        .hasMessageContaining("expired");
    assertThatThrownBy(() -> media.completeDirectUpload("org1", "u", "garbage"))
        .hasMessageContaining("expired");
  }

  @Test
  void unfinishedUploadIsReported() {
    CreativeMediaService.DirectUpload d =
        media.startDirectUpload("org1", "video", null, "a.mp4", "video/mp4", 100);
    assertThatThrownBy(() -> media.completeDirectUpload("org1", "u", d.ticket()))
        .hasMessageContaining("didn't finish");
  }

  @Test
  void totalSizeComesFromContentRange() {
    assertThat(SupabaseStorageService.totalSize("bytes 0-11/41943040", -1)).isEqualTo(41943040L);
    assertThat(SupabaseStorageService.totalSize("bytes 0-11/*", 99)).isEqualTo(-1L);
    assertThat(SupabaseStorageService.totalSize(null, 12)).isEqualTo(12L);
  }
}

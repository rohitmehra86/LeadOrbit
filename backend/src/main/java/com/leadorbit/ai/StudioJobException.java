package com.leadorbit.ai;

/** Checked-style runtime failure carrying a stable {@link StudioJobErrorKind} for the UI. */
public class StudioJobException extends RuntimeException {

  private final StudioJobErrorKind kind;

  public StudioJobException(StudioJobErrorKind kind, String message) {
    super(message);
    this.kind = kind == null ? StudioJobErrorKind.UNKNOWN : kind;
  }

  public StudioJobException(StudioJobErrorKind kind, String message, Throwable cause) {
    super(message, cause);
    this.kind = kind == null ? StudioJobErrorKind.UNKNOWN : kind;
  }

  public StudioJobErrorKind kind() {
    return kind;
  }

  public static StudioJobException provider(String message) {
    return new StudioJobException(StudioJobErrorKind.PROVIDER, message);
  }

  public static StudioJobException ffmpeg(String message) {
    return new StudioJobException(StudioJobErrorKind.FFMPEG, message);
  }

  public static StudioJobException ffmpeg(String message, Throwable cause) {
    return new StudioJobException(StudioJobErrorKind.FFMPEG, message, cause);
  }

  public static StudioJobException storage(String message) {
    return new StudioJobException(StudioJobErrorKind.STORAGE, message);
  }

  public static StudioJobException database(String message, Throwable cause) {
    return new StudioJobException(StudioJobErrorKind.DATABASE, message, cause);
  }

  public static StudioJobException infra(String message) {
    return new StudioJobException(StudioJobErrorKind.INFRA, message);
  }

  /**
   * Provider render is still in flight — soft-requeue without marking the job failed or recording
   * usage failure.
   */
  public static final class AwaitingProvider extends RuntimeException {
    public AwaitingProvider(String message) {
      super(message);
    }
  }
}

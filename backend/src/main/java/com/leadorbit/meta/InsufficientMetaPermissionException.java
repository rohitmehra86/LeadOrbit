package com.leadorbit.meta;

/** Customer must reconnect Meta with additional Page permissions. */
public class InsufficientMetaPermissionException extends RuntimeException {
  public InsufficientMetaPermissionException(String message) {
    super(message);
  }
}

package com.leadorbit.security;

import java.util.Locale;

public enum DataScope {
  ALL_ORGANIZATION,
  ASSIGNED_TEAM,
  ASSIGNED_ONLY,
  CREATED_BY_ME,
  EXPLICITLY_SHARED;

  public static DataScope parse(String raw) {
    if (raw == null || raw.isBlank()) {
      return ASSIGNED_ONLY;
    }
    return DataScope.valueOf(raw.trim().toUpperCase(Locale.ROOT));
  }
}

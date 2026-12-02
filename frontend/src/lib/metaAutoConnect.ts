import { api, ApiError } from "./api";

type MetaStatus = {
  item: {
    connected?: boolean;
    connection?: { connected?: boolean };
    demoModeAvailable?: boolean;
  };
};

type OAuthStart = {
  url?: string;
  detail?: string;
  status?: string;
};

/**
 * After LeadOrbit login/register: if Meta is not connected yet, start the
 * platform Meta OAuth (or demo connect). Users never enter APP_ID/SECRET —
 * those stay on the server. Facebook still shows one consent screen for live OAuth.
 */
export async function redirectToMetaConnectIfNeeded(
  token: string,
  orgId: string | null | undefined,
): Promise<boolean> {
  if (!token || !orgId) return false;
  try {
    const status = await api<MetaStatus>(`/api/v1/orgs/${orgId}/meta/status`, { token });
    const connected = Boolean(
      status.item.connected ?? status.item.connection?.connected,
    );
    if (connected) return false;

    const start = await api<OAuthStart>(`/api/v1/orgs/${orgId}/meta/oauth/start`, {
      method: "POST",
      token,
    });
    if (start.url) {
      window.location.href = start.url;
      return true;
    }
  } catch (err) {
    // Agents without connect permission, or API down — continue to app.
    if (err instanceof ApiError && (err.status === 401 || err.status === 403)) {
      return false;
    }
  }
  return false;
}

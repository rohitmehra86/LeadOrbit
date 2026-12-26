"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from "react";
import { api, ApiError } from "./api";
import { resolveWorkspacePath } from "./safeRedirect";
import { getSupabaseBrowserClient, loadAuthProviders } from "./supabaseAuth";
import type { AuthResponse, Membership, User } from "./types";

const TOKEN_KEY = "lo_token";
const ORG_KEY = "lo_org";

type AuthState = {
  token: string | null;
  user: User | null;
  authenticated: boolean;
  organizations: Membership[];
  orgId: string | null;
  workspacePath: string;
  loading: boolean;
  sessionError: string | null;
  login: (email: string, password: string) => Promise<AuthResponse>;
  completeMfa: (challengeId: string, code: string, recoveryCode?: string) => Promise<void>;
  mfaEnrollmentRequired: boolean;
  register: (input: {
    email: string;
    password: string;
    fullName: string;
    organizationName: string;
  }) => Promise<void>;
  logout: () => Promise<void>;
  setSession: (token: string, user: User, organizations: Membership[]) => void;
  setOrgId: (orgId: string) => void;
  refresh: () => Promise<void>;
};

const AuthContext = createContext<AuthState | null>(null);

function safeStorageGet(key: string): string | null {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}

function safeStorageSet(key: string, value: string) {
  try {
    localStorage.setItem(key, value);
  } catch {
    // Ignore storage quota / privacy-mode errors; HttpOnly cookie still backs the session.
  }
}

function safeStorageRemove(key: string) {
  try {
    localStorage.removeItem(key);
  } catch {
    // Ignore storage errors.
  }
}

function pickValidOrg(organizations: Membership[], preferOrg?: string | null): string | null {
  if (!organizations || organizations.length === 0) {
    safeStorageRemove(ORG_KEY);
    return null;
  }
  const candidates = [preferOrg, safeStorageGet(ORG_KEY)];
  for (const candidate of candidates) {
    if (candidate && organizations.some((o) => o.orgId === candidate)) {
      safeStorageSet(ORG_KEY, candidate);
      return candidate;
    }
  }
  const first = organizations[0]?.orgId ?? null;
  if (first) safeStorageSet(ORG_KEY, first);
  return first;
}

function applySession(data: AuthResponse, preferOrg?: string | null) {
  if (data.token) {
    safeStorageSet(TOKEN_KEY, data.token);
  }
  return pickValidOrg(data.organizations || [], preferOrg);
}

type MeResponse = {
  user: User;
  organizations: Membership[];
  mfaEnrollmentRequired?: boolean;
};

export function AuthProvider({ children }: { children: ReactNode }) {
  const [token, setToken] = useState<string | null>(null);
  const [user, setUser] = useState<User | null>(null);
  const [organizations, setOrganizations] = useState<Membership[]>([]);
  const [orgId, setOrgIdState] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [sessionError, setSessionError] = useState<string | null>(null);
  const [mfaEnrollmentRequired, setMfaEnrollmentRequired] = useState(false);

  const clearClientState = useCallback(() => {
    safeStorageRemove(TOKEN_KEY);
    safeStorageRemove(ORG_KEY);
    setToken(null);
    setUser(null);
    setOrganizations([]);
    setOrgIdState(null);
    setMfaEnrollmentRequired(false);
  }, []);

  const hydrate = useCallback(async () => {
    setSessionError(null);
    try {
      const supabase = await getSupabaseBrowserClient();
      if (supabase) {
        let { data } = await supabase.auth.getSession();
        let access = data.session?.access_token;

        // If the cached session is missing or near expiry, attempt one refresh before giving up.
        const expiresAt = data.session?.expires_at ?? 0;
        const nearExpiry = expiresAt > 0 && expiresAt * 1000 - Date.now() < 60_000;
        if (!access || nearExpiry) {
          const refreshed = await supabase.auth.refreshSession().catch(() => null);
          if (refreshed?.data?.session?.access_token) {
            data = { session: refreshed.data.session };
            access = refreshed.data.session.access_token;
          }
        }

        if (access) {
          const linked = await api<AuthResponse>("/api/v1/auth/session", {
            method: "POST",
            token: access,
            body: {},
          });
          if (linked.mfaRequired) {
            if (!window.location.pathname.startsWith("/mfa")) {
              window.location.assign("/mfa?challengeId=supabase");
            }
            setLoading(false);
            return;
          }
          const selected = applySession(linked);
          setToken(linked.token);
          setUser(linked.user);
          setOrganizations(linked.organizations || []);
          setOrgIdState(selected);
          setMfaEnrollmentRequired(Boolean(linked.mfaEnrollmentRequired));
          setLoading(false);
          return;
        }
      }
    } catch (err) {
      if (err instanceof ApiError && (err.status === 0 || err.status === 408)) {
        setSessionError(err.message);
        setLoading(false);
        return;
      }
    }

    // Fall back to saved token or HttpOnly lo_session cookie (same-origin credentials).
    const saved = safeStorageGet(TOKEN_KEY);
    try {
      const me = await api<MeResponse>("/api/v1/auth/me", { token: saved || undefined });
      const selected = pickValidOrg(me.organizations || []);
      setToken(saved);
      setUser(me.user);
      setOrganizations(me.organizations || []);
      setOrgIdState(selected);
      setMfaEnrollmentRequired(Boolean(me.mfaEnrollmentRequired));
    } catch (err) {
      clearClientState();
      if (err instanceof ApiError && (err.status === 0 || err.status === 408)) {
        setSessionError(err.message);
      }
    } finally {
      setLoading(false);
    }
  }, [clearClientState]);

  useEffect(() => {
    void hydrate();
    let unsubscribe: (() => void) | undefined;
    void getSupabaseBrowserClient().then((supabase) => {
      if (!supabase) return;
      const { data } = supabase.auth.onAuthStateChange((event) => {
        if (event === "SIGNED_OUT") {
          clearClientState();
        }
        if (event === "TOKEN_REFRESHED") {
          void hydrate();
        }
      });
      unsubscribe = () => data.subscription.unsubscribe();
    });
    return () => unsubscribe?.();
  }, [hydrate, clearClientState]);

  const applyAuth = useCallback((data: AuthResponse) => {
    const selected = applySession(data);
    setToken(data.token);
    setUser(data.user);
    setOrganizations(data.organizations || []);
    setOrgIdState(selected);
    setSessionError(null);
    setMfaEnrollmentRequired(Boolean(data.mfaEnrollmentRequired));
  }, []);

  const finishSupabaseSession = useCallback(
    async (access: string, body: Record<string, string> = {}) => {
      const linked = await api<AuthResponse>("/api/v1/auth/session", {
        method: "POST",
        token: access,
        body,
      });
      if (!linked.mfaRequired) applyAuth(linked);
      return linked;
    },
    [applyAuth],
  );

  const login = useCallback(
    async (email: string, password: string) => {
      const providers = await loadAuthProviders();
      const supabase = await getSupabaseBrowserClient();
      if (providers.supabase && supabase) {
        await api("/api/v1/auth/supabase/prepare-login", {
          method: "POST",
          body: { email, password },
        }).catch(() => undefined);
        const { data, error } = await supabase.auth.signInWithPassword({ email, password });
        if (error || !data.session) {
          throw new ApiError(401, "Unauthorized", "Invalid email or password.");
        }
        const aal = await supabase.auth.mfa.getAuthenticatorAssuranceLevel();
        if (aal.data?.nextLevel === "aal2" && aal.data.currentLevel !== "aal2") {
          return {
            token: "",
            user: { id: "", email, fullName: "" },
            organizations: [],
            mfaRequired: true,
            challengeId: "supabase",
          };
        }
        return finishSupabaseSession(data.session.access_token);
      }
      const data = await api<AuthResponse>("/api/v1/auth/login", {
        method: "POST",
        body: { email, password },
        timeoutMs: 60000,
      });
      if (data.mfaRequired) return data;
      applyAuth(data);
      return data;
    },
    [applyAuth, finishSupabaseSession],
  );

  const completeMfa = useCallback(
    async (challengeId: string, code: string, recoveryCode?: string) => {
      const supabase = await getSupabaseBrowserClient();
      if (supabase && (challengeId === "supabase" || !challengeId)) {
        if (recoveryCode) {
          const session = await supabase.auth.getSession();
          const access = session.data.session?.access_token;
          if (!access) throw new ApiError(401, "Unauthorized", "Invalid session");
          await api("/api/v1/auth/mfa/recovery", {
            method: "POST",
            token: access,
            body: { challengeId: "supabase", recoveryCode },
          });
          await supabase.auth.refreshSession();
          const refreshed = await supabase.auth.getSession();
          const next = refreshed.data.session?.access_token;
          if (!next) throw new ApiError(401, "Unauthorized", "Invalid session");
          await finishSupabaseSession(next);
          return;
        }
        const factors = await supabase.auth.mfa.listFactors();
        const factor =
          factors.data?.totp.find((item) => item.status === "verified") || factors.data?.totp[0];
        if (!factor) throw new ApiError(401, "Unauthorized", "No authenticator is enrolled");
        const challenge = await supabase.auth.mfa.challenge({ factorId: factor.id });
        if (challenge.error || !challenge.data) {
          throw new ApiError(401, "Unauthorized", "Invalid verification code");
        }
        const verified = await supabase.auth.mfa.verify({
          factorId: factor.id,
          challengeId: challenge.data.id,
          code,
        });
        if (verified.error || !verified.data?.access_token) {
          throw new ApiError(401, "Unauthorized", "Invalid verification code");
        }
        await finishSupabaseSession(verified.data.access_token);
        return;
      }
      const data = await api<AuthResponse>("/api/v1/auth/mfa/verify", {
        method: "POST",
        body: recoveryCode ? { challengeId, recoveryCode } : { challengeId, code },
      });
      applyAuth(data);
    },
    [applyAuth, finishSupabaseSession],
  );

  const register = useCallback(
    async (input: {
      email: string;
      password: string;
      fullName: string;
      organizationName: string;
    }) => {
      const supabase = await getSupabaseBrowserClient();
      if (supabase) {
        const { data, error } = await supabase.auth.signUp({
          email: input.email,
          password: input.password,
          options: {
            data: { full_name: input.fullName, organization_name: input.organizationName },
            emailRedirectTo: `${window.location.origin}/auth/callback`,
          },
        });
        if (error) throw new ApiError(400, "Bad Request", "Could not create the account");
        if (!data.session) {
          throw new ApiError(
            200,
            "Confirm email",
            "Check your email to confirm the account before signing in",
          );
        }
        await finishSupabaseSession(data.session.access_token, {
          fullName: input.fullName,
          organizationName: input.organizationName,
        });
        return;
      }
      const data = await api<AuthResponse>("/api/v1/auth/register", {
        method: "POST",
        body: input,
        timeoutMs: 60000,
      });
      applyAuth(data);
    },
    [applyAuth, finishSupabaseSession],
  );

  const logout = useCallback(async () => {
    const current = safeStorageGet(TOKEN_KEY);
    clearClientState();
    setSessionError(null);
    await Promise.allSettled([
      api("/api/v1/auth/logout", { method: "POST", token: current || undefined }),
      getSupabaseBrowserClient().then((supabase) => supabase?.auth.signOut({ scope: "local" })),
    ]);
  }, [clearClientState]);

  const setSession = useCallback((nextToken: string, nextUser: User, nextOrgs: Membership[]) => {
    const selected = applySession({ token: nextToken, user: nextUser, organizations: nextOrgs });
    setToken(nextToken);
    setUser(nextUser);
    setOrganizations(nextOrgs);
    setOrgIdState(selected);
    setSessionError(null);
  }, []);

  const setOrgId = useCallback((id: string) => {
    safeStorageSet(ORG_KEY, id);
    setOrgIdState(id);
  }, []);

  const authenticated = Boolean(user);
  const workspacePath = useMemo(
    () => resolveWorkspacePath(organizations, orgId),
    [organizations, orgId],
  );

  const value = useMemo(
    () => ({
      token,
      user,
      authenticated,
      organizations,
      orgId,
      workspacePath,
      loading,
      sessionError,
      mfaEnrollmentRequired,
      login,
      completeMfa,
      register,
      logout,
      setSession,
      setOrgId,
      refresh: hydrate,
    }),
    [
      token,
      user,
      authenticated,
      organizations,
      orgId,
      workspacePath,
      loading,
      sessionError,
      mfaEnrollmentRequired,
      login,
      completeMfa,
      register,
      logout,
      setSession,
      setOrgId,
      hydrate,
    ],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error("useAuth must be used within AuthProvider");
  return ctx;
}

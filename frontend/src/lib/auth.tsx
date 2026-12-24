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
import type { AuthResponse, Membership, User } from "./types";

const TOKEN_KEY = "lo_token";
const ORG_KEY = "lo_org";

type AuthState = {
  token: string | null;
  user: User | null;
  organizations: Membership[];
  orgId: string | null;
  loading: boolean;
  sessionError: string | null;
  login: (email: string, password: string) => Promise<AuthResponse>;
  completeMfa: (challengeId: string, code: string) => Promise<void>;
  register: (input: {
    email: string;
    password: string;
    fullName: string;
    organizationName: string;
  }) => Promise<void>;
  logout: () => void;
  setSession: (
    token: string,
    user: User,
    organizations: Membership[],
  ) => void;
  setOrgId: (orgId: string) => void;
  refresh: () => Promise<void>;
};

const AuthContext = createContext<AuthState | null>(null);

function applySession(data: AuthResponse, preferOrg?: string | null) {
  localStorage.setItem(TOKEN_KEY, data.token);
  const first = preferOrg || localStorage.getItem(ORG_KEY) || data.organizations[0]?.orgId || null;
  if (first) localStorage.setItem(ORG_KEY, first);
  return first;
}

type MeResponse = {
  user: User;
  organizations: Membership[];
};

export function AuthProvider({ children }: { children: ReactNode }) {
  const [token, setToken] = useState<string | null>(null);
  const [user, setUser] = useState<User | null>(null);
  const [organizations, setOrganizations] = useState<Membership[]>([]);
  const [orgId, setOrgIdState] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [sessionError, setSessionError] = useState<string | null>(null);

  const hydrate = useCallback(async () => {
    setSessionError(null);
    let saved: string | null = null;
    try {
      saved = localStorage.getItem(TOKEN_KEY);
    } catch {
      setSessionError("Browser blocked local storage for this session.");
      setLoading(false);
      return;
    }
    if (!saved) {
      setLoading(false);
      return;
    }
    try {
      const me = await api<MeResponse>("/api/v1/auth/me", { token: saved });
      setToken(saved);
      setUser(me.user);
      setOrganizations(me.organizations || []);
      const selected =
        localStorage.getItem(ORG_KEY) || me.organizations?.[0]?.orgId || null;
      if (selected) localStorage.setItem(ORG_KEY, selected);
      setOrgIdState(selected);
    } catch (err) {
      localStorage.removeItem(TOKEN_KEY);
      setToken(null);
      setUser(null);
      setOrganizations([]);
      setOrgIdState(null);
      if (err instanceof ApiError && (err.status === 0 || err.status === 408)) {
        setSessionError(err.message);
      }
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void hydrate();
  }, [hydrate]);

  const applyAuth = useCallback((data: AuthResponse) => {
    const selected = applySession(data);
    setToken(data.token);
    setUser(data.user);
    setOrganizations(data.organizations);
    setOrgIdState(selected);
    setSessionError(null);
  }, []);

  const login = useCallback(async (email: string, password: string) => {
    const data = await api<AuthResponse>("/api/v1/auth/login", {
      method: "POST",
      body: { email, password },
      timeoutMs: 60000,
    });
    if (data.mfaRequired) {
      return data;
    }
    applyAuth(data);
    return data;
  }, [applyAuth]);

  const completeMfa = useCallback(
    async (challengeId: string, code: string) => {
      const data = await api<AuthResponse>("/api/v1/auth/mfa/verify", {
        method: "POST",
        body: { challengeId, code },
      });
      applyAuth(data);
    },
    [applyAuth],
  );

  const register = useCallback(
    async (input: {
      email: string;
      password: string;
      fullName: string;
      organizationName: string;
    }) => {
      const data = await api<AuthResponse>("/api/v1/auth/register", {
        method: "POST",
        body: input,
        timeoutMs: 60000,
      });
      const selected = applySession(data);
      setToken(data.token);
      setUser(data.user);
      setOrganizations(data.organizations);
      setOrgIdState(selected);
      setSessionError(null);
    },
    [],
  );

  const logout = useCallback(() => {
    const current = localStorage.getItem(TOKEN_KEY);
    if (current) {
      void api("/api/v1/auth/logout", { method: "POST", token: current }).catch(() => undefined);
    }
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(ORG_KEY);
    setToken(null);
    setUser(null);
    setOrganizations([]);
    setOrgIdState(null);
    setSessionError(null);
  }, []);

  const setSession = useCallback(
    (nextToken: string, nextUser: User, nextOrgs: Membership[]) => {
      const selected = applySession({
        token: nextToken,
        user: nextUser,
        organizations: nextOrgs,
      });
      setToken(nextToken);
      setUser(nextUser);
      setOrganizations(nextOrgs);
      setOrgIdState(selected);
      setSessionError(null);
    },
    [],
  );

  const setOrgId = useCallback((id: string) => {
    localStorage.setItem(ORG_KEY, id);
    setOrgIdState(id);
  }, []);

  const value = useMemo(
    () => ({
      token,
      user,
      organizations,
      orgId,
      loading,
      sessionError,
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
      organizations,
      orgId,
      loading,
      sessionError,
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

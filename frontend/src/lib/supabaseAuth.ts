import { createClient, type SupabaseClient } from "@supabase/supabase-js";
import { api } from "./api";

export type AuthProviders = {
  supabase: boolean;
  google: boolean;
  mfa: boolean;
  supabaseAdmin?: boolean;
  supabaseUrl?: string;
  supabaseAnonKey?: string;
};

let client: SupabaseClient | null = null;
let providersPromise: Promise<AuthProviders> | null = null;

export function loadAuthProviders() {
  if (!providersPromise) {
    providersPromise = api<AuthProviders>("/api/v1/auth/providers").catch(() => ({
      supabase: false,
      google: false,
      mfa: true,
    }));
  }
  return providersPromise;
}

export async function getSupabaseBrowserClient() {
  const providers = await loadAuthProviders();
  if (!providers.supabase || !providers.supabaseUrl || !providers.supabaseAnonKey) {
    return null;
  }
  if (!client) {
    client = createClient(providers.supabaseUrl, providers.supabaseAnonKey, {
      auth: {
        persistSession: true,
        autoRefreshToken: true,
        detectSessionInUrl: true,
        flowType: "pkce",
      },
    });
  }
  return client;
}

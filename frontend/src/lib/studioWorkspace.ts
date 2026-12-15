import type { StudioWorkspace } from "@/components/studio/types";

const WORKSPACES: StudioWorkspace[] = ["home", "images", "videos", "creators", "library"];

export function parseStudioWorkspace(raw: string | null | undefined): StudioWorkspace | null {
  if (!raw) return null;
  const value = raw.trim().toLowerCase();
  return (WORKSPACES as string[]).includes(value) ? (value as StudioWorkspace) : null;
}

export function studioWorkspaceHref(orgId: string, workspace: StudioWorkspace): string {
  return `/app/${orgId}/studio?ws=${workspace}`;
}

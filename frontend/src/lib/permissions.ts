export type AccessPayload = {
  orgId: string;
  userId: string;
  roleCode: string;
  roleName: string;
  legacyRole: string;
  leadScope: string;
  permissions: string[];
  owner: boolean;
  mfaEnrollmentRequired?: boolean;
};

export function can(access: AccessPayload | null, permission: string) {
  return Boolean(access?.permissions?.includes(permission) || access?.owner);
}

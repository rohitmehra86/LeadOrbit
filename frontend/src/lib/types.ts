export type Membership = {
  orgId: string;
  orgName: string;
  role: string;
};

export type User = {
  id: string;
  email: string;
  fullName: string;
};

export type AuthResponse = {
  token: string;
  user: User;
  organizations: Membership[];
  mfaRequired?: boolean;
  challengeId?: string;
  mfaEnrollmentRequired?: boolean;
};

export type Property = {
  id: string;
  orgId: string;
  name: string;
  propertyType?: string | null;
  location?: string | null;
  addressLine?: string | null;
  priceLabel?: string | null;
  description?: string | null;
  imageUrl?: string | null;
  status: string;
  bedrooms?: number | null;
  bathrooms?: number | null;
  areaLabel?: string | null;
  amenities?: string | null;
  developerName?: string | null;
  reraNumber?: string | null;
  projectStatus?: string | null;
  brochureUrl?: string | null;
  videoUrl?: string | null;
  photosJson?: string | null;
  documentsJson?: string | null;
  createdAt: string;
};

export type Lead = {
  id: string;
  orgId: string;
  campaignId?: string | null;
  pageId?: string | null;
  fullName?: string | null;
  email?: string | null;
  phone?: string | null;
  source?: string | null;
  stage?: string | null;
  assignedUserId?: string | null;
  propertyId?: string | null;
  notes?: string | null;
  nextFollowUp?: string | null;
  createdAt: string;
};

export type Campaign = {
  id: string;
  orgId: string;
  localCampaignId?: string | null;
  name: string;
  geo?: string | null;
  budgetAmount?: number | null;
  currency?: string | null;
  landingPageUrl?: string | null;
  metaCampaignId?: string | null;
  metaAdsetId?: string | null;
  metaAdId?: string | null;
  status?: string | null;
  createdAt: string;
};

export type MetaLeadgenSubscription = {
  orgId?: string;
  pageId?: string | null;
  status: string;
  subscribedFields?: string | null;
  lastAttemptAt?: string | null;
  lastSuccessAt?: string | null;
  lastErrorCode?: string | null;
  lastErrorMessage?: string | null;
  retryStatus?: string | null;
  pageAccessTokenPresent?: boolean;
  leadIntegrationReady?: boolean;
  detail?: string | null;
};

export type MetaPublic = {
  orgId: string;
  businessId?: string | null;
  businessName?: string | null;
  adAccountId?: string | null;
  pageId?: string | null;
  igUserId?: string | null;
  igUsername?: string | null;
  pixelId?: string | null;
  leadGenFormId?: string | null;
  connected: boolean;
  tokenExpiresAt?: string | null;
  tokenKind?: string | null;
  demoMode?: boolean;
  connectionLabel?: string | null;
  /** Customer Facebook user id from Graph /me — never the platform App ID. */
  metaUserId?: string | null;
  metaUserName?: string | null;
  leadgenSubscriptionStatus?: string | null;
  leadgenSubscribedFields?: string | null;
  leadgenLastAttemptAt?: string | null;
  leadgenLastSuccessAt?: string | null;
  leadgenLastErrorCode?: string | null;
  leadgenLastErrorMessage?: string | null;
  leadgenRetryStatus?: string | null;
  pageAccessTokenPresent?: boolean;
  /** Ciphertext present but TOKEN_ENCRYPTION_KEY cannot decrypt — reconnect required. */
  tokenUnreadable?: boolean;
};

export type Dashboard = {
  leadCount: number;
  campaignCount: number;
  propertyCount: number;
  meta: MetaPublic;
  recentCampaigns: Campaign[];
  recentLeads: Lead[];
  pipeline: Record<string, number>;
};

export type Creative = {
  id: string;
  primaryText: string;
  headline: string;
  description: string;
  callToAction: string;
  placement?: string;
  source?: string;
  templateKey?: string;
};

export const CRM_STAGES = [
  { id: "new", label: "New" },
  { id: "contacted", label: "Contacted" },
  { id: "qualified", label: "Qualified" },
  { id: "site_visit", label: "Site Visit" },
  { id: "negotiation", label: "Negotiation" },
  { id: "won", label: "Won" },
  { id: "lost", label: "Lost" },
] as const;

/** Open campaign-wizard draft (summary row from GET /campaign-drafts). */
export type DraftSummary = {
  id: string;
  propertyId: string;
  title: string;
  step: number;
  status: string;
  updatedAt: string;
  /** Project name from the brief (may be empty). */
  subtitle?: string;
  /** "image" | "video" when a creative is attached, else "". */
  mediaKind?: string;
  /** Short-lived signed link: the photo, or a video's cover frame. */
  thumbnailUrl?: string;
};

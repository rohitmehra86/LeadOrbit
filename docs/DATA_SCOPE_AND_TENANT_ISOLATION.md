# Data scope and tenant isolation

Every org API resolves the caller's organization membership from the authenticated user. A client-supplied organization id is accepted only after that membership check.

## Lead scopes

| Scope | Who sees a lead |
|---|---|
| `ALL_ORGANIZATION` | Members with `leads.view` |
| `ASSIGNED_TEAM` | Leads assigned to the caller or a teammate |
| `ASSIGNED_ONLY` | Leads assigned to the caller |
| `CREATED_BY_ME` | Leads whose `created_by_user_id` is the caller |
| `EXPLICITLY_SHARED` | Leads shared with the caller or with one of the caller's teams |

A share is stored in `lo_lead_shares` against either a user or a team. Sharing is also additive: a lead shared with a user or their team is visible even when the role scope is `ASSIGNED_ONLY`, `ASSIGNED_TEAM`, or `CREATED_BY_ME`. Assignment alone does not make a lead visible to an `EXPLICITLY_SHARED` role. Members with `leads.assign` or `leads.reassign` can share a lead they can already see.

Default scopes:

- Owner, admin, CRM manager, legacy manager: all organization leads
- Sales manager: assigned team
- Sales executive: assigned only
- Marketing manager: no CRM lead permission
- Analyst: no lead rows unless record access is enabled

Users can belong to more than one team. Team membership is stored in `lo_team_members`.

## Advertising accounts

LeadOrbit currently stores one Meta connection per organization. Members with advertising permissions can use that connected account until account assignments exist in `lo_member_ad_accounts`. After assignments exist, access requires a matching account id. Marketing managers default to `ASSIGNED_ONLY`.

## Field-level privacy

List, detail, CRM, dashboard, and CSV export responses pass through `AuthorizationService.presentLead`. Phone and email are returned only with `leads.view_phone` and `leads.view_email`. Names are masked when the caller lacks `leads.view_personal_details` or has `leads.mask_sensitive_fields`.

## Cross-organization access

A member of organization A receives 403 for organization B. Sales executives receive an empty lead list for unassigned leads and 403 when opening those leads directly.

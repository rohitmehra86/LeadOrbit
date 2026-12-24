# RBAC permission matrix

Permissions live in `lo_permissions`. Role templates are seeded per organization in `lo_roles` and `lo_role_permissions`. Custom roles can change the defaults. An administrator cannot grant a permission they do not hold.

Existing `manager` members are mapped to `legacy_manager` so current campaign and lead operations stay available. Existing `agent` members are mapped to `sales_executive`.

| Capability | Owner | Admin | Marketing | CRM | Sales manager | Sales executive | Analyst |
|---|---|---|---|---|---|---|---|
| Organization settings | Yes | Yes | No | No | No | No | No |
| Manage users | Yes | Yes | No | No | No | No | No |
| Manage roles | Yes | Limited | No | No | No | No | No |
| Manage billing | Yes | No | No | No | No | No | No |
| Create/edit campaigns | Yes | Yes | Yes | No | No | No | No |
| Publish/pause ads | Yes | Yes | Yes | No | No | No | No |
| Manage budgets | Yes | Yes | Separate grant | No | No | No | No |
| Manage integrations | Yes | Configurable | No | No | No | No | No |
| View all leads | Yes | Yes | No | Yes | No | No | No |
| View team leads | Yes | Yes | No | Yes | Yes | No | Aggregate only |
| View assigned leads | Yes | Yes | No | Yes | Yes | Yes | Only if record access is enabled |
| Create leads | Yes | Yes | No | Yes | Yes | No | No |
| Assign/reassign leads | Yes | Yes | No | Yes | Team only | No | No |
| Export leads | Yes | Configurable | No | Yes by default | No | No | No |
| Update lead status / notes | Yes | Yes | No | Yes | Yes | Yes | No |
| Campaign analytics | Yes | Yes | Yes | Yes | No | No | Yes |
| Personal dashboard | Yes | Yes | Yes | Yes | Yes | Yes | Yes |

Marketing budget control uses `ads.manage_budget`. It is not part of the default Marketing template.

Analysts receive aggregate analytics. Individual lead rows stay hidden unless `analyst_record_access` is enabled on the role.

The last active owner cannot be removed or demoted. A user cannot change their own role.

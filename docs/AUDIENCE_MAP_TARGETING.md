# Audience Map Targeting

**Updated:** 7 Dec 2026, 12:50 AM Asia/Calcutta

LeadOrbit’s Campaign Wizard **Audience & location** step is a three-panel workspace:

| Panel | Purpose |
|-------|---------|
| Left | Tools (Select / Add radius / Draw polygon), Places search, default radius + units, selected areas list, undo/redo, combined coverage |
| Center | Google Maps canvas — native Circle overlays + Terra Draw polygons |
| Right | Selected region details (name, lat/lng, radius slider + numeric + km/mi, duplicate, delete) |

## Interaction model

- Exactly one tool active: **select**, **radius**, or **polygon**.
- **Esc** cancels drawing / clears pending pin / clears selection.
- Radius regions are real editable targeting objects (stable ID, center, radiusKm, unit, placeId, timestamps) — not decorative overlays.
- Polygon drawing uses Terra Draw with the Google Maps adapter (not DrawingManager).
- Map pan/zoom does not change stored radius values.
- Fit-all and ID-set changes refit the viewport; drag/resize patches do not.

## Places search

- Uses Places Autocomplete (New) when available, with classic `AutocompleteService` fallback.
- Geocoding uses the Maps JavaScript `Geocoder` (works with HTTP referrer–restricted browser keys).
- Selecting a suggestion pans the map, drops a pending pin, and prompts **Add radius**.
- Near-duplicate centers (~150 m / same placeId) are blocked with a clear message.

## Persistence

- Session restore via `sessionStorage` (`audienceJson` GeoJSON FeatureCollection).
- Debounced remote autosave on step 3 → `PUT /api/v1/orgs/{orgId}/campaign-drafts` with sequence guard against stale overwrites.
- Server validates audience GeoJSON via `AudienceGeoValidator` (coordinates, Meta 1–80 km radius, polygon rings).

## Meta compatibility

- Circles → Meta `custom_locations` (`latitude`, `longitude`, `radius`, `distance_unit=kilometer`).
- Polygons stay in LeadOrbit. Publish requires explicit **approve polygon conversion** on Review; otherwise launch returns 422.
- Proposed radius is an enclosing centroid radius (never applied silently).
- Housing Special Ad Category: `HOUSING`.
- The Audience step also saves age, gender, India household-income, and detailed-targeting interests on the draft. Gender defaults to All genders, which is stored on the draft as `all`. For an India audience, publish sends the saved `age_min` and `age_max`. A range other than 18–65+ also sends `user_age_unknown: false`, which unchecks “Include people of unknown age on WhatsApp”. Selected interests are searched with Meta Targeting Search (`type=adinterest`) and sent as `flexible_spec` interests, so Meta shows the ad to people who match those interests. Housing campaigns still omit gender and income. Meta locks Housing age and detailed targeting when the audience is in the United States, Canada, or Europe (error 2909035); those campaigns keep the saved choices on the draft and do not send the custom range or interests. When Housing is off, All genders omits Meta's `genders` field, which means no gender restriction.
- Campaigns remain **PAUSED** until explicit activation.

## Env

| Var | Notes |
|-----|-------|
| `NEXT_PUBLIC_GOOGLE_MAPS_API_KEY` | Must be present at **Docker build** time (see root `Dockerfile` `ARG`). Enable Maps JavaScript API + Places. Prefer HTTP referrer restrictions for browser keys. |

## Manual staging checks

1. Wizard → Audience: search a locality, add multiple radii, drag center + resize handle.
2. Draw a polygon, Esc cancel, finish a valid ring, edit vertices.
3. Switch tools without leaving stale drawing mode.
4. Refresh → draft restores regions.
5. Review → polygon warning + checkbox required before Meta-ready publish.
6. Confirm no accidental Activate (approve launch creates PAUSED only).

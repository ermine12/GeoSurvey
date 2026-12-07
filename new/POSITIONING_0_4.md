# Walkway Guide 0.4 positioning decisions

6 December 2026. Scope: the separate Walkway Guide app, not the GeoSurvey recorder. This is a field-test release; measured accuracy improvements are not established by software tests.

## Internet and offline operation

The switch is off on a new launch. A legacy preference for Google does not opt users into this release's network behavior. A running service retains the user's explicit choice through activity recreation. GPS stays subscribed at approximately one second and zero displacement throughout the visit. This is a requested cadence, not a delivery guarantee.

With assistance on, Android's current default network must advertise INTERNET and VALIDATED without CAPTIVE_PORTAL. It must remain stable for three seconds. Three changes within thirty seconds impose a fifteen-second settling period. These are provisional debounce choices, not measured bandwidth or reliability guarantees. The app uses Android network state, not an external ping server or a data upload.

When eligible, Google high-accuracy requests use one second, zero displacement, no cached initial location, no batching delay and `waitForAccurateLocation(true)`. Native GPS remains subscribed. No usable Google reading in fifteen seconds initially, or thirty seconds subsequently, cancels that request and schedules a thirty-second retry while the switch and connection still allow it. Registration failures also retain GPS and back off. Losing validated connectivity cancels Google requests immediately when observed. Returning connectivity enables retries. Switching off cancels assistance. All delivered batch members, including callbacks from a canceled generation, are preserved; canceled generations cannot guide.

Blue/red ring and text describe connection state. Blue does not prove that Google supplied a position, used internet in that position, or produced better accuracy. The selected source is shown separately. A wide grey circle describes Android's reported accuracy estimate. A hollow dot is old or uncertain. No marker is invented when no coordinate exists. Connection-loss notifications occur once per outage and are rate limited to thirty seconds and depend on Android notification permission/settings.

**Boundary:** an application cannot use this switch to disable Android/OEM/Google system-managed assistance, cached data or unrelated network activity. Off means this application requests native GPS only. Turn off Wi-Fi and mobile data for a controlled offline trial. Some Google functionality can work offline; this release deliberately gates its use by the user's requested internet policy.

## Selecting readings, without blending coordinates

`PositionPolicy.kt / PositionSelector` chooses an unchanged original observation. Every delivered observation is first committed to SQLite. Missing/invalid radius, invalid/future/stale coordinates, mock, repeated and out-of-order readings cannot replace the selected reading. A radius over 50 m is retained but not selected. A reading older than five seconds cannot guide.

A recent selected reading resists materially worse reported accuracy: a new radius must not exceed the old radius plus 2 m per elapsed second while the old fix remains fresh. A competing source within three seconds needs at least a 20% smaller reported radius to take over routinely. This is a source-switch preference, not a confidence percentage or evidence that a smaller radius is true.

Large displacement (beyond the sum of radii plus a walking allowance, with a 12 m floor), a gap over five seconds, or a displaced source change requires three distinct, mutually consistent readings spanning at least two seconds. Pending readings that disagree restart confirmation. No interpolation, extrapolation, custom coordinate fusion or Kalman filter is applied. A systematic bias shared by consecutive observations can still pass these checks. These policies can delay legitimate recovery or suppress valid movement; field tests must measure that cost.

Fallback removes an assisted selection and considers the latest fresh GPS original; it does not relabel a Google coordinate as GPS. If no acceptable GPS original exists, directions wait. The service journal records selected observation IDs, rejection reasons, provider generations and source/connection/permission health changes. Receiving unusable readings is described separately from receiving no updates. Google request failure does not reset already-confirmed GPS path progress.

## Route progress and geographical error

`Route.kt / PathProgress` computes a separate, provisional position along the selected imported path. It requires three distinct observations over two seconds, reported radius at most 15 m, a nearby projection and no widely separated alternative along the path. It considers preceding progress, displacement and movement direction only when displacement exceeds uncertainty. Rejoining after losing a compatible segment requires confirmation and movement evidence. Gaps suspend guidance but retain a historical anchor; a new destination resets it. Same-timestamp updates cannot count as new confirmations.

Matched progress drives remaining distance and the direction cue; the raw dot is never moved onto the line. The purple diamond is explicitly derived. A 3 m roofed walkway or 2 m dirt path is narrower than many phone uncertainty estimates. Neither its recorded centerline nor today's phone position is independently verified. Two biased recordings can disagree even if both look smooth. No safe approach route is generated across unknown terrain, and no connection between the two supplied paths is inferred.

## Evidence and data retention

SQLite schema 4 adds nullable subscription/stream/detail fields and separate events/decisions tables. Migrations from schemas 1, 2 and 3 preserve old observation rows and parcel bytes. Legacy provenance remains unknown/null rather than being invented. Saving failure stops guidance. A process death can lose an uncommitted callback tail; interruption recovery does not claim otherwise.

The offline ZIP contains all installation visits, original observations (including Android parcel Base64), decisions, events, original path assets, a README and a manifest with per-entry SHA-256. It is exported from a consistent SQLite transaction, never by copying a live database without its WAL. JSON non-finite numbers become null; parcel bytes retain the platform representation. Device/model/API, clocks and source identities support comparisons. The archive contains location history and is exported only to a user-selected destination. It does not itself upload anything.

## Lessons from Organic Maps and source attribution

Inspected local repository `local Organic Maps checkout`, commit **389c466cf6c90d229cf2256b011a822fe6f36cee**. Paths below are relative to that repository; every finding in this table refers to that commit.

| File and function/class | Observed approach and our decision |
|---|---|
| `android/sdk/location/core/src/main/java/app/organicmaps/sdk/location/LocationUtils.java`, `isLocationBetterThanLast()` | Accuracy deterioration is evaluated against elapsed time and motion allowance. We independently implement an explicitly pedestrian selection policy and retain rejected originals. |
| `android/sdk/src/main/java/app/organicmaps/sdk/location/LocationHelper.java`, `LocationHelper` | Acquisition, source fallback/watchdogs and accepted-position handling are separate from drawing. We keep native GPS active, make assistance explicit, and journal changes. |
| `android/sdk/location/gms/google/src/main/java/app/organicmaps/sdk/location/gms/GoogleFusedLocationProvider.java`, `start()` | Uses Google's high-accuracy request and waits for accurate location. We use that Android SDK capability, handle every batch member and reject historical initial locations. |
| `android/sdk/src/main/java/app/organicmaps/sdk/location/AndroidNativeProvider.java`, `start()` | Native acquisition can request multiple enabled providers. We deliberately restrict our offline baseline to GPS so the user's app-level choice stays clear. |
| `libs/routing/track_matcher.cpp`, `TrackMatcher::Update()` and `TryRejoin()`; `libs/routing/base/followed_polyline.cpp`, `GetTrackMatchingProjection()` | History, direction, candidate ambiguity and rejoining matter, beyond nearest-line projection. Our smaller single-path matcher implements those general concepts independently and can abstain. It is not a port or equivalent of the full Organic Maps matcher. |
| `libs/routing/route.cpp`, `Route::MatchLocationToRoute()` | Route-matched display coordinates can look better aligned than the receiver's original coordinates. Our original dot and derived progress marker remain distinct. |
| `libs/map/gps_track_filter.cpp`, `GpsTrackFilter` | Recording/display filtering is another source of visual differences; it is separate from live route matching. We do not discard walking vertices or claim that their removal improves absolute accuracy. |

No Organic Maps source, compiled maps or assets were copied. General ideas were independently implemented. File-specific licences must be checked before any future code import. Existing Google SDK terms still apply. Full Organic Maps integration remains a different project involving its renderer, map provisioning, graph and licensing; see `SDK_ASSESSMENT.md`.

Official API references consulted: [Android network state](https://developer.android.com/develop/connectivity/network-ops/reading-network-state), [Google LocationRequest.Builder](https://developers.google.com/android/reference/com/google/android/gms/location/LocationRequest.Builder), [FusedLocationProviderClient](https://developers.google.com/android/reference/com/google/android/gms/location/FusedLocationProviderClient). Network validation is useful evidence, not a guarantee of Google service reachability or location accuracy.

## Acceptance evidence still needed

Use `FIELD_TEST_0_4.md`. Test GPS-only, opted-in but disconnected, stable online, connectivity loss/return, unavailable Google services, screen lock, location/permission changes, both path directions and update retention on real phones. Compare repeated field runs in alternating order and use independent known points to measure geographic error. The captured Organic Maps line is not an independent accuracy control. Evaluate startup delay, availability, large jumps, cross-track displacement, wrong-way warnings, source switching, battery and whether people understand the screen. Do not claim public-navigation readiness from automated tests.

# Organic Maps integration decision · 6 December 2026

Decision: keep the current offline vector view for this release; do not embed the Organic Maps engine yet. This is a scoped integration decision, not a claim that our renderer or navigation is equivalent to Organic Maps.

Version 0.4 update: the full-SDK decision remains unchanged, but the independent positioning engine now adds explicit internet gating, parallel native fallback, original-observation selection, stronger history/rejoining checks, and evidence export. See [Positioning 0.4](POSITIONING_0_4.md) for exact inspected source paths/commit and the current policies. The 0.3-only behaviors described below are historical.

## Inspected source

Imported repository: `local Organic Maps checkout`, commit `389c466cf6c90d229cf2256b011a822fe6f36cee` (local HEAD checked, clean at inspection).

| Evidence at that commit | Implication for Walkway Guide |
|---|---|
| `android/sdk/README.md`, Dependencies and packaging | Documents `app.organicmaps.sdk:sdk:<version>` and `maps-world:<version>`, native libraries, assets, Java 17 and core-library desugaring. It is substantially more than a Compose map widget. |
| Same file, Initialization and activity recreation; `OrganicMaps.init()`, `getMapsReadiness()`, `MapController` | Core initialization, map readiness and rendering readiness are separate; native framework is process-wide. We must validate Android lifecycle and foreground-service ownership before adoption. |
| Same file, Downloads and offline search; Dependencies and packaging | World maps are overview maps. Detailed offline search/routing requires regional maps and a download/storage workflow. The two user GeoJSON tracks do not create a connected routing graph by themselves. |
| Same file, Location and selection; `resumeLocationInForeground()` | The optional Google-compatible backend can fall back to native. Direct adoption must be adapted to our explicit provider policy; we must not hide a switch from the user. |
| Same file, opening SDK warning | Public API stability is explicitly not guaranteed. Pinning and compatibility tests are necessary. |
| `LICENSE`, `LICENSES/Apache-2.0.txt`, `NOTICE` | Source licence and notices need to be carried forward with any copied implementation, including file-specific and third-party grants. No code was copied for this release. |
| `DATA_LICENSE.txt` | Compiled map/terrain/binary assets have separate terms: visible Organic Maps/OpenStreetMap attribution and links, and a written-permission condition for white-label/rebranding use. Do not assume source licensing also covers binary map redistribution. |

The documented Maven Central metadata locations below were checked on 6 December 2026; both returned HTTP 404. This establishes only that those metadata endpoints were unavailable, not that no SDK build exists elsewhere:

- `https://repo.maven.apache.org/maven2/app/organicmaps/sdk/sdk/maven-metadata.xml`
- `https://repo.maven.apache.org/maven2/app/organicmaps/sdk/maps-world/maven-metadata.xml`

We have no verified published version to pin and no tested native build of this SDK. An integration spike should first resolve publication/build provenance, licence obligations and regional-map availability, then test installation size, rendering, import display, location ownership, permissions, offline operation and low-memory recovery on several actual phones. Do not replace the functioning pilot with an untested native engine.

## Applied independently in version 0.3

- Separate location viewing from route guidance.
- Explicit optional Google Play services acquisition alongside the retained native GPS option. Only one selected acquisition source runs; no custom blending or automatic switching.
- Camera follow independent of guidance eligibility; raw dot remains at the phone reading.
- Conservative temporal and ambiguity checks before a distinct derived route-progress marker and remaining distance appear.
- Original track files and location observations stay separate from derived guidance.

These are original project implementations of general navigation concepts, not copied `TrackMatcher` or SDK code. They do not reproduce Organic Maps' complete renderer, graph routing, search, matching or map collection. A better-looking position marker is not evidence of smaller geographical error.

## Platform references checked

- [Google LocationRequest.Builder](https://developers.google.com/android/reference/com/google/android/gms/location/LocationRequest.Builder): request interval/minimum displacement, cached initial fix age and waiting for accurate location are separate controls. Version 0.3 asks for 1,000 ms, zero displacement, no initial historical fix and no batching delay. It permits earlier lower-accuracy delivery for viewing; guidance still uses its own stricter checks.
- [FusedLocationProviderClient](https://developers.google.com/android/reference/com/google/android/gms/location/FusedLocationProviderClient): asynchronous registration/removal and batched `LocationResult` handling. Every delivered location in a batch is journaled. Registration failure is surfaced; no native fallback is silently invoked.
- [Android location foreground-service requirements](https://developer.android.com/develop/background-work/services/fgs/service-types#location): visible user start, runtime permission, location enabled, location service type and foreground-service permission. Activity recreation does not own acquisition.
- [AndroidX Fragment release history](https://developer.android.com/jetpack/androidx/releases/fragment#1.8.5): this app pins Fragment 1.8.5 to replace the older transitive version from Play services. Android lint flagged that older version as incompatible with Activity Result permission handling; the dependency is upgraded rather than suppressing the check.

The newly linked `com.google.android.gms:play-services-location:21.3.0` is Google's optional client SDK, not Organic Maps code and not an Apache-2.0 project dependency. Distribution and use remain subject to Google's SDK/service terms. Google Play services must be available on the phone to select it; installing this APK does not install Play services. No Organic Maps compiled basemap or Google map tiles are bundled.

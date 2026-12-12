# Campus live location · 0.5 test APK

Choose Online (Google Fused) or Offline (Phone GPS) to start. Stop the active session before changing modes. Online keeps its Google subscription through weak or lost connectivity. The network chip describes wireless conditions. The translucent circle shows the phone’s reported radius. A hollow marker indicates an old or unavailable current position.

Tap Mark at a checkpoint. After Stop, use Menu → Export walk evidence. LANDMARK events include the tap time, last displayed coordinates, measurement time, radius and freshness. The export contains private location history across visits.

The local basemap comes from OpenStreetMap contributors under ODbL. The bundled campus.json contains roads, paths, buildings and names from the campus extract. Both original reviewed walkways are overlaid once. No turn instructions or road snapping are active. Schema 4 remains compatible with older visits.

## Previous releases

# Walkway Guide

Separate native Android pilot requested on 4 December 2026. Project root: `GeoSurvey/new`.
Application ID: **org.geosurvey.walkway**. Launcher name: **Walkway Guide**. Version: **0.4**.
It installs alongside GeoSurvey and has its own database and preferences. It does not open or migrate GeoSurvey data.

Current behavior and policy: [Positioning 0.4](POSITIONING_0_4.md). Physical testing: [ordered field checklist and separate log](FIELD_TEST_0_4.md). The older release sections below are historical.

## What it does

- Bundles both supplied Organic Maps GeoJSON files unchanged: Covered walkway (11 vertices, approximately 100.49 m) and Dirt shortcut (10 vertices, approximately 95.05 m). A path selector changes which original geometry is displayed and used for guidance. Selection is locked during guidance, and the running service's path survives activity recreation.
- For each selected path, A is its original first coordinate and B is its last. Covered walkway runs southwest to northeast; shortcut runs west to east. Names, entrances and intersections are unknown. The user explicitly confirmed these are separate paths; no connecting edge or route is generated.
- Choose either destination; a north-up offline vector map shows the original path, direction arrows, both endpoints and live, unsnapped phone position. Pinch/buttons zoom, drag pans, Route fits the path, Me centres the last position.
- Find me starts location independently of guidance. First current position centres the map; Me follows it, Route shows the saved path, and dragging leaves follow mode. The current phone dot is shown even away from the path. Stop location and Finish guidance remain in the bottom controls.
- User-started foreground service requests approximately one-second, zero-displacement native GPS updates independently of Compose. Internet assistance defaults off. When explicitly enabled and Android reports stable validated internet, Google high-accuracy requests run alongside GPS. GPS remains active during connection loss or Google failure; visible status and logged events explain fallback/retries. No coordinates are custom-blended. The switch controls app requests, not Android/OEM system assistance. No tiles, cloud, API key, compass or motion sensor is required.
- Shows estimated remaining distance along the recorded line, a sustained moving-away cue, and a provisional near-end prompt. Finish stays accessible. No automatic arrival or route from unmapped ground is claimed.
- Locations that are missing, stale, suspicious, poor or outside the route corridor suspend guidance. Derived progress requires three distinct eligible readings spanning at least two seconds, with continuity and competing-segment checks. A purple outline diamond shows this provisional route estimate separately from the blue phone dot. It does not change original coordinates or prove physical path membership.
- Local SQLite retains every successfully saved delivered original Location, including repeated/stale/poor/inactive-source observations. Original parcels, explicit nullable fields, requested source, stream ID, selection decisions and connection/health events remain traceable. Export walk evidence creates a ZIP of all saved visits with original paths and file hashes. Saving failure stops guidance; a process kill can lose an uncommitted tail.
- An unfinished visit is marked interrupted when the next visit starts. Restart is explicit. No boot launch, silent background restart or fabricated missing positions.

## Source and geographical limitations

Original sources: `the project owner’s private source folder/3 December 2026, 1515.geojson` and `3 December 2026, 1544.geojson` in the same directory.
Their unchanged bytes are bundled at `app/src/main/assets/walkway-original.geojson` and `shortcut-original.geojson`; original timestamps and elevations remain there. The navigation calculations use latitude/longitude only; these files do not establish elevation datum, gradients or stairs.

User descriptions: covered pedestrian walkway, approximately 3 metres wide; dirt pedestrian shortcut, approximately 2 metres wide, with no roof. These are user-reported attributes, not measured geometry. The map's line stroke is a screen symbol, not a surveyed physical width. No building outlines, connecting streets, gate access, endpoint names, obstacles or accessibility are invented. This is a pilot for guidance along one selected path at a time, not a verified campus network or an emergency-navigation service.

Shortcut recorded endpoints (latitude, longitude): **A 9.424648, 42.038806**; **B 9.424745, 42.039640**. Its timestamps span 15:43:04–15:44:46 East Africa Time on 3 December 2026. The closest endpoint pair in these two files is approximately **628.44 m** apart (straight-line distance, not a walking route). Selection loads each file at its original coordinates. There is no coordinate translation to join them. Shortcut SHA-256: `B5E8C5486FF5B3E81101C8F6D33DD80464A09220F924F56F4E28D93F7EEA3E4E`.

The journal is schema 4. Populated versions 1, 2 and 3 migrate without rewriting existing observation rows or parcel bytes. New observations add nullable requested_source, stream_id and detail_json fields; new events and decisions tables preserve source changes, selection provenance and derived path progress. Legacy provenance stays null. A visit's position_source is its initial selection; actual subscriptions and selected originals are identified in observations, decisions and events. The separate GeoSurvey database is not touched.

For these short paths, a local equirectangular metric projection supports nearest-segment progress; original doubles remain unchanged. Polyline vertices/segments come from the provided files. Projection and its temporal checks produce a **derived progress estimate**, never a rewritten observation or asserted physical position. There is no coordinate smoothing, source blending, raw-dot snapping, connecting-route generation or production network map matching.

Version 0.4 selects original fixes using freshness, reported uncertainty, plausible displacement and source-transition confirmation before estimating route progress. Its matcher uses history and movement evidence for continuity/rejoining and abstains when plausible segments conflict. See [the complete policies and Organic Maps source attribution](POSITIONING_0_4.md). All thresholds are uncalibrated field-test choices; systematic GPS or path bias can pass them. These are not geographic accuracy guarantees.

Pilot thresholds in `Route.kt`: fix age 0–5 seconds, reported radius >0 and <=20 m, no original flags, distance from the finite path <= max(12 m, twice reported radius). Near-end requires <=8 m to the endpoint and remaining path, with reported radius <=10 m; the user must confirm Finish. Moving-away requires >=4 samples spanning >=5 s within a 12 s window and an increase >12 m in remaining distance; gaps >5 s or unsuitable positions reset it. These uncalibrated limits can misclassify biased/noisy GNSS, particularly under the roof. They do not determine whether a person is inside a three-metre-wide walkway.

The phone's reported accuracy circle is an estimate, not verified geographical error. Map arrows indicate the route direction relative to north, **not the direction the handset is pointing**. No magnetometer/gyro is assumed. Follow the physical walkway and use the screen as a provisional aid.

## Build

JDK 17; Android SDK 35; Gradle 8.10.2; AGP 8.8.2; Kotlin 2.0.21; minimum Android API 24, target 35. Uses the same cached toolchain versions as GeoSurvey but a separate Gradle project.

PowerShell from this folder:

```powershell
$env:JAVA_HOME='C:/Program Files/Eclipse Adoptium/jdk-17.0.13.11-hotspot'
$env:ANDROID_HOME='<your Android SDK folder>'
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

No reference-project code was copied. AndroidX libraries are Apache-2.0; Kotlin tooling is Apache-2.0. Google Play services location is an optional client under Google's applicable terms. The supplied tracks are user-provided; no Google basemap or Organic Maps engine/compiled map assets are redistributed. See [SDK assessment and platform references](SDK_ASSESSMENT.md). Android bearing denotes travel direction and would not establish handset orientation; this pilot uses no compass arrow.

## Version 0.4 verification and installation · 6 December 2026

Install [walkway-guide-0.4-debug.apk](walkway-guide-0.4-debug.apk) as an update without uninstalling or clearing data. Same application ID and signing key as earlier Walkway Guide versions. GeoSurvey remains a separate application.

Start with **Find me** outdoors. Internet assistance starts off. Enable it explicitly if wanted; GPS stays on while connection and Google readings are checked. Blue/red ring describes connection; the wide grey circle describes reported uncertainty. Choose the path and end, then Guide me. Finish remains at the bottom. After finishing, **Export walk evidence** creates a ZIP of all saved visits for review.

Final build/test/lint passed in **4m 52s**, **46 tests passed**, zero failures/errors/skips, lint **0 errors / 10 warnings**. Includes populated 1/2/3→4 data-preservation checks, failure/fallback/late-callback integration, policy and Compose tests, export integrity, and host-rendered screenshots. These are automated/synthetic results; **physical verification and measured accuracy improvement are pending**. Follow [the detailed field steps](FIELD_TEST_0_4.md), one short trial before group use.

APK **9,661,889 bytes**. SHA-256 **60795B00204FD4A39AEB5FBF0C58325EB385C36D235C4EECEB44F1025A4251EE**. v2 signature verified with unchanged certificate **466e0cc59321f01d4aa3964a4cfaa0ee06a9346662269ffb249ce25bc10b4903**. Both packaged GeoJSON files match the user originals exactly. [Release evidence](release-evidence-0.4.json).

```powershell
& 'adb' install -r 'C:/path/to/GeoSurvey/new/walkway-guide-0.4-debug.apk'
```

ADB found no device; no installation or data clearing occurred. Actual Google benefit, GPS error, screen-off endurance and battery use still need phones. [Current positioning decisions](POSITIONING_0_4.md) explain the independent Organic Maps-inspired improvements, provider policy, thresholds and limitations.

## Version 0.3 verification and installation · 6 December 2026

Install [walkway-guide-0.3-debug.apk](walkway-guide-0.3-debug.apk) as an update, without uninstalling or clearing data. Same application ID and signing certificate as 0.1/0.2. Existing GeoSurvey is a separate app and was not changed.

Start outdoors with **Find me**. You can view your position without selecting a destination. Choose a path and endpoint when you want guidance. Scroll below the map to **Positioning · change** to explicitly select Google assisted when supported; stop location first if it is running. See the [ordered physical test instructions and separate result log](FIELD_TEST_0_3.md).

Automated release check: Gradle build/test/lint **passed in 2m 38s**; **32 tests, zero failures/errors/skips**, including guidance rules, separate current-position display, conservative route progress, real-activity Compose controls, native-service transitions under Robolectric and populated SQLite upgrades from schemas 1 and 2. Native host renders were inspected at 360×740 dp; they are synthetic UI evidence, not physical-device tests. Lint: **0 errors, 10 warnings** (worker preference commits, version notices, backup configuration). An initial PixelCopy capture timed out and was replaced by native view drawing; Fragment 1.8.5 resolves a lint error from an older Play services transitive dependency.

APK size: **11,700,726 bytes**. SHA-256: **301BC7BD4F4FC1DBB0DC46F6715D9D53417D9A054F4C61C5F43B1C48A817D80A**. apksigner v2 verified; certificate SHA-256 **466e0cc59321f01d4aa3964a4cfaa0ee06a9346662269ffb249ce25bc10b4903**. Both packaged track files match the user's originals byte-for-byte. Play services and the compatible Fragment library increase APK size from 0.2; phone RAM/battery impact has not been measured.

```powershell
& 'adb' install -r 'C:/path/to/GeoSurvey/new/walkway-guide-0.3-debug.apk'
```

ADB listed no device; no installation or data clearing occurred. A03 and other phones still need actual update-retention, Google availability/delivery, offline/screen-off, interruption and usability checks. No measured geographical improvement is claimed. Full campus routing, connected junctions, surrounding basemap, voice/compass directions and portable guidance-debug export remain pending. [Organic Maps SDK assessment](SDK_ASSESSMENT.md) explains why its full engine is not embedded in this release.

## Physical acceptance checklist (not yet performed)

1. Install the standalone APK alongside GeoSurvey; confirm the two launcher icons and old surveys remain available.
2. Open Walkway Guide offline. Confirm the entire path, A/B labels, map zoom and Help work before granting location.
3. Choose Covered walkway or Dirt shortcut, go to that actual path, select B, tap Guide me and grant precise location. Confirm the actual starting end corresponds to A; do not assume the labels are known landmarks. Check that the shortcut displays approximately 2 m, no roof and dirt, while the covered walkway keeps its own description.
4. Wait for current location and the guidance banner. Walk toward B. Compare real bends with the line; check that the remaining distance generally decreases and the dot is not artificially pinned to the line.
5. If safe on the walkway, walk back several metres to check the moving-away cue. Ordinary GPS jitter must not repeatedly produce misleading warnings; report what happens rather than assuming the policy is accurate.
6. Near B, verify the actual endpoint and tap Finish. Repeat toward A. The app must not announce certain arrival merely from uncertain readings.
7. Disable phone location while guiding: directions/distance must pause and an action to enable it must be visible. Re-enable, and check recovery only after new usable readings. Try permission denial and approximate-only permission separately.
8. Lock the screen for a minute and reopen. Check continuity and the notification Finish action. Check text at larger font size and bright outdoor lighting. Host UI tests are not physical usability evidence.
9. Finish from the app and notification. Force-stop during a separate test, reopen, and confirm interrupted guidance needs an explicit restart. No background launch should occur.
10. From somewhere away from this path, confirm it does not draw a route across unmapped ground. A hollow old/uncertain position is not a current direction instruction.

Record actual device model, Android version, time, selected endpoint, offline/online state, observed behavior and screenshots separately from automated results. Independent controls and more verified map data are required before public navigation. No physical-device success is claimed.

## Version 0.2 verification and installation · 4 December 2026

Build, tests and lint passed (49 s; final repeat 3 s with tests up-to-date). **21 tests passed, no failures/errors/skips**: 12 navigation, 4 real-activity Compose, 5 source/SQLite/flags tests. Added independent shortcut location and no fabricated connection, selected-path service intent, active-path selection lock and populated schema 1→2 preservation checks. Lint remains zero errors and eight warnings. Both source assets match the user originals byte-for-byte inside the APK.

Install **walkway-guide-0.2-debug.apk** as an update to Walkway Guide, without uninstalling either app. Select **Dirt shortcut**, choose A or B, and tap Guide me. Covered walkway remains separately selectable. Acquisition remains native GPS; this update adds path data and selection, not assisted indoor positioning.

APK size: 8,748,833 bytes. SHA-256: `AF9B275CDD3490FC4FECB01F82FF39A3335119D17E8502F1375670B99702EE29`. apksigner verified v2 with the same debug signing certificate as 0.1. Actual handset upgrade retention, navigation at the new shortcut and screen-off behavior have not been verified.

```powershell
& 'adb' install -r 'C:/path/to/GeoSurvey/new/walkway-guide-0.2-debug.apk'
```

## Version 0.1 verification · 4 December 2026 (historical)

Final Gradle build, unit tests and lint passed in 33 seconds: **17 tests passed, no failures or skips**. Includes 12 navigation-policy cases, 3 asset/SQLite/flag cases and 2 real-activity Compose tests at 360×740 dp. The initial UI test launcher failed; switching to the actual manifest-declared MainActivity fixed the harness. Lint reports zero errors and eight warnings (synchronous preferences on the worker, dependency notices, backup configuration). Real Android service delivery, screen-off endurance and map usability still need the physical checklist above. ADB found no device; no install/data clearing was performed.

Standalone APK: `walkway-guide-0.1-debug.apk`, 8,748,327 bytes.
SHA-256: `F11A60F8C9DDCBCFD28F35668D65247A3C5089FACD7C663189DC08CE74A88F0D`.
Signature verified with Android SDK apksigner, v2; debug certificate SHA-256 `466e0cc59321f01d4aa3964a4cfaa0ee06a9346662269ffb249ce25bc10b4903`.
Packaged asset matches the original source exactly, SHA-256 `526B2C0643F2F8A8D08D9F989FCFBCA1DDB581A549AC0A2834EE2923FC5B4043`.

To install, copy this APK to the phone, open it and allow installation from the app used to open the file if Android asks. Open the new **Walkway Guide** icon. Do not uninstall GeoSurvey; it is a different app. Alternatively, with an authorized USB device:

```powershell
& 'adb' install -r 'C:/path/to/GeoSurvey/new/walkway-guide-0.1-debug.apk'
```

### Physical-device log

User report received 4 December 2026: location permission allowed, but Me remained grey while at home in the preceding version. The exact installed version was not independently checked and no device logs were supplied. A disabled Me means no coordinate was available to that UI; permission alone does not demonstrate position delivery. Indoor GPS reception was discussed as a possible cause, not measured or proven. No successful field navigation has been established from this report. Version 0.2 physical verification remains pending. Future results belong here with device, date, condition, actual observation and unresolved issues, separately from the automated results above.

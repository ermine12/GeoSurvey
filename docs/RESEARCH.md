# Android positioning research for an Ethiopian campus survey

**Recommendation for review.** Begin with explicit framework GPS recording, append every delivered fix with its reported uncertainty and time, and make point occupation a separate field action. A person can mark a doorway while walking, then revisit it to collect a stationary occupation. A building name, entrance coordinate and building footprint are distinct observations.

The local source audit follows acquisition into the writers at five pinned revisions. The comparison includes file and symbol evidence for each finding. Algorithm proposals, physical tests and implementation gates are in the accompanying documents. [Source comparison](REFERENCE_COMPARISON.md) · [Accuracy strategy](ACCURACY_STRATEGY.md) · [Implementation plan](IMPLEMENTATION_PLAN.md)

## Device evidence and capability report

Samsung Africa lists GPS, GLONASS, Galileo and QZSS and lists accelerometer, light and proximity sensors for **SM-A035FZBDXFE**. This identifies a marketed A03 variant. Record the Ethiopian handset's exact model, build fingerprint, Android release and SDK level before applying any variant-specific inference. Satellite visibility in Ethiopia depends on location, sky and time. The specification gives no fix-error distribution, usable signal frequencies or sampling cadence. [Samsung Africa Galaxy A03 specifications](https://www.samsung.com/africa_en/smartphones/galaxy-a/galaxy-a03-blue-32gb-sm-a035fzbdxfe/)

| Question | Probe during a survey preflight | Evidence and fallback |
|---|---|---|
| Can this app collect precise fixes now? | Record permission granularity, system location state, package GPS feature, provider list and enabled state, then request fresh GPS updates outdoors | Distinguish missing, disabled, denied, timed out and delivering. Keep session waiting or allow unlocated observations. Preserve approximate-mode status if encountered. |
| Which satellites are visible or used? | On API 24+ register GnssStatus.Callback and verify events. Store event receipt time, constellation, SVID, C/N₀, usedInFix, elevation and azimuth when available | Missing callbacks after a bounded outdoor trial mean unobserved under those conditions. Record status independently of fixes. |
| Are multiple frequency bands observable? | On API 26+ check GnssStatus.hasCarrierFrequencyHz per signal, or presence flags on raw measurements. Group Hz by constellation, SVID and epoch, identify known bands | Distinct nominal bands for the same constellation/SV provide evidence of multi-band observation. Different GLONASS channels alone do not. Seeing two bands cannot establish how the receiver used them in a position solution. |
| Are raw observations usable? | API 24+ test registration during active GPS and inspect GnssMeasurementsEvent clock, discontinuity count, state, time uncertainty and populated fields. On API 30+ also inspect getGnssCapabilities with version-appropriate methods | Store API capability, registration outcome and observed event/field counts separately. Missing carrier phase or repeated timeouts leave the feature optional. Use ordinary Location fixes independently. |
| Are gyro, magnetic field, accelerometer, step detector or step counter available? | SensorManager.getDefaultSensor for each type, record metadata, attempt registration and walk a labelled course. Request ACTIVITY_RECOGNITION when required for step sensors on API 29+ | Null sensor, denied, registration failure, no events and observed are distinct. Android sensors may be virtual. Empirical events verify usability, while hardware implementation requires vendor evidence. |
| Will recording survive field conditions? | Compare screen on/off, locked, power saver, long offline start, pocket vs upright, signal loss/recovery and low storage on this build | Measure first fresh fix, cadence, gaps, missed annotations, battery and temperature. Firmware and settings travel with each result. |

Android documents raw measurement support expectations and optional fields. Version and marketing claims alone cannot establish what the application actually receives. Use AndroidX compatibility registration for GNSS measurements where appropriate, including the Android 11 pre-QPR1 callback issue. [Android raw GNSS measurements](https://developer.android.com/develop/sensors-and-location/sensors/gnss) · [LocationManagerCompat](https://developer.android.com/reference/androidx/core/location/LocationManagerCompat) · [GnssStatus](https://developer.android.com/reference/android/location/GnssStatus) · [Android sensor discovery](https://developer.android.com/develop/sensors-and-location/sensors/sensors_overview)

## Platform GPS versus Google Play services fused location

| Decision | LocationManager.GPS_PROVIDER | FusedLocationProviderClient |
|---|---|---|
| Attribution | Explicit GNSS provider. The chipset/OS already estimates the location. Coordinates are receiver solutions. | Request high-accuracy priority. Play services chooses and can combine sources. The client cannot force GNSS alone. |
| Offline availability | Framework dependency. Satellite fixes can work without a network. Assistance availability and start conditions can affect time to fix. | Needs functioning Google Play services on that build. Can deliver offline positions with locally available inputs. Network-derived aids, performance and source mix vary. |
| Timing | Request a modest interval and zero minimum displacement. Save fix elapsed time plus callback receipt. OS and receiver determine delivery. | Request interval, minimum displacement and batching explicitly. Inspect every LocationResult.locations element. Batches can arrive out of order. |
| Accuracy and diagnostics | Reported radius and optional fields. GNSS status and measurements can be registered in parallel. | Returns Location with a reported radius. A concurrent satellite callback cannot prove the fused solution used a particular signal. |
| Tradeoff | Easier provider provenance, fewer package dependencies. Continuous GNSS consumes power and can lose fixes indoors. | May improve availability and energy use under some conditions. Mixed provenance complicates comparisons near buildings and during reacquisition. |
| Proposed use | Baseline recording and replay. | Later opt-in, separately labelled experiment. Record dependency/version, permission and request. Never merge the streams as independent observations. |

Android's **framework** FUSED_PROVIDER (API 31) and Google's FusedLocationProviderClient are different interfaces. Treat cached last-known locations as context with age, and wait for a fresh fix to locate a waypoint. [LocationManager](https://developer.android.com/reference/android/location/LocationManager) · [Google location requests](https://developers.google.com/android/reference/com/google/android/gms/location/LocationRequest) · [FusedLocationProviderClient](https://developers.google.com/android/reference/com/google/android/gms/location/FusedLocationProviderClient)

## API and lifecycle compatibility

| Android gate | Consequence for this design |
|---|---|
| API 17+ | Location.elapsedRealtimeNanos provides fix ordering within a boot. Wall-clock time supports interchange. Preserve both. |
| API 23+ | Fine/coarse are runtime permissions. Handle denial and revocation while recording. |
| API 24 / 26 | GNSS status, NMEA listener and raw callbacks on 24+. Guard optional vertical, speed and bearing accuracy on 26+ using presence flags. |
| API 26 / 28 | Use a notification channel on 26+, start the foreground service from the visible survey action and promote promptly. Declare FOREGROUND_SERVICE for applicable targets on 28+. |
| API 29 / 30 | Declare foreground service type location for applicable targets. A user-started location foreground service can continue with the screen locked. Background location has a separate grant path when a workflow genuinely needs background initiation. |
| API 31+ | Request coarse and fine together and check the granted precision. Background foreground-service launches are restricted for applicable targets. Treat precision downgrade/process restart as an interruption. |
| API 33+ | Handle POST_NOTIFICATIONS UX. Foreground service still requires its notification even when permission is declined. Keep stop/status available in the app. |
| API 34+ targeting 34+ | Declare FOREGROUND_SERVICE_LOCATION and satisfy location service prerequisites at creation, including while-in-use access or a valid exemption. Begin from visible UI. |

Proposed initial minimum SDK is 24, subject to checking the actual phone and deployment fleet. Guard newer APIs by runtime SDK and target-specific rules. An API existing on the phone does not imply a populated value. Capture horizontal accuracy as the estimated 68th-percentile horizontal radius in metres. Keep missing fields null. Altitude from getAltitude is above the WGS84 ellipsoid. Store any mean-sea-level height separately with its datum. [Location](https://developer.android.com/reference/android/location/Location) · [Location permissions](https://developer.android.com/develop/sensors-and-location/location/permissions) · [Location foreground service requirements](https://developer.android.com/develop/background-work/services/fgs/service-types) · [Notification permission](https://developer.android.com/develop/ui/views/notifications/notification-permission)

## Review decisions

Approve a raw-first GPS baseline, actual-device preflight and independent checkpoint campaign before selecting production filters. Confirm what feature needs to be distinguishable in each campus area, who can supply control with known uncertainty, and how to handle unresolved parallel paths. A missing basemap is compatible with collection. All proposed local processing works with a blank map and no account.

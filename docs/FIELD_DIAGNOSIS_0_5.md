# Field diagnosis milestone 0.5

Implemented 1 December 2026 for a new Samsung A03 field trial. This milestone improves evidence and feedback; it does not claim improved geographical accuracy. Read this alongside the existing accuracy research and architecture.

## What changes

- Start survey opens a session and requests the selected providers. It preserves the waiting interval and every delivered observation. The service automatically announces readiness from a saved fresh, unflagged position with a valid reported radius no greater than the existing 25 m threshold. This is a provisional usability rule, not ground verification. The user need not run a separate satellite check or press a second recording button. Waiting at the intended start prevents walking an unmeasured first section.
- The active banner shows each provider separately. Service-owned states continue without the activity. Optional alerts are selected in Settings: on-screen only (default), vibration, or sound and vibration. First readiness is immediate; initial waiting is reminded after 30 seconds; other ordinary warnings require five seconds of persistence, with a 30-second cooldown. An unchanged state does not repeatedly alert. Recording/save failures request immediate alerts. Android settings can suppress delivery. Recovered interruption is reported when the app runs again; a dead or force-stopped app cannot alert.
- Feature buttons capture tap time before queueing work. Their provisional coordinate uses the existing preferred stream (GPS in comparison mode) and only eligible evidence already handled by that time. A transactional Feature mark event separately links the latest available observation ID in every selected stream and records whether each meets the rule. This does not average providers. An unsuitable preferred position leaves the mark unlocated and needing revisit, even if the other provider has evidence.
- Note an event accepts call, building, stop, phone-placement and other observations. The user supplies this context; the app does not inspect calls. Minutes ago is explicitly approximate. Historical notes do not infer a coordinate or segment from elapsed clocks across boots. Recent notes appear in Surveys; all notes for the selected survey are exported.
- The sketch uses one local metre scale for both axes. Questionable observations are crosses. Lines break at questionable observations, invalid coordinates, non-increasing times and gaps greater than five seconds. This changes the drawing, never the original coordinates. Large outliers can still compress the visible route. The display remains bounded to 1,500 survey observations; raw distance is labelled as a noisy, unverified distance for that view/source/segment.

## Diagnostic package

Pause or stop, then choose Surveys → History → Export for diagnosis. The ZIP is a transactionally consistent snapshot of the selected survey at export time. It is staged privately, checked, copied through Android's document picker, then read back and SHA-256 checked. A failed destination may contain a partial file; the app reports failure rather than success. Later notes or late callbacks are not retroactively added to an already exported snapshot.

| Entry | Evidence |
|---|---|
| `manifest.json` | Format version, capture build/inventory, export device/version, session state, uncertain tail, per-entry record counts and SHA-256, interpretation limits |
| `session.jsonl`, `streams.jsonl` | Session, provider identities, segments, counters and request/freshness information, including streams with no observations |
| `observations.jsonl` | Every stored original row for this survey, optional nulls, flags, timing, network state and base64 Android parcel |
| `observations.csv` | Original explicit fields plus provider and segment; binary parcel excluded |
| `events.jsonl` | Start/resume/stop, existing satellite and sensor summaries, connectivity, observed screen/power/location changes, timing, quality transitions, requested alerts and user notes |
| `marks.jsonl`, `places.jsonl`, `place-fix-links.jsonl` | Feature/place identities, unlocated records, provisional positions, notes and observation associations |
| `review.gpx` | Separate provisional tracks by provider and segment, using the stated existing suitability rule and breaks; excluded original rows remain in JSONL/CSV |

JSONL means one JSON object per line. A non-finite SQLite floating value is encoded as an object with a `nonFinite` string rather than silently replaced with a coordinate or null. SQLite can already have converted NaN to null; the captured Android parcel remains the original payload. Android parcels require a compatible Android implementation to decode and are not a portable archival format by themselves.

The normal Export GPX remains an original-coordinate view: valid coordinate rows are retained, questionable rows isolated by segment breaks, with extensions for original fix ID, flags, review requirement and reported radius. GPX element order follows the GPX 1.1 schema. Third-party viewers can ignore extensions or join tracks; do not use their drawing alone as evidence that an interval was measured. No source is blended with another and no missing points are generated.

This ZIP is **not a restorable backup**. It excludes photo bytes and separate one-minute probe sessions. It contains private locations and notes. Share it only with the intended reviewer and retain the app's data. Older surveys can be exported, but new timing/event fields are not invented for old captures.

## Diagnosing delay and deviation

New sessions record the UI start request, service entry, segment creation, provider-registration call, first saved observation, and per-observation callback-handled/processing/transaction-start/commit-acknowledged times. Fix timestamps remain separate. Callback handling occurs on the existing serial journal worker: these times do **not** measure the OS queue entry time or independently prove device delivery latency. A secondary diagnostic event can fail after a successful observation commit; this produces a separate diagnostic warning and must not change committed/failed measurement counts.

Screen/power/location state is sampled once per second while the worker runs and stored on change; short transitions and events during process death may be missed. Native satellite summaries retain their existing five-second sampling and signal counts, not unique-satellite identity, signal-strength histories or Google's internal satellite solution. Optional sensor registration/first-event diagnostics are not continuous inertial tracking. There is no automatic call log, call audio or cellular identity collection.

This evidence can locate suspicious intervals and distinguish missing callbacks, stale positions, observed save failures and environmental context. It cannot prove that a call, hill, building, internet state or hardware defect caused an error. A smooth line, agreement between GPS and fused, and a small reported radius remain insufficient to establish actual geographical accuracy. Android/Google assistance is optional and does not guarantee building-area accuracy. Comparison collects both sources during one walk, separately; a third combined route is not produced.

## Engineering decisions and official sources checked

- Notification channels allow user-controlled importance, sound and vibration; channels use separate IDs for vibration and sound choices. Android 13 notification permission is requested for optional alerts. Android can suppress delivery, so the journal says requested rather than delivered. See [Android notification channels](https://developer.android.com/develop/ui/views/notifications/channels) and [notification runtime permission](https://developer.android.com/develop/ui/views/notifications/notification-permission).
- Alerts use notifications instead of an independent continuous vibrator/alarm service, avoiding a second lifecycle and respecting system settings. See [Android Vibrator reference](https://developer.android.com/reference/android/os/Vibrator). Physical sound/vibration delivery is pending A03 verification.
- Document export uses the system picker and a checked destination; it needs no broad storage permission. See [Android Storage Access Framework](https://developer.android.com/training/data-storage/shared/documents-files).
- Export ordering was checked against the primary [GPX 1.1 schema documentation](https://www.topografix.com/GPX/1/1/). No reference-project implementation was copied.
- Room stays at schema 3 with the existing identity hash and migrations. No destructive migration, deletion, new positioning dependency, filtering or changed acquisition request is introduced. Extra timing writes add I/O and storage; performance/battery on the A03 is unmeasured. A separate acquisition/writer pipeline remains deferred until evidence warrants that architectural change.

## Your next physical trial

1. Copy the new APK to the phone and install it as an **update**. Do not uninstall or clear storage. Verify that old Surveys and Places are still there. Stop and report any signature/install error instead of bypassing it by deleting the app.
2. Open Settings. Choose Research comparison for this test if Google services are available. Both providers will be observed during the same walk. If unavailable, explicitly choose Standard surveying and record that limitation.
3. Select Vibration or Sound and vibration, allow notifications and press Test selected alert. Record whether you actually felt/heard it. Check phone volume/Do Not Disturb if silent. This test does not establish GPS readiness.
4. Choose a familiar safe route with an open starting area, identifiable junction/entrance and, if available, a section between buildings. Record your approximate start time, internet and battery-saver settings, and usual phone placement. Data internet may stay on for the initial comparison; this is not a claim it fixes errors.
5. At the real starting point press Start survey once. Observe both source states and saved counts. Stay there until the selected evidence is ready; for a complete paired comparison wait for both. If one never becomes ready, save a note recording the wait and proceed only knowing that provider lacks the beginning. Do not pretend the earlier section was measured.
6. Walk normally. Mark a junction or entrance while physically at that feature. Add a nearby landmark/name in a note. If the mark is unlocated, return another time; do not relocate it by guessing. Do not cross into danger to obtain a better signal.
7. Stand at an identifiable spot for about a minute, note Standing still, then Walking again. Notes help distinguish drift during a stop from real walking. Hills and stairs can be included; record them as context rather than assuming they caused error.
8. Note screen lock, lock for about two minutes during safe walking, then unlock and inspect saved counts/state. If a call naturally occurs, note its start/end or add an approximate retrospective note afterward. Do not handle the app while crossing roads.
9. Pause and resume once. Check that the same survey continues with a new segment. Stop at an identifiable end point. Save a note for any obvious wrong turn in the sketch, long wait or missing alert, using the actual landmark and approximate time.
10. Export for diagnosis from that survey's history. Wait for the checksum-verified success message. Send the ZIP, app version, short description of where you actually walked, and any alert/installation problems. A screenshot alone or GPX alone cannot replace the diagnostic package. No independently surveyed coordinates are required for this first reliability trial, but actual metre error cannot be calculated without a suitable reference.
11. After reviewing the first package, run a short separate Standard/offline test with data and Wi-Fi off and system Location on. For recovery, use a disposable survey: note the saved count, force-stop, reopen, confirm Interrupted and retained measurements, resume explicitly and stop. No alert is expected while force-stopped. Restore radio settings afterward. Preserve existing data throughout.

One walk is enough for the first native/fused comparison. Repeat trials later are for reproducibility and changed conditions, not because comparison requires walking separately for each provider. Physical results must be appended to GALAXY_A03_FIELD_LOG.md; automated results belong in IMPLEMENTATION_STATUS.md.

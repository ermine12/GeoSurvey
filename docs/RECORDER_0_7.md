# Recorder reliability 0.7

This milestone strengthens collection and provisional stationary places. It does not establish improved absolute accuracy, replace the Android/Google position solvers, or enable production trajectory smoothing, sensor dead reckoning, automatic road snapping or multi-visit averaging.

## Implemented contract

- Android location callbacks use a dedicated acquisition HandlerThread. Each delivered batch is timestamped and copied before journal processing. The single journal writer still serializes database mutations. ObservationDelivery admits at most 32 queued/executing batches; when full, the acquisition callback waits instead of dropping a batch. One waiting batch, provider batch size and Android's internal callback queue are outside that bound. This is backpressure, not unlimited memory or zero-loss after power/process failure.
- Pending counts include copied observations waiting for the journal, not only the batch currently being written. Original transactions remain independent of secondary review/timing evidence. Queue delay can be calculated from processingStartNs minus callbackHandledNs for captures from version 0.7. Prior versions stamped callbacks on the journal worker; compare capture versions before interpreting the fields.
- A registration failure is attributed to its source. In comparison, the other already-selected source continues to be requested, with an explicit warning. The app never replaces the displayed/marking source. If that source failed, finish and explicitly choose a different source for a new survey. Failure of all selected sources interrupts recording. Unavailable services detected by setup still require an explicit mode choice; no automatic subscription to an unselected source is added. Availability=false is not treated as definitive registration failure.
- Pause and Finish capture the user's tap time before waiting for the writer. Original callbacks received afterward are still saved and flagged after the boundary when it is known. Review geometry respects the stored interval. The foreground-service release waits for currently counted pending observations to finish. An end with pending observations conservatively marks uncertainTail; it does not claim that every callback has been durably saved. Android can still kill the process or revoke access.
- Stationary collection retains its requested 45-second interval, even if its completion task runs late. Pause/stop/service interruption immediately ends it as needing revisit. A delayed completion cannot turn a canceled collection into a successful estimate. All associated delivered observations, including poor ones, are linked separately from the IDs used for estimation. Process-recovery end time remains unknown where no actual boundary survived.

## Provisional place estimate, occupation-v2

Original coordinates are never overwritten. A derived place position uses the coordinate-wise median of eligible observations from one source. A successful collection requires at least ten suitable observations spanning at least 30 seconds; first and last must be within five seconds of their collection boundaries, and there must be no eligibility gap over five seconds or non-increasing time. Existing fresh/unflagged/finite reported-radius ≤25 m eligibility remains, together with separate review flags.

Three or more readings with reported speed minus available speed uncertainty above 0.5 m/s, or any eligible position more than 10 m from the median, require a revisit. These are conservative, uncalibrated motion/scatter checks; they can reject stationary noisy readings and miss slow movement or shared bias. Missing speed uncertainty is not invented. Passing does not prove stillness or true accuracy. These limits need actual A03 trials before any stronger claim.

The Place collection ended event records the policy, interval, interruption, reason, raw count and used fix IDs. A rejected collection retains any earlier provisional point with needsRevisit=true; it does not substitute a guessed coordinate. Existing places are not recalculated or rewritten by the upgrade. Room remains schema 4.

## Physical acceptance, not yet performed

1. Install as an update; confirm earlier surveys and places remain.
2. Repeat a familiar short comparison walk and share its diagnostic ZIP. Confirm each provider's actual saved count, including any missing source. Do not disable Google services system-wide to induce a fault; injected provider failures are covered by host tests.
3. At an identifiable outdoor place, stay still throughout a 45-second collection. Record whether it completes or asks for revisit and export the original evidence. This tests the workflow, not actual accuracy without a reference mark.
4. In a disposable survey, begin another place collection and pause after about 10–15 seconds. Wait beyond the original 45 seconds. It must remain marked for revisit, not turn into a completed estimate.
5. Walk slowly during a separate collection and note the actual movement. It may be rejected, but a successful result does not prove the detector reliably detects motion. Do not publish that point as a stationary control.
6. Test screen lock, an ordinary call, offline conditions and explicit pause/resume. Record gaps, battery usage, saved/pending/failed counts, duration and phone placement. Use a disposable survey for force-stop/reopen; never clear storage.

No full-disk or long-duration physical test has been performed for this release. Failed writes cannot be promised durable preservation on unwritable storage. Automatic resumption after force-stop/power loss is not implemented; the explicit interrupted-session recovery behavior remains.

## Next accuracy gate

Use separate provider streams from the same walk to compare availability, delay and consistency. Obtain independently identified reference points/paths with known uncertainty before declaring an accuracy winner or enabling an estimator. Multi-visit alignment, filtered/smoothed trajectories, connected-map validation and navigation releases remain subsequent stages. They cannot be validated from code tests or invented coordinates.

References consulted: Android [LocationManager callback/Looper APIs](https://developer.android.com/reference/android/location/LocationManager), Google [FusedLocationProviderClient request/removal APIs](https://developers.google.com/android/reference/com/google/android/gms/location/FusedLocationProviderClient), and the existing project accuracy strategy. No reference-repository source or new runtime library was imported.

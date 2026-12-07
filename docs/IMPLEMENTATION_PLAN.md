# Staged implementation plan for review

## Approved recorder strengthening, 0.7

Implement independent provider failure handling, bounded acquisition-to-writer delivery, tap-time end boundaries and interruption-safe stationary collection before expanding the field campaign. See [0.7 details](RECORDER_0_7.md) and root status for verification. Retain explicit recovery after process loss. Further accuracy estimation and multi-visit map construction still depend on independent reference evidence and the staged accuracy gates below; this release does not enable unvalidated route correction.

## Approved usability revision, 3 December 2026

The current approved 0.6 work advances practical collection before production estimation: explicit prepare/Start walking, persistent Pause/Finish, independent location warnings, explicit path-section ends, separate review cues, comparison as the pilot default and uniquely identified diagnostic sharing. See [the 0.6 pilot](PILOT_0_6.md) and root implementation status for actual completion/tests. This supersedes old advice to begin walking automatically when a single fresh fix appears.

Next gate: one short acceptance trial on each intended phone, including update retention, offline/screen-off capture, recovery, alert delivery and export. Only then expand the four-person campaign. Select a deployment mode from actual availability, geographical reference and resource evidence, not smoothness. Deferred work: offline basemap package, complete archival restore, photo-byte backup, map-wide review/merging and verified navigation. No production filtering, snapping or provider blending is part of this milestone.

**First milestone:** collect and recover an entire offline walk and its annotations on the target A03, then export the original measurements for independent inspection. Defer production filter tuning until the baseline and the control protocol exist.

| Stage | Dependency | Deliverable after approval | Exit evidence |
|---|---|---|---|
| 0. Site and device preflight | Research review | Identify handset/build and campus trial sites. Inventory permissions, providers, available sensors and actual GNSS events using existing diagnostic tools. Agree feature definitions, controls, tolerances, phone placement and field form. | Dated device report separating observed and unknown fields, site sketch with reference uncertainty, selected minimum SDK and first test route. |
| 1. Durable baseline | 0 | Native service, session state machine, GPS listener, SQLite journal and minimal start/pause/resume/stop interface. Capture both clocks, presence flags, source and gap events. Add lossless snapshot archive and restore verification. | Screen-off offline walk recovered after process death. Raw archive round trip matches committed data, and interruption is visible. |
| 2. Survey observations | 1 | Timestamped feature marks, unlocated notes, occupation start/end, multilingual names, explicit feature/entrance/edge relationships and optional attachment hashes. Add segmented GPX and GeoJSON for inspection. | Surveyor records a shortcut, junction and entrance beside a named building. GIS import preserves breaks and names, and every located observation opens its source fixes. |
| 3. Baseline field campaign | 1–2 | Record actual A03 controls and repeat walks. Measure errors, end-to-end reliability, memory, battery and storage. Implement only the diagnostic streams needed for interpreting these trials. | Report with raw baseline, failure rates and calibration/held-out split. Agree device budgets and use-case acceptance criteria before model selection. |
| 4. Reproducible estimation | 3 | Offline replay, quality flags, robust waypoint estimates, optional forward Kalman and RTS smoothing, stop hypothesis and manual overrides. Each run links to immutable inputs and exact parameters. | Compare on identical held-out data. Enable a derived product only where positioning, coverage, topology and resource gates are met. Retain raw view as baseline. |
| 5. Multiple visits and review | 2–4 | Align matched edge traversals, quantify spread, preserve alternative branches, review feature revisions and record approval. Add fused-provider experiment if coverage gaps warrant testing. | Reviewed geometry links to supporting independent visits. Operator resolves or defers adjacent paths and doors. Paired provider results remain identifiable. |
| 6. Verified offline release | 5 | Versioned navigation-feature export, attribution and manifest, desktop GIS validation, restore test and documented field procedure. Consider GeoPackage only if consumers need layers/relations beyond existing formats. | Walk route end to end using released geometry. Reviewer checks connectivity, accessibility observations, source rights, positional evidence and reproducible export. |

## Decisions requested at review

- Adopt framework GPS, explicit manual recording and a full observation archive for the first milestone. Keep raw satellite measurements and motion sensors optional.
- Confirm the exact A03 variant and available control sources at the first campus. If only repeated walks are feasible, proceed with reliability and repeatability testing and mark absolute geographical accuracy unknown.
- Agree which objects must be distinguishable for release, for example two neighbouring doors versus the general approach to a building. Use these decisions to set acceptance thresholds independently of observed test performance.
- Select an app distribution licence before importing third-party code. Stage 1 can be written directly against the Android APIs.

[Android research](RESEARCH.md) · [Implementation comparisons](REFERENCE_COMPARISON.md) · [Offline architecture](ARCHITECTURE.md) · [Accuracy methods](ACCURACY_STRATEGY.md) · [Test cases](TEST_PLAN.md) · [Licence review](LICENSE_REVIEW.md)

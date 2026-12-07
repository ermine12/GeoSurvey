# Offline survey architecture for review

## Implemented 0.7 acquisition boundary

RecordingInputs now receives callbacks on a dedicated acquisition thread. RecordingEngine copies and timestamps each location batch before passing it through ObservationDelivery to the serial journal writer. Admission is bounded to 32 batches with blocking backpressure; provider batch size and Android's queued callbacks remain external limits. Pending counts include copied batches waiting for admission/commit. Original commits update counters before secondary processing. Stop/pause retains the tap boundary and waits for counted pending work before releasing the foreground service. Comparison registration failures are isolated by source; no displayed source is silently changed. See [the 0.7 contract](RECORDER_0_7.md) for stationary collection, failure behavior and physical verification still required.

## Implemented 0.6 boundary clarification

The running app uses Room, a native foreground service and the serial RecordingEngine worker. In schema 4, WalkingLeg adds a preparation start and nullable user-confirmed walking start/end to each survey segment. The existing Walk state remains Recording while preparation acquisition is active; UI language must use WalkingStatus to distinguish preparation from walking. Every callback still enters the original journal. Start walking is an event, not a newly generated coordinate.

PathSection stores explicit section endpoints and nullable source fix links. ReviewFlag stores versioned derived warnings separately from original flags. Both providers keep independent streams; the chosen display/marking source is fixed in WalkingLeg. Diagnostic ZIP v2 includes these tables and installation/survey identifiers. Legacy segments without these records remain explicitly unspecified. Production smoothing, verified release, full archival restore and the more extensive review model below remain proposed work. See [0.6 decisions](PILOT_0_6.md) and IMPLEMENTATION_STATUS.md for actual evidence and limitations.

Use one native Android process, Kotlin, one user-started location foreground service, a single serialized writer and an app-private SQLite database. Room is a candidate for schema migrations and typed queries. Native SQLite is a smaller dependency with more manual migration work. The decision hinges on recovery and migration tests. Collecting a route needs neither map tiles nor network credentials.

```mermaid
flowchart LR
  A[GPS fixes and optional GNSS callbacks] --> R[Recording service]
  B[Surveyor marks feature or pause] --> R
  R --> W[Ordered journal writer]
  W --> S[(SQLite observations and events)]
  S --> P[Versioned local processing]
  P --> D[(Derived geometry and lineage)]
  D --> V[Field review and topology checks]
  V --> E[Verified feature export]
  S --> X[Lossless archive export]
```

## Capture contract

Start from visible UI, verify precise permission and location settings, open session transaction, promote the service, then request updates. Initial trial request is 1 s and zero minimum distance to expose slow turns and stops. Store actual timing and compare against slower requests on device. A fix means an original platform Location delivered to this app. Optional raw satellite measurements are a different stream. Accept each callback promptly, copy its primitive values and presence bits, tag arrival sequence and route I/O off the callback thread. No stationary or accuracy gate on journal insertion.

| Entity | Minimum contents and invariants |
|---|---|
| session / capability snapshot | UUID, app/schema version, build/model, SDK, boot/time anchor, permission, request/provider configuration, observed diagnostics, context and start/end outcome |
| fix | Immutable ID, session/arrival sequence, fix and receipt elapsed nanoseconds, wall timestamp, provider, lat/lon doubles, altitude and datum, speed/bearing, all available accuracy fields and presence flags, mock flag, extras supported by schema. Keep duplicate and out-of-order arrivals. |
| diagnostic | Separate timestamped events for satellite status, NMEA or optional raw clock and per-signal fields including units, discontinuities and missingness. Preserve original NMEA text. Join by documented temporal tolerance and keep unmatched events. |
| survey event / segment | Append start, pause, resume, provider loss/switch, permission change, recovery and user stop. Record event time/boot and reason, inferred gap bounds and neighbouring fixes. Never imply traversability across a gap. |
| feature / occupation | Stable UUID, kind, original UTF-8 names and language/script, observation time, note, approach/offset, raw fix ID or explicit unlocated status, dwell interval and supporting IDs. Keep label edits as revisions. Link an entrance to its building and access path. |
| processing run | Algorithm and parameter version, input IDs/hash, metric CRS, exclusions and reasons, output geometry, segment/feature IDs and support across visits. Keep products side by side. |
| review / release | Reviewer, date, checked geometry version, independent evidence/uncertainty, access/level/topology checks, provisional/verified decision and superseding revision |
| attachment | Optional app-private file, content hash, size and feature/event ID. Finalize file then commit reference, reconcile orphan files on recovery. |

Phone position, entered map point, projected entrance offset and reviewed feature coordinates carry distinct provenance. Allow a surveyor to record a name or doorway with no fix and revisit it. Support place, entrance, junction, path and footprint geometries separately. Footprints require observed boundary evidence or a separately documented source.

## State, durability and resource limits

Use waiting for fix → recording → paused → recording → closed, with interrupted/error exits from each active state. Sequence events transactionally with observations. Show last **committed** sequence and stale-fix age. Derive acquisition status independently from UI visibility. Bind the UI to a read-only snapshot so rotation and map redraw cannot restart collection. Unregister callbacks and end the foreground service on explicit stop.

Use short transactions, WAL, foreign keys, unique session sequence, and an explicitly tested SQLite synchronous setting starting with FULL. Acknowledge each field mark only after commit. Keep the uncommitted window bounded by a configured number of rows and time; measure durability/energy with per-fix commits as the baseline. On queue pressure first disable optional high-rate diagnostics with an event. On sustained primary queue pressure, stop visibly and record loss bounds where possible. On ENOSPC, surface failure immediately, stop admission and preserve the last committed prefix. After process death identify open sessions, append an interruption on next launch, and require explicit resume in a new segment. A crash can lose callbacks between receipt and commit. Exact missing count may be unknowable.

Index session/sequence and feature/revision. Read timestamp ranges in pages. Render a viewport-limited, simplified display line. Run batch processing after stop, streaming one segment at a time, with cancellation and resumable staging. Commit a derived run only when complete. Bound optional raw logging by available storage, monitored file size and user selection. Measure queue depth, write latency, database growth, battery, resident memory and UI responsiveness before setting limits.

## Offline interchange

Offer a versioned evidence archive with a consistent database snapshot, referenced attachments, schema/units/CRS, algorithm metadata, row counts and SHA-256 file manifest. Use a SQLite-consistent backup/export or close/checkpoint before copying. Copying only a live WAL database file can omit commits. Validate counts, foreign keys and hashes after restore. Mark GPX and GeoJSON as convenience views. GPX gets an explicit segment per continuous recording and waypoint tags. GeoJSON uses WGS84 longitude then latitude and emits reviewed features with stable IDs and properties. Keep uncertain heights in properties with datum. A future GeoPackage provides layers and richer GIS typing at higher implementation cost. [GeoJSON RFC 7946](https://www.rfc-editor.org/rfc/rfc7946) · [SQLite WAL](https://sqlite.org/wal.html)

Export a bounded snapshot through the Android Storage Access Framework. Stage privately, verify syntax/counts, copy to the selected destination, then verify readable bytes before showing success. A document provider can leave a partial destination after cancellation. Mark it incomplete and offer a new export. A release includes only explicitly approved feature revisions. Evidence backup and public navigation products serve different audiences. No automatic uploads.

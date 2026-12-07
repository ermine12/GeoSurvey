# GeoSurvey project rules

Read the research, architecture, implementation plan and current IMPLEMENTATION_STATUS.md before changing this project. The first field site is Haramaya University and the first physical target is the Samsung Galaxy A03.

- Preserve every delivered original location observation, including duplicates, stale fixes and poor reported accuracy. Keep derived products separate and traceable.
- Never fabricate missing coordinates or automatically snap unknown paths onto roads.
- Label Android's reported accuracy as an estimate. Actual geographical error requires independent controls.
- Detect hardware and permissions on the running device. Distinguish declared, registered, observed, unavailable and untested capabilities.
- Keep acquisition independent of Compose and activity lifecycles. Use Kotlin, native Android location APIs, a foreground service and Room/SQLite.
- Core workflows must work completely offline. Online maps and assistance are optional.
- Design for ordinary users and low-end phones. Prioritize accuracy, integrity, reliability, usability and performance.
- Respect reference repository licences. Check file-specific grants before importing code or assets.
- Build and test each milestone before proceeding. Never fabricate test results. Maintain root IMPLEMENTATION_STATUS.md with completed work, pending tasks, decisions, test evidence and limitations.

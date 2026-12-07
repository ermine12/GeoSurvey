# GeoSurvey and Walkway Guide

Two native Kotlin Android apps for offline pedestrian geographic surveying and a small guidance pilot. The first field site is Haramaya University. Survey data is provisional until checked against independent evidence.

- `app/`: GeoSurvey collects original location observations, walked paths, places and field notes. See [research](docs/RESEARCH.md), [architecture](docs/ARCHITECTURE.md), and [implementation plan](docs/IMPLEMENTATION_PLAN.md).
- `new/app/`: Walkway Guide displays two separately supplied sample paths and gives cautious guidance along one selected path. See [its README](new/README.md) and [positioning decisions](new/POSITIONING_0_4.md).

The Android builds use JDK 17 and Android SDK 35. Build each app from its own Gradle project:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
.\new\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

Do not add real survey exports, user coordinates, handset logs, credentials, signing keys or build products to pull requests. Original location observations must remain intact in the app; derived route progress and review flags stay separate. The five reference repositories are local research material and are excluded from this repository. Their licences are reviewed in [LICENSE_REVIEW.md](docs/LICENSE_REVIEW.md); no reference source is copied into these apps.

See [CONTRIBUTING.md](CONTRIBUTING.md) before changing acquisition, storage or guidance. The project owner has not chosen a redistribution licence for this repository yet. Public visibility alone does not grant permission to reuse or redistribute its code; coordinate a licence decision before outside code contributions or app redistribution.

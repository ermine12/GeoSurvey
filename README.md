# GeoSurvey and Walkway Guide

Two native Kotlin Android apps for offline pedestrian geographic surveying and a small guidance pilot. The first field site is Haramaya University. Survey data is provisional until checked against independent evidence.

- `app/`: GeoSurvey collects original location observations, walked paths, places and field notes. See [research](docs/RESEARCH.md), [architecture](docs/ARCHITECTURE.md), and [implementation plan](docs/IMPLEMENTATION_PLAN.md).
- `new/app/`: Walkway Guide displays two separately supplied sample paths and gives cautious guidance along one selected path. See [its README](new/README.md) and [positioning decisions](new/POSITIONING_0_4.md).

## Run locally

1. Install Android Studio with JDK 17 and Android SDK Platform 35. Android Studio can download the SDK, platform tools and build tools. Internet is needed for the first Gradle dependency download; the apps' core surveying workflows work offline after installation.
2. Clone the repository. Open its root folder in Android Studio for **GeoSurvey**, or open the `new/` folder as a separate Android Studio project for **Walkway Guide**. Let Gradle sync. Do not import both as one Gradle project.
3. Select an emulator or connect an Android phone with USB debugging. On the phone, grant precise location and notification permission as prompted. For a real GPS test, go outdoors; an emulator or host test cannot establish physical accuracy.
4. Run the `app` configuration in Android Studio. The two apps have different application IDs, so both can be installed on one phone. A local debug build has your own debug signing key; it may not install as an update over another person's signed APK. Do not uninstall an existing installation containing survey data just to change signing keys.

The Android builds use Gradle 8.10.2, Android Gradle Plugin 8.8.2, Kotlin 2.0.21, JDK 17 and Android SDK 35. From the repository root in PowerShell, run each project separately:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
.\new\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

The outputs are `app/build/outputs/apk/debug/app-debug.apk` and `new/app/build/outputs/apk/debug/app-debug.apk`. These generated APKs are intentionally absent from GitHub. If Gradle cannot find the SDK, set `ANDROID_HOME` to your SDK folder or create the ignored `local.properties` containing `sdk.dir=...` in the project being built. To test lint too, add `:app:lintDebug` to either command. On macOS/Linux use `./gradlew` and `./new/gradlew`.

Do not add real survey exports, user coordinates, handset logs, credentials, signing keys or build products to pull requests. Original location observations must remain intact in the app; derived route progress and review flags stay separate. The five reference repositories are local research material and are excluded from this repository. Their licences are reviewed in [LICENSE_REVIEW.md](docs/LICENSE_REVIEW.md); no reference source is copied into these apps.

See [CONTRIBUTING.md](CONTRIBUTING.md) before changing acquisition, storage or guidance. The project owner has not chosen a redistribution licence for this repository yet. Public visibility alone does not grant permission to reuse or redistribute its code; coordinate a licence decision before outside code contributions or app redistribution.

# Walkway Guide 0.4: your field test

Physical results: **pending**. These steps are not a record of successful phone tests. Automated results belong in IMPLEMENTATION_STATUS.md, separately.

## Before going out

1. Keep the current app installed. Open `walkway-guide-0.4-debug.apk` on the phone and choose **Update**. Do not uninstall or clear data. Open **Walkway Guide**, not the separate GeoSurvey recorder.
2. Keep older exported files. Use **Export walk evidence** after updating and confirm a ZIP is created. It includes all Walkway Guide history on this phone; old visits should still be present. If an update fails, report the exact Android message instead of uninstalling.
3. Allow precise location. Allow notifications so connection warnings can appear while the screen is locked. Android may silence alerts according to phone notification settings; the on-screen connection text still works.
4. Write down phone model, Android version and app version. Begin with one short controlled walk, not a group rollout or a long trip relying on the app for safety.

## Test 1: ordinary offline walking

1. Choose a safe, visible section of the actual Covered walkway or Dirt shortcut. Keep to the physical path throughout testing. These are two separate saved paths; the app cannot route between them.
2. Turn mobile data and Wi-Fi off in phone settings. Leave phone Location on. Leave **Internet assistance** off in the app.
3. Tap **Find me** outdoors. Wait for a current filled position dot. Red ring means offline mode; it does not itself mean bad GPS. The wide grey circle is an estimate of position uncertainty. Record how long the first position takes to appear.
4. Choose the correct saved path and end A or B. Check the letter against the visible map, then tap **Guide me**. Wait for path directions. If it keeps checking or reports uncertainty, note the words and location; do not interpret a dot alone as permission to trust directions.
5. Walk normally. At an identifiable bend or endpoint, pause briefly and note whether the blue dot and purple progress diamond agree with where you physically stand. A dot several metres to the side can be a phone or recorded-path error; do not edit the source line to hide it.
6. If safe, walk back a short distance and check whether the direction warning is useful rather than frequent noise. Lock the screen for one minute, then reopen. Confirm the service notification and location return. Note any gap.
7. Tap the always-visible **Finish guidance**. Scroll to **Export walk evidence**, choose a folder and save the ZIP. Keep this file even if the walk looked wrong.

## Test 2: internet assistance and fallback

1. Return to the same starting area and enable working mobile data or Wi-Fi. Tap **Find me**, then turn **Internet assistance** on. The app should say it is checking the connection before displaying **Internet connected** and a blue ring.
2. Read the source text. “Internet connected” alone does not mean Google supplied a usable location. It may continue using GPS or report Google unavailable/not responding. Record what actually happens.
3. Repeat the same path/direction. Note startup time, visible jumps, delay after turns, times of source changes and places where the position is clearly wrong.
4. While safely stationary, turn mobile data and Wi-Fi off. The ring should turn red and text should say GPS continues. A notification should explain unreliable internet if allowed by the phone. Existing GPS reception may still be poor; the app must wait rather than invent a position.
5. Turn a working connection back on. Allow time for the connection to settle (longer after repeated toggles). The ring should become blue again and Google may resume. If it does not, record the displayed message.
6. Turn **Internet assistance off** while leaving internet connected. The ring must be red/offline mode and source must fall back to GPS, or wait for GPS. It must not silently turn assistance back on.
7. Finish and export another evidence ZIP. The export contains all visits so overlapping history is expected, not a duplicated walk in the database.

## Test 3: controlled failure and recovery

1. During a short separate visit, switch phone Location off. Directions and distance must stop being presented as current. The screen should explain how to turn Location on.
2. Turn Location back on. Wait for new consistent readings. No invented movement should bridge the gap.
3. Finish normally. In a separate run, force-stop Walkway Guide from Android app settings, reopen it, and check that the interruption is reported and a user action is needed to restart. Do not clear storage.
4. Try a larger Android font size. Confirm Find me, Guide me and Finish remain understandable and reachable. Take a screenshot of any clipping or confusing wording.

## What to send back

Send the ZIP with a short note: phone/model/Android, offline or assisted, path and direction, rough start/end times, any stops/calls/screen locks, and **where on the real path** an error occurred. A photo or landmark description is useful; you do not need GPS terminology. Example: “At the second roof support, I stood in the middle, but the dot was on the east side. Around 14:20. Internet was on; text said GPS.”

To compare Organic Maps, record the same physical path under comparable conditions and export that track too. Alternate which app is tested first and repeat. A visually neater Organic Maps line is useful comparative evidence but is not an independently surveyed reference. Exact geographic accuracy needs known control positions. Do not assume any repeat is better because its reported radius is smaller.

After one person's short test passes usability and fallback checks, repeat with the other phone models. Record differences separately. More people should not be asked to rely on directions that still give confusing or incorrect cues.

## Actual physical log

| Date/time | Phone / OS / build | Test / connection | What actually happened | Evidence file | Follow-up |
|---|---|---|---|---|---|
| Pending | Not yet tested on 0.4 | — | No physical success or accuracy result claimed | — | Complete the controlled trials above |

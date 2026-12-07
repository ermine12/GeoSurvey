# Walkway Guide 0.3: first physical check

These are instructions, not completed test results. No real-device success or geographical improvement has been measured for 0.3.

## Install without losing earlier data

1. Open `walkway-guide-0.3-debug.apk` on the phone and accept **Update**. Do not uninstall Walkway Guide or GeoSurvey. They are separate apps.
2. Open **Walkway Guide**. Confirm Covered walkway and Dirt shortcut are both present. They remain separate: approximately 3 m/roofed and 2 m/dirt/uncovered respectively, as reported by the owner.
3. Allow **precise location**, enable the phone's Location setting, and allow notifications so you can see and stop location work when the app is not open.

## Find yourself before testing directions

4. Outdoors, tap **Find me**. You do not need to be near either saved path. This starts location viewing, not directions. The app must show a current blue dot when a usable reading arrives. Indoors a reading can be delayed, broad or absent even with permission.
5. The dot is the phone's reported position. The surrounding circle is the phone's accuracy estimate, not a surveyed boundary. A hollow marker means the reading is old or otherwise uncertain. **Me** follows your position, **Route** shows the saved path, and dragging lets you look elsewhere. If you are far away, the app must not invent a route to that path.
6. Tap **Stop location**. Open **Positioning: Satellite GPS · change** below the map, choose **Google assisted** if enabled, then repeat Find me. Internet may help availability but is not required. This choice uses Google's location provider; it is not a custom combination of two separate tracks. The app never switches between these choices by itself.

## Walk a known path

7. At the real covered walkway, choose **Covered walkway** and **To end B** (or A if starting at the other end). A is the imported recording's start; B is its finish. They are not yet named campus destinations. Tap **Guide me**. You can do this while Find me is running; it keeps the same selected source.
8. Wait for guidance to identify your place on the path. The blue dot stays at the phone reading. A purple outline diamond, if shown, is only estimated progress along the saved line. Directions/distance are withheld while the estimate is uncertain. It does not prove you are inside the 2–3 m physical width or repair the imported line.
9. Walk to the selected end, following the real walkway. Note whether remaining distance generally decreases, whether the arrows point toward the chosen end, whether there are frequent pauses, and whether dot or diamond jumps. At the end, confirm the surroundings and tap **Finish guidance**. No automatic exact-arrival claim is made.
10. Repeat toward the other end. If safe, pause briefly and walk back along the same path to check the moving-away message. Do not leave the actual path to chase the dot.
11. Repeat on the separate **Dirt shortcut**. The app must use its own location and A/B endpoints. No connection to the covered walkway should appear.

## Reliability checks

12. On one short trial turn mobile data and Wi-Fi off, keeping phone Location enabled. Check that the saved path remains visible and that native GPS can deliver readings outdoors. Separately try Google assisted offline if supported. Record an absence of readings as an observation, not proof of unsupported hardware.
13. Lock the screen for one minute during guidance and reopen it. Check the notification and that fresh positions return/continue. Test notification Finish as well as the screen button. Record phone model and battery-saver settings because Android vendors differ.
14. Turn phone Location off during guidance. Directions must pause and the settings action must appear. Turn it back on and wait for fresh evidence. Deny precise permission in a separate trial; the app should explain the permission need rather than show reliable guidance.
15. In a separate trial force-stop the app, reopen it and check the interruption message. It must require an explicit restart, not fabricate the missing part. Do not uninstall or clear storage for this test.

## Send back actual observations

For each phone, send model, Android version, app version, selected positioning source, selected path/end, approximate time, online/offline condition, and screenshots or a short screen recording of the problem. Tell us what you physically did: stood at a known end, walked toward the other end, stopped, locked the screen, or were indoors. Say whether the blue dot, purple diamond, or imported path seemed wrong. This app does not yet have a portable guidance-debug export, so do not assume a screenshot contains the full acquisition history.

If the same bend or endpoint is offset repeatedly, identify the actual landmark. Multiple phones following a similar line still do not establish surveyed geographical accuracy; independent reference coordinates are needed for that. Confirmed junctions, endpoint names and physical connections can be added later from your observations. Do not infer a connection just because two recorded lines look close.

## Physical result log

**Pending for version 0.3.** Earlier user report: permission was allowed at home but Me was grey. Exact installed version, reception conditions and device logs were not verified. Version 0.3 removes the disabled-Me workflow and adds independent acquisition, but resolution of that real-device report remains to be tested.

Record each result here as: date/time; device/Android; APK version; test step; actual observation; screenshot/log reference; unresolved issue. Keep these results separate from the host automated test report.

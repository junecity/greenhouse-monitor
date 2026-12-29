# Changelog — Greenhouse Monitor

All meaningful changes must be recorded here, newest first. Each entry should include date (YYYY-MM-DD), branch/commit where known, Added/Changed/Fixed, validation performed, and limitations. Do not claim untested work is working.

## 2026-12-29 — Complimentary Live View grant repair

- Escaped the DynamoDB reserved word `plan` in EntitlementAdminFunction grant and reset operations. Log only the action and AWS error code on dependency failure. Return 409 for conditional conflicts.
- Six tests passed. Compared processed templates and deployed only EntitlementAdminFunction code to greenhouse-monitor-dev. Stack UPDATE_COMPLETE. Verified the function digest, live grant, revoke and reset with isolated records, cleanup and unchanged reviewer access. No Android changes. Camera playback and recording were not tested.

## 2026-12-29 — Greenhouse Studio 2.50.21 (142) · Optimized releases and Welcome spacing

- Updated Settings → General → What’s new with the latest three releases and a scrollable summary of the smaller app, Welcome spacing, automatic sign-in and first-time setup.
- Enabled release R8 optimization, obfuscation and resource shrinking. Preserved named alarm resources, WebRTC callbacks, worker names and Cognito exception names. Saved separate Play and direct mappings locally and verified the Play bundle embeds its mapping. Uncompressed Play DEX fell from 52,073,120 to 9,341,136 bytes.
- Applied 12 dp between all four Welcome actions. Verified spacing at 864 × 1928 and 640 × 1136 on Android 15. Checked upgrade from 141, both optimized variants launching, sign-in and signup screens, privacy dialog and pairing scanner.
- Passed 251 JVM tests. Lint reported 0 errors and 168 warnings. R8 reported an AndroidX NavType compatibility warning. Physical sensors, live authentication, camera streaming and Play billing remain untested in the optimized app. Play Console has not scored this local build.

## 2026-12-29 — Greenhouse Studio 2.50.20 (141) · Welcome spacing and first signup

- Centered the privacy and phone setup links below Sign in. Reduced the space around the links while preserving their touch targets. Other onboarding screens retain their original padding.
- Show viewer Quick start only after signup or email confirmation creates the cloud account. Regular sign-in and restored accounts skip setup even on another phone. Server pairing is unchanged.
- Passed 251 release unit tests including simulated new and existing accounts. Live account routing remains unverified. Verified an in-place upgrade from build 140 and inspected the Welcome screen on an Android 15 emulator at 864 × 1928 and 640 × 1136. Physical phone appearance remains unverified.

## 2026-12-29 — Greenhouse Studio 2.50.19 (140) · Sign in after verification

- New accounts and returning users with pending verification can verify and sign in together. Credentials stay in memory during the code step and clear on leaving it. Registration requires a successful sign-in. A failed code can be retried.
- Passed 249 release unit tests and release lint. Verified both signed artifacts and an Android 15 emulator upgrade from 139 to 140. Live end-to-end signup with a real email code remains untested.

## 2026-12-28 — Greenhouse Studio 2.50.18 (139) · Email verification

- Fixed sign-in for unconfirmed accounts. Users can now enter a confirmation code or request a replacement from the verification screen. Includes the 2.50.17 account privacy and deletion links.
- Passed 247 release unit tests and lint with no errors. Reproduced the old sign-in failure on an Android 15 emulator, then verified the verification screen and resend request after upgrading. The direct ARM APK also upgraded from 2.50.15 and launched.
- Final confirmation with a user-entered code and physical phone sign-in remain unverified. No backend change is required.

## 2026-12-28 — Greenhouse Studio 2.50.16 (137) · Account and privacy

- Added native Android and AWS self-service account deletion, cloud clip selection, sign-in review, status receipts, scheduled cleanup and an isolated deployment gate. Support contact andre@junecity.studio.
- Local SAM, backend, Android, upgrade and browser fixture checks passed. See docs/ACCOUNT_DELETION.md for live checks, release blockers and restoration constraints. Pending deployment.

## 2026-12-23 — Greenhouse Studio 2.50.15 (136) · Sensor status text

- Reconstructed the compact 11 sp status line and regression fixture from the recorded release edits after the transient worktree expired. The signed 2.50.15 APK remains the reference for upgrade verification.

## 2026-12-23 — Greenhouse Studio 2.50.14 (135) · Connected sensors

- Settings → Devices → Sensors shows added sensors in a separate card below the setup options. Scroll the card independently to reach more sensors. Sensor placement and editing remain on each row.
- Verified independent scrolling with 24 sensors while the setup buttons stayed in place. Three Android 15 instrumentation cases and all 245 JVM tests passed. Lint reported zero errors. The signed APK upgraded from 2.50.13.

## 2026-12-23 — Greenhouse Studio 2.50.13 (134) · Shelly Wi-Fi Dashboard

- When the selected greenhouse has no live contributors, the Dashboard displays its latest Shelly H&T Wi-Fi reading for up to 125 minutes. The gauge shows the reading's age, and the tiles identify the values as last readings. Live contributors take priority.
- Verified the Dashboard fallback, live-reading priority, expiry and the 6-hour and 24-hour History views with simulated readings on Android 15. Both instrumentation cases and all 245 JVM tests passed. Lint reported zero errors, and the signed APK upgraded from 2.50.12.

## 2026-12-23 — Greenhouse Studio 2.50.12 (133) · Shelly Wi-Fi History

- History draws a solid line between Shelly H&T Wi-Fi reports up to 125 minutes apart. Longer gaps stay open with hollow markers on both edges. Daily charts and other sensors keep their existing chart behavior.
- Verified both History views on Android 15 with simulated Shelly reports and a 140-minute gap. Two instrumentation cases and 245 JVM tests passed. Lint reported zero errors. The signed APK upgraded from 2.50.11.

## 2026-12-22 — Greenhouse Studio 2.50.11 (132) · Shelly Wi-Fi password visibility

- The Wi-Fi password starts masked. The field’s Show and Hide actions let users check the password without changing it. Use the password keyboard in both states. Mask the field again when changing networks or leaving the setup step.
- Verified masked → visible → masked on Android 15 and confirmed that the same password reached the simulated sensor configuration. The signed APK installed over 2.50.10. All 243 JVM tests passed and lint reported zero errors. Published the signed APK to the existing Google Drive file and the shop. The public product shows Android app version 2.50.11 as the sole file in bundle v12.

## 2026-12-22 — Greenhouse Studio 2.50.10 (131) · Shelly Wi-Fi network picker

- Choose Wi-Fi network lists nearby 2.4 GHz networks in Shelly sensor setup. Enter the password after choosing the greenhouse network. Manually enter a hidden network or skip the Android permission needed for scanning.
- Verified selecting an access point from Android’s scan results on Android 10 and 15. Android 15 also passed the onboarding, manual entry, automatic first-reading and tutorial playback checks. The signed build installed over 2.50.9. All 243 JVM tests passed, and lint reported no errors. Physical Shelly verification remains pending. Published the signed APK to the existing Drive file only. Drive confirmed 69,159,902 bytes. The shop continues to offer 2.50.9.

## 2026-12-22 — Greenhouse Studio 2.50.9 (130) · Guided Shelly Wi-Fi setup preview

- Settings → Devices → Add Shelly Wi-Fi sensor keeps setup in Greenhouse Studio. Enter the greenhouse Wi-Fi details, wake the sensor, and approve Android’s connection prompt. The app sends the settings locally, releases the temporary connection, and checks for the first reading.
- If the connection fails, retry or choose manual setup. The manual tutorial remains available with its existing narrated walkthrough.
- The signed preview installed over 2.50.8. Verified the Android approval dialog and cancellation on Android 10 and 15. The sensor configuration and first-reading checks used a simulated response, including a transient loss of cloud connectivity. The separate fixture confirmed entry from Devices on standalone and paired viewers. All 243 JVM tests passed, lint found zero errors, and the tutorial playback suite passed on both Android versions. No physical H&T Gen3 or customer phone was used. The signed preview was published to the shop as the sole APK in bundle v11 and to the existing Drive link. The shop lists Android app version 2.50.9, and Drive confirmed 70,931,364 bytes.

## 2026-12-22 — Greenhouse Studio 2.50.8 (129) · Shelly Wi-Fi narration

- Rebuilt the 55-second Shelly H&T Gen3 lesson from the Devices setup flow, using the established voice from the zone, fan and power-plug tutorials. Show the temporary Shelly network, reconnect the phone to its usual network, then check the sensor’s first reading.
- Verified the exported narration and timing with a transcript of the final audio and app captures. The signed APK contains the reviewed MP4 byte for byte. It upgraded from 2.50.7 on an Android 15 emulator. Four onboarding and playback tests, including every bundled tutorial, and all 243 JVM tests passed. Lint reported zero errors. The setup screens used a simulated sensor.
- The shop lists Android app version 2.50.8 as the only file in bundle v10. The existing Google Drive file was updated in place and confirmed at 69,127,030 bytes.

## 2026-12-22 — Greenhouse Studio 2.50.7 (128) · Continuous tutorial list

- The dashboard lists lessons directly below each section heading, starting with Installation. Section counts come from the actual lesson lists. Fine dividers, aligned durations, and a spoken heading with the count distinguish groups. Playing a video preserves the position in the list.
- Installed over 2.50.6 and verified playback of every bundled lesson in a constrained landscape card on Android 15. The 243 JVM tests passed and Android lint completed without errors.
- Published the signed 2.50.7 APK to the existing Drive file and the shop. The public product lists one file in bundle v9 and Android app version 2.50.7. Drive confirmed 68,999,610 bytes. The Shelly Wi-Fi lesson uses its previous narration.

## 2026-12-22 — Greenhouse Studio 2.50.6 (127) · Dashboard tutorial sections

- The Tutorials card organizes 21 videos into five sections. Open a section, play a lesson, and return to the same list. The first section includes the Android installation walkthrough previously published with the project.
- The signed APK installed over 2.50.5 on an Android 15 emulator. All 243 JVM tests passed, lint reported zero errors, and three onboarding/tutorial cases passed, including playback of every lesson from a landscape card measuring 354 × 154 dp. Physical handset rendering and speaker playback were not verified. The attempted new Shelly Wi-Fi narration was blocked by the audio service. The released lesson uses its existing audio.
- The shop shows one APK in bundle v8. The existing Drive file was updated in place.

## 2026-12-22 — Greenhouse Studio 2.50.5 (126) · Shelly H&T Gen3 Wi-Fi preview

- Settings → Devices → Add Shelly Wi-Fi sensor pairs a Gen3 H&T with the selected greenhouse. Standalone and paired viewers can add a sensor beside the existing Bluetooth and Govee sensors. Android configures the unit locally, disables Shelly Cloud, and provisions direct reporting to Greenhouse Studio with a per-sensor credential.
- The in-app Tutorials library includes a 47-second narrated Shelly H&T Wi-Fi setup lesson.
- Temperature and humidity appear in Dashboard and History. Fresh readings can contribute to the greenhouse average. Devices shows the age of older readings and lets customers rename, assign a zone, or remove the sensor. Cloud reading history rolls off after seven days. Existing local/paired alert and widget code does not consume the new stream.
- The isolated release build passed 243 JVM tests, 174 backend tests and lint. Verified matching signing certificate, both ARM ABIs, upgrade from 2.50.4, and playback of the bundled tutorials on Android 15. Earlier preview setup tests used simulated sensor and backend data. The dedicated development backend reached UPDATE_COMPLETE after a processed template comparison. A live temporary account enrolled a simulated Shelly, reported over TLS, read current values and History, and revoked the sensor. The fixture records were removed and absence verified. The shop and stable Drive file now serve the signed 2.50.5 APK. The shop object was downloaded and matched byte for byte. Physical Shelly setup and reporting cadence remain unverified.

## 2026-12-06 — Greenhouse Studio 2.50.4 (125) · Earlier cooling and warming warnings

- A sustained rise or fall across most reporting sensors can warn before an individual reaches its configured limit. The detector uses matching outdoor conditions and prior days when available and is more sensitive close to a limit. The warning names the greenhouse, shows contributing readings and offers an estimated time to the limit where supported.

- Passed 240 JVM tests, Android lint and eight Android alert instrumentation tests. The emulator posted quiet collector and paired-viewer warnings for both directions using simulated observations. Verified in-place installation over the signed 2.50.3 shop APK. Real sensor delivery and the exact furnace incident were not replayed.

## 2026-12-01 — Greenhouse Studio 2.50.3 (124) · Android action colors and cloud backup controls

- Use the shared amber theme for app actions, dialog buttons and widget setup. Sensor labels and the twilight legend use colors outside the purple range.
- Cloud backup presents a filled, full-width primary action for both first-time opt-in and manual saves. The screen identifies checks, saves and restores in progress.
- Passed 235 JVM tests and five Android emulator tests, including rendered-color checks on backup, logout and greenhouse selection, and a simulated cloud restore. Verified an in-place upgrade from the signed 2.50.2 shop installer. Physical handset testing remains outstanding.

## 2026-11-30 — Live customer recovery status and final Android 2.50.2

- Customers → Cloud backups now labels actual recovery separately from the existing server snapshot. No backup contents are returned to admins.
- The final signed 2.50.2 APK carries successful restore status from Quick Start into Settings. It passed 234 JVM tests and fresh-phone restore instrumentation. Hash: `8c66f09e822d4b5149f1dd6abf6236aa3831f52069c32dd6248ad824286ce5fc`.

## 2026-11-30 — Live recovery API and signed Greenhouse Studio 2.50.2 (123)

- Enabled the recovery service on the existing stack. Live paired-server fixture saved and restored setup and readings; anonymous access is denied. No customer records changed. Existing monitoring snapshots are unchanged.
- Built and signed a standalone 2.50.2 APK from the 2.50.1 release source with this recovery patch. Verified 234 JVM tests, the existing signer and in-place Android 15 upgrade, and a fresh-phone restore with simulated cloud responses. AWS and the APK are independently verified; a real standalone offline/reconnect and credential recovery remain unverified or not included. Website and Drive publication are tracked separately.

## 2026-11-30 — Android cloud recovery and customer status

- Added cloud save and restore for phone-only and paired-server greenhouses, network-constrained periodic sync, saved/waiting status, and a Quick Start restore entry. Cloud readings use a rolling seven days; local history is unchanged. The admin distinguishes cloud recovery from monitoring snapshots without exposing contents.
- Validated Android debug and test APK assembly, 224 JVM tests, lint, 170 backend tests, 17 admin tests and the admin build. Govee keys are not uploaded. Device and live publishing acceptance are tracked separately from these local builds.

## 2026-11-30 — Seven-day recovery API (local, off by default)

- Added a private account/house-scoped save, restore and status contract. Setup is separate from sparse expiring history; duplicate writes and stale/revoked collectors cannot silently replace a saved copy. No Govee secrets are accepted in this path.
- 169 backend tests passed, including mocked DynamoDB transaction/role checks, restore, stale write denial and observation expiry. Android integration and deployment remain pending. No live backup was created or changed.

## 2026-11-30 — Cloud backups indicator deployed to Greenhouse Admin

- Customers → customer profile → Cloud backups is live. Existing server backup times come from owned snapshot metadata; phone-only or missing backups are explicitly labeled, and shared servers are distinguished. No setup records, readings, or credentials are returned.
- Reviewed the deployed Lambda-code-only change and verified the CloudFront release and anonymous denial. This release does not start the planned seven-day cloud recovery or Govee key backup.

## 2026-11-30 — Customer backup status (local)

- Added a Cloud backups section to each admin customer profile. Paired server status comes from the persisted snapshot timestamp, not device connectivity. Phone-only greenhouse records show no cloud backup yet. Administrators do not receive backup contents or credentials.
- Added the tested seven-day sampled-history codec only; no new upload or restore API, Android offline status, key backup, or cloud resources. Verified 165 backend tests, 17 portal tests, portal lint and the static build. AWS deployment was blocked by the current root-based session and was not attempted with elevated permissions.

## 2026-11-30 — Greenhouse Studio 2.50.1 (122) · Signed Quick Start test APK

- Prepared the compact Quick Start and Shelly scan feedback update as a standalone signed Android APK on top of 2.50.0. The public APK, Android update catalog, and backend are unchanged. APK SHA-256: `9468422065bf6b289cbeaf28ca7a5a1f87fad5448d5bc971e4558316df7015bc`.
- Testing: 232 JVM tests, lint, building the configured ARM APK, matching signer and SDK/package/ABI checks, in-place installation over 2.50.0, and seven focused Android 15 emulator tests passed, including 320/360 dp layouts, simulated Shelly discovery, Settings add, and existing plant presets. No physical sensors or handset were tested.
- Recorded the requested lightweight, local-first cloud recovery design, including a rolling week and connection/key handling. It is not part of this APK and was not deployed.

## 2026-11-30 — Compact Quick Start and Shelly scan feedback

- Added a single optional **Add sensors** control in Sensors and energy. Choose **Scan for Shelly** or **Connect Govee**. The existing Shelly scanner now shows in-progress feedback and how to wake the sensor for discovery. Quick Start saves selected sensors with the active greenhouse only on Finish; Skip leaves staged choices unsaved.
- Fixed uneven fuel controls and crowded Finish/Skip actions. The main page fits 320 dp and 360 dp emulator widths without scrolling; shorter windows and larger accessibility text can still reach every control. Existing Settings discovery and manual setup remain available.
- Testing: the isolated change passed 222 JVM tests, lint, Android build and four targeted Android 15 emulator runs. Included the missing Bluetooth icon the nearby plug picker already referenced. Bluetooth discovery used simulated advertisements. No physical-radio test, Android release publication or backend change.

## 2026-11-30 — Customer signup matches Android 2.50.0

- Fixed the live customer identity policy on `greenhouse-monitor-dev` to require at least 10 characters, with no required uppercase letters, lowercase letters, numbers or symbols. The same users, email verification, MFA, account recovery, protections and application release remain in place. The administrator policy was not changed.
- Verification: the restricted CloudFormation service role applied a change set containing only five in-place password-policy properties and reached UPDATE_COMPLETE. Live readback confirmed the new rule and preserved controls. Seven Android onboarding checks passed. A physical-phone signup and delivery to a customer inbox were not tested.
- Updated the existing Drive download to the same signed standalone 2.50.0 APK already on the website; no new build or reinstall is needed for this server-only change.

## 2026-11-28 — Greenhouse Studio 2.49.14 (120) · Electricity history and Shelly display light

- Added Electricity to History with slim selectable daily kWh bars, 7- and 30-day views, and estimated cost when a rate is available. Long cross-date meter gaps appear once with both dates and use a distinct color. Old undated totals remain outside the chart.
- Standalone phones and greenhouse servers save dated gaps alongside existing totals. Paired viewers read the authorized greenhouse snapshot. The display sensor decoder accepts the legacy light object alongside the modern format introduced by Shelly display firmware 1.2.20. https://shelly-api-docs.shelly.cloud/docs-ble/changelog_mg27/
- Passed 230 JVM tests, six Android 15 instrumentation checks and lint with zero errors after correcting a chart spacing reference and locale handling. Verified in-place APK installation and the matching signer. Tests used simulated measurements and snapshot transfer. Physical Shelly firmware and live off-site delivery remain unverified. The signed test APK is in build-out/2.49.14-electricity/.

## 2026-11-28 — Greenhouse Studio 2.49.13 (119) · Power plug setup

- Settings and Energy open the same content-sized dark power panel. Nearby plugs have a selectable row with the device name and Bluetooth address. The monitor button uses the dashboard amber and the device password opens on demand.
- Passed 228 JVM tests and portrait and landscape setup checks on Android 15 with simulated discovery. The UI tests cover selection, the enabled button color, password entry visibility and Back. Lint reported zero errors. Verified the test APK uses the 2.49.12 signer. Physical plug pairing was not exercised in this UI change.

## 2026-11-28 — Greenhouse Studio 2.49.12 (118) · Bluetooth power plug

- New Shelly Plug US Gen4 connections use Bluetooth from the standalone phone or greenhouse server. Settings → Devices → Shelly power plug and Energy → Power plug share the setup. Android requests Bluetooth access. The app verifies the model, supports a configured device password and uses the plug’s bonding flow on firmware 2 or later.
- Power reads, switch commands, timers and schedules use the selected transport. Existing local Wi-Fi links can reconnect over Bluetooth. The meter’s periodic job can run without an internet connection. A paired viewer receives the collecting server’s readings through the existing snapshot path.
- Updated the in-app plug tutorial with Bluetooth setup footage and narration. Passed 228 JVM tests, Android lint with zero errors, an Android 15 GATT radio test with Wi-Fi and mobile data disabled, server snapshot isolation and video-library playback. Fixed a Bumble fixture import before the radio test. Verified the signed development APK installs over 2.49.11. The radio test exercised a simulated plug and local snapshot transfer. Physical plug firmware, Android bonding prompts and an off-site customer connection still need hardware verification.

## 2026-11-28 — Greenhouse Studio 2.49.11 (117) · Phone logout

- Added **Settings → General → Log out** for standalone, viewer and server phones. The confirmation explains the effect on local alerts or greenhouse monitoring. Completion clears the phone’s active credentials, notifications and enrollment, and shows the account welcome screen.
- An explicit logout survives reopening. A verified returning viewer can resume the last greenhouse and its local setup. A different customer gets a separate client registration. Pairing a signed-out phone to a different server greenhouse clears the prior greenhouse’s shared sensor settings and readings before applying its backup.
- Passed 225 JVM tests and five Android instrumentation cases each on Android 10 and 15, including cancellation, server and viewer logout, reopening and account isolation checks. Initial Android 10 runs on a secondary emulator profile failed to display the Compose hierarchy. The tests passed on a clean primary emulator profile. Android lint reported zero errors. Verified the development-configured APK signer, installation over 2.49.10 and the welcome screen on Android 15. A physical handset and a real customer sign-in after logout have not been tested.

## 2026-11-12 — Delete greenhouse floor plans from General settings (2.10.3)
- Added a Delete action per greenhouse, named confirmation, cancellation and protection for the last plan. Deleting the displayed plan selects a remaining one. Affected sensors can be reassigned in Devices and retain their recorded history. Generated floor-plan names skip names already in use.
- Made explicit and cached assignments consistent across collection, preferences, local sensor storage and backup restoration. No database migration or backend deployment.
- A first compile flagged a missing history import, which was restored. Final configured ARM build passed 103 JVM tests, Android lint (0 errors, 40 warnings, 1 hint), signature verification and emulator upgrade-install. One targeted API 35 instrumentation test exercised the actual Settings action, cancel, confirm, fallback house, last-house protection, retained sensor/history and local server snapshot round-trip. No physical device or live cloud deletion test.
- Plain 83,208,450-byte APK in build-out and the existing Drive download. Verified Drive metadata. SHA-256 `247ffd2c8745e427470ff478fa3fd123b136754824245195ae08e8b4e062b5dd`.

## 2026-11-12 — Sensor recovery and full-width server dashboard (2.10.2)
- Both collectors isolate individual H5179 read failures, retain measurement timestamps and honor saved greenhouse assignments. Foreground entry triggers collection on the server. The viewer retries a missing server backup. Persisted reassignment and first available readings can reach the next heartbeat without waiting for the longer backup interval. Oversized backups retry with recent history, preserving local records.
- Dashboard distinguishes registered, live, and stale sensors. An empty server dashboard opens sensor management, including explicit assignment to the selected house. SpatialInterpolator supports readings before map placement. MainActivity restores immersive mode after rotation or focus changes. Compact weather cards allow long text to wrap.
- Android tests: 100 JVM tests passed. Lint reported 0 errors, 40 warnings and 1 hint. API 35 ARM suite passed 14 cases with one opt-in live AWS skip. After the weather adjustment, all three targeted layout and sensor cases passed, including both landscape rotations. Android 10 ARM tests passed both server and viewer cases at 2270 × 1080 with three-button navigation. Screenshots under build-out/2.10.2-qa. Backend tests passed 74/74 with the project Python environment.
- Initial validation encountered a screenshot masked by the Android 10 first-use immersive tutorial, an unreliable pre-API-30 navigation inset assertion and a notification-delivery test race. Rechecked with the tutorial acknowledged, effective legacy flags, full content dimensions, screenshot inspection and a bounded wait for notification delivery. Physical Moto and live Govee/cloud delivery remain unverified.
- Signed dual-ARM APK upgrade-installed and replaced on Drive. Verified file name, MIME and 83,136,678 bytes. SHA-256 `a3ce252e40dbbd10297d6fe1113573751d2ef7da0f68314e651c435b5c03e514`. No backend deployment or migration.

## 2026-11-12 — Restore full-width dashboard card positions (2.10.1)
- Restored the original Outdoor, VPD, gauge, camera, sensor and navigation grid positions. The cutout shapes only the intersecting component, with space for the complete temperature label and value. Other monitoring screens retain their existing inset handling.
- Updated DashboardCutout.kt, DashboardScreen.kt, StandaloneEditorTest.kt and release metadata. JVM suite: 98 passed. Android lint: 0 errors, 40 warnings and one hint. The first build attempt caught an incidental dependency-version edit; the final APK uses the original dependency versions.
- API 35 ARM emulator: centered-notch and corner-hole instrumentation both passed in landscape and reverse landscape. The centered-notch test verified identical coordinates for the unaffected landmarks and the original left edge of the navigation bar. Screenshots are in build-out/2.10.1-qa. Physical Galaxy/Pixel validation remains open.
- The signed dual-ARM APK upgrade-installed as version 31. Existing Drive file replaced and verified by name, MIME and byte count (83,106,146). Local SHA-256: `e7baa357a14f3964763e15de86f0cf7e446351e2fb99383275db6abcddb89873`.

## 2026-11-12 — Camera cutout, launcher artwork and overnight zone tools (2.10.0)
- The landscape dashboard follows the physical lens position with a charcoal curve edged in amber. The adjoining reading tile wraps around it. Insets protect readings and controls when rotated. Updated the adaptive and legacy launcher resources.
- Zones offers current and overnight temperature/humidity comparisons and an overnight map slider. History summarizes the coldest measured sensor and estimated minutes below the configured threshold, with observed and missing minutes per sensor. Overnight uses device-local time and supports DST.
- Temperature notification taps open incident details after the existing authentication gate. Sensor-scoped alerts show the current mapped spot and incident-hour trend. Eligible viewers can start the existing 15-second live view. Cloud alerts without a sensor ID remain greenhouse-wide.
- Local SQLite reads include the available night as well as the existing chart window. Remote playback still depends on available snapshot history and the currently saved sensor map.
- Verified 98 JVM tests, Android lint (0 errors, 40 warnings and one hint), 74 backend tests and 14 portal tests. Twelve distinct Android instrumentation cases passed across the suite and the launcher-mask check. The opt-in live AWS camera case was skipped. Centered-notch and corner-hole overlays on API 35 both passed the reading-bounds check in landscape and reverse landscape. Emulated 69°F screenshots and the rendered launcher are under build-out/2.10.0-qa. No physical phone validation of this release.
- Verified install-in-place with the existing signer, both ARM ABIs, and version 30. The plain 83,067,626-byte APK is under build-out and replaced the stable Google Drive file. Local SHA-256 is `57398d31f017b79a303cde16fea182fee6d5f965f3abc8b8a5a1283b3efc0043`. Drive name, MIME and size were read back.

## 2026-11-12 — Drag greenhouse corners and save the measured footprint (2.9.1)
- Drag a corner or pull a midpoint to add one. Toggle grid snapping, watch the square footage and dimensions update, and save the footprint to Zones. The heat map clips its colors and grid along the saved walls.
- Verified 94 JVM tests, lint, ARM upgrade installation, and a portrait Settings → save → reopen → landscape Zones touchscreen test on Android API 35. A 128 sq ft rectangle became a 96 sq ft snapped polygon and then an 83.15 sq ft free-positioned polygon. Both screenshots show the same final footprint. No physical-device validation.
- Updated the plain APK in build-out and the existing Drive download. Camera, backend, and account services required no release changes.

## 2026-11-11 — Admin portal publication and live camera verification
- Published the 2.9.0 customer management redesign to the existing admin portal. The CloudFront invalidation completed, 30 live routes and assets matched the export, Chrome rendered sign-in, and the protected customer directory API required authentication.
- Two live Android emulator media tests passed using normal ICE and forced TURN. Both tested successive viewing sessions on the same signaling channel. No physical phone or carrier-network validation in this pass.

## 2026-11-10 — Single-phone monitoring, drawn floor plans, simpler device management (2.9.0)
- Add Govee H5179 sensors on an authenticated phone without pairing a server. Standalone storage and provider credentials are independent of paired-server data. Returning to paired mode restores server sync and on-demand video.
- Draw and resize a greenhouse, including triangles and concave outlines. Straighten near-square corners, calculate area and drag sensors into the footprint. Placement by name and tap is also supported. Preserve existing T and rectangle geometry.
- Reduce Settings categories and repeated actions. Admin Customers opens a focused mobile profile, shows named greenhouses, and keeps technical IDs, account recovery, and optional camera policy fields in details.
- Tests passed: 92 Android JVM, seven emulator cases (one additional opt-in live AWS case skipped), 74 backend, 14 portal. Android lint, configured ARM assembly, upgrade-install/signature, portal lint/configured build and mobile/desktop overflow checks passed. Initial gesture test caught scroll interception, fixed and rerun. Physical Govee hardware and carrier streaming were not tested.
- Signed plain APK uploaded in place to Drive. Portal publication awaits renewed AWS credentials; the existing deployed portal has not been updated.

## 2026-11-10 — Reopen a paired camera client (2.8.4)
- Preserve the selected greenhouse across account-device validation. Recover saved literal-null greenhouse IDs using the customer's eligible servers. Sensor sync and camera startup share the restored selection.
- Tag signaling media with the viewing session. Ignore stale offers, answers and ICE from earlier views. Release the viewer lock before the old session DELETE and check for superseded server leases during viewing.
- Confirmed Android's null conversion. An Android negative control without session filtering reproduced loss of the reopened stream. With the fix, both launches decoded frames using real WebRTC and simulated API/signaling, despite an outstanding DELETE and injected stale answer. Timer and preview regressions passed. Android JVM 89/89, lint, install, APK signature, backend 74/74 and portal 14/14 passed.
- Refreshed the signed build-out and existing Drive APK. Physical Wi-Fi and cellular relaunch remain unverified. Live AWS verification needs renewed CLI authentication.

## 2026-11-10 — Client reopen, shared server preview and timed Live View (2.8.3)
- Client refreshes the authorized server snapshot immediately on foreground entry, retries transient errors, then returns to the greenhouse interval. Server validation retains credentials on recoverable failures.
- Tap Live View on Dashboard or Cameras to start. Each request allows 15 seconds from the first decoded frame. Stop, leaving the feed or pausing the app closes the viewer. Continue requests another session. Camera service bounds connection setup and abandoned capture, and the local preview receives the same WebRTC capture while streaming.
- Tested 86 Android JVM cases, lint, configured ARM build, signing and emulator installation. API 35 instrumented tests passed for consecutive local WebRTC streams with preview/decoded frames and for timed controls, background and reopen. The opt-in live AWS test was skipped with the CLI login expired. Physical Galaxy/Pixel reopen, real sensor latency and cellular viewing require verification.
- Updated the existing plain APK on Drive and checked filename, MIME type and size against build-out. No database migration or backend deployment.

## 2026-11-10 — Live AWS signaling repair and deployed administration (2.8.2)
- Reproduced empty Kinesis text frames triggering Android signaling disconnects. Ignore empty frames without weakening malformed-SDP validation; process service control messages without parsing nonexistent media payloads; redact parser exception payloads from logs.
- Restart credential-bound camera, heartbeat, and alert workers after re-pairing changes enrollment, waiting for prior camera cleanup. Added a regression for credential rotation without duplicate workers.
- Added an opt-in disposable AWS/Android media test and relay-only test configuration. The stricter test first failed with repeated `invalid_signaling_message`; it passed after the repair. Both normal ICE and forced AWS TURN delivered decoded emulated-front-camera frames with no disconnect events. Local loopback media also passed. This is not a physical two-phone or carrier-handoff test.
- Renewed deployment access, deployed the session-supersession backend and safe denial diagnostics, and published the modern administrator site with actual deployed configuration. CloudFront invalidation completed; both existing development stacks reached UPDATE_COMPLETE. Administrator version marker is 2.8.2. No unrelated infrastructure or customer data was changed.
- Validation passed: 82 Android JVM tests, Android lint/configured ARM assembly, 74 backend tests, 14 portal tests and lint/live-configured build, CloudFormation lint, stable-signature/package checks, and install over the previous emulator APK. Pre-existing nonfatal D8 metadata warnings remain.
- Delivered plain APK `Greenhouse Monitor 2.8.2.apk` (81,513,583 bytes) to the stable Drive file and verified metadata. SHA-256: `bf6f0b7495273c69c9d2ea781c9e60e4b727700867d3b9b6c7cf7435b5f1aa17`.
- Remaining: install on both physical phones, verify current server authorization/heartbeat, same-Wi-Fi video, cellular/TURN video, handoff, and background lifecycle. Live rejected device credentials and stale server heartbeat were observed; the deployed code and emulator results do not prove the physical server recovered.

## 2026-11-10 — Late-server video recovery and simplified administration (2.8.1)
- Added periodic Viewer offer retransmission with gathered candidates until the Server answers, and blocked disposed CameraX callbacks from reopening local capture during remote handoff.
- Strengthened the Android media test: Server joins 5.5 seconds late and Viewer must decode three nonempty frames. Passed on API 35 ARM emulator; this does not validate AWS signaling or physical-phone networks.
- Simplified administration with a mobile top menu, customer cards, focused overview metrics, expandable account/security/diagnostic details, and clear Enable free access / Disable access controls using the existing authenticated backend.
- Validation: Android unit tests, lint, configured ARM assembly, 74 backend tests, 14 portal tests, ESLint, TypeScript/static build, signature/package checks, and diff checks passed. Rendered synthetic customer layout in Chrome at 390px and confirmed no horizontal overflow. Existing nonfatal D8 metadata warnings remain.
- Delivered the plain signed 2.8.1/code-24 APK to the existing Drive file and verified 81,497,199 bytes. SHA-256: `448f96025b259d11006205d2e19fe332637824d3427c6c3e981bc4d02042ff84`.
- Blocker: AWS credentials remain expired. The prior backend fix and new portal are not live; owner sign-in, deployment, live Kinesis diagnosis, and physical LAN/cellular tests remain outstanding. No claim of restored customer streaming is made.

## 2026-11-09 — Stream-session supersession and automatic Server camera (Android 2.8.0)

### Fixed
- A new Viewer request now ends older abandoned stream sessions for the same greenhouse before it is published. The greenhouse Server validates pending-session records, chooses the newest request by creation time, and removes stale queue pointers instead of answering an unrelated UUID while the current Client reconnects forever.
- The paired backend device role is now authoritative for starting the greenhouse heartbeat and on-demand camera services. A greenhouse Server no longer depends on a separate local Camera Mode preference after QR pairing.
- The Server checks its renewable authorization lease every ten seconds, so a superseded or revoked session releases the camera promptly. WebRTC now uses the AWS sample's bundle, ECDSA, RTCP-mux, and TCP-candidate policies and emits sanitized signaling/ICE diagnostics.

### Validation
- Passed 79 Android JVM tests, Android lint, debug assembly, and a new Android instrumentation test on the API 35 ARM emulator that opened the emulated front camera, connected Master and Viewer peers, and delivered a remote `VideoTrack`.
- Passed all 74 backend tests, including new regressions for superseding an abandoned session and selecting the newest pending session. CloudFormation lint, account-aware SAM validation, and SAM build passed.
- GitHub Actions run `42751121672` passed both the full verification and configured ARM APK jobs for implementation commit `60eb363`.
- Built and verified `build-out/Greenhouse Monitor 2.8.0.apk` as an API 29+ ARM32/ARM64 v2-signed APK (81,497,199 bytes; SHA-256 `20b695e8b41886187f7c40d7f231c91a217507ba290afb68768835620d9ec819`; certificate SHA-256 `b94e4b6a71111e3e0f79c53d2a027baeabcfe148444f752ade85e71afa0f92eb`). Drive file `19NBhnl5JRIscX6MaR5q7nFPM_a2plNXR` was replaced in place with the plain APK, and metadata readback matched the filename, Android-package MIME type, and byte size.

### Remaining deployment and physical validation
- The development backend update and cloud-configured APK are pending a renewed owner AWS session. The saved IAM credentials were rejected; the AWS root-user password must be entered by the owner in the open sign-in tab.
- Real Galaxy front-camera frames, same-Wi-Fi direct ICE, cellular/TURN relay, and Wi-Fi/cellular handoff remain physical two-phone tests and are not claimed by the emulator test.

## 2026-11-09 — WebRTC media negotiation repair (Android 2.7.9)

### Fixed
- Corrected Kinesis single-master signaling so Viewer offers and ICE messages omit `recipientClientId`; the previous empty string was invalid for the Viewer role and could prevent signaling from reaching the greenhouse Server.
- Added the required receive-only video transceiver before the Viewer creates its offer. The offer now contains the video media section that the Server needs to return its front-camera track.
- Buffered remote trickle-ICE candidates until remote SDP is applied instead of passing early candidates to libwebrtc before a usable transport exists.
- Kept the greenhouse camera service registered as a camera foreground service from its visible app startup, allowing an authorized on-demand session to open the camera later under modern Android background restrictions. The camera hardware remains closed while no one is watching.
- Added a 30-second connection-attempt timeout, bounded reconnect behavior, signaling-status decoding, and sanitized Server log diagnostics instead of allowing a failed attempt to wait indefinitely.

### Validation
- Passed 79 Android JVM tests, including new regressions for Viewer recipient omission, receive-only video negotiation, status responses, and early ICE buffering; Android lint and debug assembly also passed.
- Passed all 72 backend tests. Installed and cold-launched the cloud-configured universal build on the Android emulator with no app fatal exception.
- Built Android 2.7.9/code 22 as an API 29+ ARM32/ARM64 v2-signed APK: 81,497,199 bytes, SHA-256 `fb9f4fec1591a9419f25c5a871f39b16d7e44e133206e2f092e51d67d551a3e7`, certificate SHA-256 `b94e4b6a71111e3e0f79c53d2a027baeabcfe148444f752ade85e71afa0f92eb`.
- Implementation commit `6dc3075` is pushed; GitHub Actions run `42745606532` passed the full verification and configured ARM APK jobs. Replaced Drive file `19NBhnl5JRIscX6MaR5q7nFPM_a2plNXR` in place and verified the 2.7.9 filename, Android-package MIME type, and 81,497,199-byte remote size.

### Remaining physical validation
- The corrected APK must be installed on both the greenhouse Server and Client phones. Actual Galaxy front-camera frames, same-Wi-Fi direct ICE, cellular/TURN relay, and Wi-Fi/cellular handoff cannot be claimed until the two physical phones run this build.

## 2026-11-09 — Portrait Settings hamburger and unclipped controls (Android 2.7.8)

### Changed
- Replaced the portrait Settings category strip with a fixed top hamburger bar and an eight-item menu. The selected section remains identified in the bar, and every category is reachable without horizontal scrolling.
- Narrow Settings cards now wrap general row content instead of hiding it beyond a horizontal viewport. Active Greenhouse and Greenhouse Layout use vertically stacked, full-width actions; Outdoor Weather uses a full-width ZIP field plus equal-width Save ZIP and Refresh actions.
- Bumped Android to 2.7.8/code 21 and updated the administrator current-version marker.

### Validation
- Passed all 75 Android JVM tests with zero failures/errors/skips, Android lint, configured ARM32/ARM64 assembly, APK package/version inspection, v2 signature verification, and `git diff --check`.
- Installed the development build on the 1080 × 2270 Android emulator. Verified the portrait hamburger and all eight menu entries, switched to Connectivity through the menu, scrolled General Settings, and confirmed UI bounds for Edit Layout, the four interval actions, Save ZIP, and Refresh remain inside the visible content area. Screenshots are under `deliverables/settings-hamburger-v2.7.8/` and are not committed.
- Configured ARM APK: 81,480,815 bytes; SHA-256 `aff53ee7ac9b803f2c826150c7c46010177a46fe9e10bc53cb926024245132a6`; signing certificate SHA-256 `b94e4b6a71111e3e0f79c53d2a027baeabcfe148444f752ade85e71afa0f92eb`.
- Implementation commit `994c8f2` is pushed. Replaced Drive file `19NBhnl5JRIscX6MaR5q7nFPM_a2plNXR` in place and verified the remote 2.7.8 filename, Android-package MIME type, and 81,480,815-byte size.

### Remaining physical validation
- Actual Galaxy A71 and Moto G7 font scaling/touch ergonomics remain a physical-device check; this entry claims emulator layout validation only.

## 2026-11-09 — Full-system verification and Android 2.7.7

### Fixed
- Added the missing Kinesis signaling-channel tag permission so live WebRTC authorization can create an account-scoped channel and return signed signaling plus managed ICE/TURN endpoints.
- Made the portrait Settings refresh selector and device actions fully readable. All four refresh intervals remain visible; narrow device cards stack complete action labels; a disconnected greenhouse Server can be revoked directly.
- Filled missing administrator customer presentation fields from the matching Cognito identity so completed customer accounts show their email instead of `Unnamed account` while retaining canonical account and Server relationships.

### Deployment and validation
- Deployed the application and administrator stacks successfully. Live pairing, approval, disconnect/reconnect, revoke/re-pair, rotated-credential enforcement, heartbeat, stream authorization/pickup/end, and customer hierarchy checks passed. Disposable test records and the test signaling channel were removed; live administration again returns only `notify@junecity.com`, with one greenhouse and its preserved revoked Server.
- Passed 75 Android JVM tests plus lint/configured ARM assembly, 72 backend tests, 12 portal tests plus ESLint/TypeScript/production build, zero npm audit findings, both CloudFormation lints, live 401 authorization-boundary checks, portal HTTP checks, and a CloudWatch error scan.
- Installed and relaunched the final APK on two ARM Android emulators. Verified new-account Primary Client behavior, additional-client sign-in, persisted authentication, pre-auth built-in scanner, all five app screens, every Settings category, server lifecycle controls, empty sensor/history states, and the proportional 256 sq ft T-shaped editor. No fatal Android exception was observed.
- Bumped Android to 2.7.7/code 20. The configured API 29+ ARM32/ARM64 APK is 81,448,043 bytes with SHA-256 `5564d7858a2ae1ecc8c1e23512e04d8ba011c9c8f145fd6d693cb3adb9af854c` and v2 signing certificate SHA-256 `b94e4b6a71111e3e0f79c53d2a027baeabcfe148444f752ade85e71afa0f92eb`.
- Implementation commit `4e39d71` is pushed; GitHub Actions run `42616731802` passed both jobs. Replaced Drive file `19NBhnl5JRIscX6MaR5q7nFPM_a2plNXR` in place with the plain APK and verified the remote filename, MIME type, and 81,448,043-byte size.

### Remaining physical validation
- Actual Govee H5179 readings require the owner's Govee credential and sensors. Real front-camera frames, direct same-Wi-Fi media, and off-Wi-Fi cellular/TURN handoff require the Galaxy A71 and client phone on their target networks. Those hardware results are not claimed by the emulator/backend tests.

## 2026-11-09 — Canonical customer ownership and admin directory repair

### Fixed
- Customer lists and dashboard totals now require a current Cognito identity linked to a completed backend account. Stale deleted-identity account shells and incomplete registrations are excluded instead of appearing as separate customers.
- Existing greenhouse ownership was atomically reconciled to `notify@junecity.com`; the account, primary Client, Greenhouse 1, revoked Server, configuration, history, and alerts were preserved. Bootstrap now rejects a stale user mapping when the authoritative account belongs to a different Cognito subject.
- Customer rows and profiles fall back to the customer email rather than `Unnamed account` when no display name is available.

### Deployment and validation
- Deployed both updated Lambdas and the static portal. Live smoke verification returned one customer, one greenhouse, and one nested revoked Server; dashboard `totalCustomers` is 1. No records were deleted.
- Passed 71 backend tests and compilation, 12 portal tests, ESLint, production build, and `git diff --check`. Physical device behavior remains unverified.
- Implementation commit `030bfa0` is pushed; GitHub Actions run `42602543507` passed both jobs. Delivered stable-signed ARM APK `Greenhouse Monitor 2.7.6.apk` (81,479,396 bytes; SHA-256 `97eba0e36aa636b5bc7cc1f40a03bdbfaba6928f28282ec8c6f2d9fbc1310433`; certificate SHA-256 `b94e4b6a71111e3e0f79c53d2a027baeabcfe148444f752ade85e71afa0f92eb`) by replacing Drive file `19NBhnl5JRIscX6MaR5q7nFPM_a2plNXR` in place; metadata readback matched.

## 2026-11-09 — Revoked-server re-pairing, portrait Settings, and customer reconciliation

### Fixed
- Fixed the revoke → fresh QR → approve workflow for the same greenhouse phone. Approval now verifies that an existing device belongs to the same customer, rotates its device secret, explicitly reauthorizes it, clears revocation/replacement markers, and preserves the greenhouse, configuration, sensor assignments, and history.
- The administrator customer directory and dashboard no longer count anonymous legacy setup shells as customers. Only Cognito-linked customer accounts and confirmed pending identities appear; greenhouse servers remain inventory beneath their owning customer.

### Changed
- Settings now rotates to portrait independently while Dashboard, Zones, History, and Cameras stay landscape. Portrait Settings uses a single-column scrollable layout, horizontal category selector, stacked Connectivity/server controls, responsive greenhouse designer, larger typography, and compact icon-over-label bottom navigation.
- Bumped Android to 2.7.6 (version code 19) and the configured ARM artifact name/version marker.

### Testing
- Passed 75 Android JVM tests with zero failures/errors, Android lint, debug assembly, 69 Python backend tests, Python compilation, 12 administrator portal tests, ESLint, and production build. `git diff --check` passed. The pre-existing non-fatal D8 Kotlin metadata warning remains.
- Added regression coverage for same-device server reauthorization, portrait Settings orientation, anonymous legacy account exclusion, and customer metric reconciliation.
- Physical portrait review on the Galaxy A71/Moto G7, same-Wi-Fi direct WebRTC, off-Wi-Fi TURN, and two-phone revoke/re-pair remain target-device tests and are not claimed as verified here.

## 2026-11-09 — Readable server controls and automatic camera authorization

### Fixed
- Replaced the compressed, unlabeled Connectivity action row with full-width 54-dp controls for Replace Server, Disconnect Server, and an always-visible red Revoke Server action. Disconnect and revoke confirmations now use readable full-width buttons.
- Increased the Connectivity heading, synchronization copy, server status, descriptive copy, action labels, and result-message typography for landscape phones.
- Removed the obsolete second camera QR workflow from cloud-enrolled Client and Server phones. The initial approved greenhouse-server pairing now establishes the device relationship used by authenticated on-demand WebRTC camera sessions; the Camera settings screen shows the assigned role and automatic connection state instead of a camera QR.
- Cloud-enrolled Server phones no longer start the legacy JPEG/QR camera server. They keep the camera closed until the authorized cloud camera service receives a Client Live View request. The legacy local camera QR remains available only in deliberately unconfigured/local builds.

### Changed
- Bumped Android to 2.7.5 (version code 18) and updated the configured ARM artifact name.

### Testing
- Passed 74 Android JVM tests with zero failures/errors, Android lint, debug assembly, and `git diff --check`. The pre-existing non-fatal D8 Kotlin metadata warning remains.
- Built `build-out/Greenhouse Monitor 2.7.5.apk`: 81,382,511 bytes, SHA-256 `23133f7acac351e252270ac400425e476cdebc5558e7eae35338c3aa73f61f71`, API 29 minimum, ARM32/ARM64 only, and v2 signed with the persisted certificate SHA-256 `b94e4b6a71111e3e0f79c53d2a027baeabcfe148444f752ade85e71afa0f92eb`. The deployed non-secret API, customer-pool, and app-client identifiers were present in the APK.
- Implementation commit `de9c34d` is pushed. GitHub Actions run `42595970553` passed the full verification and configured ARM APK jobs. Google Drive file `19NBhnl5JRIscX6MaR5q7nFPM_a2plNXR` was replaced in place; metadata readback confirmed the 2.7.5 filename, Android package MIME type, and 81,382,511-byte size.
- Same-Wi-Fi peer-to-peer WebRTC and off-Wi-Fi TURN behavior remain implemented but are not claimed as physically verified on the Galaxy A71/Moto G7/second phone in this checkpoint.

## 2026-11-08 — Server reconnect, adjustable synchronization, and customer grouping

### Added
- Added Connectivity controls on authenticated Clients to disconnect the current greenhouse Server, preserve its greenhouse data, reconnect it with a fresh approved QR code, or replace it without deleting the greenhouse.
- Added Server-managed sensor/data intervals of 1, 2, 5, 10, or 30 minutes. The selected interval controls Govee reads and greenhouse backup publication; Clients perform lightweight 30-second checks, while the safety heartbeat remains fixed at one minute.

### Changed
- The administrator customer detail now presents one primary customer and groups every greenhouse Server beneath that account. General device rows are limited to authorized Client phones, and a revoked Server is reported as disconnected even when its greenhouse record remains preserved.
- Remote-camera denial copy now says access is not enabled for the account. The existing Owner-only per-customer test switch remains the backend-authoritative no-payment camera control; verified paid subscriptions remain authoritative when present.
- Bumped Android to 2.7.3 (version code 16). The approved monitoring design remains intact except for the explicitly requested interval and connection controls.

### Deployment and testing
- Deployed the updated administrator Lambda and version marker to `greenhouse-monitor-admin-dev`, published the live-configured portal, and started CloudFront invalidation `I6HPXCRXXC00T31LK83ZREOJMA`.
- Passed 72 Android JVM tests with zero failures/errors, Android lint and debug assembly, 61 Python backend tests and compilation, 12 administrator portal tests, ESLint, production build, and zero-vulnerability npm audit.
- Built `build-out/Greenhouse Monitor 2.7.3.apk`: 81,333,355 bytes, SHA-256 `7b21107844e09e595035659031be1947b36263f6a6d03c256775b51aaefb9b8a`, API 29 minimum, ARM32/ARM64 only, v2 signed with the persisted certificate SHA-256 `b94e4b6a71111e3e0f79c53d2a027baeabcfe148444f752ade85e71afa0f92eb`, and containing only the deployed non-secret cloud configuration. Physical disconnect/reconnect, selected-interval timing, Govee reads, and remote WebRTC video remain unverified on the target phones.
- GitHub Actions run `42552326235` passed the complete verification and configured ARM jobs for implementation commit `7042978`. Google Drive file `19NBhnl5JRIscX6MaR5q7nFPM_a2plNXR` was replaced in place; metadata readback confirmed `Greenhouse Monitor 2.7.3.apk`, the Android package MIME type, and 81,333,355 bytes.

## 2026-11-08 — Server-authoritative monitoring sync and camera test control

### Added
- Added a persisted current-sensor snapshot to the greenhouse backup contract and automatic client synchronization of server preferences, greenhouse geometry, sensor identities/readings/status, zone assignments, alert preferences, and history.
- Added server/replacement authorization tests for schema-2 backups plus client read-only enforcement.

### Changed
- New Viewer Client enrollments now begin with no Govee credentials, sample sensors, local history, zone assignments, or inherited greenhouse configuration. Clients wait for an approved greenhouse server and render its synchronized data; Govee setup and zone assignment remain available only on the Server phone.
- Replacement Servers can restore the stable greenhouse backup while preserving their local Server camera role. Repeated client synchronization replaces imported history instead of duplicating rows.
- The administrator customer detail screen now labels the existing backend-authoritative complimentary entitlement as a per-customer remote-camera test control, with explicit on/off actions and optional expiration. Verified Google Play entitlement remains authoritative for paid access.
- Bumped Android to 2.7.2 (version code 15) and the configured ARM artifact name accordingly. The approved five monitoring screens were not redesigned.

### Deployment and testing
- Deployed the reviewed `greenhouse-monitor-dev` change set in `us-east-1`; CloudFormation completed `UPDATE_COMPLETE` without replacements. Published the live-configured administrator static build and completed its CloudFront invalidation. The public application API still returns 401 without authorization and the portal returns 200 with its configured CSP.
- Passed 70 Android JVM tests, Android lint, configured ARM debug assembly, 60 Python backend tests and Python 3.13 compilation, 12 administrator portal tests, ESLint, static production build, zero-vulnerability npm audit, all CloudFormation lints, SAM validation, and SAM build.
- Local APK verification passed for package `studio.junecity.greenhouse`, version 2.7.2/code 15, API 29 minimum, `armeabi-v7a` plus `arm64-v8a`, v2 signature, and the persisted debug certificate SHA-256 `b94e4b6a71111e3e0f79c53d2a027baeabcfe148444f752ade85e71afa0f92eb`. Physical client/server synchronization, live Govee readings, QR approval, and remote WebRTC remain unverified on the target phones.
- GitHub Actions run `42548402194` passed both the full verification job and configured ARM artifact job for implementation commit `b7a71f1`. The installable APK is 81,300,591 bytes with SHA-256 `bd87738960b92457a804c158848fa63e3e9eb34ca5ca77dd1b1b463454e85150`; the existing Google Drive file was replaced in place and metadata readback confirmed the 2.7.2 filename, MIME type, and exact byte count.

## 2026-11-08 — Client-displayed QR server pairing

### Changed
- The authenticated client now displays a temporary server-pairing QR automatically in Settings → Connectivity instead of requiring the customer to discover Devices → Add Server first.
- The Connectivity panel shows the five-minute expiry, refreshes unused expired codes, and changes to an explicit approval action after the greenhouse phone scans it.
- Fresh-install server onboarding now directs the customer back to Settings → Connectivity for approval.
- Bumped the Android application to 2.7.1 (version code 14).

### Fixed
- Reopening Connectivity restores an existing pending server request before generating another invitation, so navigating away cannot strand the scanning server phone.
- Kept first-login automatic Client registration, passwordless Server scanning, encrypted role persistence, the full Devices management screen, and all existing Govee/camera/history behavior intact.

### Testing
- `git diff --check` passed. GitHub Actions run `42543388030` passed Android JVM tests, lint, universal debug assembly, 57 backend tests, Python compilation, 12 admin-portal tests, portal lint/production build/dependency audit, AWS template lint, checksum generation, and configured ARM assembly/ABI verification.
- The final ARM APK is version 2.7.1/code 14, contains `armeabi-v7a` and `arm64-v8a`, and is signed by the same persisted project certificate as prior installable builds. `apksigner` verified the v3 signature and certificate SHA-256 `b94e4b6a71111e3e0f79c53d2a027baeabcfe148444f752ade85e71afa0f92eb`. Final size: 81,348,324 bytes; SHA-256: `f07211a0c2cdc41940682ad70c547f4f8a6c48557f16e51af51186a9c332dbad`.
- The existing Google Drive APK was replaced in place and metadata readback confirmed its 2.7.1 filename and exact size. Physical two-phone scanning, client approval, reboot persistence, and Govee regression remain unverified on the Galaxy A71/Moto G7/Pixel hardware.

## 2026-11-08 — Direct-install ARM APK build option

- Added an opt-in `GREENHOUSE_ARM_ONLY` Android build property that packages both 32-bit and 64-bit ARM native libraries while omitting unused Intel ABIs. The application code, frozen interface, cloud configuration, and Android API support are unchanged.
- Added a manual GitHub Actions input plus a separately verified configured ARM artifact on upgrade-branch pushes. Normal push and pull-request verification remains a universal build; cloud identifiers are supplied through non-secret repository variables rather than committed values.
- Intended delivery target: a direct `.apk` under Google Drive's connector-size limit for the ARM-based Galaxy A71, Pixel 10, and Moto G7 families.
- Fixed delivery signing after the first ARM artifact used GitHub's ephemeral debug certificate, which Android could not install over prior builds. Re-signed the unchanged ARM application with the persisted project debug keystore used by 2.6.3, 2.6.4, and the universal 2.7.0 APK, then replaced the existing Drive APK and checksum in place.
- Validation: GitHub Actions run `42539646383` built the configured artifact, verified `armeabi-v7a` and `arm64-v8a`, rejected Intel libraries, and passed the full verification job. Local `apksigner` verification passed with v3 signature and certificate SHA-256 `b94e4b6a71111e3e0f79c53d2a027baeabcfe148444f752ade85e71afa0f92eb`, matching the prior deliverables. Package `studio.junecity.greenhouse`, version 2.7.0/code 13, API 29 minimum, both ARM ABIs, all four deployed non-secret cloud values, checksum, and Drive size/readback were verified. Final raw APK: 81,299,172 bytes; SHA-256 `76031b14732cd085d3ce9c70375795e0e6b88b16d9367373a082cc0dada56e3d`. Physical installation remains unverified until the owner retries it.

## 2026-11-08 — Automatic clients and approved QR server pairing (Android 2.7.0)

- Removed post-login Client/Server selection. A newly authenticated phone registers as a Viewer Client automatically, later signed-in phones join the same account as clients, and securely persisted enrollments are validated before monitoring opens.
- Added passwordless greenhouse-server enrollment from the fresh-install screen: the server scans a client-created five-minute QR invitation, generates a device-bound secret locally, waits for explicit client approval, and stores the approved role in Android Keystore-backed encrypted storage. Device-secret routes are isolated from the Cognito-authorized client routes and enforce account/device revocation server-side.
- Added Settings → Devices management for registered clients and greenhouse servers, live/offline state, pending approval, Add Server, Replace Server, Remove Server, and greenhouse selection. Multiple greenhouse servers are account-scoped and tenant-isolated.
- Added replacement continuity backup for greenhouse geometry/preferences, notification settings, sensor-to-greenhouse and zone assignments, and the latest 1,500 history readings. Backups remain attached to the stable greenhouse ID; Govee credentials are intentionally not copied.
- Deployed the reviewed application change set to `greenhouse-monitor-dev`; it completed without resource replacement and drift detection reports `IN_SYNC`. The admin stack's current Android version marker is 2.7.0. A disposable live SRP customer verified automatic client creation, two independent greenhouse servers, three approval cycles, server replacement, device-secret restoration, and backup restoration; every disposable Cognito and DynamoDB record was deleted afterward.
- Validation: 68 Android JVM tests passed with zero failures/errors; Android lint, local/configured assembly, APK checksum and v2 signature verification passed; a clean emulator cold-launched the portrait onboarding and opened the built-in QR scanner. 57 backend tests, Python 3.13 compilation, CloudFormation lint, SAM validation/build, deployment smoke checks, and authorization-boundary checks passed. Configured APK SHA-256: `38c4d7148509acc1626776f8ab5dea74a8ed94decf2c9e522b73f1a5be5b7961`.
- Limitations: QR capture/approval, persistence after reboot, Govee regression, replacement restore, and layout behavior still need final verification on two physical phones. Expiration is automated-test verified rather than delayed five minutes in the live stack. The APK is debug-signed; Play/release signing remains external.

## 2026-11-08 — Administrator pending-customer visibility

- Fixed the administrator dashboard and customer directory so confirmed customer registrations are visible before Android onboarding creates their account, tenant, and Free-entitlement records. Pending registrations are labeled `PENDING_SETUP` and are not misreported as active or subscribed customers.
- Added a read-only pending-customer detail state and hid account/entitlement mutations until setup completes. Existing DynamoDB account records remain authoritative after bootstrap.
- Granted the administrator API least-privilege `cognito-idp:ListUsers` access to the customer pool and deployed the updated Lambda, IAM policy, static portal, and CloudFront invalidation to the development environment.
- Validation: 50 Python tests and Python compilation passed; 12 portal tests, ESLint, and the production static build passed; SAM validation and CloudFormation lint passed. Live Lambda checks returned two registered customers, both pending setup, with Total customers 2 and Active customers 0. The deployed portal asset contains the pending-setup state and the CloudFront invalidation completed.
- Limitation: a pending customer becomes Active/Free only after a successful app sign-in and role-selection bootstrap; no customer credentials were accessed during validation.

## 2026-11-08 — Customer stale-session recovery and Android 2.6.4

- Fixed explicit customer sign-in so it clears any persisted or partial Amplify session before starting a fresh SRP authentication for the entered email. This repairs the state left when identity authentication succeeded before the original account-bootstrap outage was corrected.
- Expanded customer-safe authentication error handling to inspect nested causes and recovery suggestions and give actionable guidance for stale sessions, unconfirmed accounts, credential failures, throttling, and connectivity failures instead of hiding them behind a generic message.
- Released the cloud-configured Android debug build as 2.6.4 (version code 12), SHA-256 `9c67c24daf8041d480877758f0d036738617bc336d0ad41fd0641f7f6afee0ae`, and updated the deployed admin stack's current-version marker to 2.6.4.
- Live validation: the real customer's password-reset event is confirmed successful while no sign-in event reached the identity service from the affected build, matching a local stale-session failure. A clean Android emulator installed 2.6.4, performed a real SRP sign-in with a disposable confirmed customer, received a live account/tenant bootstrap, and advanced to phone-role selection. The disposable identity and database records were deleted after verification.
- Automated validation: 63 JVM tests passed with zero failures/errors; Android lint and cloud-configured debug assembly passed; package/version inspection passed. A non-fatal pre-existing D8 Kotlin metadata warning remains. The owner's physical-phone sign-in is not claimed because private credentials were not accessed.

## 2026-11-08 — Live customer bootstrap and admin data loading repair

- Fixed deployed customer and administrator route matching by normalizing the API Gateway stage prefix before dispatch. The prior `/dev` prefix caused valid customer bootstrap and administrator data routes to fall through.
- Fixed all DynamoDB resource-client transactions to use native Python values instead of double-serialized AttributeValue maps, and added explicit `dynamodb:TransactWriteItems` permissions to the application and heartbeat roles. This restores atomic customer account/tenant/Free-entitlement creation and the related device, pairing, heartbeat, admin-revocation, and offline-monitor transactions.
- Fixed the administrator portal's browser preflight by allowing Chromium `cache-control`/`pragma` request headers and adding an unauthenticated 204 OPTIONS route while retaining JWT authorization on every data route.
- Added safe dependency-error diagnostics containing only route/AWS error codes and transaction cancellation reasons; no customer data, credentials, or tokens are logged.
- Deployed both repaired stacks to the existing development environment. Live verification passed: both stacks are `UPDATE_COMPLETE`; a disposable Cognito SRP customer received HTTP 201 from `/dev/v1/bootstrap` and all test records were cleaned up; admin CORS preflight returned 204 with the expected origin/method/header policy; and the deployed `/dev/admin/v1/session` route returned 200 in a role-claim Lambda smoke test.
- Validation: 48 Python tests passed; both infrastructure templates passed `cfn-lint`; SAM validation/build passed for the updated admin template. A full administrator browser retry and the existing customer's authenticated phone retry still require the owner's private credentials/session.

## 2026-11-08 — Administrator callback and customer password recovery

- Fixed a live administrator-login race: Cognito successfully authenticated the Owner, but the callback component could consume the same one-time authorization code twice when context initialization rerendered. The callback now depends only on the stable completion function, with a rerender regression test, and the corrected static portal is deployed through CloudFront.
- Added an in-app customer “Forgot password?” flow that requests an emailed code, validates a new password against the deployed policy, confirms the reset, and returns to sign-in. Existing-account and invalid-credential errors now point customers to recovery instead of account recreation.
- Released Android 2.6.3 (version code 11) and updated the live admin backend's current-version marker. Cloud customer and admin identities remain intentionally isolated; matching email addresses do not share passwords.
- Validation: 61 Android JVM tests passed with zero failures/errors; Android lint and debug assembly passed; 12 portal tests, ESLint, and the live-configured Next.js build passed. The cloud-configured APK is v2 signed and has SHA-256 `17fb83725808c858d9833021648086c058bd45721827c184d02534121cecfc88`.
- Live checks confirmed the prior administrator authentication succeeded and the failure occurred before any authenticated API request. The physical Android reset-code round trip and the corrected portal's authenticated dashboard still require the account owner to retry with private credentials.

## 2026-11-08 — Private administration portal development deployment

- Deployed the reviewed application-table update, restricted bootstrap-role update, and dedicated `greenhouse-monitor-admin-dev` stack in `us-east-1`; all stacks completed successfully without replacing application data resources.
- Published the static portal through private encrypted S3 and CloudFront, configured the live API/Cognito callback origins, and created one enabled Owner account with mandatory first-password change and TOTP MFA. No password or personal address was committed.
- Fixed the managed CloudFront cache-policy identifier, least-privilege deployment permissions, Next.js static hydration CSP, browser-storage fallback, bounded session initialization, and Cognito discovery CORS incompatibility using explicit authorization-code + PKCE endpoints.
- Normalized the API Gateway access-log destination ARN so CloudFormation drift detection compares the exact stored ARN instead of the log-group wildcard form.
- The admin GSI is active. Its migration dry run reported zero eligible records, so no data backfill write was needed. Failed pre-creation stack attempts were rolled back only after retained resources were verified empty; no customer records were removed.
- Live validation: portal 200 over HTTPS with HSTS/CSP/frame/nosniff/no-store headers and AES256 origin storage; sign-in redirected to the dedicated Cognito hosted login with PKCE; anonymous API access returned 401; direct Owner-role Lambda dashboard smoke returned 200 with actual empty-state metrics, Cost Explorer status `AVAILABLE`, and healthy alarm data; the existing application Lambda rejected an unauthenticated smoke event with 403 and no import error.
- Automated validation: 60 Android JVM tests with zero failures/errors, Android lint/debug assembly, 45 Python tests, Python 3.13 compilation, 11 portal tests, ESLint, production static build, zero-vulnerability npm audit, all three CloudFormation lints, and SAM account-aware validation/build passed. Final drift checks report all three deployed stacks `IN_SYNC`; the pushed CI result is recorded with the deployment commit after completion.
- Remaining external gates: the Owner must use the emailed temporary password to set a permanent password and enroll TOTP before authenticated browser actions can be tested; Google Play credentials/billing and physical A71/Pixel streaming/background/network tests remain unconfigured or unverified.

## 2026-11-08 — Private administration portal

- Added a separate responsive Next.js/TypeScript administrator portal with real-data overview charts, customer search/detail, device health, subscription management, streaming operations metadata, cost visibility, audit history, support tools, and explicit loading/empty/error states. The approved Android monitoring screens were not modified.
- Added a dedicated Cognito administrator architecture with admin-created users only, mandatory TOTP MFA, short sessions, Owner/Support/ReadOnly roles, backend permission enforcement, API throttling, secure headers, retained encrypted private hosting, login/mutation audit events, and no administrator access to customer video or secrets.
- Added backend customer suspension/reactivation, account recovery, complimentary Premium grant/revoke with optional expiry, device-session revocation, and backend-only Google Play purchase verification. Google Play remains authoritative for Play purchases, and purchase tokens are never returned to clients.
- Added a DynamoDB admin GSI projection, cost-allocation tags, a dry-run-first migration script, dedicated approval-gated admin infrastructure, deployment/cost/rollback documentation, and CI coverage for portal, backend, dependency audit, and both infrastructure templates.
- Validation: 45 Python tests passed; Python 3.13 compilation passed; 11 portal tests, ESLint, Next.js production static build, and `npm audit --audit-level=moderate` passed with zero vulnerabilities; `cfn-lint` passed both templates; the Android regression suite passed 60 JVM tests with zero failures/errors plus lint and debug assembly. The Android build emitted a non-fatal D8 Kotlin-metadata warning. `sam validate`/`sam build` were not run because SAM CLI is unavailable.
- Limitations: no admin resources, DNS, production billing, Play credential, or data migration were deployed. Cognito/TOTP, CloudFront/S3, live JWT authorization, Cost Explorer, Google Play, responsive physical-browser, and existing-record migration remain unverified against live services.

## 2026-11-08 — junecity.studio portrait account onboarding

- Changed account creation, email verification, role selection, and pairing to a portrait-first responsive flow; the five approved monitoring screens still switch to and remain in sensor landscape.
- Replaced customer-facing AWS/Cognito references with junecity.studio product language across onboarding, camera status, live view, foreground alert text, and the launcher label. Internal service identifiers and architecture remain unchanged.
- Added local validation for the deployed 12-character password policy and translated raw identity-provider failures into actionable account, password, verification-code, and network guidance.
- Bumped the Android test build to version 2.6.2 (version code 10).
- Validation: 60 JVM tests passed with zero failures/errors; Android lint and debug assembly passed; the configured build cold-launched on the emulator at 1080×2270 portrait; the local monitoring build switched to 2270×1080 landscape. Configured APK SHA-256: `e775b98fb0ff377e85c859593132bfb85e32a79d185226d2c4dbf7d95dfd53ba`. Physical Galaxy/Moto/Pixel typography, account creation, email delivery, and post-confirmation rotation still require device testing.

## 2026-11-08 — AWS development deployment

- Deployed the dedicated `greenhouse-monitor-deployment-bootstrap` and `greenhouse-monitor-dev` CloudFormation stacks in `us-east-1`; no junecity.studio resources were touched.
- Added a private encrypted artifact bucket, restricted deployment caller and CloudFormation service roles, Cognito Plus with active deletion protection, API Gateway, Lambda, DynamoDB, Scheduler, SNS, SQS, logs, and alarms.
- Added configurable Cognito deletion protection so failed first-time development deployments can roll back safely before protection is enabled, plus the live-required Cognito, API Gateway tag, and CloudWatch log-delivery permissions.
- Extended the AWS APK helper with an optional profile argument and added bootstrap-template linting to CI.
- Recovered four pre-activation least-privilege failures without customer data: missing SAM transform, Cognito MFA, API Gateway tagging, and log-delivery permissions were corrected; partial pools/tables/log groups were verified empty and removed before clean redeployment.
- Live AWS validation: stack `CREATE_COMPLETE`; Cognito Plus deletion protection active; unauthenticated API returned 401; DynamoDB encryption/PITR/TTL enabled; Lambdas active on Python 3.13 arm64; one-minute schedule enabled; heartbeat monitor invoked successfully with zero Lambda errors; both stacks report `IN_SYNC` drift status.
- Android/backend validation: 57 JVM tests, lint, configured assembly, 29 Python tests, Python 3.13 compilation, SAM validate/build, both CloudFormation lints, APK checksum/signature/config/key scan, and emulator cold launch passed. Configured APK SHA-256: `58544165e4fb0c4c389c72e6bc6e2ef389a78d369a9fecf6a0e2fcb9e675c585`.
- Remaining: create/confirm the owner Cognito account before complimentary entitlement can be granted; add an approved operations-topic destination; verify onboarding, pairing, direct/TURN video, handoff, alerts, reboot, and network transitions on physical phones; configure release signing and Play subscriptions if commercial billing is enabled.

## 2026-11-08 — AWS-configured APK build handoff

- Added a credential-safe build helper that reads the deployed stack's non-secret API/Cognito outputs through the operator's AWS CLI session and supplies all four required Android build values together.
- Added an AWS Region stack output and an ignored `build-out/` destination containing the configured debug APK and SHA-256 checksum.
- Documented that release signing still requires the owner-controlled keystore and Play configuration.
- Validation: shell syntax and fail-closed argument/dependency handling passed; `cfn-lint` passed. Live output retrieval and a configured build remain deployment-gated because no AWS stack or AWS CLI identity is available.

## 2026-11-08 — Current AWS architecture documentation

- Replaced the README's obsolete public-IP/UPnP remote-camera instructions with the implemented Cognito, one-use cloud pairing, Premium authorization, Kinesis WebRTC, direct ICE/TURN fallback, and on-demand lifecycle.
- Documented all-or-nothing AWS build outputs, the AWS-only alert inbox/polling path, complimentary IAM administration, and the distinction between the LAN rollback build and the undeployed AWS configuration.
- Updated the remote-streaming contract from “scaffold only” to the accurate connected/build-tested state while retaining explicit deployment, Play Billing, release-signing, and physical-device limitations.
- Validation: documentation was reconciled against current Android, backend, infrastructure, and CI behavior; no runtime code changed.

## 2026-11-08 — Current GitHub Actions runtime

- Verified pushed commit `1c68f87` in GitHub Actions run `42488729170`: Android tests/lint/APK, 29 backend tests, Python compilation, AWS template lint, APK checksum, and artifact upload all passed.
- Updated checkout, Java, Python, Gradle, and artifact actions to their official Node 24-compatible major releases after GitHub flagged the prior runtimes as deprecated. The artifact action was corrected from v5 to Node 24-based v7 after run `42489260140` exposed the remaining warning.
- Added per-ref concurrency cancellation so superseded pushes do not consume overlapping CI time.
- Validation: each referenced official major tag was resolved from its upstream Git repository before editing. The updated workflow requires a fresh pushed run.

## 2026-11-08 — AWS-only complimentary Premium administration

- Added an IAM-invoked entitlement administration Lambda with no HTTP route or function URL.
- Added fail-closed account selection by opaque Cognito subject or account ID and actions to grant complimentary remote video, revoke access, or reset an account to Free.
- Added entitlement revisioning, verification timestamps, Lambda request-ID audit stamps, 90-day logs, least-privilege DynamoDB permissions, and a CloudWatch error alarm.
- Added deployment instructions that do not hardcode or use a personal email as an authorization bypass.
- Tests: 29 Python tests, Python byte-compilation, and `cfn-lint` 1.46.0 passed. Live IAM invocation, DynamoDB updates, CloudTrail audit, and renewable-lease revocation remain unverified until an approved AWS development deployment.

## 2026-11-08 — AWS account device inventory and revocation

- Added transactionally maintained account-device index records for Server and paired Viewer phones.
- Added Cognito-authenticated, tenant/account-conditioned device listing and enable/revoke endpoints with revocation time and requesting-device audit fields.
- Added Android gateway contracts for device inventory and state changes without modifying the approved monitoring screens.
- Revoked devices are denied alert access and pairing, and remote streaming loses authorization when the current renewable lease expires.
- Tests: 57 Android JVM tests, Android lint, debug assembly, 26 Python tests, and Python byte-compilation passed. Live DynamoDB transactions, Cognito authorization, revocation propagation timing, and account-administration UI remain unverified or intentionally outside the frozen five-screen interface.

## 2026-11-08 — AWS operational safeguards and template validation

- Added HTTP API throttling, explicit 30-day Lambda log retention, an encrypted operations SNS topic, and CloudWatch alarms for API errors/throttling/5xx responses and heartbeat-monitor errors.
- Added bounded EventBridge retries, an encrypted heartbeat dead-letter queue, and an alarm for exhausted scheduled checks.
- Added `cfn-lint` to backend development dependencies and CI so the transformed SAM template is checked without AWS credentials.
- Updated deployment guidance to describe the implemented Cognito onboarding, WebRTC, AWS alert inbox/acknowledgement, AWS-only Android polling, operations-topic subscription, and remaining deployment gates accurately.
- Tests: `cfn-lint` 1.46.0 passed for `infrastructure/template.yaml`; 25 Python tests and Python byte-compilation passed. AWS SAM CLI/account-aware validation and live alarm delivery remain unverified because no AWS stack is deployed.

## 2026-11-08 — AWS-only alert delivery and reboot recovery

- Added account/tenant-isolated DynamoDB alerts for server-offline, sensor-communication, and critical-temperature incidents with 90-day TTL retention.
- Added Cognito-authorized alert retrieval and acknowledgement APIs; disabled or cross-account devices cannot retrieve or acknowledge another account's alerts.
- Added Android AWS alert polling, high-priority local notifications, and an authenticated Acknowledge action without Firebase/FCM or another cloud platform.
- Added opt-in boot recovery for cloud heartbeat and alert services. Camera capture intentionally waits for an app launch because Android restricts starting camera foreground services from boot receivers.
- Extended the heartbeat GSI projection with account identity and kept SNS as an internal event destination for future AWS-native escalation.
- Tests: 56 Android JVM tests, Android lint, debug assembly, 25 Python tests, and Python byte-compilation passed. Live notification timing, reboot/OEM restrictions, Do Not Disturb behavior, Cognito refresh after long idle, and SNS escalation remain unverified until AWS deployment and physical-device testing.

## 2026-11-08 — Renewable, revocation-aware streaming sessions

- Extended authorized viewing sessions to a four-hour absolute cap while adding a two-minute backend authorization lease.
- Viewer phones revalidate tenant/device/Premium authorization every minute; Server phones independently enforce but cannot extend the lease, limiting abandoned or modified-client streaming.
- Added participant-only connection refresh endpoints that issue fresh role-scoped SigV4 WebSocket and AWS ICE/TURN data before bounded reconnect attempts.
- Kept immediate non-cancellable session termination on viewer exit/background and preserved the on-demand camera lifecycle.
- Tests: 54 Android JVM tests, Android lint, debug assembly, 20 Python tests, and Python byte-compilation passed. Live lease timing, revocation, long-duration streaming, and reconnects remain unverified until deployment and device testing.

## 2026-11-08 — On-demand AWS WebRTC camera activation

- Connected enrolled Viewer camera panels to backend-authorized Kinesis WebRTC while retaining the existing local encrypted-JPEG fallback.
- Added a non-exported Server foreground service that waits without opening the camera, captures only for an authorized live session, applies the selected stream resolution/rate, performs bounded reconnects, and releases camera/network resources afterward.
- Added lifecycle-scoped WebRTC rendering with the existing pinch-zoom/pan interaction and non-cancellable backend session termination when the viewer leaves or locks the phone.
- Added a camera lease so CameraX and libwebrtc cannot contend for the front camera.
- Disabled UPnP/public router mapping in AWS-configured builds; the legacy server remains LAN-only for rollback.
- Tests: 54 Android JVM tests, Android lint, and debug assembly passed. Live Cognito/Kinesis signaling, direct ICE, TURN fallback, camera handoff, Wi-Fi/cellular transitions, and physical video remain unverified without AWS deployment and devices. Initial backend session lifetime is still finite and renewable connection leases are the next reliability task.

## 2026-11-08 — In-app AWS onboarding and QR device pairing

- Added a separate responsive landscape onboarding flow for Cognito sign-up, email confirmation, sign-in, restored-session validation, and Server/Client selection without modifying the approved five monitoring screens.
- Added atomic account bootstrap and Server registration calls, five-minute one-use QR generation, client QR scanning/manual entry, same-account claim, and encrypted role/resource enrollment.
- Existing enrollments now require a valid automatically refreshed Cognito session before the monitoring interface opens.
- Standardized onboarding controls on the existing charcoal/amber/white/green palette and retained large landscape typography.
- Tests: 53 Android JVM tests, Android lint, and debug assembly passed; configured BuildConfig generation was checked with placeholder AWS outputs and then restored to a blank local build. Live Cognito, QR camera scanning, backend pairing, and physical layout remain unverified until AWS deployment and device access.

## 2026-11-08 — AWS runtime configuration and durable device enrollment

- Added all-or-nothing build-time injection for the AWS region, Cognito user pool/client, and API Gateway URL while keeping unconfigured local builds operational.
- Added encrypted stable device/greenhouse enrollment identifiers and backend role; no AWS credentials are stored.
- Added bootstrap/server-registration gateway calls and greenhouse identity propagation through server and one-use viewer pairing responses.
- Changed cloud heartbeat reporting to obtain automatically refreshed Cognito tokens at runtime and report the backend greenhouse ID instead of a copied token/local UI ID.
- Tests: 49 Android JVM tests, Android lint, debug assembly, 18 Python tests, and Python byte-compilation passed. Live Cognito/API behavior remains unverified without deployment; the onboarding UI is the next task.

## 2026-11-08 — Atomic AWS account and server-device bootstrap

- Added an idempotent Cognito-subject bootstrap endpoint that atomically creates an isolated account, tenant, and active Free entitlement without storing email or trusting client tenant identifiers.
- Added atomic authenticated greenhouse-server and initial-greenhouse registration; viewer creation remains restricted to the same-account single-use pairing claim.
- Added API/domain tests for first-run bootstrap, retry idempotency, tenant binding, device mismatch rejection, resource validation, and Free defaults.
- Added the AWS SDK as a CI-only backend test dependency; Lambda continues to use its managed runtime SDK.
- Tests: 18 Python tests and Python byte-compilation passed. DynamoDB transaction behavior and JWT authorizer integration remain unverified until deployment.

## 2026-11-08 — AWS Cognito Android authentication foundation

- Added programmatic AWS Amplify/Cognito configuration with SRP sign-up, confirmation, sign-in, sign-out, automatically refreshed access-token retrieval, and authenticated cloud-gateway creation.
- Added strict AWS region, user-pool, app-client, and HTTPS API configuration validation; no AWS credentials or Firebase services are embedded.
- Enabled Android core-library desugaring required by the pinned Amplify Auth dependency.
- Tests: 46 Android JVM tests, Android lint, and debug assembly passed. Live Cognito registration and token refresh remain unverified until a development stack is deployed; the onboarding UI and backend account bootstrap are separate next tasks.

## 2026-11-08 — Reproducible CI verification

- Added a least-permission GitHub Actions workflow for Android unit tests, lint, debug assembly, backend tests, Python compilation, APK checksumming, and short-lived artifact upload.
- No credentials or deployment actions are present in the workflow.
- Local validation remains the latest executed result until GitHub completes the first workflow run.

## 2026-11-08 — Final credential-free checkpoint

- Completed every safe offline component through the cloud activation boundary without changing the approved five-screen design or deploying billable services.
- Final tests: 43 Android JVM tests, Android lint, debug assembly, 12 Python policy tests, Python byte-compilation, and diff checks passed.
- Debug APK SHA-256: `6eabba9fd09d20da0c4389fe1f65329b35cfce82879049137ce7a732e1b05fc1`.
- External gates remain: approved AWS dev deployment, Cognito and Play/FCM configuration, release signing, and Galaxy A71/Pixel 10 network/background/camera validation.

## 2026-11-08 — Correct Kinesis single-master negotiation

- Corrected WebRTC negotiation so the viewer creates the offer and the greenhouse master answers it.
- Preserved Kinesis `senderClientId` and assigned role-specific peer IDs so master SDP/ICE responses target the authorized viewer.
- Tests: 43 Android JVM tests and 12 Python tests passed; Python compilation passed. Live Kinesis interoperability remains a physical/deployed test requirement.

## 2026-11-08 — Foreground server heartbeat runtime

- Added a non-exported, user-visible Android special-use foreground service that reports server/sensor/critical-temperature health approximately every minute only in configured greenhouse-server mode.
- Added bounded retry cadence, encrypted-token expiry shutdown, viewer-mode shutdown, and a local health snapshot updated by Govee refreshes.
- Declared the required foreground-service permissions/subtype without changing the approved interface.
- Tests: Android unit tests, lint, and debug assembly passed with 41 JVM tests. Physical A71 background, battery, reboot, OEM task-killer, notification-permission, and Play policy behavior remain unverified.

## 2026-11-08 — Authenticated Android cloud gateway

- Added an HTTPS-only bearer-authenticated Android gateway for entitlement, pairing, heartbeats, viewer session requests, server polling, and session termination.
- Added Android Keystore-encrypted cloud API, device, access-token, expiry, and optional refresh-token storage; no AWS access keys are stored.
- Added the tenant-derived backend entitlement endpoint and JSON contract tests.
- Tests: Android unit tests, lint, and debug assembly passed with 39 JVM tests; 12 Python tests and Python byte-compilation passed. Cognito token acquisition and live API calls remain unverified.

## 2026-11-08 — Backend-issued Kinesis sessions

- Added deterministic per-greenhouse Kinesis signaling-channel allocation after tenant and Premium authorization.
- Added short-lived SigV4 WebSocket URLs, AWS ICE/TURN configuration, authenticated server polling, and participant-only session termination.
- Added least-privilege-intended Kinesis actions to the undeployed API role and deterministic channel-name tests.
- Tests: 12 Python policy tests and Python byte-compilation passed. Live Kinesis, IAM, TURN, and device interoperability remain unverified without an approved development deployment.

## 2026-11-08 — Account-scoped cloud pairing

- Added five-minute, cryptographically random pairing challenges; only a SHA-256 digest is persisted.
- Added authenticated same-account/same-tenant viewer claims with one-use conditional writes, expiry enforcement, device-ID validation, and safe conflict responses.
- Kept the existing local QR pairing active until Cognito onboarding and a deployed backend are available.
- Tests: 11 Python policy tests and Python byte-compilation passed. DynamoDB integration remains unverified without a deployed development stack.

## 2026-11-08 — Deployment and cost handoff

- Added an approval-gated AWS deployment, rollback, cost, and physical-device validation checklist.
- Made the Cognito Plus cost/security choice explicit and enabled user-pool deletion protection.
- No infrastructure was deployed. SAM validation remains pending because the SAM CLI and AWS configuration are not available in the current environment.
- Final post-rebase verification: Android `testDebugUnitTest`, `lintDebug`, and `assembleDebug` passed with 37 JVM tests; 8 Python tests and Python compilation passed. The debug APK SHA-256 is `acbecc053421b70607946ee206c46e6ec081bd69fe29fbab6c819ef797884ae7`.

## 2026-11-08 — Android 2.7.4 server lifecycle and streaming authorization

### Added
- Client controls for temporary server disconnect/reconnect and permanent server revoke/fresh QR re-pair.
- Explicit administrator Revoke Server action under each customer's greenhouse-server hierarchy.
- Backend-enforced Subscription Controlled, Complimentary Access, and Disabled video modes, with audited changes and optional complimentary expiry.
- Per-greenhouse 1, 5, 10, and 15 minute dashboard refresh settings and expanded server health reporting.
- Regression coverage for stale greenhouse selection, disconnected/revoked devices, fresh pairing credentials, streaming override enforcement, and nested server administration.

### Changed
- Pairing invitations now expire after two minutes and can reauthorize a previously revoked physical server without deleting the stable greenhouse record.
- Disconnect no longer masquerades as revocation: it suspends operational traffic while retaining a resumable credential; revoked credentials cannot be re-enabled without a fresh pairing.
- Camera authorization and lease renewal deny disconnected/revoked servers and honor the separate customer video entitlement.
- History imports/inserts deduplicate by sensor and original timestamp.

### Validation
- Backend: 66 unit tests passed; Python compilation passed.
- Admin portal: 12 tests, ESLint, and production build passed.
- Android: 74 JVM tests, lint, and debug APK assembly passed.
- CloudFormation lint and `git diff --check` passed.
- GitHub Actions run `42557749771` passed full verification and the configured ARM APK job for commit `5a441a6`.
- Plain APK `Greenhouse Monitor 2.7.4.apk` is 81,366,127 bytes with SHA-256 `0e48659cb52342ac24494d03bd0075beba2fd2c06c3750b0a7cbf260374574c5`; the stable Drive file was updated and read back successfully.
- Physical same-Wi-Fi direct video and carrier-network TURN fallback remain unverified until exercised on the target phones.
- Live AWS route/admin deployment is pending owner completion of the reopened AWS CLI browser authorization.

## 2026-11-08 — Stage 6 heartbeat and alert foundations

- Added Android-domain heartbeat reporting and explicit critical/high/normal alert policy without modifying the approved monitoring UI.
- Added paginated, sharded offline detection with atomic incident deduplication; a subsequent authenticated heartbeat clears the incident marker.
- Expanded backend heartbeat policy coverage and corrected the monitor Lambda's DynamoDB write permission.
- Tests: 8 Python unit tests and Python compilation passed. The final combined-history Android checkpoint passed unit tests, lint, and assembly with 37 JVM tests.

## 2026-11-08 — Stage 7 sensor-provider extensibility

- Added a vendor-neutral sensor device/measurement/provider boundary with optional battery, connectivity, identity, and timestamp fields.
- Adapted the existing Govee H5179 implementation, foreground refresh, and WorkManager sync to the provider boundary without changing UI, history, or Govee credentials.
- Added mapping tests that preserve full temperature/humidity precision and missing values.
- Tests: Android `testDebugUnitTest`, `lintDebug`, and `assembleDebug` passed with 30 JVM tests. Live Govee regression remains unverified without hardware/API credentials.

## 2026-11-08 — Stages 3–4 WebRTC media and lifecycle foundations

- Pinned a current precompiled Android `libwebrtc` artifact and added a real peer engine with front-camera master capture, remote-track delivery, continual ICE gathering, and deterministic cleanup.
- Added Kinesis WebRTC signaling SDP/ICE envelope handling over backend-issued secure WebSockets; no AWS keys are embedded.
- Added an on-demand streaming lifecycle that authorizes before connection, handles network loss and bounded reconnection, and ends sessions when the viewer closes, backgrounds, locks, expires, or exhausts retries.
- Preserved the existing encrypted JPEG/local camera implementation; WebRTC is not activated in the approved UI without deployed backend configuration.
- Tests: Android `testDebugUnitTest`, `lintDebug`, and `assembleDebug` passed with 28 JVM tests. Live AWS, TURN, H.264, Galaxy A71, Pixel 10, and network-handoff tests remain unverified.

## 2026-11-08 — Stage 2 security and backend foundations

- Added Android domain contracts for accounts, tenants, devices, one-time pairing, heartbeats, streaming sessions, and backend-authoritative entitlements.
- Added deny-by-default remote camera authorization covering Free, Premium, complimentary backend grants, expiration, revocation, disabled devices, device roles, and tenant isolation.
- Added an isolated AWS SAM template for Cognito, API Gateway, DynamoDB, Lambda, SNS, and scheduled heartbeat checks. Nothing was deployed.
- Added backend authorization, stream-session request, heartbeat foundations, and matching Python policy tests.
- Tests: Android `testDebugUnitTest`, `lintDebug`, and `assembleDebug` passed with 19 JVM tests; 6 Python tests and Python byte-compilation passed. SAM CLI was unavailable, so template lint is pending.

## 2026-11-08 — Stage 1 repository audit

- Read the project memory, camera implementation, sensor/history paths, build configuration, current branch, and worktree state.
- Confirmed the legacy encrypted JPEG/QR/UPnP path and frozen five-screen UI.
- Baseline Android unit tests, lint, and debug assembly passed with 12 JVM tests.

## 2026-11-08 — Premium remote camera implementation scaffold
### Added
- `RemoteCameraAccessPolicy.kt`: fail-closed entitlement policy for remote camera; local camera remains free.
- `RemoteCameraAccessPolicyTest.kt`: premium, complimentary, free, expired and unverified test cases.
- `docs/REMOTE_STREAMING_IMPLEMENTATION.md`: implementation and security acceptance plan for AWS Kinesis Video Streams WebRTC with TURN fallback.
### Changed
- Project memory updated with premium-only, on-demand remote camera streaming decision.
- No existing camera code, five-screen UI, AWS infrastructure, or billing changed.
### Validation
- Source and documentation reviewed; new tests added but not executed in an Android build environment.
### Remaining
- Actual WebRTC transport, Cognito auth, Google Play entitlement verification, backend signaling/TURN authorization, session lifecycle, and AWS deployment remain unimplemented.

## 2026-11-08 — Codex workflow and AWS remote-access upgrade specification
### Added
- Root `AGENTS.md` with mandatory read-before-edit, update-after-task project memory and design-freeze rules.
- AWS authenticated remote camera discovery and encrypted relay fallback requirements for future Codex implementation.
- Persistent changelog policy for all subsequent tasks.
### Changed
- No application source code, UI, camera transport, or AWS resources changed in this documentation update.
### Validation
- Read existing `CameraStreamServer.kt`, `UpnpPortMapper.kt`, `RemoteCameraFeed.kt`, `CameraPairing.kt` and README from `codex/greenhouse-complete-upgrade`.
- No build, emulator, physical-device, or AWS integration tests run.
### Remaining
- AWS discovery, endpoint refresh, and NAT-resistant relay are specifications only; implementation and testing remain outstanding.

## 2026-11-12 — Recovered offline notifications and floor-plan presets (Android 2.10.4)
- Filter retired outages from the pending inbox and guard the scheduled incident write against a simultaneous disconnect, revocation or reassignment. The Android app removes old offline notifications after a successful complete poll and leaves temperature notifications in place. Backup requests no longer hold up heartbeat reporting.
- Settings → General → Edit layout → Shape presets offers L, T, circle and rectangle. Save carries the physical outline to Zones. Round plans support diameter entry and rim dragging. Both two-section 8 × 16 ft layouts cover 256 sq ft. Existing plans remain editable.
- 106 Android JVM tests and 74 Python tests passed. Android lint, SAM build, CloudFormation lint and signed ARM upgrade installation passed. API 35 tests exercised preset selection, backup round-trip, Zones, active/recovered Android notifications, custom wall editing, triangle tracing, and confirmed deletion. Early runs exposed intermittent Settings entry and gesture-test failures; the presets control was moved alongside the editor actions and the deletion test entered via the portrait menu. The preset, notification, triangle and corner reruns passed. The pre-existing greenhouse-deletion test passed once after entering through the portrait menu but intermittently missed its Manage action on another emulator display configuration. Two unrelated emulator cases skipped due to cutout and isolated-install prerequisites.
- Plain APK in build-out and stable Drive file verified, 83,234,350 bytes, local SHA-256 488c694231e34ec601864375b4702b8b4e41d132cc166dc587921e4d38a342d7. Backend changes built locally; CLI sessions expired. Actual customer heartbeat timing, deployed incident filtering and physical two-phone behavior remain unverified.

## 2026-11-12 — Zones crash with invalid saved geometry (Android 2.10.5)

- **Fixed:** Loading a zero or otherwise invalid floor-plan dimension no longer passes a bad aspect ratio to the heat map. Only the damaged dimension falls back to its default. Invalid sensor coordinates are skipped individually; a missing height defaults to zero, so a valid two-dimensional placement survives backup export/import. IDs, assignments and readings are unchanged.
- **Testing:** The 2.10.4 server dashboard fixture closed with `IllegalArgumentException: aspectRatio 0.0 must be > 0` when opening Zones. On 2.10.5, two Dashboard → Zones → Dashboard visits passed with the camera active and a sensor visible. Preset/footprint and compare/replay/overnight regressions also passed (3/3 API 35 tests). 106 JVM tests passed; lint and configured ARM assembly passed. An intermediate test compilation failed due to an assertion inserted in an unrelated fixture; removed it and rebuilt. No physical server log or hardware reproduction was available.
- **Delivery:** Verified upgrade installation and existing signing certificate. Build-out APK and stable Drive file: 82,114,592 bytes; local SHA-256 `39dc89d231fe7eb1388e7233a34c8e4e1a7b8da564e0aab2ec98334a646f8dbd`. Drive name, size and APK MIME verified. No AWS deployment.

## 2026-11-12 — Moto G7 freezes when entering Zones (Android 2.10.6)

- Physical Android 10 reports on 2.10.5 showed the UI thread blocked detaching the dashboard camera texture while the Adreno render thread waited in the driver. Selected CameraX performance preview on river/API 29. A preview-only trial still crashed in the Adreno indexed mesh draw on the second Zones visit. Render heat-map cells as a cached bitmap, retaining the floor-plan mask, grid, color scale, and sensor overlays.
- Verified an in-place signed upgrade on the enrolled Moto, eight Dashboard → Zones → Dashboard round trips, same process, no new crash or ANR, and the live preview restored. 106 JVM tests passed; lint had zero errors (40 warnings, one hint). The API 35 emulator initially found no live-preview label. After waking and unlocking it, the server navigation/legacy footprint test and shape-preset regression both passed. No off-Wi-Fi camera or physical Galaxy regression test in this release.
- Updated FrontCameraFeed.kt, StageScreens.kt, Gradle version, CI artifact label and admin template version default. No schema change or AWS deployment. Signed APK in build-out and on the stable Drive link, 82,114,588 bytes. Local SHA-256 `f68837a70d2e6a0c76e398f586a96771adf6b4482c7293052dafe6e63728ca6c`. Drive name, MIME and size verified.

## 2026-11-12 — Seven-day outdoor forecast and phone alerts (Android 2.11.0)

- Dashboard Outdoor opens a scrollable seven-day forecast showing daily conditions, high, low, precipitation probability and local update time. The existing ZIP, card position and monitoring screens are reused. Missing values remain unavailable.
- Added optional inclusive low/high thresholds for the next two calendar days and a daily reminder at a selectable local time. Ordinary Android notifications open the forecast after authentication. Forecast alerts are device-local, disabled initially, checked on refresh and by network-constrained periodic work. Deduplication is by ZIP, weather date and condition. The inexact daily alarm uses a recent cached daily summary when available.
- Changed weather provider/model, view model, dashboard and activity; added ForecastDialog, ForecastAlerts including scheduler/receiver, manifest registration and tests. Updated Android version, CI artifact name and admin template default. No deployed infrastructure or database changes.
- Signed upgrade installed on physical Moto G7. Verified live data for seven dates, scrolling both ends, Set alerts/Back/Close, and two camera-to-Zones round trips with the same process. Screenshots saved in build-out/2.11.0-qa. 109 JVM tests passed, lint 0 errors (42 warnings and one hint). Initial JVM fixture used raw collections instead of decoded provider JSON; corrected and passed. Initial Android notification assertion sampled before asynchronous posting; verified posted low alert, deduplication and reminder body after polling. An optional legacy camera fixture twice timed out waiting for preview on API 35. Exact OS wake timing, reboot and overnight delivery untested. No opt-ins were enabled on the owner's phone.
- Signed APK 83,392,558 bytes, SHA-256 `c7d6be0d8c4370e62a6083c652fef41c19848e0d294b39015b342a42cfa44dcd`. Plain APK placed in build-out and replaced on stable Drive link; confirmed remote name, MIME and size.

## 2026-11-12 — General Settings version label (Android 2.11.1)
- Added a small muted version label at the bottom-right of General Settings, sourced from the installed build. Updated StageScreens.kt, app version, CI artifact name and admin template version default.
- Verified signed in-place Moto G7 install and the actual version label above bottom navigation. Screenshot in build-out/2.11.1-qa. 109 JVM tests passed; lint had zero errors, 42 warnings and one hint. No physical Pixel check or cloud deployment.
- Updated the stable Drive APK. Size 82,196,656 bytes, local SHA-256 `0811c277f20db3a47eec7e6cc2a03142322461c68645c5f6ea7007da5550d612`.

## 2026-11-12 — Dashboard forecast affordance and weekly outlook (Android 2.11.2)

- Added a visible amber Forecast label and calendar to the existing Outdoor tile and a button role to the tile. Updated ForecastDialog with aligned daily cards, today highlight, precipitation and weather icons, persistent Refresh and Set alerts actions. Width and font scale govern wrapping.
- Initial landscape grid wrapped after four days on Moto. Adjusted breakpoint and verified all seven days, update time, and alert access together in the final installed signed build. Tapped Forecast, Refresh, Set alerts, Back and Close. Physical screenshot in build-out/2.11.2-qa. No physical Pixel or enlarged-font test. JVM 109 passed, lint zero errors (42 warnings and one hint), emulator forecast notification regression passed before the final layout breakpoint adjustment.
- Changed DashboardScreen.kt, ForecastDialog.kt, Gradle version, CI artifact name and admin version default. Stable Drive file replaced with signed APK, 83,427,034 bytes, local SHA-256 `b206514a45f6c522ef8983a829f79193bb27260d61584f8bd27503c1d4e807e3`. No backend deployment.

## 2026-11-12 — Customer backup and recovery (Android 2.12.0)

- Added Settings → Backup with Save backup and Restore from file. A new backup password protects each portable document using PBKDF2 and Tink streaming AES-GCM. Enrolled phones require a connection to verify device authorization. Use the same account and mode on the destination, and pair a replacement server to its original greenhouse first.
- Collector backups include local plans, assignments, current sensor inventory, full retained reading history, weather and display settings, indoor notification rules and forecast preferences. Paired viewer exports contain its local forecast rules. Account records remain on the backend. Set up Govee separately on a new collector.
- Changed BackupPanel, CustomerBackup, HistoryStore, GreenhouseBackupStore, the settings stores, ForecastAlerts, MainActivity, GreenhouseViewModel, StageScreens, version labels and Gradle dependency declaration. Restore merges history in one transaction, journals settings for interrupted applies and preserves destination camera role. The journal uses a local SQLite table created on demand. No cloud migration or deployment.
- 109 JVM tests passed, lint had 0 errors (46 warnings, one hint), and 74 backend tests passed using mocks. Seven Android API 35 tests passed covering replacement, repeat restore, newer readings, wrong password, tampering/truncation, tenant/house/mode mismatch, viewer rules, interrupted settings recovery, malformed cloud snapshots, bounded upload retry, and paired snapshot rendering. The recovery fixture contained 2,200 saved readings and one newer destination reading. Instrumentation used fixture registrations and streams, without a live cloud-to-cloud restore or two physical phones.
- Signed in-place update on Moto G7. Opened Settings → Backup → Restore from file and canceled the system picker without changing customer data. Screenshot in build-out/2.12.0-qa. An actual provider upload/restore through Google Drive was not exercised. Plain signed APK published in build-out and to the stable Drive file, 83,557,654 bytes, local SHA-256 `9594821e15454c552fccec649fe2ba520d6a56da447d6478fb8e31e937333378`. Remote name, MIME and size confirmed.

## 2026-11-12 — Sensor placement, zone insights and local backup (Android 2.13.0)

- Fixed repeated Zones drags, overlapping sensor selection in Floor plan, and server publication after a placement edit. Paired viewers display the collecting phone’s positions. Updated StageScreens, FloorPlanEditor, GreenhouseViewModel and CloudHeartbeatService.
- Updated ZoneInsights with sensor selectors, a single active comparison metric, overnight difference chart, and a replay map with optional reading details. Physical screenshots are in build-out/2.13.0-qa.
- CustomerBackup, BackupPanel, LocalBackupWorker, SecureSettingsStore, CloudOnboardingScreen and MainActivity support password-free exports, local automatic backups and confirmed restore. One daily periodic job snapshots the current validated scope; keep three completed copies. Android may defer the job. Private copies disappear on uninstall. Older encrypted files still require their original password. Existing account/house/role checks, credential exclusions and history merge remain. Paired viewers save phone-local forecast preferences; collectors save greenhouse data and settings. No backend or schema deployment.
- 109 JVM tests passed. Android lint reported zero errors, 46 warnings and one hint. Final API 35 instrumentation passed all ten tests across CustomerBackupTest and StandaloneEditorTest. Coverage includes two successive map drags through the view model, reopening and reading the coordinates, floor-plan placement, both dialogs, three-copy rotation, merged history, corrupt files, wrong scope, interrupted restore and encrypted-file compatibility. The first repeated-drag test read stale Android accessibility bounds before the rendered update; waiting for the new bounds passed independently and in the complete suite.
- Signed upgrade installed on the physical Moto G7. Opened both dialogs, returned to Dashboard, observed a dated restore action and validated the first automatic local archive. Restore used isolated emulator data. Two-phone live synchronization and overnight scheduling were not retested. Updated build.gradle.kts, CI artifact and infrastructure version defaults. Published the plain APK in build-out and on the existing Drive link. Verified Drive name, MIME and size (82,327,728 bytes). Local SHA-256: `4db074bd4790b90102811758bca34846a7954e1b92012639f44726c19ccfbad6`.

## 2026-11-13 · Android 2.14.0 (code 42) — Interactive greenhouse charts

- Added SensorTrendChart with native animated traces, labeled axes, separate sensor colors, missing-data gaps, touch inspection and an accessible time-range action. StageScreens uses the same chart for 6-hour, 24-hour and 7-day History. The collecting phone queries retained SQLite readings for the requested week independently of the dashboard row limit. A paired viewer plots available synced history.
- ZoneInsights adds a shared time cursor and measured differences to the two-sensor temperature/humidity comparison. Overnight Replay shows the proportional floor plan and chart side by side. Play advances overnight readings in about 24 seconds. Pause, drag-to-seek and background handling control playback. Raw sensor details are collapsed.
- Verification: 109 JVM tests passed. Lint finished with zero errors, 46 warnings and one hint. Three API 35 instrumented tests passed covering the chart interactions, gaps, querying older SQLite samples and sensor positioning after reopen. Physical Moto G7 upgrade, visual inspection and interaction checks covered History range selection, Compare scrubbing and Replay playback. No new Pixel or paired-cloud end-to-end test. No database migration or cloud deployment.
- Updated Android version, CI artifact name and admin template version default. Signed plain APK in build-out and the existing Drive file verified by name, MIME type and size (83,824,466 bytes). Local SHA-256: `169593aa62348a304c90a3c62968e47a25a2378a7d2208afdf9e795b8b759499`. Physical screenshots are under build-out/2.14.0-qa.

## 2026-11-13 · Android 2.15.0 (code 43) — Interactive 3D Zones

- Added a native rotatable greenhouse with two-finger zoom and pan, sensor selection, a fixed color legend for each metric and motion-aware transitions. Uses the selected floor plan and real sensor heights. Collecting phones edit mounting and greenhouse heights. Unknown legacy heights remain unset. A local estimate fades toward unmeasured areas. Visible markers show measurements.
- Added low-temperature, relative cold-spot and coverage suggestions. A recent outdoor forecast can flag a cooling risk. An indoor range requires three prior days with sufficiently spaced readings of the same sensor under similar outdoor conditions. Treat this as an observation from past conditions; moving a sensor can reduce comparability. No change to alarms, database schema or cloud services.
- Changed ZoneVolumeScreen, ZoneClimate, StageScreens, MainActivity, GreenhouseViewModel, CloudOnboardingScreen, Models, AppPreferencesStore and LiveWeatherProvider. Added climate and weather tests and exercised the native controls in StandaloneEditorTest. Updated Android and CI release metadata and the admin template version default.
- Verification: 114 JVM tests passed. Lint reported zero errors, 46 warnings and one hint. The Moto initially returned to Zones immediately because drawing a path invoked the screen dismissal callback. Corrected the call and added a regression assertion. Initial instrumented height/zoom checks needed to wait for accessibility updates. One earlier Compare scrub assertion also timed out. All three final API 35 tests passed together, covering rotation gestures, two-finger zoom, Fit, editing and saving height, legacy zero, portrait, repeated zone drags, Compare and Replay. Tested live readings, switching to humidity, Fit, opening and canceling height editing, closing and returning to Dashboard on the enrolled Moto. No actual mounting heights were assigned on that phone. Cross-device height sync, physical Pixel rendering, forecast performance across real nights and screen reader use on hardware remain unverified.
- Installable signed APK in build-out, 84,084,262 bytes. SHA-256 `f18e4a02de93c61ddb4c80ad879d7a7b21904a3b45818d202915e3261a14a899`. Existing Google Drive download replaced and verified by metadata and size. Screenshots under build-out/2.15.0-qa include the physical Moto and emulator fixture in both orientations.

## 2026-11-13 · Android 2.15.1 (code 44) — Visible heat map with unknown sensor heights

- Fixed an empty-looking 3D view when mapped sensors reported readings but lacked mounting heights. ZoneVolumeScreen uses SpatialInterpolator for a bounded, cached, footprint-clipped floor texture. Unset heights remain unknown. Known heights keep their existing air volumes, including in mixed installations. Both metrics color the markers.
- Changed ZoneVolumeScreen, StandaloneEditorTest, Android version metadata, CI artifact name and admin version default. No schema change or backend deployment.
- Tested 114 JVM cases, lint (0 errors, 46 warnings, one hint), configured APK assembly and signature verification. Both API 35 instrumentation tests initially encountered the Android notification permission prompt before reaching the fixture. After granting permission in the test emulator both passed, including pixel assertions for temperature and humidity with three fresh, height-unset viewer sensors and the mounted-sensor gesture/height regression. On the enrolled Moto G7 the upgrade displayed the projected heat map with live temperature and humidity and returned to Dashboard. The physical client phone was not tested. Screenshots are in build-out/2.15.1-qa.
- Plain signed APK in build-out and the stable Google Drive file. Drive name, MIME and size verified after upload (82,557,104 bytes). Local SHA-256 `68df2c94f5e54775305c32d17481f03b69a1f2052199eaa3783d3504986ab468`.

## 2026-11-13 · Android 2.15.2 (code 45) — Matching 2D and 3D map colors

- StageScreens and ZoneVolumeScreen share ZoneHeatScale, the floor texture renderer, neutral floor color and legend. Removed dynamic four-band coloring in live Zones and the per-night scale in ZoneInsights Replay. Known sensor heights still control 3D volumes. The two extra 2D metrics use temperature colors for dew point and a fixed 0–3 kPa legend for VPD.
- Updated Android release and CI/admin version metadata. StandaloneEditorTest verifies the four 2D legends, temperature midpoint, end clamping and separate humidity colors. All 114 JVM tests and four API 35 instrumentation tests passed, covering the new regression, viewer floor layer, saved drags and compare/replay. Lint reported zero errors, 46 warnings and one hint. Installed in place on the enrolled Moto G7. The live 59/60/71°F map showed the 40–90°F legend and both humidity views showed 35–100% with matching colors. Physical client phone not exercised. Screenshots are in build-out/2.15.2-qa.
- Signed plain APK in build-out and stable Drive download verified by name, MIME type and size (84,092,082 bytes). SHA-256 `82ce1dc18c12e150efc86aefa8f31fedca62503c52f15c259437d913ccbabfa0`. No database or backend deployment.

## 2026-11-13 · Android 2.15.3 (code 46) — Brighter heat-map temperatures

- Updated ZoneHeatScale temperature colors, used by Zones, the 3D greenhouse, Replay and their legends. The fixed 40–90°F scale progresses from dark blue to teal, amber, gold and pale yellow. Preserved distance-based estimate fading, humidity and VPD colors. Updated the Android version, CI artifact name and admin version default.
- StandaloneEditorTest checks increasing relative luminance at every whole degree and more than double the palette luminance at 71°F compared with 60°F. An existing pinch test initially read the previous accessibility value. It now waits for the update. All four final API 35 map, gesture and replay tests passed. All 114 JVM tests passed. Android lint reported 0 errors, 46 warnings and 1 hint.
- Installed the signed release on the enrolled Moto G7. Verified the 59/60°F and 71°F regions in both live views and saved screenshots under build-out/2.15.3-qa. The physical client phone was not tested.
- Verified APK signature and stable Drive download metadata (84,092,474 bytes). Local APK SHA-256 `cf7fa48f70d8897f6b6aff3cd966f6ee61651996bb3204ff28e6c6af076abe35`.

## 2026-11-13 · Android 2.16.0 (code 47) — Camera subscription test checkout and app name

- Added Google Play Billing 8.3 monthly offer lookup, Subscribe, Maybe later and restore after Free-account Live View denial. The sheet uses Play's price, waits for verification, and allows explicit streaming after dismissal. Added authenticated gateway methods, Play-catalog response and tester list stack parameter. The verifier enforces test purchase ownership, product/base plan and active expiration before acknowledgement. Admin Disabled and Complimentary policy continue to govern actual streams. No production subscriptions enabled.
- Renamed the Android app to Greenhouse Studio in the manifest, account screens and user-facing copy. Moved the small lowercase junecity.studio brand beside the version in General Settings. Updated CI artifact and version metadata.
- All 114 JVM and four API 35 camera/checkout tests passed. Android tests cover denied viewer → unavailable checkout → close, fixture price/actions, timed viewing and decoded frames after reopen. Lint reported 0 errors, 47 warnings and one hint. Backend suite initially lacked Python dependencies; after installing the declared runtime requirements and boto3, all 75 tests passed, including mock Play acknowledgement and rejection checks. Verified signed in-place installation, package label and Settings footer on the Moto G7.
- Google Play licensing, a real test payment, restore across physical phones, and production lifecycle notifications remain unverified. AWS CLI profiles require reauthentication. No backend or Play Console changes were deployed. Signed Drive APK verified by file metadata, 85,034,283 bytes, SHA-256 `9a2ce71533248c467a59538cff539f9d25e53ec6b3c7d08607a120a37e10d686`.

## 2026-11-13 · Android 2.17.0 (code 48) — Nighttime heating cost forecast

- Added a heating estimate to the Dashboard weather card and an entry from the seven-day forecast. The landscape forecast shows seven selectable nights, estimated full-night and eight-hour costs, a sensitivity range, mean outdoor temperature and a chart of interval cost and target-minus-outdoor temperature. The target defaults to 60°F. Enter the local variable price per kWh or therm on each device and greenhouse.
- NightHeating, HeatingStore, NightHeatingDialog, Models, LiveWeatherProvider, GreenhouseViewModel, MainActivity, DashboardScreen and ForecastDialog implement the model and UI. Updated Android, CI artifact and admin template version metadata. Existing Android sensor collection and alert cadence are reused. No backend deployment or database migration.
- Heat demand integrates only positive deficits with actual elapsed time. Geometry and assumed plastic cover losses initialize the absolute coefficient. The range varies transmission and infiltration, and for therms, useful heat delivery. Electricity assumes resistance-equivalent heat. The default cover and delivery scenarios are illustrative, without greenhouse-specific calibration. See [Purdue's greenhouse heating guide](https://www.purdue.edu/hla/sites/cea/wp-content/uploads/sites/15/2019/03/CEA-11.pdf) and the [hourly weather and solar data specification](https://open-meteo.com/en/docs).
- Indoor observations come from currently assigned sensors in fifteen-minute bins, equally weighted by sensor. Historical outdoor values are modeled weather at the configured ZIP. Rates require adjacent bins with the same sensors. Similar-night predictions require two nights with outdoor means within 5°F of the forecast. Target stability uses a ±2°F band. A sensor reassignment cannot be dated from older SQLite readings. Remote history depends on the server snapshot. Price settings and the derived thermal cache are device-local.
- Verified 120 JVM tests, including six new regressions for hourly deficits, partial hours, the DST transition, seven nights, missing data, physical dimensions, unit conversion and nighttime history. Android lint reported zero errors, 49 warnings and one hint. Two API 35 instrumented tests passed, including editing and saving a target, recalculating fixture costs and retaining forecast alert delivery. Early instrumentation attempts raced Android accessibility updates; the final test uses the Compose test rule. Physical review identified low contrast on the night selectors; corrected with the app's charcoal and amber palette.
- Moto G7 in-place upgrade verified the heating shortcut, seven-night forecast, price/unit editor and a measured overnight profile. The initial background history cache was written. Returned the Moto to Dashboard with its price unset. Repeated unattended overnight updates, cross-phone results and actual billing accuracy remain unverified. Screenshots are under build-out/2.17.0-qa.
- Signed plain APK in build-out and the existing Drive download, verified by metadata and size (85,358,515 bytes). Local SHA-256 is `9a9acb84c10c9163a6d6fcf67bc5f17e211c38f05c79f790ad1e004cc4133a4d`.

## 2026-11-13 · Greenhouse Studio 2.17.1 (49)
- Added Energy beside Dashboard with working forecast shortcuts and Back navigation. New enrollments receive a skippable portrait Quick Start for single-phone monitoring or pairing. Collectors can enter a ZIP, footprint, optional peak height, Govee key and energy rate. Existing enrollments and restored server plans retain their setup.
- Replaced the manual energy target with a typical observed nighttime temperature. Five consecutive quarter-hour bins with the same sensors must stay within a 2°F band, drift at most 1°F overall and stay at least 2°F warmer than outside. Use the median across up to seven qualifying nights from available recent history. No stable observation means no dollar forecast. Existing prices and units carry forward.
- Verified 121 passing JVM tests, lint (0 errors, 51 warnings, 1 hint), signed ARM APK assembly and signature. Three instrumented cases passed on a clean API 35 emulator: Quick Start input validation, standalone collection/reopen with a fixture provider, and learned-temperature costs with rate edits. Repeated the physical Moto launch after its launcher briefly remained foreground following install. Opened Energy, Settings and Dashboard on the enrolled Moto and captured build-out/2.17.1-qa/moto-energy.png. A full live new-account signup, fresh hardware pairing and validation against a metered bill were not tested.
- Plain APK in build-out/Greenhouse Studio 2.17.1.apk and on the existing Drive download. Drive filename, MIME and byte size verified (85,375,743 bytes); local SHA-256 76912a30d48ff1f5acd1ff108286ad1f94191bff05f7f638c7fb83f3438b5fe1. No AWS deployment or data migration.

## 2026-11-13 · Greenhouse Studio 2.18.0 (50)
- Increased collector/standalone retention from 30 to 180 UTC dates. Upgraded SQLite v2 to v3 in place and backfilled a daily index from existing raw readings. History offers six-hour through six-month ranges. Long ranges use one real closing observation per sensor per UTC day, preserve gaps, and open the selected day’s locally available detail. Temperature, humidity, VPD and dew point share the range selector.
- Updated HistoryStore, Models, AppPreferencesStore, GreenhouseViewModel, MainActivity, StageScreens, SensorTrendChart, GreenhouseBackupStore, AuthenticatedCloudGateway, StandaloneEditorTest and release version metadata. Synced viewer archives merge and deduplicate readings in an enrollment/greenhouse-specific file. Existing server snapshots remain compatible. Large payload retries reduce recent raw detail and can omit daily summaries at the transport limit. Previously purged readings require a surviving backup. No backend deployment.
- Passed 121 JVM tests, lint (0 errors, 52 warnings, 1 hint), and 11 API 35 instrumented tests covering a 145-day-old observation, expiry at 181 days, migration, sync/reopen, history range and day navigation, payload retry and backup/restore. The initial UI regression exposed a blank chart for an empty range; returning an empty axis restored the empty-state message and the rerun passed. Moto G7 in-place install verified schema v3 and preserved the 6,417 observations inspected across three UTC dates. No second physical phone or elapsed six-month run.
- Published the plain APK to build-out and the existing Drive download. APK signing certificate matches 2.17.1. Drive readback verified filename and byte size (85,468,227). Local SHA-256: 72dbe4c6cbe056bbe2734922d2f27969b2a6b435e7a582999b6d4b7d5789706f.

## 2026-11-13 · Greenhouse Studio 2.19.0 (51)
- Added automatic residential fuel pricing for electric, natural gas, propane and wood. The latest available state price, or U.S. average, includes its EIA publication period. New FuelPrices and bundled fuel-prices.json use EIA Electric Power Monthly, residential natural gas and propane price tables, and annual residential wood prices from SEDS. Natural gas converts $/Mcf to $/therm. Wood uses heat content instead of assuming one price per cord. Quick Start and Energy now ask only for fuel.
- Added StationWeather and extended LiveWeatherProvider, Models, GreenhouseViewModel, HeatingStore, NightHeating, NightHeatingContent and Dashboard's energy summary. Use the learned indoor baseline and hourly outdoor forecast, then revise elapsed periods with nearby NWS station measurements where available. Energy shows observation coverage, last completed night and a model-dependent cost range. Regional price and efficiency assumptions can differ from a household's actual costs. No AWS deployment or database migration.
- Passed 125 JVM tests after correcting a floating-point test assertion to use a tolerance. Android lint reported 0 errors, 54 warnings and 1 hint. Three API 35 emulator instrumentation tests passed covering Quick Start, changing/persisting fuel, actual EIA prices for CT and the U.S. for all four fuels, a real ZIP-based NWS observation and seven complete forecast nights. The physical Moto accepted the in-place signed upgrade. No metered fuel, multi-night field or billing comparison.
- APK in build-out and existing Drive file updated, with filename and 85,518,388-byte size verified on readback. APK signing certificate matches 2.18.0. SHA-256: 0009c987e29cf23d0162022b971a4b631e8723de6a9541638aaa45ce54c3672e.

## 2026-11-13 · Greenhouse Studio 2.20.0 (52)
- Added Settings → Energy with monthly estimates, recorded-night coverage, expandable original/latest nightly costs, training sample dates/counts and a plain-language explanation. New EnergySettings and EnergyArchive retain cost records per enrollment, greenhouse and ZIP in a new SQLite database. Each night belongs to its local sunset month; missing nights and expired forecasts are identified separately from completed estimates.
- Updated HeatingStore, NightHeating, NightHeatingContent, MainActivity, GreenhouseViewModel and StageScreens. Save first forecast and latest estimate separately, preserve historical fuel/rate/geometry assumptions, refresh completed-night weather only when observation coverage improves, and reject older writes. Foreground and scheduled work persist training and estimates. Viewer background work uses the same isolated history suffix as the view model. Ninety days of temperature samples support up to thirty qualifying nights in the learned baseline. Costs remain heat-loss estimates; stored training and costs currently stay on this installation and are outside the existing CustomerBackup export/cloud snapshots.
- Tests passed: 126 JVM tests, Android lint (0 errors, 56 warnings, 1 hint), four API 35 instrumented cases covering Quick Start, fuel controls, live four-fuel pricing/weather, original forecast/revised cost, prior month, scope/ZIP isolation, duplicate and older requests, and reopen. Added retention/deduplication/house-isolation assertions and reran the final storage/UI test successfully. Two initial live EIA checks timed out at eight seconds; host verified the electricity table took 10.9 seconds. Extended only the EIA read timeout to 25 seconds; live Android rerun passed. Moto signed upgrade and actual Settings → Energy navigation passed, with screenshot in build-out/2.20.0-qa. No live billing comparison, elapsed-month run or second physical phone.
- Updated AGENTS, release metadata and tests together. No backend deployment. Plain APK in build-out and existing Drive file, verified name/MIME/85,604,408-byte size. Same APK signing certificate as 2.19.0. SHA-256: c2857d150d9f05a448c05a1d7e3c36073c477f7ae6ef9138962ccd15658a81d2.

## 2026-11-14 · Greenhouse Studio 2.21.0 (53)
- Added Bluetooth discovery for Shelly BLU H&T ZB (SBHT-203C) and BLU H&T Display ZB (SBHT-103C) under Devices alongside Govee. Explicitly enroll individual sensors into the active greenhouse. Inventory persistence, Android permissions, provider coexistence, local history, alert evaluation and server snapshot support use the existing data paths. The latest Display light category is visible in Devices and 3D sensor details. Light history and encrypted Shelly broadcasts are unsupported.
- SensorPlacement assigns distinct initial positions and preserves existing coordinates and heights across additions. High-density 3D views retain all probes and label the selected one. Changed GreenhouseViewModel, CurrentSensorStore, CloudHeartbeatService, SensorSyncWorker, Models, MainActivity, DashboardScreen, StageScreens and ZoneVolumeScreen. Updated Android version and existing version checks. No database migration or infrastructure deployment.
- Passed 130 JVM tests, lint (0 errors, 57 warnings, 1 hint), signed Android assembly and six targeted API 35 tests. Two virtual radios drove the actual Android BLE scanner, service data, scan response, and Display light readout. The fixture is scripts/shelly-radio-fixture.py. Other tests cover Devices, standalone Govee coexistence, 50 simulated Shellys plus a Govee, inventory reload, 3D mounting/backup and gestures. An initial Settings regression missed a floor-plan tap around rotation and passed on rerun. A 90-second Devices scan on the physical Moto found no nearby matching advertisements. Two actual Shellys, 50 physical radios, long-duration collection and a two-phone light readback remain field checks.
- Moto G7 accepted the in-place signed upgrade, displayed its existing sensor readings, opened the History selector and rendered the 180-day axis. This verifies range selection with retained data, not six full months of existing measurements. The plain APK in build-out and on the existing Drive item is 85,751,904 bytes; the Drive filename, MIME and size were checked after upload. The 2.21.0 APK signing certificate matches 2.20.0. Local SHA-256 c9832e38c1f1b895df9708ede7b1c4aaf0254bdc11dd42ffff801d27e409c647.

## 2026-11-14 · Greenhouse Studio 2.21.1 (54)
- Added manual Shelly Bluetooth address entry alongside nearby discovery in ShellyConnections. Choose the model, paste its address and save it to the selected greenhouse. Duplicate additions are blocked. A pending sensor appears in Devices while it waits for its first reading.
- Devices offers Edit for both providers, with a label field and confirmed removal, plus an Add back list. CurrentSensorStore persists labels and removed registrations, CollectReadings skips excluded devices before querying Govee, and foreground/background merges respect changes during discovery. Retained history, sensor IDs, and positions survive removal. Collector backups and cloud snapshots include the management metadata. Heartbeat publication responds to label or inventory changes. No infrastructure deployment or SQLite migration.
- 132 JVM tests passed. All 12 targeted API 35 Android tests passed across two runs, including backup restore, mixed 50-Shelly inventory, nearby and manual enrollment, label editing, canceled and confirmed removal, add-back and both virtual Bluetooth models. An initial compact-layout manual-save test failed; anchored Save in the dialog footer, waited for input acknowledgment and verified the corrected flow. Lint had zero errors, 59 warnings and one hint. D8 emitted Kotlin metadata warnings; assembly, signing verification and in-place install passed.
- The Moto received real H&T readings and persisted history. On the final build, Devices showed existing Govees with Edit, the enrolled H&T, and the manual Display form. Left the actual second sensor for manual addition. Physical Display light and second-phone sync remain unverified. Plain signed APK in build-out and on the existing Drive item; Drive name/MIME/85,852,096-byte size confirmed. SHA-256 8e247ba3db5eca47f856cff331abb9767efb475f46b206a10f100fa945580159.


## 2026-11-14 · Greenhouse Studio 2.22.0 (55)
- Added collector-side sensor measurements in Devices and Edit layout. Enter height above ground and offsets from two section edges, or triangulate a position from two top-corner floor distances. A numbered overhead diagram shows straight-line floor distances to all outside and reentrant corners. Impossible measurements cannot be saved.
- Edit layout → Roof heights and Zones → 3D view → Set height support different peak heights for the crossbar and stem. Legacy T/L configurations inherit the crossbar height. Existing settings, snapshots and customer backup share the optional attachedHeight field. No database or AWS deployment.
- NightHeating uses each section’s area and peak height for estimated heated volume and exposed walls, including the step at the connected wall. Existing assumptions for eaves, roof area, air exchange and delivery efficiency still apply. Unit tests cover both taller-section arrangements, shared wall exclusion, inherited height, and corner measurements.
- Passed 134 JVM tests and five final API 35 instrumentation cases for measurement editing/storage, mounted and unmounted 3D rendering, preset persistence and repeat Zone dragging. Initial combined runs encountered an orientation timing failure in the drag test and a stale accessibility click in the preset test. The drag test waits for stable landscape bounds and committed placement; UI click retries only when Android rejects the action. Android lint reported zero errors. Physical Moto G7 accepted the in-place update and opened both the two-peak editor and an existing sensor’s Position screen. No actual roof or sensor measurements were entered on the owner's phone. Physical second-phone synchronization and energy estimates against utility usage remain unverified.
- Plain APK in build-out and existing Drive download. APK signer matches 2.21.1; Drive readback verified filename, MIME and 86,038,116-byte size. Local SHA-256 26eaaf391d213e0974d122f904fe7caa9ee4a2c93a4027f7fa3e4061baeebf8b.

## 2026-11-14 · Greenhouse Studio 2.23.0 (56)
- On the collecting phone, select a sensor, drag it onto its greenhouse outline, choose Lower or Upper and optionally enter one horizontal measurement from the highlighted nearest corner. Dragging supplies the bearing; the distance sets the radius. The reference can be a reentrant corner of a T. A circular plan measures from its center. Invalid refinements keep Save disabled. The previous precise floor and mounting-height editor remains under Exact measurements.
- The optional level travels with sensor coordinates in existing greenhouse preferences, backups and snapshots. For the 3D view the estimated mount is one quarter or three quarters of the peak height of the section containing the sensor. Exact mounts, including zero, remain available. No cloud or database migration.
- 137 JVM tests passed; four API 35 tests exercised a taller T stem with a 2.5-ft refinement, the exact-measurement round trip, traced triangle placement and repeat drags after reopen. Triangle testing exposed a redundant closing-wall vertex under batched touch input. The editor consumes historical samples and removes collinear closure points. A subsequent timing failure in the Lower-selection test was corrected by waiting for its visible height estimate before saving. The four-case suite and a separate repeat of triangle placement passed. Android lint reported zero errors.
- Version 2.23.0 installed in place on the Moto G7. Verified Devices → Position displayed the enrolled sensor, map, two height choices and corner-distance field. Actual sensor measurements were left to the owner. Live second-phone synchronization remains unverified. The plain APK in build-out is 86,154,168 bytes, SHA-256 9ac042832964fc0342dc77de32028288fb703e17c24b9bb8c167c80dc1a83303.

## 2026-11-14 · Greenhouse Studio 2.23.1 (57)
- Added per-sensor battery to Dashboard and Settings → Devices on collectors and paired viewers. ShellyBeacon decodes 0x01 (0–100%) and 0x15 (reported low). SensorProvider passes optional percentages through to the shared model. Missing and invalid measurements remain unavailable, including existing H5179 readings. Devices identifies stale battery values as last readings. The dashboard omits unavailable values. A fresh low flag or level of 20% or less is labeled Low and shown in amber.
- CurrentSensorStore uses the existing inventory/backup codec for sensor battery metadata. No database migration, extra radio scans, cloud deployment or extra requests. Govee state fetching and phone heartbeat battery are unchanged.
- 138 JVM tests passed and three API 35 instrumentation tests passed (mixed fleet persistence, server snapshot rendered in the viewer dashboard, backup restore). Lint reported zero errors, 59 warnings and one hint. The physical Moto G7 accepted the signed upgrade and showed 100% for a real Shelly H&T and Unavailable for the H5179s. The Display low flag was exercised with fixtures. A live second physical viewer was not available.
- Plain ARM APK in build-out and the existing Google Drive download. Matching signing identity and Drive metadata checked. Size 84,168,795 bytes, SHA-256 683b79119875f1a7ea29b5096f7e796758a276617a73d85a36327cd3b25c9121.

## 2026-11-14 · Greenhouse Studio 2.24.0 (58)
- Zones → 3D view → Place sensor supports tap or drag onto the saved floor footprint, including an enrolled sensor without a current reading or existing position. The editor projects the touch onto the floor using the current camera angle, zoom and pan. Select Lower or Upper to preview the mount relative to the local roof, or keep an existing measured height. Save commits through the established greenhouse preferences and snapshot path.
- 138 JVM tests and three API 35 Android tests passed. A real touch gesture placed an offline sensor in the taller T stem, persisted an Upper mount at 9 ft in a 12-ft section, rejected a drop outside the T and verified cancel retained the saved point. Also exercised viewer heat maps and the existing gestures/height flow. Lint reported 0 errors, 59 warnings and 1 hint. On the Moto G7, opened the editor on its 256 sq ft greenhouse with a real sensor. Live synchronization to a second physical phone remains unverified.
- Signed in-place Moto upgrade and Drive metadata verified. Build-out APK is 86,242,920 bytes, SHA-256 a191f5d9c9f4845bdb6d7b1a082e574dd168dd99bcc619fa7541ff42479dc61c.

## 2026-11-14 · Greenhouse Studio 2.24.1 (59)
- Dashboard and Devices now display nearby Govee H5179 battery reports on collecting and paired viewing phones. The collector checks periodically when Bluetooth scanning is permitted. Unique address matches work automatically. Expand a Govee in Devices and choose Find Bluetooth battery to grant permission or link a radio explicitly. Missing, zero and older battery observations remain distinct. Temperature/humidity history, alerts and connection status continue using the existing Govee source.
- Added regression coverage for both published H5179 layouts, unknown packets, ambiguous identities, removed/unrelated sensors, retention across cloud refresh and rendering a Govee level from the server snapshot. Decoder reference: https://github.com/Bluetooth-Devices/govee-ble/blob/main/src/govee_ble/parser.py
- 140 JVM tests and three API 35 instrumentation cases passed. Virtual Android BLE advertisements reported 84% and 17%. Re-ran the radio test with the checked-in fixture. Lint reported 0 errors, 59 warnings and 1 hint. Physical H5179 reception and end-to-end sync between two real phones remain unverified.
- Built the plain ARM APK in build-out and verified its signing certificate matched 2.24.0. Existing Google Drive file updated and its name, Android MIME and 84,333,100-byte size checked. SHA-256 555f4b78f98fb9c9c1bed84a0d1c1194f052055e59d40abae584d4c80693eb6a.

## 2026-11-14 · Greenhouse Studio 2.25.0 (60)
- Dashboard → FAN supports independent Off, Low, Medium and High scenarios for two circulation fans. Tap Set direction, place the fan on the saved footprint, and tap its aim. Arrows follow physical floor-plan proportions; angles use plan top as zero. Apply and Save setup persist on the collecting phone. Paired viewers can explore a temporary scenario. HEAT opens Energy and COOL opens temperature Zones.
- High-speed reference capacity across both fans is 2 CFM/sq ft (https://ipm.cahnr.uconn.edu/horizontal-air-flow-systems/). Scenario assumptions include equal fan capacity, 50%/75% lower settings, a 12-inch circular outlet and standard air density. The panel reports estimated outlet speed/pressure, combined flow and theoretical internal circulation based on both section heights. Arrow direction records orientation; there is no hardware control or local wind-field measurement.
- 143 JVM tests passed. One API 35 Android regression opened FAN, changed speed, placed and aimed a fan, saved, round-tripped preferences and checked house isolation and legacy defaults. Lint: 0 errors, 59 warnings and 1 hint. Physical Moto G7 upgraded in place, opened the direction editor and returned to Dashboard. Live velocity and physical viewer sync were not tested.
- Plain signed ARM APK in build-out and existing Drive download. Verified certificate continuity and Drive name, MIME and size (86,515,232 bytes). SHA-256 55b8f156dba290eba907dfd6e04c962f589c33b9f44a156479ee0b3ad5912972.

## 2026-11-14 · Greenhouse Studio 2.26.0 (61)
- Added animated, separately colored fan rotors and traveling direction arrows to the 3D greenhouse in ZoneVolumeScreen and VolumeFans. The overlay follows rotate, zoom and pan. Fans can be hidden, Off stops each fan, and reduced-motion settings suppress animation. Symbols project onto the floor because fan mount heights are unknown.
- FanAirflow and FanAirflowDialog now report the estimated momentum and bearing of the combined outlet streams, each fan’s straight-line distance to the first wall and whether its aim passes through the T/L junction. Speeds feed outlet velocity, pressure, momentum and total internal circulation. Actual downstream wind speeds, thermal effects and fan electricity consumption need separate observations.
- FanAirflowTest and StandaloneEditorTest cover opposed and unequal speeds, intersecting headings, concave and circular footprints, saved bearings, moving/stationary pixels, hide/show and persistence. Passed 145 JVM tests, four API 35 instrumentation tests and lint with zero errors (59 warnings, one hint). The Moto G7 accepted the in-place upgrade and showed Low at 9° and Low at 174° for its saved fans. Hardware calibration and a second live viewer were not tested.
- Built the signed plain ARM APK in build-out, verified the previous signer and updated the existing Drive download (86,598,612 bytes, SHA-256 4c81dbb4773ce0aef28dfbfb5d2d5ad399ac33a7906778bf0baaaebe59076a39). No backend deployment or database migration.

## 2026-11-14 · Greenhouse Studio 2.26.1 (62)
- Raised the 3D fan symbols and discharge arrows to the requested 5 ft mount and added a vertical floor reference at each fan. The live 2D Zones plan now shows the same positions, speed-dependent blades, colors and headings. Sensor drag gestures and the metric legend remain available. Current fan settings are excluded from historical Replay.
- Updated VolumeFans, ZoneVolumeScreen, StageScreens, Android version metadata and StandaloneEditorTest. The flat-map regression checks rendered hub colors at the saved coordinates. Its first run captured an orientation transition. After waiting for the landscape render, all three selected API 35 tests passed, including motion/Off, map legends and 3D gestures. 145 JVM tests passed. Lint reported zero errors, 59 warnings and one hint.
- Verified signer and upgraded the enrolled Moto G7 in place. Captured the live 2D and 3D maps with both saved fan directions, checked the 5 ft menu label, and returned to Dashboard. No physical second viewer or wind measurements were tested. Plain ARM APK in build-out, 84,398,171 bytes, SHA-256 ebdec39e35b873536dc215a515175466b518ce065157412fb835b25179e64355.

## 2026-11-14 · Greenhouse Studio 2.27.0 (63)
- Added independent, editable fan mounting heights and numeric horizontal bearings. Edit either fan from Dashboard → FAN → Edit height & direction or on a collecting phone from Zones → 3D view → Fans → Edit Fan. Enter a height above the floor and a direction in degrees clockwise from plan top, or tap the existing floor plan to place and aim. Invalid heights and headings show the permitted range. A full turn is saved as 0°. The chart, calculation and arrow all read the saved direction.
- Updated FanAirflow, AppPreferencesStore, FanAirflowDialog, VolumeFans, ZoneVolumeScreen, version metadata and StandaloneEditorTest. Legacy placements retain the previous 5 ft mounting height. No backend change.
- Passed 145 JVM tests and four Android API 35 tests. Verified entry by touch and by number, invalid ranges, separate fan/house settings, encoded restore, old preferences without height, fixed 2D hub locations, animated/Off overlays and a portrait 3D edit in the taller T section. The initial UI test sent input to a label. It passed after targeting its editable parent. Lint reported 0 errors, 59 warnings and 1 hint. Physical two-phone synchronization was not exercised.
- Verified signer and performed an in-place Moto G7 upgrade. Plain APK in build-out is 86,686,144 bytes. SHA-256 767e4d126625afbcc76b1bc5edab445ba24bc9a0c2ead006efc6b50cb7c0341d.

## 2026-11-15 · Greenhouse Studio 2.28.0 (64) — Camera recordings

- Replaced camera library placeholders with short clips, a five-minute foreground timelapse, dated local playback with seek controls, and confirmed deletion. Capture reuses the current camera session. Leaving the camera cancels an unfinished capture. Standalone setup explains how pairing a second phone enables camera features.
- Added optional one-minute cloud clips and seven-day shared playback with a separately verified Google Play monthly product. Server uploads and client playback use short-lived signed URLs in a private, greenhouse-scoped S3 prefix. Failed uploads remain available for retry. Upload limits are 8 MiB per clip and 24 authorizations per account per UTC day.
- Passed 145 JVM tests and 80 backend tests, including product isolation, revocation, foreign greenhouse denial, retention and quota. Five Android instrumentation cases passed on the final ARM APK with API 35 emulated cameras. The new library test recorded and decoded two real MP4 files from emulator camera frames and exercised playback, deletion and enrollment/house isolation. The WebRTC fixture delivered a decoded bitmap and reconnected after reopening. Android lint returned zero errors and cfn-lint validated the template. The first instrumentation attempt used an AVD without a front camera. The final tests used a front-camera AVD and Compose UI actions.
- Published the signed ARM APK in build-out and replaced the existing Drive download. Verified signer continuity, Drive name, MIME and size (84,627,543 bytes). SHA-256 616c4199208d8ea8552ee8d19c53aaf75e80c01cb8af4c24ec568eaa190685fb. No physical handset was attached. Cloud tests used service doubles. Production Google Play setup, a live S3 round trip and two-phone field verification remain pending.

## 2026-11-15 · Greenhouse Studio 2.28.1 (65) — Sensor colors and reading panels

- Preserved existing zone sensor colors and used the same sensor ID mapping for History, Compare, Replay and the overnight summary. History uses the current display name when available, with the last historical name for a removed sensor. Reading cards share an accent stripe and right-aligned metric value. The History range control and Zones actions have visible button outlines. A compact menu keeps all three Zones actions reachable on smaller screens.
- 145 JVM tests passed and Android lint reported zero errors. Tested the signed ARM APK on API 35. Three instrumentation cases passed, covering four rendered traces and sensor lists in different orders, humidity values, the compact action menu, Compare, Replay, history ranges and day drilldown. An initial color test sampled the outgoing screen during navigation. A compare scrub also intermittently read inconsistent selection state. The final tests wait for the screen transition and Compare reads one cursor value for the frame.
- Android screenshots with fixture readings are in build-out/2.28.1-qa. No physical phone was connected. Signed APK in build-out and bytes on the existing Drive download verified by size (87,029,396 bytes). Local SHA-256 ceeed1010655f115ad6c85d8fa6039d1693e77a11632768dcc0f80bf2c2d31f6.

## 2026-11-15 · Greenhouse Studio 2.28.2 (66) — Permanently remove and re-add sensors

- Added named confirmation for forgetting an active or archived sensor on the collector. Clears its registration details, custom label, zone, map placement and alert state while preserving past measurements. Temporary removal and Add back remain available.
- Foreground and background Govee discovery exclude forgotten devices until the user selects one from the account under Add a Govee sensor again. Shelly sensors use normal Bluetooth enrollment. Backup and snapshot metadata carry Govee exclusions without a schema migration.
- 145 JVM tests passed, lint returned zero errors, and nine API 35 backup tests passed. The Devices cancel/confirm and clean enrollment UI test passed on a fresh emulator profile after dismissing Android’s first-use immersive prompt. No physical handsets, live provider rediscovery or two-phone propagation were tested.
- Verified signer continuity and published the plain APK to build-out and the stable Drive link. Drive metadata matched the local size of 87,125,728 bytes. Local SHA-256 7dc04f32c60ad9335477f3f92aee4a9f70354d47f4b30c68f77b7d1f86612fd2.

## 2026-11-15 · Greenhouse Studio 2.29.0 (67) — Daytime water storage

- Open Energy → Water storage to enter US gallons, choose a nearby sensor or the greenhouse average, and compare tonight’s heating cost with and without water storage. Daylight energy escaping, stored heat at sunset and heat delivered during heating demand are shown separately. The calculation reports sampled daylight coverage and exposes its passive heat-exchange assumptions under How this works.
- Added WaterHeat and WaterHeatDialog, connected them to NightHeatingContent, and scoped the inputs through HeatingStore. WaterHeatTest covers thermal bounds and behavior. HeatingForecastTest covers the actual Android screen, scenario editing, save, reopen and greenhouse isolation.
- 149 JVM tests and three API 35 heating tests passed. Android lint reported zero errors. Checked the Android screenshot in build-out/2.29.0-qa/water-storage.png with fixture readings. Physical greenhouse savings and device behavior were not measured.
- Signed APK updated in build-out and on the existing Drive download. Uploaded size matched 87,240,948 bytes. Local SHA-256 4fc4e3560792995f74110aa21fbd610d1709092b6b35037300864de34dd46423.

## 2026-11-15 · Greenhouse Studio 2.30.0 (68) — Server health and sensor colors

- The shared header shows greenhouse-phone battery, network transport and signal strength when available. Tap it for charging status and report time. Standalone uses its own phone. A viewer uses the selected server snapshot and labels older reports. Refresh follows the existing snapshot interval. No new network request, permission or infrastructure service.
- Added persistent sensor color assignments with a legacy four-color starting palette, additional accents and backup/restore. Dashboard labels, Devices, Zones markers and rows, History, Compare and Replay use the same identities. Temperature and humidity retain their own heat gradients.
- 150 JVM tests passed, including a 50-sensor rendered-color uniqueness and stability check. Eleven API 35 instrumentation tests passed, including a server report with a different viewer battery/network, tap-through, sensor membership and snapshot restore, Zones/History rendered colors and nine customer-backup cases. Lint returned zero errors. Screenshots with fixtures in build-out/2.30.0-qa. Physical two-phone delivery and carrier-specific signal availability remain unverified.
- Verified the existing signing certificate and uploaded the plain configured APK to the existing Drive link. Verified uploaded size of 87,361,368 bytes against local file. Local SHA-256 55422cd7a0bc7010728abb93cd4bac452c42c16cabee06fd624627be2ecf7589.

## 2026-11-15 · Greenhouse Studio 2.30.1 (69) — Notification tray icon

- Added a monochrome glasshouse with wireless arcs to sensor, forecast and cloud alerts and ongoing monitoring and camera service notifications. Updated the existing forecast delivery test to check the posted icon.
- Passed 150 JVM tests and Android lint (0 errors). The forecast test skipped on the enrolled emulator profile, then passed on an isolated API 35 profile. The owner’s physical tray was not observed.
- Verified APK signature and stable Drive metadata for the 84,808,516-byte configured APK. SHA-256 8fc5301bf1245d2da6cb281445d6ed58e143d794fb3c76d226fa185ebe6b9dfd.

## 2026-11-15 — Greenhouse Studio 2.31.0 (70)
- Added an observed light timeline under Temperature History and a first-hour response chart for each sustained morning brightening or evening dimming. Each greenhouse can use any enrolled Shelly Display as the light reference. Missing intervals stay blank. Daily closing measurements are unsuitable for reconstructing light cycles, so month views use the existing raw-day drilldown.
- Added a quiet evening cold watch with the existing temperature alarm preferences and snooze. Comparison uses distinct prior dates, starting indoor and station temperatures within 3°F and at least 55 minutes of continuous first-hour observations. A watch requires a fresh dimming event and historical crossings on at least two thirds of three or more comparable evenings. Sampling, network coverage and Android notification permissions affect availability.
- HistoryStore migrates SQLite schema 3 to 4. Optional light values travel in the existing bounded greenhouse snapshots and in GHBACK03 full backups. GHBACK01/02 remain readable. No AWS changes.
- Passed 154 JVM tests and 13 API 35 instrumentation tests covering History touch navigation, migration and snapshot restore, full backup/recovery including previous formats, and an actual posted notification using fixture history/weather with snooze, deduplication and house isolation. An initial UI run in a secondary emulator user hit WorkManager startup before rendering. The final UI tests passed on the primary emulator profile; the backup/notification tests passed separately. Lint: zero errors, 68 warnings, one hint. No physical handset attached. Field accuracy and cross-phone radio delivery remain unverified.
- Signed configured APK in build-out/Greenhouse Studio 2.31.0.apk. Google Drive stable file updated and verified at 85,534,925 bytes. SHA-256 4e7dd6c86a428bbc740658f8172e36b189af597dcfb4327f4d659368631abe97. Emulator screenshots under build-out/2.31.0-qa/.

## 2026-11-15 — Greenhouse Studio 2.32.0 (71)

- Added generic BLE Environmental Sensing thermometers to Settings → Devices on the collector. Scan nearby or enter the address. Enrollment checks for readable standard temperature (2A6E) and humidity (2A6F) characteristics on service 181A. Server monitoring and foreground standalone collection feed the existing history and alerts. Stable addresses and readable characteristics are required. Proprietary and broadcast-only formats need a matching provider.
- Added a resizable home-screen climate widget. Each instance stores its greenhouse, optional sensor, measurement selection and temperature unit. Existing device and greenhouse scope controls visibility. The timestamp accompanies saved measurements. A widget adds no independent radio or cloud polling.
- 157 JVM tests passed. Four API 35 instrumentation cases passed, including two GATT connections to a virtual thermometer, collector persistence, mixed-provider membership and the configured Android widget rendering 20°C / 51% RH and clearing on sign-out. The reproducible virtual peripheral is in scripts/environmental-radio-fixture.py. Android lint completed with zero errors. Live third-party hardware, launcher differences and physical server-to-client transfer remain unverified.
- Signed configured APK in build-out/Greenhouse Studio 2.32.0.apk, 85,241,111 bytes. Signature verified and stable Drive metadata checked after publication. SHA-256 8d55e35e9c721c868e86baf23ea8e0b8f570b92ced201d81192957f04fbd7cca.

## 2026-11-15 · 2.32.1 (72) — Client home-screen widgets

- Updated ClimateWidget and WidgetSettingsActivity. Signed-in clients can save a widget in standalone mode or while awaiting a paired server's first sync. Current greenhouse is the default. A change of source shows that greenhouse’s average and preserves metric and temperature-unit preferences. Existing source-specific selections are retained for the original source.
- Android debug build, 157 JVM tests and lint (zero errors) passed. Two API 35 EnvironmentalRadioTest widget-host cases covered local sensor selection, setup before sync, first reading, switching sources, tenant isolation and sign-out. No physical handset was connected. No backend or database migration.
- Delivered the signed plain APK in build-out and updated the existing Drive download. Size 87,787,663 bytes, SHA-256 6f07f4b94939cf4bd4c8578ded202f381bc3abcdcd012112157661ef8a20736a.

## 2026-11-15 — Client widgets and server version management (2.33.0, build 73)
- Settings → Display adds launcher pinning for standalone and paired installations, including before server readings arrive. Supported launchers show a placement confirmation. Other launchers use their Widgets picker.
- The selected server’s health snapshot carries its app version, and the dashboard can flag a mismatch. Connectivity and Manage Devices show versions from the account device inventory. Earlier servers that reported only version names are compared numerically when available.
- A client can request an update separately for each eligible older server. The backend checks tenant, account, role, authorization, suspension and installed build. Requests expire after seven days. The server receives the notice on a successful heartbeat. The user opens the release page and approves installation locally.
- Verified 158 JVM tests, 81 backend tests with AWS mocks and four API 35 emulator tests covering standalone and paired widget data, pin callback, snapshot mismatch display and update notifications. Android lint reported zero errors. The signed ARM APK is 85,072,962 bytes, SHA-256 `33b716e19789c00b16216be2a37e28c415b64d869b4c5c7593dade6a858cd2dc`. Existing Drive file updated and size verified.
- Deployment of the application API and live multi-phone update delivery are pending renewed AWS credentials. No infrastructure or schema migration. Build 73 is the first receiver for future update requests. Phones on earlier builds install this APK manually.

## 2026-11-15 — Greenhouse Studio 2.33.1 (74) · Cellular and server status
- Settings labels the viewer's current network as This phone. The greenhouse card shows online, offline, waiting for its first heartbeat, or status unavailable after a failed inventory check. A known last heartbeat is shown in the phone's local time. Pairing actions and the remote health badge on the dashboard are preserved.
- Changed MainActivity, Providers, PhoneHealthBadge, DashboardScreen, CloudDeviceManagementPanel, StandaloneEditorTest and the app version. No backend deployment required.
- 158 JVM tests passed. Three Android API 35 tests passed, including emulator Wi-Fi → cellular → Wi-Fi, server heartbeat states with a cellular client, and remote battery/signal details. The first fixture stacked both heartbeat labels in a Box, hiding the title; reran in the production Column arrangement. Lint reported zero errors. No physical handset or live customer heartbeat was tested.
- Verified signer against build 73. Plain APK in build-out and verified on the stable Drive link (85,089,350 bytes). SHA-256 `63c53b4e48a5e97d1d218cc4aab4e0016073fd272bd1430a279dd1ad7b29886b`.

## 2026-11-15 — Greenhouse Studio 2.34.0 (75) · Loud critical temperature alerts
- Added a phone-local sound selector and test notification for paired clients. Double pulse and Rising siren are bundled audio. My phone sound opens the dedicated channel’s Android sound settings. Existing installations retain their previous channel by default.
- The optional volume override plays the selected critical high/low temperature tone at alarm volume for up to five seconds. It temporarily raises the alarm stream, preserves subsequent user volume adjustments and journals the original level for recovery after process termination. Other incident types keep their existing routing.
- All 158 JVM tests and three API 35 instrumentation tests passed. Checks covered bundled audio decoding, channel selection and persistence, server/offline isolation, real test notification posting, volume increase and restoration, disabled override, and total silence. Corrected an API 29 compatibility issue flagged by lint. Final lint had zero errors. No physical phone, acoustic measurement or live end-to-end greenhouse alarm tested.
- Signed configured ARM APK in build-out and verified on the stable Drive download, 88,187,753 bytes, SHA-256 `9e9c9246c4b651f75a9150a3e2da584fb31488f92b65f3282a5f4abc1368ee8b`. Signer matches build 74.

## 2026-11-15 — Greenhouse Studio 2.34.1 (76) · Server version in Settings
- Connectivity and Devices → Manage phones now use the authorized greenhouse sync if the account device list omits the version. A build number alone is readable. If neither source has a version, Settings gives the location on the greenhouse phone. New reports identify their originating device. Legacy reports appear as “Last greenhouse report”.
- Verified 161 JVM tests and three API 35 emulator tests. Cases cover missing inventory fields, legacy and identified snapshots, other greenhouses, replacement IDs, version comparison, dashboard health and update notifications. Lint reported zero errors. The APK signature matches build 75. No customer-device test or AWS deployment. Live update-request delivery remains pending renewed AWS access.
- Plain APK in build-out and on the existing Drive link, verified size 85,418,668 bytes. SHA-256 `208afccc4a49b844e0bf3151418ad8641a74a6f77cb66d713c3e8a368d1d204a`.

## 2026-11-15 — Greenhouse Studio 2.35.0 (77) · Remote server installation
- Settings → Connectivity offers Update server remotely for an eligible dedicated greenhouse phone. Heartbeat status carries the device’s management capability and installation progress. Only a current authorized update request can retrieve a short-lived URL for the exact release. The server verifies the signed package and checks authorization again before installation. Ordinary installations retain their manual update request.
- 161 Android JVM tests and 83 backend tests passed. Android lint had zero errors, and CloudFormation template lint passed. Disposable fully managed API 29 and 35 emulators installed the signed 2.35.0 APK over an updater-enabled test build numbered 76 without user interaction. On API 29 both guarded instrumentation cases passed with HTTP fixtures and a real Android installer. Package-manager and activity-manager readback confirmed build 77, the resumed app, and restarted heartbeat and alert services.
- Plain configured APK in build-out and on the stable Google Drive download. Verified Drive name and size (85,435,617 bytes). Local SHA-256 `024089e6600e56587b6e3bd5e9c253db806d1071b58ef4858f7e7442f0814b98`. No production phone was provisioned or updated. Dedicated development AWS sessions expired. Deploy the stack with the existing private release bucket and publish the immutable signed package before testing a real paired client and server over cellular.

## 2026-11-15 — Development remote updates enabled for build 77
- Published the signed 2.35.0 APK to the private development release prefix with a conditional write and S3 checksum. The dedicated application stack reached UPDATE_COMPLETE through its existing CloudFormation service role. Existing stack parameters were retained and cloud camera archive remained disabled.
- SAM build, SAM validate and CloudFormation lint passed. An isolated test client signed in with Cognito SRP, requested build 77 through the live API (202), and a simulated paired managed server received the target in its heartbeat (200). Its authorized URL downloaded all 85,435,617 bytes with the expected SHA-256. Unauthenticated client (401), package access before a request (403), completed server heartbeat (204), and no repeat delivery (403) were verified. Temporary test identity and rows were removed.
- The paired physical server reported its version and management capability through the deployed backend. Unattended installation on physical hardware still needs one-time device-owner enrollment and verification with a subsequent signed release.

## 2026-11-15 — Greenhouse Studio 2.36.0 (78) · Six-hour widget trends
- The home widget has separate temperature and humidity panels, a scoped title, six-hour charts, ranges on taller widgets and a reading timestamp. Existing greenhouse/sensor, metric and unit selections carry over. The plots leave gaps over ten minutes and use historical samples only.
- Updated ClimateWidget, WidgetSettingsActivity, GreenhouseViewModel, HistoryStore, widget layout/styles/surface, app version and EnvironmentalSensorTest/EnvironmentalRadioTest. Added WidgetSparkline and WidgetSyncWorker. Paired widgets can refresh the selected greenhouse from the existing authorized API while the dashboard is closed. Background timing depends on Android.
- 161 JVM tests and all three focused API 35 AppWidgetHost tests passed. The host rendered 160 × 96 and 284 × 195 dp, received a changed temperature bitmap after a sensor update and cleared graphs on sign-out. Captures in build-out/2.36.0-qa use sample data. Android lint reported zero errors. Physical home screens, real paired-phone networking and elapsed background scheduling were not exercised.
- Verified installed emulator APK, matching build 77 signer, Drive filename and size, and private development release object 78. Plain APK is 88,263,454 bytes, SHA-256 b82d755e26320d131c7c04a453ffd55f49ae831193147f4e3f9f46f92c288df5. No remote installation was requested.

## 2026-11-15 — Greenhouse Studio 2.36.1 (79) · Home widget readability
- Temperature and humidity use stacked rows with large auto-sized values beside six-hour trend lines. Replaced three strong gridlines with one faint baseline, reduced the fill and sized the plot independently of launcher-reported height. The graph keeps its aspect ratio during resizing. The larger layout displays a range for each metric.
- Passed 161 JVM tests, three API 35 widget-host instrumentation tests and Android lint (zero errors). One visual pass showed cropped compact readings; shortened the narrow temperature label and used Android text autosizing, then rechecked the screenshots and tests. Captured 160 × 96, 284 × 195 and 276 × 198 dp (launcher reported 100 dp high). Screen captures use fixture readings. Physical-device appearance remains unverified.
- Signed plain configured ARM APK in build-out, 88,263,246 bytes, SHA-256 b1d58a64c3305c0c4306e4484a806ea2fd978171684212c0a37384a453746b4f. The signer matches 2.36.0.

## 2026-11-15 — Greenhouse Studio 2.37.0 (80) · One-tap remote server installation
- Settings → Connectivity and Manage phones offer each managed server the latest published compatible build, including releases newer than the installed client. Show a separate install reminder for ordinary phones, progress for queued updates and confirmation after the next installed-version report.
- Deployed the release catalog and request validation to the dedicated development stack. The new publisher verifies the APK signature and private object checksum before advancing the latest release. Existing device registrations and historical data require no migration.
- Passed 163 Android JVM tests, 88 backend tests, two focused API 35 UI tests, Android lint (zero errors), and CloudFormation lint. On two API 35 emulators with an isolated registered test account, tapping Update server over emulated cellular upgraded the managed server from 2.36.1 to 2.37.0 at Android Home without an install prompt. Verified the reopened dashboard, restarted heartbeat, alert and camera services, cleared request, and updated version on the client. Captures are in build-out/2.37.0-qa. Physical unattended installation remains to be verified after device-owner enrollment.
- Published the signed ARM APK to the private development release catalog and the stable Drive download. Verified Drive name and size (86,192,510 bytes). SHA-256 `d7874c9d931731f0d498f29e228411d18b2018ef65488b82012ed50ad9653d38`.

## 2026-11-15 — Greenhouse Studio 2.38.0 (81) · Phone-only enrollment for remote updates
- Customers using the direct APK can opt in on each already-paired greenhouse phone via Settings → Connectivity and Android’s per-app install permission. The client offers the appropriate update action per server. Older and store-distributed installations retain the existing update paths.
- Updated the direct manifest/build and release publisher, Android Settings, enrollment store, cloud contracts, heartbeat, package installer and update notifications. The dedicated development API binds ordinary install orders to a unique ID, enforces opt-out and cancellation, and rejects delayed callbacks from a previous order. No database migration.
- Passed 166 JVM tests, 90 backend tests, zero Android lint errors and two Android 15 Settings/client UI tests. A real Android 10 emulator installer honored cancellation and completed a separate confirmed install. An ordinary Android 15 emulator self-updated without confirmation. Heartbeat and alerts resumed after both upgrades. The separate live backend smoke passed 32 checks with disposable records, including package integrity, denial, decline and re-request. Physical handset installation and OEM-specific behavior remain unverified.
- Live end-to-end on an ordinary Android 15 emulator using emulated cellular: a disposable authenticated customer requested the update from the development API while the server was at Android Home. A test baseline numbered 80 with the new opt-in receiver installed the published build 81, resumed its heartbeat, reported the installed version online and cleared the request without another tap. The distributed 2.37.0 build 80 lacks that receiver and requires the one-time manual upgrade. The fixture account, records and installation were removed.
- Published the configured signed ARM APK to the development release catalog and the existing Google Drive file. Drive metadata confirmed 86,292,114 bytes. SHA-256 `a5c16de1dc406a19cd5c9c2c3a506d8258dd115c5163395ac7134d7857ad323c`.

## 2026-11-15 — Greenhouse Studio 2.38.1 (82) · Critical temperature alerts and sound
- A new server heartbeat sends the worst fresh temperature breach with the sensor name, temperature, limit, direction and measurement time. The collecting phone stores outstanding offenders by enrollment and floor plan. Unrelated offline sensors can no longer prevent a recovered sensor from clearing its incident. The development API rejects inconsistent or stale evidence and retains the last confirmed incident through missing readings. It filters recovered legacy alerts without editing customer history.
- New incidents display their original time and report the reading and crossed limit in the tray and authorized alert detail. Repeat heartbeats update one incident. Verified recovery clears the notification. Partial or failed inbox requests preserve it.
- Settings → Alerts identifies silent Android channels, muted notification volume and blocking Do Not Disturb settings. The optional volume override loops the selected alarm for five seconds on a new temperature incident and restores the original alarm volume.
- Passed 173 Android JVM tests, 93 backend tests and Android lint with zero errors. Two focused API 35 tests verified scoped offender persistence and tray reconciliation. Five sound tests passed on each of API 29 and 35 with the final app. Android audio output remained active after 3.8 seconds under muted notifications, stopped after five seconds, and the original volume and ringer state were restored. Physical speaker output on customer phones remains unverified.
- Deployed the existing dedicated development application stack. A disposable server and client passed 22 live API requests covering a named low reading, ongoing and recovered episodes, a fresh high, acknowledgement, stale data and legacy heartbeat compatibility.
- Upgraded a signed-in Android 15 viewer from the distributed 2.38.0 APK to the release. Verified one real system notification for a test sensor at 41.5°F against a 45°F low limit, tapped it and checked the matching reading in Alert details. The next successful poll cleared the tray entry after recovery. The temporary identities and test data were removed.
- Published signed build 82 to the private server-update catalog and the existing Drive download. Verified the catalog checksum and Drive name and size. Plain APK size 85,553,061 bytes, SHA-256 `252535834693d578a79d10ab40eacd66f78acfdc94e35c9b3eb3df500646ea3b`.

## 2026-11-15 — Greenhouse Studio 2.39.0 (83) · Alert settings from the client

- Open Settings → Alerts on a paired phone to edit the selected greenhouse’s high and low temperature and humidity limits. Save alerts shows pending until the paired server acknowledges the change. Concurrent changes prompt a reload. Critical temperature alerts on the client remain active independently of the routine greenhouse-phone switches.
- Added an authenticated alert-rules API to the existing development application stack. It checks customer and device authorization, uses a conditional revision for writes, and preserves rules across server replacement. Upgraded servers seed existing settings on first contact and cache the latest applied rules for offline monitoring. Standalone phones retain local editing.
- Updated Android alert evaluation, insights, backups and server snapshots to use the greenhouse’s limits. The viewer retains its own alarm sound and delivery choices.
- Passed 178 JVM and 101 backend tests. Android lint reported zero errors. Three Android 15 instrumentation tests passed for the client editor, invalid input, conflicting edits, persisted rules, isolation and viewer sound preferences.
- On two Android emulators connected to the live development backend, a signed-in client changed the low limit from 45°F to 58°F. The greenhouse server acknowledged it. A simulated 53°F sensor produced one client notification with its name, reading and limit. Restarting the server retained the setting. A 65°F recovery cleared the client notification. Physical handset sound was not tested.
- On Android 10, all five critical sound tests and ten backup/restore regressions passed. These checks exercised muted audio, alarm volume restoration and existing backup formats.
- Published signed build 83 to the private server-update catalog and replaced the plain APK at the existing Google Drive link. Verified the catalog SHA-256 and Drive file name and size. APK size 86,424,318 bytes, SHA-256 `fffd9aed229902b9328a388310d8193d3d0be12b68528fdd510d1f9a95e1645c`.

## 2026-11-16 — Greenhouse Studio 2.40.0 (84) · Ring until stopped in the app

- Delivered high and low temperature alarms repeat on a paired client until the customer opens Greenhouse Studio and taps **Stop alarm**. Several incidents share one sound and can be stopped together. New incidents can ring again. The notification opens the app. A return to normal temperature, dismissed notification or failed internet connection preserves the local alarm.
- Settings → Alerts → Override low or muted volume uses Android’s alarm audio at full volume, including in silent or vibrate mode when Android allows alarms. After stopping, the app restores the original alarm volume while preserving intervening user adjustments. The five-second Sound test is separate. Android notification permission, the selected notification channel and Do Not Disturb can restrict sound.
- Verified the signed ARM APK and existing signing certificate. 178 JVM tests passed, lint reported zero errors, and 19 targeted Android instrumentation executions passed (six sound cases on both Android 10 and 15, two incident cases, two UI cases and three alert editor/persistence regressions). Used simulated sensor incidents. A separate Android 10 test, with networking disabled, verified real Android alarm-player state following an in-place package replacement and device reboot. Tapping Stop alarm silenced it immediately and persisted the pending acknowledgement. Device screenshots in build-out/2.40.0-qa. Actual speaker loudness and a fresh sensor-to-cloud-to-physical-client test remain unverified.
- Uploaded the uncompressed 88,569,782-byte APK to the existing Google Drive download and verified its name and size. Local SHA-256 `bfaa92a2794ad68cadb7770d58e37192122d43f160101cd51fcc9b5e88b84964`. The private remote-update catalog was not updated because the development AWS login expired. The client alarm change works with the existing greenhouse server release.

## 2026-11-16 — Greenhouse Studio 2.41.0 (85) · One temperature alarm per sensor

- Keep one temperature range for the greenhouse. Each reporting sensor opens its own high or low alarm. A fresh recovery rearms that sensor. The client names the sensor, offers **Stop this alarm** when several are ringing, and keeps sounding for the remaining alarms. An explicit **Stop all alarms** acknowledges the displayed incidents together. Stopping offline queues those acknowledgements for reconnection.
- Added per-sensor heartbeat observations, transactional episode tracking, and a separate index of currently unacknowledged episodes in the existing table. An older server can keep sending its aggregate heartbeat. During upgrade an ongoing legacy excursion can produce a new sensor-specific alarm. A sensor name is never used to transfer an old acknowledgement to another sensor.
- All 181 Android JVM tests and 110 backend tests passed. There were zero Android lint errors. All 28 focused Android instrumentation executions passed across Android 10 and 15. CloudFormation lint and the SAM build passed. A local Android gateway and backend integration test exercised the reported sequence with identical sensor names and 82°F limits, plus 60 simultaneous incidents. These tests used simulated observations and DynamoDB. Physical speaker behavior and live sensor delivery remain unverified for this release.
- Replaced the existing Drive download with the signed, uncompressed 88,614,434-byte APK. SHA-256 `530cbe146f1189fc91cb2c99fdb1851c26f66c62fad82cf4714eb1ce11315266`. The development AWS session expired before application deployment and update-catalog publication. Independent cloud alarms require the new backend and upgraded phones.

## 2026-11-16 — Greenhouse Studio 2.41.1 (86) · Receive critical alarms with the client closed

- A paired client resumes alert checks after reboot or upgrade even if no alarm was already ringing and the greenhouse dashboard’s start-at-boot preference is off. The monitor checks the inbox on reconnect and on leaving idle. Android’s persistent scheduler provides a fallback when foreground startup is declined. A successful inbox response updates **Settings → Alerts → Last alert check**. The same screen offers battery settings if Android reports restricted background use.
- New viewer builds request recently recovered temperature episodes in addition to active incidents. The backend retains a 24-hour delivery window after observed recovery, checks current server ownership and acknowledgment, and reports how the episode ended. A brief excursion that occurred entirely between checks can then ring once and show its original sensor reading and threshold. Each delivered incident remains latched until stopped. The application-owned alarm audio survives service teardown. The recovery window requires deployment of the new application Lambda and applies to episodes recorded with its delivery marker.
- All 182 Android JVM tests and 119 backend tests passed. Android lint had zero errors, the SAM build succeeded and CloudFormation lint passed. Four incident and three background worker instrumentation cases passed on both Android 10 and 15. With the previous Android 15 client, rebooting with no active alarm and dashboard auto-start off left no monitor to receive a new event. Under the same conditions, build 86 received a new incident without reopening the app, posted the notification and started Android’s alarm player. On Android 10, a new process delivered a previously unseen, already-recovered incident after swiping away the task and turning the screen off. Reconnecting after forced idle and radio loss also delivered a recovered incident with the screen off. In-app Stop silenced playback on both emulators. These lifecycle tests used a local HTTPS fixture and simulated incidents. A live AWS-to-handset test and physical speaker loudness remain unverified. Android background restrictions and network availability can delay delivery.
- Verified version 86 and the existing signing certificate for the plain ARM APK. Replaced the existing Drive download and verified the filename and 88,641,686-byte size. Local SHA-256 `5e9f64e233ccfe427ca370f1408639be10c2967aedf07c37e48532ea2db34095`. The development AWS session is expired. Application deployment and publication to the private server-update catalog remain pending.

## 2026-11-16 — Greenhouse Studio 2.41.2 (87) · Keep critical temperature alarms ringing until stopped

- One pair of limits applies independently to each sensor. A first fresh reading exactly at or beyond either limit can trigger a client alarm. The notification identifies the sensor, reading and limit. Further movement past the limit keeps the existing alarm ringing, including after the app closes. Use **Stop alarm** on the notification or in the app. **Stop all alarms** is available when several sensors are ringing. A fresh reading strictly between the limits rearms that sensor.
- Collectors publish changed high/low sensor states without waiting for the chosen dashboard refresh interval. Paired viewers can use fresh readings and applied limits from their authorized greenhouse when the cloud inbox fails or an older deployment reports only one incident per greenhouse. The phone persists each sensor’s episode and merges later cloud delivery. New inventory fields identify the enrollment and last upload. The optional compact snapshot omits historical readings. On old deployments that omit enrollment time, the viewer waits for a fresh post-discovery reading. No database migration.
- Loud override resolves the phone’s default tone and falls back to the bundled Double pulse when needed. Stop silences the selected incident locally even without a network connection. Android notification permission, sound channel settings, Do Not Disturb, force-stop and device power restrictions still apply.
- Fixed an Android 10 foreground-service race exposed when stopping an alarm during a monitor restart. Stopping a sensor wakes the current poller and schedules an acknowledgement retry. A pending monitor start promotes the service before executing a stop.
- Verification: 188 JVM tests, 123 backend tests and 19 targeted instrumentation tests each on Android 10 and Android 15 passed. Android lint found zero errors, 109 warnings and one hint. The application SAM build and CloudFormation lint passed. The packaged ARM APK has version code 87, the existing signer and the configured greenhouse API and identity settings.
- On Android 15 a paired viewer using a controlled HTTPS backend received a first temperature incident while swiped away with the screen locked. A second sensor rang independently, stopping the first kept the second sounding, and an in-range reading followed by another breach rearmed the first. Exercised the legacy snapshot and modern sensor-incident paths. Android playback was observed through the audio service. Physical speaker output, live AWS delivery and manufacturer battery policies remain unverified.
- Replaced the plain APK at the existing Drive download and verified its name and 86,668,530-byte size. Local SHA-256: `6cda0cad96a7ba8496bf118e65deb9d34956c62a13487437fee51c05149da7e0`. The greenhouse development AWS session is expired, so Lambda deployment and the private server-update catalog release are pending. The paired viewer can use the existing backend’s authorized, source-identified sensor snapshots while waiting for deployment.

## 2026-11-16 — Development deployment and verification of 2.41.2 (87)

- Updated the existing greenhouse development stack in place. CloudFormation completed the update, and the deployed code hashes of all three active Lambda functions matched the packaged artifacts. No database migration was required.
- Published the signed APK to the private development update catalog. Independently read the catalog pointer and verified the object length and SHA-256 against the APK above. An authenticated paired client saw 2.41.2 (87) offered for its registered server.
- Reran all 123 backend unit tests successfully. Eighteen hosted checks with isolated accounts covered exact high and low limits, continued excursions, independent acknowledgement at the same temperature, recovery, rearming, recovered incident delivery to a returning client, legacy inbox behavior, scoped device and snapshot access, and account isolation. Verified deletion of the temporary identities and records. The unauthenticated inbox returned HTTP 401.
- Tested the signed release on an Android 10 server emulator and Android 15 client emulator through the deployed API using synthetic sensor inputs. With the client's task swiped away and its screen asleep, the OS reported active alarm audio for a sensor reaching its 95°F limit 53 seconds after the observed cloud incident. The first incident stayed active at 96°F, and a second sensor at 39°F crossed its 45°F low limit and reached the client on the next poll. In-app Stop on the first sensor left the second playing. Stopping the last sensor silenced playback, and the backend received both acknowledgements. Removed and verified the test enrollments, records and identity. Delivery times are observations from this run. Physical speaker volume and manufacturer power restrictions remain unverified.

## 2026-11-16 — Greenhouse Studio 2.42.0 (88) · Climate details and home-screen widget

- Tap **Climate details** on the Dashboard gauge for the selected greenhouse. The new card and redesigned home widget show temperature, humidity, reading freshness and, when space and data permit, the six-hour trend, change per hour, humidity range, outdoor temperature, learned target and dew point. Small pins keep the readings prominent; larger pins show the chart. Existing pins keep their greenhouse/sensor, unit and metric preferences.
- Both surfaces use the real collector or authorized viewer cache, scoped SQLite observations, saved weather for the configured ZIP, and the Energy model. No demo readings in the app. The chart leaves gaps for missing observations. A stale outdoor observation is labeled independently of indoor status. Retrying a failed read does not change the measurement time. No backend changes, additional sensors or new permissions.
- All 197 JVM tests passed, including the climate-card state tests. Six Dashboard rendering and interaction cases passed on Android 10 and on Android 15: scope, on-screen updates, loading/errors, gaps, larger text, closing and existing controls. The Android 15 launcher host passed three cases at default font size and the layout/redraw case at 130% and 150%. Tests used fixture readings. Android lint reported zero errors, 114 warnings and one hint.
- The signed ARM APK uses the existing release signer. Verified the 89,046,339-byte file at the existing Drive download and published the same APK to the private development catalog after S3 checksum verification. Local SHA-256: `cf82022640a253eca440bc489392ed98a79b2302719a61404c1b27bfa60c004a`. No physical phone was installed or tested in this release. Android captures and handset checks: [Climate monitoring card](docs/CLIMATE_MONITORING_CARD.md).

## 2026-11-17 — Greenhouse Studio 2.42.1 (89) · Rectangular live home widget

- Rebuilt the default home widget around the supplied horizontal design: temperature with rate, humidity with range and a six-hour chart in adjacent dark tiles. One footer shows condition, outside, learned target, dew point and observation time. A current reading is never filled in from the [widget picker preview](app/src/main/res/drawable-nodpi/greenhouse_widget_preview.png). Existing pins preserve their choices and launcher-assigned sizes; long-press and expand an older small pin for the full layout.
- Paired pins request data when configured and when the existing viewer monitor detects a new server upload. Transient failures retry, and account changes or incomplete snapshots cannot expose the previous source. Widget redraws run through an Android receiver so a short-lived background job can hand off its result before exiting. Server and standalone collection now share the Govee request path, and pin refresh can collect local BLE with the app closed. Outside temperature checks use the configured ZIP even with forecast notifications disabled. No backend or database migration.
- Testing: 197 JVM tests passed; Android lint reported zero errors. On Android 10 four collector/viewer cases passed twice, including retry from a 53°F cached observation to a new 71°F observation without opening Dashboard, owner changes and concurrent collectors. On Android 15 three launcher tests passed at normal text size, with the chart/resize test repeated at 130% and 150%; standalone collection and reopening also passed. Corrected the 130% tight-strip captions after visual inspection. Build captures are in build-out/2.42.1-qa/launcher. Tests used fixture readings with real Android widget hosts; no physical sensor-to-launcher or OEM scheduling test.
- Signed ARM APK: build-out/Greenhouse Studio 2.42.1.apk, 89,128,293 bytes, SHA-256 `8b85ab25700168da80b18d71580f3fac7d344f46f4750b4c2bc4ea6a8122a304`. Verified the package, existing signer, ARM ABIs and service configuration. Replaced the stable Drive download in place and checked its name, type and size. Published build 89 to the existing private development catalog; its S3 checksum and catalog readback matched. No phone installation was requested or performed on customer hardware.

## 2026-11-17 — Greenhouse Studio 2.42.2 (90) · Correct current average on the home widget

- The Dashboard and a whole-greenhouse widget now include the same current sensors, even when a Govee or Shelly reports several minutes after its neighbors. Both honor the saved greenhouse assignment, use valid online observations up to ten minutes old and weight mapped sensors by their floor coverage. If there are no current mapped sensors, they average the available current sensors equally. A widget pinned to an individual sensor still shows its own reading.
- Source availability controls the widget’s freshness badge. Existing pins recalculate after the app updates. Paired greenhouse phones schedule the next upload relative to the previous successful upload’s start, so the time spent uploading does not push a one-minute interval into a second cycle.
- On Android 15, the published 2.42.1 APK showed a 62°F home widget when the Dashboard showed 72°F from the same inputs. With the fix, both showed 72°F and then 66°F after a new observation. The individual pin correctly changed from 84°F to 70°F. Five Android 15 launcher and Dashboard instrumentation cases and four Android 10 background collector and paired sync cases passed. All 200 JVM tests passed. Lint reported zero errors. The tests used fixture readings. Physical greenhouse sensors and customer launcher refresh timing were not exercised.
- Published the signed ARM APK to the existing Drive download and private development update catalog. Verified Drive’s filename, MIME type and 86,111,668-byte size, the existing app signing certificate, four service configuration values, the S3 checksum and catalog build 90. SHA-256 `5c5b9b06b3704185b0fc4199fcc3e165c916c7a163fc9a895ef32623a6b275f3`. No backend deployment or database migration.

## 2026-11-17 — Greenhouse Studio 2.43.0 (91) · Cloud camera subscriptions and archive release candidate

- **Android** — Paired customers can find the monthly storage plan in Cameras → Playback → Cloud library, read the Play price and terms, restore purchases and manage the subscription. An interrupted purchase can be reconciled in the background. Retrying an upload after storage accepted the MP4 uses the original recording and quota slot.
- **Backend** — Google Play account, monthly base plan, purchase environment, expiry and acknowledgement govern archive access. Authenticated Play Pub/Sub notifications reconcile closed-app purchases, renewals, cancellations and revocations. Signed media links honor paid-through and retention deadlines; revoked server enrollments lose upload authority. Conditional grants, per-recording receipts and delete markers share the existing DynamoDB table.
- **Infrastructure** — Separate environment bootstraps support named private recording buckets. The API has an independent Google JWT authorizer for billing notifications. Production sales configuration requires publisher credentials and the authorized push identity. The stack can hold the private bucket and its lifecycle while archive access is switched off.
- **Verification** — 200 Android JVM tests and 138 backend tests passed, including seven billing notification tests. Android lint reported zero errors, 116 warnings and one hint. Five API 35 checkout/UI tests passed. Two disposable ARM emulators running APKs generated from the release bundle exercised account authorization, encoding 60 seconds of synthetic camera frames on Android 10, retrying an upload, listing it once, retrieving identical bytes and decoding a frame on Android 15, then deleting and verifying empty storage. These tests supplied simulated Google and AWS responses. CloudFormation bootstrap and SAM templates passed lint and the deployment change-set preparation was exercised offline.
- **Artifacts** — The unsigned, development-configured Play AAB passed bundletool validation, Play manifest checks and 16 KiB alignment checks. SHA-256 `3d9be0ab6f12c8d2eb22ddb8b1a69fd8bf18c949c1efd7ae8abc4b1dce689f1e`. The signed direct-install test APK is `9414190ded9b6286422e42716b7183c8fe53e82605286b191466950a4a15d8f6`; the API Lambda package is `d989519d0914f1b21594f8ad9c763395cea76a6a556f6e3bbcfdc054959bd669`. All three are under `build-out/2.43-cloud-archive/`.
- **Release status** — AWS reauthentication and access to the owning Google Play developer account are required. The available Google account showed developer registration. Customer price and the registered Play upload key are outstanding. Retail deployment, the Play license-test transaction, live Google notification delivery, genuine S3 recording and a physical two-phone test were not performed. The existing stable phone release was left in place.


## 2026-11-17 — Greenhouse Studio 2.44.0 (92) · Additional greenhouses and remote cloud recording

- The first greenhouse on an account is included, with monthly Google Play capacity tiers for one through ten additional active greenhouses. A house can use a standalone collector or a paired server. Adding more sensors or connecting a server to an existing house uses the same slot. The app displays localized Play prices, restores interrupted purchases, prorates increases and applies reductions at renewal. Existing installations retain their established layouts.
- Customers choose which house to pause. The Dashboard gives the end time, and the Android viewer can notify the customer in the final day using its last verified schedule. Resuming retains the sensors and layout. Saved readings remain accessible in History and can be exported as a greenhouse-specific CSV. The administrator overview shows verified greenhouse subscriptions, additional slots, scheduled nonrenewals and recording accounts, with separate customer and license-test counts.
- In Cameras → Playback → Cloud library, a viewer can request a one-minute silent recording from a named greenhouse or from every ready camera. Each request shows its own progress and failure reason. Upload retries use one recording identity. The optional account recording plan shares an allowance of 24 clips per UTC day and seven days of playback. Existing local short clips and timelapses remain available. See [deployment and pricing](docs/AWS_DEPLOYMENT.md) for the suggested $6.99 monthly per extra greenhouse, $7.99 monthly for recording, and operating-cost assumptions.
- Verified 205 JVM tests, 154 backend tests and 16 admin portal tests. Admin ESLint, the static production build, SAM template validation and the offline packaged Lambda handler checks passed. Android lint returned zero errors. Direct Android 10 and 15 emulator runs each passed 11 checkout/restore cases, five management cases and the account camera library case. Additional tests covered interrupted backup recovery, mixed-source collection, independent alarms and the offline pause notice. Android 15 background camera tests covered recording at Home and canceling a revoked authorization. Pinned R8 9.1.57 for Kotlin 2.4 metadata.
- The two-server HTTP fixture tested real MP4s through separate requests, retries, decoding and deletion. A viewer and camera emulator exercised the complete remote workflow including payment verification with a test receipt, heartbeat delivery, a one-minute camera capture, upload, playback and deletion. The fixture simulates Google Play and AWS. Check physical cameras, real Play replacement/cancellation and live AWS account storage before customer rollout.
- The private local handoff is in `build-out/2.44-greenhouse-plans/`. It includes the signed direct test APK, the unsigned Play internal AAB, the ARM64 Lambda ZIP, matching SAM templates, checksums and deployment instructions. Android artifacts target the development service. Live deployment requires AWS CLI authorization. A retail build needs the production endpoints, registered Play upload key, products and Publisher credentials.

## 2026-11-17 — Greenhouse Studio 2.44.1 (93) · Stable climate details and widget trends

- Fixed false spikes at the end of the six-hour temperature and humidity charts. A staggered update now combines each sensor’s latest eligible observation using the greenhouse’s saved floor-plan weights. A change in contributing sensors begins a separate segment. Delayed data ends at its actual observation time. Real measured changes still appear.
- Climate details keeps its panel and chart steady as data loads, expires or recovers. The chart opens fully drawn and briefly highlights a new live endpoint. The widget applies the same rules for its segments and labels.
- Reproduced the false endpoint on 2.44.0. On Android 15, its details panel also shifted down 52 pixels as readings loaded. The same test verified steady bounds and graph position through loading, stale data and recovery on build 93. On 2.44.1, a 58°F sensor reporting after a 74°F peer keeps the endpoint at the 66°F average on both the Dashboard detail and the home-screen widget. Passed 209 JVM tests, 14 focused Android 10 and 10 Android 15 emulator tests. Android lint reported zero errors. Testing included rendered temperature and humidity traces, feed transitions and actual widget layouts. The owner’s handset and launcher were unavailable.
- Signed local development APK in `build-out/2.44.1-climate-trend/Greenhouse Studio 2.44.1.apk`. SHA-256 `a2cee6f7c030807536fa756de26b2d7eeea2b2c354657139462c0ad39db76407`. The patch reuses saved readings and requires no database or service migration.

## 2026-11-17 — Greenhouse Studio 2.44.2 (94) · Red widget during active sensor alarms

- All widget sizes show a red background, red reading tiles and an ALARM badge while an alert is active for their greenhouse or selected sensor. Stopping one sensor leaves the greenhouse red when another is still ringing. Stopping the last paired critical alarm restores the usual color immediately on the next launcher redraw, including when network acknowledgement is pending. Standalone and server widgets return to their usual colors after local temperature or humidity conditions clear.
- A paired alarm can reach the widget before the first sensor snapshot. Muted, stale or offline readings alone do not trigger the alarm appearance. Widget updates use the existing receiver and preserve per-enrollment access, observation times and charts.
- Build 94 passed 209 JVM tests and 20 instrumentation cases on each of Android 10 and 15. Tests inspected the rendered background and badge on real app-widget hosts, including two simultaneous incidents, a foreign greenhouse, recovery before Stop, sign-out, local humidity and temperature recovery, and reapplying normal colors at three launcher sizes. Also reran both graph and panel stability suites. Lint reported zero errors. OEM launcher scheduling and the owner’s handset were not tested.
- Signed development APK `build-out/2.44.2-widget-alarm/Greenhouse Studio 2.44.2.apk`, SHA-256 `7faa9aeceb8ac785c0a4f1a7eaf31debf8364081001e511edf7024dc1f783ec5`. Includes the 2.44.1 climate chart fixes.

## 2026-11-17 — Greenhouse Studio 2.45.0 (95) · Lock-screen greenhouse averages

- Added Settings → Display → Lock screen readings, an opt-in silent notification for each phone. Shows the active greenhouse’s average temperature and humidity in the selected units with its observation time, including a cached or waiting state. It follows the same spatial weighting as the Dashboard. Changes propagate with no home-screen widgets. The existing widget also advertises support for compatible lock-screen widget pickers.
- The posting and sync paths share existing enrollment, storage, collector and device monitoring. Switching sources clears prior public content. Disabling the setting or signing out removes the notice. The notification respects system permission, channel and lock-screen visibility settings.
- Verified 209 JVM tests and 13 Android instrumentation cases on each of Android 10 and 15 with notifications enabled. Tested real Settings navigation, sensor and unit updates, greenhouse selection, SQLite-free snapshot projection, paired client refresh without pins and sign-out. An initial accessibility check could not read notification text from Android’s locked window. Direct screenshots and independent OCR on both emulators confirmed 67°F and 75% RH from two simulated sensors above the keyguard. Lint reported zero errors. Physical OEM timing and lock-screen style remain unverified.
- Signed development APK in `build-out/2.45.0-lock-screen/Greenhouse Studio 2.45.0.apk`. SHA-256 `7f2cf3e9cc7915bdebed46bcf7c794d64eb75b499d575e7e37f1bcce5913795f`.

## 2026-11-17 — Greenhouse Studio 2.45.1 (96) · Humidity alarms and red widgets

- Fixed a missed alert when one sensor reported both a temperature and humidity breach. Both low and high RH limits include equality. A stale or missing reading cannot rearm a stopped incident. Enabled humidity alarms on a paired client now identify the sensor, reading and limit, use the selected critical tone and have an independent Stop action. Kept local alerts and existing temperature incidents compatible with in-place upgrades.
- Named floor widgets retain verified sensor membership for their paired source while reconnecting. Greenhouse and single-sensor pins stay red with an ALARM badge until their final matching incident clears. Local collector widgets clear on fresh recovery. Paired widgets clear when stopped, including offline.
- Added optional per-sensor RH reporting, recovery, deduplication and acknowledgement to the backend with no table migration. Older clients continue to receive their existing alert types. The updated client can evaluate RH in fresh uploads from the existing backend. An updated server also uploads on RH crossings or recoveries.
- Passed all 212 JVM tests and 159 backend tests. The signed APK passed 28 instrumentation cases each on Android 10 and 15 using simulated readings. These covered low and high RH at the exact limits, temperature and RH on one sensor, distinct sensors, upgrade and legacy cloud responses, rearming, stopping the selected alarm from its notification, launcher colors during reconnection, and lock-screen averages. One earlier multi-suite run skipped a keyguard check with leftover emulator profile state. The signed run used isolated case groups and had zero skips. Lint reported zero errors, 124 warnings and one hint.
- Private development APK `build-out/2.45.1-humidity-alerts/Greenhouse Studio 2.45.1.apk` is 90,448,351 bytes. Verified both ARM ABIs, version, signer and Drive readback. SHA-256 `70f894a17b3d36343b117dff0cc3a9c332161874129ea846299eabeb5275296d`. The AWS CLI session expired. The new service code, including humidity catch-up after recovery, is awaiting deployment. Physical humidity sensors, audible output and launcher latency on a customer handset were not tested.


## 2026-11-17 — Deploy humidity alarms and publish Greenhouse Studio 2.45.1 (96)

- **Changed:** Deployed application source `a020b4a` and the accompanying administration stack to the existing dedicated development environment using its CloudFormation execution role. Both stacks completed. Preserved the existing table, indexes, point-in-time recovery, TTL, user pools and deletion protection. No table migration or resource replacement. The bootstrap did not need an update.
- **Published:** Built the admin portal with its deployed configuration, saved its previous static content, published the new assets and completed cache invalidation. The fetched index and all ten referenced JavaScript/CSS assets matched the build, with HTTPS security headers present. Three authorized read-only admin Lambda invocations returned successful dashboard, devices and subscriptions results; the HTTP endpoint rejected an unauthenticated caller. All seven operational alarms were OK.
- **Server update:** Published the existing signed 2.45.1 (96) APK to the private Android catalog after backend verification. The authenticated client inventory advertised build 96. A temporary paired server received a matching client-requested update and downloaded the full APK with the expected byte length and SHA-256 `70f894a17b3d36343b117dff0cc3a9c332161874129ea846299eabeb5275296d`. Publication makes it available through Settings → Connectivity. No actual customer server was installed or restarted.
- **Testing:** Passed 29 real-API temperature/humidity cases, including exact limits, concurrent measurements, independent sensor acknowledgements, recovery catch-up, older clients, stale readings, disable/re-enable, a 52-sensor retry and compressed snapshots. Passed 25 real-API compatibility checks for grandfathered greenhouses, standalone activation, old heartbeats, snapshots, disabled recording and tenant/JWT isolation; 27 deployment/admin checks; and three final authenticated release/request/download checks. Cleanup verified 29 fixture partitions empty, 156 temporary rows deleted and five temporary logins absent. Saved sanitized evidence in `build-out/2.45.1-humidity-alerts/aws-verification/`.
- **Corrections:** The initial CLI credentials had expired; the current console session completed a new CLI sign-in. The inherited role-assumption attempt could not be used with that caller, so deployment used the existing CloudFormation execution role without changing the caller’s IAM permissions. The first health helper expected an older admin version; checking the signed release confirmed 2.45.1, and the corrected expectation passed. No product code changed during deployment. The earlier source verification remains 212 JVM tests, 159 backend tests, 28 Android instrumentation cases per API 29/35 and zero lint errors.
- **Remaining:** Cloud recording and greenhouse capacity sales remain disabled pending the owning Google Play account, merchant/product setup and real transaction/recording validation. This deployment did not verify physical sensor delivery, handset speaker output, closed-phone OEM power management or launcher update timing. Preserve the current dual-format snapshot reader in any rollback after compressed backups have been accepted.


## 2026-11-17 — Simplify the admin portal and show subscriptions per customer

- Overview now opens with three shortcuts to Customers, Subscriptions and Devices. Trends and operating details are available on demand. The old Subscriptions screen showed only Premium live-view entitlements even though Overview had totals for the new products.
- Subscriptions now gives extra-greenhouse plans and cloud recording their own views. Search by customer or account ID. See paid-through dates, the status of each plan and which records are license tests. Customer profiles include their add-ons. Premium live view and plan totals remain available in expandable sections.
- The admin API projects verified add-on fields without purchase tokens and reuses the DynamoDB reads and calculation rules for Overview and Subscriptions. If the billing read fails, show an unavailable state. If admin Play verification lacks configuration, show the setup notice.
- Passed 160 backend tests, all 16 portal tests, ESLint, the configured static build and SAM packaging. The first frontend run caught a test expecting a different link name and trailing slash from the real link. The corrected assertion passed. Deployed the reviewed admin change set and verified the published assets after CloudFront invalidation. Signed-in Chrome verified the new Overview, both products and navigation at 390 px without horizontal overflow. The live API returned the new fields and rejected unauthenticated subscription requests.
- Development billing remains off pending Google Play setup. Populated subscription rows were checked with fixtures. The live new-product views show zero plans.


## 2026-11-18 — Deliver alerts for individual offline sensors

- A reporting Shelly or Govee could keep the heartbeat healthy while other Govee sensors were marked offline. The backend now evaluates the active floor plan in each fresh authenticated server snapshot and issues a high priority equipment alert naming the sensors that stopped reporting. The configured Sensor offline rule controls new notices. Never-reported sensors do not count as connection losses.
- Save the backup, enrollment-scoped outage state, and new alert together. Retransmission, stale snapshots and acknowledgement do not open a new alert for the same failure. A newer healthy report rearms that sensor. The existing viewer inbox can deliver missed outage events for 24 hours, including after recovery. Alerts are bound to the current greenhouse server.
- Verified 161 backend tests, SAM build and the development CloudFormation deployment. The first regression run was denied because its fixture lacked an active account record. After correcting the fixture, the suite passed. Twelve authenticated live API checks covered partial loss, stale Govee readings, deduplication, acknowledgement, recovery, preference, tenant isolation and backup preservation. Both temporary accounts and all test rows were removed.
- The released 2.45.1 client uses the existing Greenhouse equipment alerts notification channel. Sensor collection, snapshot sync, viewer polling, and Android notification settings determine handset timing.
- Installed the exact published 2.45.1 APK on a disposable Android 15 emulator. It signed into the development service. After swiping the app out of Recents and switching off the screen, an authenticated backup with one offline Govee and one reporting Shelly produced the named notification in Android. Verified fixture cleanup. No physical sensor or handset speaker test. Evidence is in `build-out/offline-sensor-alerts/`.


## 2026-11-18 — Greenhouse Studio 2.45.2 (97) · Sound the alarm for named sensor outages

- Named sensor outages previously appeared through the regular equipment channel. The authenticated API now marks those notices for the updated viewer. The viewer uses the same sound, volume override, durable state and Stop controls as its temperature and humidity alarms. Legacy aggregate notices keep their existing notification behavior. The active greenhouse widget still reflects climate incidents.
- The offline alarm stays active on the viewing phone until stopped. Stopping it acknowledges that event without stopping an independent alarm. The app restores the preceding volume after the last alarm stops. Android notification and Do Not Disturb settings apply.
- Passed 212 Android JVM tests, 161 backend tests, 13 authenticated live API checks and seven targeted Android instrumentation cases on each of API 29 and 35. The first Android assertion assumed that volume zero would be accepted. Android 15 clamped it to its minimum of 1. The updated test confirmed the actual minimum, peak playback, Stop and restoration on both versions. Lint reported zero errors, 124 warnings and one hint.
- Deployed the API to the dedicated development stack. Signed dual-ARM APK is in `build-out/2.45.2-offline-alarm/` and the existing Drive download. Verified in-place installation, signing certificate, build 97, Drive filename and 87,981,271-byte size. The private AWS release catalog verified SHA-256 `1f0dbe9eef601707573c8424e846fa308abb851149d9e35cbdb4226545ad6a8b`.
- A signed Android 15 viewer signed into the live development service, was swiped from Recents, and received the test sensor outage with the screen off. Verified an active Android alarm audio player, then stopped it through the app and confirmed the acknowledgement reached the service. The shell could not lower the emulator volume for this run. The separate Android 10 and 15 instrumentation checks verified the minimum-to-peak volume change and restoration. Removed all test records. Physical delivery and speaker output were not tested.

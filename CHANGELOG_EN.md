# Changelog

[简体中文](CHANGELOG.md) | English

## r2701.1 — 2027-01-01

`versionCode 148`. For MIUI 14 on Android 13. HyperOS 1 on Android 13 remains experimental.

### Networks

- Added Automatic VPN under System → Other. When the primary user opens a selected app, the module can start a VPN client that supports background connections or connect a saved IKEv2 profile. Restart the device after first enabling the feature. Apps launch immediately, so their first requests may go out before the VPN connects.
- Connect manually once to authorize your VPN app. Automatic VPN only requests the app’s background VPN service. The module leaves Clash and other client screens closed even if the service cannot start.
- Include or exclude mobile data, all Wi-Fi, specific network names or individual access points. Automatic VPN requests precise location access only when you ask it to read the current Wi-Fi name. You can also enter the name manually. Automatic connections wait if the system cannot provide the network details a rule needs.
- With automatic disconnection enabled, leaving an allowed network closes the connection started by this feature immediately. Removing all trigger apps from Recents uses the configured delay. If checking the connection or disconnecting fails, Automatic VPN retries up to three times. It verifies the original session before each disconnect attempt.
- If you open the client manually, change networks, disable Automatic VPN or switch targets while waiting for a connection, the module leaves any later connection from that client alone. Existing, always-on and lockdown VPN connections are preserved.
- Mobile data gestures now check the default data SIM in the background. The request is canceled if the SIM cannot be verified or changes while the request is queued.
- Adding the current Wi-Fi network and refreshing the trusted Wi-Fi list now run in the background. Late results no longer overwrite a VPN rule you are editing manually.
- Trusted Wi-Fi uses the access point address (BSSID) to distinguish networks with the same name. With Location off, you can still select the current access point if the system identifies it. Nearby scans require Location.

### Calls and sound

- The incoming call screen and heads-up answer options now recognize POCO Launcher. Fixed stale fullscreen state after SystemUI restarts.
- Separate notification volume now leaves the volume mapping unchanged after a failed system update and preserves errors from Do Not Disturb checks.

### Gestures, display and floating windows

- Auto-brightness and color inversion gestures now apply to the current user. Locking rotation keeps the current angle. Wireless toggle feedback follows the system response.
- Brightness and volume percentages show the current value as soon as the slider appears. Disabling the notification shade slider leaves the standalone brightness dialog available.
- Turning off accessibility restores the custom screenshot preview duration. Restoring an old backup skips unsupported Gallery screenshot folders.
- Recents filtering now works when the top activity is missing. Floating window settings match exact package names and save only applied sizes. Automatic fullscreen and split screen transitions preserve those settings.
- Fixed milliseconds appearing as seconds in Japanese. The Arabic speed threshold now uses the same unit for default and custom values.

### Status bar, notifications and lock screen

- Fixed battery details and device temperature displacing other icons on the right of a single-row status bar. Refreshing readings now respects the system’s hidden icon settings.
- Fixed missing units in the two-line speed display and the option to hide B/s on HyperOS 1. Upload and download rates reset when switching networks. The speed display keeps its style after system font size changes.
- Fixed Wi-Fi 7 appearing as 8 in the status bar when the Wi-Fi standard is shown.
- Swapping the mobile signal and Wi-Fi icons preserves the system’s icon list. On devices without a left icon area, choosing the left side keeps the original placement and still allows dual-row signals. On MIUI 14, moving the signal icons leaves VPN and Ethernet in place.
- The trusted Bluetooth list now loads paired devices in the background without waiting for SystemUI. A ● marks paired devices in the available list. The lock screen checks pairing and connection status only for selected devices.
- You can remove saved trusted Wi-Fi networks and Bluetooth devices without granting location or nearby devices access. Names for the same address share one entry and are removed together. Revoking access clears the list of available devices.
- Fixed clock styling and spanning both status bar rows on HyperOS 1. First-row margins now scale with screen density. Hiding system icons preserves the clock and notification visibility settings.
- Fixed duplicate or delayed temperature and battery readings after the status bar is recreated. Readings now refresh when you change “Hide unit” or “Show when charging only”.
- The status bar now omits unavailable temperature, current and power readings. Fixed stalled updates with “Show when charging only” and missed updates when the screen wakes.
- Fixed the missing alarm when notifications appear on MIUI 14's vertical and large top-left lock screen clocks. Added support for standard HyperOS 1 lock screen clocks. Dual clocks show the alarm under the local date only.
- Fixed text colors on collapsed notifications on some HyperOS 1 devices. Custom layouts keep their original styling. Compact notifications avoid redundant button layout updates when rebound.

### Security

- The installed apps list keeps your sort order when the screen is recreated. App info avoids duplicate entries and checks the package and user before launching an app.
- Fixed a problem with opening the sidebar by gesture on some international ROMs.
- App state control keeps native actions such as Uninstall and respects system protections for MIUI and POCO Launcher. Confirming a disable request checks the user, app UID and current state again.

## r2612 — 2026-12-27

`versionCode 147`. For MIUI 14 on Android 13. HyperOS 1 on Android 13 remains experimental.

### Settings and backups

- Moved settings to Compose while retaining preferences and backups. Fixed status bar overlap and refined themes and groups. Language is under Settings on the home page. Restart controls are in the home menu.
- Search ranks exact titles first and recognizes groups and aliases. The app picker groups system, third-party, disabled and cloned apps and can match names and package IDs together.
- Added Arabic, right-to-left layouts and local digit input. Refined sliders, color editing, sorting and navigation. About now includes a WeChat donation code.
- Backups use the system file picker, background I/O and validation. Fixed stale data on overwrite, older volume shortcuts and language, launcher icon and tile updates after restore.

### Launcher, volume and status bar

- Added Duo battery style, iOS Dock and iOS Deck, all off by default. Set Recents to horizontal before enabling Deck, then restart the launcher. Fixed scaled task hit areas, icons and labels.
- Added iOS volume styles with a side bar or centered iOS 12 HUD. Adjust expanded and collapsed blur separately. Styles survive Control Center reloads. Notification volume uses the native slider.
- Fixed navigation bars staying hidden and hidden status bars reappearing after screenshots. Picture-in-picture restores only the surface hidden for capture. The battery indicator recovers after view recreation. Screenshot format, quality, preview duration and gallery path honor their respective settings.
- Corrected clocks, alarms, network labels and notification colors. Brightness gestures save on release and clear previews on cancellation. The music spectrum follows the actual sample rate and stops drawing when idle.

### Shortcuts and compatibility

- Fixed repeated screen-off actions, canceled long presses, double-tap to sleep and standalone launcher gestures. Fingerprint feedback is limited to fingerprint events and retains wake prompts. Removed inactive fingerprint gesture and call options.
- Fixed unintended tile actions and changes to tile order for 5G and refresh rate. Fixed notification floating windows, lock screen touches and sidebar recreation while preserving native authentication and reply drafts.
- Improved global launcher support, HyperOS 1 force close and torch shortcuts. Fixed trusted device refresh and battery temperature display. Reduced repeated hook setup and unnecessary updates.

## r13.14.3 — 2026-11-18

`versionCode 144`, an Android 13 maintenance update over `r13.14.2 / 143`.

### Fixes and compatibility

- Refine heads-up notification timeout, automatic expansion, positioning, and swipe gestures. Muted-mode filtering preserves the system's handling of full-screen notifications such as calls and alarms.
- Fix automatic expansion in the notification shade, lock-screen notification retention after unlocking, per-app notification limits, and the compact collapsed view. Restore the three-dot overflow toggle and the ROM's icon limits when the icon count returns to Default.
- Install Control Center and volume hooks through the class loader used by the SystemUI plugin. Custom volume panel timeouts use the system's accessibility adjustment.
- Refine the Launcher app-info shortcut, folder width, rotation animations, and charging wake behavior. Apply the configured status bar height to window policy. Call interruption filtering validates the ROM caller field and callback return type before installing hooks.
- Process shortcut icons in the background. The picker can recover a cached selection after the screen is recreated or the background process is reclaimed, then deliver it when the screen resumes.
- Use Customiuizer A13 as the default English app name and 米客 A13 in Simplified and Traditional Chinese. About includes source, release, support, and compatibility information.
- Update to Gradle 9.9.1, AGP 9.5.0, and Temurin 25.0.5. Update build dependencies and remove unused settings entry points.

### Verification and known limitations

Targets MIUI 14 on Android 13. HyperOS 1 on Android 13 remains experimental. Requires libxposed API 102 and `arm64-v8a`. Uses the same release signing certificate as `r13.14.2`.

Verification for this update covers ROM samples and build checks. A13 device acceptance is pending. If Android clears a shortcut selection's cache while the app is in the background, reopen the picker and select the shortcut again.

## r13.14.2 — 2026-11-17

`versionCode 143`, an Android 13 maintenance update over `r13.14.1 / 142` with no new features.

### Fixes and compatibility

- **Dual-row mobile signal (#19):** Restore and retain all 96 signal drawables. Use controller-specific mutable lists and copies of host icon states without changing native `strengthId`. Respect host visibility rules and fall back to native handling for single/absent SIMs, airplane mode, and roaming. Restore native drawables and visibility before view updates and dark-mode recoloring; skip redundant image writes.
- **Extended power menu (#14):** Restore the original MAML resource, verify ZIP integrity and prerequisites, and preserve the native power menu if resource preparation or replacement installation fails.
- **SecurityCenter app details (#14):** Bind app info, path copying, Play Store links, and app launch actions to the current Fragment, Activity, and PackageInfo; remove global cross-screen references and unnecessary deferred posts. Targeted ROM evidence covers xaga SecurityCenter 8.0.4 and veux 8.9.4.
- **Lock-screen music visualizer (#14):** Read the current media controller, artwork, and display state at first attachment; resynchronize after panel replacement. Use weak references, retain media-event fallback when screen callbacks are unavailable, and roll back partially installed Hooks.
- Consolidate redundant testing, agent, and engineering-document rules, improve change-scoped checks and ROM / DEX evidence limits, and preserve existing preference keys, backups, and settings migration behavior.

### Verification and known limitations

Static checks, JVM tests, Lint, R8, and unsigned APK packaging checks passed. The final candidate resource table contains all 96 signal drawables and a byte-identical MAML ZIP. **No A13 on-device acceptance was completed.** Issues #19 and #14 still require validation of SIM switching, SystemUI recreation, MAML handoff, initial visualizer display, and panel replacement. SecurityCenter 11.1.6 and affected corrupt veux SystemUI DEX entries are outside verified compatibility scope; results from other ROMs are not generalized.

Targets MIUI 14 / Android 13; HyperOS 1 / Android 13 remains experimental. Requires libxposed API 102 and `arm64-v8a`. The official release keeps the certificate used by `r13.14.1 / 142` for in-place upgrades. Migrating from `r13.12.2` with the older certificate still requires exporting settings, uninstalling, reinstalling, and restoring the backup.

## r13.14.1

`versionCode 142`, a maintenance update from `r13.13.0`.

- Refine Toast duration, per-app vibration, audio focus, immediate volume adjustment and screen-off animation against Android 13 interfaces, preserving native call order and failure recovery.
- Fix Launcher gesture state after cancellation, multiple pointers and repeated completion; refresh Dock assistant bounds per gesture and isolate controllers.
- Unify settings groups and extend detail-page search/navigation; fix off-screen slider writes, stale values after external writes/restore, dynamic step changes and failed-writer state while preserving preference keys, defaults and old backups. Regress the existing long-key backup and rollback fixes (Issue #12).
- Preserve the native power menu when custom resources are missing, corrupt or cannot be installed; read resources completely, close files, keep the resource outside evictable cache and recheck availability before suppressing the native plugin.
- Correct battery-temperature type detection in SecurityCenter. Verified samples do not establish compatibility with SecurityCenter 11.1.6.
- Remove confirmed ineffective amplitude/scheduled-vibration controls and implementation while retaining historical configuration backup compatibility.
- Add separate protected A13 signing and dual-repository promotion: require complete CI on final main, certificate continuity, APK validation and provenance; recover with the original artifact without rebuilding or re-signing.

Primary target: MIUI 14 / Android 13. HyperOS 1 / Android 13 remains experimental. Requires libxposed API 102 and `arm64-v8a`.
No A13 logs or device acceptance were obtained for this work; static and build evidence are recorded separately in the engineering handoff. Issue #14 remains partially unresolved. Music visualization and the extended power menu remain `RETIRE_CANDIDATE`; SecurityCenter 11.1.6 still needs an actual sample.

## r13.13.0 — 2026-10-19

`versionCode 141`, a maintenance update based on `r13.12.2`.

> **Signing certificate changed; direct updates are not supported.** The previous A13 signing key is currently unavailable. This release uses a different certificate explicitly authorized by the maintainer. Export your settings, uninstall the old app, install this version, restore settings, re-enable the module and reboot.

### Fixes

- Fixed settings backup failing when a preference key exceeded 128 bytes (Issue #12). Backup V2 now allows keys up to 256 bytes and continues to reject longer keys.
- Filter call events through the actual Android 13 callback without changing app subscriptions; deselection or disabling restores system dispatch.
- Fixed notification-channel targets, public settings intents and user selection. Launch failure preserves system behavior; panel cleanup failure after launch does not open a second page.
- Application now owns service binding and preference listeners, preventing duplicate registration after Activity recreation, stale connections clearing replacements, and failed writes or deletions being hidden by the SDK cache.
- Unified install-once and partial-failure behavior across process entry points, Features and legacy hooks to avoid initialization races and duplicate installation.

### Framework requirements

- Requires libxposed API / Service 102.0.0, with minimum and target API 102. API 101-only frameworks are no longer supported.
- Methods and constructors share native installation policy, with stable IDs for bootstrap hooks. Hot reload and explicit hook replacement remain disabled.

### Build Toolchain

- AGP 9.4.1, Gradle 9.8.1, AGP built-in Kotlin 2.4.21, JDK / bytecode target 25 and compileSdk 37, retaining strict dependency verification.
- Removed duplicate scripts, historical reports and repeated CI builds. DexSQL queries remain development-only, outside the APK and default CI.
- Android 13, MIUI 14 and arm64-v8a remain the targets; HyperOS 1 / Android 13 compatibility remains experimental.

### Verification limits

- Static checks, unit tests, lint, R8 and Fast / Full CI passed. Version, package contents and this release's certificate are checked before APK publication; the signing change is explicitly documented.
- This version has no A13 device or runtime-log acceptance. Corrupt components in the HyperOS sample were excluded; no general ROM or device-performance claim is made.

## r13.12.2 — 2026-08-19

`versionCode 140`, the final stable release in the r13.12 series. Supersedes `r13.12.0` / `r13.12.1`.

### New features

- USB default-mode options mapped onto the existing A13 hook.
- Installer purify, and hiding the app-details report entry.
- Launcher dock height and hiding the IME dismiss button.
- Additional status-bar visual options.
- Folder blur can be disabled without discarding opacity.
- Settings backup V2 with legacy restore.
- Battery indicator custom colors from existing colorval prefs; screen-dim ratio writes AOSP fields from the 0–99% slider.

### Fixes

- Custom/gesture actions no longer snap back to "No action": invalid or unknown values normalize to legal default 1, and save no longer uses an out-of-range spinner index.
- The Launcher gesture page now exposes Restart Launcher, matching hook ownership in the Launcher process.
- USB default mode reapplies after unplug/replug.
- Fixed the two-hop return path `MultiAction -> AppSelector -> ActivitySelector -> AppSelector -> MultiAction`, where AppSelector (as back-stack relay target) incorrectly applied source `isAdded` gating and dropped Activity results; result delivery now uses source-selector lifecycle validation while allowing back-stack targets to consume plain result data, matching the existing `openSubFragment(replace + back stack)` navigation contract.

### Stability and compatibility

- Selector results are delivered only while the owning Fragment is added.
- Features still install per process; disabled features create no business hooks.
- 63 ROM/device-gated capabilities remain holds; they are not guessed without device evidence.

### Performance

- No new device performance claims. Existing clock and gesture hot paths keep bounded state caches; this release does not add speculative micro-optimizations.

### Architecture and maintenance

- A13 architecture vs A14 product capability review is statically closed. Existing capabilities are proven against the A13 ABI; Dynamic Island stays out of A13.

### Verification

- Static gates, unit tests, Release compile, Lint, R8, and signed-artifact inspection run before publication.
- DEVICE_VERIFIED = NO
- LOG_VERIFIED = NO
- No ADB; this release does not claim on-device or MIUI/HyperOS runtime verification.

### Artifact

- File: `CustoMIUIzer-A13-r13.12.2.apk`
- versionName: `r13.12.2`
- versionCode: `140`

## r13.11.1 — 2026-08-08

`versionCode 137`, released as the completed Android 13 performance, lifecycle, and build-governance milestone.

### Core Changes

- Hardened SubFragment delayed-scrolling lifecycle: pending callbacks are cancelled when the View is destroyed, preventing delayed actions on invalid Views.
- Hardened AppSelector asynchronous app-list loading by using the application context, input snapshots, and owner cleanup to reduce Activity/View lifecycle coupling.
- Hardened ActivitySelector asynchronous loading so results are only committed within the current valid View lifecycle, while preserving the existing re-query behavior on View recreation.
- Optimized the status-bar clock's default-format hot path by caching stable format-conversion and resource-resolution results, reducing repeated work on every time update.
- Preserved existing system time format, seconds, 12/24-hour mode, AM/PM, leading zero, and custom-format behavior.
- Completed Android 13 Release compilation, unit tests, Lint, R8, strict dependency verification, signing, and core on-device loading verification.

### Compatibility Notes

- MIUI 14 / Android 13 remains the primary target.
- HyperOS 1 / Android 13 SystemUI customizations depend on the specific ROM internal classes and system-app versions; a missing target only affects the corresponding feature and does not prevent other module functions from loading.
- No numerical claims are made for memory, CPU, GC, or power-consumption improvements without completed device metric sampling.

## r13.10.1 — 2026-08-06

`versionCode 135`, targeting MIUI 14 / Android 13, capability-detected HyperOS 1 / Android 13 compatibility, `arm64-v8a`, and libxposed API 101/102.

### Core Changes

- Split SystemUI, Launcher, `system_server`, and regular-app entry points into process-routed Installers. Stable feature identities, process scopes, install phases, and install-once state prevent unrelated loading and duplicate installation.
- Hardened early preference snapshots, empty-snapshot handling, concurrent loading, and failed-install state so preference updates cannot incorrectly reset installed Hooks or trigger duplicate installation.
- Improved MIUI 14 and HyperOS 1 / Android 13 environment detection, Hook Contracts, target resolution, and variant selection. Missing targets skip only the affected feature without mixing candidates.
- Unified Hook, reflection, Receiver, Observer, delayed-callback, and diagnostics boundaries. Ordinary compatibility failures remain isolated, while direct or wrapped `OutOfMemoryError`, `ThreadDeath`, and `VirtualMachineError` continue to propagate.
- Completed owner, replacement, stale-state, and release paths for Receivers, Observers, Views, Handlers, and controllers, and removed blocking waits from selector UI paths.
- Hardened callback paths for call-interruption control, secure-window removal, temporary overlay hiding during screenshots, notification/share floating-window actions, and multi-window restrictions; aligned installation and compatibility boundaries across status bar, control center, volume, lock screen, and settings Hooks.
- Replaced Launcher animation-scale reflection with a direct API, cached HotSeats density, touch thresholds, and gesture state per View, and reused the install-time `BaseRecentsImpl` Class in FSG callbacks.
- Reworked DeviceInfo sampling around fixed buffers and byte-wise sysfs parsing, reducing periodic `Properties`, `RandomAccessFile`, Binder queries, and temporary objects while preserving sampling and failure backoff.
- Added runtime invariant, Hook-contract, source-hazard, ROM-compatibility, Release compilation, unit-test, Lint, R8, and dependency-integrity gates.
- Updated the build toolchain and dependency verification, removed the unused `miui.jar` and an invalid external annotation, and normalized shared ignore rules.

### Verification Scope

- The current code passes Python and Gradle static gates, Release Kotlin/Java compilation, Release unit tests, Release/Vital Lint, R8, strict dependency verification, Manifest checks, and Xposed metadata checks.
- The known deployed baseline is Redmi Note 11T Pro (`xaga`), MIUI `V14.0.10.0.TLOINXM`. HyperOS 1 feature availability depends on the ROM and system-app versions.

## r13.9.2 — 2026-08-01

- Cancelled unfinished lock-screen album-art work and released module-owned backgrounds, one-frame caches, and static processed results when the owner View detached;
- Set settings-page transitions to `350ms`;
- Reused the containing row's pressed state for switches and removed per-tap alpha animators;
- Added a dedicated concise LSPosed module summary.

### Historical Core Implementation Summary

The A13 line established an independent package and Android 13 maintenance path; delivered libxposed API 101/102 compatibility; separated System, SystemUI, and Launcher domains; performed staged Kotlin migrations; hardened resource and preference Hooks; governed lifecycles; bounded caches; added cancellable asynchronous work; defined fatal-error boundaries; and introduced Contract/Resolver compatibility diagnostics. Fine-grained history remains in Git commits and historical tags.

# SwitchNest Android v1.0.0-Beta-stable — release draft

Keep your phone online while managing your Switch 2 over a local-only hotspot.

## Highlights

- Android offline hotspot with Wi-Fi Direct and LocalOnlyHotspot options.
- Phone internet access through mobile data or Wi-Fi, subject to device support.
- FTP Manager with matching list views, multiple selection, file/folder transfers and progress.
- Homebrew Store + Manager with community catalogs, GitHub releases, NRO installation and ZIP downloads.
- Optional PC Hotspot mode in Advanced Settings.
- Adaptive app icon, dark/light themes and installation confirmation.

## Beta-stable build

Android CI #489 passed for commit `4e97d4fabc0f60df54badaf9c3a929ded911aac1` (compilation, unit tests, lint and debug APK build).

[Beta-stable APK artifact](https://github.com/blueshockz47/SwitchNest-Android/actions/runs/45965549430/artifacts/15183350938)

Release tag: `v1.0.0-Beta-stable`. Asset filename: `SwitchNest-Android-v1.0.0-Beta-stable.apk`. Mark as pre-release. This documentation update does not change application code.

Android 10+. A compatible running console FTP server is required. Verify IPv4/IPv6 client internet isolation before connecting the console. No guarantee against updates or bans is provided.

## Before publishing

- Complete remaining hardware acceptance tests in BETA-TESTING.md.
- Verify source and third-party license obligations and choose the project license.
- Establish a persistent APK signing key and verify update compatibility.
- Confirm the final version and build from its exact source commit.
- Verify APK signature and SHA-256; attach a single clearly named APK and checksum to the release.
- Review README, screenshots and logs for private details.
- Obtain owner approval before merging, changing repository visibility, tagging or publishing.

This is a draft, not a published stable release.

# SwitchNest Android

Native Android companion for Nintendo Switch 2 homebrew workflows.

**Version: 1.0.0-beta.1 — release candidate, not yet a public stable release.**

## Features

- Local-only hotspot using Wi-Fi Direct or Android LocalOnlyHotspot (AndroidShare).
- FTP Manager with phone and console browsing, file and recursive folder transfers, queue, cancellation, progress and ETA when sizes are known.
- Homebrew Manager with curated and community catalogs, GitHub release browsing, NRO/ZIP staging, installation, verified backups and guarded updates/removal.
- Optional daily catalog checks and prerelease monitoring; no automatic installations.
- Dark/light themes and responsive layout.

## Requirements

Android 10 (API 29) or newer; Wi-Fi Direct support varies by device. No root or developer mode required for the intended workflow. A running compatible FTP server on the console is required. The app does not install exploits or send payloads.

## Installation

1. Sign in to GitHub with repository access and open the successful Android CI run under Actions.
2. Download the APK artifact, extract the archive and open the APK on Android.
3. Allow installation from that source if prompted. Only install builds you trust.
4. Grant nearby Wi-Fi permissions (or location permission on older Android versions) when requested.
5. Choose the hotspot backend, configure credentials and start the hotspot.
6. Join the displayed network on the console. If needed, use the displayed local compatibility proxy settings.
7. Start the console FTP server, discover its address or enter it manually, then connect in FTP Manager.
8. Choose a phone folder through Android's storage picker.

CI builds may use debug signing. An APK signed with a different key cannot update an existing installation in place. Back up important app data before uninstalling.

## Safety and limitations

- Wi-Fi Direct and LocalOnlyHotspot behavior is device dependent. Host Wi-Fi/5G coexistence was reported working on Xperia 1 IV; complete client IPv4/IPv6 internet isolation is not established. Do not rely on this app as a security boundary or guarantee against console updates.
- FTP is unencrypted. Use a trusted local network and verify the console address.
- Existing files are not intentionally overwritten. Interrupted folder transfers or first-time installations can leave partial destination files or directories.
- Homebrew archives are third-party software. SHA-256 is checked against a published digest when available; this does not establish publisher trust.
- Update/removal supports guarded NRO transactions; parked backup files may remain. Release differences are not necessarily newer versions.
- Artwork is an optional GitHub owner avatar, not application-specific artwork.
- Background checks depend on Android scheduling, connectivity and notification permissions.
- No payload loader, USB bridge or 90DNS functionality is included.

## Development

Kotlin, Jetpack Compose, Java 17, Android SDK 35. Use the repository Android CI workflow for unit tests and APK builds. See [beta acceptance checklist](BETA-TESTING.md).

Independent project; not affiliated with Nintendo.

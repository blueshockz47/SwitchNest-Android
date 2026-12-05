# Updating SwitchNest Android from GitHub

Open **Settings → Check for app updates**. The app checks published releases
in this project's GitHub repository. If an update is offered, choose to
download it. Android's system installer asks for confirmation. Android may
first ask you to allow **Install unknown apps** for SwitchNest; return to
Settings after granting permission to continue. No background or silent
installation is performed.

## Publish an update

1. Keep the application ID `com.switchnest.android`. Increase the
   `versionCode` in `app/build.gradle.kts` and set a new `versionName`.
2. Build an APK for your release. Sign it using the **same signing key as
   the installed APK**. Keep the keystore and passwords on your signing
   machine or in your existing approved signing workflow. Do not commit
   them to GitHub or post them in chat.
3. Publish a new GitHub release in `blueshockz47/SwitchNest-Android`. Use a
   new tag matching the version name with a leading `v` (for example
   `v1.0.2-Beta`). Attach one complete, signed APK named like
   `SwitchNest-Android-v1.0.2-Beta.apk`, not only a ZIP or split APK.
   GitHub must report the attached APK's SHA-256 digest.
4. On a device with the previous build signed by the same key, check for
   updates and accept the Android install prompt. Confirm settings survive
   and the displayed version increases.

The app checks the downloaded APK's size, SHA-256, package name, signing
certificate, and version code before handing it to Android. Uploading a
new file under an old tag or without increasing the version code is not
a supported way to ship an update.

## Existing beta and preview builds

The published `v1.0.0-Beta-stable` APK uses an Android debug signing
certificate. Debug keys from different computers or hosted runner jobs
are not interchangeable. This preview's Actions APK is for testing and
is not a replacement for a release signed with your original key.

Use Android SDK Build Tools to compare signing certificate SHA-256 digests:

```text
apksigner verify --print-certs previously-published.apk
apksigner verify --print-certs next-release.apk
```

If the original key is unavailable, Android will not update that
installation in place. A switch to a new persistent signing key requires
a one-time migration: back up anything you need first, then uninstall
and install the newly signed build. Uninstalling can remove app data.
Keep that same new key for all future releases. Do not make this change
just to try a debug preview if you need to preserve your existing install.

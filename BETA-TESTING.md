# Beta acceptance checklist

Record device model, Android version, APK commit, console firmware and FTP server version for each test. Use disposable test files and verified backups.

- [ ] Clean install and update from prior alpha with matching signing key.
- [ ] Wi-Fi Direct start/stop/restart and permission denial.
- [ ] AndroidShare start/stop/restart.
- [ ] Phone retains Wi-Fi internet while console local FTP works.
- [ ] Phone retains mobile data while console local FTP works.
- [ ] Independently verify client IPv4 and IPv6 internet isolation; DNS failure alone is insufficient.
- [ ] FTP discovery and manual endpoint, incorrect endpoint rejection.
- [ ] Upload/download files and compare hashes.
- [ ] Recursive nested folders, empty folders, duplicate destination rejection.
- [ ] Cancel transfers and inspect partial destination.
- [ ] Homebrew release browsing, ZIP/NRO staging and install using test package.
- [ ] Verified backup, guarded update, removal and restore.
- [ ] Interrupted install/update recovery with disposable files.
- [ ] Artwork fetch/cache and notification permission/delivery.
- [ ] Portrait/landscape, large font, TalkBack, long directory browsing.
- [ ] Extended session memory, battery and reconnect testing.
- [ ] Review signing, dependency security and hotspot lifecycle before public release.

CI success is not a substitute for these checks. Do not mark untested devices or isolation guarantees as supported.

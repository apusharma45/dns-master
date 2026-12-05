# Development and releases

The Android application ID is `com.slowdns.connect`. Production downloads are signed release APKs. Debug APKs are only for local development and must not be distributed as updates to production installs.

## Build locally

Use Android Studio, SDK Platform 35, JDK 17, Gradle 8.9, Git, Go 1.21.13, and an ARM64 Android 10+ device. This project targets Android 14.

1. Clone `https://www.bamsoftware.com/git/dnstt.git` and check out `0c5c52a57d899c05428c116898941761a2ed83c2`.
2. Run `bash ./build-dnstt.sh ../dnstt` from Bash/WSL in this project.
3. Download the Android AAR from [HEV 2.20.0](https://github.com/heiher/hev-socks5-tunnel/releases/tag/2.20.0) as `app/libs/hev-socks5-tunnel.aar`.
4. Sync/build in Android Studio, or run `gradle :app:testDebugUnitTest :app:assembleDebug`.

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.


## Permanent signing

The signing key is kept outside this repository, with a private local backup and encrypted GitHub Actions repository secrets. Never commit private keys, passwords, or decoded keystores. Do not regenerate the key for new versions.

CI uses these repository secrets:

- `SLOWDNS_SIGNING_KEYSTORE_BASE64`
- `SLOWDNS_SIGNING_STORE_PASSWORD`
- `SLOWDNS_SIGNING_KEY_ALIAS`
- `SLOWDNS_SIGNING_KEY_PASSWORD`

Gradle reads `ANDROID_KEYSTORE_PATH`, `ANDROID_STORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`. A release build fails when these are missing. `.github/release-signing-cert.sha256` pins the public signing identity; CI verifies the finished APK against it before publishing. The keystore is PKCS12.

Keep an offline/private backup of the permanent keystore and its passwords. Losing the signing key prevents normal updates to existing installs. Old disposable debug certificates are intentionally not used by releases.

## Publish an update

1. Increase both `versionCode` and `versionName` in `app/build.gradle`.
2. Update `.github/release-notes.md` for users.
3. Push the changes. Run **Build SlowDNS Connect APK** with **Publish a GitHub release** enabled, or push the matching version tag such as `v1.4.2`.
4. The workflow tests the app, builds a signed release, checks native components and signing identity, and publishes the APK and SHA256 checksums. It refuses to overwrite an existing release.

The release asset `SlowDNS-Connect-arm64.apk` has a stable filename so the README's latest-download link stays valid. The first permanently signed release requires one reinstall for users of the earlier disposable debug builds. Subsequent releases keep the signing identity and update in place.

## Locked connection implementation

This UX release preserves the working transport, packet forwarding, DNS mapping, keep-alive/retry behavior, buffers, routing, and settings defaults. The package rename updates the app's own identifiers and VPN exclusion automatically through `getPackageName()`.

GitHub builds pin the DNS engine to revision `0c5c52a57d899c05428c116898941761a2ed83c2` and Go `1.21.13`, recovered from the working v1.2.0 APK. The rebuilt ARM64 DNS binary must match that APK's SHA256 `52aedaa3b8b3e90e19167644325ddf997498d63d2fe95f451f79f0111772c2d2`. HEV remains `2.20.0` and JSch remains `2.28.4`.

The VPN carries IPv4/IPv6 TCP through SSH. HEV maps system DNS locally at 198.18.0.2 and sends hostnames through SSH for remote resolution. Explicit DNS traffic to 1.1.1.1 and TCP queries to the VPN resolver use DNS over TCP through SSH. Unsupported UDP, including QUIC, receives a local ICMP port-unreachable response to encourage TCP fallback. Arbitrary UDP requires an additional server-side relay and is not supported here.

The app's outer traffic is excluded from the VPN to avoid a routing loop. Recoverable SSH reconnects retain the VPN interface. Bounded download queues isolate stalled consumers. SSH host keys are automatically accepted inside the public-key-authenticated dnstt tunnel; SSH endpoint identity is not independently verified. These behaviors are unchanged.

Android Always-on VPN and recovery after process termination or reboot remain disabled. Saved passwords remove the need to retype credentials; they do not automatically connect after reboot. A wake lock can increase battery use, and Android/manufacturer restrictions can still stop background work.


## Profiles and tests

Profiles and passwords are saved as plain JSON in the app-private directory, as requested. Legacy encrypted v1.3.0 profiles have a read-only migration path. Portable `.sdns` files are versioned JSON; passwords are optional on export. Imports do not alter global connection settings.

Run `gradle :app:testDebugUnitTest` for the regression suite. Android UI tests use Robolectric, render previews, and cover the password eye, fixed log controls, profile actions, tab navigation, and power icon states. Test reports are uploaded by CI. App signing/release packaging must not change the locked connection code or native engine.

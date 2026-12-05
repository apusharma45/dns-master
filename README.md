# SlowDNS Connect

Native Android VPN client using dnstt -> SSH -> authenticated local SOCKS5 -> HEV/Android VPN. The application ID and Java namespace are `com.slowdns.connect`; the launcher and notification name are **SlowDNS Connect**.

Tabs remain **Profiles | Home | Log**, with a simple horizontal slide between tabs. Home has a circular power/connect button and a green selected-profile card. The power glyph is drawn inside the button itself so elevation changes cannot cover it; UI tests check visibility in normal, pressed, disabled, and restored states. This package installs separately from the earlier `com.slowdns.client` app and cannot read that app's private data. First launch has no prefilled profiles.

## Profiles

- **Add profile** opens an editor. Fields are ordered: profile name, SSH host, SSH port, SSH username, SSH password, DNS resolver, SlowDNS NS, and SlowDNS public key.
- Saved profiles appear vertically, with a radio button on the left and an edit icon on the right. Tapping the row or radio selects that profile for the next connection. The edit icon only edits; saving an existing profile preserves the selected profile and list order. A newly added profile is selected automatically.
- Each row has a Delete icon immediately left of Edit. Deletion asks for confirmation; the editor contains no Delete action. Deleting the selected profile selects the first remaining profile. Deleting all profiles leaves the list empty.
- Profiles, selection, and passwords are saved as plain UTF-8 JSON in the app-private `profiles.json` file. Passwords are not encrypted, as requested. The eye beside the password shows/hides the exact saved value without changing it. Passwords remain available after disconnecting, closing, or restarting the app and are never written to the log.
- Existing v1.3.0 encrypted profiles are decoded once with the existing device key, written to plain storage, verified, and then removed from the old encrypted file. New saves never encrypt passwords or generate encryption keys. Damaged or inaccessible storage is reported without automatically replacing it.
- Selecting or editing profiles does not restart an active VPN. Changes apply to the next connection. Connection settings remain separate from profiles.

## Import and export

The portable configuration extension is **`.sdns`**. Use **Import .sdns** and **Export .sdns** in Profiles; Android's system file picker handles local or supported cloud storage without broad storage permission.

Exports can contain the selected profile or all profiles. Passwords are excluded by default; choose **Include saved passwords** to include them. Exported files are readable UTF-8 JSON, so a file containing passwords also contains those passwords in readable form. Device-local storage is separate from this portable format.

Imports validate the format, version, field types, ports, selected ID, and size before saving anything. They append copies with fresh IDs and preserve existing profiles and selection; importing into an empty list uses the imported selection. Files are limited to 1 MiB and the app supports up to 100 profiles. An invalid file cannot replace saved profiles. Global performance/connection settings are neither exported nor imported.

The format identifier is `slowdns-connect`, version `1`. The document contains `selectedProfileId` and a `profiles` array; each profile includes `id`, `name`, `host`, `port`, `username`, optional `password`, `resolver`, `ns`, and `publicKey`.

## Connect and logs

Create or import a profile, then tap **Connect** on Home and approve Android's VPN prompt. Allow notifications on Android 13 or later to see connection status and the notification's Disconnect action. The full 64-character hexadecimal SlowDNS public key and SSH account credentials are required. A separate SSH fingerprint field is not required.

The Log shows diagnostic milestones: starting, DNS client readiness, SSH server response, secure-channel setup, authentication method/success, the informational SSH SHA256 fingerprint, connected/disconnected state, errors, and retries. Protocol proposals, raw key-exchange chatter, and repeated setup details stay hidden. The fingerprint remains informational and does not change host-key acceptance. TCP flow counters, periodic traffic summaries, and unsupported-UDP debugging notices are hidden. Fixed **Clear** and **Copy** buttons stay above the scrolling entries; Copy uses exactly the visible log format.

Home's gear opens the existing keep-alive, wake-lock, retry-limit, and fixed-wait settings. Defaults remain keep-alive on, wake lock on, five retries, and a fixed two-second wait. Zero means unlimited retries. Settings apply on the next connection; the retry count resets after a connection lasts at least 30 seconds. Permanent authentication errors stop immediately.

## Locked connection implementation

This UX release preserves the working transport, packet forwarding, DNS mapping, keep-alive/retry behavior, buffers, routing, and settings defaults. The package rename updates the app's own identifiers and VPN exclusion automatically through `getPackageName()`.

GitHub builds pin the DNS engine to revision `0c5c52a57d899c05428c116898941761a2ed83c2` and Go `1.21.13`, recovered from the working v1.2.0 APK. The rebuilt ARM64 DNS binary must match that APK's SHA256 `52aedaa3b8b3e90e19167644325ddf997498d63d2fe95f451f79f0111772c2d2`. HEV remains `2.20.0` and JSch remains `2.28.4`.

The VPN carries IPv4/IPv6 TCP through SSH. HEV maps system DNS locally at 198.18.0.2 and sends hostnames through SSH for remote resolution. Explicit DNS traffic to 1.1.1.1 and TCP queries to the VPN resolver use DNS over TCP through SSH. Unsupported UDP, including QUIC, receives a local ICMP port-unreachable response to encourage TCP fallback. Arbitrary UDP requires an additional server-side relay and is not supported here.

The app's outer traffic is excluded from the VPN to avoid a routing loop. Recoverable SSH reconnects retain the VPN interface. Bounded download queues isolate stalled consumers. SSH host keys are automatically accepted inside the public-key-authenticated dnstt tunnel; SSH endpoint identity is not independently verified. These behaviors are unchanged.

Android Always-on VPN and recovery after process termination or reboot remain disabled. Saved passwords remove the need to retype credentials; they do not automatically connect after reboot. A wake lock can increase battery use, and Android/manufacturer restrictions can still stop background work.

## Build on GitHub

1. Push this repository including `.github/workflows/build-apk.yml`.
2. Open **Actions -> Build SlowDNS Connect APK -> Run workflow**.
3. Download **SlowDNS-Connect-Android-ARM64-debug** from the successful run and extract `app-debug.apk`.

The workflow builds the pinned native engine, fetches the pinned HEV library, runs JVM tests, builds the APK, and verifies bundled native components.

## Build locally

Use Android Studio, SDK Platform 35, JDK 17, Gradle 8.9, Git, Go 1.21.13, and an ARM64 Android 10+ device. This project targets Android 14.

1. Clone `https://www.bamsoftware.com/git/dnstt.git` and check out `0c5c52a57d899c05428c116898941761a2ed83c2`.
2. Run `bash ./build-dnstt.sh ../dnstt` from Bash/WSL in this project.
3. Download the Android AAR from [HEV 2.20.0](https://github.com/heiher/hev-socks5-tunnel/releases/tag/2.20.0) as `app/libs/hev-socks5-tunnel.aar`.
4. Sync/build in Android Studio, or run `gradle :app:testDebugUnitTest :app:assembleDebug`.

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Validation

Tests cover profile selection and editing, append-only imports, password-inclusive and password-free file round trips, invalid files, decoding a fixed v1.3.0 encrypted fixture, and saved-password authentication against a real local SSH server. Android UI tests verify plain storage/reload, the eye control, Delete/Edit placement, circular button dimensions, tab navigation, fixed Clear/Copy controls, and clipboard contents. The workflow uploads test reports and rendered Home/Profiles/Log previews. The existing transport regressions remain unchanged. Live account authentication still needs a phone retest; storage encryption was not passed to SSH as ciphertext in v1.3.0.

# SlowDNS for Android

An SSH-first Android VPN client. Home shows the selected profile at the top and the connection card centered underneath. Profiles is on the left with one editable SG3 profile. The timestamped Log is on the right. From Home, swipe right for Profiles and left for Log, or tap the bottom tabs.

## Build on GitHub without a local SDK

1. Commit the contents of this folder to the root of a GitHub repository. Include the hidden `.github/workflows/build-apk.yml` folder structure. If uploading in the GitHub website skips the hidden folder, use **Add file → Create new file** and paste the workflow at that exact path.
2. On the repository's default branch, open **Actions → Build SlowDNS APK → Run workflow**.
3. Open the successful run. Under **Artifacts**, download **SlowDNS-Android-ARM64-debug** and extract `app-debug.apk`.

The runner installs the SDK, Go and Gradle. Enter server credentials on your phone after installation.

## Build on your computer

You need Android Studio with Android SDK Platform 35, JDK 17 for Gradle, Git, a Go toolchain meeting the dnstt checkout's requirements, and an ARM64 Android device running Android 8 or later. This project targets Android 14. Android Studio can obtain Gradle during project setup. It downloads JSch and the Android Gradle plugin during sync.

1. Extract the ZIP. On your computer, open Bash in the extracted `SlowDNS-Android-v1` folder. On Windows, use WSL Bash from the same project folder.
2. Build the bundled DNS client:

   ```bash
   git clone https://www.bamsoftware.com/git/dnstt.git ../dnstt
   bash ./build-dnstt.sh ../dnstt
   ```

3. On the same computer, open the [HEV Socks5 Tunnel releases](https://github.com/heiher/hev-socks5-tunnel/releases) page. Download the Android AAR from a tagged release with the `hev.htproxy.TProxyService` binding (2.18.0 or later). Save it as `app/libs/hev-socks5-tunnel.aar` inside the project. The AAR must include its Java binding and ARM64 native library.
4. Open the extracted project in Android Studio and sync Gradle. Connect your Android phone by USB with USB debugging enabled and click **Run**, or build a debug APK from the **Build** menu. The default Gradle APK path is `app/build/outputs/apk/debug/app-debug.apk`.

## Configure and test on your Android phone

1. Open **Profiles** and check the prefilled SG3 endpoint, port, UDP DNS resolver and SlowDNS NS. The resolver field takes a DNS hostname or IP address and uses UDP port 53.
2. Add your SSH username and password and the full SlowDNS public key. No SSH host key fingerprint is required.
3. Save, then tap **Connect** and approve Android's VPN prompt. On Android 13 or later, allow notifications to see VPN status and Disconnect in the notification drawer. If previously denied, enable notifications in Android app settings. Read **Log** for DNS startup, SSH authentication, VPN events, and traffic totals every 30 seconds. The password stays in memory while the app screen or VPN session is active.
4. After **VPN connected**, open a browser and load an HTTPS page. An end-to-end check requires a working provider account, a dnstt-compatible tunnel endpoint, and permission for SSH direct TCP forwarding, including TCP port 53 to the VPN DNS resolver.
5. Test YouTube, Instagram, and several HTTPS pages using the same SG3 account and network as your other client. Then lock the screen for several minutes and switch between Wi-Fi and mobile data. Check the Log for traffic progress, connection failures, and reconnection. Tap Disconnect from Home or the ongoing notification.

## v1 scope

- The VPN routes IPv4 and IPv6 TCP traffic through SSH. HEV answers system DNS locally at 198.18.0.2 with mapped addresses and forwards the hostname through SSH, so the SSH server resolves it. This avoids a separate DNS-over-TCP round trip for each query. Explicit DNS traffic to 1.1.1.1 and TCP queries to the VPN resolver still use DNS over TCP through SSH; fallback UDP DNS requests run concurrently with bounded workers.
- SSH cannot relay arbitrary UDP without an additional server-side relay. Unsupported UDP, including QUIC, receives a local IPv4/IPv6 ICMP port-unreachable response to encourage TCP fallback. This does not add UDP support or guarantee fallback in every app. UDP-only apps may still fail. A datagram socket pair preserves packet boundaries between the VPN interface and HEV.
- The VPN app's own traffic is excluded from the VPN so the outer DNS tunnel can reach the selected resolver without a routing loop. After the VPN is established, recoverable SSH reconnects keep its TUN interface open. Disconnect or terminal errors release it.
- Reconnect uses SSH keepalives (30-second interval, four missed replies) and exponential backoff, with retries woken by underlying network changes. A partial CPU wake lock is held only during the VPN session to keep forwarding active with the screen off; this uses additional battery. The foreground notification provides status and Disconnect. Android or manufacturer power restrictions can still interrupt service. Android Always-on VPN and reconnect after process termination or reboot are disabled in this version because credentials are kept in memory. V2Ray is outside v1.
- SSH uses JSch's default key exchange settings and automatically accepts SSH host keys inside the dnstt tunnel. The SlowDNS public key authenticates the dnstt server; the SSH endpoint's identity is not independently verified. The existing SG3 profile screenshots establish fields but do not verify dnstt compatibility, SSH forwarding privileges, or algorithm compatibility for the server behind SlowDNS.

GitHub Actions runs JVM tests and builds the ARM64 APK, including checks for the native libraries. Packet-policy tests cover TCP/DNS forwarding, IPv4/IPv6 UDP rejection and checksums, extension headers, fragments, and malformed input. SOCKS tests cover authentication and unsupported commands. The earlier version connected successfully on a phone; the current changes still need live SG3 throughput, app compatibility, screen-off, and network-switch testing.

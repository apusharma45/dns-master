# SlowDNS for Android

An SSH-first Android VPN client. Home opens in the center with the selected profile and Connect. Profiles is on the left with one editable SG3 profile. The timestamped Log is on the right. From Home, swipe right for Profiles and left for Log, or tap the bottom tabs.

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
2. Add your SSH username and password, the full SlowDNS public key, and a trusted `SHA256:…` SSH host key fingerprint for the SSH endpoint behind the tunnel. Get the fingerprint from the provider or compare it against an independently verified key. A direct SSH endpoint on the same host can have a different key.
3. Save, then tap **Connect** and approve Android's VPN prompt. Read **Log** for DNS startup, SSH authentication, and VPN events. The password stays in memory while the app screen or VPN session is active.
4. After **VPN connected**, open a browser and load an HTTPS page. An end-to-end check requires a working provider account, a dnstt-compatible tunnel endpoint, and permission for SSH direct TCP forwarding, including TCP port 53 to the VPN DNS resolver.
5. Leave the app, lock the screen, and try switching between Wi-Fi and mobile data. The foreground service keeps the session running and retries after detecting a dropped SSH connection. Tap Disconnect from Home or the ongoing notification.

## v1 scope

- The VPN routes IPv4 and IPv6 TCP traffic through SSH. System DNS goes to 1.1.1.1 through SSH using DNS over TCP. General UDP traffic (including QUIC) is unsupported. Some apps may require UDP and may fail to connect.
- The VPN app's own traffic is excluded from the VPN so the outer DNS tunnel can reach the selected resolver without a routing loop. After the VPN is established, recoverable SSH reconnects keep its TUN interface open. Disconnect or terminal errors release it.
- Reconnect uses SSH keepalives and exponential backoff. Android Always-on VPN and reconnect after reboot are disabled in this version. V2Ray is outside v1.
- SSH uses JSch's default key exchange settings and strictly checks the saved SSH fingerprint. The existing SG3 profile screenshots establish fields but do not verify dnstt compatibility, SSH forwarding privileges, or algorithm compatibility for the server behind SlowDNS.

Source checks and local SOCKS tests with a mock SSH channel passed. APK compilation, Android execution, native engine integration, and a live SG3 session still require local verification.

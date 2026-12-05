# SlowDNS Connect

A simple Android app for saving SlowDNS profiles and connecting with one tap.

**[Download the latest APK](https://github.com/apusharma45/dns-master/releases/latest/download/SlowDNS-Connect-arm64.apk)**

Requires Android 10 or newer on a 64-bit phone. You need connection details from your SlowDNS/SSH provider.

## Install

1. Download the APK using the link above and open it on your phone.
2. Allow installation from your browser or file manager if Android asks.
3. Open **SlowDNS Connect**.

**Moving from an older test version?** Export your profiles first, choosing **Include saved passwords** if you want to keep them. Uninstall the old app once, install this release, and import your backup. Future releases can be installed as updates without uninstalling.

## Connect

1. Open **Profiles** and tap **Add profile**, or import an `.sdns` file.
2. Enter the details supplied by your provider and save.
3. Tap the profile you want to use.
4. Open **Home**, tap the circular **Connect** button, and allow Android's VPN request.

Passwords stay saved, and the eye button lets you check what you entered. Use the pencil icon to edit a profile or the trash icon to delete it.

## Back up and share

In **Profiles**, use **Export .sdns** to save one profile or all profiles. Passwords are left out unless you choose to include them. Keep files containing passwords private.

Use **Import .sdns** to restore a backup or add a shared profile.

## Settings and help

The gear on Home contains keep-alive, wake-lock, and retry options. Saved settings apply the next time you connect.

If a connection fails, open **Log** to see where it stopped. **Copy** copies the log for sharing; **Clear** empties it.

For build instructions and development details, see [CONTRIBUTING.md](CONTRIBUTING.md).

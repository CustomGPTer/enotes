# ENotes security

This page explains how ENotes protects your notes, in plain terms, with pointers to the code so anyone can check it.

## What ENotes protects against

- **Someone picking up your phone.** ENotes opens only with your password, with optional fingerprint unlock. After three wrong tries the wait grows, and you can choose to wipe everything after 10 wrong tries in a row.
- **Someone copying the app's files.** Every note is encrypted, and is useless without your password and your phone.
- **Leaks through the system.** Screens are hidden from screenshots and the recent-apps preview.

## How notes are encrypted

1. **Your password is stretched with Argon2id** (64 MiB of memory, 3 passes, a random salt) (`crypto/Crypto.kt`).
2. **Notes are encrypted with AES-256-GCM**, which also detects any change (`crypto/Crypto.kt`).
3. **A second lock in the phone's security chip.** The key is wrapped again by a key inside Android Keystore (StrongBox where the phone has one). That key can't be copied out, so every guess has to be made on your phone (`crypto/DeviceKey.kt`).
4. **Wrong tries are recorded while locked** but sealed with X25519, so the record can only be read once you unlock (`crypto/SealedBox.kt`, `data/Vault.kt`).

## Internet

ENotes has no internet permission. Links to torusapps.com open in your own browser. Camera and microphone are used only for photos and voice notes you add, and notifications for reminders. No adverts, trackers or analytics.

## Check the APK matches this code

Every release is checked automatically: the **Verify release** workflow builds ENotes from this source and compares every file inside the published APK with its own build. The only files allowed to differ are the signature files, which only the original signing key can make, and Android's start-up speed hints in `assets/dexopt/`, which the build tools write slightly differently on each machine. You can run the same check yourself with `.github/verify_apk.py`.

## Reporting a problem

If you find a security problem, please email **hello@torusapps.com** with "ENotes security" in the subject, rather than opening a public issue. Reports are read by the developer, and confirmed issues are fixed and credited (with your permission) on torusapps.com.

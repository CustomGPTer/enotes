<p align="center"><img src="screens/enotes-icon.svg" width="96" height="96" alt="ENotes icon"></p>

<h1 align="center">ENotes</h1>

<p align="center"><b>Encrypted notes, scans, drawings and recordings that never go online.</b><br>A free Android app. No adverts, no tracking, no internet access.</p>

<p align="center"><a href="https://torusapps.com/enotes/"><b>Download ENotes APK</b></a> &nbsp;·&nbsp; <a href="https://torusapps.com/apps/">All Torus apps</a> &nbsp;·&nbsp; <a href="https://torusapps.com/enotes/privacy/">Privacy policy</a></p>

<p align="center"><img src="screens/enotes-1.webp" width="180" alt="ENotes home screen with notes and checklists"> <img src="screens/enotes-2.webp" width="180" alt="ENotes note with a checklist, a link and a reminder"> <img src="screens/enotes-3.webp" width="180" alt="ENotes note with a photo and an S Pen drawing"> <img src="screens/enotes-4.webp" width="180" alt="ENotes wrong tries log with a front-camera photo"></p>

## Open source

ENotes is free and open source under the [GNU GPL version 3](LICENSE), with the additional terms in [NOTICE](NOTICE). Anyone can read the code, check what it does and build it themselves.

- **Source code:** the [`ENotes/`](ENotes/) folder.
- **How it is secured:** [SECURITY.md](SECURITY.md) explains what it protects against and how.
- **Every release is checked:** the [Verify release](../../actions/workflows/verify.yml) workflow builds ENotes from this code and confirms the published APK matches it file for file (apart from its signature).
- **Forks are welcome,** but they must keep the credit "Based on ENotes by Jonathan Jackson – torusapps.com" in their About screen, use their own name and icon, and stay under GPL-3.0.
- **Questions and ideas:** [Torus Apps community](https://github.com/CustomGPTer/torus-community/discussions).

### Build it yourself

JDK 21 and the Android SDK:

```
cd ENotes
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :app:assembleRelease
python3 ../.github/verify_apk.py ENotes.apk app/build/outputs/apk/release/app-release-unsigned.apk
```

Without the signing files the build is left unsigned. The last line compares your build with an APK downloaded from torusapps.com or the Releases page.

## About ENotes

ENotes encrypts every note, checklist, photo, scan, drawing and recording on your phone, with S Pen drawing, PDFs, templates and reminders. It has no internet permission, so nothing in it can be sent anywhere by itself. From version 1.1 it has the same lock protections as [LockBox](https://torusapps.com/lockbox/), Torus Apps' encrypted private folder.

## How secure is ENotes?

Nobody can read your notes without your password or PIN: not the app's maker, not Google or Samsung, and not someone holding your phone. Here is why, in facts you can check.

- **AES-256-GCM on everything.** Every note, title, tag, folder name, search, photo, scan, drawing, recording and earlier version is encrypted before it is saved. Each piece is tied to its note, so nothing can be swapped or cut short without ENotes noticing.
- **Argon2id turns your password into the key.** It uses 64 MiB of memory and 3 passes for every guess, which takes about half a second on a phone. That cost is what makes guessing slow, and it can't be skipped.
- **A second lock in the phone's security chip.** The key is wrapped again by a key inside Android's hardware keystore (the StrongBox chip where the phone has one), and that key can't be copied out. Notes copied off the phone can't be opened anywhere else, so every guess has to be made on your phone.
- **Wrong tries are slowed and logged.** After 3 wrong tries the waits grow to 3 hours between tries. Changing the date and time doesn't shorten a wait, and restarting the phone starts it again in full. Every wrong try is written to an encrypted log, with an optional front-camera photo.
- **Nothing leaves the phone.** ENotes has no internet permission, and Android cloud backup is switched off for it, so Google never gets a copy.
- **No back door.** There is no account and no password reset. Only your password, your 24-character recovery code or your fingerprint (after your password since the last restart and within 72 hours) can open it.

### How long would guessing take?

| Your lock | Possible combinations | Guessing through ENotes on your phone (with the waits) | With the waits removed, at Argon2id's half a second a guess |
| :--- | ---: | ---: | ---: |
| 6-digit PIN | 1 million | About 340 years to try them all | About 6 days |
| 8-character password (letters, numbers, symbols) | About 6.6 million billion | Never, in practice | About 100 million years |
| Short sentence, such as "Blue van at 6 on Fridays" | Far more again | Never, in practice | Far longer than the age of the universe |

The waits allow about 8 guesses a day once they reach 3 hours. The last column is for someone who has broken into the phone itself and removed the waits. That's why ENotes recommends a password over a PIN.

No app can honestly promise to be "unhackable". What's left to protect is your password itself, and the phone: keep the password long and only for ENotes, and keep your phone updated.

### Writing

- **Rich notes and checklists:** Bold, italic, underline, highlight, colours, sizes, headings, quotes, bullets, numbers and tick-box checklists, with undo and redo.
- **Links between notes:** Type [[ to link to another note. Each note shows which notes link to it.
- **Templates:** Eleven ready-made, such as a daily to-do, a meeting or a site diary, and your own saved from any note.
- **Version history:** An earlier version is kept when you come back to a note and change it, up to the last 40, encrypted like everything else.
- **Folders, tags and smart folders:** Folders inside folders, colours, tags, pins and favourites, and smart folders such as unfinished to-do lists or notes with reminders.
- **Search:** Searches titles, text, tags and attachment names, on the phone, with recent searches kept encrypted. A recycle bin keeps deleted notes for 30 days.

### Adding

- **Photos that stay out of the gallery:** ENotes has its own camera, so photos go only into the note. Photos added from the gallery lose their location and camera details.
- **Document scanner:** Finds the page edges, straightens the page, and saves one page or many as a PDF in the note.
- **Drawing and the S Pen:** Pen, pencil, highlighter, eraser and lasso, with pressure, rubbing out with the S Pen's side button, and a pen-only mode. A laser pointer for showing someone your screen is never saved.
- **Voice recordings and PDFs:** Record straight into a note. Open PDFs inside ENotes, write on them and send a copy with your writing on it.
- **Reminders, widget and tile:** A reminder on any note, once or repeating. The notification only says “ENotes reminder”. A home-screen widget and a quick-panel tile start a new note.
- **Sharing and bringing notes in:** Send a note as a password-protected .enote file, a PDF, Markdown or text. Bring notes in from Google Keep, text and Markdown files.

### Locking

- **Password or PIN, chosen at setup:** ENotes asks you to set one the first time you open it, and says plainly which is strongest. Change it any time in Settings, then Security.
- **Fingerprint:** Quick for every day. ENotes still asks for the password after a restart and every 72 hours.
- **A lock on chosen notes and folders:** Give a note or a folder its own lock, so it needs a fresh unlock even while ENotes is open.
- **Locks itself:** When the screen turns off, after the time you choose away from the app, and, if you turn them on, when the phone is put face down or shaken.
- **Wrong tries are slowed:** After three wrong tries the waits grow: 30 seconds, then 1, 5, 15 and 30 minutes, 1 hour, then 3 hours each time. Wiping everything after ten wrong tries is optional.
- **Wrong tries are logged:** Every wrong password, PIN or recovery code is logged with the time, even while ENotes is locked. A card on the home screen tells you about new ones.
- **Photo of whoever gets it wrong:** Optional. The front camera takes one photo after each wrong try. It's encrypted straight away and never goes in your gallery.
- **A plainer name and icon:** Show ENotes on the home screen as Notes, Notepad, Memo, Lists or Journal.
- **Security check:** One screen shows what is protecting your notes and what you could do better.

### Read this first

- **Uninstalling ENotes deletes every note:** Your notes live inside the app and nowhere else. Updating is safe: install the new version over the old one and never uninstall first.
- **Keep a backup file off the phone:** Settings, Backup makes one encrypted file. It opens with the password you had when you made it. The phone's own backup leaves ENotes out on purpose.
- **Nobody can reset your password:** There is no account and no email reset. Write the 24-character recovery code on paper. Without the password or the code, the notes are gone for good.
- **No syncing between devices:** ENotes cannot go online, so it does not sync. To move notes, use a backup file or send a protected .enote file.

## Download the ENotes APK

- **Official download:** [torusapps.com/enotes](https://torusapps.com/enotes/), with the app's screens, release notes and privacy X-ray.
- **From GitHub:** the APK is attached to each release on the [Releases page](https://github.com/CustomGPTer/enotes/releases).
- **Needs:** Android 10 or later. **Works on:** phones, tablets, foldables.
- **Updates:** the free [Torus Apps](https://torusapps.com/torusapps/) app installs every Torus app and keeps them up to date.

## Privacy

| Adverts | Trackers | Internet access |
| :---: | :---: | :---: |
| None | None | No |

Full details: [privacy policy](https://torusapps.com/enotes/privacy/) and [terms of use](https://torusapps.com/enotes/terms/).

---

ENotes is developed by Jonathan Jackson and is one of the free Android apps at [Torus Apps](https://torusapps.com/), all with no adverts and no tracking. Questions: [hello@torusapps.com](mailto:hello@torusapps.com).

If it's useful to you, you can [buy me a coffee](https://torusapps.com/coffee?from=github). Even one helps, and nothing is ever locked.

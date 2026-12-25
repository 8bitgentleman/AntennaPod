# Handoff: build the real app on the Mac

Goal: replace the installed AntennaPod with the version from this branch, signed with the existing key, without losing data.
Written for a Claude session on the Mac, together with the owner and the phone.

| | Installed now (to be confirmed in step 2) | New |
|---|---|---|
| Package | `de.danoeh.antennapod` | the same |
| Version code | 3140097 | 3140098 |
| Version name | 3.14.0 | 3.13.0-beta1-highlights |
| Database | 3140000 | 311000004 |

The new version *name* looks lower on purpose: it follows upstream. Android only compares the version code.

## Rules

- **Never uninstall the app or clear its data.** If an install fails, stop and ask. Uninstalling deletes subscriptions, history, settings and downloads.
- **The upgrade is one way.** The old app cannot open the new database. The exports in step 2 are the way back.
- **Never print or copy `~/.gradle/gradle.properties`.** It contains the passwords of the signing key. The key and passwords never go into git.
- Do not use `/apod-deploy` for this first install. It skips the backup and the key check.
- Use the branch as it is. Merging it into `develop` is a separate decision.

## 1. Get the code

A separate folder leaves the existing checkout and any uncommitted work alone.

```bash
cd ~/Documents/Github-Repos/AntennaPod
git fetch origin claude/affectionate-pasteur-a8evfx
git worktree add --detach ../AntennaPod-highlights FETCH_HEAD
test -f local.properties && cp local.properties ../AntennaPod-highlights/
cd ../AntennaPod-highlights
source "$HOME/.sdkman/bin/sdkman-init.sh"
sdk env install
scripts/downloadSherpaOnnx.sh
```

The last command downloads the speech library, which is not in git, and checks it. If there is no `local.properties`, set `ANDROID_HOME`.

## 2. Save the current app and its data

Connect the phone. If an emulator is running too, set `ANDROID_SERIAL` to the phone's id from `adb devices`.

```bash
mkdir -p ~/AntennaPod-before-highlights
adb shell dumpsys package de.danoeh.antennapod | grep -E "versionCode|versionName"
adb pull "$(adb shell pm path de.danoeh.antennapod | head -1 | sed 's/package://' | tr -d '\r')" ~/AntennaPod-before-highlights/installed.apk
```

- The version code has to be lower than 3140098. If it is not, stop: raise `versionCode` in `app/build.gradle` first.

In the **real** app, not “AntennaPod Debug”, open Settings → Backup & restore and save each of these to the phone's Downloads folder:

| Export | Contains |
|---|---|
| **Database export** | Subscriptions, tags, settings per podcast, queue, history, favorites and highlights |
| **OPML export** | The list of subscriptions, readable by any podcast app |
| **Favorites export** | A readable list of favorite episodes |

Copy them to the Mac and check them:

```bash
cd ~/AntennaPod-before-highlights
adb shell 'ls /sdcard/Download/AntennaPodBackup-*.db /sdcard/Download/antennapod-*' | tr -d '\r' | while read -r F; do adb pull "$F" . < /dev/null; done
count() { sqlite3 "$1" "PRAGMA integrity_check;"; for T in Feeds FeedItems Queue Favorites PodcastHighlights; do echo "$T $(sqlite3 "$1" "SELECT COUNT(*) FROM $T;")"; done; }
count AntennaPodBackup-*.db | tee counts-before.txt
grep -o "xmlUrl" antennapod-feeds-*.opml | wc -l
```

If there are exports from several days, keep only the newest here. The first line of the counts has to be `ok`. `Feeds` can be higher than the number in the OPML file, because it also contains podcasts that were opened without subscribing.

**App settings and layout are not in any of these files.** The old app cannot export them, and Android does not let `adb` read them from a release build. Take a screenshot of each screen instead:

```bash
adb exec-out screencap -p > settings-user-interface.png    # open the screen on the phone first, use a new name each time
```

- [ ] Home, Queue, Inbox, Episodes and Subscriptions, with their sorting, filters and columns
- [ ] The navigation menu
- [ ] Settings → User interface, including the navigation items and swipe actions
- [ ] Settings → Playback, Downloads, Synchronization, Notifications, Integrations and Transcription

The exports can contain passwords of private podcast feeds, and the screenshots can show tokens. Keep the folder private and out of git.

**Do not continue until** the database check says `ok`, the OPML count is right and the owner has confirmed the screenshots.

## 3. Build

Find out which variant is installed. The free one has no Google Play services, so it has no Chromecast and no watch support.

```bash
TOOLS=$(ls -d "${ANDROID_HOME:-$HOME/Library/Android/sdk}"/build-tools/* | sort -V | tail -1)
"$TOOLS/aapt2" dump xmltree --file AndroidManifest.xml ~/AntennaPod-before-highlights/installed.apk | grep -c "com.google.android.gms"
```

`0` means free, anything else means play. Build the same variant:

```bash
cd ~/Documents/Github-Repos/AntennaPod-highlights
./gradlew assembleFreeRelease    # or assemblePlayRelease
```

The signing key is found through `releaseStoreFile` in `~/.gradle/gradle.properties`. If Gradle cannot find the file, the path is probably relative to the old folder. Ask the owner to change it to an absolute path.

## 4. Check the key before installing

```bash
NEW=app/build/outputs/apk/free/release/app-free-release.apk    # or play/release/app-play-release.apk
for APK in ~/AntennaPod-before-highlights/installed.apk "$NEW"; do "$TOOLS/apksigner" verify --print-certs "$APK" | grep "certificate SHA-256"; done
"$TOOLS/aapt2" dump badging "$NEW" | head -1
```

Both SHA-256 lines have to be identical, and the package has to be `de.danoeh.antennapod` with version code 3140098. If the lines differ, it is the wrong key: stop.

## 5. Install

```bash
adb install -r "$NEW"
```

A normal update keeps the data and nearly all settings. Known changes:

- **Bottom navigation is turned on**, as in upstream 3.13. To get the old layout back: Settings → User interface → Bottom navigation.
- **Two settings no longer exist** in upstream: “Pause for interruptions” and “High notification priority”.

Before doing anything else in the app:

1. Compare every screen with the screenshots, including the downloads. Restore what differs.
2. Make another **Database export**, copy it to `~/AntennaPod-before-highlights/after/` and run `count` on it. `Feeds`, `Favorites` and `PodcastHighlights` have to match `counts-before.txt`. `FeedItems` can grow and `Queue` can change when podcasts refresh. If anything is missing, stop and do not clear data.
3. Save a **full backup** (Settings → Backup & restore) and copy it to the Mac. It is new and includes the app settings, but no logins. Keep it private.

## 6. Check on the phone

The release build is shrunk, which broke transcription once before. So test transcription in this build even if it worked in the test app.

- [ ] Capture a highlight in a downloaded episode. Text appears. If not: `adb logcat -d | grep -iE "sherpa|WhisperTranscription|UnsatisfiedLink|FATAL"`
- [ ] The highlight starts and ends with a sentence
- [ ] Capture from the notification, with the screen off
- [ ] Capture from headphones: Settings → Playback → forward or previous button → Capture highlight. It is saved and vibrates
- [ ] Change the start and end of a highlight
- [ ] Search, star and the Starred filter. Dots on the seek bar
- [ ] Connect Roam with a graph token (Settings → Integrations). Send one highlight, edit it, then delete it with the box ticked. It is gone in Roam
- [ ] The same with Readwise
- [ ] Compare Moonshine Base and Parakeet Ultra: time until the text appears, battery and heat. Then choose the default

The debug app has its own data. Its highlights do not move over, and restoring its full backup in the real app would replace everything there.

## If something goes wrong

- **`INSTALL_FAILED_UPDATE_INCOMPATIBLE`:** wrong key. Nothing was changed. Do not uninstall.
- **`INSTALL_FAILED_VERSION_DOWNGRADE`:** the installed version code is higher. Raise `versionCode` and build again.
- **The app crashes after the update:** do not clear its data. Save `adb logcat -d -b crash` and fix it with a newer build, which keeps the data.
- **Going back to the old app** is the last resort, and only if the owner agrees: uninstall, install `installed.apk`, import the database export. Logins and downloads are lost, and app settings have to be set again from the screenshots.

## Afterwards

- Keep a copy of the signing key and its passwords somewhere other than the Mac. Without them, no update can ever be installed over this app.
- Remove the extra folder from the main checkout with `git worktree remove ../AntennaPod-highlights`. If git refuses because of files in it, look at them first.
- Report the checklist results, so that the default speech model and the merge into `develop` can be decided.

# AntennaPod — Claude Notes

This is a personal fork. The rules in `AGENTS.md` about only accepting triaged upstream issues do not apply to features added here; its code style rules do.

## Environment

Requires **JDK 21** via SDKMAN. To activate it in a shell before running Gradle:

```bash
export SDKMAN_DIR="/Users/mtvogel/.sdkman"
source "/Users/mtvogel/.sdkman/bin/sdkman-init.sh" 2>/dev/null
sdk env
```

If Homebrew's JDK is hardcoded in `~/.zshrc` (e.g. `export JAVA_HOME=".../openjdk@17/..."`), remove those lines — SDKMAN must own `JAVA_HOME`.

---

## Build & Deploy

Always build and install release, not debug:

```bash
# Build
./gradlew assembleRelease   # or assemblePlayRelease / assembleFreeRelease

# Install to connected device
adb install -r app/build/outputs/apk/play/release/*.apk

# Verify installed
adb shell pm list packages | grep de.danoeh.antennapod
```

Before any PR, run style checks:
```bash
./gradlew checkstyle spotbugsPlayDebug spotbugsDebug :app:lintPlayDebug
```

---

## ProGuard / R8 Rules for JNI

R8 will strip native JNI classes unless explicitly kept. Any class with a `native` method or loaded via `System.loadLibrary` needs a keep rule in `app/proguard-rules.pro`:

```
-keep class de.danoeh.antennapod.feature.highlight.WhisperTranscriptionService { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
```

This bit us before — debug builds work fine but release crashes because R8 strips the JNI bridge class.

---

## Architecture

New features go in their own Gradle module under `feature/`. See `:feature:highlight` as a reference.

| Concern | Pattern |
|---|---|
| HTTP | OkHttp3 (same as `GpodnetService`) |
| JSON | `org.json.JSONObject` / `JSONArray` — no Gson/Moshi |
| Database | Manual SQLite via `PodDBAdapter` singleton; `DBReader`/`DBWriter` static methods |
| Threading | `DBWriter` internal `dbExec` ExecutorService; UI via RxJava3 `Schedulers.io()` → `AndroidSchedulers.mainThread()` |
| Events | EventBus (`org.greenrobot.eventbus`) for cross-component signals |
| View binding | Enabled globally in `common.gradle`; binding class auto-generated from layout XML name |
| Preferences nav | `PreferenceActivity.openScreen(R.xml.xxx)` from `MainPreferencesFragment` |

New feature modules need `apply from: "../../playFlavor.gradle"` in their `build.gradle` — without it, Gradle can't resolve `free`/`play` flavor variants from `:storage:database` and other deps.

---

## Highlight Feature (`feature/highlight`)

Snipd-like capture: tap a button while listening → transcribe last N seconds on-device → edit → save to local DB and sync to Readwise/Roam.

**One-tap capture** (player toolbar button, notification button, headphone button if chosen in the playback settings)
1. The button posts `HighlightRequestEvent`. The notification and headphone buttons go through `Media3PlaybackService`, which cannot depend on this module. Playback continues
2. `QuickCapture` stores the highlight at once without text (`TEXT_PENDING`), requests every configured sync service, plays a sound and vibrates
3. `HighlightTranscriptionWorker` fills in the text through `HighlightTranscriber`, then enqueues `HighlightSyncWorker`. Text typed by the user in the meantime is kept
4. If no text can be made, the reason is in `PodcastHighlight.getTextStatus()`. The highlight stays in the list and can be retried or typed. `HighlightSyncer` skips highlights without text

**Capture and edit** (player menu, long-press on play)
1. `showCaptureSheet()` in `AudioPlayerFragment` pauses playback and opens `CaptureBottomSheet`
2. The user adjusts the lookback window and taps Transcribe
3. Saving stores the highlight with `DBWriter.savePodcastHighlight()`, marks the requested services as pending and enqueues `HighlightSyncWorker`

**Transcription** (`HighlightTranscriber`)
A publisher transcript is used when it covers the passage. Otherwise `AudioCaptureHelper` decodes the segment from the downloaded episode into an in-memory `AudioClip`, and `WhisperTranscriptionService` splits it at quiet points and runs it through Sherpa-ONNX with Moonshine v1 or Parakeet Ultra (model in app storage, downloaded via `ModelDownloadManager`).

The result is a list of `TimedWord` with estimated times, for a window that is wider than the passage. `Passage.atSentences()` moves the start and end to the nearest sentence (then pause, then word), so the stored times can differ from the requested ones.

**Change start and end** (`HighlightPassageBottomSheet`)
Loads the words around a saved highlight and stores the new times and text with `DBWriter.updatePodcastHighlightPassage()`. `PodcastHighlight.isTextEdited()` means that the text was typed or its origin is unknown; ask before replacing it.

**Sync flow**
`HighlightSyncWorker` (unique work, needs network) sends every pending highlight through `HighlightSyncer`. It runs after saving, after changing a token and on app start.
- **Readwise** (API v2, https://readwise.io/api_deets): creates with a unique `highlight_url` and stores the returned id; edits use PATCH on that id. Requests are safe to repeat, so failures are retried.
- **Roam with a “read+edit” token** (`RoamApi`, `RoamGraphService`): uses the Backend API (https://roamdocs.fyi). `PodcastHighlight.getRoamBlock()` is `graph/uid` and is stored before the first request, so requests can be repeated and edits update the same block. A token belongs to one graph, so highlights of another graph wait until that graph is connected again.
- **Roam with an “append-only” token** (`RoamSyncService`, Append API): can only append, so edits never reach Roam. Appending twice creates a duplicate, so a request with an unknown result is marked as error and only sent again when the user asks. Highlights that have a block reference wait for a “read+edit” token.
- **Never add a sign-in with the Roam email and password.** Roam asked us not to (December 2026): it is their internal interface and gives access to the whole account.
- Per-service status is in `PodcastHighlight`: not requested, pending, synced or error.
- Deleting asks each time whether to delete in the services too. `DBWriter.requestPodcastHighlightDeletion()` hides the highlight and `HighlightSyncer` removes it for good once the services are done. Without that request, only the local row is deleted.

**Browse**
`HighlightsFragment` — accessible from the nav drawer. Shows highlights grouped by podcast/episode, with search and a filter for stars (stars are local only). Tap any highlight to re-open `HighlightEditBottomSheet` for edits or re-sync.

**Config classes**
| Class | Stores |
|---|---|
| `WhisperPreferences` | Lookback duration, model, capture sound and vibration (default shared preferences, written by the settings screen) |
| `ReadwisePreferences` | Readwise API token |
| `RoamPreferences` | Roam graph name, token, whether the token can edit, pages already initialized per graph |

**DB**
`PodcastHighlight` model → `PodcastHighlights` table. Fork tables and columns are created in `ForkDatabaseUpgrader`, never in `DBUpgrader` or the `CREATE_TABLE` statements of `PodDBAdapter`.

**Versions**
- Database: `PodDBAdapter.VERSION` is `UPSTREAM_VERSION * 100 + FORK_REVISION`. When merging upstream, only update `UPSTREAM_VERSION`. When changing the fork schema, add an idempotent step to `ensureForkSchema()` and increase `FORK_REVISION`.
- App: `versionCode` only has to increase. `UPSTREAM_VERSION_CODE` in `app/build.gradle` must be set to upstream's version code when merging, because `PreferenceUpgrader` uses it.

**Transcription engine**
`:feature:sherpa-onnx` is a thin Gradle module around `feature/sherpa-onnx/libs/sherpa-onnx.aar`. That file is not in git. Run `scripts/downloadSherpaOnnx.sh` once after cloning; it downloads a fixed version and checks it. `WhisperTranscriptionService` is the only consumer. Model files are downloaded at runtime, not bundled.

---

## AGENTS.md Rules (enforced)

- No comments in new code
- Java only (not Kotlin)
- Minimal diffs — read every file before editing

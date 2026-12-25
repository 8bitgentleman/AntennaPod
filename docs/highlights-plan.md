# Highlights plan

What is left to build for podcast highlights in this fork, in order. Update the status when a step lands.

| # | Step | Status | Needs the phone or the Mac |
|---|---|---|---|
| 1 | Full backup and restore, including app settings | Done | Quick check on the phone |
| 2 | One-tap capture with automatic sync | Done, phone check open | Sound, notification button and battery |
| 3 | Restore the speech library with a download script | Done, `scripts/downloadSherpaOnnx.sh` | Speed and battery |
| 4 | Connect a Roam graph | Done with a graph token, real connection open | One real connection |
| 5 | Send edits and deletions to Roam | Edits done with step 4, deletions planned | No |
| 6 | Highlight from a headphone button, vibrate on capture | Planned, small | Yes, with real headphones |
| 7 | Change the start and end of a saved highlight | Planned | Look and feel |
| 8 | Play only the highlight, then return to the old position | Planned | Listening check |
| 9 | Search, stars and dots on the seek bar | Planned | Look and feel |
| 10 | Passages that start and end at pauses | Planned | Listening check |
| 11 | Switch the speech model | Parakeet can be chosen, phone test open | Speed, battery and Google's built-in model |

## 1. Full backup

The database export leaves out nearly all settings. The full backup is a zip file with the database and the settings.

- Left out on purpose: Readwise, Roam, gpodder and proxy logins, and the parental control password.
- Left out because they only fit one phone: folders, downloaded files, widgets and what is playing right now.
- The database can contain passwords of private podcast feeds, so the file has to be kept private.
- The automatic backup every 3 days still only saves the database.

## 2. One-tap capture

1. Tap the button in the player or the media notification. A short sound plays and the podcast keeps going.
2. The highlight is stored at once, without text.
3. A background job fills in the text, from the podcast's own transcript or the speech model.
4. The highlight is sent to every connected service. Nothing is sent before it has text.
5. If the text cannot be made, the highlight stays in the list and can be retried or typed by hand.

The panel for choosing the length and editing before saving stays available.

## 4 and 5. Roam connection

Settings → Integrations → Roam graph asks for the graph (name or link) and an API token.

- A first version signed in with the Roam email and password, like Parity does. Roam asked not to ship that, so it was removed before any release.
- A token with the role “read+edit” gives access to one graph and can be deleted in Roam. The app checks it before saving.
- Every highlight gets a known block id. Retries cannot create duplicates, and later edits change the same block.
- Editing a highlight on the phone replaces its text in Roam, including changes made there by hand.
- After connecting another graph, highlights of the first graph no longer change until it is connected again.
- Append-only tokens and encrypted graphs still work, but later edits stay on the phone.

Open: deleting a highlight on the phone leaves it in Roam and Readwise.

## 6 to 10. Lessons from Snipd

Based on a hands-on review of Snipd 4.3.32 on the phone (one test snip, December 2026).

- **Headphone button:** the forward and previous buttons already have a setting for their action. Add "Highlight" as a choice there.
- **Vibration:** Snipd confirms with a short vibration. Add it next to the sound, for when the phone is muted.
- **Start and end:** Snipd needs 7 taps to change both, with two "Done" buttons in the manual editor. Use one screen and one button: tap a word in the podcast's transcript, or move the times when there is none.
- **Text after a change:** Snipd can leave a quote that is no longer inside the snip. Make the text again when the times change, but ask first if it was edited by hand.
- **Playing a highlight:** Snipd plays only the snip and keeps the position in the episode. The "play from here" button currently moves the episode.
- **Editing during playback:** Snipd pauses the episode and leaves it paused. Playback has to continue as before.
- **Search:** Snipd did not find a word that was only spoken. Search the text and the note.
- **Pauses:** Snipd picked 90 seconds by itself and ended at a change of speaker. End highlights at a pause instead of a fixed length.

Not reviewed: snips from headphones or the notification, offline use, and finishing an export.

## 11. Speech models

Accuracy was compared off the phone in December 2026: 32 one-minute clips from 16 real podcast episodes (Rev16) with human transcripts, cut into pieces with the code of the app.

| Model (int8) | Wrong, added or missed words per 100 | Download | Peak memory |
|---|---|---|---|
| Parakeet TDT 0.6B Ultra | 9.8 | 670 MB | 1.6 GB, 1.3 GB with 20 s pieces |
| Parakeet TDT 0.6B v3 | 10.3 | 670 MB | 1.6 GB |
| Parakeet TDT 0.6B v2 | 10.6 | 660 MB | 1.6 GB |
| Parakeet Unified 0.6B | 11.3 | 660 MB | 1.5 GB |
| Canary 180M Flash | 11.6 | 210 MB | 0.8 GB |
| Moonshine Base, newer version | 14.7 | 140 MB | 0.5 GB |
| Moonshine Base, in the app now | 15.0 | 290 MB | 0.8 GB |
| Moonshine Tiny, in the app now | 16.1 | 125 MB | 0.5 GB |

- Ultra, v3 and v2 are too close to rank. All three are clearly better than Moonshine.
- Parakeet and Moonshine Base need about the same time. Canary needs more than three times as long.
- Whisper Base, Whisper Small and Qwen3 0.6B were tested on half of the clips and were worse than Parakeet.
- Moonshine Base skipped sentences in one clip and made up lyrics over music in another.
- Pieces of up to 20 instead of 28 seconds brought the skipped sentences back. Moonshine Base went from 15.0 to 14.0, which can be chance. Parakeet stayed the same and needed less memory. 15 seconds was not better.

Parakeet Ultra can be chosen in the settings and all models get pieces of up to 20 seconds. Moonshine Base stays the default until the phone test. The license of Parakeet (CC BY 4.0) requires the credit in the list of licenses.

Open on the phone: speed, battery, heat, memory while playing, and Google's built-in model.

## Handoff

Tests and test builds do not need the Mac. The real app does, because the signing key stays there.
Write the handoff when steps 1 to 5 are ready: build and sign, back up, install over the current app, phone checklist.

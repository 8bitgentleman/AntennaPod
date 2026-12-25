# Highlights plan

What is left to build for podcast highlights in this fork, in order. Update the status when a step lands.

| # | Step | Status | Needs the phone or the Mac |
|---|---|---|---|
| 1 | Full backup and restore, including app settings | Done | Quick check on the phone |
| 2 | One-tap capture with automatic sync | Done, phone check open | Sound, notification button and battery |
| 3 | Restore the speech library with a download script | Waiting for access to Hugging Face | No |
| 4 | Roam sign-in and graph picker | Planned | One real sign-in |
| 5 | Send edits and deletions to Roam | Planned, needs 4 | No |
| 6 | Highlight page, search and stars | Planned | Look and feel |
| 7 | Passages that start and end at pauses | Planned | Listening check |
| 8 | Compare speech models | Planned, needs 3 | Google's built-in model only runs on the phone |
| 9 | Optional headphone button | Planned | Yes |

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

## 4 and 5. Roam sign-in

Parity signs in with the Roam email and password, lists the graphs of the account and stores an encrypted session.
AntennaPod asks for an API token and a graph name, and can only add text.

- Port the sign-in, the encrypted session and the graph list from Parity's `data/roam`. The code has to be rewritten in Java.
- If the account has one graph, select it. If it has several, show a list.
- The password is used for one request and never stored.
- Keep the API token as an alternative. It can only add to one graph, while a sign-in gives access to the whole account.
- The sign-in uses the interface of Roam's own web app, which is not documented for other apps and can change.
- Give each highlight a known block id, so that edits and deletions can be sent and retries cannot create duplicates.

## Handoff

Tests and test builds do not need the Mac. The real app does, because the signing key stays there.
Write the handoff when steps 1 to 5 are ready: build and sign, back up, install over the current app, phone checklist.

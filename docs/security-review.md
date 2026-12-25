# Security review (Nov 30, 2026)

Scope: Android app code, Cloudflare Worker routes, Firestore/Realtime DB rules in the repo, secrets in repo and APK.
Method: code reading plus a few harmless probes of the live Worker (no uploads, no load, no other people's data).
Limits: I could not read the rules deployed in the Firebase console, only the file in the repo. I did not test the Firebase project itself.

## HIGH
1. Worker /gemini/chat, /ai/transcribe and /upload only checked that an Authorization header EXISTS, not that it was a real login.
   Confirmed on the live Worker: a fake token got past the check. Anyone on the internet could burn the Groq free quota (AI down for everybody), fill R2 storage with 20 MB files, or host files on the Worker domain.
   FIXED on the branch (not deployed yet): the Worker now verifies the Firebase token on all three, adds a per-user rate limit, limits the AI request size, cleans uploaded file names.
2. Old push-notification service account key is in the public Git history (files removed in July 2026, still readable in history).
   The current key in the APK has a different key id, so the old one may already be dead, but I cannot check. ACTION (Amr, console): Google Cloud > IAM > Service accounts > fcm-sender > Keys: delete every key that is not the current one.

## MEDIUM
3. The current push service account ships inside the APK. Anyone who unpacks the APK can send push notifications to any device token they know (spam or fake alerts). Tokens are readable only by friends, which limits it. Proper fix: send pushes from the Worker (after checking the sender). Planned, not done.
4. Uploaded files were served from the Worker domain with whatever type the uploader said (an HTML file would open as a page). FIXED on the branch: only image, video, audio and PDF are served inline; everything else downloads; nosniff and sandbox headers added.
5. Firebase API keys (app and the train-38762 project) are in the repo. This is normal for Firebase, but they should be restricted. ACTION (Amr, console): Google Cloud > APIs & Services > Credentials: restrict each key to the Android app (package com.creatix.chatapp + the SHA-1 of the signing key). Also enable Firebase App Check (free) later.
6. Debug build is shipped (debuggable). On a phone with USB debugging someone can read the app data. Low risk for normal users. Proper fix: release build with minify (bigger change, needs testing).

## LOW
7. Global group messages: senderName is just a field the client sends, so a user can write another person's name (impersonation inside the group). Rule fix idea: store the name from the user doc, or compare to it.
8. Admin is identified by email in rules and in the Worker. Safe as long as that account exists (nobody else can register the same email). Better: use the admin's UID.
9. Custom groups: the creator can put any user ids in memberIds without their consent (spam). Idea: invitation or friends-only check.
10. Chat document ids are not tied to the two participants, so a friend could create a chat doc id that belongs to another pair (blocks them). Rare.
11. Realtime Database /status: any logged-in user can read everyone's online status.
12. /stats/refresh is public (limited to once a minute per Worker instance). It only recounts users, small cost.
13. Sticker library: Groq decides "safe". A sticker with hidden text might trick it. Reports (3 reports hide a sticker, admin 1) are the backstop. Sticker list shows the publisher uid.
14. R2 files are public by their long random link (needed for chat media). Anyone who gets a link can open it. Old media is never deleted from R2.
15. android:allowBackup=true: Android backup can copy app data (including the private message cache) on some setups. Left unchanged on purpose because the app has its own backup flow.

## Checked and OK
- Firestore: users, friends, requests, private chats and custom groups are limited to participants/members. No list-all-users. Account deletion and member count are guarded.
- /call/token, /sticker/* verify the Firebase signature, audience, issuer and expiry.
- No private keys, GitHub tokens, Groq keys or Agora certificate are in the current code (only public Firebase client keys). Secrets are Actions/Worker secrets.
- File keys include a random UUID, so they cannot be guessed. Path tricks return 400/404.

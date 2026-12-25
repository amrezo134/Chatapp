# Planned features (decided, not built yet)

Branch: `feature/room-cache`. Nothing here is built or delivered; the build is on hold until Amr says go.

## Decisions (Amr, voice note 30 Nov 2026, ~8:33 PM)

1. **Personal status**: visible to **friends only**. Nobody sees anyone's status unless a friend request
   was accepted (requests are by username).
2. **Group status**: only **group admins** can post one; visible to that group's members.
3. **Bots / fixed messages**: the "fixed messages" feature *is* the bots. **Custom groups only**
   (the global group has no admins, so nobody could own a bot there).
4. **New, added the same day**: **pinned message inside custom groups**, done by **group admins**.
   (Pinning exists today only in the global group.)

## What the app already gives us

- `custom_groups/{id}`: `ownerId`, `adminIds`, `memberIds`; `ChatGroup.isAdmin()` already treats the
  owner as an admin.
- Friends: mutual docs at `users/{uid}/friends/{otherUid}`.
- Group messages carry `senderId` **and** `senderName`, so a bot can post under its own name without a
  fake user account.
- Media: Worker → R2 (`/upload`, 20 MB cap) and back out through `/file/<key>`.
- Worker already has a cron trigger (hourly, member count). Cron is free.
- Push today is sent by the sender's phone; a bot has no phone, so the Worker must send its own push.

## 1) Statuses

- New collection `statuses`: `ownerUid`, `ownerName`, `type` (text | photo | video), `text`,
  `mediaKey`, `audience` (`friends` or `group`), `groupId` (group statuses only),
  `createdAt`, `expiresAt` (= createdAt + 24h).
  Who viewed it goes in a subcollection `statuses/{sid}/views/{uid}` so the rules stay simple and a
  viewer never has to rewrite the status doc.
- Media: same upload path, tighter cap for statuses (16 MB, 30 s video), stored under `status/`.
- Expiry: Firestore TTL on `expiresAt`, **plus** the app filters on `expiresAt` — TTL deletes are
  "typically within 24 hours" after expiry, so expired docs can still be returned by queries.
- R2: lifecycle rule deletes `status/` objects after 2 days (deletes are free).
- Views: one small create in `statuses/{sid}/views/{uid}` per viewer; the poster reads that
  subcollection to show "seen by".
- No push for statuses (WhatsApp does not notify either).

## 2) Bots (scheduled fixed messages in custom groups)

- `custom_groups/{gid}/bots/{botId}`: `name`, `text` (max 300 chars), `hour`, `minute`,
  `timezone` (default `Africa/Cairo`), `enabled`, `createdBy`, `nextRunAt`.
- Created from inside the group by an admin; the rules enforce the same check.
- Worker: **one** cron every minute (free plan allows only 5 cron triggers per account, so it must be
  one trigger, and the handler must tell the stats cron and the bots cron apart). Query due bots,
  post the message with `senderId = bot_<id>` and `senderName = bot name`, update the group's
  `lastMessage` / `lastTimestamp`, then set `nextRunAt` to the next day at the same local time in the
  bot's timezone (so daylight saving does not drift it).
- Before firing, the Worker re-checks the creator is still an admin of that group; otherwise the bot
  disables itself. That is the abuse guard and it also handles "the admin left".
- Push: the Worker sends it to the group members (FCM has no per-message charge; needs a messaging
  credential on the Worker).
- Limits: 5 bots per group, one message a day each, text only.

## 3) Pinned message in custom groups

- Store `pinned = {messageId, text (max 300), senderName, pinnedAt}` on `custom_groups/{gid}`,
  exactly like the global group does today on `groups/global_group`.
- Only admins may set/clear it. Members read it with the group doc they already listen to, so no
  extra reads.

## Free tier (verified 30 Nov 2026)

| Limit | Free | Our estimate |
|---|---|---|
| Firestore stored data | 1 GiB | statuses are a few hundred bytes each |
| Firestore reads | 50,000 / day | ~1,440 (cron) + a few hundred (app) |
| Firestore writes | 20,000 / day | ~60–100 |
| Firestore deletes | 20,000 / day | TTL only |
| Worker requests | 100,000 / day | 1,440 (cron) + app traffic |
| Worker cron triggers | 5 per account | 1 |
| R2 storage | 10 GB-month | ~100 MB with 2-day cleanup |
| R2 egress | free | — |

Sources: <https://firebase.google.com/docs/firestore/quotas>,
<https://firebase.google.com/docs/firestore/ttl>,
<https://developers.cloudflare.com/workers/platform/limits/>,
<https://developers.cloudflare.com/r2/pricing/>

## Rules work needed (when we build)

The deployed rules are not in this repo and cannot be read from here, so these must be merged into
whatever is live. Bot **message** writes come from the Worker's service account, which bypasses
security rules, so the rules below are only about what the **app** writes.

1. `statuses` — create only with `ownerUid == request.auth.uid`, `expiresAt` forced to
   `request.time + 24h`, size caps on `text` and `mediaKey`.
   Read: owner always; otherwise only if `audience == "friends"` and a friendship doc exists for the
   reader, or `audience == "group"` and the reader is a member of `groupId`.
   Update/delete: owner only.
   `statuses/{sid}/views/{uid}`: create only by `request.auth.uid == uid`, and only if that user is
   allowed to read the parent status; nothing else is writable there.
2. Group statuses (`audience == "group"`) — create only if the author is in the group's
   `adminIds` (or is the owner).
3. `custom_groups/{gid}/bots/{botId}` — create/update/delete only if the caller is the group owner
   or in `adminIds`; `text` ≤ 300 chars; `hour` 0–23, `minute` 0–59.
4. `custom_groups/{gid}` — allow updating only the `pinned` field, and only for owner/admins;
   members keep read access.

## In-app updater (implemented on the branch, not built)

- Worker route `GET /app/latest`: newest GitHub Release, cached 10 minutes, returns
  `versionCode`, `versionName`, `apkUrl`, `size`, `sha256`, `notes`.
- App (`update/UpdateChecker.kt`, `update/UpdatePrompt.kt`): checks once on open, dialog with
  "تحديث الآن / لاحقًا", downloads with the system DownloadManager, verifies SHA-256, then opens
  the system installer through a FileProvider. First time it walks the user to the
  "allow installs from this app" toggle and continues when they come back.
- Manifest: `REQUEST_INSTALL_PACKAGES` + `androidx.core.content.FileProvider` with `res/xml/file_paths.xml`.

### Release process (must follow, or the updater stays blind)

Every release needs two hidden markers in its notes:

```
<!-- versionCode: 3 -->
<!-- sha256: <sha256 of the uploaded apk> -->
```

- `versionCode` must be greater than the installed one (bump `versionCode` / `versionName` in
  `ChatApp/app/build.gradle.kts` before building).
- `Release_v2.1` already carries `versionCode: 2`, so the build he has installed reports "no update".
- The Worker route must be deployed (Deploy Cloudflare Worker workflow) before the first build that
  contains the updater, otherwise the app just sees no update and stays quiet.

## الملصقات (Stickers) - اتنفذت على الفرع، لسه متبنتش

- ملصق من صورة: قص مربع 512x512 PNG، وزرار "قص الخلفية" (ML Kit Subject Segmentation، على الجهاز، مجاني). أول مرة بينزّل الموديل عن طريق Google Play services.
- ملصق صوتي: فيديو قصير (حد أقصى 10 ثواني و20 ميجا) بيتبعت كملصق، وبيتشغل بصوته لما حد يضغط عليه.
- الملصقات محفوظة على التليفون (SharedPreferences) والملف على R2. مفيش قواعد Firestore جديدة ومفيش تغيير في قاعدة Room.
- الصندوق: زرار الوجه الضاحك جنب المرفقات في الشات الخاص. ضغطة طويلة تمسح ملصق من الصندوق.
- الصندوق موجود في الشات الخاص والجروب العام وجروبات الأصدقاء، والعرض شغال في كلهم. التقطيع المتقدم (تعديل يدوي للحدود) لسه.

## الصور الشفافة في شات الـ AI

- الصورة PNG الشفافة بتتحط على خلفية بيضا قبل الإرسال للـ AI (كان بيطلع أسود). هتفيد في تحليل ملصقات المكتبة المشتركة.
- قرار عمرو: الـ AI (Groq) للتحليل بس، مفيش زرار ملصقات في شات الـ AI.

## مكتبة الملصقات العامة - اتنفذت على الفرع، لسه متبنتش ولا اتنشرت

- بعد ما تعمل ملصق، التطبيق بيسأل: "انشره في المكتبة" أو "احتفظ بيه ليا بس". مفيش رفع تلقائي.
- الخاص: بيتحفظ على التليفون بس (filesDir/stickers). بيترفع على R2 أول مرة بس تبعته في شات.
- العام: PNG بس (الفيديو مش بيتنشر). بيروح للـ Worker /sticker/publish: يتخزن في R2 (library/<id>.png)، Groq (qwen3.8-27b) بيحلله مرة واحدة ويطلع كلمات عربي وإنجليزي ويقول لو مناسب، وFirestore library_stickers فيه بيانات صغيرة بس.
- البحث: على الجهاز بالكلمات. لو مفيش نتيجة، /sticker/expand بيطلب كلمات قريبة من Groq (نص صغير).
- الحدود اليومية في الـ Worker: نشر ١٠ لكل مستخدم و١٥٠ للكل، كلمات قريبة ٣٠ لكل مستخدم و٢٠٠ للكل. (Groq الحد ١٠٠٠ طلب في اليوم لكل الاستخدامات.)
- إبلاغ: بعد ٣ بلاغات من ٣ مستخدمين مختلفين الملصق بيختفي (الأدمن بإيميله بيخفيه بإبلاغ واحد). صاحب الملصق والأدمن يقدروا يحذفوه (بيتمسح من R2 كمان).
- التطبيق بيشوف آخر ٢٠٠ ملصق نشط (الـ Worker بيكاش القايمة ٥ دقايق).
- القواعد: docs/sticker-library-firestore-rules.md (متنشرتش). لازم Worker deploy.

## قراءة ردود الـ AI بصوت عالي (اتنفذت على الـ branch، لسه في بناء 2.3)
- زرار سماعة تحت كل رد من الـ AI. بيستخدم TextToSpeech اللي في التليفون (مجاني، من غير حد، من غير إنترنت).
- Groq Orpheus العربي سعودي بس وحد ٢٠٠ حرف للطلب. Fish Audio: الخطة المجانية ٥٠٠ حرف للتوليد، ومش مؤكد إنه بيدعم لهجة مصرية.

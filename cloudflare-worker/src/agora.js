// ---------------- توكن مكالمات Agora (AccessToken2 / "007") ----------------
// نفس الشكل اللي بيطلعه الـ SDK الرسمي (RtcTokenBuilder2) لكن من غير أي مكتبات:
// "007" + base64( deflate( طول+signature + signingInfo ) )
// المفتاح السري (App Certificate) بيفضل هنا في الـ Worker، وعمره ما بيتبعت للتطبيق.

const enc = new TextEncoder();

const u16 = (v) => new Uint8Array([v & 0xff, (v >>> 8) & 0xff]);
const u32 = (v) =>
  new Uint8Array([v & 0xff, (v >>> 8) & 0xff, (v >>> 16) & 0xff, (v >>> 24) & 0xff]);

function cat(parts) {
  let n = 0;
  for (const p of parts) n += p.length;
  const out = new Uint8Array(n);
  let o = 0;
  for (const p of parts) {
    out.set(p, o);
    o += p.length;
  }
  return out;
}

const pbytes = (b) => cat([u16(b.length), b]);
const pstr = (s) => pbytes(enc.encode(s));

async function hmac(keyBytes, msg) {
  const key = await crypto.subtle.importKey(
    "raw",
    keyBytes,
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  return new Uint8Array(await crypto.subtle.sign("HMAC", key, msg));
}

async function deflate(bytes) {
  const stream = new Blob([bytes]).stream().pipeThrough(new CompressionStream("deflate"));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}

function b64(bytes) {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s);
}

/**
 * توكن RTC للمستخدم ده في القناة دي.
 * uid لازم يكون رقم صحيح من 1 لـ 4294967295.
 * expireSeconds: مدة صلاحية التوكن وصلاحيات النشر (الأقصى المسموح 24 ساعة).
 */
export async function buildRtcToken(appId, appCertificate, channel, uid, expireSeconds = 21600) {
  if (!/^[0-9a-fA-F]{32}$/.test(appId) || !/^[0-9a-fA-F]{32}$/.test(appCertificate)) {
    throw new Error("appId/appCertificate لازم يكونوا 32 حرف hex");
  }
  const issueTs = Math.floor(Date.now() / 1000);
  const salt = Math.floor(Math.random() * 99999999) + 1;
  const uidStr = uid === 0 ? "" : String(uid);

  // 1 = دخول القناة، 2 = نشر صوت، 3 = نشر فيديو، 4 = نشر داتا
  const privileges = [1, 2, 3, 4];
  const service = cat([
    u16(1), // نوع الخدمة: RTC
    u16(privileges.length),
    ...privileges.map((p) => cat([u16(p), u32(expireSeconds)])),
    pstr(channel),
    pstr(uidStr),
  ]);

  const signingInfo = cat([
    pstr(appId),
    u32(issueTs),
    u32(expireSeconds),
    u32(salt),
    u16(1), // عدد الخدمات
    service,
  ]);

  let signing = await hmac(u32(issueTs), enc.encode(appCertificate));
  signing = await hmac(u32(salt), signing);
  const signature = await hmac(signing, signingInfo);

  const content = cat([pbytes(signature), signingInfo]);
  return "007" + b64(await deflate(content));
}

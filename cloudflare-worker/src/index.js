import { buildRtcToken } from "./agora.js";
import { agoraSeedFor, applyLeave, assignSeatUid, banSecondsFor, canFreeFor, closingOf, mapOf, membersOf, newSeatNonce, planLeave, rosterOf, seatStamp, seatUidsOf, tokenDecision, usesSeatUid } from "./callseats.js";
import { handleSticker } from "./sticker.js";

// ---------------- عدّاد الأعضاء (meta/stats) بيتحسب من السيرفر نفسه ----------------
// بيستخدم Service Account (سر على الـ Worker) ويعد مستندات users وبيكتب النتيجة في meta/stats.
// التطبيقات نفسها ممنوعة تكتب في المستند ده في قواعد Firestore، فمحدش يقدر يزوّر الرقم.
function b64url(buf) {
  let str = "";
  const bytes = buf instanceof ArrayBuffer ? new Uint8Array(buf) : buf;
  for (const b of bytes) str += String.fromCharCode(b);
  return btoa(str).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

// ---------------- مكالمات: التحقق من توكن Firebase ----------------
// التطبيق بيبعت توكن الدخول بتاعه (Firebase ID token)، والـ Worker بيتأكد من توقيعه
// بمفاتيح جوجل العامة قبل ما يطلع توكن مكالمة. من غير كده أي حد يقدر يستهلك دقايق المكالمات.
const enc = new TextEncoder();

function b64urlBytes(s) {
  const t = String(s).replace(/-/g, "+").replace(/_/g, "/");
  const bin = atob(t + "=".repeat((4 - (t.length % 4)) % 4));
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

let firebaseKeysCache = { keys: null, exp: 0 };

async function firebaseKeys() {
  if (firebaseKeysCache.keys && Date.now() < firebaseKeysCache.exp) return firebaseKeysCache.keys;
  const r = await fetch("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com");
  if (!r.ok) throw new Error(`jwks HTTP ${r.status}`);
  const j = await r.json();
  firebaseKeysCache = { keys: j.keys || [], exp: Date.now() + 3600000 };
  return firebaseKeysCache.keys;
}

async function verifyFirebaseToken(idToken, projectId) {
  const parts = String(idToken || "").split(".");
  if (parts.length !== 3) throw new Error("bad token shape");
  const header = JSON.parse(new TextDecoder().decode(b64urlBytes(parts[0])));
  const payload = JSON.parse(new TextDecoder().decode(b64urlBytes(parts[1])));
  if (header.alg !== "RS256") throw new Error("bad alg");
  const now = Math.floor(Date.now() / 1000);
  if (payload.aud !== projectId) throw new Error("bad aud");
  if (payload.iss !== `https://securetoken.google.com/${projectId}`) throw new Error("bad iss");
  if (!payload.sub || typeof payload.sub !== "string") throw new Error("no sub");
  if (Number(payload.exp || 0) < now) throw new Error("expired");
  const keys = await firebaseKeys();
  const jwk = keys.find((k) => k.kid === header.kid);
  if (!jwk) throw new Error("unknown kid");
  const key = await crypto.subtle.importKey(
    "jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]
  );
  const ok = await crypto.subtle.verify(
    "RSASSA-PKCS1-v1_5", key, b64urlBytes(parts[2]), enc.encode(`${parts[0]}.${parts[1]}`)
  );
  if (!ok) throw new Error("bad signature");
  return payload;
}

// رقم المستخدم في Agora (uint32) مشتق من uid بتاع Firebase، فثابت لنفس المستخدم
async function agoraUid(firebaseUid) {
  const d = new Uint8Array(await crypto.subtle.digest("SHA-256", enc.encode(`agora:${firebaseUid}`)));
  const n = ((d[0] << 24) | (d[1] << 16) | (d[2] << 8) | d[3]) >>> 0;
  return n === 0 ? 1 : n;
}

async function googleAccessToken(sa, scope) {
  const now = Math.floor(Date.now() / 1000);
  const enc = new TextEncoder();
  const header = b64url(enc.encode(JSON.stringify({ alg: "RS256", typ: "JWT" })));
  const claims = b64url(enc.encode(JSON.stringify({
    iss: sa.client_email, scope, aud: "https://oauth2.googleapis.com/token", iat: now, exp: now + 3600,
  })));
  const pem = sa.private_key.replace(/-----[A-Z ]+-----/g, "").replace(/\s+/g, "");
  const der = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
  const key = await crypto.subtle.importKey(
    "pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]
  );
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, enc.encode(`${header}.${claims}`));
  const r = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: `grant_type=${encodeURIComponent("urn:ietf:params:oauth:grant-type:jwt-bearer")}&assertion=${header}.${claims}.${b64url(sig)}`,
  });
  const j = await r.json();
  if (!j.access_token) throw new Error(`token: ${JSON.stringify(j).slice(0, 150)}`);
  return j.access_token;
}

async function listAuthIds(sa, pid) {
  const token = await googleAccessToken(sa, "https://www.googleapis.com/auth/cloud-platform");
  const ids = new Set();
  let page = "";
  for (let i = 0; i < 50; i++) {
    const r = await fetch(
      `https://identitytoolkit.googleapis.com/v1/projects/${pid}/accounts:batchGet?maxResults=1000${page ? "&nextPageToken=" + encodeURIComponent(page) : ""}`,
      { headers: { "Authorization": `Bearer ${token}` } }
    );
    const j = await r.json();
    if (!r.ok) throw new Error(`auth list HTTP ${r.status}: ${JSON.stringify(j).slice(0, 150)}`);
    for (const u of j.users || []) if (!u.disabled) ids.add(u.localId);
    page = j.nextPageToken || "";
    if (!page) break;
  }
  return ids;
}

async function listUserDocIds(base, headers) {
  const ids = [];
  let page = "";
  for (let i = 0; i < 50; i++) {
    const r = await fetch(
      `${base}/users?pageSize=300&mask.fieldPaths=username${page ? "&pageToken=" + encodeURIComponent(page) : ""}`,
      { headers }
    );
    const j = await r.json();
    if (!r.ok) throw new Error(`users list HTTP ${r.status}: ${JSON.stringify(j).slice(0, 150)}`);
    for (const d of j.documents || []) ids.push(d.name.split("/").pop());
    page = j.nextPageToken || "";
    if (!page) break;
  }
  return ids;
}

// الأعضاء الحقيقيين = حسابات دخول موجودة فعلًا (Authentication) ولها مستند مستخدم users/{uid}.
// الجروبات والمساعد الذكي مش حسابات فمش بتتعدّ. حسابات الدخول من غير مستند (تجارب/ناقصة) مش بتتعدّ.
async function refreshMemberCount(env) {
  if (!env.STATS_SA_JSON) throw new Error("stats service account secret not set");
  const rawSa = env.STATS_SA_JSON.trim();
  const sa = JSON.parse(rawSa.startsWith("{") ? rawSa : new TextDecoder().decode(Uint8Array.from(atob(rawSa), (c) => c.charCodeAt(0))));
  const token = await googleAccessToken(sa, "https://www.googleapis.com/auth/datastore");
  const base = `https://firestore.googleapis.com/v1/projects/${sa.project_id}/databases/(default)/documents`;
  const headers = { "Authorization": `Bearer ${token}`, "Content-Type": "application/json" };
  const authIds = await listAuthIds(sa, sa.project_id);
  const docIds = await listUserDocIds(base, headers);
  const n = docIds.filter((id) => authIds.has(id)).length;
  const w = await fetch(`${base}/meta/stats?updateMask.fieldPaths=users`, {
    method: "PATCH", headers,
    body: JSON.stringify({ fields: { users: { integerValue: String(n) } } }),
  });
  if (!w.ok) throw new Error(`write HTTP ${w.status}: ${(await w.text()).slice(0, 200)}`);
  return { users: n, authAccounts: authIds.size, userDocs: docIds.length };
}

// ---------------- أحدث نسخة من التطبيق (للتحديث من جوه التطبيق من غير Google Play) ----------------
// بنسأل GitHub عن آخر Release وبنكاش النتيجة ١٠ دقايق، عشان كل فتح تطبيق ميعملش طلب على GitHub
// (الحد من غير توكن ٦٠ طلب في الساعة).
// المصدر الأول ريبو التحميل العام اللي فيه الأبك بس (مفيش كود)، والتاني احتياطي لو الأول وقع.
const RELEASE_REPOS = ["amrezo134/chatapp-downloads", "amrezo134/Chatapp"];
let latestReleaseCache = { at: 0, data: null };

async function fetchLatestRelease(env) {
  const now = Date.now();
  if (latestReleaseCache.data && now - latestReleaseCache.at < 10 * 60 * 1000) {
    return latestReleaseCache.data;
  }
  let lastErr = null;
  for (const repo of RELEASE_REPOS) {
    try {
      const data = await fetchReleaseFrom(repo, env, now);
      latestReleaseCache = { at: now, data };
      return data;
    } catch (e) {
      lastErr = e;
    }
  }
  throw lastErr || new Error("no release repo");
}

async function fetchReleaseFrom(RELEASE_REPO, env, now) {
  // الأول latest.json المرفق بالـ Release (فيه رقم النسخة والـ sha من غير ما نكتبهم في الوصف)
  try {
    const f = await fetch(`https://github.com/${RELEASE_REPO}/releases/download/latest/latest.json`, { headers: { "User-Agent": "Chatapp-Worker" }, redirect: "follow" });
    if (f.ok) {
      const d = await f.json();
      if (d.apkUrl && Number(d.versionCode || 0) > 0) {
        const data = {
          versionCode: Number(d.versionCode || 0), versionName: String(d.versionName || ""), apkUrl: String(d.apkUrl || ""),
          size: Number(d.size || 0), sha256: String(d.sha256 || "").toLowerCase(), notes: String(d.notes || "").slice(0, 700),
          publishedAt: String(d.publishedAt || ""),
        };
        return data;
      }
    }
  } catch (e) { /* نكمل بالـ API */ }
  const headers = { "Accept": "application/vnd.github+json", "User-Agent": "Chatapp-Worker" };
  if (env.GITHUB_TOKEN) headers["Authorization"] = `Bearer ${env.GITHUB_TOKEN}`;
  const r = await fetch(`https://api.github.com/repos/${RELEASE_REPO}/releases/latest`, { headers });
  if (!r.ok) throw new Error(`github ${r.status}`);
  const j = await r.json();
  const apk = (j.assets || []).find((a) => String(a.name || "").toLowerCase().endsWith(".apk"));
  if (!apk) throw new Error("no apk in latest release");
  const body = String(j.body || "");
  // الأسطر دي بتتكتب في وصف الـ Release: <!-- versionCode: 3 --> و <!-- sha256: ... -->
  const vc = Number((body.match(/versionCode\s*:\s*(\d+)/i) || [])[1] || 0);
  const sha = ((body.match(/sha256\s*:\s*([0-9a-f]{64})/i) || [])[1] || "").toLowerCase();
  const notes = body
    .split("\n")
    .filter((l) => l.trim() && !/versionCode\s*:/i.test(l) && !/sha256\s*:/i.test(l) && !/^\s*<!--/.test(l))
    .slice(0, 8)
    .join("\n")
    .slice(0, 700);
  const data = {
    versionCode: vc,
    versionName: String(j.tag_name || "").replace(/^Release_v/i, "") || String(j.name || ""),
    apkUrl: apk.browser_download_url,
    size: apk.size || 0,
    sha256: sha,
    notes,
    publishedAt: j.published_at || "",
  };
  return data;
}

// ---------------- أحدث نسخة من تطبيقات الويندوز ----------------
// المصدر الأول: مانيفست صغير في الريبو العام (tag اسمه latest). الاحتياطي: الريبو الخاص
// بتوكن بيتقرا من سيرفر الـ Worker بس (env.GITHUB_TOKEN)، ومبيوصلش لأي تطبيق.
const DESKTOP_APPS = {
  "desktop": { repos: ["amrezo134/chatapp-downloads", "amrezo134/Chatapp"], file: "desktop.json", prefix: "Desktop_v" },
  "mail-desktop": { repos: ["amrezo134/creatix-mail-downloads", "amrezo134/Chatapp"], file: "mail-desktop.json", prefix: "MailDesktop_v" },
};
const PRIVATE_REPO = "amrezo134/Chatapp";
const desktopCache = new Map();

function cmpVersion(a, b) {
  const x = String(a).split(".").map((n) => parseInt(n, 10) || 0);
  const y = String(b).split(".").map((n) => parseInt(n, 10) || 0);
  for (let i = 0; i < Math.max(x.length, y.length); i++) {
    const p = x[i] || 0, q = y[i] || 0;
    if (p !== q) return p > q ? 1 : -1;
  }
  return 0;
}

async function fetchDesktopLatest(kind, env) {
  const cfg = DESKTOP_APPS[kind];
  if (!cfg) throw new Error("unknown app");
  const now = Date.now();
  const hit = desktopCache.get(kind);
  if (hit && now - hit.at < 10 * 60 * 1000) return hit.data;

  // ١) المانيفست العام
  for (const repo of cfg.repos) {
    try {
      const r = await fetch(`https://github.com/${repo}/releases/download/latest/${cfg.file}`, {
        headers: { "User-Agent": "Chatapp-Worker" }, redirect: "follow",
      });
      if (!r.ok) continue;
      const d = await r.json();
      if (d && d.version) {
        const data = {
          version: String(d.version), tag: String(d.tag || ""), url: String(d.url || ""),
          notes: String(d.notes || "").slice(0, 700), publishedAt: String(d.publishedAt || ""),
        };
        desktopCache.set(kind, { at: now, data });
        return data;
      }
    } catch (e) { /* نكمل */ }
  }

  // ٢) الاحتياطي: قايمة releases في الريبو الخاص بالتوكن
  if (!env.GITHUB_TOKEN) throw new Error("no desktop manifest and no GITHUB_TOKEN");
  const r = await fetch(`https://api.github.com/repos/${PRIVATE_REPO}/releases?per_page=100`, {
    headers: {
      "Accept": "application/vnd.github+json",
      "User-Agent": "Chatapp-Worker",
      "Authorization": `Bearer ${env.GITHUB_TOKEN}`,
    },
  });
  if (!r.ok) throw new Error(`github ${r.status}`);
  const list = await r.json();
  let best = null;
  for (const rel of Array.isArray(list) ? list : []) {
    const tag = String(rel.tag_name || "");
    if (rel.draft || !tag.startsWith(cfg.prefix)) continue;
    const version = tag.slice(cfg.prefix.length);
    if (!best || cmpVersion(version, best.version) > 0) {
      best = {
        version, tag, url: String(rel.html_url || ""),
        notes: String(rel.body || "").slice(0, 700), publishedAt: String(rel.published_at || ""),
      };
    }
  }
  if (!best) throw new Error("no release for this app");
  desktopCache.set(kind, { at: now, data: best });
  return best;
}

let lastStatsRun = 0;

// ---------------- لازم يوزر مسجل فعلًا: بنتحقق من توقيع توكن Firebase (مش مجرد وجود الهيدر) ----------------
async function requireUser(request, env, cors) {
  const auth = request.headers.get("Authorization") || "";
  const idToken = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
  if (!idToken) return { res: new Response("Unauthorized", { status: 401, headers: cors }) };
  try {
    const payload = await verifyFirebaseToken(idToken, env.FIREBASE_PROJECT_ID || "chatapp-dc50b");
    return { uid: payload.sub };
  } catch (e) {
    return { res: new Response("Unauthorized", { status: 401, headers: cors }) };
  }
}

// حد بسيط لكل يوزر (في ذاكرة الـ Worker الحالي بس، يمنع الاستهلاك الغلط من حساب واحد)
const userHits = new Map();
function tooMany(uid, bucket, max, windowMs) {
  const now = Date.now();
  const k = `${bucket}:${uid}`;
  const arr = (userHits.get(k) || []).filter((t) => now - t < windowMs);
  if (arr.length >= max) { userHits.set(k, arr); return true; }
  arr.push(now); userHits.set(k, arr);
  if (userHits.size > 5000) userHits.clear();
  return false;
}

// مسح مرفقات الرسايل اللي عدّى عليها ٣٠ يوم (اللي اترفعت بعلامة exp بس). الباقي مبيتلمسش.
async function cleanupExpiredMedia(env) {
  const now = Date.now();
  let cursor, deleted = 0;
  for (let page = 0; page < 20; page++) {
    const l = await env.MEDIA_BUCKET.list({ cursor, limit: 500, include: ["customMetadata"] });
    const dead = l.objects.filter((o) => o.customMetadata && o.customMetadata.exp && Number(o.customMetadata.exp) < now).map((o) => o.key);
    if (dead.length) { await env.MEDIA_BUCKET.delete(dead); deleted += dead.length; }
    if (!l.truncated) break;
    cursor = l.cursor;
  }
  console.log("media cleanup deleted", deleted);
}


// مسح الرسايل الخاصة اللي عدّى عليها ٣٠ يوم ولسه متسلّمتش (الحقل expireAt) من Firestore.
// بيشتغل كل ٦ ساعات بس عشان يفضل جوه الحصة المجانية.
async function cleanupExpiredMessages(env) {
  if (new Date().getUTCHours() % 6 !== 0) return { skipped: true };
  if (!env.STATS_SA_JSON) throw new Error("service account secret not set");
  const rawSa = env.STATS_SA_JSON.trim();
  const sa = JSON.parse(rawSa.startsWith("{") ? rawSa : new TextDecoder().decode(Uint8Array.from(atob(rawSa), (c) => c.charCodeAt(0))));
  const token = await googleAccessToken(sa, "https://www.googleapis.com/auth/datastore");
  const root = `projects/${sa.project_id}/databases/(default)/documents`;
  const base = `https://firestore.googleapis.com/v1/${root}`;
  const headers = { "Authorization": `Bearer ${token}`, "Content-Type": "application/json" };
  const nowIso = new Date().toISOString();
  let page = "", chats = 0, deleted = 0;
  for (let p = 0; p < 10; p++) {
    const r = await fetch(`${base}/chats?pageSize=200&mask.fieldPaths=participants${page ? "&pageToken=" + encodeURIComponent(page) : ""}`, { headers });
    if (!r.ok) throw new Error(`list chats HTTP ${r.status}`);
    const j = await r.json();
    for (const d of j.documents || []) {
      chats++;
      const q = await fetch(`${base}/chats/${d.name.split("/").pop()}:runQuery`, {
        method: "POST", headers,
        body: JSON.stringify({ structuredQuery: {
          from: [{ collectionId: "messages" }],
          where: { fieldFilter: { field: { fieldPath: "expireAt" }, op: "LESS_THAN", value: { timestampValue: nowIso } } },
          limit: 100,
        } }),
      });
      if (!q.ok) throw new Error(`query HTTP ${q.status}`);
      const names = (await q.json()).filter((x) => x.document).map((x) => x.document.name);
      if (names.length) {
        const w = await fetch(`${base}:batchWrite`, { method: "POST", headers, body: JSON.stringify({ writes: names.map((n) => ({ delete: n })) }) });
        if (!w.ok) throw new Error(`delete HTTP ${w.status}: ${(await w.text()).slice(0, 150)}`);
        deleted += names.length;
      }
    }
    page = j.nextPageToken || "";
    if (!page) break;
  }
  console.log("expired messages cleanup", JSON.stringify({ chats, deleted }));
  return { chats, deleted };
}

// إرسال Push عن طريق الـ Worker: مفتاح FCM بقى هنا كسر في Cloudflare، مش جوه التطبيق.
let fcmCache = { at: 0, token: "", pid: "" };
async function handlePush(request, env, cors) {
  const u = await requireUser(request, env, cors);
  if (u.res) return u.res;
  if (tooMany(u.uid, "push", 120, 60000)) return new Response("كتير أوي", { status: 429, headers: cors });
  if (!env.FCM_SA_JSON) return new Response("push not configured", { status: 503, headers: cors });
  let b;
  try { b = await request.json(); } catch (e) { return new Response("bad request", { status: 400, headers: cors }); }
  const kind = b.kind, target = String(b.target || "");
  const raw = b.data && typeof b.data === "object" ? b.data : {};
  const keys = Object.keys(raw).slice(0, 20);
  const data = {};
  for (const k of keys) {
    // FCM بيرفض الرسالة كلها لو فيه مفتاح محجوز: from / message_type / collapse_key / google.* / gcm.*
    const name = String(k);
    const safe = /^from$/i.test(name) ? "callFrom"
      : (/^(message_type|collapse_key)$/i.test(name) || /^(google|gcm)/i.test(name)) ? "k_" + name
      : name;
    data[safe.slice(0, 40)] = String(raw[k]).slice(0, 1000);
  }
  if ("senderId" in data) data.senderId = u.uid;
  if ("fromUid" in data) data.fromUid = u.uid;
  const message = { data, android: { priority: "high" } };
  if (kind === "topic") {
    if (!/^(global_group|cg_[A-Za-z0-9_-]{1,60})$/.test(target)) return new Response("bad topic", { status: 400, headers: cors });
    message.topic = target;
  } else if (kind === "token") {
    if (target.length < 20 || target.length > 400) return new Response("bad token", { status: 400, headers: cors });
    message.token = target;
  } else return new Response("bad kind", { status: 400, headers: cors });
  const rawSa = env.FCM_SA_JSON.trim();
  const sa = JSON.parse(rawSa.startsWith("{") ? rawSa : new TextDecoder().decode(Uint8Array.from(atob(rawSa), (c) => c.charCodeAt(0))));
  if (Date.now() - fcmCache.at > 50 * 60 * 1000 || fcmCache.pid !== sa.project_id) {
    fcmCache = { at: Date.now(), token: await googleAccessToken(sa, "https://www.googleapis.com/auth/firebase.messaging"), pid: sa.project_id };
  }
  const r = await fetch(`https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`, {
    method: "POST",
    headers: { "Authorization": `Bearer ${fcmCache.token}`, "Content-Type": "application/json" },
    body: JSON.stringify({ message }),
  });
  // لو FCM قال إن التوكن مش صالح/مش مسجل، بنرجّع 404 عشان التطبيق يقول
  // "الطرف التاني مش متاح دلوقتي" بدل ما يفتكر إن النت بايظ
  let detail = "";
  try { detail = await r.text(); } catch (e) { /* مش مانع */ }
  const unreachable = /UNREGISTERED|INVALID_ARGUMENT|NOT_FOUND|SENDER_ID_MISMATCH/i.test(detail);
  // تشخيص: بنسجل سبب FCM الحقيقي وبيرجع للتطبيق كمان، عشان "مش متاح" متبقاش تخمين
  if (!r.ok) console.log("push failed", JSON.stringify({ fcmStatus: r.status, project: sa.project_id, unreachable, detail: detail.slice(0, 400) }));
  let reason = "";
  if (!r.ok) {
    const m = /"message"\s*:\s*"([^"]{1,140})"/.exec(detail);
    reason = m ? m[1] : ("FCM " + r.status);
  }
  return new Response(JSON.stringify({
    ok: r.ok, unreachable,
    fcmStatus: r.status,
    project: sa.project_id,
    reason
  }), {
    status: r.ok ? 200 : (unreachable ? 404 : 502),
    headers: { ...cors, "Content-Type": "application/json" },
  });
}

// ---------------- كتابة آمنة في Firestore بشرط عدم التغيير ----------------
// بنستخدم documents:commit مع currentDocument.updateTime، فأي كتابة مبنية على
// قراءة قديمة بترفض. ده اللي بيمنع محاولة خروج متأخرة إنها تفرّغ مقعد جديد.
function fsValue(v) {
  if (typeof v === "string") return { stringValue: v };
  if (typeof v === "number") return { integerValue: String(v) };
  if (typeof v === "boolean") return { booleanValue: v };
  return null;
}

function fsFields(obj) {
  const out = {};
  for (const [k, v] of Object.entries(obj)) {
    if (Array.isArray(v)) {
      out[k] = { arrayValue: { values: v.map((x) => ({ stringValue: String(x) })) } };
    } else if (v && typeof v === "object") {
      out[k] = { mapValue: { fields: fsFields(v) } };
    } else {
      out[k] = fsValue(v);
    }
  }
  return out;
}

/** كتابة بحقل واحد أو أكثر، بشرط إن المستند ما اتغيرش من وقت القراءة */
async function fsCommit(dsToken, projectId, docName, fields, fieldPaths, updateTime) {
  const body = {
    writes: [{
      update: { name: docName, fields: fsFields(fields) },
      updateMask: { fieldPaths },
      ...(updateTime ? { currentDocument: { updateTime } } : {}),
    }],
  };
  const res = await fetch(`https://firestore.googleapis.com/v1/projects/${projectId}/databases/(default)/documents:commit`, {
    method: "POST",
    headers: { "Authorization": `Bearer ${dsToken}`, "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  if (res.ok) return { ok: true, status: res.status };
  const text = await res.text().catch(() => "");
  return { ok: false, status: res.status, detail: text.slice(0, 200) };
}

/** شيل إذن أجورا لرقم معين في قناة معينة (banning rule) */
async function banAgoraJoin(env, channel, uid, seconds) {
  if (!env.AGORA_CUSTOMER_ID || !env.AGORA_CUSTOMER_SECRET) return { ok: false, reason: "agora rest not configured" };
  try {
    const basic = btoa(`${env.AGORA_CUSTOMER_ID}:${env.AGORA_CUSTOMER_SECRET}`);
    const res = await fetch("https://api.agora.io/dev/v1/kicking-rule", {
      method: "POST",
      headers: { "Content-Type": "application/json", "Accept": "application/json", "Authorization": `Basic ${basic}` },
      body: JSON.stringify({ appid: env.AGORA_APP_ID, cname: channel, uid, time_in_seconds: seconds, privileges: ["join_channel"] }),
    });
    const body = await res.json().catch(() => ({}));
    const ok = res.ok && body.status === "success";
    if (!ok) console.log("agora ban failed", JSON.stringify({ status: res.status, detail: JSON.stringify(body).slice(0, 160) }));
    return { ok, reason: ok ? "" : `agora ${res.status}` };
  } catch (e) {
    return { ok: false, reason: String(e).slice(0, 120) };
  }
}

export default {
  // كل نص ساعة (Cron Trigger مجاني) بنحدّث عدد الأعضاء
  async scheduled(event, env, ctx) {
    ctx.waitUntil(refreshMemberCount(env).catch((e) => console.log("stats error", String(e))));
    ctx.waitUntil(cleanupExpiredMessages(env).catch((e) => console.log("msg cleanup error", String(e))));
    ctx.waitUntil(cleanupExpiredMedia(env).catch((e) => console.log("cleanup error", String(e))));
  },

  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    const cors = {
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "GET,POST,OPTIONS",
      "Access-Control-Allow-Headers": "Content-Type,Authorization,X-File-Name,X-File-Type,X-Lang,X-Expire",
    };

    if (request.method === "OPTIONS") {
      return new Response(null, { headers: cors });
    }

    if (url.pathname === "/push" && request.method === "POST") return handlePush(request, env, cors);

    // مكتبة الملصقات العامة (قايمة، نشر، بلاغ، حذف، كلمات قريبة)
    if (url.pathname.startsWith("/sticker/")) {
      const res = await handleSticker(request, env, url, cors, { verifyFirebaseToken, googleAccessToken });
      if (res) return res;
    }

    // أحدث نسخة من التطبيق: بيرجع رقم النسخة ولينك الـ APK والبصمة، للتحديث من جوه التطبيق
    if (url.pathname === "/app/latest" && request.method === "GET") {
      try {
        const data = await fetchLatestRelease(env);
        return new Response(JSON.stringify(data), {
          headers: { ...cors, "Content-Type": "application/json", "Cache-Control": "public, max-age=600" },
        });
      } catch (e) {
        return new Response(JSON.stringify({ error: String(e).slice(0, 200) }), {
          status: 502, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
    }

    // أحدث نسخة من تطبيقات الويندوز: /desktop/latest و /mail-desktop/latest
    // بيقروا الريبو الخاص بتوكن بيتقرا من سيرفر الـ Worker بس (مفيش توكن في تطبيق الويندوز)
    if ((url.pathname === "/desktop/latest" || url.pathname === "/mail-desktop/latest") && request.method === "GET") {
      try {
        const kind = url.pathname === "/desktop/latest" ? "desktop" : "mail-desktop";
        const data = await fetchDesktopLatest(kind, env);
        return new Response(JSON.stringify(data), {
          headers: { ...cors, "Content-Type": "application/json", "Cache-Control": "public, max-age=600" },
        });
      } catch (e) {
        return new Response(JSON.stringify({ error: "unavailable" }), {
          status: 502, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
    }

    // تحديث عدد الأعضاء فورًا (آمن: بيعد بس ومحدود بمرة كل دقيقة)
    if (url.pathname === "/stats/refresh" && request.method === "GET") {
      if (Date.now() - lastStatsRun < 60000) {
        return new Response(JSON.stringify({ error: "حاول بعد دقيقة" }), {
          status: 429, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      lastStatsRun = Date.now();
      try {
        const r = await refreshMemberCount(env);
        return new Response(JSON.stringify(r), { headers: { ...cors, "Content-Type": "application/json" } });
      } catch (e) {
        return new Response(JSON.stringify({ error: String(e).slice(0, 300) }), {
          status: 502, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
    }

    // رفع ملف: POST /upload
    if (url.pathname === "/upload" && request.method === "POST") {
      const u = await requireUser(request, env, cors);
      if (u.res) return u.res;
      if (tooMany(u.uid, "upload", 40, 60000)) {
        return new Response("كتير أوي، استنى شوية", { status: 429, headers: cors });
      }

      const MAX_FILE_SIZE = 20 * 1024 * 1024;
      const contentLength = Number(request.headers.get("Content-Length") || 0);
      if (contentLength > MAX_FILE_SIZE) {
        return new Response("حجم الملف أكبر من 20 ميجا", { status: 413, headers: cors });
      }

      // اسم الملف: من غير مسارات أو رموز غريبة وبطول محدود
      const fileName = (request.headers.get("X-File-Name") || "").replace(/[^A-Za-z0-9._-]/g, "_").slice(0, 80) || crypto.randomUUID();
      const fileType = (request.headers.get("X-File-Type") || "application/octet-stream").slice(0, 100);
      const key = `${Date.now()}_${crypto.randomUUID()}_${fileName}`;

      const body = await request.arrayBuffer();

      if (body.byteLength > MAX_FILE_SIZE) {
        return new Response("حجم الملف أكبر من 20 ميجا", { status: 413, headers: cors });
      }

      // مرفقات الرسايل (X-Expire: 1) بتتمسح تلقائيًا بعد ٣٠ يوم. الصور الشخصية والملصقات مبتتمسحش.
      const expire = request.headers.get("X-Expire") === "1";
      await env.MEDIA_BUCKET.put(key, body, {
        httpMetadata: { contentType: fileType },
        // "مرة واحدة": بتتمسح أول ما حد غير صاحبها يفتحها، ولو محدش فتحها بعد ٢٤ ساعة (الكرون)
        customMetadata: (() => {
          const m = { up: u.uid };
          if (fileName.startsWith("once_")) m.exp = String(Date.now() + 24 * 3600 * 1000);
          else if (fileName.startsWith("sync_")) m.exp = String(Date.now() + 3600 * 1000);
          else if (expire) m.exp = String(Date.now() + 30 * 86400000);
          return m;
        })(),
      });

      const publicUrl = `${url.origin}/file/${key}`;
      return new Response(JSON.stringify({ url: publicUrl, key }), {
        headers: { ...cors, "Content-Type": "application/json" },
      });
    }

    // تحويل الصوت لنص (Groq Whisper، مجاني): POST /ai/transcribe والجسم هو ملف الصوت نفسه
    if (url.pathname === "/ai/transcribe" && request.method === "POST") {
      const u = await requireUser(request, env, cors);
      if (u.res) return u.res;
      if (tooMany(u.uid, "stt", 20, 60000)) {
        return new Response(JSON.stringify({ error: "كتير أوي، استنى شوية" }), {
          status: 429, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      if (!env.GROQ_API_KEY) {
        return new Response(JSON.stringify({ error: "groq key not set" }), {
          status: 500, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      const audio = await request.arrayBuffer();
      const MAX_AUDIO = 24 * 1024 * 1024; // حد Groq المجاني 25MB
      if (audio.byteLength === 0 || audio.byteLength > MAX_AUDIO) {
        return new Response(JSON.stringify({ error: "حجم الصوت غير مناسب (أقصى حد 24 ميجا)" }), {
          status: 413, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      const fileName = request.headers.get("X-File-Name") || "voice.m4a";
      const fileType = request.headers.get("X-File-Type") || "audio/mp4";
      const lang = (request.headers.get("X-Lang") || "ar").slice(0, 5);
      const form = new FormData();
      form.append("file", new File([audio], fileName, { type: fileType }));
      form.append("model", "whisper-large-v3");
      form.append("response_format", "json");
      form.append("temperature", "0");
      if (lang !== "auto") form.append("language", lang);
      try {
        const r = await fetch("https://api.groq.com/openai/v1/audio/transcriptions", {
          method: "POST",
          headers: { "Authorization": `Bearer ${env.GROQ_API_KEY}` },
          body: form,
        });
        const raw = await r.text();
        if (!r.ok) {
          return new Response(JSON.stringify({ error: `whisper HTTP ${r.status}: ${raw.slice(0, 150)}` }), {
            status: 502, headers: { ...cors, "Content-Type": "application/json" },
          });
        }
        const j = JSON.parse(raw);
        return new Response(JSON.stringify({ text: (j.text || "").trim() }), {
          headers: { ...cors, "Content-Type": "application/json" },
        });
      } catch (err) {
        return new Response(JSON.stringify({ error: String(err).slice(0, 150) }), {
          status: 502, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
    }

    // شات الـ AI: POST /gemini/chat (الاسم قديم، بيشتغل Groq بس)
    if (url.pathname === "/gemini/chat" && request.method === "POST") {
      const u = await requireUser(request, env, cors);
      if (u.res) return u.res;
      if (tooMany(u.uid, "chat", 30, 60000)) {
        return new Response(JSON.stringify({ error: "كتير أوي، استنى شوية" }), {
          status: 429, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      if (Number(request.headers.get("Content-Length") || 0) > 8 * 1024 * 1024) {
        return new Response("الطلب كبير", { status: 413, headers: cors });
      }

      let payload;
      try {
        payload = await request.json();
      } catch {
        return new Response("JSON غير صالح", { status: 400, headers: cors });
      }

      const contents = Array.isArray(payload.contents) ? payload.contents : [];
      if (contents.length === 0) {
        return new Response("contents مطلوب", { status: 400, headers: cors });
      }

      const messages = [];

      const systemText = payload.systemInstruction?.parts?.map((p) => p.text || "").join("") || "";
      if (systemText) {
        messages.push({ role: "system", content: systemText });
      }

      // صور: لو في جزء inlineData بنبعته لموديل الرؤية (qwen على Groq بس)
      let hasImage = false;
      for (const c of contents) {
        const role = c.role === "model" ? "assistant" : "user";
        const parts = Array.isArray(c.parts) ? c.parts : [];
        const text = parts.map((p) => p.text || "").join("");
        const imgs = parts.filter((p) => p.inlineData && p.inlineData.data);
        if (imgs.length > 0 && role === "user") {
          hasImage = true;
          const content = [{ type: "text", text: text || "ايه الموجود في الصورة؟" }];
          for (const im of imgs.slice(0, 3)) {
            content.push({
              type: "image_url",
              image_url: { url: `data:${im.inlineData.mimeType || "image/jpeg"};base64,${im.inlineData.data}` },
            });
          }
          messages.push({ role, content });
        } else {
          messages.push({ role, content: text });
        }
      }

      // Groq بس (مجاني من غير كارت): GROQ_API_KEY متضاف كـ Secret
      const errors = [];
      // أرقام الاستخدام الحقيقية من هيدرز Groq (x-ratelimit-*-requests): الحد اليومي والمتبقي للمفتاح كله
      let groqUsage;

      if (env.GROQ_API_KEY) {
        const GROQ_MODELS = hasImage ? ["qwen/qwen3.8-27b"] : ["openai/gpt-oss-120b", "qwen/qwen3.8-27b"];
        for (const model of GROQ_MODELS) {
          try {
            const ctrl = new AbortController();
            const timer = setTimeout(() => ctrl.abort(), 20000);
            const reqBody = { model, messages, temperature: 0.8, max_tokens: 2048 };
            if (model.startsWith("openai/gpt-oss")) reqBody.reasoning_effort = "low";
            const r = await fetch("https://api.groq.com/openai/v1/chat/completions", {
              method: "POST",
              headers: {
                "Authorization": `Bearer ${env.GROQ_API_KEY}`,
                "Content-Type": "application/json",
              },
              body: JSON.stringify(reqBody),
              signal: ctrl.signal,
            });
            clearTimeout(timer);
            const hLimit = Number(r.headers.get("x-ratelimit-limit-requests"));
            const hRemaining = Number(r.headers.get("x-ratelimit-remaining-requests"));
            if (hLimit > 0 && !Number.isNaN(hRemaining)) {
              groqUsage = { limit: hLimit, remaining: hRemaining, reset: r.headers.get("x-ratelimit-reset-requests") || "" };
            }
            if (!r.ok) {
              errors.push(`${model} HTTP ${r.status}: ${(await r.text()).slice(0, 100)}`);
              continue;
            }
            const j = await r.json();
            const reply = (j?.choices?.[0]?.message?.content || "").replace(/<think>[\s\S]*?<\/think>/g, "").trim();
            if (reply) {
              return new Response(JSON.stringify({ reply, provider: `groq:${model}`, usage: groqUsage }), {
                headers: { ...cors, "Content-Type": "application/json" },
              });
            }
            errors.push(`${model} empty reply`);
          } catch (err) {
            errors.push(`${model} ${String(err).slice(0, 100)}`);
          }
        }
      } else {
        errors.push("groq key not set");
      }

      return new Response(JSON.stringify({ error: errors.join(" | "), usage: groqUsage }), {
        status: 502,
        headers: { ...cors, "Content-Type": "application/json" },
      });
    }

    // توكن مكالمة صوت/فيديو: POST /call/token
    // الجسم: {"to":"<uid الطرف التاني>"} — والهيدر: Authorization: Bearer <Firebase ID token>
    // رنة مكالمة جماعية: POST /call/ring  {callId, channel, video, fromName, members:[uid,...]}
    // بيرن على كل الأعضاء في طلب واحد، وبيرجع حالة كل واحد.
    if (url.pathname === "/call/ring" && request.method === "POST") {
      const u = await requireUser(request, env, cors);
      if (u.res) return u.res;
      if (tooMany(u.uid, "callring", 30, 60000)) return new Response("كتير أوي", { status: 429, headers: cors });
      if (!env.FCM_SA_JSON) return new Response("push not configured", { status: 503, headers: cors });
      let b;
      try { b = await request.json(); } catch (e) { return new Response("bad request", { status: 400, headers: cors }); }
      const callId = String(b.callId || "").slice(0, 60);
      const channel = String(b.channel || "").slice(0, 64);
      const video = b.video === true || b.video === "1";
      const fromName = String(b.fromName || "").slice(0, 60);
      const members = Array.isArray(b.members) ? b.members.map(String).filter((x) => /^[A-Za-z0-9_-]{6,64}$/.test(x)) : [];
      if (!callId || !channel) return new Response(JSON.stringify({ error: "callId/channel required" }), { status: 400, headers: { ...cors, "Content-Type": "application/json" } });
      const targets = [...new Set(members)].filter((m) => m !== u.uid).slice(0, 7);
      if (!targets.length) return new Response(JSON.stringify({ error: "no members" }), { status: 400, headers: { ...cors, "Content-Type": "application/json" } });

      const rawSa = env.FCM_SA_JSON.trim();
      const sa = JSON.parse(rawSa.startsWith("{") ? rawSa : new TextDecoder().decode(Uint8Array.from(atob(rawSa), (c) => c.charCodeAt(0))));
      let token = "";
      let storeToken = "";
      try { token = await googleAccessToken(sa, "https://www.googleapis.com/auth/firebase.messaging"); }
      catch (e) { return new Response(JSON.stringify({ error: "fcm auth failed" }), { status: 502, headers: { ...cors, "Content-Type": "application/json" } }); }
      try { storeToken = await googleAccessToken(sa, "https://www.googleapis.com/auth/datastore"); } catch (e) { storeToken = ""; }

      // سقف المكالمة ٦: السقف الحقيقي في التطبيق جوه معاملة فايرستور، وده حزام تاني على السيرفر
      // عشان محدش يقدر يرن على سابع حتى لو عدّل التطبيق.
      if (storeToken) {
        try {
          const cr = await fetch(`https://firestore.googleapis.com/v1/projects/${sa.project_id}/databases/(default)/documents/calls/${encodeURIComponent(callId)}`, {
            headers: { "Authorization": `Bearer ${storeToken}` },
          });
          if (cr.ok) {
            const cj = await cr.json();
            const mem = ((cj.fields && cj.fields.members && cj.fields.members.arrayValue && cj.fields.members.arrayValue.values) || []).map((v) => v.stringValue);
            // اللي محجوز بالفعل في المستند لازم الرنة توصله (التطبيق بيحجز الأول وبعدين يرن)،
            // واللي مش محجوز بيتحسبله مكان فاضي بس.
            // بنرن على المحجوزين بس: مفيش رنة لحد مش في members، عشان مفيش مقعد من غير حجز
            const allowed = targets.filter((m) => mem.includes(m));
            if (!allowed.length) {
              return new Response(JSON.stringify({ error: "call full", members: mem.length }), {
                status: 409,
                headers: { ...cors, "Content-Type": "application/json" },
              });
            }
            targets.length = 0;
            targets.push(...allowed);
          }
        } catch (e) { /* القراءة فشلت: السقف في التطبيق */ }
      }

      const results = [];
      for (const m of targets) {
        let deviceToken = "";
        if (storeToken) {
          try {
            const r = await fetch(`https://firestore.googleapis.com/v1/projects/${sa.project_id}/databases/(default)/documents/users/${encodeURIComponent(m)}`, {
              headers: { "Authorization": `Bearer ${storeToken}` },
            });
            if (r.ok) {
              const j = await r.json();
              deviceToken = (j.fields && j.fields.fcmToken && j.fields.fcmToken.stringValue) || "";
            }
          } catch (e) { /* العضو ده هيترجع unreachable */ }
        }
        if (!deviceToken) { results.push({ uid: m, ok: false, reason: "no token" }); continue; }
        const data = { type: "call_group", callId, channel, callFrom: u.uid, fromName, video: video ? "1" : "0" };
        try {
          const r = await fetch(`https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`, {
            method: "POST",
            headers: { "Authorization": `Bearer ${token}`, "Content-Type": "application/json" },
            body: JSON.stringify({ message: { token: deviceToken, data, android: { priority: "high" } } }),
          });
          let detail = "";
          try { detail = await r.text(); } catch (e) { /* مش مانع */ }
          if (!r.ok) console.log("group ring failed", JSON.stringify({ uid: m, status: r.status, detail: detail.slice(0, 200) }));
          results.push({ uid: m, ok: r.ok, reason: r.ok ? "" : ("FCM " + r.status) });
        } catch (e) {
          results.push({ uid: m, ok: false, reason: "network" });
        }
      }
      return new Response(JSON.stringify({ ok: results.some((x) => x.ok), results }), {
        headers: { ...cors, "Content-Type": "application/json" },
      });
    }

    // كشف مقاعد المكالمة: POST /call/seats {"callId":"..."}
    // بيرجع رقم أجورا لكل عضو، عشان التطبيق يحدّث الأسماء والكتم لما حد جديد يدخل
    // أو حد قديم يترجع للمكالمة، مش بس وقت الدخول الأول.
    if (url.pathname === "/call/seats" && request.method === "POST") {
      const auth = request.headers.get("Authorization") || "";
      const idToken = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
      if (!idToken) {
        return new Response(JSON.stringify({ error: "unauthorized" }), {
          status: 401, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      const projectId = env.FIREBASE_PROJECT_ID || "chatapp-dc50b";
      let me;
      try {
        me = (await verifyFirebaseToken(idToken, projectId)).sub;
      } catch (e) {
        return new Response(JSON.stringify({ error: "unauthorized" }), {
          status: 401, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      let body;
      try {
        body = await request.json();
      } catch {
        return new Response(JSON.stringify({ error: "JSON غير صالح" }), {
          status: 400, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      const seatsCallId = String((body && body.callId) || "").trim();
      if (!seatsCallId) {
        return new Response(JSON.stringify({ error: "callId required" }), {
          status: 400, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      const rawSaS = env.FCM_SA_JSON ? env.FCM_SA_JSON.trim() : "";
      if (!rawSaS) return new Response(JSON.stringify({ error: "push not configured" }), { status: 503, headers: { ...cors, "Content-Type": "application/json" } });
      let saS;
      try {
        saS = JSON.parse(rawSaS.startsWith("{") ? rawSaS : new TextDecoder().decode(Uint8Array.from(atob(rawSaS), (c) => c.charCodeAt(0))));
      } catch (e) {
        return new Response(JSON.stringify({ error: "sa parse" }), { status: 500, headers: { ...cors, "Content-Type": "application/json" } });
      }
      try {
        const dsTokenS = await googleAccessToken(saS, "https://www.googleapis.com/auth/datastore");
        const rr = await fetch(`https://firestore.googleapis.com/v1/projects/${saS.project_id}/databases/(default)/documents/calls/${encodeURIComponent(seatsCallId)}`, {
          headers: { "Authorization": `Bearer ${dsTokenS}` },
        });
        if (!rr.ok) {
          return new Response(JSON.stringify({ error: "call not found" }), { status: 404, headers: { ...cors, "Content-Type": "application/json" } });
        }
        const docS = await rr.json();
        if (!membersOf(docS).includes(me)) {
          return new Response(JSON.stringify({ error: "not a member" }), { status: 403, headers: { ...cors, "Content-Type": "application/json" } });
        }
        const seats = await Promise.all(rosterOf(docS).map(async (r) => ({ uid: r.uid, agora: await agoraUid(r.seed) })));
        return new Response(JSON.stringify({ seats }), {
          headers: { ...cors, "Content-Type": "application/json" },
        });
      } catch (e) {
        return new Response(JSON.stringify({ error: String(e).slice(0, 150) }), { status: 502, headers: { ...cors, "Content-Type": "application/json" } });
      }
    }

    // خروج آمن من مكالمة جماعية: POST /call/leave  {"callId":"..."}
    // الترتيب: نقفل المقعد (مفيش توكن جديد يتطلع له) → نشيل رقم أجورا اللي اتطلع
    // فعلًا للمقعد ده → نحرر المقعد. كل كتابة بشرط updateTime، فأي محاولة قديمة
    // ما تقدرش تفرّغ مقعد جديد ولا ترجّع مقعد قديم.
    if (url.pathname === "/call/leave" && request.method === "POST") {
      const auth = request.headers.get("Authorization") || "";
      const idToken = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
      if (!idToken) {
        return new Response(JSON.stringify({ error: "unauthorized" }), {
          status: 401, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      const projectId = env.FIREBASE_PROJECT_ID || "chatapp-dc50b";
      let me;
      try {
        me = (await verifyFirebaseToken(idToken, projectId)).sub;
      } catch (e) {
        return new Response(JSON.stringify({ error: "unauthorized" }), {
          status: 401, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      let body;
      try {
        body = await request.json();
      } catch {
        return new Response(JSON.stringify({ error: "JSON غير صالح" }), {
          status: 400, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      const callId = String((body && body.callId) || "").trim();
      if (!callId) {
        return new Response(JSON.stringify({ error: "callId required" }), {
          status: 400, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      const rawSa = env.FCM_SA_JSON ? env.FCM_SA_JSON.trim() : "";
      if (!rawSa) return new Response(JSON.stringify({ error: "push not configured" }), { status: 503, headers: { ...cors, "Content-Type": "application/json" } });
      let sa;
      try {
        sa = JSON.parse(rawSa.startsWith("{") ? rawSa : new TextDecoder().decode(Uint8Array.from(atob(rawSa), (c) => c.charCodeAt(0))));
      } catch (e) {
        return new Response(JSON.stringify({ error: "sa parse" }), { status: 500, headers: { ...cors, "Content-Type": "application/json" } });
      }
      const dsToken = await googleAccessToken(sa, "https://www.googleapis.com/auth/datastore");
      const docName = `projects/${sa.project_id}/databases/(default)/documents/calls/${callId}`;
      const docUrl = `https://firestore.googleapis.com/v1/${docName}`;
      const readDoc = async () => {
        const rr = await fetch(docUrl, { headers: { "Authorization": `Bearer ${dsToken}` } });
        return rr.ok ? rr.json() : null;
      };

      let lastReason = "";
      for (let attempt = 0; attempt < 3; attempt++) {
        const doc = await readDoc();
        if (!doc || !doc.fields) {
          return new Response(JSON.stringify({ error: "call not found" }), { status: 404, headers: { ...cors, "Content-Type": "application/json" } });
        }
        const plan = planLeave(doc, me);
        if (!plan.isMember) {
          return new Response(JSON.stringify({ ok: true, freed: false, reason: "not a member" }), {
            headers: { ...cors, "Content-Type": "application/json" },
          });
        }
        // البصمة: رقم المقعد اللي بيتقفل، وبها بنعرف إن اللي بنحرره هو نفسه
        const stamp = seatStamp(doc, me);
        const seed = agoraSeedFor(doc, me);
        const channel = plan.channel;
        if (plan.needsBan) {
          const closing = { ...closingOf(doc), [me]: stamp || "legacy" };
          const closed = await fsCommit(dsToken, sa.project_id, docName, { closing }, ["closing"], doc.updateTime);
          if (!closed.ok) {
            lastReason = "close " + closed.status;
            continue;
          }
          const uidG = await agoraUid(seed);
          const banned = await banAgoraJoin(env, channel, uidG, banSecondsFor(21600));
          if (!banned.ok) {
            // المقعد بيفضل مقفول ومحجوز: مكالمة أصغر، ومش سابع أبدًا
            return new Response(JSON.stringify({ error: "could not revoke seat", reason: banned.reason, freed: false }), {
              status: 502, headers: { ...cors, "Content-Type": "application/json" },
            });
          }
        }
        const fresh = await readDoc();
        if (!fresh || !fresh.fields) {
          return new Response(JSON.stringify({ error: "call not found" }), { status: 404, headers: { ...cors, "Content-Type": "application/json" } });
        }
        if (!canFreeFor(fresh, me, stamp)) {
          // المقعد اتغير (اتحرر واتاخد تاني): المحاولة دي ما بتلمسش حاجة
          return new Response(JSON.stringify({ ok: true, freed: false, reason: "seat changed" }), {
            headers: { ...cors, "Content-Type": "application/json" },
          });
        }
        const out = applyLeave(fresh, me, plan.needsBan);
        if (!out.freed) {
          return new Response(JSON.stringify({ error: out.reason || "not freed", freed: false }), {
            status: 409, headers: { ...cors, "Content-Type": "application/json" },
          });
        }
        const drop = (o) => { const c = { ...o }; delete c[me]; return c; };
        const freed = await fsCommit(dsToken, sa.project_id, docName, {
          members: out.doc.members,
          admitted: out.doc.admitted,
          seatExpires: drop(mapOf(fresh, "seatExpires")),
          seatUid: drop(mapOf(fresh, "seatUid")),
          closing: drop(mapOf(fresh, "closing")),
        }, ["members", "admitted", "seatExpires", "seatUid", "closing"], fresh.updateTime);
        if (freed.ok) {
          return new Response(JSON.stringify({ ok: true, freed: true }), {
            headers: { ...cors, "Content-Type": "application/json" },
          });
        }
        lastReason = "free " + freed.status;
      }
      return new Response(JSON.stringify({ error: lastReason || "busy", freed: false }), {
        status: 502, headers: { ...cors, "Content-Type": "application/json" },
      });
    }

    if (url.pathname === "/call/token" && request.method === "POST") {
      const auth = request.headers.get("Authorization") || "";
      const idToken = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
      if (!idToken) {
        return new Response(JSON.stringify({ error: "unauthorized" }), {
          status: 401, headers: { ...cors, "Content-Type": "application/json" },
        });
      }

      const projectId = env.FIREBASE_PROJECT_ID || "chatapp-dc50b";
      let me;
      try {
        me = (await verifyFirebaseToken(idToken, projectId)).sub;
      } catch (e) {
        return new Response(JSON.stringify({ error: "unauthorized" }), {
          status: 401, headers: { ...cors, "Content-Type": "application/json" },
        });
      }

      if (!env.AGORA_APP_ID || !env.AGORA_APP_CERTIFICATE) {
        return new Response(JSON.stringify({ error: "agora not configured" }), {
          status: 500, headers: { ...cors, "Content-Type": "application/json" },
        });
      }

      let body;
      try {
        body = await request.json();
      } catch {
        return new Response(JSON.stringify({ error: "JSON غير صالح" }), {
          status: 400, headers: { ...cors, "Content-Type": "application/json" },
        });
      }

      // مكالمة جماعية: بناخد callId، ونتأكد إن اللي بيطلب عضو في المكالمة، وبعدين
      // بنطلع توكن لنفس قناة المستند. ده بيمنع أي حد ياخد توكن لقناة مش بتاعته.
      const groupCallId = String((body && body.callId) || "").trim();
      if (groupCallId) {
        const rawSa2 = env.FCM_SA_JSON ? env.FCM_SA_JSON.trim() : "";
        if (!rawSa2) return new Response(JSON.stringify({ error: "push not configured" }), { status: 503, headers: { ...cors, "Content-Type": "application/json" } });
        let sa2;
        try {
          sa2 = JSON.parse(rawSa2.startsWith("{") ? rawSa2 : new TextDecoder().decode(Uint8Array.from(atob(rawSa2), (c) => c.charCodeAt(0))));
        } catch (e) {
          return new Response(JSON.stringify({ error: "sa parse" }), { status: 500, headers: { ...cors, "Content-Type": "application/json" } });
        }
        let doc = null;
        try {
          const dsToken = await googleAccessToken(sa2, "https://www.googleapis.com/auth/datastore");
          const rr = await fetch(`https://firestore.googleapis.com/v1/projects/${sa2.project_id}/databases/(default)/documents/calls/${encodeURIComponent(groupCallId)}`, {
            headers: { "Authorization": `Bearer ${dsToken}` },
          });
          if (rr.ok) doc = await rr.json();
        } catch (e) { doc = null; }
        if (!doc || !doc.fields) {
          return new Response(JSON.stringify({ error: "call not found" }), { status: 404, headers: { ...cors, "Content-Type": "application/json" } });
        }
        const members = ((doc.fields.members && doc.fields.members.arrayValue && doc.fields.members.arrayValue.values) || []).map((v) => v.stringValue);
        const channelDoc = (doc.fields.channel && doc.fields.channel.stringValue) || "";
        if (!members.includes(me) || !channelDoc) {
          return new Response(JSON.stringify({ error: "not a member" }), { status: 403, headers: { ...cors, "Content-Type": "application/json" } });
        }
        // التوكن بيتطلع بعد ما المقعد يبقى "مدخل" مش بمجرد الحجز.
        // المستندات القديمة اللي مفيهاش حقل admitted بتتعامل زي الأول (كل الأعضاء مدخلين).
        // مقعد بيتقفل وقت الخروج ما بياخدش توكن جديد، لحد ما يتفرغ بأمان
        const verdict = tokenDecision(doc, me);
        if (!verdict.ok) {
          return new Response(JSON.stringify({ error: verdict.reason }), { status: 403, headers: { ...cors, "Content-Type": "application/json" } });
        }
        try {
          // رقم المقعد: بيتكتب مرة واحدة لأول توكن، والمقعد الجديد بياخد رقم جديد
          let docNow = doc;
          const docNameT = `projects/${sa2.project_id}/databases/(default)/documents/calls/${groupCallId}`;
          const docUrlT = `https://firestore.googleapis.com/v1/${docNameT}`;
          if (usesSeatUid(channelDoc) && !seatUidsOf(docNow)[me]) {
            for (let a = 0; a < 3; a++) {
              const res = await fsCommit(dsToken, sa2.project_id, docNameT, assignSeatUid(docNow, me, newSeatNonce()), ["seatUid"], docNow.updateTime);
              const rr2 = await fetch(docUrlT, { headers: { "Authorization": `Bearer ${dsToken}` } });
              if (rr2.ok) docNow = await rr2.json();
              if (res.ok) break;
            }
          }
          const uidG = await agoraUid(agoraSeedFor(docNow, me));
          const tokenG = await buildRtcToken(env.AGORA_APP_ID, env.AGORA_APP_CERTIFICATE, channelDoc, uidG, 21600);
          // كشف المقاعد: رقم أجورا لكل حساب، عشان التطبيق يعرف مين دخل ويسميه ويكتمه
          const seats = await Promise.all(rosterOf(docNow).map(async (r) => ({ uid: r.uid, agora: await agoraUid(r.seed) })));
          return new Response(JSON.stringify({ appId: env.AGORA_APP_ID, channel: channelDoc, uid: uidG, token: tokenG, expiresIn: 21600, seats }), {
            headers: { ...cors, "Content-Type": "application/json" },
          });
        } catch (e) {
          return new Response(JSON.stringify({ error: String(e).slice(0, 150) }), { status: 502, headers: { ...cors, "Content-Type": "application/json" } });
        }
      }

      const peer = String((body && body.to) || "").trim();
      if (!/^[A-Za-z0-9_-]{6,64}$/.test(peer) || peer === me) {
        return new Response(JSON.stringify({ error: "طرف غير صالح" }), {
          status: 400, headers: { ...cors, "Content-Type": "application/json" },
        });
      }

      // نفس اسم القناة عند الطرفين: call_<uid أصغر>_<uid أكبر>
      const channel = `call_${[me, peer].sort().join("_")}`;
      if (channel.length > 64) {
        return new Response(JSON.stringify({ error: "channel too long" }), {
          status: 400, headers: { ...cors, "Content-Type": "application/json" },
        });
      }

      try {
        const uid = await agoraUid(me);
        const expiresIn = 21600; // 6 ساعات: أطول من أي مكالمة، وأقل من حد Agora (24 ساعة)
        const token = await buildRtcToken(env.AGORA_APP_ID, env.AGORA_APP_CERTIFICATE, channel, uid, expiresIn);
        return new Response(JSON.stringify({ appId: env.AGORA_APP_ID, channel, uid, token, expiresIn }), {
          headers: { ...cors, "Content-Type": "application/json" },
        });
      } catch (e) {
        return new Response(JSON.stringify({ error: String(e).slice(0, 150) }), {
          status: 502, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
    }

    // Groq بيرجّع WAV متدفق وفيه حجم 0xFFFFFFFF في هيدر RIFF وفي chunk البيانات،
    // وأندرويد (MediaPlayer) مش بيعرف يشغّل الملف كده ويفضل ساكت من غير أي خطأ.
    // هنا بنكتب الحجم الحقيقي في المكانين.
    function fixWavSizes(input) {
      try {
        const src = new Uint8Array(input);
        if (src.length < 44) return src;
        if (!(src[0] === 0x52 && src[1] === 0x49 && src[2] === 0x46 && src[3] === 0x46)) return src;
        const out = new Uint8Array(src);
        const dv = new DataView(out.buffer);
        dv.setUint32(4, out.length - 8, true);
        let i = 12;
        while (i + 8 <= out.length) {
          const id = String.fromCharCode(out[i], out[i + 1], out[i + 2], out[i + 3]);
          const sz = dv.getUint32(i + 4, true);
          if (id === "data") {
            dv.setUint32(i + 4, out.length - (i + 8), true);
            break;
          }
          if (sz > out.length) break;
          i += 8 + sz + (sz & 1);
        }
        return out;
      } catch (e) {
        return new Uint8Array(input);
      }
    }

    // ------------------------------------------------------------------ تشكيل النص قبل النطق
    // Groq بينطق العربي صح لما الحروف تكون متشكّلة. بنشكّل النص بالـ LLM، وبنرفض أي ناتج
    // بيغيّر حروف النص الأصلي أو تشكيله ناقص، وبنسيب النص زي ما هو في الحالتين دول.
    const HARAKAT = /[\u064B-\u0652\u0670]/g;
    function bareLetters(t) {
      return String(t || "")
        .replace(/[\u064B-\u0652\u0670\u0640]/g, "")
        .replace(/[^\u0621-\u064A]/g, "");
    }
    // بناخد الحركات من ناتج الموديل للكلمات اللي حروفها زي ما هي بالظبط،
    // وأي كلمة اتغيّرت بنسيبها زي الأصل (مفيش كلمة بتتبدّل أبدًا).
    function applyMarks(original, out) {
      const ow = String(original).split(/\s+/).filter(Boolean);
      const nw = String(out).split(/\s+/).filter(Boolean);
      if (!ow.length || ow.length !== nw.length) return null;
      const res = [];
      let changed = 0;
      for (let i = 0; i < ow.length; i++) {
        if (bareLetters(ow[i]) === bareLetters(nw[i])) res.push(nw[i]);
        else { res.push(ow[i]); changed++; }
      }
      return { text: res.join(" "), changed };
    }
    function coverage(t) {
      const letters = (String(t).match(/[\u0621-\u064A]/g) || []).length;
      const marks = (String(t).match(HARAKAT) || []).length;
      return letters ? marks / letters : 0;
    }
    function fullyVocalized(original, out) {
      if (!out) return false;
      if (bareLetters(original) !== bareLetters(out)) return false;
      const letters = (out.match(/[\u0621-\u064A]/g) || []).length;
      const marks = (out.match(HARAKAT) || []).length;
      return letters > 0 && marks / letters >= 0.6;
    }
    async function diacritize(env, text, attempts) {
      const models = ["openai/gpt-oss-120b", "qwen/qwen3.8-27b"];
      for (const model of models) {
        let r;
        try {
          r = await fetch("https://api.groq.com/openai/v1/chat/completions", {
            method: "POST",
            headers: { "Authorization": `Bearer ${env.GROQ_API_KEY}`, "Content-Type": "application/json" },
            body: JSON.stringify({
              model,
              temperature: 0,
              max_tokens: 2048,
              reasoning_effort: "low",
              messages: [
                {
                  role: "system",
                  content: "أنت تشكّل نصًا عربيًا. ضع الحركات (فتحة، ضمة، كسرة، سكون، شدّة، تنوين) على كل حرف حسب النطق الصحيح بالفصحى. ممنوع تغيير أي كلمة أو حرف، وممنوع حذف أو إضافة كلمات، وممنوع أي شرح أو علامات إضافية. أعد النص المشكّل فقط.",
                },
                { role: "user", content: text },
              ],
            }),
          });
        } catch (e) {
          continue;
        }
        if (!r.ok) {
          let d = "";
          try { d = (await r.text()).slice(0, 120); } catch (e) { d = ""; }
          if (attempts) attempts.push({ model, status: r.status, detail: d });
          continue;
        }
        let j;
        try { j = await r.json(); } catch (e) { continue; }
        const raw = ((j.choices && j.choices[0] && j.choices[0].message && j.choices[0].message.content) || "");
        // بعض الموديلات بتحط تفكيرها في النص، بنشيله
        const out = raw.replace(/<think[\s\S]*?<\/think>/g, "").replace(/```[\s\S]*?```/g, "").trim();
        // بنركّب الحركات على كلمات النص الأصلي نفسها
        const merged = applyMarks(text, out);
        if (merged && coverage(merged.text) >= 0.5) {
          if (attempts) attempts.push({ model, status: 200, ok: true, changed: merged.changed, coverage: Number(coverage(merged.text).toFixed(2)) });
          return merged.text;
        }
        if (attempts) attempts.push({ model, status: 200, ok: false, changed: merged ? merged.changed : -1, coverage: Number(coverage(out).toFixed(2)), sample: out.slice(0, 80) });
        console.log("diacritize rejected", JSON.stringify({ model, len: out.length }));
      }
      return text;
    }

    // ------------------------------------------------------------------ تجميع مقاطع الصوت
    function parseWav(buf) {
      const b = new Uint8Array(buf);
      const dv = new DataView(b.buffer, b.byteOffset, b.byteLength);
      let i = 12, fmt = null, data = null;
      while (i + 8 <= b.length) {
        const id = String.fromCharCode(b[i], b[i + 1], b[i + 2], b[i + 3]);
        const sz = dv.getUint32(i + 4, true);
        const start = i + 8;
        const size = (sz === 0xFFFFFFFF || start + sz > b.length) ? b.length - start : sz;
        if (id === "fmt ") fmt = b.slice(i, start + size);
        if (id === "data") { data = b.slice(start, start + size); break; }
        if (sz === 0xFFFFFFFF) break;
        i = start + size + (size & 1);
      }
      return { fmt, data };
    }
    function buildWav(fmt, pcms) {
      let total = 0;
      for (const p of pcms) total += p.length;
      const out = new Uint8Array(12 + fmt.length + 8 + total);
      const dv = new DataView(out.buffer);
      out.set([0x52, 0x49, 0x46, 0x46], 0);
      dv.setUint32(4, out.length - 8, true);
      out.set([0x57, 0x41, 0x56, 0x45], 8);
      out.set(fmt, 12);
      const dOff = 12 + fmt.length;
      out.set([0x64, 0x61, 0x74, 0x61], dOff);
      dv.setUint32(dOff + 4, total, true);
      let o = dOff + 8;
      for (const p of pcms) { out.set(p, o); o += p.length; }
      return out;
    }
    function splitForTts(text, max) {
      const words = String(text).split(/\s+/).filter(Boolean);
      const out = [];
      let buf = "";
      for (const w of words) {
        if (buf && (buf.length + 1 + w.length) > max) { out.push(buf); buf = w; }
        else buf = buf ? buf + " " + w : w;
      }
      if (buf) out.push(buf);
      return out.length ? out : [String(text).slice(0, max)];
    }

    // قراءة ردود المساعد بصوت: POST /ai/tts  {text, voice?}
    // بيرجع WAV خام. المفتاح السري لـ Groq بيفضل هنا، والتطبيق مش شايفه.
    if (url.pathname === "/ai/tts" && request.method === "POST") {
      const u = await requireUser(request, env, cors);
      if (u.res) return u.res;
      if (!env.GROQ_API_KEY) {
        return new Response(JSON.stringify({ error: "tts not configured" }), {
          status: 503, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      // حد بسيط لكل مستخدم عشان محدش يستهلك الحد اليومي كله
      if (tooMany(u.uid, "tts", 60, 60000)) {
        // ده حد الدقيقة بتاعنا، مش حد Groq اليومي — التطبيق بيقول للمستخدم ينتظر دقيقة
        return new Response(JSON.stringify({ error: "rate_minute" }), {
          status: 429, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      let tb;
      try {
        tb = await request.json();
      } catch {
        return new Response(JSON.stringify({ error: "bad request" }), {
          status: 400, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      const text = String((tb && tb.text) || "").trim().slice(0, 200);
      // أسماء الأصوات عند Groq بحروف صغيرة: Abdullah بترجع 400 invalid_voice
      const VOICES = ["abdullah", "fahad", "sultan", "lulwa", "noura", "aisha"];
      let voice = String((tb && tb.voice) || "abdullah").toLowerCase().trim().slice(0, 30);
      if (!VOICES.includes(voice)) voice = "abdullah";
      if (!text) {
        return new Response(JSON.stringify({ error: "text required" }), {
          status: 400, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      // 1) تشكيل كامل للنص (لو فشل أو الناتج مش مضمون، بنقرا النص زي ما هو)
      const vocal = await diacritize(env, text).catch(() => text);
      // 2) التشكيل بيطوّل النص، وحد Groq 200 حرف، فبنقسّم بعد التشكيل
      const parts = splitForTts(vocal, 195);
      const pcms = [];
      let fmt = null;
      for (const part of parts) {
        let gr;
        try {
          gr = await fetch("https://api.groq.com/openai/v1/audio/speech", {
            method: "POST",
            headers: { "Authorization": `Bearer ${env.GROQ_API_KEY}`, "Content-Type": "application/json" },
            body: JSON.stringify({
              model: "canopylabs/orpheus-arabic-saudi",
              input: part,
              voice,
              response_format: "wav",
            }),
          });
        } catch (e) {
          return new Response(JSON.stringify({ error: "groq unreachable" }), {
            status: 502, headers: { ...cors, "Content-Type": "application/json" },
          });
        }
        if (!gr.ok) {
          let detail = "";
          try { detail = (await gr.text()).slice(0, 300); } catch (e) { detail = ""; }
          const limited = gr.status === 429;
          console.log("tts groq failed", JSON.stringify({ status: gr.status, detail: detail.slice(0, 200) }));
          return new Response(JSON.stringify({ error: limited ? "limit_daily" : "groq " + gr.status, detail }), {
            status: limited ? 429 : 502, headers: { ...cors, "Content-Type": "application/json" },
          });
        }
        const parsed = parseWav(await gr.arrayBuffer());
        if (parsed.fmt && !fmt) fmt = parsed.fmt;
        if (parsed.data) pcms.push(parsed.data);
      }
      if (!fmt || !pcms.length) {
        return new Response(JSON.stringify({ error: "no audio" }), {
          status: 502, headers: { ...cors, "Content-Type": "application/json" },
        });
      }
      // 3) ملف واحد سليم بالحجم الصح في الهيدر
      return new Response(buildWav(fmt, pcms), {
        headers: { ...cors, "Content-Type": "audio/wav", "Cache-Control": "no-store" },
      });
    }

    // جلب ملف: GET /file/xxxx
    if (url.pathname.startsWith("/file/") && request.method === "GET") {
      const key = decodeURIComponent(url.pathname.replace("/file/", ""));
      // صور "مرة واحدة" لازم تسجيل دخول دايمًا. باقي الملفات: لو الطلب جاي بتوكن بنتحقق منه،
      // ولو REQUIRE_FILE_AUTH=1 بقى إجباري لكل الملفات (بنشغّله بعد ما التطبيقات القديمة تتحدّث).
      const isOnce = /_once_[^\/]*$/.test(key);
      const isSync = /_sync_[^\/]*$/.test(key);
      let viewer = null;
      if (isOnce || isSync || env.REQUIRE_FILE_AUTH === "1" || request.headers.get("Authorization")) {
        const u = await requireUser(request, env, cors);
        if (u.res) return u.res;
        viewer = u.uid;
      }
      const object = await env.MEDIA_BUCKET.get(key);
      if (!object) return new Response("Not found", { status: 404, headers: cors });
      if (isSync) {
        // نسخة تاريخ الويب: صاحبها بس يقراها، وبتتمسح أول ما تتقرا
        if ((object.customMetadata || {}).up !== viewer) return new Response("Not found", { status: 404, headers: cors });
        ctx.waitUntil(env.MEDIA_BUCKET.delete(key));
      }
      if (isOnce && (object.customMetadata || {}).up !== viewer) ctx.waitUntil(env.MEDIA_BUCKET.delete(key));

      const headers = new Headers(cors);
      object.writeHttpMetadata(headers);
      headers.set("etag", object.httpEtag);
      headers.set("Cache-Control", (isOnce || isSync) ? "no-store" : viewer ? "private, max-age=3600" : "public, max-age=31536000");
      // أمان: أي ملف مش صورة/فيديو/صوت/PDF يتحمّل تحميل بس (مايتفتحش كصفحة على دومين الـ Worker)
      headers.set("X-Content-Type-Options", "nosniff");
      headers.set("Content-Security-Policy", "sandbox; default-src 'none'");
      const ct = String(headers.get("Content-Type") || "").toLowerCase();
      const safeType = /^(image\/(png|jpe?g|gif|webp|heic|heif|avif)|video\/|audio\/|application\/pdf)/.test(ct);
      if (!safeType) {
        headers.set("Content-Type", "application/octet-stream");
        headers.set("Content-Disposition", "attachment");
      }
      return new Response(object.body, { headers });
    }

    return new Response("Not found", { status: 404, headers: cors });
  },
};


// رسالة خطأ ودودة: مفيش نصوص تقنية ولا أسماء سيرفرات
function friendlyError(e) {
  const code = String((e && e.code) || ""), msg = String((e && e.message) || "");
  if (code === "auth/network-request-failed" || code === "unavailable" || /network|resolve host|failed to fetch|offline|timeout|unavailable/i.test(msg) || (typeof navigator !== "undefined" && navigator.onLine === false))
    return "مفيش اتصال بالإنترنت، اتأكد من النت وحاول تاني";
  if (code === "auth/too-many-requests") return "محاولات كتير، استنى شوية وجرب تاني";
  if (code === "permission-denied") return "مش مسموح لك بالعملية دي";
  if (/[\u0600-\u06FF]/.test(msg) && msg.length < 160) return msg;
  return "حصل خطأ، حاول تاني";
}
// Chatapp للويب — نسخة اليوم الأول: دخول + تحقق بخطوتين + محادثات خاصة نصية لايف
import { initializeApp } from "https://www.gstatic.com/firebasejs/10.12.2/firebase-app.js";
import {
  getAuth, signInWithEmailAndPassword, signOut,
  onAuthStateChanged, setPersistence, browserLocalPersistence
} from "https://www.gstatic.com/firebasejs/10.12.2/firebase-auth.js";
import {
  getFirestore, doc, getDoc, setDoc, addDoc, updateDoc, deleteField, writeBatch, deleteDoc, collection, getDocs,
  query, orderBy, limitToLast, onSnapshot, serverTimestamp, where
} from "https://www.gstatic.com/firebasejs/10.12.2/firebase-firestore.js";

// نفس مشروع الموبايل (chatapp-dc50b). المفتاح ده مفتاح ويب عام بتصميم Firebase مش سر.
const firebaseConfig = {
  apiKey: "AIzaSyDFpltAsPE9gHAgOON6bJ9sbehcT0g0IGU",
  authDomain: "chatapp-dc50b.firebaseapp.com",
  projectId: "chatapp-dc50b",
  storageBucket: "chatapp-dc50b.firebasestorage.app",
  messagingSenderId: "656947307239",
  appId: "1:656947307239:android:3fa009a7a19c4f372a7842"
};

const app = initializeApp(firebaseConfig);
const auth = getAuth(app);
const db = getFirestore(app);

const $ = (id) => document.getElementById(id);
const views = { login: $("loginView"), gate: $("gateView"), app: $("appView"), loading: $("loading") };
function show(name) {
  for (const k of Object.keys(views)) views[k].classList.toggle("hidden", k !== name);
}

// ---------- أدوات ----------
function b64ToBuf(b64) {
  const bin = atob(b64);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  return bytes.buffer;
}
function bufToB64(buf) {
  const bytes = new Uint8Array(buf);
  let bin = "";
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin);
}
async function rsaEncryptForMailbox(pubB64, plain) {
  const key = await crypto.subtle.importKey(
    "spki", b64ToBuf(pubB64), { name: "RSA-OAEP", hash: "SHA-256" }, false, ["encrypt"]);
  const ct = await crypto.subtle.encrypt({ name: "RSA-OAEP" }, key, new TextEncoder().encode(plain));
  return bufToB64(ct);
}
const chatIdFor = (a, b) => (a < b ? `${a}_${b}` : `${b}_${a}`);
const esc = (s) => s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));

// ---------- بوابة التحقق بخطوتين (نفس منطق الموبايل) ----------
const GATE_TTL_MS = 10 * 60 * 1000;
const GATE_MAX_TRIES = 5;
let gate = { code: "", expires: 0, tries: 0, uid: null, reason: "" };

const isTrusted = (uid) => localStorage.getItem("trusted_" + uid) === "1";
const setTrusted = (uid) => localStorage.setItem("trusted_" + uid, "1");

async function reasonForCode(uid) {
  const d = (await getDoc(doc(db, "users", uid))).data() || {};
  if (d.pendingVerify === true) return "تفعيل الحساب";
  if (d.codeLogin !== true) return "تفعيل حماية الدخول";
  if (!isTrusted(uid)) return "دخول من جهاز جديد";
  return null;
}
async function hasMailPin(uid) {
  const d = (await getDoc(doc(db, "users", uid))).data() || {};
  return typeof d.mailPub === "string" && d.mailPub.length > 0;
}
async function issueCode(uid, reason) {
  const n = Math.floor(Math.random() * 1000000);
  gate.code = String(n).padStart(6, "0");
  gate.expires = Date.now() + GATE_TTL_MS;
  gate.tries = 0;
  const fields = { purpose: reason, from: "Chatapp Web", at: Date.now(), used: false };
  const d = (await getDoc(doc(db, "users", uid))).data() || {};
  if (d.mailPub) {
    try {
      fields.ct = await rsaEncryptForMailbox(d.mailPub, gate.code);
      await addDoc(collection(db, "mail", uid, "inbox"), fields);
      return;
    } catch (e) { /* نكمل بالكود العادي لو التشفير فشل */ }
  }
  fields.code = gate.code;
  await addDoc(collection(db, "mail", uid, "inbox"), fields);
}
function checkCode(input) {
  if (!gate.code) return "اطلب كود جديد";
  if (Date.now() > gate.expires) { gate.code = ""; return "الكود خلص (١٠ دقايق)، اطلب كود جديد"; }
  if (gate.tries >= GATE_MAX_TRIES) { gate.code = ""; return "محاولات كتير، اطلب كود جديد"; }
  if (input.trim() !== gate.code) { gate.tries++; return "الكود غلط"; }
  gate.code = "";
  setTrusted(gate.uid);
  return null;
}
async function runGate(uid) {
  gate.uid = uid;
  show("gate");
  $("mailPinSetup").classList.add("hidden");
  $("codeEntry").classList.add("hidden");
  $("gateError").textContent = "";
  try {
    const reason = await reasonForCode(uid);
    if (!reason) { enterApp(); return; }
    gate.reason = reason;
    if (!(await hasMailPin(uid))) {
      $("gateText").textContent = "مطلوب إعداد Creatix Mail";
      $("mailPinSetup").classList.remove("hidden");
      return;
    }
    await issueCode(uid, reason);
    $("gateText").textContent =
      (reason === "تفعيل الحساب" ? "لازم نتأكد من حسابك. " :
       reason === "تفعيل حماية الدخول" ? "الحماية بخطوتين إجبارية لكل الحسابات. " :
       "الجهاز ده جديد على حسابك. ") +
      "بعتنا كود من ٦ أرقام لتطبيق Creatix Mail على موبايلك: افتحه (أول مرة وافق على الجهاز من جهازك القديم أو اكتب كلمات الاسترجاع)، وهتلاقي الكود في الوارد (صالح ١٠ دقايق).";
    $("codeEntry").classList.remove("hidden");
    $("codeInput").focus();
  } catch (e) {
    $("gateText").textContent = "معرفتش أتحقق من الحماية. اتأكد من النت وجرب تاني.";
    $("gateError").textContent = friendlyError(e);
    $("codeEntry").classList.remove("hidden");
  }
}
$("codeBtn").onclick = async () => {
  const err = checkCode($("codeInput").value);
  if (err) { $("gateError").textContent = err; return; }
  $("codeBtn").disabled = true;
  try {
    // نجاح الكود = الحماية اتفعلت رسمي
    await setDoc(doc(db, "users", gate.uid), { codeLogin: true, pendingVerify: false }, { merge: true });
  } catch (e) { /* مش مانع */ }
  $("codeBtn").disabled = false;
  enterApp();
};
$("resendBtn").onclick = () => runGate(gate.uid);
$("pinDoneBtn").onclick = () => runGate(gate.uid);
$("gateLogout").onclick = () => signOut(auth);
$("codeInput").addEventListener("keydown", (e) => { if (e.key === "Enter") $("codeBtn").click(); });

// ---------- الدخول ----------
$("loginBtn").onclick = async () => {
  $("loginError").textContent = "";
  const email = $("email").value.trim();
  const pass = $("password").value;
  if (!email || !pass) { $("loginError").textContent = "اكتب الإيميل والباسورد"; return; }
  $("loginBtn").disabled = true;
  try {
    await setPersistence(auth, browserLocalPersistence);
    await signInWithEmailAndPassword(auth, email, pass);
  } catch (e) {
    $("loginError").textContent =
      e.code === "auth/invalid-credential" || e.code === "auth/wrong-password" || e.code === "auth/user-not-found"
        ? "الإيميل أو الباسورد غلط"
        : friendlyError(e);
  } finally { $("loginBtn").disabled = false; }
};
$("password").addEventListener("keydown", (e) => { if (e.key === "Enter") $("loginBtn").click(); });

onAuthStateChanged(auth, (user) => {
  if (!user) { show("login"); return; }
  runGate(user.uid);
});

// ---------- التطبيق ----------
const WORKER = "https://chatapp-upload-api.amrezo134.workers.dev";
const GLOBAL_ID = "global_group";
const EMOJIS = ["👍", "❤️", "😂", "😮", "😢", "🙏"];
let me = null, myName = "", unsubscribeChat = null, current = null, allConvs = [], replyTo = null, lastRender = [];

// ---- كاش الرسايل على المتصفح ده (IndexedDB): السيرفر بيمسح الرسايل الخاصة بعد ما تتسلّم للموبايل،
// فالنسخة هنا هي اللي بتخلّي الشات ظاهر. بتتمسح لما تعمل خروج.
const idbP = new Promise((res) => {
  try {
    const r = indexedDB.open("chatapp-web", 2);
    r.onupgradeneeded = () => { if (!r.result.objectStoreNames.contains("msgs")) { const st = r.result.createObjectStore("msgs", { keyPath: "k" }); st.createIndex("conv", "conv"); } if (!r.result.objectStoreNames.contains("kv")) r.result.createObjectStore("kv", { keyPath: "k" }); };
    r.onsuccess = () => res(r.result);
    r.onerror = () => res(null);
  } catch (e) { res(null); }
});
async function cachePut(conv, msgs) {
  const d = await idbP; if (!d) return;
  const tx = d.transaction("msgs", "readwrite"); const st = tx.objectStore("msgs");
  for (const m of msgs) st.put({ k: conv + "|" + m.id, conv, m });
  await new Promise((r) => { tx.oncomplete = r; tx.onerror = r; });
}
async function cacheGet(conv) {
  const d = await idbP; if (!d) return [];
  return new Promise((res) => {
    const q = d.transaction("msgs").objectStore("msgs").index("conv").getAll(conv);
    q.onsuccess = () => res(q.result.map((x) => x.m)); q.onerror = () => res([]);
  });
}
async function cacheClear() {
  const d = await idbP; if (!d) return;
  const tx = d.transaction(["msgs", "kv"], "readwrite"); tx.objectStore("msgs").clear(); tx.objectStore("kv").clear();
  await new Promise((r) => { tx.oncomplete = r; tx.onerror = r; });
  e2e = null; aesCache.clear(); gkeys.clear(); gLatest.clear(); mediaCache.clear();
  blobCache.forEach((p) => p.then((u) => { if (String(u).startsWith('blob:')) URL.revokeObjectURL(u); }).catch(() => {})); blobCache.clear();
}

function toast(msg) {
  const t = $("toast"); t.textContent = msg; t.classList.remove("hidden");
  clearTimeout(toast.h); toast.h = setTimeout(() => t.classList.add("hidden"), 3500);
}

$("logoutBtn").onclick = async () => { if (unsubscribeChat) unsubscribeChat(); await cacheClear(); signOut(auth); };

const convPath = (c) =>
  c.type === "private" ? ["chats", chatIdFor(me.uid, c.id), "messages"]
  : c.type === "global" ? ["groups", GLOBAL_ID, "messages"]
  : ["custom_groups", c.id, "messages"];
const convKey = (c) => me.uid + ":" + c.type + ":" + c.id;

// ---- الجهاز المربوط: زي واتساب ويب، الويب بيتسجل كجهاز على الحساب ----
// السجل في users/{uid}.webDevices.<deviceId> = { at, ua, chats: { <chatId>: آخر وقت وصل } }
// والتليفون بيمسح نسخة السيرفر بس لما كل جهاز مربوط يوصل للرسالة (وإلا بتفضل لحد 30 يوم).
function deviceId() {
  let d = localStorage.getItem("capp_dev");
  if (!d) {
    d = Array.from(crypto.getRandomValues(new Uint8Array(8))).map((x) => x.toString(16).padStart(2, "0")).join("");
    localStorage.setItem("capp_dev", d);
  }
  return d;
}
const ackCache = {};
async function registerDevice() {
  if (!me || localStorage.getItem("capp_unlinked") === "1") return;
  try {
    await setDoc(doc(db, "users", me.uid), {
      webDevices: { [deviceId()]: { at: Date.now(), ua: (navigator.userAgent || "").slice(0, 80) } },
    }, { merge: true });
  } catch (e) { /* مش مانع */ }
}
async function ackDevice(chatId, ts) {
  if (!me || !chatId || !ts || localStorage.getItem("capp_unlinked") === "1") return;
  if ((ackCache[chatId] || 0) >= ts) return;
  ackCache[chatId] = ts;
  try {
    await setDoc(doc(db, "users", me.uid), {
      webDevices: { [deviceId()]: { chats: { [chatId]: ts }, at: Date.now() } },
    }, { merge: true });
  } catch (e) { /* مش مانع */ }
}

async function enterApp() {
  me = auth.currentUser;
  show("app");
  try { const d = (await getDoc(doc(db, "users", me.uid))).data() || {}; myName = d.displayName || d.username || "مستخدم"; } catch (e) { myName = "مستخدم"; }
  await loadConversations();
}

async function loadConversations() {
  const list = $("friendsList");
  list.innerHTML = "<p class='muted' style='padding:16px'>بتحميل...</p>";
  const convs = [{ type: "global", id: GLOBAL_ID, name: "🌍 الجروب العام", photo: "", online: false }];
  try {
    const gs = await getDocs(query(collection(db, "custom_groups"), where("memberIds", "array-contains", me.uid)));
    gs.forEach((d) => { const g = d.data(); convs.push({ type: "custom", id: d.id, name: "👥 " + (g.name || "جروب"), photo: g.photoUrl || "", online: false }); });
  } catch (e) { /* الجروبات مش مانعة باقي القايمة */ }
  try {
    const friendsSnap = await getDocs(collection(db, "users", me.uid, "friends"));
    const users = await Promise.all(friendsSnap.docs.map(async (f) => {
      try {
        const d = (await getDoc(doc(db, "users", f.id))).data() || {};
        return { type: "private", id: f.id, name: d.displayName || d.username || "مستخدم", photo: d.photoUrl || "", online: d.online === true };
      } catch (e) { return { type: "private", id: f.id, name: "مستخدم", photo: "", online: false }; }
    }));
    users.sort((a, b) => a.name.localeCompare(b.name, "ar"));
    convs.push(...users);
  } catch (e) { toast(friendlyError(e)); }
  allConvs = convs;
  renderConvs();
  watchUnread();
}

function renderConvs() {
  const list = $("friendsList");
  const q = $("searchInput").value.trim().toLowerCase();
  list.innerHTML = "";
  for (const c of allConvs) {
    if (q && !c.name.toLowerCase().includes(q)) continue;
    const el = document.createElement("div");
    el.className = "friend" + (current && current.type === c.type && current.id === c.id ? " active" : "");
    el.innerHTML =
      `<div class="avatar">${c.photo ? `<img data-src="${esc(c.photo)}" alt="">` : esc(c.name.replace(/^\S+\s/, "").charAt(0) || "?")}</div>` +
      `<div style="flex:1"><div class="name">${esc(c.name)}</div><div class="muted small">${c.online ? "🟢 متصل" : ""}</div></div>` +
      (unread[c.type + ":" + c.id] ? `<span class="badge">${unread[c.type + ":" + c.id]}</span>` : "");
    const av = el.querySelector("img[data-src]"); if (av) lazySrc(av, av.dataset.src);
    el.onclick = () => openChat(c);
    list.appendChild(el);
  }
  if (!list.children.length) list.innerHTML = "<p class='muted' style='padding:16px'>مفيش نتايج</p>";
}
$("searchInput").addEventListener("input", renderConvs);

const isEncrypted = (m) => !m._dec && !m._blob && ((m.text || "").startsWith("enc1:") || (m.text || "").startsWith("encg") || m.fileName === "enc.bin" || /#e1\||#eg\d/.test(m.fileUrl || ""));
// ---- الوسائط: بتتحمّل بطلب موثّق (توكن الدخول) وبتتعرض من blob: جوه الصفحة، فمفيش رابط السيرفر ولا اسم الملف بيظهر ----
const blobCache = new Map();
const blobMime = new Map();
function sniffMime(u8, fallback) {
  const h = (i) => u8[i];
  const str = (a, b) => String.fromCharCode(...u8.slice(a, b));
  if (h(0) === 0x89 && str(1, 4) === "PNG") return "image/png";
  if (h(0) === 0xFF && h(1) === 0xD8) return "image/jpeg";
  if (str(0, 3) === "GIF") return "image/gif";
  if (str(0, 4) === "RIFF" && str(8, 12) === "WEBP") return "image/webp";
  if (str(4, 8) === "ftyp") { const b = str(8, 12); return /^(heic|heix|mif1)/.test(b) ? "image/heic" : /^(M4A|m4a)/.test(b) ? "audio/mp4" : "video/mp4"; }
  if (h(0) === 0x1A && h(1) === 0x45 && h(2) === 0xDF && h(3) === 0xA3) return "video/webm";
  if (str(0, 4) === "OggS") return "audio/ogg";
  if (str(0, 3) === "ID3" || (h(0) === 0xFF && (h(1) & 0xE0) === 0xE0)) return "audio/mpeg";
  if (str(0, 4) === "RIFF" && str(8, 12) === "WAVE") return "audio/wav";
  if (str(0, 4) === "%PDF") return "application/pdf";
  return fallback || "application/octet-stream";
}
function blobFor(url) {
  if (!url.startsWith(WORKER + "/file/")) return Promise.resolve(url);
  if (blobCache.has(url)) return blobCache.get(url);
  const p = (async () => {
    const token = await auth.currentUser.getIdToken();
    const r = await fetch(url, { headers: { "Authorization": "Bearer " + token } });
    if (!r.ok) throw new Error("file " + r.status);
    const buf = await r.arrayBuffer();
    const mime = sniffMime(new Uint8Array(buf.slice(0, 16)), (r.headers.get("Content-Type") || "").split(";")[0]);
    const u = URL.createObjectURL(new Blob([buf], { type: mime }));
    blobMime.set(u, mime);
    return u;
  })();
  blobCache.set(url, p); p.catch(() => blobCache.delete(url));
  return p;
}
function lazySrc(el, url, failText) {
  blobFor(url).then((b) => { el.src = b; }).catch(() => { if (failText) el.alt = failText; el.classList.add("broken"); });
}
const extOf = (m) => { const e = ((m.fileName || "").split(".").pop() || "").toLowerCase().replace(/[^a-z0-9]/g, ""); return e && e.length <= 5 ? e : "bin"; };
async function saveGeneric(m, url) {
  try {
    const b = await blobFor(url); const a = document.createElement("a");
    a.href = b; a.download = "Chatapp-" + Date.now() + "." + extOf(m); document.body.appendChild(a); a.click(); a.remove();
  } catch (e) { toast(friendlyError(e)); }
}
function openViewer(m, url) {
  const ov = document.createElement("div"); ov.className = "viewer";
  const img = document.createElement("img"); img.alt = "";
  const bar = document.createElement("div"); bar.className = "viewer-bar";
  const dl = document.createElement("button"); dl.className = "link"; dl.textContent = "⬇ حفظ"; dl.onclick = () => saveGeneric(m, url);
  const cl = document.createElement("button"); cl.className = "link"; cl.textContent = "✕ إغلاق";
  const close = () => { ov.remove(); document.removeEventListener("keydown", onKey); };
  const onKey = (e) => { if (e.key === "Escape") close(); };
  cl.onclick = close; ov.onclick = (e) => { if (e.target === ov) close(); }; document.addEventListener("keydown", onKey);
  bar.append(dl, cl); ov.append(bar, img); document.body.appendChild(ov);
  img.oncontextmenu = (e) => e.preventDefault();
  blobFor(url).then((b) => { img.src = b; }).catch(() => { img.replaceWith(Object.assign(document.createElement("div"), { className: "muted", textContent: "الصورة مش متاحة (ممكن تكون اتمسحت)" })); });
}
const isOnceMsg = (m) => m.fileType === "image" && /^once_/.test(m.fileName || "");
const onceSeen = (m) => localStorage.getItem("once_" + m.id) === "1";
function mediaNode(m) {
  const url = m.fileUrl;
  if (!url || !/^(https:|blob:)/.test(url)) return null;
  if (isOnceMsg(m)) {
    const d = document.createElement("button"); d.className = "link";
    if (m.senderId === me.uid) { d.textContent = "📷 صورة مرة واحدة (اتبعتت)"; d.disabled = true; return d; }
    const refresh = () => { d.textContent = onceSeen(m) ? "📷 اتفتحت (مرة واحدة)" : "📷 صورة مرة واحدة، اضغط للفتح"; d.disabled = onceSeen(m); };
    refresh();
    d.onclick = () => { if (onceSeen(m)) return; localStorage.setItem("once_" + m.id, "1"); refresh(); openViewer(m, url); };
    return d;
  }
  if (m.fileType === "sticker") {
    const box = document.createElement("span"); box.className = "stickerbox";
    blobFor(url).then((u) => {
      const isV = (blobMime.get(u) || "").startsWith("video/");
      const el = document.createElement(isV ? "video" : "img"); el.className = "sticker";
      if (isV) { el.loop = true; el.muted = true; el.autoplay = true; el.playsInline = true; } else el.alt = "ملصق";
      el.src = u; box.appendChild(el); if (isV) el.play().catch(() => {});
    }).catch(() => { box.textContent = "ملصق"; });
    return box;
  }
  if (m.fileType === "image") {
    const i = document.createElement("img"); i.className = "media"; i.alt = "صورة"; i.style.cursor = "zoom-in"; lazySrc(i, url, "صورة");
    i.onclick = (e) => { e.stopPropagation(); openViewer(m, url); }; return i;
  }
  if (m.fileType === "video") {
    const b = document.createElement("button"); b.className = "link"; b.textContent = "▶ فيديو، اضغط للتشغيل";
    b.onclick = (e) => { e.stopPropagation(); const v = document.createElement("video"); v.controls = true; v.className = "media"; b.replaceWith(v); lazySrc(v, url); v.oncontextmenu = null; };
    return b;
  }
  if (m.fileType === "audio") { const a = document.createElement("audio"); a.controls = true; lazySrc(a, url); return a; }
  const b = document.createElement("button"); b.className = "link"; b.textContent = "📄 ملف (اضغط للحفظ)";
  b.onclick = (e) => { e.stopPropagation(); saveGeneric(m, url); }; return b;
}

function renderMessage(m) {
  const mine = m.senderId === me.uid;
  const sticker = m.fileType === "sticker" && !m.deleted && !isEncrypted(m) && m.fileUrl;
  const div = document.createElement("div");
  div.className = "msg " + (mine ? "mine" : "theirs") + (sticker ? " stickermsg" : "");
  div.dataset.id = m.id;
  if (m.deleted) { div.classList.add("locked"); div.textContent = "🚫 تم حذف الرسالة"; return div; }
  if (current && current.type !== "private" && !mine && m.senderName) { const n = document.createElement("div"); n.className = "sender"; n.textContent = m.senderName; div.appendChild(n); }
  if (m.replyToId || m.replyToText) {
    const r = document.createElement("div"); r.className = "quote";
    r.textContent = (m.replyToSenderName ? m.replyToSenderName + ": " : "") + ((m.replyToText || "").startsWith("sticker") ? "ملصق" : (m.replyToText || "رسالة"));
    div.appendChild(r);
  }
  if (m.fileUrl && m.fileName === "enc.bin" || isEncrypted(m) && !m.fileUrl) {
    const t = document.createElement("div"); t.className = "locked"; t.textContent = m._pending ? "🔒 بيتفك التشفير..." : e2e ? "🔒 رسالة مشفرة بمفتاح تاني، مش قادر أفكها" : "🔒 رسالة مشفرة، افتح التشفير من 👥 > التشفير"; div.appendChild(t);
  } else {
    const node = m.fileUrl ? mediaNode(m) : null;
    if (node) div.appendChild(node);
    if (m.text) { const t = document.createElement("div"); t.textContent = m.text; div.appendChild(t); }
    if (m.pollQuestion) {
      const card = document.createElement("div"); card.className = "card";
      const q = document.createElement("b"); q.textContent = "📊 " + m.pollQuestion; card.appendChild(q);
      const votes = m.pollVotes || {}; const total = Object.keys(votes).length;
      (m.pollOptions || []).forEach((o, i) => {
        const n = Object.values(votes).filter((v) => v === i).length;
        const row = document.createElement("div"); row.className = "pollopt";
        const bar = document.createElement("div"); bar.className = "pollbar"; bar.style.width = (total ? Math.round(n * 100 / total) : 0) + "%";
        const lab = document.createElement("span"); lab.textContent = o + (total ? "  (" + n + ")" : "");
        row.append(bar, lab); card.appendChild(row);
      });
      const note = document.createElement("div"); note.className = "muted small"; note.textContent = "التصويت مش متاح لسه (مش موجود في الموبايل كمان)"; card.appendChild(note);
      div.appendChild(card);
    }
    if (m.contactName) {
      const card = document.createElement("div"); card.className = "card";
      const n = document.createElement("b"); n.textContent = "👤 " + m.contactName; card.appendChild(n);
      if (m.contactPhone) {
        const a = document.createElement("a"); a.textContent = m.contactPhone; a.href = "tel:" + String(m.contactPhone).replace(/[^0-9+]/g, ""); a.style.display = "block"; card.appendChild(a);
        const cp = document.createElement("button"); cp.className = "link"; cp.textContent = "نسخ الرقم";
        cp.onclick = (e) => { e.stopPropagation(); navigator.clipboard && navigator.clipboard.writeText(m.contactPhone).then(() => toast("اتنسخ")); }; card.appendChild(cp);
      }
      div.appendChild(card);
    }
    if (m.eventTitle) {
      const card = document.createElement("div"); card.className = "card";
      const n = document.createElement("b"); n.textContent = "📅 " + m.eventTitle; card.appendChild(n);
      if (m.eventTimestamp) { const d = document.createElement("div"); d.className = "muted small"; d.textContent = new Date(m.eventTimestamp).toLocaleString("ar-EG", { dateStyle: "full", timeStyle: "short" }); card.appendChild(d); }
      div.appendChild(card);
    }
  }
  const meta = document.createElement("span"); meta.className = "time";
  const t = new Date(m.timestamp || Date.now());
  meta.textContent = (m.edited ? "(معدلة) " : "") + t.toLocaleTimeString("ar-EG", { hour: "2-digit", minute: "2-digit" }) + (mine && current && current.type === "private" ? (m.seen ? " ✓✓" : " ✓") : "");
  div.appendChild(meta);
  const rx = m.reactions && Object.values(m.reactions);
  if (rx && rx.length) { const r = document.createElement("div"); r.className = "reacts"; r.textContent = rx.join(" "); div.appendChild(r); }
  div.onclick = (e) => { if (e.target.closest("a,video,audio,button")) return; toggleActions(div, m, mine); };
  return div;
}

function toggleActions(div, m, mine) {
  const old = div.querySelector(".actions");
  document.querySelectorAll(".actions").forEach((a) => a.remove());
  if (old) return;
  const bar = document.createElement("div"); bar.className = "actions";
  const add = (label, fn) => { const b = document.createElement("button"); b.textContent = label; b.onclick = (e) => { e.stopPropagation(); bar.remove(); fn(); }; bar.appendChild(b); };
  add("↩ رد", () => setReply(m));
  for (const em of EMOJIS) add(em, () => react(m, em));
  if (m.reactions && m.reactions[me.uid]) add("شيل التفاعل", () => react(m, null));
  if (mine && m.text && !m.fileUrl) add("✏ تعديل", () => editMessage(m));
  if (mine) add("🗑 حذف", () => deleteMessage(m));
  div.appendChild(bar);
}
const msgRef = (m) => doc(db, ...convPath(current), m.id);
async function react(m, emoji) {
  try { await updateDoc(msgRef(m), { ["reactions." + me.uid]: emoji === null ? deleteField() : emoji }); } catch (e) { toast(friendlyError(e)); }
}
async function editMessage(m) {
  const nt = prompt("عدّل الرسالة", m.text);
  if (nt === null || !nt.trim() || nt === m.text) return;
  try {
    let txt = nt.trim();
    if (m._dec) { const ctx = await encCtx(current); if (!ctx) { toast("مش قادر أشفّر التعديل"); return; } txt = await ctx.encText(txt); }
    await updateDoc(msgRef(m), { text: txt, edited: true });
  } catch (e) { toast(friendlyError(e)); }
}
async function deleteMessage(m) {
  if (!confirm("تمسح الرسالة عند الطرفين؟")) return;
  try { await updateDoc(msgRef(m), { text: "", deleted: true, fileUrl: "", fileName: "", fileType: "" }); } catch (e) { toast(friendlyError(e)); }
}
function setReply(m) {
  replyTo = m;
  $("replyBar").classList.remove("hidden");
  $("replyText").textContent = "رد على: " + (m.text || (m.fileType ? (m.fileType === "sticker" ? "ملصق" : "مرفق") : "رسالة")).slice(0, 80);
  $("msgInput").focus();
}
$("replyCancel").onclick = () => { replyTo = null; $("replyBar").classList.add("hidden"); };

async function paint(conv) {
  const cached = await cacheGet(convKey(conv));
  cached.sort((a, b) => (a.timestamp || 0) - (b.timestamp || 0));
  for (let i = 0; i < cached.length; i++) cached[i] = await decryptMsg(cached[i], conv);
  if (current !== conv) return;
  lastRender = cached;
  const box = $("messages");
  const atBottom = box.scrollHeight - box.scrollTop - box.clientHeight < 80;
  box.innerHTML = "";
  for (const m of cached) box.appendChild(renderMessage(m));
  if (atBottom) box.scrollTop = box.scrollHeight;
}

function openChat(conv) {
  current = conv; replyTo = null; $("replyBar").classList.add("hidden");
  renderConvs();
  $("appView").classList.add("chat-open");
  $("emptyState").classList.add("hidden");
  $("chatView").classList.remove("hidden");
  $("chatHeader").textContent = conv.name;
  $("messages").innerHTML = "";
  if (unsubscribeChat) unsubscribeChat();
  const key = convKey(conv);
  const q = query(collection(db, ...convPath(conv)), orderBy("timestamp", "asc"), limitToLast(150));
  let first = true;
  unsubscribeChat = onSnapshot(q, async (snap) => {
    const msgs = []; snap.forEach((d) => msgs.push({ id: d.id, ...d.data() }));
    await cachePut(key, msgs);
    // بلّغ الموبايل إن الجهاز ده وصل لكل الرسايل دي، عشان يقدر يمسح نسخة السيرفر
    if (conv.type === "private") await ackDevice(chatIdFor(me.uid, conv.id), msgs.reduce((a, m) => Math.max(a, m.timestamp || 0), 0));
    if (current !== conv) return;
    markRead(conv, snap);
    if (!first && document.hidden && "Notification" in window && Notification.permission === "granted") {
      snap.docChanges().forEach((c) => { if (c.type === "added" && c.doc.data().senderId !== me.uid) new Notification(conv.name, { body: "رسالة جديدة" }); });
    }
    first = false;
    await paint(conv);
  }, (e) => { toast(friendlyError(e)); paint(conv); });
  paint(conv);
  if ("Notification" in window && Notification.permission === "default") Notification.requestPermission();
}
$("backBtn").onclick = () => { $("appView").classList.remove("chat-open"); };

function baseMessage(extra) {
  const ref = doc(collection(db, ...convPath(current)));
  const msg = {
    id: ref.id, senderId: me.uid, receiverId: current.type === "private" ? current.id : "",
    senderName: myName, text: "", timestamp: Date.now(), seen: false,
    fileUrl: "", fileName: "", fileType: "", durationMs: 0, contactName: "", contactPhone: "",
    pollQuestion: "", pollOptions: [], pollVotes: {}, eventTitle: "", eventTimestamp: 0,
    replyToId: replyTo ? replyTo.id : "", replyToText: replyTo ? (replyTo.text || (replyTo.fileType === "sticker" ? "ملصق" : replyTo.fileType ? "مرفق" : "")) : "",
    replyToSenderName: replyTo ? (replyTo.senderName || (replyTo.senderId === me.uid ? "أنا" : current.name)) : "",
    edited: false, deleted: false, forwarded: false, reactions: {}, serverTimestamp: serverTimestamp(), ...extra
  };
  if (current.type === "private") msg.expireAt = new Date(Date.now() + 30 * 86400000);
  return { ref, msg };
}

async function sendMessage(extra, preview) {
  if (!current) return;
  const ctx = extra.fileType === "sticker" ? null : await encCtx(current);
  const { ref, msg } = baseMessage(extra);
  if (ctx) {
    if (msg.text && !msg.fileUrl && !msg.pollQuestion && !msg.contactName && !msg.eventTitle) { msg.text = await ctx.encText(msg.text); preview = "🔒 رسالة مشفرة"; }
    if (msg.replyToText) msg.replyToText = "🔒";
  }
  const parentRef = doc(db, ...convPath(current).slice(0, 2));
  if (current.type === "private") {
    await setDoc(parentRef, { participants: [me.uid, current.id], lastMessage: preview, lastTimestamp: msg.timestamp }, { merge: true });
  } else {
    try { await setDoc(parentRef, { lastMessage: preview, lastTimestamp: msg.timestamp }, { merge: true }); } catch (e) { /* مش مانع */ }
  }
  await setDoc(ref, msg);
  replyTo = null; $("replyBar").classList.add("hidden");
}

async function sendCurrentMessage() {
  const input = $("msgInput");
  const text = input.value.trim();
  if (!text || !current) return;
  input.value = "";
  try { await sendMessage({ text }, text); } catch (e) { input.value = text; toast(friendlyError(e)); }
}
$("sendBtn").onclick = sendCurrentMessage;
$("msgInput").addEventListener("keydown", (e) => { if (e.key === "Enter") sendCurrentMessage(); });

$("attachBtn").onclick = () => $("fileInput").click();
$("fileInput").onchange = async () => {
  const f = $("fileInput").files[0]; $("fileInput").value = "";
  if (!f || !current) return;
  if (f.size > 20 * 1024 * 1024) { toast("حجم الملف أكبر من 20 ميجا"); return; }
  const type = f.type.startsWith("image/") ? "image" : f.type.startsWith("video/") ? "video" : f.type.startsWith("audio/") ? "audio" : "document";
  $("attachBtn").disabled = true; toast("بيترفع...");
  try {
    const token = await auth.currentUser.getIdToken();
    const ctx = await encCtx(current);
    const body = ctx ? await ctx.encBytes(new Uint8Array(await f.arrayBuffer())) : f;
    if (ctx && body.length > 20 * 1024 * 1024) throw new Error("حجم الملف أكبر من 20 ميجا");
    const r = await fetch(WORKER + "/upload", {
      method: "POST",
      headers: { "Authorization": "Bearer " + token, "X-File-Name": ctx ? "enc.bin" : f.name, "X-File-Type": ctx ? "application/octet-stream" : (f.type || "application/octet-stream"), "X-Expire": "1" },
      body
    });
    if (!r.ok) throw new Error(r.status === 413 ? "حجم الملف أكبر من 20 ميجا" : "فشل الرفع");
    const { url: rawUrl } = await r.json();
    const url = ctx ? rawUrl + ctx.tag : rawUrl;
    await sendMessage({ fileUrl: url, fileName: f.name, fileType: type }, { image: "صورة", video: "فيديو", audio: "مقطع صوتي", document: "مستند" }[type]);
    toast("اتبعت");
  } catch (e) { toast(friendlyError(e)); }
  $("attachBtn").disabled = false;
};


// ---------- أصحاب، طلبات، حالات، بروفايل ----------
const panel = $("panel");
let reqUnsub = null;
function openPanel(tab) { panel.classList.remove("hidden"); showTab(tab || "reqs"); }
$("panelBtn").onclick = () => openPanel("reqs");
$("panelClose").onclick = () => panel.classList.add("hidden");
document.querySelectorAll(".tab").forEach((b) => { b.onclick = () => showTab(b.dataset.tab); });
function showTab(t) {
  document.querySelectorAll(".tab").forEach((b) => b.classList.toggle("active", b.dataset.tab === t));
  document.querySelectorAll(".tabbody").forEach((x) => x.classList.toggle("hidden", x.id !== "tab-" + t));
  if (t === "status") loadStatuses();
  if (t === "me") loadProfile();
}

function watchRequests() {
  if (reqUnsub) reqUnsub();
  const q = query(collection(db, "requests"), where("to", "==", me.uid), where("status", "==", "pending"));
  reqUnsub = onSnapshot(q, (snap) => {
    const n = snap.size;
    $("reqBadge").textContent = n; $("reqBadge").classList.toggle("hidden", n === 0);
    const box = $("tab-reqs"); box.innerHTML = "";
    if (!n) { box.innerHTML = "<p class='muted'>مفيش طلبات صداقة جديدة</p>"; return; }
    snap.forEach((d) => {
      const r = d.data();
      const row = document.createElement("div"); row.className = "item";
      const name = document.createElement("span"); name.textContent = (r.fromName || "مستخدم") + (r.fromUsername ? " (@" + r.fromUsername + ")" : "");
      const ok = document.createElement("button"); ok.className = "primary"; ok.textContent = "قبول";
      const no = document.createElement("button"); no.className = "link"; no.textContent = "رفض";
      ok.onclick = async () => {
        try {
          const b = writeBatch(db);
          b.update(doc(db, "requests", d.id), { status: "accepted" });
          b.set(doc(db, "users", me.uid, "friends", r.from), { since: Date.now() });
          b.set(doc(db, "users", r.from, "friends", me.uid), { since: Date.now() });
          await b.commit(); toast("اتقبل"); loadConversations();
        } catch (e) { toast(friendlyError(e)); }
      };
      no.onclick = async () => {
        try { await updateDoc(doc(db, "requests", d.id), { status: "declined", declinedAt: Date.now() }); } catch (e) { toast(friendlyError(e)); }
      };
      const act = document.createElement("span"); act.append(ok, no);
      row.append(name, act); box.appendChild(row);
    });
  }, () => {});
}

$("addLookup").onclick = async () => {
  const out = $("addResult"); out.innerHTML = "";
  const name = $("addName").value.trim().replace(/^@/, "").toLowerCase();
  if (!/^[a-z0-9_.]{3,20}$/.test(name)) { out.textContent = "اليوزرنيم حروف إنجليزي صغيرة وأرقام (٣ لـ ٢٠)"; return; }
  try {
    const d = await getDoc(doc(db, "usernames", name));
    if (!d.exists()) { out.textContent = "مفيش حد بالاسم ده"; return; }
    const u = d.data();
    if (u.uid === me.uid) { out.textContent = "ده حسابك أنت"; return; }
    const row = document.createElement("div"); row.className = "item";
    const nm = document.createElement("span"); nm.textContent = (u.displayName || name) + " (@" + name + ")";
    const b = document.createElement("button"); b.className = "primary"; b.textContent = "ابعت طلب صداقة";
    b.onclick = async () => {
      b.disabled = true;
      try {
        const id = me.uid + "_" + u.uid;
        const old = await getDoc(doc(db, "requests", id));
        if (old.exists()) {
          const st = old.data().status;
          if (st === "pending") { toast("الطلب اتبعت قبل كده"); return; }
          if (st === "accepted") { toast("انتوا أصحاب بالفعل"); return; }
          if (st === "declined" && Date.now() - (old.data().declinedAt || 0) < 7 * 86400000) { toast("الطلب اترفض قريب، جرب بعد أيام"); return; }
        }
        const my = (await getDoc(doc(db, "users", me.uid))).data() || {};
        await setDoc(doc(db, "requests", id), { from: me.uid, to: u.uid, status: "pending", fromName: myName, fromUsername: my.username || "", fromPhoto: my.photoUrl || "", createdAt: Date.now() });
        toast("اتبعت الطلب");
      } catch (e) { toast("ما قدرناش نبعت الطلب (ممكن الشخص ده حاظرك)"); }
      b.disabled = false;
    };
    row.append(nm, b); out.appendChild(row);
  } catch (e) { out.textContent = friendlyError(e); }
};

async function loadStatuses() {
  const box = $("statusList"); box.innerHTML = "<p class='muted'>بتحميل...</p>";
  const since = Date.now() - 86400000;
  const people = [{ uid: me.uid, name: "أنا" }, ...allConvs.filter((c) => c.type === "private").map((c) => ({ uid: c.id, name: c.name }))];
  const items = [];
  await Promise.all(people.map(async (p) => {
    try {
      const s = await getDocs(collection(db, "users", p.uid, "statuses"));
      s.forEach((d) => { const x = d.data(); if ((x.at || 0) > since) items.push({ ...x, who: p.name, id: d.id, uid: p.uid }); });
    } catch (e) { /* مفيش صلاحية */ }
  }));
  items.sort((a, b) => b.at - a.at);
  box.innerHTML = "";
  if (!items.length) { box.innerHTML = "<p class='muted'>مفيش حالات في آخر ٢٤ ساعة</p>"; return; }
  for (const x of items) {
    const row = document.createElement("div"); row.className = "item";
    const body = document.createElement("div");
    const t = document.createElement("div"); t.innerHTML = "<b></b> <span class='muted small'></span>";
    t.querySelector("b").textContent = x.who; t.querySelector("span").textContent = new Date(x.at).toLocaleTimeString("ar-EG", { hour: "2-digit", minute: "2-digit" });
    body.appendChild(t);
    if (x.text) { const p = document.createElement("div"); p.textContent = x.text; if (!x.imageUrl && typeof x.bg === "number") { p.style.cssText = "background:#" + ((x.bg & 0xFFFFFF) >>> 0).toString(16).padStart(6, "0") + ";color:#fff;padding:12px;border-radius:10px;margin-top:4px"; } body.appendChild(p); }
    if (x.imageUrl && /^https:\/\//.test(x.imageUrl)) { const i = document.createElement("img"); i.className = "media"; i.style.maxWidth = "100%"; lazySrc(i, x.imageUrl); body.appendChild(i); }
    row.appendChild(body);
    if (x.uid === me.uid) {
      const del = document.createElement("button"); del.className = "link"; del.textContent = "مسح";
      del.onclick = async () => { try { await deleteDoc(doc(db, "users", me.uid, "statuses", x.id)); loadStatuses(); } catch (e) { toast(friendlyError(e)); } };
      row.appendChild(del);
    }
    box.appendChild(row);
  }
}
$("statusPost").onclick = async () => {
  const text = $("statusText").value.trim(); if (!text) return;
  try {
    await addDoc(collection(db, "users", me.uid, "statuses"), { name: myName, text, imageUrl: "", bg: Number($("statusBg").value), at: Date.now() });
    $("statusText").value = ""; loadStatuses();
  } catch (e) { toast(friendlyError(e)); }
};

let myDoc = {};
async function loadProfile() {
  myDoc = (await getDoc(doc(db, "users", me.uid))).data() || {};
  $("meName").value = myDoc.displayName || ""; $("meBio").value = myDoc.bio || "";
  $("meInfo").textContent = (me.email || "") + (myDoc.username ? "  ·  @" + myDoc.username : "");
  const av = $("meAvatar"); av.innerHTML = "";
  if (myDoc.photoUrl) { const i = document.createElement("img"); lazySrc(i, myDoc.photoUrl); av.appendChild(i); } else av.textContent = (myDoc.displayName || "?").charAt(0);
}
$("meSave").onclick = async () => {
  const name = $("meName").value.trim(); if (!name) { toast("اكتب اسم"); return; }
  try {
    await updateDoc(doc(db, "users", me.uid), { displayName: name, bio: $("meBio").value.trim() });
    if (myDoc.username) { try { await updateDoc(doc(db, "usernames", myDoc.username), { displayName: name }); } catch (e) { /* مش مانع */ } }
    myName = name; toast("اتحفظ");
  } catch (e) { toast(friendlyError(e)); }
};
$("mePhotoBtn").onclick = () => $("mePhoto").click();
$("mePhoto").onchange = async () => {
  const f = $("mePhoto").files[0]; $("mePhoto").value = ""; if (!f) return;
  if (f.size > 5 * 1024 * 1024) { toast("الصورة أكبر من 5 ميجا"); return; }
  toast("بيترفع...");
  try {
    const token = await auth.currentUser.getIdToken();
    const r = await fetch(WORKER + "/upload", { method: "POST", headers: { "Authorization": "Bearer " + token, "X-File-Name": f.name, "X-File-Type": f.type || "image/jpeg" }, body: f });
    if (!r.ok) throw new Error("upload");
    const { url } = await r.json();
    await updateDoc(doc(db, "users", me.uid), { photoUrl: url });
    if (myDoc.username) { try { await updateDoc(doc(db, "usernames", myDoc.username), { photoUrl: url }); } catch (e) { /* مش مانع */ } }
    toast("اتغيّرت الصورة"); loadProfile();
  } catch (e) { toast(friendlyError(e)); }
};

// إلغاء صداقة / حظر من هيدر الشات
function updateHeaderButtons() {
  const p = current && current.type === "private";
  $("unfriendBtn").classList.toggle("hidden", !p); $("blockBtn").classList.toggle("hidden", !p);
}
$("unfriendBtn").onclick = async () => {
  if (!current || !confirm("تلغي الصداقة؟")) return;
  try {
    const b = writeBatch(db);
    b.delete(doc(db, "users", me.uid, "friends", current.id)); b.delete(doc(db, "users", current.id, "friends", me.uid));
    await b.commit(); toast("اتلغت الصداقة"); closeChat(); loadConversations();
  } catch (e) { toast(friendlyError(e)); }
};
$("blockBtn").onclick = async () => {
  if (!current || !confirm("تحظر " + current.name + "؟")) return;
  try {
    const b = writeBatch(db);
    b.set(doc(db, "users", me.uid, "blocked", current.id), { at: Date.now(), name: current.name.slice(0, 60) });
    b.delete(doc(db, "users", me.uid, "friends", current.id)); b.delete(doc(db, "users", current.id, "friends", me.uid));
    await b.commit(); toast("اتحظر"); closeChat(); loadConversations();
  } catch (e) { toast(friendlyError(e)); }
};
function closeChat() {
  if (unsubscribeChat) unsubscribeChat(); current = null;
  $("chatView").classList.add("hidden"); $("emptyState").classList.remove("hidden"); $("appView").classList.remove("chat-open");
}
const _openChat = openChat;
openChat = function (c) { _openChat(c); updateHeaderButtons(); };
const _enterApp = enterApp;
enterApp = async function () { await _enterApp(); watchRequests(); };


// ================= التشفير (E2EE) على الويب: نفس صيغة الموبايل =================
// المفتاح الخاص عمره ما بيتخزن على السيرفر غير في "النسخة الاحتياطية" المقفولة بكلمة سر النسخة (من الموبايل).
let e2e = null; // { priv: CryptoKey, pub: base64 }
const aesCache = new Map(), gkeys = new Map(), gLatest = new Map(), mediaCache = new Map();
const b64d = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));
const b64e = (u) => { let s = ""; for (let i = 0; i < u.length; i += 8192) s += String.fromCharCode.apply(null, u.subarray(i, i + 8192)); return btoa(s); };
const EC = { name: "ECDH", namedCurve: "P-256" };

async function kvPut(k, v) {
  const d = await idbP; if (!d) return;
  try { const tx = d.transaction("kv", "readwrite"); tx.objectStore("kv").put({ k, ...v }); await new Promise((r) => { tx.oncomplete = r; tx.onerror = r; }); } catch (e) { /* بيفضل في الذاكرة بس */ }
}
async function kvGet(k) {
  const d = await idbP; if (!d) return null;
  return new Promise((res) => { try { const q = d.transaction("kv").objectStore("kv").get(k); q.onsuccess = () => res(q.result || null); q.onerror = () => res(null); } catch (e) { res(null); } });
}
async function loadE2e() {
  try { const r = await kvGet("e2e:" + me.uid); if (r && r.priv && r.pub) e2e = { priv: r.priv, pub: r.pub }; } catch (e) { /* مفيش */ }
}
async function aesFor(otherPub) {
  if (aesCache.has(otherPub)) return aesCache.get(otherPub);
  const pk = await crypto.subtle.importKey("spki", b64d(otherPub), EC, false, []);
  const bits = await crypto.subtle.deriveBits({ name: "ECDH", public: pk }, e2e.priv, 256);
  const h = await crypto.subtle.digest("SHA-256", bits);
  const k = await crypto.subtle.importKey("raw", h, "AES-GCM", false, ["encrypt", "decrypt"]);
  aesCache.set(otherPub, k); return k;
}
async function gcmEnc(key, bytes) {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv }, key, bytes));
  const out = new Uint8Array(12 + ct.length); out.set(iv); out.set(ct, 12); return out;
}
async function gcmDec(key, raw) { return new Uint8Array(await crypto.subtle.decrypt({ name: "AES-GCM", iv: raw.slice(0, 12) }, key, raw.slice(12))); }

// أندرويد بيبعت توقيع ECDSA بصيغة DER، وWebCrypto بيستخدم الصيغة الخام (r||s)
function derToRaw(der) {
  try {
    if (der[0] !== 0x30) return null;
    let i = 1;
    if (der[i] & 0x80) { const n = der[i] & 0x7f; i += 1 + n; } else { i += 1; }
    const out = new Uint8Array(64);
    for (let part = 0; part < 2; part++) {
      if (der[i] !== 0x02) return null;
      const len = der[i + 1];
      i += 2;
      let val = der.slice(i, i + len);
      i += len;
      while (val.length > 32 && val[0] === 0) val = val.slice(1);
      if (val.length > 32) return null;
      out.set(val, part * 32 + (32 - val.length));
    }
    return out;
  } catch (e) { return null; }
}

async function verifyGroupSig(gid, v, body, pub, sigB64) {
  try {
    const key = await crypto.subtle.importKey("spki", b64d(pub), { name: "ECDSA", namedCurve: "P-256" }, false, ["verify"]);
    const raw = derToRaw(b64d(sigB64));
    if (!raw) return false;
    const data = new TextEncoder().encode("rasl-g1|" + gid + "|" + v + "|" + body);
    return await crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, key, raw, data);
  } catch (e) { return false; }
}

async function unlockE2e(password) {
  const d = await getDoc(doc(db, "users", me.uid, "keys", "backup"));
  if (!d.exists()) return "مفيش نسخة احتياطية للمفتاح. اعملها من الموبايل الأول (الإعدادات > التشفير > نسخة احتياطية)";
  const x = d.data(); const enc = new TextEncoder();
  for (const iterations of [600000, 120000]) {
    try {
      const base = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, ["deriveKey"]);
      const k = await crypto.subtle.deriveKey({ name: "PBKDF2", salt: b64d(x.salt), iterations, hash: "SHA-256" }, base, { name: "AES-GCM", length: 256 }, false, ["decrypt"]);
      const privB64 = new TextDecoder().decode(await gcmDecRaw(k, b64d(x.iv), b64d(x.ct)));
      const priv = await crypto.subtle.importKey("pkcs8", b64d(privB64), EC, false, ["deriveBits"]);
      e2e = { priv, pub: x.pub }; aesCache.clear(); gkeys.clear(); gLatest.clear(); mediaCache.clear();
      await kvPut("e2e:" + me.uid, { priv, pub: x.pub });
      return null;
    } catch (e) { /* بنجرب التكرارات التانية (نسخة قديمة أو جديدة) */ }
  }
  return "كلمة سر النسخة الاحتياطية غلط";
}
async function gcmDecRaw(key, iv, ct) { return new Uint8Array(await crypto.subtle.decrypt({ name: "AES-GCM", iv }, key, ct)); }

async function fetchGroupKeys(gid) {
  if (!e2e) return;
  try {
    const snap = await getDocs(query(collection(db, "custom_groups", gid, "keys"), where("uid", "==", me.uid)));
    for (const d of snap.docs) {
      const v = d.data().v, w = d.data().wrapped; if (!v || !w || gkeys.has(gid + ":" + v)) continue;
      try {
        const i = w.indexOf(":");
        const raw = await gcmDec(await aesFor(w.slice(0, i)), b64d(w.slice(i + 1)));
        gkeys.set(gid + ":" + v, await crypto.subtle.importKey("raw", raw, "AES-GCM", false, ["encrypt", "decrypt"]));
        gLatest.set(gid, Math.max(v, gLatest.get(gid) || 0));
      } catch (e) { /* مفتاح مش بتاعي */ }
    }
  } catch (e) { /* مفيش صلاحية */ }
}
/** رسالة جروب: الشكل الجديد encg2<نسخة>:<uid>:<مفتاح>:<نص>:<توقيع>، أو القديم encg<نسخة>:<نص> */
async function decryptGroupText(gid, t) {
  if (t.startsWith("encg2")) {
    const parts = t.slice(5).split(":");
    if (parts.length !== 5) return null;
    const v = parseInt(parts[0], 10), pub = parts[2], body = parts[3], sig = parts[4];
    if (!v) return null;
    if (!(await verifyGroupSig(gid, v, body, pub, sig))) return null;
    if (!gkeys.has(gid + ":" + v)) await fetchGroupKeys(gid);
    const k = gkeys.get(gid + ":" + v);
    if (!k) return null;
    return new TextDecoder().decode(await gcmDec(k, b64d(body)));
  }
  const i = t.indexOf(":"); const v = parseInt(t.slice(4, i), 10);
  if (!gkeys.has(gid + ":" + v)) await fetchGroupKeys(gid);
  const k = gkeys.get(gid + ":" + v);
  if (!k) return null;
  return new TextDecoder().decode(await gcmDec(k, b64d(t.slice(i + 1))));
}

const peerPubCache = new Map();
async function peerPub(uid) {
  if (peerPubCache.has(uid)) return peerPubCache.get(uid);
  try { const d = await getDoc(doc(db, "users", uid, "keys", "pub")); const p = d.exists() ? d.data().pub || null : null; if (p) peerPubCache.set(uid, p); return p; } catch (e) { return null; }
}

// سياق التشفير للمحادثة الحالية، أو null لو مش هيتشفّر (بيتبعت عادي زي الموبايل)
async function encCtx(conv) {
  if (!e2e || !conv) return null;
  try {
    if (conv.type === "private") {
      const other = await peerPub(conv.id); if (!other) return null;
      const key = await aesFor(other);
      return {
        tag: "#e1|" + e2e.pub + "|" + other,
        encText: async (t) => "enc1:" + e2e.pub + ":" + other + ":" + b64e(await gcmEnc(key, new TextEncoder().encode(t))),
        encBytes: (u) => gcmEnc(key, u)
      };
    }
    if (conv.type === "custom") {
      await fetchGroupKeys(conv.id);
      const v = gLatest.get(conv.id); const key = v && gkeys.get(conv.id + ":" + v); if (!key) return null;
      return {
        tag: "#eg" + v,
        encText: async (t) => "encg" + v + ":" + b64e(await gcmEnc(key, new TextEncoder().encode(t))),
        encBytes: (u) => gcmEnc(key, u)
      };
    }
  } catch (e) { /* بلاش تشفير بدل ما يبوظ الإرسال */ }
  return null;
}

const MIME = { jpg: "image/jpeg", jpeg: "image/jpeg", png: "image/png", gif: "image/gif", webp: "image/webp", mp4: "video/mp4", webm: "video/webm", mov: "video/quicktime", m4a: "audio/mp4", mp3: "audio/mpeg", ogg: "audio/ogg", wav: "audio/wav", pdf: "application/pdf" };
async function mediaKey(tag, conv) {
  if (tag.startsWith("e1|")) { const p = tag.slice(3).split("|"); const other = p[0] === e2e.pub ? p[1] : p[1] === e2e.pub ? p[0] : null; return other ? aesFor(other) : null; }
  if (tag.startsWith("eg")) { await fetchGroupKeys(conv.id); return gkeys.get(conv.id + ":" + parseInt(tag.slice(2), 10)) || null; }
  return null;
}
async function decryptMsg(m, conv) {
  const out = { ...m }; const t = m.text || "";
  if (!e2e) return out;
  try {
    if (conv.type === "private" && t.startsWith("enc1:")) {
      const p = t.slice(5).split(":");
      if (p.length === 3) {
        const other = p[0] === e2e.pub ? p[1] : p[1] === e2e.pub ? p[0] : null;
        if (other) { out.text = new TextDecoder().decode(await gcmDec(await aesFor(other), b64d(p[2]))); out._dec = true; }
      }
    } else if (conv.type === "custom" && t.startsWith("encg")) {
      const text = await decryptGroupText(conv.id, t);
      if (text !== null) { out.text = text; out._dec = true; }
    }
  } catch (e) { /* بيفضل مقفول */ }
  const url = m.fileUrl || "";
  const at = url.indexOf("#e");
  if (at > 0 && /#e1\||#eg\d/.test(url)) {
    const have = mediaCache.get(url);
    if (typeof have === "string" && have) { out.fileUrl = have; out._blob = true; }
    else if (have === undefined) {
      mediaCache.set(url, null); out._pending = true;
      (async () => {
        try {
          const key = await mediaKey(url.slice(at + 1), conv); if (!key) { mediaCache.set(url, ""); return; }
          const r = await fetch(url.slice(0, at), { headers: { "Authorization": "Bearer " + await auth.currentUser.getIdToken() } }); if (!r.ok) { mediaCache.set(url, ""); return; }
          const plain = await gcmDec(key, new Uint8Array(await r.arrayBuffer()));
          const ext = (m.fileName || "").split(".").pop().toLowerCase();
          const mime = MIME[ext] || { image: "image/jpeg", video: "video/mp4", audio: "audio/mp4" }[m.fileType] || "application/octet-stream";
          mediaCache.set(url, URL.createObjectURL(new Blob([plain], { type: mime })));
        } catch (e) { mediaCache.set(url, ""); }
        if (current === conv) paint(conv);
      })();
    } else if (have === null) out._pending = true;
  }
  return out;
}

// ---- تبويب التشفير + شارة القفل ----
async function refreshEncBadge() {
  if (!current) return;
  const conv = current; const ctx = await encCtx(conv);
  if (current === conv) $("chatHeader").textContent = conv.name + (ctx ? " 🔒" : "");
}
function renderEncTab() {
  const box = $("tab-enc"); if (!box) return;
  box.innerHTML = "";
  const st = document.createElement("p"); st.textContent = e2e ? "🔒 التشفير مفتوح على المتصفح ده" : "التشفير مقفول على المتصفح ده"; box.appendChild(st);
  const info = document.createElement("p"); info.className = "muted small";
  info.textContent = "المفتاح السري بتاع التشفير موجود على موبايلك بس، وإيميل التحقق مش بيدّيه للويب. عشان الويب يفتح الشات المشفر، حط كلمة سر النسخة الاحتياطية للمفتاح (اللي عملتها من الموبايل: الإعدادات > التشفير > نسخة احتياطية). المفتاح بيتخزن على المتصفح ده بس وبيتمسح لما تعمل خروج.";
  box.appendChild(info);
  if (!e2e) {
    const inp = document.createElement("input"); inp.type = "password"; inp.placeholder = "كلمة سر النسخة الاحتياطية"; inp.autocomplete = "off";
    const b = document.createElement("button"); b.className = "primary"; b.textContent = "افتح التشفير";
    const err = document.createElement("div"); err.className = "error";
    b.onclick = async () => {
      b.disabled = true; err.textContent = "";
      const e = await unlockE2e(inp.value); b.disabled = false;
      if (e) { err.textContent = e; return; }
      inp.value = ""; toast("اتفتح التشفير"); renderEncTab(); if (current) { paint(current); refreshEncBadge(); }
    };
    box.append(inp, b, err);
  } else {
    const b = document.createElement("button"); b.className = "link"; b.textContent = "اقفل التشفير على المتصفح ده";
    b.onclick = async () => {
      e2e = null; aesCache.clear(); gkeys.clear(); gLatest.clear(); mediaCache.clear();
      const d = await idbP; if (d) { const tx = d.transaction("kv", "readwrite"); tx.objectStore("kv").delete("e2e:" + me.uid); }
      renderEncTab(); if (current) { paint(current); refreshEncBadge(); }
    };
    box.appendChild(b);
    const n = document.createElement("p"); n.className = "muted small"; n.textContent = "الرسايل النصية والمرفقات في الشات الخاص والجروبات اللي ليها مفتاح بتتشفر وبتتفك هنا. لو الطرف التاني مفعّلش التشفير أو الجروب ملوش مفتاح، الرسالة بتتبعت عادي (زي الموبايل) والقفل 🔒 جنب الاسم بيبان بس لما الشات مشفر.";
    box.appendChild(n);
  }
  renderHistorySync(box);
  renderDevices(box);
}

/** 💻 المتصفحات المربوطة على الحساب + إزالة الربط */
async function renderDevices(box) {
  const hr = document.createElement("hr"); hr.style.cssText = "border:0;border-top:1px solid var(--border);margin:14px 0"; box.appendChild(hr);
  const t = document.createElement("b"); t.textContent = "💻 المتصفحات المربوطة"; box.appendChild(t);
  const p = document.createElement("p"); p.className = "muted small";
  p.textContent = "كل متصفح مربوط بياخد رسايلك ويأكد استلامه، وبعدها نسخة السيرفر بتتمسح. لو شلت الربط المتصفح ده مش هيوصله جديد (وبيتوقف عن تأكيد الاستلام فورًا).";
  box.appendChild(p);
  const list = document.createElement("div"); box.appendChild(list);
  const unlinked = localStorage.getItem("capp_unlinked") === "1";
  if (unlinked) {
    const n = document.createElement("p"); n.className = "muted small";
    n.textContent = "المتصفح ده مش مربوط دلوقتي.";
    const rb = document.createElement("button"); rb.className = "primary"; rb.textContent = "ربط المتصفح ده من جديد";
    rb.onclick = async () => { localStorage.removeItem("capp_unlinked"); await registerDevice(); renderEncTab(); };
    list.append(n, rb);
  }
  const render = (devs) => {
    const wrap = document.createElement("div");
    const ids = Object.keys(devs || {});
    if (!ids.length) {
      const e = document.createElement("p"); e.className = "muted small"; e.textContent = "مفيش متصفحات مربوطة"; wrap.appendChild(e);
    }
    for (const id of ids) {
      const d = devs[id] || {};
      const row = document.createElement("div");
      row.style.cssText = "display:flex;align-items:center;gap:8px;padding:4px 0";
      const label = document.createElement("span"); label.className = "muted small"; label.style.flex = "1";
      const when = d.at ? new Date(d.at).toLocaleString("ar-EG") : "";
      label.textContent = (id === deviceId() ? "ده المتصفح اللي انت عليه" : "متصفح") + (when ? " · " + when : "") + " · " + id.slice(0, 6);
      const b = document.createElement("button"); b.className = "link"; b.textContent = "إزالة";
      b.onclick = async () => {
        if (!confirm("تشيل ربط المتصفح ده؟")) return;
        b.disabled = true;
        try {
          await updateDoc(doc(db, "users", me.uid), { ["webDevices." + id]: deleteField() });
          if (id === deviceId()) localStorage.setItem("capp_unlinked", "1");
          renderEncTab();
        } catch (e) { b.disabled = false; }
      };
      row.append(label, b); wrap.appendChild(row);
    }
    return wrap;
  };
  try {
    const d = (await getDoc(doc(db, "users", me.uid))).data() || {};
    list.appendChild(render(d.webDevices));
  } catch (e) { list.appendChild(render({})); }
}
async function checkCodeOf(pubB64) {
  const h = new Uint8Array(await crypto.subtle.digest("SHA-256", b64d(pubB64)));
  return String((((h[0] & 0x7f) * 16777216) + (h[1] << 16) + (h[2] << 8) + h[3]) % 10000).padStart(4, "0");
}
function renderHistorySync(box) {
  const hr = document.createElement("hr"); hr.style.cssText = "border:0;border-top:1px solid var(--border);margin:14px 0"; box.appendChild(hr);
  const t = document.createElement("b"); t.textContent = "📥 سحب تاريخ المحادثات من الموبايل"; box.appendChild(t);
  const p = document.createElement("p"); p.className = "muted small";
  p.textContent = "المتصفح ده بقى جهاز مربوط على حسابك: الرسايل بتفضل على السيرفر لحد ما كل الأجهزة المربوطة تستلمها (وإلا بتتمسح بعد 30 يوم)، فأول ما تفتح بتلاقي المحادثات لوحدها. النسخة الأولى من التاريخ بتتبعت من الموبايل تلقائي أول مرة تربط، والنسخة المشفرة بتتمسح من السيرفر أول ما الويب ياخدها. محتاج Chatapp 2.65 أو أحدث.";
  box.appendChild(p);
  const b = document.createElement("button"); b.className = "primary"; b.textContent = "ابدأ السحب";
  const msg = document.createElement("div"); msg.className = "muted small";
  b.onclick = async () => {
    b.disabled = true;
    await doHistorySync((t) => { msg.textContent = t; });
    b.disabled = false;
  };
  box.append(b, msg);
}
/** سحب التاريخ المشفّر من الموبايل (بيشتغل من الزرار، وأول ما الويب يتربط وجهازه فاضي) */
async function doHistorySync(setMsg) {
    setMsg("");
    try {
      const kp = await crypto.subtle.generateKey({ name: "ECDH", namedCurve: "P-256" }, true, ["deriveBits"]);
      const pub = bufToB64(await crypto.subtle.exportKey("spki", kp.publicKey));
      const id = Array.from(crypto.getRandomValues(new Uint8Array(8))).map((x) => x.toString(16).padStart(2, "0")).join("");
      await updateDoc(doc(db, "users", me.uid), { webSyncRes: deleteField(), webSyncReq: { id, pub, at: Date.now() } });
      setMsg("افتح Chatapp على الموبايل ووافق. رقم التأكيد: " + await checkCodeOf(pub));
      const until = Date.now() + 10 * 60 * 1000;
      while (Date.now() < until) {
        await new Promise((r) => setTimeout(r, 3000));
        const d = (await getDoc(doc(db, "users", me.uid))).data() || {};
        const r = d.webSyncRes; if (!r || r.id !== id) continue;
        setMsg("بننزّل التاريخ...");
        const token = await auth.currentUser.getIdToken();
        const resp = await fetch(WORKER + "/file/" + r.key, { headers: { "Authorization": "Bearer " + token } });
        if (!resp.ok) throw new Error("file");
        const raw = new Uint8Array(await resp.arrayBuffer());
        const phonePub = await crypto.subtle.importKey("spki", b64ToBuf(r.pub), { name: "ECDH", namedCurve: "P-256" }, false, []);
        const bits = await crypto.subtle.deriveBits({ name: "ECDH", public: phonePub }, kp.privateKey, 256);
        const aes = await crypto.subtle.importKey("raw", await crypto.subtle.digest("SHA-256", bits), "AES-GCM", false, ["decrypt"]);
        const gz = await gcmDec(aes, raw);
        const text = await new Response(new Blob([gz]).stream().pipeThrough(new DecompressionStream("gzip"))).text();
        const arr = JSON.parse(text); const byConv = {};
        for (const m of arr) {
          const other = m.chat.split("_").find((x) => x !== me.uid); if (!other) continue;
          const k = me.uid + ":private:" + other; (byConv[k] = byConv[k] || []).push({ ...m, chat: undefined });
        }
        for (const k of Object.keys(byConv)) await cachePut(k, byConv[k]);
        await updateDoc(doc(db, "users", me.uid), { webSyncRes: deleteField() }).catch(() => {});
        setMsg("تم: " + arr.length + " رسالة اتحفظت على المتصفح ده.");
        if (current) paint(current); return;
      }
      setMsg("الوقت خلص من غير موافقة. جرب تاني."); await updateDoc(doc(db, "users", me.uid), { webSyncReq: deleteField() }).catch(() => {});
    } catch (e) { setMsg(friendlyError(e)); }
}
{
  const _showTab = showTab;
  showTab = function (t) { _showTab(t); if (t === "enc") renderEncTab(); };
  const _oc2 = openChat;
  openChat = function (c) { _oc2(c); refreshEncBadge(); };
  const _ea = enterApp;
  enterApp = async function () {
    me = auth.currentUser; await loadE2e(); await _ea(); startHeartbeat();
    await registerDevice();
    // أول مرة الويب يتربط: التاريخ ييجي لوحده من الموبايل (زي واتساب ويب)، من غير زرار
    try {
      if (!localStorage.getItem("capp_hist_done")) {
        let any = false;
        for (const c of allConvs.filter((x) => x.type === "private")) {
          if ((await cacheGet(convKey(c))).length) { any = true; break; }
        }
        if (!any) { localStorage.setItem("capp_hist_done", "1"); doHistorySync(() => {}).catch(() => {}); }
      }
    } catch (e) { /* مش مانع */ }
  };
}

// ================= علامات "غير مقروء" =================
const unread = {}; let unreadUnsubs = [];
const lrKey = (c) => "lr_" + me.uid + "_" + c.type + ":" + c.id;
function updateTitle() { const n = Object.values(unread).reduce((a, b) => a + b, 0); document.title = (n ? "(" + n + ") " : "") + "Chatapp"; }
let hbTimer = null;
function startHeartbeat() {
  if (hbTimer) clearInterval(hbTimer);
  const beat = () => { if (me) setDoc(doc(db, "users", me.uid), { webSyncUntil: Date.now() + 8 * 60 * 1000 }, { merge: true }).catch(() => {}); };
  beat(); hbTimer = setInterval(beat, 60 * 1000);
  document.addEventListener("visibilitychange", beat);
  window.addEventListener("pagehide", () => { if (me) setDoc(doc(db, "users", me.uid), { webSyncUntil: 0 }, { merge: true }).catch(() => {}); });
}
function watchUnread() {
  unreadUnsubs.forEach((u) => u()); unreadUnsubs = [];
  for (const c of allConvs) {
    const k = c.type + ":" + c.id;
    const upd = (n) => { if (current && current.type === c.type && current.id === c.id) n = 0; if ((unread[k] || 0) !== n) { unread[k] = n; renderConvs(); updateTitle(); } };
    try {
      if (c.type === "private") {
        const q = query(collection(db, ...convPath(c)), where("receiverId", "==", me.uid), where("seen", "==", false));
        unreadUnsubs.push(onSnapshot(q, (s) => upd(s.docs.filter((d) => !d.data().deleted).length), () => {}));
        // مزامنة الرسايل الواصلة: نحفظها عندنا الأول، وبعدها نمسح نسخة السيرفر لو الموبايل استلمها
        const inq = query(collection(db, ...convPath(c)), where("receiverId", "==", me.uid));
        unreadUnsubs.push(onSnapshot(inq, async (s) => {
          const ms = []; s.forEach((d) => ms.push({ id: d.id, ...d.data() }));
          if (!ms.length) return;
          await cachePut(convKey(c), ms);
          if (current && convKey(current) === convKey(c)) paint(current);
          for (const d of s.docs) { const x = d.data(); if (Array.isArray(x.deliveredTo) && x.deliveredTo.includes(me.uid)) deleteDoc(d.ref).catch(() => {}); }
        }, () => {}));
      } else {
        if (!localStorage.getItem(lrKey(c))) localStorage.setItem(lrKey(c), String(Date.now()));
        const q = query(collection(db, ...convPath(c)), orderBy("timestamp", "asc"), limitToLast(30));
        unreadUnsubs.push(onSnapshot(q, (s) => {
          const last = Number(localStorage.getItem(lrKey(c)) || 0);
          upd(s.docs.filter((d) => { const x = d.data(); return x.senderId !== me.uid && !x.deleted && (x.timestamp || 0) > last; }).length);
        }, () => {}));
      }
    } catch (e) { /* مفيش */ }
  }
}
function markRead(conv, snap) {
  const k = conv.type + ":" + conv.id;
  if (document.hidden) return;
  if (conv.type === "private") {
    snap.docs.forEach((d) => { const x = d.data(); if (x.receiverId === me.uid && !x.seen) updateDoc(d.ref, { seen: true }).catch(() => {}); });
  } else localStorage.setItem(lrKey(conv), String(Date.now()));
  if (unread[k]) { unread[k] = 0; renderConvs(); updateTitle(); }
}
document.addEventListener("visibilitychange", () => { if (!document.hidden && current) { if (current.type !== "private") localStorage.setItem(lrKey(current), String(Date.now())); } });

// ================= استطلاع / جهة اتصال / مناسبة =================
function dialog(title, fields, onOk) {
  const ov = document.createElement("div"); ov.id = "dlg";
  const card = document.createElement("div"); card.className = "panel-card";
  const h = document.createElement("div"); h.className = "panel-head"; h.innerHTML = "<b></b>"; h.firstChild.textContent = title; card.appendChild(h);
  const els = fields.map((f) => { const i = document.createElement("input"); i.placeholder = f.ph; if (f.type) i.type = f.type; if (f.max) i.maxLength = f.max; i.style.cssText = "width:100%;box-sizing:border-box;margin:4px 0"; card.appendChild(i); return i; });
  const row = document.createElement("div"); row.className = "row"; row.style.cssText = "display:flex;gap:6px;margin-top:8px";
  const ok = document.createElement("button"); ok.className = "primary"; ok.textContent = "ابعت";
  const no = document.createElement("button"); no.className = "link"; no.textContent = "إلغاء";
  no.onclick = () => ov.remove();
  ok.onclick = async () => { ok.disabled = true; try { const done = await onOk(els.map((e) => e.value.trim())); if (done !== false) ov.remove(); } catch (e) { toast(friendlyError(e)); } ok.disabled = false; };
  row.append(ok, no); card.appendChild(row); ov.appendChild(card);
  ov.style.cssText = "position:fixed;inset:0;background:rgba(0,0,0,.5);z-index:50;display:flex;align-items:center;justify-content:center";
  document.body.appendChild(ov); els[0].focus();
}
$("plusBtn").onclick = () => {
  if (!current) return;
  document.querySelectorAll(".actions").forEach((a) => a.remove());
  const menu = $("plusMenu"); menu.classList.toggle("hidden");
};
document.addEventListener("click", (e) => { if (!e.target.closest("#plusBtn,#plusMenu")) $("plusMenu").classList.add("hidden"); });
document.querySelectorAll("#plusMenu button").forEach((b) => { b.onclick = () => { $("plusMenu").classList.add("hidden"); newItem(b.dataset.kind); }; });
function newItem(kind) {
  if (!current) return;
  if (kind === "poll") dialog("استطلاع رأي", [{ ph: "السؤال", max: 120 }, { ph: "اختيار ١", max: 60 }, { ph: "اختيار ٢", max: 60 }, { ph: "اختيار ٣ (اختياري)", max: 60 }, { ph: "اختيار ٤ (اختياري)", max: 60 }], async (v) => {
    const opts = v.slice(1).filter(Boolean);
    if (!v[0] || opts.length < 2) { toast("اكتب السؤال واختيارين على الأقل"); return false; }
    await sendMessage({ pollQuestion: v[0], pollOptions: opts, fileType: "poll" }, "استطلاع رأي: " + v[0]);
  });
  if (kind === "contact") dialog("جهة اتصال", [{ ph: "الاسم", max: 60 }, { ph: "الرقم", type: "tel", max: 25 }], async (v) => {
    if (!v[0] || !v[1]) { toast("اكتب الاسم والرقم"); return false; }
    await sendMessage({ contactName: v[0], contactPhone: v[1], fileType: "contact" }, "جهة اتصال: " + v[0]);
  });
  if (kind === "event") dialog("مناسبة", [{ ph: "اسم المناسبة", max: 80 }, { ph: "الموعد", type: "datetime-local" }], async (v) => {
    const ts = v[1] ? new Date(v[1]).getTime() : 0;
    if (!v[0] || !ts) { toast("اكتب الاسم واختار الموعد"); return false; }
    await sendMessage({ eventTitle: v[0], eventTimestamp: ts, fileType: "event" }, "مناسبة: " + v[0]);
  });
}

// ================= حالات بصورة =================
$("statusImgBtn").onclick = () => $("statusImg").click();
$("statusImg").onchange = async () => {
  const f = $("statusImg").files[0]; $("statusImg").value = ""; if (!f) return;
  if (!f.type.startsWith("image/") || f.size > 10 * 1024 * 1024) { toast("اختار صورة أقل من 10 ميجا"); return; }
  toast("بيترفع...");
  try {
    const token = await auth.currentUser.getIdToken();
    const r = await fetch(WORKER + "/upload", { method: "POST", headers: { "Authorization": "Bearer " + token, "X-File-Name": f.name, "X-File-Type": f.type }, body: f });
    if (!r.ok) throw new Error("upload");
    const { url } = await r.json();
    await addDoc(collection(db, "users", me.uid, "statuses"), { name: myName, text: $("statusText").value.trim(), imageUrl: url, bg: 0xFF333333, at: Date.now() });
    $("statusText").value = ""; toast("اتنشرت"); loadStatuses();
  } catch (e) { toast(friendlyError(e)); }
};

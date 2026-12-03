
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
    const r = indexedDB.open("chatapp-web", 1);
    r.onupgradeneeded = () => { const st = r.result.createObjectStore("msgs", { keyPath: "k" }); st.createIndex("conv", "conv"); };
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
  const tx = d.transaction("msgs", "readwrite"); tx.objectStore("msgs").clear();
  await new Promise((r) => { tx.oncomplete = r; tx.onerror = r; });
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
      `<div class="avatar">${c.photo ? `<img src="${esc(c.photo)}" alt="">` : esc(c.name.replace(/^\S+\s/, "").charAt(0) || "?")}</div>` +
      `<div><div class="name">${esc(c.name)}</div><div class="muted small">${c.online ? "🟢 متصل" : ""}</div></div>`;
    el.onclick = () => openChat(c);
    list.appendChild(el);
  }
  if (!list.children.length) list.innerHTML = "<p class='muted' style='padding:16px'>مفيش نتايج</p>";
}
$("searchInput").addEventListener("input", renderConvs);

const isEncrypted = (m) => (m.text || "").startsWith("enc1:") || (m.text || "").startsWith("encg1:") || m.fileName === "enc.bin";
function mediaNode(m) {
  const url = m.fileUrl;
  if (!url || !/^https:\/\//.test(url)) return null;
  if (m.fileType === "sticker") {
    if (/\.mp4(\?|$)|video/i.test(url + (m.fileName || ""))) { const v = document.createElement("video"); v.src = url; v.loop = true; v.muted = true; v.autoplay = true; v.playsInline = true; v.className = "sticker"; return v; }
    const i = document.createElement("img"); i.src = url; i.className = "sticker"; i.alt = "ملصق"; return i;
  }
  if (m.fileType === "image") { const a = document.createElement("a"); a.href = url; a.target = "_blank"; a.rel = "noopener"; const i = document.createElement("img"); i.src = url; i.className = "media"; i.alt = m.fileName || "صورة"; a.appendChild(i); return a; }
  if (m.fileType === "video") { const v = document.createElement("video"); v.src = url; v.controls = true; v.className = "media"; return v; }
  if (m.fileType === "audio") { const a = document.createElement("audio"); a.src = url; a.controls = true; return a; }
  const a = document.createElement("a"); a.href = url; a.target = "_blank"; a.rel = "noopener"; a.textContent = "📄 " + (m.fileName || "ملف"); return a;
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
    const t = document.createElement("div"); t.className = "locked"; t.textContent = "🔒 رسالة مشفرة، تتقرا من الموبايل بس"; div.appendChild(t);
  } else {
    const node = m.fileUrl ? mediaNode(m) : null;
    if (node) div.appendChild(node);
    if (m.text) { const t = document.createElement("div"); t.textContent = m.text; div.appendChild(t); }
    if (m.pollQuestion) { const t = document.createElement("div"); t.textContent = "📊 استطلاع: " + m.pollQuestion + " (صوّت من الموبايل)"; div.appendChild(t); }
    if (m.contactName) { const t = document.createElement("div"); t.textContent = "👤 " + m.contactName + (m.contactPhone ? " - " + m.contactPhone : ""); div.appendChild(t); }
    if (m.eventTitle) { const t = document.createElement("div"); t.textContent = "📅 " + m.eventTitle; div.appendChild(t); }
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
  try { await updateDoc(msgRef(m), { text: nt.trim(), edited: true }); } catch (e) { toast(friendlyError(e)); }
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
    if (current !== conv) return;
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
  const { ref, msg } = baseMessage(extra);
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
    const r = await fetch(WORKER + "/upload", {
      method: "POST",
      headers: { "Authorization": "Bearer " + token, "X-File-Name": f.name, "X-File-Type": f.type || "application/octet-stream", "X-Expire": "1" },
      body: f
    });
    if (!r.ok) throw new Error(r.status === 413 ? "حجم الملف أكبر من 20 ميجا" : "فشل الرفع");
    const { url } = await r.json();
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
    if (x.text) { const p = document.createElement("div"); p.textContent = x.text; body.appendChild(p); }
    if (x.imageUrl && /^https:\/\//.test(x.imageUrl)) { const i = document.createElement("img"); i.src = x.imageUrl; i.className = "media"; i.style.maxWidth = "100%"; body.appendChild(i); }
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
    await addDoc(collection(db, "users", me.uid, "statuses"), { name: myName, text, imageUrl: "", bg: "#1e88e5", at: Date.now() });
    $("statusText").value = ""; loadStatuses();
  } catch (e) { toast(friendlyError(e)); }
};

let myDoc = {};
async function loadProfile() {
  myDoc = (await getDoc(doc(db, "users", me.uid))).data() || {};
  $("meName").value = myDoc.displayName || ""; $("meBio").value = myDoc.bio || "";
  $("meInfo").textContent = (me.email || "") + (myDoc.username ? "  ·  @" + myDoc.username : "");
  const av = $("meAvatar"); av.innerHTML = "";
  if (myDoc.photoUrl) { const i = document.createElement("img"); i.src = myDoc.photoUrl; av.appendChild(i); } else av.textContent = (myDoc.displayName || "?").charAt(0);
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

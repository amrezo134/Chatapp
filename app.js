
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
  getFirestore, doc, getDoc, setDoc, addDoc, collection, getDocs,
  query, orderBy, limitToLast, onSnapshot, serverTimestamp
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
      "بعتنا كود من ٦ أرقام لتطبيق Creatix Mail على موبايلك: افتحه، اكتب رمز الـ PIN، وهتلاقي الكود في الوارد (صالح ١٠ دقايق).";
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
$("logoutBtn").onclick = () => signOut(auth);

onAuthStateChanged(auth, (user) => {
  if (!user) { show("login"); return; }
  runGate(user.uid);
});

// ---------- التطبيق ----------
let me = null;
let unsubscribeChat = null;
let currentFriend = null;

async function enterApp() {
  me = auth.currentUser;
  show("app");
  await loadFriends();
}

async function loadFriends() {
  const list = $("friendsList");
  list.innerHTML = "<p class='muted' style='padding:16px'>بتحميل...</p>";
  const friendsSnap = await getDocs(collection(db, "users", me.uid, "friends"));
  const uids = friendsSnap.docs.map((d) => d.id);
  if (uids.length === 0) {
    list.innerHTML = "<p class='muted' style='padding:16px'>مفيش أصحاب لسه — ضيفهم من الموبايل الأول</p>";
    return;
  }
  const users = await Promise.all(uids.map(async (u) => {
    try {
      const d = (await getDoc(doc(db, "users", u))).data() || {};
      return { uid: u, name: d.displayName || d.username || "مستخدم", photo: d.photoUrl || "", online: d.online === true };
    } catch (e) { return { uid: u, name: "مستخدم", photo: "", online: false }; }
  }));
  users.sort((a, b) => a.name.localeCompare(b.name, "ar"));
  list.innerHTML = "";
  for (const u of users) {
    const el = document.createElement("div");
    el.className = "friend";
    el.innerHTML =
      `<div class="avatar">${u.photo ? `<img src="${esc(u.photo)}" alt="">` : esc(u.name.charAt(0))}</div>` +
      `<div><div class="name">${esc(u.name)}</div>` +
      `<div class="muted small">${u.online ? "🟢 متصل" : ""}</div></div>`;
    el.onclick = () => openChat(u, el);
    list.appendChild(el);
  }
}

function renderMessage(m) {
  const mine = m.senderId === me.uid;
  const div = document.createElement("div");
  let text = m.text || "";
  let cls = "msg " + (mine ? "mine" : "theirs");
  if (m.deleted) { text = "🚫 تم حذف الرسالة"; cls += " locked"; }
  else if (text.startsWith("enc1:")) { text = "🔒 رسالة مشفرة — اتقراها من الموبايل"; cls += " locked"; }
  else if (m.fileType) { text = "📎 " + ({ image: "صورة", video: "فيديو", audio: "مقطع صوتي", document: "مستند", sticker: "ملصق" }[m.fileType] || "ملف") + " — اعرضه من الموبايل"; cls += " locked"; }
  else if (m.pollQuestion) { text = "📊 استطلاع: " + m.pollQuestion; }
  else if (m.contactName) { text = "👤 جهة اتصال: " + m.contactName; }
  div.className = cls;
  const t = new Date(m.timestamp || Date.now());
  const time = t.toLocaleTimeString("ar-EG", { hour: "2-digit", minute: "2-digit" });
  div.innerHTML = `${esc(text)}<span class="time">${time}${mine ? (m.seen ? " ✓✓" : " ✓") : ""}</span>`;
  return div;
}

function openChat(friend, el) {
  currentFriend = friend;
  document.querySelectorAll(".friend").forEach((f) => f.classList.remove("active"));
  if (el) el.classList.add("active");
  $("appView").classList.add("chat-open");
  $("emptyState").classList.add("hidden");
  $("chatView").classList.remove("hidden");
  $("chatHeader").textContent = friend.name;
  const box = $("messages");
  box.innerHTML = "";
  if (unsubscribeChat) unsubscribeChat();
  const chatId = chatIdFor(me.uid, friend.uid);
  const q = query(collection(db, "chats", chatId, "messages"), orderBy("timestamp", "asc"), limitToLast(100));
  // ملاحظة: الويب بيقرا بس — الموبايل هو اللي بيمسح الرسايل بعد الاستلام (الأرشيف على الموبايل)
  unsubscribeChat = onSnapshot(q, (snap) => {
    box.innerHTML = "";
    snap.forEach((d) => box.appendChild(renderMessage({ id: d.id, ...d.data() })));
    box.scrollTop = box.scrollHeight;
  });
}

async function sendCurrentMessage() {
  const input = $("msgInput");
  const text = input.value.trim();
  if (!text || !currentFriend) return;
  input.value = "";
  const chatId = chatIdFor(me.uid, currentFriend.uid);
  const chatRef = doc(db, "chats", chatId);
  const ts = Date.now();
  // مستند الشات الأول (القواعد محتاجاه) زي الموبايل بالظبط
  await setDoc(chatRef, {
    participants: [me.uid, currentFriend.uid],
    lastMessage: text,
    lastTimestamp: ts
  }, { merge: true });
  const msgRef = doc(collection(db, "chats", chatId, "messages"));
  await setDoc(msgRef, {
    id: msgRef.id,
    senderId: me.uid,
    receiverId: currentFriend.uid,
    text,
    timestamp: ts,
    seen: false,
    fileUrl: "", fileName: "", fileType: "", durationMs: 0,
    contactName: "", contactPhone: "",
    pollQuestion: "", pollOptions: [], pollVotes: {},
    eventTitle: "", eventTimestamp: 0,
    replyToId: "", replyToText: "", replyToSenderName: "",
    edited: false, deleted: false, forwarded: false, reactions: {},
    serverTimestamp: serverTimestamp()
  });
}
$("sendBtn").onclick = sendCurrentMessage;
$("msgInput").addEventListener("keydown", (e) => { if (e.key === "Enter") sendCurrentMessage(); });

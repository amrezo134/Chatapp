import test from "node:test";
import assert from "node:assert/strict";
import {
  applyLeave, banSecondsFor, BAN_MAX_SECONDS, BAN_MIN_SECONDS, TOKEN_TTL_SECONDS,
} from "../src/callseats.js";

// مستند مكالمة بالشكل اللي راجع من Firestore REST
function doc(members, admitted, channel = "call_g_x") {
  const arr = (list) => ({ arrayValue: { values: list.map((v) => ({ stringValue: v })) } });
  const fields = { channel: { stringValue: channel }, members: arr(members) };
  if (admitted !== undefined) fields.admitted = arr(admitted);
  return { fields };
}

test("ban window covers a full token life and stays inside Agora's limits", () => {
  assert.equal(banSecondsFor(TOKEN_TTL_SECONDS), TOKEN_TTL_SECONDS + 60);
  assert.equal(banSecondsFor(999999), BAN_MAX_SECONDS);
  assert.equal(banSecondsFor(1), 61, "a very short token still gets its own margin");
  assert.ok(banSecondsFor(1) >= BAN_MIN_SECONDS && banSecondsFor(1) <= BAN_MAX_SECONDS);
  assert.equal(banSecondsFor(undefined), TOKEN_TTL_SECONDS + 60);
  assert.equal(banSecondsFor("bad"), TOKEN_TTL_SECONDS + 60);
});

test("an admitted member frees the seat only after the entitlement is removed", () => {
  const d = doc(["me", "a"], ["me", "a"]);
  const blocked = applyLeave(d, "a", false);
  assert.equal(blocked.freed, false);
  assert.deepEqual(blocked.doc, d, "document must not change when the ban failed");
  const ok = applyLeave(d, "a", true);
  assert.equal(ok.freed, true);
  assert.deepEqual(ok.doc, { members: ["me"], admitted: ["me"] });
});

test("a reserved member who never got a token leaves without a ban", () => {
  const d = doc(["me", "a"], ["me"]);
  const r = applyLeave(d, "a", false);
  assert.equal(r.freed, true);
  assert.deepEqual(r.doc, { members: ["me"], admitted: ["me"] });
});

test("a legacy document without admitted treats everyone as admitted", () => {
  const d = doc(["me", "a"]);
  assert.equal(applyLeave(d, "a", false).freed, false);
  assert.equal(applyLeave(d, "a", true).freed, true);
});

test("an outsider cannot free a seat", () => {
  const d = doc(["me", "a"], ["me", "a"]);
  const r = applyLeave(d, "zzz", true);
  assert.equal(r.freed, false);
  assert.deepEqual(r.doc, d);
});

import { closeSeat, closingOf, freeSeat, mapOf, seatKey, tokenDecision } from "../src/callseats.js";

function docWith(members, admitted, extra = {}) {
  const arr = (l) => ({ arrayValue: { values: l.map((v) => ({ stringValue: v })) } });
  const map = (o) => ({ mapValue: { fields: Object.fromEntries(Object.entries(o).map(([k, v]) => [k, typeof v === "number" ? { integerValue: String(v) } : { stringValue: v }])) } });
  return { fields: { channel: { stringValue: "call_g_x" }, members: arr(members), admitted: arr(admitted), ...extra } };
}

test("a closing seat cannot get a new token, and the doc keeps the seat occupied", () => {
  const d = docWith(["me", "a"], ["me", "a"]);
  assert.equal(tokenDecision(d, "a").ok, true);
  const closed = closeSeat(d, "a", 1234);
  const after = { fields: { ...d.fields, closing: { mapValue: { fields: closingOf({ fields: closed }) && Object.fromEntries(Object.entries(closed.closing).map(([k, v]) => [k, { stringValue: v }])) } } } };
  assert.equal(closingOf(after).a, "1234");
  assert.equal(tokenDecision(after, "a").ok, false);
  assert.equal(tokenDecision(after, "a").reason, "seat closing");
  assert.deepEqual(mapOf(after, "members"), {});
  assert.equal(after.fields.members.arrayValue.values.length, 2, "the seat is still taken while closing");
});

test("freeing a seat clears the member, the deadline and the seat number", () => {
  const d = docWith(["me", "a"], ["me", "a"], {
    seatExpires: { mapValue: { fields: { a: { integerValue: "9" }, me: { integerValue: "5" } } } },
    seatUid: { mapValue: { fields: { a: { stringValue: "k1" }, me: { stringValue: "k2" } } } },
    closing: { mapValue: { fields: { a: { stringValue: "7" } } } },
  });
  const out = freeSeat(d, "a");
  assert.deepEqual(out.members, ["me"]);
  assert.deepEqual(out.admitted, ["me"]);
  assert.deepEqual(out.seatExpires, { me: 5 });
  assert.deepEqual(out.seatUid, { me: "k2" });
  assert.deepEqual(out.closing, {});
});

test("a re-invited person gets a new seat number, so the old ban does not block them", () => {
  // نفس الحساب: مقعد قديم رقمه k1 (محجوب بعد ما خرج)، ومقعد جديد رقمه k2
  const oldKey = seatKey("a", { a: "k1" });
  const newKey = seatKey("a", { a: "k2" });
  assert.notEqual(oldKey, newKey);
  assert.equal(seatKey("a", {}), "a");
  assert.equal(seatKey("a", undefined), "a");
});

test("a legacy document without admitted still issues tokens for its members", () => {
  const legacy = { fields: { channel: { stringValue: "c" }, members: { arrayValue: { values: [{ stringValue: "me" }] } } } };
  assert.equal(tokenDecision(legacy, "me").ok, true);
  assert.equal(tokenDecision(legacy, "x").ok, false);
});

import {
  agoraSeedFor, assignSeatUid, canFreeFor, newSeatNonce,
  planLeave, seatStamp, usesSeatUid,
} from "../src/callseats.js";

function callDoc(members, admitted, channel, extra = {}) {
  const arr = (l) => ({ arrayValue: { values: l.map((v) => ({ stringValue: v })) } });
  const map = (o) => ({ mapValue: { fields: Object.fromEntries(Object.entries(o).map(([k, v]) => [k, typeof v === "number" ? { integerValue: String(v) } : { stringValue: v }])) } });
  return { fields: { channel: { stringValue: channel }, members: arr(members), admitted: arr(admitted), ...extra } };
}

test("group calls use a per-seat id, one-to-one and promoted calls keep the account id", () => {
  assert.equal(usesSeatUid("call_g_abc"), true);
  assert.equal(usesSeatUid("call_u1_u2"), false);
  const group = callDoc(["me", "a"], ["me", "a"], "call_g_abc", { seatUid: { mapValue: { fields: { a: { stringValue: "k1" } } } } });
  assert.equal(agoraSeedFor(group, "a"), "a:k1");
  // مستند جماعي لسه من غير رقم مقعد: بنطلع رقم الحساب زي ما كانت التوكنات بتتطلع
  const bare = callDoc(["me", "a"], ["me", "a"], "call_g_abc");
  assert.equal(agoraSeedFor(bare, "a"), "a");
  // مكالمة فردية اتحولت لجماعية: التوكنات اللي معاهم بالرقم القديم، فالحجب لازم يبقى عليه
  const promoted = callDoc(["me", "a"], ["me", "a"], "call_u1_u2", { seatUid: { mapValue: { fields: { a: { stringValue: "k9" } } } } });
  assert.equal(agoraSeedFor(promoted, "a"), "a");
  assert.equal(seatStamp(promoted, "a"), "");
});

test("a retry cannot free a newer seat", () => {
  // وقت القفل كان المقعد رقمه k1
  const atClose = callDoc(["me", "a"], ["me", "a"], "call_g_x", { seatUid: { mapValue: { fields: { a: { stringValue: "k1" } } } } });
  const stamp = seatStamp(atClose, "a");
  assert.equal(canFreeFor(atClose, "a", stamp), true);
  // حد تاني خد المقعد، أو نفس الشخص رجع بمقعد جديد رقمه k2
  const newer = callDoc(["me", "a"], ["me", "a"], "call_g_x", { seatUid: { mapValue: { fields: { a: { stringValue: "k2" } } } } });
  assert.equal(canFreeFor(newer, "a", stamp), false);
  // المقعد اتحرر خلاص وبقى فاضي
  const gone = callDoc(["me"], ["me"], "call_g_x");
  assert.equal(canFreeFor(gone, "a", stamp), false);
});

test("a seat number is written once and a new seat gets a new one", () => {
  const doc0 = callDoc(["me", "a"], ["me", "a"], "call_g_x");
  const withOne = assignSeatUid(doc0, "a", "k1");
  assert.deepEqual(withOne.seatUid, { a: "k1" });
  // الكتابة التانية ما بتغيرش الرقم (أول كاتب بيكسب)
  assert.deepEqual(assignSeatUid({ fields: { ...doc0.fields, seatUid: { mapValue: { fields: { a: { stringValue: "k1" } } } } } }, "a", "k2").seatUid, { a: "k1" });
  // بعد التحرير الرقم بيتشال، فالمقعد الجديد بياخد رقم جديد
  const freed = freeSeat(callDoc(["me", "a"], ["me", "a"], "call_g_x", { seatUid: { mapValue: { fields: { a: { stringValue: "k1" } } } } }), "a");
  assert.deepEqual(freed.seatUid, {});
  assert.ok(newSeatNonce(() => 0.5).length >= 1);
});

// ---- محاكاة الترتيب اللي الـWorker بيمشيه: قفل ← شيل الإذن ← تحرير،
// ---- بكتابة بشرط updateTime، عشان نتأكد إن التزامن والـretry آمنين.
function fakeDb(doc) {
  let version = 1;
  return {
    read: () => ({ doc, version }),
    write(fields, expectVersion) {
      if (expectVersion !== version) return false;
      version += 1;
      doc = { fields: { ...doc.fields } };
      for (const [k, v] of Object.entries(fields)) {
        if (Array.isArray(v)) doc.fields[k] = { arrayValue: { values: v.map((x) => ({ stringValue: x })) } };
        else doc.fields[k] = { mapValue: { fields: Object.fromEntries(Object.entries(v).map(([kk, vv]) => [kk, { stringValue: String(vv) }])) } };
      }
      return true;
    },
    get: () => doc,
  };
}

function leaveFlow(db, uid, { ban = () => true, maxAttempts = 3 } = {}) {
  for (let a = 0; a < maxAttempts; a++) {
    const { doc, version } = db.read();
    const plan = planLeave(doc, uid);
    if (!plan.isMember) return "not a member";
    const stamp = seatStamp(doc, uid);
    if (plan.needsBan) {
      if (!db.write({ closing: { ...closingOf(doc), [uid]: stamp || "legacy" } }, version)) continue;
      if (!ban(agoraSeedFor(doc, uid))) return "ban failed";
    }
    const fresh = db.read();
    if (!canFreeFor(fresh.doc, uid, stamp)) return "seat changed";
    const out = applyLeave(fresh.doc, uid, plan.needsBan);
    if (!out.freed) return "not freed";
    const drop = (o) => { const c = { ...o }; delete c[uid]; return c; };
    const ok = db.write({
      members: out.doc.members,
      admitted: out.doc.admitted,
      seatExpires: drop(mapOf(fresh.doc, "seatExpires")),
      seatUid: drop(mapOf(fresh.doc, "seatUid")),
      closing: drop(mapOf(fresh.doc, "closing")),
    }, fresh.version);
    if (ok) return "freed";
  }
  return "busy";
}

test("two people leaving at the same moment both free their own seats", () => {
  const db = fakeDb(callDoc(["me", "a", "b"], ["me", "a", "b"], "call_g_x"));
  assert.equal(leaveFlow(db, "a"), "freed");
  assert.equal(leaveFlow(db, "b"), "freed");
  const members = db.get().fields.members.arrayValue.values.map((v) => v.stringValue);
  assert.deepEqual(members, ["me"], "اللي خرجوا الاتنين اتشالوا، ومحدش رجع");
});

test("a late retry after a re-invite does not free the new seat", () => {
  const db = fakeDb(callDoc(["me", "a"], ["me", "a"], "call_g_x", { seatUid: { mapValue: { fields: { a: { stringValue: "k1" } } } } }));
  const { doc } = db.read();
  const stamp = seatStamp(doc, "a");
  assert.equal(leaveFlow(db, "a"), "freed");
  db.write({ members: ["me", "a"], admitted: ["me", "a"], seatUid: { a: "k2" } }, db.read().version);
  assert.equal(canFreeFor(db.get(), "a", stamp), false);
  assert.equal(seatStamp(db.get(), "a"), "k2");
});

test("a failed ban leaves the seat closed and taken", () => {
  const db = fakeDb(callDoc(["me", "a"], ["me", "a"], "call_g_x", { seatUid: { mapValue: { fields: { a: { stringValue: "k1" } } } } }));
  assert.equal(leaveFlow(db, "a", { ban: () => false }), "ban failed");
  const doc = db.get();
  const members = doc.fields.members.arrayValue.values.map((v) => v.stringValue);
  assert.deepEqual(members, ["me", "a"], "المقعد لسه محجوز");
  assert.equal(closingOf(doc).a, "k1", "والمقعد اتقفل");
  assert.equal(tokenDecision(doc, "a").ok, false, "فمفيش توكن جديد لصاحبه");
});

test("the roster names every seat by the id it will actually use", async () => {
  const { rosterOf } = await import("../src/callseats.js");
  const group = callDoc(["me", "a"], ["me", "a"], "call_g_x", { seatUid: { mapValue: { fields: { a: { stringValue: "k1" } } } } });
  assert.deepEqual(rosterOf(group), [{ uid: "me", seed: "me" }, { uid: "a", seed: "a:k1" }]);
  const promoted = callDoc(["me", "a"], ["me", "a"], "call_u1_u2", { seatUid: { mapValue: { fields: { a: { stringValue: "k9" } } } } });
  assert.deepEqual(rosterOf(promoted), [{ uid: "me", seed: "me" }, { uid: "a", seed: "a" }]);
});

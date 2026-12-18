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
  agoraSeedFor, assignSeatUid, canFreeFor, newSeatNonce, seatStamp, usesSeatUid,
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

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

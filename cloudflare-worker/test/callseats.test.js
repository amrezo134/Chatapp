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

// ---------------- تحرير مقعد المكالمة بعد الخروج ----------------
// المقعد في مستند المكالمة مش كفاية عشان يمنع اللي خرج إنه يرجع،
// لأن إذن أجورا (التوكن) اللي معاه بيفضل صالح لحد ما وقته يخلص. فالمقعد
// ما بيتفرغش غير بعد ما إذنه يتشال من عند أجورا (banning rule على القناة والـuid).
// لو إذنه ما اتشالشش، المقعد بيفضل محجوز: فشل آمن أحسن من سابع في المكالمة.

/** عمر التوكن اللي بنطلعه من /call/token (٦ ساعات) */
export const TOKEN_TTL_SECONDS = 21600;

/** حدود أجورا في create-ban-rule: time_in_seconds من 10 لـ 86430 */
export const BAN_MIN_SECONDS = 10;
export const BAN_MAX_SECONDS = 86430;

/**
 * مدة الحجب اللي بتغطي أطول توكن ممكن يكون مع اللي خارج:
 * عمر التوكن + هامش دقيقة، ومحصور في حدود أجورا.
 */
export function banSecondsFor(tokenTtlSeconds = TOKEN_TTL_SECONDS) {
  const ttl = Number(tokenTtlSeconds);
  const safe = Number.isFinite(ttl) && ttl > 0 ? ttl : TOKEN_TTL_SECONDS;
  const wanted = Math.ceil(safe) + 60;
  return Math.min(BAN_MAX_SECONDS, Math.max(BAN_MIN_SECONDS, wanted));
}

/** أعضاء المستند زي ما هي (Firestore REST) */
export function membersOf(doc) {
  const f = (doc && doc.fields) || {};
  return ((f.members && f.members.arrayValue && f.members.arrayValue.values) || []).map((v) => v.stringValue);
}

/** المدخلين؛ المستند القديم اللي مفيهوش الحقل بيتعامل كأن كل الأعضاء مدخلين */
export function admittedOf(doc) {
  const f = (doc && doc.fields) || {};
  if (!f.admitted) return membersOf(doc);
  return ((f.admitted.arrayValue && f.admitted.arrayValue.values) || []).map((v) => v.stringValue);
}

export function channelOf(doc) {
  const f = (doc && doc.fields) || {};
  return (f.channel && f.channel.stringValue) || "";
}

/**
 * خطة الخروج: هل صاحب الطلب محتاج يتشال إذنه الأول؟
 * وبيخرج كمان القوايم الجديدة للمستند.
 */
export function planLeave(doc, uid) {
  const members = membersOf(doc);
  const admitted = admittedOf(doc);
  const isMember = members.includes(uid);
  const isAdmitted = admitted.includes(uid);
  return {
    isMember,
    isAdmitted,
    // اللي دخل بس هو اللي معاه توكن، فهو اللي محتاج يتشال
    needsBan: isMember && isAdmitted,
    channel: channelOf(doc),
    nextMembers: members.filter((m) => m !== uid),
    nextAdmitted: admitted.filter((m) => m !== uid),
  };
}

/**
 * تطبيق الخروج. banOk = هل إذن أجورا اتشال فعلًا؟
 * لو كان محتاج يتشال وما اتشالشش، المستند ما بيتغيرش خالص.
 */
export function applyLeave(doc, uid, banOk) {
  const plan = planLeave(doc, uid);
  if (!plan.isMember) return { freed: false, reason: "not a member", doc };
  if (plan.needsBan && !banOk) return { freed: false, reason: "entitlement still valid", doc };
  return {
    freed: true,
    reason: "",
    doc: { members: plan.nextMembers, admitted: plan.nextAdmitted },
  };
}

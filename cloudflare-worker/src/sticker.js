// مكتبة الملصقات العامة.
// - الملف بيتخزن في R2 (library/<id>.png). Firestore فيه بيانات صغيرة بس (لينك، كلمات بحث، عدد البلاغات).
// - Groq بيحلل الصورة مرة واحدة عند النشر ويطلع كلمات البحث (عربي وإنجليزي) ويقول لو الصورة مناسبة.
// - التطبيقات مش بتكتب ولا بتقرا Firestore للمكتبة مباشرة: كل حاجة عن طريق الـ Worker، فمفيش حاجة تتزوّر.
// - حدود يومية عشان حصة Groq المجانية (١٠٠٠ طلب في اليوم لكل الاستخدامات) متخلصش.

const ADMIN_EMAIL = "amrezo134@chat.com";
const USER_PUBLISH_PER_DAY = 10;
const GLOBAL_PUBLISH_PER_DAY = 150;
const USER_EXPAND_PER_DAY = 30;
const GLOBAL_EXPAND_PER_DAY = 200;
const REPORTS_TO_HIDE = 3;
const MAX_PNG_BYTES = 1.5 * 1024 * 1024;
const MAX_MP4_BYTES = 6 * 1024 * 1024;
const LIST_LIMIT = 200;
const LIST_CACHE_MS = 5 * 60 * 1000;
const VISION_MODEL = "qwen/qwen3.8-27b";
const TEXT_MODEL = "openai/gpt-oss-120b";

let listCache = { at: 0, items: null };

function json(obj, status, cors) {
  return new Response(JSON.stringify(obj), {
    status: status || 200,
    headers: { ...cors, "Content-Type": "application/json" },
  });
}

function dayKey() {
  return new Date().toISOString().slice(0, 10).replace(/-/g, "");
}

function toBase64(buf) {
  const bytes = new Uint8Array(buf);
  let bin = "";
  for (let i = 0; i < bytes.length; i += 0x8000) {
    bin += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
  }
  return btoa(bin);
}

async function firestoreCtx(env, googleAccessToken) {
  if (!env.STATS_SA_JSON) throw new Error("service account secret not set");
  const raw = env.STATS_SA_JSON.trim();
  const sa = JSON.parse(raw.startsWith("{") ? raw : new TextDecoder().decode(Uint8Array.from(atob(raw), (c) => c.charCodeAt(0))));
  const token = await googleAccessToken(sa, "https://www.googleapis.com/auth/datastore");
  return {
    base: `https://firestore.googleapis.com/v1/projects/${sa.project_id}/databases/(default)/documents`,
    headers: { "Authorization": `Bearer ${token}`, "Content-Type": "application/json" },
  };
}

function strArr(a) {
  return { arrayValue: { values: a.map((x) => ({ stringValue: x })) } };
}

function docToItem(d) {
  const f = d.fields || {};
  const vals = (f.tags && f.tags.arrayValue && f.tags.arrayValue.values) || [];
  return {
    id: d.name.split("/").pop(),
    url: (f.url && f.url.stringValue) || "",
    key: (f.key && f.key.stringValue) || "",
    thumb: (f.thumb && f.thumb.stringValue) || "",
    ownerUid: (f.ownerUid && f.ownerUid.stringValue) || "",
    caption: (f.caption && f.caption.stringValue) || "",
    tags: vals.map((v) => v.stringValue || "").filter(Boolean),
    status: (f.status && f.status.stringValue) || "active",
    reportCount: Number((f.reportCount && f.reportCount.integerValue) || 0),
    createdAtMs: f.createdAt && f.createdAt.timestampValue ? Date.parse(f.createdAt.timestampValue) : 0,
  };
}

// عدّاد يومي: بيرجع false لو الحد خلص
async function bump(fs, docId, cap) {
  const url = `${fs.base}/sticker_quota/${docId}`;
  const r = await fetch(url, { headers: fs.headers });
  let n = 0;
  if (r.ok) {
    const j = await r.json();
    n = Number((j.fields && j.fields.n && j.fields.n.integerValue) || 0);
  } else if (r.status !== 404) {
    throw new Error(`quota read HTTP ${r.status}`);
  }
  if (n >= cap) return false;
  const w = await fetch(`${url}?updateMask.fieldPaths=n`, {
    method: "PATCH", headers: fs.headers,
    body: JSON.stringify({ fields: { n: { integerValue: String(n + 1) } } }),
  });
  if (!w.ok) throw new Error(`quota write HTTP ${w.status}`);
  return true;
}

function extractJson(text) {
  const clean = String(text || "").replace(/<think>[\s\S]*?<\/think>/g, "");
  const a = clean.indexOf("{");
  const b = clean.lastIndexOf("}");
  if (a < 0 || b <= a) return null;
  try { return JSON.parse(clean.slice(a, b + 1)); } catch (_) { return null; }
}

function cleanTags(arr, max) {
  const out = [];
  for (const t of Array.isArray(arr) ? arr : []) {
    const s = String(t || "").trim().toLowerCase().slice(0, 30);
    if (s && !out.includes(s)) out.push(s);
    if (out.length >= max) break;
  }
  return out;
}

async function groqChat(env, body) {
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), 25000);
  try {
    const r = await fetch("https://api.groq.com/openai/v1/chat/completions", {
      method: "POST",
      headers: { "Authorization": `Bearer ${env.GROQ_API_KEY}`, "Content-Type": "application/json" },
      body: JSON.stringify(body),
      signal: ctrl.signal,
    });
    const text = await r.text();
    if (!r.ok) {
      const e = new Error(`groq HTTP ${r.status}`);
      e.status = r.status;
      throw e;
    }
    const j = JSON.parse(text);
    return (j.choices && j.choices[0] && j.choices[0].message && j.choices[0].message.content) || "";
  } finally {
    clearTimeout(timer);
  }
}

async function tagImage(env, png) {
  const prompt =
    "This image is a chat sticker. Reply with ONLY compact JSON, no other text: " +
    "{\"safe\":true or false,\"caption\":\"short English caption\"," +
    "\"tags_en\":[up to 8 lowercase English keywords: objects, emotion, action, style]," +
    "\"tags_ar\":[up to 8 Arabic keywords, include Egyptian slang for the emotion or action]}. " +
    "Set safe to false for nudity, sexual content, graphic violence, hate symbols or anything illegal.";
  const reply = await groqChat(env, {
    model: VISION_MODEL, temperature: 0, max_tokens: 500,
    messages: [{
      role: "user",
      content: [
        { type: "text", text: prompt },
        { type: "image_url", image_url: { url: `data:image/png;base64,${toBase64(png)}` } },
      ],
    }],
  });
  const j = extractJson(reply);
  if (!j) throw new Error("bad tag reply");
  return {
    safe: j.safe === true,
    caption: String(j.caption || "").slice(0, 100),
    tags: cleanTags([].concat(j.tags_en || [], j.tags_ar || []), 16),
  };
}

async function loadList(env, fs, origin) {
  if (listCache.items && Date.now() - listCache.at < LIST_CACHE_MS) return listCache.items;
  const r = await fetch(
    `${fs.base}/library_stickers?pageSize=${LIST_LIMIT}&orderBy=${encodeURIComponent("createdAt desc")}`,
    { headers: fs.headers }
  );
  if (!r.ok) throw new Error(`list HTTP ${r.status}`);
  const j = await r.json();
  const items = (j.documents || []).map(docToItem).filter((x) => x.status === "active" && x.url)
    .map((x) => ({ id: x.id, url: x.url, ownerUid: x.ownerUid, thumb: x.thumb, caption: x.caption, tags: x.tags, createdAtMs: x.createdAtMs }));
  listCache = { at: Date.now(), items };
  return items;
}

export async function handleSticker(request, env, url, cors, deps) {
  const p = url.pathname;
  if (!p.startsWith("/sticker/")) return null;

  const auth = request.headers.get("Authorization") || "";
  const idToken = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
  let me;
  try {
    me = await deps.verifyFirebaseToken(idToken, env.FIREBASE_PROJECT_ID || "chatapp-dc50b");
  } catch (_) {
    return json({ error: "unauthorized" }, 401, cors);
  }
  const uid = me.sub;
  const isAdmin = String(me.email || "").toLowerCase() === ADMIN_EMAIL;

  let fs;
  try {
    fs = await firestoreCtx(env, deps.googleAccessToken);
  } catch (e) {
    return json({ error: "الخدمة مش جاهزة" }, 503, cors);
  }

  try {
    // قايمة الملصقات النشطة (آخر ٢٠٠). البحث بيتم على الجهاز.
    if (p === "/sticker/list" && request.method === "GET") {
      return json({ items: await loadList(env, fs, url.origin) }, 200, cors);
    }

    // نشر ملصق: الجسم هو الـ PNG نفسه
    if (p === "/sticker/publish" && request.method === "POST") {
      if (!env.GROQ_API_KEY) return json({ error: "الخدمة مش جاهزة" }, 503, cors);
      let png, mp4 = null;
      if ((request.headers.get("Content-Type") || "").includes("multipart/form-data")) {
        const fd = await request.formData();
        const fr = fd.get("frame"), vd = fd.get("video");
        if (!fr || !vd || typeof fr === "string" || typeof vd === "string") return json({ error: "الملصق ناقص" }, 400, cors);
        png = await fr.arrayBuffer();
        mp4 = await vd.arrayBuffer();
        if (mp4.byteLength < 1000 || mp4.byteLength > MAX_MP4_BYTES) {
          return json({ error: "ملصق الفيديو لازم يكون أقل من 6 ميجا عشان ينشر في المكتبة" }, 400, cors);
        }
      } else png = await request.arrayBuffer();
      const head = new Uint8Array(png.slice(0, 4));
      if (png.byteLength < 100 || png.byteLength > MAX_PNG_BYTES ||
          !(head[0] === 0x89 && head[1] === 0x50 && head[2] === 0x4e && head[3] === 0x47)) {
        return json({ error: "الملصق لازم يكون صورة PNG أقل من 1.5 ميجا" }, 400, cors);
      }
      const day = dayKey();
      if (!(await bump(fs, `pub_${uid}_${day}`, USER_PUBLISH_PER_DAY))) {
        return json({ error: `وصلت للحد اليومي (${USER_PUBLISH_PER_DAY} ملصقات في اليوم)، جرب بكرة` }, 429, cors);
      }
      if (!(await bump(fs, `pub_all_${day}`, GLOBAL_PUBLISH_PER_DAY))) {
        return json({ error: "المكتبة وصلت للحد اليومي، جرب بكرة" }, 429, cors);
      }
      let tags;
      try {
        tags = await tagImage(env, png);
      } catch (e) {
        const busy = e && e.status === 429;
        return json({ error: busy ? "التحليل مشغول دلوقتي، جرب بعد دقيقة" : "ما قدرتش أحلل الملصق، جرب تاني" }, busy ? 429 : 502, cors);
      }
      if (!tags.safe) return json({ error: "الملصق ده مش مناسب للنشر في المكتبة" }, 422, cors);
      if (tags.tags.length === 0) return json({ error: "ما قدرتش أفهم الملصق، جرب صورة أوضح" }, 422, cors);

      const id = crypto.randomUUID().replace(/-/g, "").slice(0, 20);
      const pngKey = `library/${id}.png`;
      const key = mp4 ? `library/${id}.mp4` : pngKey;
      await env.MEDIA_BUCKET.put(pngKey, png, { httpMetadata: { contentType: "image/png" } });
      if (mp4) await env.MEDIA_BUCKET.put(key, mp4, { httpMetadata: { contentType: "video/mp4" } });
      const fileUrl = `${url.origin}/file/${key}`;
      const thumbUrl = `${url.origin}/file/${pngKey}`;
      const w = await fetch(`${fs.base}/library_stickers?documentId=${id}`, {
        method: "POST", headers: fs.headers,
        body: JSON.stringify({ fields: {
          url: { stringValue: fileUrl }, key: { stringValue: key }, thumb: { stringValue: mp4 ? thumbUrl : "" }, ownerUid: { stringValue: uid },
          caption: { stringValue: tags.caption }, tags: strArr(tags.tags),
          status: { stringValue: "active" }, reportCount: { integerValue: "0" },
          createdAt: { timestampValue: new Date().toISOString() },
        } }),
      });
      if (!w.ok) {
        await env.MEDIA_BUCKET.delete(key);
        if (mp4) await env.MEDIA_BUCKET.delete(pngKey);
        return json({ error: "ما قدرتش أحفظ الملصق، جرب تاني" }, 502, cors);
      }
      listCache = { at: 0, items: null };
      return json({ id, url: fileUrl, thumb: mp4 ? thumbUrl : "", tags: tags.tags, caption: tags.caption }, 200, cors);
    }

    // إبلاغ عن ملصق: بعد ٣ بلاغات من ٣ مستخدمين مختلفين بيختفي
    if (p === "/sticker/report" && request.method === "POST") {
      const { id } = await request.json();
      if (!/^[a-f0-9]{20}$/.test(String(id || ""))) return json({ error: "bad id" }, 400, cors);
      const doc = await fetch(`${fs.base}/library_stickers/${id}`, { headers: fs.headers });
      if (!doc.ok) return json({ error: "الملصق مش موجود" }, 404, cors);
      const item = docToItem(await doc.json());
      if (item.ownerUid === uid) return json({ error: "ماينفعش تبلّغ عن ملصقك" }, 400, cors);
      const mark = await fetch(`${fs.base}/library_stickers/${id}/reports?documentId=${uid}`, {
        method: "POST", headers: fs.headers,
        body: JSON.stringify({ fields: { at: { timestampValue: new Date().toISOString() } } }),
      });
      if (mark.status === 409) return json({ ok: true, already: true }, 200, cors);
      if (!mark.ok) return json({ error: "ما قدرتش أسجل البلاغ" }, 502, cors);
      const count = item.reportCount + 1;
      const status = isAdmin || count >= REPORTS_TO_HIDE ? "hidden" : item.status;
      await fetch(`${fs.base}/library_stickers/${id}?updateMask.fieldPaths=reportCount&updateMask.fieldPaths=status`, {
        method: "PATCH", headers: fs.headers,
        body: JSON.stringify({ fields: { reportCount: { integerValue: String(count) }, status: { stringValue: status } } }),
      });
      listCache = { at: 0, items: null };
      return json({ ok: true, hidden: status === "hidden" }, 200, cors);
    }

    // حذف ملصق: صاحبه أو الأدمن (بالإيميل). بيمسح الملف من R2 كمان عشان المساحة.
    if (p === "/sticker/delete" && request.method === "POST") {
      const { id } = await request.json();
      if (!/^[a-f0-9]{20}$/.test(String(id || ""))) return json({ error: "bad id" }, 400, cors);
      const doc = await fetch(`${fs.base}/library_stickers/${id}`, { headers: fs.headers });
      if (!doc.ok) return json({ ok: true }, 200, cors);
      const item = docToItem(await doc.json());
      if (item.ownerUid !== uid && !isAdmin) return json({ error: "مش ملصقك" }, 403, cors);
      if (item.key) await env.MEDIA_BUCKET.delete(item.key);
      if (item.key && item.key.endsWith(".mp4")) await env.MEDIA_BUCKET.delete(item.key.replace(/\.mp4$/, ".png"));
      await fetch(`${fs.base}/library_stickers/${id}`, { method: "DELETE", headers: fs.headers });
      listCache = { at: 0, items: null };
      return json({ ok: true }, 200, cors);
    }

    // كلمات قريبة لكلمة البحث (بس لو البحث العادي ملقاش حاجة)
    if (p === "/sticker/expand" && request.method === "POST") {
      if (!env.GROQ_API_KEY) return json({ words: [] }, 200, cors);
      const { q } = await request.json();
      const word = String(q || "").trim().slice(0, 40);
      if (!word) return json({ words: [] }, 200, cors);
      const day = dayKey();
      if (!(await bump(fs, `exp_${uid}_${day}`, USER_EXPAND_PER_DAY)) ||
          !(await bump(fs, `exp_all_${day}`, GLOBAL_EXPAND_PER_DAY))) {
        return json({ words: [] }, 200, cors);
      }
      let words = [];
      try {
        const reply = await groqChat(env, {
          model: TEXT_MODEL, temperature: 0, max_tokens: 300, reasoning_effort: "low",
          messages: [{
            role: "user",
            content: "A user searches chat stickers with this word: \"" + word.replace(/["\\\n]/g, " ") +
              "\". Reply with ONLY JSON {\"words\":[...]} holding up to 8 related keywords in Arabic and English " +
              "(synonyms, the same idea in the other language, Egyptian slang). Lowercase.",
          }],
        });
        const j = extractJson(reply);
        words = cleanTags(j && j.words, 8);
      } catch (_) { words = []; }
      return json({ words }, 200, cors);
    }
  } catch (e) {
    return json({ error: "حصل خطأ، جرب تاني" }, 500, cors);
  }
  return json({ error: "not found" }, 404, cors);
}

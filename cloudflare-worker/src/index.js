// ---------------- عدّاد الأعضاء (meta/stats) بيتحسب من السيرفر نفسه ----------------
// بيستخدم Service Account (سر على الـ Worker) ويعد مستندات users وبيكتب النتيجة في meta/stats.
// التطبيقات نفسها ممنوعة تكتب في المستند ده في قواعد Firestore، فمحدش يقدر يزوّر الرقم.
function b64url(buf) {
  let str = "";
  const bytes = buf instanceof ArrayBuffer ? new Uint8Array(buf) : buf;
  for (const b of bytes) str += String.fromCharCode(b);
  return btoa(str).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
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

let lastStatsRun = 0;

export default {
  // كل نص ساعة (Cron Trigger مجاني) بنحدّث عدد الأعضاء
  async scheduled(event, env, ctx) {
    ctx.waitUntil(refreshMemberCount(env).catch((e) => console.log("stats error", String(e))));
  },

  async fetch(request, env) {
    const url = new URL(request.url);
    const cors = {
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "GET,POST,OPTIONS",
      "Access-Control-Allow-Headers": "Content-Type,Authorization,X-File-Name,X-File-Type,X-Lang",
    };

    if (request.method === "OPTIONS") {
      return new Response(null, { headers: cors });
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
      const authHeader = request.headers.get("Authorization");
      if (!authHeader) {
        return new Response("Unauthorized", { status: 401, headers: cors });
      }

      const MAX_FILE_SIZE = 20 * 1024 * 1024;
      const contentLength = Number(request.headers.get("Content-Length") || 0);
      if (contentLength > MAX_FILE_SIZE) {
        return new Response("حجم الملف أكبر من 20 ميجا", { status: 413, headers: cors });
      }

      const fileName = request.headers.get("X-File-Name") || crypto.randomUUID();
      const fileType = request.headers.get("X-File-Type") || "application/octet-stream";
      const key = `${Date.now()}_${crypto.randomUUID()}_${fileName}`;

      const body = await request.arrayBuffer();

      if (body.byteLength > MAX_FILE_SIZE) {
        return new Response("حجم الملف أكبر من 20 ميجا", { status: 413, headers: cors });
      }

      await env.MEDIA_BUCKET.put(key, body, {
        httpMetadata: { contentType: fileType },
      });

      const publicUrl = `${url.origin}/file/${key}`;
      return new Response(JSON.stringify({ url: publicUrl, key }), {
        headers: { ...cors, "Content-Type": "application/json" },
      });
    }

    // تحويل الصوت لنص (Groq Whisper، مجاني): POST /ai/transcribe والجسم هو ملف الصوت نفسه
    if (url.pathname === "/ai/transcribe" && request.method === "POST") {
      const authHeader = request.headers.get("Authorization");
      if (!authHeader) {
        return new Response("Unauthorized", { status: 401, headers: cors });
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

    // شات الـ AI: POST /gemini/chat (الاسم قديم، بس بيشتغل Groq ثم Cloudflare Workers AI)
    if (url.pathname === "/gemini/chat" && request.method === "POST") {
      const authHeader = request.headers.get("Authorization");
      if (!authHeader) {
        return new Response("Unauthorized", { status: 401, headers: cors });
      }

      if (!env.AI) {
        return new Response("AI binding غير مضبوط على السيرفر", { status: 500, headers: cors });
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

      // 1) Groq (مجاني من غير كارت) لو GROQ_API_KEY متضاف كـ Secret، 2) Cloudflare Workers AI (من غير أي key)
      // provider اختياري: "groq" أو "cloudflare" = بيجرب المزود ده بس ومفيش نزول للتاني (للمقارنة)
      const hint = payload.provider === "groq" || payload.provider === "cloudflare" ? payload.provider : "";
      const errors = [];
      // أرقام الاستخدام الحقيقية من هيدرز Groq (x-ratelimit-*-requests): الحد اليومي والمتبقي للمفتاح كله
      let groqUsage;

      if (hint === "cloudflare") {
        errors.push("groq skipped (cloudflare requested)");
      } else if (env.GROQ_API_KEY) {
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

      if (hasImage && errors.length === 0) errors.push("الصور شغالة مع Groq بس");
      const CF_MODELS = [
        "@cf/meta/llama-4-scout-17b-16e-instruct",
        "@cf/meta/llama-3.1-8b-instruct-fp8-fast",
      ];
      for (const model of ((hint === "groq" || hasImage) ? [] : CF_MODELS)) {
        try {
          const out = await env.AI.run(model, { messages, temperature: 0.8, max_tokens: 1024 });
          const reply = (typeof out?.response === "string" ? out.response : "") ||
            out?.choices?.[0]?.message?.content || "";
          if (reply.trim()) {
            return new Response(JSON.stringify({ reply, provider: model, usage: groqUsage }), {
              headers: { ...cors, "Content-Type": "application/json" },
            });
          }
          errors.push(`${model} empty reply`);
        } catch (err) {
          errors.push(`${model} ${String(err).slice(0, 120)}`);
        }
      }

      return new Response(JSON.stringify({ error: errors.join(" | "), usage: groqUsage }), {
        status: 502,
        headers: { ...cors, "Content-Type": "application/json" },
      });
    }

    // جلب ملف: GET /file/xxxx
    if (url.pathname.startsWith("/file/") && request.method === "GET") {
      const key = decodeURIComponent(url.pathname.replace("/file/", ""));
      const object = await env.MEDIA_BUCKET.get(key);
      if (!object) return new Response("Not found", { status: 404, headers: cors });

      const headers = new Headers(cors);
      object.writeHttpMetadata(headers);
      headers.set("etag", object.httpEtag);
      headers.set("Cache-Control", "public, max-age=31536000");
      return new Response(object.body, { headers });
    }

    return new Response("Not found", { status: 404, headers: cors });
  },
};

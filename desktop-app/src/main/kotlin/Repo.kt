import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.time.Instant

const val GLOBAL_ID = "global_group"
fun chatIdFor(a: String, b: String) = if (a < b) "${a}_$b" else "${b}_$a"

object Session {
    private const val F = "session.properties"
    fun save() { val p = Store.load(F); p.setProperty("refresh", Auth.refreshToken); p.setProperty("email", Auth.email); Store.save(F, p) }
    fun savedEmail(): String = Store.load(F).getProperty("email", "")
    /** بيرجّع true لو رجّع الدخول من الجلسة المحفوظة */
    fun restore(): Boolean {
        val r = Store.load(F).getProperty("refresh", "")
        if (r.isEmpty()) return false
        return try { Auth.refreshToken = r; Auth.refresh(); Auth.email = savedEmail(); true } catch (e: Exception) { Auth.signOut(); false }
    }
    fun isTrusted(uid: String) = Store.load(F).getProperty("trusted_$uid") == "1"
    fun setTrusted(uid: String) { val p = Store.load(F); p.setProperty("trusted_$uid", "1"); Store.save(F, p) }
    fun clear() { val p = Store.load(F); p.remove("refresh"); Store.save(F, p) }
}

object Gate {
    private const val TTL = 10 * 60 * 1000L
    private var code = ""
    private var expires = 0L
    private var tries = 0

    /** سبب طلب الكود، أو null لو مش مطلوب */
    fun reason(uid: String): String? {
        val d = Fs.get("users/$uid") ?: emptyMap()
        if (d["pendingVerify"] == true) return "تفعيل الحساب"
        if (d["codeLogin"] != true) return "تفعيل حماية الدخول"
        if (!Session.isTrusted(uid)) return "دخول من جهاز جديد"
        return null
    }
    fun hasMailPin(uid: String): Boolean = ((Fs.get("users/$uid") ?: emptyMap())["mailPub"] as? String).orEmpty().isNotEmpty()

    fun issue(uid: String, reason: String) {
        code = String.format("%06d", SecureRandom().nextInt(1_000_000)); expires = System.currentTimeMillis() + TTL; tries = 0
        val fields = LinkedHashMap<String, Any?>()
        fields["purpose"] = reason; fields["from"] = "Chatapp Desktop"; fields["at"] = System.currentTimeMillis(); fields["used"] = false
        val pub = (Fs.get("users/$uid") ?: emptyMap())["mailPub"] as? String
        if (!pub.isNullOrEmpty()) {
            try { fields["ct"] = MailBox.encryptCode(pub, code); Fs.add("mail/$uid/inbox", fields); return } catch (e: ApiError) { throw e } catch (e: Exception) { /* نكمل بالكود العادي */ }
        }
        fields["code"] = code
        Fs.add("mail/$uid/inbox", fields)
    }

    /** null لو الكود صح، وإلا رسالة الخطأ */
    fun check(uid: String, input: String): String? {
        if (code.isEmpty()) return "اطلب كود جديد"
        if (System.currentTimeMillis() > expires) { code = ""; return "الكود خلص (١٠ دقايق)، اطلب كود جديد" }
        if (tries >= 5) { code = ""; return "محاولات كتير، اطلب كود جديد" }
        if (input.trim() != code) { tries++; return "الكود غلط" }
        code = ""
        Session.setTrusted(uid)
        try { Fs.merge("users/$uid", mapOf("codeLogin" to true, "pendingVerify" to false)) } catch (e: Exception) { /* مش مانع */ }
        return null
    }
}

object Repo {
    fun convPath(c: Conv, me: String) = when (c.type) {
        "private" -> "chats/${chatIdFor(me, c.id)}/messages"
        "global" -> "groups/$GLOBAL_ID/messages"
        else -> "custom_groups/${c.id}/messages"
    }

    fun myName(uid: String): String {
        val d = try { Fs.get("users/$uid") } catch (e: Exception) { null } ?: return "مستخدم"
        return (d["displayName"] as? String).takeUnless { it.isNullOrBlank() } ?: (d["username"] as? String) ?: "مستخدم"
    }

    fun conversations(me: String): List<Conv> {
        val out = ArrayList<Conv>()
        out.add(Conv("global", GLOBAL_ID, "🌍 الجروب العام"))
        try {
            val q = JSONObject().put("from", JSONArray().put(JSONObject().put("collectionId", "custom_groups")))
                .put("where", Fs.fieldContains("memberIds", me))
            Fs.query("", q).forEach { g -> out.add(Conv("custom", g["id"] as String, "👥 " + ((g["name"] as? String).takeUnless { it.isNullOrBlank() } ?: "جروب"), g["photoUrl"] as? String ?: "")) }
        } catch (e: Exception) { /* الجروبات مش مانعة باقي القايمة */ }
        val friends = Fs.list("users/$me/friends")
        val users = friends.map { f ->
            val id = f["id"] as String
            val d = try { Fs.get("users/$id") } catch (e: Exception) { null }
            val name = (d?.get("displayName") as? String).takeUnless { it.isNullOrBlank() } ?: (d?.get("username") as? String) ?: "مستخدم"
            Conv("private", id, name, d?.get("photoUrl") as? String ?: "")
        }.sortedBy { it.name }
        out.addAll(users)
        return out
    }

    /** بيجيب آخر رسايل من السيرفر وبيدمجها في الكاش المحلي */
    fun refresh(c: Conv, me: String): List<Msg> {
        val old = Cache.load(me + "_" + c.key)
        val fresh = try { Fs.lastMessages(convPath(c, me), 100).map { msgFrom(it) } } catch (e: ApiError) { if (e.code == 403) emptyList() else throw e }
        val merged = Cache.merge(old, fresh)
        if (fresh.isNotEmpty()) Cache.save(me + "_" + c.key, merged)
        return merged
    }

    fun cached(c: Conv, me: String) = Cache.load(me + "_" + c.key)

    /** بيبعت نص. بيتشفر لو التشفير مفتوح والطرف التاني عنده مفتاح (شات خاص). بيرجّع true لو اتشفر */
    fun sendText(c: Conv, me: String, myName: String, text: String): Boolean {
        val now = System.currentTimeMillis()
        var wire = text; var encrypted = false
        if (c.type == "private" && E2ee.enabled()) {
            val peer = E2ee.peerPub(c.id)
            if (peer != null) { wire = E2ee.encrypt(peer, text); encrypted = true }
        }
        val id = java.util.UUID.randomUUID().toString().replace("-", "").take(20)
        val m = LinkedHashMap<String, Any?>()
        m["id"] = id; m["senderId"] = me; m["receiverId"] = if (c.type == "private") c.id else ""
        m["senderName"] = myName; m["text"] = wire; m["timestamp"] = now; m["seen"] = false
        m["fileUrl"] = ""; m["fileName"] = ""; m["fileType"] = ""; m["durationMs"] = 0L; m["contactName"] = ""; m["contactPhone"] = ""
        m["pollQuestion"] = ""; m["pollOptions"] = emptyList<String>(); m["pollVotes"] = emptyMap<String, Any?>(); m["eventTitle"] = ""; m["eventTimestamp"] = 0L
        m["replyToId"] = ""; m["replyToText"] = ""; m["replyToSenderName"] = ""
        m["edited"] = false; m["deleted"] = false; m["forwarded"] = false; m["reactions"] = emptyMap<String, Any?>()
        if (c.type == "private") m["expireAt"] = Instant.ofEpochMilli(now + 30L * 86400000L)
        val preview = if (encrypted) "🔒 رسالة مشفرة" else text
        val parent = convPath(c, me).substringBeforeLast('/')
        if (c.type == "private") Fs.merge(parent, mapOf("participants" to listOf(me, c.id), "lastMessage" to preview, "lastTimestamp" to now))
        else try { Fs.merge(parent, mapOf("lastMessage" to preview, "lastTimestamp" to now)) } catch (e: Exception) { /* مش مانع */ }
        Fs.createWithServerTime(convPath(c, me) + "/" + id, m)
        return encrypted
    }

    /** نص للعرض: بيفك التشفير لو ينفع */
    fun display(m: Msg): String {
        if (m.deleted) return "🚫 تم حذف الرسالة"
        val t = m.text
        val parts = ArrayList<String>()
        if (m.fileType == "sticker") parts.add("🏷 ملصق")
        else if (m.fileUrl.isNotEmpty() || m.fileType.isNotEmpty() && m.fileType !in listOf("poll", "contact", "event")) {
            val kind = when (m.fileType) { "image" -> "🖼 صورة"; "video" -> "🎬 فيديو"; "audio" -> "🎵 مقطع صوتي"; else -> "📄 ملف" }
            parts.add(kind + (if (m.fileName.isNotEmpty() && m.fileName != "enc.bin") " " + m.fileName else "") + " (بيتفتح من الموبايل أو الويب)")
        }
        if (m.pollQuestion.isNotEmpty()) parts.add("📊 " + m.pollQuestion)
        if (m.contactName.isNotEmpty()) parts.add("👤 " + m.contactName)
        if (m.eventTitle.isNotEmpty()) parts.add("📅 " + m.eventTitle)
        if (t.startsWith(E2ee.PREFIX)) parts.add(E2ee.decrypt(t) ?: (if (E2ee.enabled()) "🔒 رسالة مشفرة بمفتاح تاني" else "🔒 رسالة مشفرة (افتح التشفير من الزرار فوق)"))
        else if (t.startsWith("encg")) parts.add("🔒 رسالة مشفرة جروب (مش مدعومة هنا لسه)")
        else if (t.isNotEmpty()) parts.add(t)
        return parts.joinToString("\n")
    }
}

object Updater {
    const val VERSION = "1.0.0"
    /** بيرجّع (رقم النسخة، رابط التنزيل) لو فيه نسخة أحدث */
    fun check(): Pair<String, String>? = try {
        val (c, b) = Http.call("GET", "https://api.github.com/repos/amrezo134/Chatapp/releases?per_page=30", null, mapOf("Accept" to "application/vnd.github+json"))
        if (c !in 200..299) null else {
            val a = JSONArray(b); var best: Pair<String, String>? = null
            for (i in 0 until a.length()) {
                val r = a.getJSONObject(i); val tag = r.optString("tag_name")
                if (!tag.startsWith("Desktop_v") || r.optBoolean("draft")) continue
                val v = tag.removePrefix("Desktop_v")
                if (newer(v, VERSION) && (best == null || newer(v, best.first))) best = v to r.optString("html_url")
            }
            best
        }
    } catch (e: Exception) { null }
    private fun newer(a: String, b: String): Boolean {
        val x = a.split(".").map { it.toIntOrNull() ?: 0 }; val y = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) { val p = x.getOrElse(i) { 0 }; val q = y.getOrElse(i) { 0 }; if (p != q) return p > q }
        return false
    }
}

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

    /** آخر الرسايل بعد وقت معيّن: تحديث رخيص بدل ما ننزّل الشات كله كل ٣ ثواني */
    fun messagesSince(c: Conv, me: String, since: Long): List<Msg> {
        val q = JSONObject().put("from", JSONArray().put(JSONObject().put("collectionId", "messages")))
            .put("where", Fs.fieldOp("timestamp", "GREATER_THAN", since))
            .put("orderBy", JSONArray().put(JSONObject().put("field", JSONObject().put("fieldPath", "timestamp")).put("direction", "ASCENDING")))
            .put("limit", 200)
        return Fs.query(convPath(c, me).substringBeforeLast('/'), q).map { msgFrom(it) }
    }

    /** آخر رسايل الشات (للتحديث الكامل اللي بيمسك التعديل والحذف) */
    fun recent(c: Conv, me: String, limit: Int): List<Msg> =
        Fs.lastMessages(convPath(c, me), limit).map { msgFrom(it) }

    fun saveMessages(c: Conv, me: String, list: List<Msg>) {
        if (list.isNotEmpty()) Cache.save(me + "_" + c.key, Cache.merge(cached(c, me), list))
    }

    /** أحدث رسالة في شات خاص (عشان نعرف مين بعتها قبل ما نعمل إشعار) */
    fun lastOf(chatId: String): Msg? = try {
        Fs.lastMessages("chats/$chatId/messages", 1).firstOrNull()?.let { msgFrom(it) }
    } catch (e: Exception) { null }

    fun friendIds(me: String): List<String> = Fs.list("users/$me/friends").map { it["id"] as String }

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

    /** النص بس (الوسائط بتتعرض لوحدها في الواجهة) */
    fun displayText(m: Msg): String {
        if (m.deleted) return "🚫 تم حذف الرسالة"
        val parts = ArrayList<String>()
        if (m.pollQuestion.isNotEmpty()) parts.add("📊 " + m.pollQuestion)
        if (m.contactName.isNotEmpty()) parts.add("👤 " + m.contactName)
        if (m.eventTitle.isNotEmpty()) parts.add("📅 " + m.eventTitle)
        val t = m.text
        if (t.startsWith(E2ee.PREFIX)) parts.add(E2ee.decrypt(t) ?: (if (E2ee.enabled()) "🔒 رسالة مشفرة بمفتاح تاني" else "🔒 رسالة مشفرة (افتح التشفير من الزرار فوق)"))
        else if (t.startsWith("encg")) parts.add("🔒 رسالة مشفرة جروب (مش مدعومة هنا لسه)")
        else if (t.isNotEmpty()) parts.add(t)
        return parts.joinToString("\n")
    }

    /** بيدمج الجديد في الكاش ويرجّع القايمة كلها */
    fun mergeAndSave(c: Conv, me: String, fresh: List<Msg>): List<Msg> {
        val all = Cache.merge(Cache.load(me + "_" + c.key), fresh)
        if (fresh.isNotEmpty()) Cache.save(me + "_" + c.key, all)
        return all
    }

    /** نص للعرض: بيفك التشفير لو ينفع */
    fun display(m: Msg): String {
        if (m.deleted) return "🚫 تم حذف الرسالة"
        val t = m.text
        val parts = ArrayList<String>()
        if (m.fileType == "sticker") parts.add("🏷 ملصق")
        else if (m.fileUrl.isNotEmpty() || m.fileType.isNotEmpty() && m.fileType !in listOf("poll", "contact", "event")) {
            val kind = when (m.fileType) { "image" -> "🖼 صورة"; "video" -> "🎬 فيديو"; "audio" -> "🎵 مقطع صوتي"; else -> "📄 ملف" }
            parts.add(kind + " (بيتفتح من الموبايل أو الويب)")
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

/** طلب صداقة جاي ليا */
data class FriendReq(
    val id: String, val from: String, val fromName: String, val fromUsername: String,
    val fromPhoto: String, val at: Long
)

/** آخر نشاط في محادثة (من مستند الشات أو الجروب) */
data class Activity(val key: String, val name: String, val chatId: String, val preview: String, val ts: Long, val group: Boolean)

/** اليوزرنيم وطلبات الصداقة والبروفايل (نفس مسارات الموبايل بالظبط) */
object Social {
    val USERNAME_REGEX = Regex("^[a-z0-9_.]{3,20}$")

    fun incoming(me: String): List<FriendReq> {
        val where = JSONObject().put("compositeFilter", JSONObject().put("op", "AND").put("filters", JSONArray()
            .put(Fs.fieldEq("to", me)).put(Fs.fieldEq("status", "pending"))))
        val q = JSONObject().put("from", JSONArray().put(JSONObject().put("collectionId", "requests")))
            .put("where", where).put("limit", 50)
        return Fs.query("", q).map { m ->
            FriendReq(
                m["id"] as String, m["from"] as? String ?: "", m["fromName"] as? String ?: "",
                m["fromUsername"] as? String ?: "", m["fromPhoto"] as? String ?: "", m["createdAt"] as? Long ?: 0L
            )
        }.sortedByDescending { it.at }
    }

    /** قبول: تحديث الطلب + صداقة عند الطرفين في عملية واحدة (زي الموبايل) */
    fun accept(me: String, r: FriendReq) {
        val now = System.currentTimeMillis()
        Fs.batch(listOf(
            Fs.updateWrite("requests/${r.id}", mapOf("status" to "accepted")),
            Fs.setWrite("users/$me/friends/${r.from}", mapOf("since" to now)),
            Fs.setWrite("users/${r.from}/friends/$me", mapOf("since" to now))
        ))
    }

    fun decline(r: FriendReq) {
        Fs.updateWrite("requests/${r.id}", mapOf("status" to "declined", "declinedAt" to System.currentTimeMillis()))
    }

    fun lookup(raw: String): Map<String, Any?>? {
        val n = raw.trim().removePrefix("@").lowercase()
        if (!USERNAME_REGEX.matches(n)) return null
        return Fs.get("usernames/$n")
    }

    /** بيبعت طلب صداقة. بيرجّع null لو نجح أو رسالة للمستخدم */
    fun sendRequest(me: String, myName: String, myUsername: String, myPhoto: String, toUid: String): String? {
        if (toUid == me) return "ده حسابك أنت"
        val id = "${me}_$toUid"
        val old = try { Fs.get("requests/$id") } catch (e: ApiError) { if (e.code == 403 || e.code == 404) null else throw e }
        when (old?.get("status") as? String) {
            "pending" -> return "الطلب اتبعت قبل كده وفي انتظار الرد"
            "accepted" -> return "انتوا أصحاب بالفعل"
            "declined" -> {
                val days = (System.currentTimeMillis() - ((old["declinedAt"] as? Long) ?: 0L)) / 86_400_000L
                if (days < 7) return "الطلب اترفض قريب، جرب تاني بعد ${7 - days} يوم"
            }
        }
        return try {
            Fs.batch(listOf(Fs.createWrite("requests/$id", mapOf(
                "from" to me, "to" to toUid, "status" to "pending", "fromName" to myName,
                "fromUsername" to myUsername, "fromPhoto" to myPhoto, "createdAt" to System.currentTimeMillis()
            ))))
            null
        } catch (e: ApiError) {
            if (e.code == 403) "مش قدرنا نبعت الطلب (يمكن هو حاظرك، أو الطلب موجود قبل كده)" else friendlyError(e)
        }
    }

    /** حجز يوزرنيم دايم (زي الموبايل بالظبط) */
    fun claimUsername(me: String, raw: String, displayName: String, photoUrl: String): String? {
        val name = raw.trim().removePrefix("@").lowercase()
        if (!USERNAME_REGEX.matches(name)) return "اليوزرنيم 3 لـ 20 حرف: حروف إنجليزي صغيرة وأرقام و _ و . بس"
        return try {
            if (Fs.get("usernames/$name") != null) return "اليوزرنيم ده مأخوذ، جرب غيره"
            Fs.batch(listOf(
                Fs.createWrite("usernames/$name", mapOf("uid" to me, "displayName" to displayName, "photoUrl" to photoUrl)),
                Fs.updateWrite("users/$me", mapOf("username" to name))
            ))
            null
        } catch (e: Exception) { "ما قدرناش نحجز اليوزرنيم (ممكن يكون اتاخد دلوقتي). جرب تاني" }
    }

    /** رفع صورة البروفايل على نفس سيرفر المرفقات وترجّع رابطها */
    fun uploadPhoto(bytes: ByteArray, mime: String): String {
        if (bytes.size > 20 * 1024 * 1024) throw MediaError("حجم الصورة أكبر من 20 ميجا")
        val headers = mapOf(
            "Authorization" to "Bearer " + Auth.token(),
            "X-File-Name" to ("avatar." + Media.extFor(mime)),
            "X-File-Type" to mime,
            "Content-Type" to mime
        )
        val (code, body) = Http.bytes("POST", "https://chatapp-upload-api.amrezo134.workers.dev/upload", bytes, headers)
        if (code !in 200..299) throw MediaError(if (code == 413) "حجم الصورة أكبر من 20 ميجا" else "مش قدرنا نرفع الصورة")
        return JSONObject(String(body, Charsets.UTF_8)).optString("url")
    }

    fun saveBio(me: String, bio: String) { Fs.updateWrite("users/$me", mapOf("bio" to bio)).let { Fs.batch(listOf(it)) } }
    fun savePhoto(me: String, url: String) { Fs.batch(listOf(Fs.updateWrite("users/$me", mapOf("photoUrl" to url)))) }
    fun profile(uid: String): Map<String, Any?> = Fs.get("users/$uid") ?: emptyMap()

    /**
     * آخر نشاط لكل محادثة: بنقرا مستند الشات لكل صاحب (قراية واحدة لكل واحد) بدل استعلام محتاج فهرس،
     * والجروب العام والجروبات المخصصة من مستنداتها.
     */
    fun activity(me: String, friends: List<String>): List<Activity> {
        val out = ArrayList<Activity>()
        try {
            val g = Fs.get("groups/$GLOBAL_ID")
            if (g != null) out.add(Activity("global:$GLOBAL_ID", "🌍 الجروب العام", "groups/$GLOBAL_ID", g["lastMessage"] as? String ?: "", g["lastTimestamp"] as? Long ?: 0L, true))
        } catch (e: Exception) { /* مش مانع */ }
        try {
            val q = JSONObject().put("from", JSONArray().put(JSONObject().put("collectionId", "custom_groups")))
                .put("where", Fs.fieldContains("memberIds", me))
            Fs.query("", q).forEach { g ->
                val id = g["id"] as String
                out.add(Activity("custom:$id", "👥 " + ((g["name"] as? String).takeUnless { it.isNullOrBlank() } ?: "جروب"), "custom_groups/$id", g["lastMessage"] as? String ?: "", g["lastTimestamp"] as? Long ?: 0L, true))
            }
        } catch (e: Exception) { /* مش مانع */ }
        for (f in friends) {
            try {
                val chatId = chatIdFor(me, f)
                val d = Fs.get("chats/$chatId") ?: continue
                out.add(Activity("private:$f", "", "chats/$chatId", d["lastMessage"] as? String ?: "", d["lastTimestamp"] as? Long ?: 0L, false))
            } catch (e: Exception) { /* شات لسه مفتوحش */ }
        }
        return out
    }
}

/** إعدادات محلية للكمبيوتر: الإشعارات وآخر مرة اتقرأ فيها كل شات */
object Prefs {
    private const val F = "desktop.properties"
    private var cached: java.util.Properties? = null
    private fun props(): java.util.Properties = cached ?: Store.load(F).also { cached = it }
    private fun save() { Store.save(F, props()) }
    fun notif(): Boolean = props().getProperty("notif", "1") == "1"
    fun setNotif(on: Boolean) { props().setProperty("notif", if (on) "1" else "0"); save() }
    fun getLong(k: String): Long = props().getProperty(k, "0")?.toLongOrNull() ?: 0L
    fun setLong(k: String, v: Long) { props().setProperty(k, v.toString()); save() }
    fun getStr(k: String): String = props().getProperty(k, "") ?: ""
    fun setStr(k: String, v: String) { props().setProperty(k, v); save() }
}

object Updater {
    const val VERSION = "1.1.0"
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

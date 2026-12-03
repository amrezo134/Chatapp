import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Properties
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

object Store {
    val dir: File = File(System.getProperty("user.home"), ".creatix-mail-desktop").also { it.mkdirs() }
    fun load(name: String): Properties = Properties().also { p -> val f = File(dir, name); if (f.exists()) f.inputStream().use { p.load(it) } }
    fun save(name: String, p: Properties) { File(dir, name).outputStream().use { p.store(it, null) } }
}

object Session {
    private const val F = "session.properties"
    fun save() { val p = Store.load(F); p.setProperty("refresh", Auth.refreshToken); p.setProperty("email", Auth.email); Store.save(F, p) }
    fun savedEmail(): String = Store.load(F).getProperty("email", "")
    fun restore(): Boolean {
        val r = Store.load(F).getProperty("refresh", "")
        if (r.isEmpty()) return false
        return try { Auth.refreshToken = r; Auth.refresh(); Auth.email = savedEmail(); true } catch (e: Exception) { Auth.signOut(); false }
    }
    fun clear() { val p = Store.load(F); p.remove("refresh"); Store.save(F, p) }
}

class MailItem(val id: String, val code: String, val purpose: String, val from: String, val at: Long, val used: Boolean)
class Dev(val id: String, val pub: String, val name: String, val at: Long)
class DevDoc(val mailPub: String, val devs: List<Dev>, val reqs: List<Dev>, val grants: Map<String, String>, val hasRecovery: Boolean, val blob: String, val pinFails: Int, val lockUntil: Long)

sealed class GateState {
    object Ready : GateState()
    class NewPhrase(val phrase: String) : GateState()
    class NeedSecret : GateState()
    class Wait(val check: String) : GateState()
    class Stuck(val msg: String) : GateState()
}

object MailSvc {
    private fun b64e(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun b64d(s: String) = Base64.getDecoder().decode(s)
    private val rnd = SecureRandom()
    private fun rand(n: Int) = ByteArray(n).also { rnd.nextBytes(it) }
    private val kf get() = KeyFactory.getInstance("RSA")

    @Volatile var mailPkcs8: ByteArray? = null
    @Volatile var mailPriv: PrivateKey? = null

    fun normalize(s: String) = s.trim().lowercase().split(Regex("\\s+")).joinToString(" ")
    private fun oaep(mgf: MGF1ParameterSpec) = OAEPParameterSpec("SHA-256", "MGF1", mgf, PSource.PSpecified.DEFAULT)

    private fun rsaDecrypt(priv: PrivateKey, ct: ByteArray): ByteArray {
        var last: Exception? = null
        for (m in listOf(MGF1ParameterSpec.SHA1, MGF1ParameterSpec.SHA256)) {
            try {
                val c = Cipher.getInstance("RSA/ECB/OAEPPadding"); c.init(Cipher.DECRYPT_MODE, priv, oaep(m)); return c.doFinal(ct)
            } catch (e: Exception) { last = e }
        }
        throw last ?: Exception("decrypt")
    }

    private fun wrapFor(pubB64: String, data: ByteArray): String {
        val aes = rand(32); val iv = rand(12)
        val g = Cipher.getInstance("AES/GCM/NoPadding"); g.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aes, "AES"), GCMParameterSpec(128, iv))
        val body = g.doFinal(data)
        val pub = kf.generatePublic(X509EncodedKeySpec(b64d(pubB64)))
        val r = Cipher.getInstance("RSA/ECB/OAEPPadding"); r.init(Cipher.ENCRYPT_MODE, pub, oaep(MGF1ParameterSpec.SHA1))
        val w = r.doFinal(aes)
        return b64e(byteArrayOf(w.size.toByte(), (w.size shr 8).toByte()) + w + iv + body)
    }

    private fun unwrap(priv: PrivateKey, wrap: String): ByteArray {
        val raw = b64d(wrap)
        val n = (raw[0].toInt() and 0xFF) or ((raw[1].toInt() and 0xFF) shl 8)
        val aes = rsaDecrypt(priv, raw.copyOfRange(2, 2 + n))
        val g = Cipher.getInstance("AES/GCM/NoPadding")
        g.init(Cipher.DECRYPT_MODE, SecretKeySpec(aes, "AES"), GCMParameterSpec(128, raw.copyOfRange(2 + n, 2 + n + 12)))
        return g.doFinal(raw.copyOfRange(2 + n + 12, raw.size))
    }

    private fun pinKey(secret: String, salt: ByteArray): SecretKeySpec {
        val k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(secret.toCharArray(), salt, 100_000, 256))
        return SecretKeySpec(k.encoded, "AES")
    }
    private fun openBlob(blob: String, secret: String): ByteArray {
        val raw = b64d(blob)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, pinKey(secret, raw.copyOfRange(0, 16)), GCMParameterSpec(128, raw.copyOfRange(16, 28)))
        return c.doFinal(raw.copyOfRange(28, raw.size))
    }
    private fun sealBlob(data: ByteArray, secret: String): String {
        val salt = rand(16); val iv = rand(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, pinKey(secret, salt), GCMParameterSpec(128, iv))
        return b64e(salt + iv + c.doFinal(data))
    }
    fun checkCode(pubB64: String): String {
        val h = MessageDigest.getInstance("SHA-256").digest(b64d(pubB64))
        val n = ((h[0].toInt() and 0x7f) shl 24) or ((h[1].toInt() and 0xff) shl 16) or ((h[2].toInt() and 0xff) shl 8) or (h[3].toInt() and 0xff)
        return "%04d".format(n % 10000)
    }

    // ---- جهاز ----
    private fun devProps() = Store.load("device.properties")
    fun devId(): String {
        val p = devProps(); p.getProperty("id")?.let { return it }
        val id = "d" + rand(6).joinToString("") { "%02x".format(it) }
        p.setProperty("id", id); Store.save("device.properties", p); return id
    }
    fun devName() = "كمبيوتر ويندوز (" + (System.getenv("COMPUTERNAME") ?: "Windows") + ")"
    private fun devKey(uid: String): Pair<PrivateKey, String> {
        val p = devProps()
        val s = p.getProperty("priv_$uid"); val pub = p.getProperty("pub_$uid")
        if (s != null && pub != null) return kf.generatePrivate(PKCS8EncodedKeySpec(b64d(s))) to pub
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        p.setProperty("priv_$uid", b64e(kp.private.encoded)); p.setProperty("pub_$uid", b64e(kp.public.encoded)); Store.save("device.properties", p)
        return kp.private to b64e(kp.public.encoded)
    }

    private fun setKey(pkcs8: ByteArray) { mailPriv = kf.generatePrivate(PKCS8EncodedKeySpec(pkcs8)); mailPkcs8 = pkcs8 }
    fun loadLocal(uid: String): Boolean {
        val s = devProps().getProperty("mailkey_$uid") ?: return false
        return try { setKey(b64d(s)); true } catch (e: Exception) { false }
    }
    private fun saveLocal(uid: String) { val p = devProps(); p.setProperty("mailkey_$uid", b64e(mailPkcs8!!)); Store.save("device.properties", p) }
    fun forget() { mailPriv = null; mailPkcs8 = null; Store.dir.resolve("device.properties").delete() }

    private fun devs(m: Any?): List<Dev> {
        @Suppress("UNCHECKED_CAST") val mm = m as? Map<String, Any?> ?: return emptyList()
        return mm.mapNotNull { (id, v) ->
            @Suppress("UNCHECKED_CAST") val x = v as? Map<String, Any?> ?: return@mapNotNull null
            Dev(id, x["pub"] as? String ?: "", x["name"] as? String ?: "", (x["at"] as? Long) ?: 0L)
        }
    }
    fun readDoc(uid: String): DevDoc {
        val d = Fs.get("users/$uid") ?: emptyMap()
        @Suppress("UNCHECKED_CAST") val g = (d["mailGrant"] as? Map<String, Any?>) ?: emptyMap()
        return DevDoc(d["mailPub"] as? String ?: "", devs(d["mailDevs"]), devs(d["mailReq"]),
            g.mapValues { it.value as? String ?: "" }, (d["mailPrivEnc"] as? String).orEmpty().isNotBlank(), d["mailPrivEnc"] as? String ?: "",
            ((d["pinFails"] as? Long) ?: 0L).toInt(), (d["pinLockUntil"] as? Long) ?: 0L)
    }

    private fun devValue(pub: String, name: String, at: Long) = mapOf("pub" to pub, "name" to name, "at" to at)

    fun registerSelf(uid: String) {
        val (_, pub) = devKey(uid); val id = devId()
        saveLocal(uid)
        Fs.patch("users/$uid", mapOf("mailDevs.$id" to devValue(pub, devName(), System.currentTimeMillis())), listOf("mailReq.$id"))
    }
    fun postRequest(uid: String): String {
        val (_, pub) = devKey(uid); val id = devId()
        Fs.patch("users/$uid", mapOf("mailReq.$id" to devValue(pub, devName(), System.currentTimeMillis())))
        return checkCode(pub)
    }
    /** true لو الطلب اتقبل واتفتح الصندوق */
    fun pollGrant(uid: String): Boolean {
        val id = devId(); val g = readDoc(uid).grants[id] ?: return false
        if (g.isBlank()) return false
        return try {
            setKey(unwrap(devKey(uid).first, g)); saveLocal(uid)
            try { Fs.patch("users/$uid", emptyMap(), listOf("mailGrant.$id")) } catch (e: Exception) { }
            true
        } catch (e: Exception) { false }
    }
    fun approve(uid: String, r: Dev) {
        val pk = mailPkcs8 ?: throw Exception("المفتاح مش مفتوح")
        val grant = wrapFor(r.pub, pk)
        Fs.patch("users/$uid", mapOf("mailDevs.${r.id}" to devValue(r.pub, r.name, r.at), "mailGrant.${r.id}" to grant), listOf("mailReq.${r.id}"))
    }
    fun reject(uid: String, id: String) = Fs.patch("users/$uid", emptyMap(), listOf("mailReq.$id"))
    fun removeDevice(uid: String, id: String) = Fs.patch("users/$uid", emptyMap(), listOf("mailDevs.$id", "mailGrant.$id"))

    fun newPhrase(): String {
        val words = MailSvc::class.java.getResourceAsStream("/wordlist.txt")!!.bufferedReader().readLines().map { it.trim() }.filter { it.isNotEmpty() }
        return (1..12).joinToString(" ") { words[rnd.nextInt(words.size)] }
    }
    fun setRecovery(uid: String, phrase: String) {
        val blob = sealBlob(mailPkcs8 ?: throw Exception("المفتاح مش مفتوح"), normalize(phrase))
        Fs.patch("users/$uid", mapOf("mailPrivEnc" to blob, "pinFails" to 0L, "pinLockUntil" to 0L))
    }
    private fun bootstrapNew(uid: String): String {
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        Fs.patch("users/$uid", mapOf("mailPub" to b64e(kp.public.encoded)))
        setKey(kp.private.encoded); registerSelf(uid)
        val ph = newPhrase(); setRecovery(uid, ph); return ph
    }

    fun gate(uid: String): GateState {
        if (loadLocal(uid)) return GateState.Ready
        val d = readDoc(uid)
        if (d.mailPub.isBlank()) return GateState.NewPhrase(bootstrapNew(uid))
        if (d.devs.isEmpty()) return if (d.hasRecovery) GateState.NeedSecret() else GateState.Stuck("الحساب ده ليه مفتاح بس مفيش جهاز موثوق ولا كلمات استرجاع.")
        return GateState.Wait(postRequest(uid))
    }

    /** null = اتفتح، غير كده رسالة خطأ. newPhraseOut بيستلم كلمات جديدة لو اتستخدم PIN قديم */
    fun openWithSecret(uid: String, secretIn: String, newPhraseOut: (String) -> Unit): String? {
        val d = readDoc(uid)
        val now = System.currentTimeMillis()
        if (d.lockUntil > now) return "قفل مؤقت بسبب محاولات غلط. جرب بعد ${(d.lockUntil - now + 59_999) / 60_000} دقيقة"
        val isPin = secretIn.trim().matches(Regex("^\\d{4,6}$"))
        val pk = try { openBlob(d.blob, if (isPin) secretIn.trim() else normalize(secretIn)) } catch (e: Exception) {
            val f = d.pinFails + 1
            val m = when { f < 5 -> 0; f < 10 -> 5; f < 15 -> 30; else -> 120 }
            try { Fs.patch("users/$uid", mapOf("pinFails" to f.toLong(), "pinLockUntil" to (if (m > 0) now + m * 60_000L else 0L))) } catch (_: Exception) { }
            return if (m > 0) "محاولات كتير غلط، اتقفل $m دقيقة" else "غلط (باقي ${5 - f} قبل قفل 5 دقايق)"
        }
        setKey(pk)
        try { registerSelf(uid); Fs.patch("users/$uid", mapOf("pinFails" to 0L, "pinLockUntil" to 0L)) } catch (e: Exception) { return friendlyError(e) }
        if (isPin) { try { val ph = newPhrase(); setRecovery(uid, ph); newPhraseOut(ph) } catch (_: Exception) { } }
        return null
    }

    // ---- الصندوق ----
    fun inbox(uid: String): List<MailItem> {
        val q = JSONObject().put("from", JSONArray().put(JSONObject().put("collectionId", "inbox")))
            .put("orderBy", JSONArray().put(JSONObject().put("field", JSONObject().put("fieldPath", "at")).put("direction", "DESCENDING")))
            .put("limit", 50)
        return Fs.query("mail/$uid", q).map { m ->
            val ct = m["ct"] as? String ?: ""
            val code = if (ct.isNotBlank()) { try { String(rsaDecrypt(mailPriv!!, b64d(ct)), Charsets.UTF_8) } catch (e: Exception) { "••••••" } } else m["code"] as? String ?: ""
            MailItem(m["id"] as String, code, m["purpose"] as? String ?: "", m["from"] as? String ?: "", (m["at"] as? Long) ?: 0L, (m["used"] as? Boolean) ?: false)
        }
    }
    fun deleteItem(uid: String, id: String) = Fs.delete("mail/$uid/inbox/$id")
}

object Updater {
    const val VERSION = "1.0.0"
    fun check(): Pair<String, String>? = try {
        val (c, b) = Http.call("GET", "https://api.github.com/repos/amrezo134/Chatapp/releases?per_page=30", null, mapOf("Accept" to "application/vnd.github+json"))
        if (c !in 200..299) null else {
            val a = JSONArray(b); var best: Pair<String, String>? = null
            for (i in 0 until a.length()) {
                val r = a.getJSONObject(i); val tag = r.optString("tag_name")
                if (!tag.startsWith("MailDesktop_v") || r.optBoolean("draft")) continue
                val v = tag.removePrefix("MailDesktop_v")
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

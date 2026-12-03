import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant

class ApiError(val code: Int, val api: String, msg: String) : Exception(msg)

/** رسالة خطأ ودودة بالعربي: مفيش نصوص تقنية */
fun friendlyError(e: Throwable): String {
    if (e is ApiError) {
        return when {
            e.api.contains("INVALID_LOGIN_CREDENTIALS") || e.api.contains("INVALID_PASSWORD") || e.api.contains("EMAIL_NOT_FOUND") || e.api.contains("INVALID_EMAIL") -> "الإيميل أو الباسورد غلط"
            e.api.contains("TOO_MANY_ATTEMPTS") -> "محاولات كتير، استنى شوية وجرب تاني"
            e.api.contains("USER_DISABLED") -> "الحساب ده متوقف"
            e.code == 403 || e.api.contains("PERMISSION_DENIED") -> "مش مسموح لك بالعملية دي"
            else -> "حصل خطأ، حاول تاني"
        }
    }
    val m = (e.message ?: "")
    if (e is java.io.IOException || e is java.net.ConnectException || e is java.net.http.HttpTimeoutException || Regex("resolve|connect|timed out|network", RegexOption.IGNORE_CASE).containsMatchIn(m))
        return "مفيش اتصال بالإنترنت، اتأكد من النت وحاول تاني"
    return "حصل خطأ، حاول تاني"
}

object Http {
    private val client: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()
    // بعض مفاتيح Firebase بتتقيّد بتطبيق الأندرويد: لو الطلب اترفض بسبب كده بنبعت نفس بيانات التطبيق
    @Volatile var androidHeaders = false
    private const val PKG = "com.creatix.chatapp"
    private const val CERT = "305DEEB58B1A2982542C50995F56D321BEDF1BAB"

    fun call(method: String, url: String, body: String? = null, headers: Map<String, String> = emptyMap(), google: Boolean = false): Pair<Int, String> {
        fun once(withAndroid: Boolean): Pair<Int, String> {
            val b = HttpRequest.newBuilder().uri(URI.create(url)).timeout(Duration.ofSeconds(40))
            headers.forEach { (k, v) -> b.header(k, v) }
            if (withAndroid) { b.header("X-Android-Package", PKG); b.header("X-Android-Cert", CERT) }
            val pub = if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(body)
            val r = client.send(b.method(method, pub).build(), HttpResponse.BodyHandlers.ofString())
            return r.statusCode() to r.body()
        }
        var res = once(google && androidHeaders)
        if (google && !androidHeaders && (res.first == 403 || res.first == 400) && Regex("ANDROID|API_KEY|referer|blocked", RegexOption.IGNORE_CASE).containsMatchIn(res.second)) {
            val retry = once(true)
            if (retry.first in 200..299) { androidHeaders = true; res = retry }
        }
        return res
    }

    fun bytes(method: String, url: String, body: ByteArray?, headers: Map<String, String>): Pair<Int, ByteArray> {
        val b = HttpRequest.newBuilder().uri(URI.create(url)).timeout(Duration.ofSeconds(120))
        headers.forEach { (k, v) -> b.header(k, v) }
        val pub = if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofByteArray(body)
        val r = client.send(b.method(method, pub).build(), HttpResponse.BodyHandlers.ofByteArray())
        return r.statusCode() to r.body()
    }
}

object Auth {
    const val API_KEY = "AIzaSyDFpltAsPE9gHAgOON6bJ9sbehcT0g0IGU" // مفتاح ويب عام بتصميم Firebase، مش سر
    @Volatile var idToken = ""
    @Volatile var refreshToken = ""
    @Volatile var expiresAt = 0L
    @Volatile var uid = ""
    @Volatile var email = ""

    private fun apiMsg(body: String): String = try { JSONObject(body).getJSONObject("error").optString("message") } catch (e: Exception) { body.take(200) }

    fun signIn(emailIn: String, password: String) {
        val j = JSONObject().put("email", emailIn).put("password", password).put("returnSecureToken", true)
        val (code, body) = Http.call("POST", "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=$API_KEY", j.toString(), mapOf("Content-Type" to "application/json"), google = true)
        if (code !in 200..299) throw ApiError(code, apiMsg(body), "login")
        val o = JSONObject(body)
        idToken = o.getString("idToken"); refreshToken = o.getString("refreshToken"); uid = o.getString("localId"); email = o.optString("email", emailIn)
        expiresAt = System.currentTimeMillis() + o.optString("expiresIn", "3600").toLong() * 1000
    }

    fun refresh() {
        val form = "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(refreshToken, "UTF-8")
        val (code, body) = Http.call("POST", "https://securetoken.googleapis.com/v1/token?key=$API_KEY", form, mapOf("Content-Type" to "application/x-www-form-urlencoded"), google = true)
        if (code !in 200..299) throw ApiError(code, apiMsg(body), "refresh")
        val o = JSONObject(body)
        idToken = o.getString("id_token"); refreshToken = o.getString("refresh_token"); uid = o.getString("user_id")
        expiresAt = System.currentTimeMillis() + o.optString("expires_in", "3600").toLong() * 1000
    }

    @Synchronized fun token(): String {
        if (refreshToken.isNotEmpty() && System.currentTimeMillis() > expiresAt - 60_000) refresh()
        return idToken
    }
    fun signOut() { idToken = ""; refreshToken = ""; uid = ""; email = ""; expiresAt = 0 }
}

/** Firestore عن طريق REST (مكتبة الأندرويد مش بتشتغل على الكمبيوتر) */
object Fs {
    private const val ROOT = "https://firestore.googleapis.com/v1/projects/chatapp-dc50b/databases/(default)/documents"
    const val DB = "projects/chatapp-dc50b/databases/(default)/documents"

    fun enc(v: Any?): JSONObject = when (v) {
        null -> JSONObject().put("nullValue", JSONObject.NULL)
        is Boolean -> JSONObject().put("booleanValue", v)
        is Int -> JSONObject().put("integerValue", v.toString())
        is Long -> JSONObject().put("integerValue", v.toString())
        is Double -> JSONObject().put("doubleValue", v)
        is String -> JSONObject().put("stringValue", v)
        is Instant -> JSONObject().put("timestampValue", v.toString())
        is List<*> -> JSONObject().put("arrayValue", JSONObject().put("values", JSONArray(v.map { enc(it) })))
        is Map<*, *> -> JSONObject().put("mapValue", JSONObject().put("fields", fields(v as Map<String, Any?>)))
        else -> JSONObject().put("stringValue", v.toString())
    }
    fun fields(m: Map<String, Any?>): JSONObject { val o = JSONObject(); m.forEach { (k, v) -> o.put(k, enc(v)) }; return o }

    fun dec(o: JSONObject): Any? = when {
        o.has("stringValue") -> o.getString("stringValue")
        o.has("integerValue") -> o.getString("integerValue").toLong()
        o.has("doubleValue") -> o.getDouble("doubleValue")
        o.has("booleanValue") -> o.getBoolean("booleanValue")
        o.has("timestampValue") -> try { Instant.parse(o.getString("timestampValue")).toEpochMilli() } catch (e: Exception) { 0L }
        o.has("mapValue") -> decFields(o.getJSONObject("mapValue").optJSONObject("fields"))
        o.has("arrayValue") -> { val a = o.getJSONObject("arrayValue").optJSONArray("values"); val out = ArrayList<Any?>(); if (a != null) for (i in 0 until a.length()) out.add(dec(a.getJSONObject(i))); out }
        else -> null
    }
    fun decFields(f: JSONObject?): Map<String, Any?> { val out = LinkedHashMap<String, Any?>(); if (f != null) for (k in f.keys()) out[k] = dec(f.getJSONObject(k)); return out }
    fun docToMap(d: JSONObject): Map<String, Any?> {
        val m = LinkedHashMap(decFields(d.optJSONObject("fields")))
        m["id"] = d.getString("name").substringAfterLast('/')
        return m
    }

    private fun hdr() = mapOf("Authorization" to "Bearer " + Auth.token(), "Content-Type" to "application/json")
    private fun fail(code: Int, body: String): Nothing {
        val msg = try { JSONObject(body).getJSONObject("error").optString("status") + " " + JSONObject(body).getJSONObject("error").optString("message") } catch (e: Exception) { body.take(200) }
        throw ApiError(code, msg, "firestore")
    }

    /** مستند واحد أو null لو مش موجود */
    fun get(path: String): Map<String, Any?>? {
        val (c, b) = Http.call("GET", "$ROOT/$path", null, hdr(), google = true)
        if (c == 404) return null
        if (c !in 200..299) fail(c, b)
        return docToMap(JSONObject(b))
    }

    fun list(path: String): List<Map<String, Any?>> {
        val out = ArrayList<Map<String, Any?>>(); var token = ""
        do {
            val url = "$ROOT/$path?pageSize=300" + (if (token.isNotEmpty()) "&pageToken=" + URLEncoder.encode(token, "UTF-8") else "")
            val (c, b) = Http.call("GET", url, null, hdr(), google = true)
            if (c !in 200..299) fail(c, b)
            val o = JSONObject(b); val a = o.optJSONArray("documents")
            if (a != null) for (i in 0 until a.length()) out.add(docToMap(a.getJSONObject(i)))
            token = o.optString("nextPageToken", "")
        } while (token.isNotEmpty())
        return out
    }

    /** parent = "" للجذر أو مسار مستند. structured = كائن structuredQuery */
    fun query(parent: String, structured: JSONObject): List<Map<String, Any?>> {
        val url = if (parent.isEmpty()) "$ROOT:runQuery" else "$ROOT/$parent:runQuery"
        val (c, b) = Http.call("POST", url, JSONObject().put("structuredQuery", structured).toString(), hdr(), google = true)
        if (c !in 200..299) fail(c, b)
        val a = JSONArray(b); val out = ArrayList<Map<String, Any?>>()
        for (i in 0 until a.length()) { val d = a.getJSONObject(i).optJSONObject("document"); if (d != null) out.add(docToMap(d)) }
        return out
    }

    fun fieldEq(field: String, value: Any?) = JSONObject().put("fieldFilter", JSONObject().put("field", JSONObject().put("fieldPath", field)).put("op", "EQUAL").put("value", enc(value)))
    fun fieldContains(field: String, value: Any?) = JSONObject().put("fieldFilter", JSONObject().put("field", JSONObject().put("fieldPath", field)).put("op", "ARRAY_CONTAINS").put("value", enc(value)))

    fun lastMessages(collectionPath: String, limit: Int): List<Map<String, Any?>> {
        val parent = collectionPath.substringBeforeLast('/')
        val id = collectionPath.substringAfterLast('/')
        val q = JSONObject().put("from", JSONArray().put(JSONObject().put("collectionId", id)))
            .put("orderBy", JSONArray().put(JSONObject().put("field", JSONObject().put("fieldPath", "timestamp")).put("direction", "DESCENDING")))
            .put("limit", limit)
        return query(parent, q)
    }

    /** إنشاء مستند جديد (فشل لو موجود) مع وقت السيرفر في serverTimestamp */
    fun createWithServerTime(path: String, data: Map<String, Any?>) {
        val w = JSONObject()
            .put("update", JSONObject().put("name", "$DB/$path").put("fields", fields(data)))
            .put("currentDocument", JSONObject().put("exists", false))
            .put("updateTransforms", JSONArray().put(JSONObject().put("fieldPath", "serverTimestamp").put("setToServerValue", "REQUEST_TIME")))
        commit(JSONArray().put(w))
    }

    /** دمج حقول في مستند (بيعمله لو مش موجود) */
    fun merge(path: String, data: Map<String, Any?>) {
        val w = JSONObject()
            .put("update", JSONObject().put("name", "$DB/$path").put("fields", fields(data)))
            .put("updateMask", JSONObject().put("fieldPaths", JSONArray(data.keys.toList())))
        commit(JSONArray().put(w))
    }

    fun add(collectionPath: String, data: Map<String, Any?>) {
        val id = java.util.UUID.randomUUID().toString().replace("-", "").take(20)
        val w = JSONObject().put("update", JSONObject().put("name", "$DB/$collectionPath/$id").put("fields", fields(data))).put("currentDocument", JSONObject().put("exists", false))
        commit(JSONArray().put(w))
    }

    /** تعديل حقول (مسارات منقطة مسموحة) وحذف حقول، من غير ما نلمس الباقي */
    fun patch(path: String, set: Map<String, Any?>, remove: List<String> = emptyList()) {
        val tree = LinkedHashMap<String, Any?>()
        for ((k, v) in set) {
            val parts = k.split(".")
            var cur = tree
            for (i in 0 until parts.size - 1) {
                @Suppress("UNCHECKED_CAST")
                cur = cur.getOrPut(parts[i]) { LinkedHashMap<String, Any?>() } as LinkedHashMap<String, Any?>
            }
            cur[parts.last()] = v
        }
        val w = JSONObject()
            .put("update", JSONObject().put("name", "$DB/$path").put("fields", fields(tree)))
            .put("updateMask", JSONObject().put("fieldPaths", JSONArray(set.keys.toList() + remove)))
        commit(JSONArray().put(w))
    }

    fun delete(path: String) {
        commit(JSONArray().put(JSONObject().put("delete", "$DB/$path")))
    }

    private fun commit(writes: JSONArray) {
        val (c, b) = Http.call("POST", "$ROOT:commit", JSONObject().put("writes", writes).toString(), hdr(), google = true)
        if (c !in 200..299) fail(c, b)
    }
}

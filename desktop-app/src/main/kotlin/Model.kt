import org.json.JSONArray
import org.json.JSONObject

data class Conv(val type: String, val id: String, val name: String, val photo: String = "") {
    val key get() = "$type:$id"
}

data class Msg(
    val id: String, val senderId: String, val senderName: String, val text: String, val timestamp: Long,
    val fileName: String, val fileType: String, val fileUrl: String, val deleted: Boolean, val edited: Boolean,
    val replyText: String, val pollQuestion: String, val contactName: String, val eventTitle: String, val seen: Boolean
)

fun msgFrom(m: Map<String, Any?>) = Msg(
    id = m["id"] as String,
    senderId = m["senderId"] as? String ?: "",
    senderName = m["senderName"] as? String ?: "",
    text = m["text"] as? String ?: "",
    timestamp = (m["timestamp"] as? Long) ?: 0L,
    fileName = m["fileName"] as? String ?: "",
    fileType = m["fileType"] as? String ?: "",
    fileUrl = m["fileUrl"] as? String ?: "",
    deleted = m["deleted"] as? Boolean ?: false,
    edited = m["edited"] as? Boolean ?: false,
    replyText = m["replyToText"] as? String ?: "",
    pollQuestion = m["pollQuestion"] as? String ?: "",
    contactName = m["contactName"] as? String ?: "",
    eventTitle = m["eventTitle"] as? String ?: "",
    seen = m["seen"] as? Boolean ?: false
)

fun Msg.toJson() = JSONObject().put("id", id).put("senderId", senderId).put("senderName", senderName).put("text", text).put("timestamp", timestamp)
    .put("fileName", fileName).put("fileType", fileType).put("fileUrl", fileUrl).put("deleted", deleted).put("edited", edited)
    .put("replyText", replyText).put("pollQuestion", pollQuestion).put("contactName", contactName).put("eventTitle", eventTitle).put("seen", seen)

fun msgFromJson(o: JSONObject) = Msg(
    o.getString("id"), o.optString("senderId"), o.optString("senderName"), o.optString("text"), o.optLong("timestamp"),
    o.optString("fileName"), o.optString("fileType"), o.optString("fileUrl"), o.optBoolean("deleted"), o.optBoolean("edited"),
    o.optString("replyText"), o.optString("pollQuestion"), o.optString("contactName"), o.optString("eventTitle"), o.optBoolean("seen")
)

object Cache {
    fun load(key: String): List<Msg> = try {
        val f = Store.cacheFile(key); if (!f.exists()) emptyList() else { val a = JSONArray(f.readText()); (0 until a.length()).map { msgFromJson(a.getJSONObject(it)) } }
    } catch (e: Exception) { emptyList() }
    fun save(key: String, list: List<Msg>) {
        try { Store.cacheFile(key).writeText(JSONArray(list.takeLast(400).map { it.toJson() }).toString()) } catch (e: Exception) { /* مش مانع */ }
    }
    /** بيدمج رسايل السيرفر في الكاش (الأحدث بيكسب) */
    fun merge(old: List<Msg>, fresh: List<Msg>): List<Msg> {
        val map = LinkedHashMap<String, Msg>(); old.forEach { map[it.id] = it }; fresh.forEach { map[it.id] = it }
        return map.values.sortedBy { it.timestamp }
    }
}

package com.creatix.chatapp.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * ملاحظاتي: مكان خاص بالمستخدم يكتب فيه لنفسه — نص أو أي ملف.
 *
 * كل حاجة على التليفون بس: مفيش أي كتابة على السيرفر، ومش بتتحسب على أي حصة،
 * ومش بتظهر كجهة اتصال ولا ليها بروفايل ولا "متصل الآن". الملفات بتتنسخ في مجلد
 * التطبيق عشان تفضل موجودة بعد ما التطبيق يتقفل.
 */
data class Note(
    val id: String,
    val text: String = "",
    val filePath: String = "",
    val fileName: String = "",
    val fileType: String = "", // image / video / audio / file
    val ts: Long = System.currentTimeMillis()
)

object NotesStore {

    private const val FILE = "notes.json"

    private fun jsonFile(context: Context) = File(context.filesDir, FILE)

    fun dir(context: Context): File = File(context.filesDir, "notes").apply { mkdirs() }

    fun load(context: Context): List<Note> = try {
        val f = jsonFile(context)
        if (!f.exists()) emptyList() else {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Note(
                    id = o.optString("id"),
                    text = o.optString("text"),
                    filePath = o.optString("filePath"),
                    fileName = o.optString("fileName"),
                    fileType = o.optString("fileType"),
                    ts = o.optLong("ts")
                )
            }.sortedByDescending { it.ts }
        }
    } catch (_: Exception) { emptyList() }

    private fun save(context: Context, notes: List<Note>) {
        try {
            val arr = JSONArray()
            notes.forEach { n ->
                arr.put(
                    JSONObject()
                        .put("id", n.id).put("text", n.text).put("filePath", n.filePath)
                        .put("fileName", n.fileName).put("fileType", n.fileType).put("ts", n.ts)
                )
            }
            jsonFile(context).writeText(arr.toString())
        } catch (_: Exception) { }
    }

    fun add(context: Context, note: Note): List<Note> {
        val all = listOf(note) + load(context)
        save(context, all)
        return all
    }

    fun delete(context: Context, id: String): List<Note> {
        val all = load(context)
        all.firstOrNull { it.id == id }?.let { n ->
            if (n.filePath.isNotBlank()) runCatching { File(n.filePath).delete() }
        }
        val left = all.filterNot { it.id == id }
        save(context, left)
        return left
    }

    /** بينسخ الملف المختار جوه مجلد الملاحظات ويرجّع المسار والاسم */
    fun importAttachment(context: Context, uri: Uri, fileName: String, fileType: String): Pair<String, String> {
        val safeName = fileName.ifBlank { I18n.s(R.string.file) }
        val dest = File(dir(context), System.currentTimeMillis().toString() + "_" + safeName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { out -> input.copyTo(out) }
        }
        return dest.absolutePath to safeName
    }

    /** نوع الملف من امتداده — بنستخدمه في شكل الكارت */
    fun typeOf(fileName: String, mime: String?): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when {
            mime?.startsWith("image") == true || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic") -> "image"
            mime?.startsWith("video") == true || ext in setOf("mp4", "mkv", "webm", "mov", "3gp") -> "video"
            mime?.startsWith("audio") == true || ext in setOf("mp3", "m4a", "opus", "ogg", "wav", "aac") -> "audio"
            else -> "file"
        }
    }

    /** إضافة ملاحظة نصية */
    fun addText(context: Context, text: String): List<Note> =
        add(context, Note(id = java.util.UUID.randomUUID().toString(), text = text))

    /** استيراد أي ملف من الجهاز لمجلد الملاحظات وتسجيله كملاحظة */
    fun importFile(context: Context, uri: Uri): Note? = try {
        val resolver = context.contentResolver
        var name = "file"
        resolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) name = c.getString(i) ?: name
        }
        val mime = resolver.getType(uri)
        val type = typeOf(name, mime)
        val (path, storedName) = importAttachment(context, uri, name, type)
        if (path.isBlank()) null else {
            val note = Note(
                id = java.util.UUID.randomUUID().toString(),
                filePath = path, fileName = storedName, fileType = type
            )
            add(context, note)
            note
        }
    } catch (_: Exception) { null }

}

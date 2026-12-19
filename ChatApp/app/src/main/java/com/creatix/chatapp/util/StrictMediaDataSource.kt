package com.creatix.chatapp.util

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * نقل ملفات الـ Worker اللي بيتحط معاها توكن الدخول: طلب GET بسيط (بـ Range) و**من غير أي redirect**.
 * أي رد تحويل (3xx) بيبقى فشل، فالتوكن مبيتبعتش لهوست تاني مهما حصل، حتى لو الـ Worker نفسه
 * بدأ يحوّل في المستقبل. أي رابط مش على الأوريجين الموثوق بيروح للنقل العادي القديم زي ما هو.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class StrictMediaDataSource : BaseDataSource(/* isNetwork = */ true) {

    private var connection: HttpURLConnection? = null
    private var input: InputStream? = null
    private var currentUri: Uri? = null
    private var remaining = C.LENGTH_UNSET.toLong()
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        currentDataSpec = dataSpec
        currentUri = dataSpec.uri
        transferInitializing(dataSpec)
        val conn = try {
            (URL(dataSpec.uri.toString()).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 15_000
                requestMethod = "GET"
                setRequestProperty("Accept-Encoding", "identity")
                AuthToken.current()?.let { setRequestProperty("Authorization", "Bearer $it") }
                if (dataSpec.position != 0L || dataSpec.length != C.LENGTH_UNSET.toLong()) {
                    val end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
                        ""
                    } else {
                        (dataSpec.position + dataSpec.length - 1).toString()
                    }
                    setRequestProperty("Range", "bytes=${dataSpec.position}-$end")
                }
            }
        } catch (e: IOException) {
            throw fail(e, dataSpec)
        }
        connection = conn

        val code = try {
            conn.responseCode
        } catch (e: IOException) {
            throw fail(e, dataSpec)
        }
        if (code in 300..399) throw fail(IOException("redirect refused: $code"), dataSpec)
        if (code !in 200..299) throw fail(IOException("http $code"), dataSpec)

        input = try {
            conn.inputStream
        } catch (e: IOException) {
            throw fail(e, dataSpec)
        }
        val contentLength = conn.contentLength.toLong()
        remaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            code == 206 && contentLength > 0 -> contentLength
            contentLength > 0 -> (contentLength - dataSpec.position).coerceAtLeast(0)
            else -> C.LENGTH_UNSET.toLong()
        }
        opened = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val max = if (remaining == C.LENGTH_UNSET.toLong()) length else minOf(remaining, length.toLong()).toInt()
        val read = try {
            input?.read(buffer, offset, max) ?: C.RESULT_END_OF_INPUT
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException(
                e, currentDataSpec, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                HttpDataSource.HttpDataSourceException.TYPE_READ
            )
        }
        if (read == C.RESULT_END_OF_INPUT) return C.RESULT_END_OF_INPUT
        if (remaining != C.LENGTH_UNSET.toLong()) remaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
        try {
            input?.close()
        } catch (_: IOException) {
            // مفيش حاجة نعملها، القفل بيقفل الاتصال برضه
        } finally {
            input = null
        }
        connection?.disconnect()
        connection = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private var currentDataSpec: DataSpec = EMPTY_SPEC

    private fun fail(cause: IOException, dataSpec: DataSpec): HttpDataSource.HttpDataSourceException {
        currentDataSpec = dataSpec
        return HttpDataSource.HttpDataSourceException(
            cause, dataSpec, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            HttpDataSource.HttpDataSourceException.TYPE_OPEN
        )
    }

    private companion object {
        val EMPTY_SPEC: DataSpec = DataSpec.Builder().setUri(Uri.EMPTY).build()
    }
}

/**
 * بيوجّه كل طلب: ملفات الـ Worker الموثوقة بتيجي من [StrictMediaDataSource] (من غير redirect
 * ومعاها التوكن)، وأي رابط تاني بيروح للنقل العادي [DefaultDataSource] وبيتشال منه أي توكن
 * كان جاي مع الطلب.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class RoutedMediaDataSource(context: android.content.Context) : DataSource {

    private val plain = DefaultDataSource(context.applicationContext)
    private val strict = StrictMediaDataSource()
    private var current: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        plain.addTransferListener(transferListener)
        strict.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val approved = AuthToken.isApprovedMediaUrl(
            dataSpec.uri.scheme, dataSpec.uri.host, dataSpec.uri.port, dataSpec.uri.path
        )
        val target: DataSource = if (approved) strict else plain
        current = target
        // مفيش توكن جاي مع الطلب: النقل الصارم بيحطه بنفسه للأوريجين الموثوق بس
        return target.open(dataSpec.withRequestHeaders(emptyMap()))
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        (current ?: throw IOException("not open")).read(buffer, offset, length)

    override fun getUri(): Uri? = current?.getUri()

    override fun close() {
        current?.close()
        current = null
    }
}

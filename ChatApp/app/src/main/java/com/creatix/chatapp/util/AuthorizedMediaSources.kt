package com.creatix.chatapp.util

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import java.io.IOException

/**
 * عميل OkHttp لملفات الـ Worker الموثوقة بس: التوكن بيتحط على الأوريجين بتاعنا بالظبط،
 * ومفيش أي redirect خالص (مش بنتبع تحويل، ولا تحويل من http لـ https)، فالتوكن
 * مبيتبعتش لأي هوست تاني مهما حصل. أي 3xx بيبقى فشل ظاهر بدل ما يتبعت التوكن لحد تاني.
 */
internal fun authorizedMediaClientBuilder(base: OkHttpClient.Builder = OkHttpClient.Builder()): OkHttpClient.Builder =
    base
        .followRedirects(false)
        .followSslRedirects(false)
        .addNetworkInterceptor { chain ->
            val req = chain.request()
            val approved = AuthToken.isApprovedMediaUrl(
                req.url.scheme, req.url.host, req.url.port, req.url.encodedPath
            )
            val tok = if (approved) AuthToken.current() else null
            // أي توكن جاي من مكان تاني بيتشال لو الطلب مش على الأوريجين الموثوق
            val clean = req.newBuilder().removeHeader("Authorization").build()
            if (tok == null) chain.proceed(clean)
            else chain.proceed(clean.newBuilder().header("Authorization", "Bearer $tok").build())
        }

/**
 * بيوجّه الطلب: ملفات الـ Worker الموثوقة بتتفتح بـ[OkHttpDataSource] (المكتبة الرسمية لـ Media3 فوق
 * OkHttp، من غير redirect ومعاها التوكن)، وأي رابط تاني بيفضل على النقل القديم زي ما هو.
 * مفيش أي كود شبكة مكتوب هنا: مجرد اختيار واحد من اتنين.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class RoutingMediaDataSource(context: android.content.Context) : DataSource {

    private val plain: DataSource = DefaultDataSource.Factory(context.applicationContext).createDataSource()
    private val authorized: DataSource = OkHttpDataSource.Factory(
        authorizedMediaClientBuilder().build()
    ).createDataSource()
    private var current: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        plain.addTransferListener(transferListener)
        authorized.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val approved = AuthToken.isApprovedMediaUrl(
            dataSpec.uri.scheme, dataSpec.uri.host, dataSpec.uri.port, dataSpec.uri.path
        )
        val target = if (approved) authorized else plain
        current = target
        // مفيش توكن جاي مع الطلب: العميل الموثوق بيحطه بنفسه للأوريجين بتاعنا بس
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

/** مصنع واحد للـ ExoPlayer: كل طلب بيتوجّه حسب أوريجينه */
@androidx.annotation.OptIn(UnstableApi::class)
internal object AuthorizedMediaSources {
    fun factory(context: android.content.Context): DataSource.Factory = object : DataSource.Factory {
        override fun createDataSource(): DataSource = RoutingMediaDataSource(context)
    }
}

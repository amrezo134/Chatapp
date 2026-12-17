package com.creatix.chatapp.ui.screens

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/**
 * ملصق فيديو صغير: بيشتغل لوحده أول ما يظهر في الشات، الصوت بيطلع مرة واحدة بس (لو الملصق ليه صوت) وبعدها بيعيد نفسه صامت، من غير أزرار تحكم.
 * الضغط عليه (بيتعامل معاه الشات) بيفتح المشغل الكامل بالصوت.
 */
@Composable
fun LoopingVideoSticker(url: String, modifier: Modifier = Modifier, withSound: Boolean = true) {
    val context = LocalContext.current
    val player = remember(url) {
        ExoPlayer.Builder(context).setMediaSourceFactory(com.creatix.chatapp.util.AuthToken.mediaSourceFactory(context)).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(url)))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (withSound) 1f else 0f
            // ٣ لفات بالكتير وبعدها يقف على آخر فريم
            var loops = 0
            addListener(object : Player.Listener {
                override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                    if (reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION) return
                    loops += 1
                    volume = 0f
                    if (loops >= 3) {
                        val end = duration
                        if (end > 0) seekTo((end - 40).coerceAtLeast(0))
                        playWhenReady = false
                        pause()
                    }
                }
            })
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    Box(modifier) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    isClickable = false
                    isFocusable = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                }
            },
            modifier = Modifier.matchParentSize()
        )
    }
}

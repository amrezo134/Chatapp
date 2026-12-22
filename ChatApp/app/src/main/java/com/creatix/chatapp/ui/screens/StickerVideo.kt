package com.creatix.chatapp.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.creatix.chatapp.R
import com.creatix.chatapp.i18n.I18n

/**
 * ملصق فيديو صغير: بيشتغل لوحده أول ما يظهر في الشات، الصوت بيطلع مرة واحدة بس (لو الملصق ليه صوت) وبعدها بيعيد نفسه صامت، من غير أزرار تحكم.
 * الضغط عليه (بيتعامل معاه الشات) بيفتح المشغل الكامل بالصوت.
 *
 * لو الملصق فيه صوت فعلاً، بيظهر علامة صوت صغيرة فوق على اليمين؛ الضغط عليها بيكتم صوت الملصق،
 * والضغط تاني بيرجّع الصوت. الملصق الصامت مفيهوش علامة أصلاً.
 */
@Composable
fun LoopingVideoSticker(url: String, modifier: Modifier = Modifier, withSound: Boolean = true) {
    val context = LocalContext.current
    // مكتوم ولا لأ (بيتغير من علامة الصوت)، وهل اتكتم لوحده بعد أول لفة
    var muted by remember(url) { mutableStateOf(!withSound) }
    var autoSilenced by remember(url) { mutableStateOf(false) }
    // هل الملصق فيه مسار صوت؟ العلامة مبتظهرش غير لو فيه صوت حقيقي
    var hasAudio by remember(url) { mutableStateOf(false) }

    val player = remember(url) {
        ExoPlayer.Builder(context).setMediaSourceFactory(com.creatix.chatapp.util.AuthToken.mediaSourceFactory(context)).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(url)))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (withSound) 1f else 0f
            // ٣ لفات بالكتير وبعدها يقف على آخر فريم
            var loops = 0
            addListener(object : Player.Listener {
                override fun onTracksChanged(tracks: Tracks) {
                    hasAudio = tracks.groups.any { g ->
                        g.type == C.TRACK_TYPE_AUDIO && g.isSupported
                    }
                }

                override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                    if (reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION) return
                    loops += 1
                    autoSilenced = true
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

    // الصوت بيتظبط من الحالتين: الكتم اليدوي، والسكوت التلقائي بعد أول لفة
    LaunchedEffect(player, muted, autoSilenced) {
        player.volume = if (muted || autoSilenced) 0f else 1f
    }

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
        if (hasAudio) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    // الضغط هنا بيكتم/بيرجّع صوت الملصق بس، ومش بيفتح المشغل الكامل
                    .clickable {
                        muted = !muted
                        if (!muted) autoSilenced = false
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(if (muted) R.drawable.ic_app_mute else R.drawable.ic_app_volume),
                    contentDescription = I18n.s(if (muted) R.string.unmute else R.string.mute),
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Chatapp",
        state = rememberWindowState(width = 1100.dp, height = 760.dp)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    App(
                        onShow = {
                            try {
                                window.isVisible = true
                                window.state = java.awt.Frame.NORMAL
                                window.toFront()
                                window.requestFocus()
                            } catch (e: Exception) { /* مش مانع */ }
                        },
                        onExit = ::exitApplication
                    )
                }
            }
        }
    }
}

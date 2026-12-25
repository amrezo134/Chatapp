import java.awt.Color as AwtColor
import java.awt.Font
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage

/**
 * إشعارات سطح المكتب: أيقونة في شريط المهام جنب الساعة، ورسالة تطلع لما حد يبعتلك وانت مش في الشات.
 * الإشعارات بتتوقف من زرار الإشعارات جوه البرنامج (وبتتحفظ على الجهاز).
 */
object Notify {
    private var tray: TrayIcon? = null

    fun init(onShow: () -> Unit, onExit: () -> Unit) {
        if (tray != null || !SystemTray.isSupported()) return
        try {
            val t = TrayIcon(icon(), "Chatapp")
            t.isImageAutoSize = true
            val menu = PopupMenu()
            val open = MenuItem("فتح Chatapp")
            open.addActionListener { onShow() }
            val quit = MenuItem("خروج")
            quit.addActionListener { onExit() }
            menu.add(open)
            menu.addSeparator()
            menu.add(quit)
            t.popupMenu = menu
            t.addActionListener { onShow() }
            SystemTray.getSystemTray().add(t)
            tray = t
        } catch (e: Exception) { /* مفيش شريط مهام (نادر على ويندوز) */ }
    }

    fun show(title: String, body: String) {
        if (!Prefs.notif()) return
        val t = tray ?: return
        try { t.displayMessage(title, body.take(120), TrayIcon.MessageType.NONE) } catch (e: Exception) { /* مش مانع */ }
    }

    fun exit() {
        tray?.let { try { SystemTray.getSystemTray().remove(it) } catch (e: Exception) { /* مش مانع */ } }
        tray = null
    }

    private fun icon(): BufferedImage {
        val img = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = AwtColor(0x2E, 0x7D, 0x32)
        g.fillRoundRect(0, 0, 32, 32, 14, 14)
        g.color = AwtColor.WHITE
        g.font = Font("Segoe UI", Font.BOLD, 19)
        val fm = g.fontMetrics
        g.drawString("C", (32 - fm.stringWidth("C")) / 2, (32 - fm.height) / 2 + fm.ascent)
        g.dispose()
        return img
    }
}

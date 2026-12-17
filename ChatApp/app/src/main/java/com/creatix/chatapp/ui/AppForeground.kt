package com.creatix.chatapp.ui

/**
 * التطبيق مفتوح في المقدمة ولا لأ.
 * لما يكون مفتوح، إشعارات الرسايل بتتوقف لأن القايمة جوه التطبيق بتتحدث لوحدها.
 * (إشعارات المكالمات مش داخلة في ده: الرنة لازم تفضل شغالة.)
 */
object AppForeground {

    @Volatile
    var isForeground: Boolean = false
        private set

    fun onStart() {
        isForeground = true
    }

    fun onStop() {
        isForeground = false
    }
}

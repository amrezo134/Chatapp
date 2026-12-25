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

    /**
     * المحادثة المفتوحة على الشاشة دلوقتي: "chat:<chatId>" أو "group:<id>" أو "global" أو "ai".
     * الإشعار بيتكتم بس للمحادثة اللي قدامه فعلًا، وأي محادثة تانية بتنبّه عادي.
     */
    @Volatile
    var activeKey: String? = null

    fun setActive(key: String) { activeKey = key }

    fun clearActive(key: String) { if (activeKey == key) activeKey = null }

    fun onStart() {
        isForeground = true
    }

    fun onStop() {
        isForeground = false
    }
}

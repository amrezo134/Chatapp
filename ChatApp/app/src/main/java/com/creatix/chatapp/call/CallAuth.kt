package com.creatix.chatapp.call

/**
 * نفس شروط قواعد فايرستور لمستند المكالمة، مكتوبة كود نقي عشان تتختبر في CI.
 * القواعد نفسها في ChatApp/firestore.rules، وأي تغيير هنا لازم يتطابق معاها.
 */
object CallAuth {

    /** حالة مستند المكالمة زي ما القواعد بتشوفها */
    data class Doc(
        val members: List<String>,
        val admitted: List<String>,
        val channel: String,
        val from: String,
        val seatExpires: Map<String, Long>,
        /** المستندات القديمة اللي اتكتبت بالنسخة المنشورة مفيهاش حقل admitted خالص */
        val admittedPresent: Boolean = true
    ) {
        /** في المستند القديم كل الأعضاء بيتعاملوا كمدخلين */
        fun admittedOrAll(): List<String> = if (admittedPresent) admitted else members
    }

    enum class Action { ADD, ADMIT_SELF, RELEASE, LEAVE, OTHER }

    /**
     * هل القواعد هتسمح بالتعديل ده؟
     * old = المستند قبل، new = المستند بعد، uid = اللي بيكتب.
     */
    fun canUpdate(uid: String, old: Doc, new: Doc, now: Long): Boolean {
        if (uid.isBlank()) return false
        if (uid !in old.members) return false
        if (new.channel != old.channel || new.from != old.from) return false
        if (new.members.size > CallSeats.MAX) return false
        if (new.admitted.size > new.members.size) return false
        return when (actionOf(old, new, uid)) {
            Action.ADD -> new.members.containsAll(old.members) && new.admitted == old.admittedOrAll()
            Action.ADMIT_SELF ->
                new.members.containsAll(old.members) &&
                    new.admitted.containsAll(old.admittedOrAll()) &&
                    new.admitted.size == old.admittedOrAll().size + 1 &&
                    uid in new.admitted &&
                    uid in old.members &&
                    uid !in old.admittedOrAll() &&
                    (old.seatExpires[uid] == null || old.seatExpires[uid]!! >= now)
            Action.RELEASE ->
                old.from == uid &&
                    new.admitted == old.admittedOrAll() &&
                    old.admittedOrAll().containsAll(new.members) &&
                    new.members.size < old.members.size
            // الخروج بنفسه مسموح لللي لسه ما دخلش بس. اللي دخل بيخرج عن طريق الـWorker
            // اللي بيشيل إذن أجورا بتاعه الأول، وبعدها بس بيشيله من المستند.
            Action.LEAVE ->
                uid !in new.members &&
                    uid !in old.admittedOrAll() &&
                    new.admitted == old.admittedOrAll() &&
                    old.members.count { it !in new.members } == 1 &&
                    new.members.count { it !in old.members } == 0
            Action.OTHER -> false
        }
    }

    private fun actionOf(old: Doc, new: Doc, uid: String): Action {
        val removed = old.members.filter { it !in new.members }
        val added = new.members.filter { it !in old.members }
        val admittedAdded = new.admitted.filter { it !in old.admittedOrAll() }
        return when {
            removed.isEmpty() && added.isNotEmpty() && admittedAdded.isEmpty() -> Action.ADD
            removed.isEmpty() && added.isEmpty() && admittedAdded == listOf(uid) -> Action.ADMIT_SELF
            added.isEmpty() && removed.isNotEmpty() && old.from == uid -> Action.RELEASE
            added.isEmpty() && removed == listOf(uid) -> Action.LEAVE
            else -> Action.OTHER
        }
    }
}

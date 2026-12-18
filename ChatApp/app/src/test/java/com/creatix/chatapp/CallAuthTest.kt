package com.creatix.chatapp

import com.creatix.chatapp.call.CallAuth
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * شروط القواعد: مين يقدر يضيف، مين يقدر يدخل نفسه، مين يقدر يفرغ مقعد، ومين يقدر يمشي.
 * الحالات اللي هنا هي اللي القواعد بتحرسها على السيرفر.
 */
class CallAuthTest {

    private val now = 1_000_000L

    private fun doc(
        members: List<String> = listOf("me", "a"),
        admitted: List<String> = listOf("me"),
        channel: String = "call_g_1",
        from: String = "me",
        seatExpires: Map<String, Long> = mapOf("a" to now + 30_000)
    ) = CallAuth.Doc(members, admitted, channel, from, seatExpires)

    @Test
    fun memberCanAddSomeoneWhileUnderTheCap() {
        val old = doc(members = listOf("me", "a"), admitted = listOf("me", "a"))
        val new = old.copy(members = listOf("me", "a", "b"))
        assertTrue(CallAuth.canUpdate("me", old, new, now))
    }

    @Test
    fun nobodyCanGrowPastSix() {
        val five = listOf("me", "a", "b", "c", "d")
        val old = doc(members = five, admitted = five)
        val new = old.copy(members = five + "f")
        assertTrue(CallAuth.canUpdate("me", old, new, now))
        val full = old.copy(members = five + "f", admitted = five + "f")
        val seventh = full.copy(members = five + "f" + "g")
        assertFalse("السابع مرفوض", CallAuth.canUpdate("me", full, seventh, now))
    }

    @Test
    fun aMemberCannotAdmitSomeoneElse() {
        val old = doc()
        val new = old.copy(admitted = listOf("me", "a"))
        assertFalse("مش من حقه يدخّل حد غيره", CallAuth.canUpdate("me", old, new, now))
    }

    @Test
    fun anInviteeAdmitsOnlyThemselvesWhileTheReservationIsLive() {
        val old = doc()
        val self = old.copy(admitted = listOf("me", "a"))
        assertTrue(CallAuth.canUpdate("a", old, self, now))
        val expired = old.copy(seatExpires = mapOf("a" to now - 1))
        assertFalse("الدعوة انتهت", CallAuth.canUpdate("a", expired, self, now))
    }

    @Test
    fun anAdmittedSeatCannotBeReleased() {
        val old = doc(members = listOf("me", "a"), admitted = listOf("me", "a"))
        val new = old.copy(members = listOf("me"))
        assertFalse("مقعد حد دخل ما يتشالش", CallAuth.canUpdate("me", old, new, now))
    }

    @Test
    fun theHostCanReleaseASeatNobodyTook() {
        val old = doc(members = listOf("me", "a"), admitted = listOf("me"), seatExpires = mapOf("a" to now - 1))
        val new = old.copy(members = listOf("me"), seatExpires = emptyMap())
        assertTrue(CallAuth.canUpdate("me", old, new, now))
    }

    @Test
    fun onlyTheHostCanRelease() {
        val old = doc(members = listOf("me", "a", "b"), admitted = listOf("me"), from = "me")
        val new = old.copy(members = listOf("me", "a"))
        assertFalse("حد تاني ما يفرغش", CallAuth.canUpdate("a", old, new, now))
    }

    @Test
    fun onlySomeoneWhoNeverJoinedCanRemoveThemselves() {
        // اللي دخل مقعده ما بيتفرغش من التطبيق: خروجه بيمر بالـWorker اللي بيشيل
        // إذن أجورا بتاعه الأول، وبعد كده بس المقعد بيتفرغ لحد جديد.
        val old = doc(members = listOf("me", "a"), admitted = listOf("me", "a"), from = "me")
        val admittedLeaving = old.copy(members = listOf("me"), admitted = listOf("me"))
        assertFalse("اللي دخل ما بيشيلش نفسه بنفسه", CallAuth.canUpdate("a", old, admittedLeaving, now))

        // اللي لسه محجوز ومردش: مفيش إذن أجورا معاه، فمقعه بيتفرغ عادي
        val reserved = doc(members = listOf("me", "a"), admitted = listOf("me"), from = "me")
        val reservedLeaving = reserved.copy(members = listOf("me"))
        assertTrue("اللي ما دخلش يقدر يمشي", CallAuth.canUpdate("a", reserved, reservedLeaving, now))

        val removingSomeoneElse = old.copy(members = listOf("a"), admitted = listOf("a"))
        assertFalse(CallAuth.canUpdate("a", old, removingSomeoneElse, now))
    }

    @Test
    fun outsidersAndChannelChangesAreRefused() {
        val old = doc()
        val added = old.copy(members = listOf("me", "a", "x"))
        assertFalse("مش عضو", CallAuth.canUpdate("x", old, added, now))
        val retargeted = old.copy(channel = "call_g_2")
        assertFalse("القناة ثابتة", CallAuth.canUpdate("me", old, retargeted, now))
        val hijacked = old.copy(from = "a")
        assertFalse("صاحب المكالمة ثابت", CallAuth.canUpdate("me", old, hijacked, now))
    }

    @Test
    fun aLegacyDocumentStillWorks() {
        // مستند من النسخة المنشورة: مفيش admitted خالص، فكله بيتعامل كأنه دخل
        val legacy = CallAuth.Doc(
            members = listOf("me", "a"),
            admitted = emptyList(),
            channel = "call_g_1",
            from = "me",
            seatExpires = emptyMap(),
            admittedPresent = false
        )
        // أول تعديل من النسخة الجديدة بيكتب admitted صريح = الأعضاء الحاليين
        val added = legacy.copy(members = listOf("me", "a", "b"), admitted = listOf("me", "a"))
        assertTrue("الإضافة على مستند قديم مسموحة", CallAuth.canUpdate("me", legacy, added, now))
        val released = legacy.copy(members = listOf("me"))
        assertFalse("مقعد قديم ما يتفرغش", CallAuth.canUpdate("me", legacy, released, now))
    }
}

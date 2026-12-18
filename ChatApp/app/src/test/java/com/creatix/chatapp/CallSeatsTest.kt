package com.creatix.chatapp

import com.creatix.chatapp.call.CallSeats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * قواعد المقاعد: السقف، الدخول، التفرغ، وتحويل المكالمة الفردية.
 * الهدف إن السادس يدخل والسابع لا، وإن مقعد حد دخل ما يتفرغش أبدًا.
 */
class CallSeatsTest {

    @Test
    fun reservationRespectsTheCap() {
        assertTrue(CallSeats.canReserve(currentMembers = 0, requested = 1))
        assertTrue(CallSeats.canReserve(currentMembers = 4, requested = 2))
        assertTrue(CallSeats.canReserve(currentMembers = 5, requested = 1))
        assertFalse("السادس نفسه ما يزيدش عن السقف", CallSeats.canReserve(currentMembers = 6, requested = 1))
        assertFalse(CallSeats.canReserve(currentMembers = 5, requested = 2))
        assertFalse(CallSeats.canReserve(currentMembers = 0, requested = 7))
    }

    @Test
    fun theSixthSeatIsReservedAndTheSeventhIsNot() {
        // خمسة معايا + دعوة واحدة = ستة: مسموح
        assertTrue(CallSeats.canReserve(currentMembers = 5, requested = 1))
        // بعد ما الحجز نجح، المستند فيه ستة: أي دعوة تانية مرفوضة
        assertFalse(CallSeats.canReserve(currentMembers = 6, requested = 1))
    }

    @Test
    fun simultaneousReservationsCannotBothWin() {
        // نحاكي معاملة متسلسلة على نفس المستند: الاتنين شافوا خمسة، واحد بس يكتب
        var members = 5
        val first = CallSeats.canReserve(members, 1)
        if (first) members += 1
        val second = CallSeats.canReserve(members, 1)
        assertTrue(first)
        assertFalse(second)
        assertEquals(6, members)
    }

    @Test
    fun admissionNeedsALiveReservation() {
        val now = 1_000_000L
        assertTrue(CallSeats.canAdmit(isMember = true, alreadyAdmitted = false, reservedUntil = now + 5_000, now = now))
        assertFalse("دعوة انتهت", CallSeats.canAdmit(true, false, now - 1, now))
        assertFalse("مش عضو", CallSeats.canAdmit(false, false, now + 5_000, now))
        assertFalse("دخل قبل كده", CallSeats.canAdmit(true, true, now + 5_000, now))
        assertTrue("مستند قديم من غير وقت", CallSeats.canAdmit(true, false, null, now))
    }

    @Test
    fun admittedSeatsAreNeverReleased() {
        val now = 1_000_000L
        val members = listOf("me", "a", "b")
        val admitted = setOf("b")
        val until = mapOf("a" to now - 10, "b" to now - 10)
        val out = CallSeats.releasable(members, admitted, listOf("a", "b"), until, now)
        assertEquals("المدخل ما يتشالش حتى لو وقته خلص", listOf("a"), out)
    }

    @Test
    fun aLiveReservationIsNotReleased() {
        val now = 1_000_000L
        val out = CallSeats.releasable(
            members = listOf("me", "a"),
            admitted = emptySet(),
            requested = listOf("a"),
            reservedUntil = mapOf("a" to now + 30_000),
            now = now
        )
        assertTrue("لسه في وقته، ما يتفرغش", out.isEmpty())
    }

    @Test
    fun admitAndReleaseCannotBothWin() {
        // نفس اللحظة: لو التفرغ سبق، المقعد اختفى والدخول يفشل
        val now = 1_000_000L
        var members = listOf("me", "a")
        var admitted = emptySet<String>()
        val until = mapOf("a" to now - 1)
        // التفرغ الأول
        val released = CallSeats.releasable(members, admitted, listOf("a"), until, now)
        members = members - released
        val admitAfterRelease = CallSeats.canAdmit(
            isMember = "a" in members,
            alreadyAdmitted = "a" in admitted,
            reservedUntil = until["a"],
            now = now
        )
        assertFalse("بعد التفرغ مفيش دخول", admitAfterRelease)

        // والعكس: الدخول الأول، فالتفرغ مرفوض
        members = listOf("me", "a")
        admitted = setOf("a")
        val releasedAfterAdmit = CallSeats.releasable(members, admitted, listOf("a"), until, now)
        assertTrue("بعد الدخول مفيش تفرغ", releasedAfterAdmit.isEmpty())
    }

    @Test
    fun legacyDocumentsTreatEveryoneAsAdmitted() {
        val members = listOf("me", "a", "b")
        assertEquals(members.toSet(), CallSeats.admittedSet(null, members, fieldMissing = true))
        assertEquals(setOf("a"), CallSeats.admittedSet(listOf("a"), members, fieldMissing = false))
    }

    @Test
    fun promotionIsBoundToTheRealCallChannel() {
        val channel = "call_" + listOf("u2", "u1").sorted().joinToString("_")
        assertEquals("call_u1_u2", channel)
        assertTrue(CallSeats.promotionChannelOk("u1", "u2", channel))
        assertTrue(CallSeats.promotionChannelOk("u2", "u1", channel))
        assertFalse("قناة حد تاني", CallSeats.promotionChannelOk("u1", "u2", "call_u1_u3"))
        assertFalse("قناة جروب مش قناة فردية", CallSeats.promotionChannelOk("u1", "u2", "call_g_abc"))
        assertFalse(CallSeats.promotionChannelOk("", "u2", channel))
    }

    @Test
    fun aSeatFreedByLeavingCanBeTakenBySomeoneNew() {
        // مقعدين: me وa دخلوا، وb لسه محجوز وما دخلش
        val members = listOf("me", "a", "b")
        val admitted = setOf("me", "a")
        val until = mapOf("b" to 0L)
        val drop = CallSeats.releasable(members, admitted, listOf("a", "b"), until, now = 10L)
        assertEquals("اللي دخل ما بيتفرغش، واللي مردش بيتفرغ", listOf("b"), drop)
        val after = members.filter { it !in drop.toSet() }
        assertTrue("مكان اللي خرج بقى فاضي لحد جديد", CallSeats.canReserve(after.size, 1))
    }

    @Test
    fun aReconnectKeepsTheSeatWhileItIsStillTheirs() {
        // اللي دخل ولسه في المكالمة: مقعده ما بيتفرغش، فلو الشبكة قطعت ورجع
        // بيلاقي مكانه زي ما هو (نفس الحساب، نفس المقعد).
        val members = listOf("me", "a", "b", "c", "d", "e")
        val admitted = members.toSet()
        assertTrue(CallSeats.releasable(members, admitted, members, mapOf("a" to 0L), now = 10L).isEmpty())
        assertFalse("المكالمة كاملة، فمفيش مكان لحد جديد", CallSeats.canReserve(members.size, 1))
    }

    @Test
    fun theParticipantIsNamedByTheAccountBehindTheAgoraId() {
        // كشف المقاعد: رقم أجورا ← حساب Firebase
        val seats = mapOf(11 to "acc-a", 22 to "acc-b")
        assertEquals("acc-a", CallSeats.participantUid(11, seats))
        assertEquals("acc-b", CallSeats.participantUid(22, seats))
        // رقم مش في الكشف (مكالمة فردية أو مكالمة قديمة): بنرجع الرقم زي الأول
        assertEquals("99", CallSeats.participantUid(99, seats))
        assertEquals("99", CallSeats.participantUid(99, emptyMap()))
    }

    @Test
    fun aRosterRefreshMovesParticipantsOntoTheirAccounts() {
        // قبل التحديث: واحد مسجل برقم أجورا (دخل القناة قبل ما نعرف صاحبه)، وواحد بحسابه
        val before = mapOf("12345" to 12345, "acc-a" to 11)
        val seats = mapOf(12345 to "acc-b", 11 to "acc-a")
        assertEquals(mapOf("12345" to "acc-b", "acc-a" to "acc-a"), CallSeats.rekey(before, seats))
        // كشف فاضي (مكالمة فردية): محدش بيتحرك من مكانه
        assertEquals(mapOf("12345" to "12345"), CallSeats.rekey(mapOf("12345" to 12345), emptyMap()))
        // مشارك لسه من غير رقم أجورا بيفضل على مفتاحه
        assertEquals(mapOf("acc-a" to "acc-a"), CallSeats.rekey(mapOf("acc-a" to 0), seats))
    }
}

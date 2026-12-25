package com.creatix.chatapp

import com.creatix.chatapp.util.ChatListOrder
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ترتيب المحادثات: الأحدث فوق، المثبت الأول، والأقسام (المجتمعات) بترتيب أحدث رسالة فيها.
 */
class ChatListOrderTest {

    private data class Row(
        val key: String,
        val pinned: Boolean,
        val ts: Long,
        val section: String = "",
        val sectionTs: Long = 0L
    )

    private fun order(rows: List<Row>): List<String> {
        val cmp = ChatListOrder.comparator<Row>({ it.key }, { it.pinned }, { it.ts })
        return rows.sortedWith(cmp).map { it.key }
    }

    private fun sectioned(rows: List<Row>): List<String> {
        val cmp = ChatListOrder.sectionedComparator<Row>(
            keyOf = { it.key },
            sectionOf = { it.section },
            sectionActivity = { it.sectionTs },
            isPinned = { it.pinned },
            lastActivity = { it.ts }
        )
        return rows.sortedWith(cmp).map { it.key }
    }

    @Test
    fun newestMessageComesFirst() {
        val rows = listOf(
            Row("chat:old", false, 1_000L),
            Row("chat:new", false, 9_000L),
            Row("chat:mid", false, 5_000L)
        )
        assertEquals(listOf("chat:new", "chat:mid", "chat:old"), order(rows))
    }

    @Test
    fun groupWithNewerMessageBeatsDirectChat() {
        val rows = listOf(
            Row("chat:ahmed", false, 8_000L),
            Row("cg_team", false, 12_000L)
        )
        assertEquals(listOf("cg_team", "chat:ahmed"), order(rows))
    }

    @Test
    fun pinnedStaysAboveEvenIfOlder() {
        val rows = listOf(
            Row("chat:new", false, 9_000L),
            Row("chat:pinned", true, 1_000L)
        )
        assertEquals(listOf("chat:pinned", "chat:new"), order(rows))
    }

    @Test
    fun chatsWithNoMessagesGoToTheBottomAndTieBreakByKey() {
        val rows = listOf(
            Row("chat:zzz", false, 0L),
            Row("chat:aaa", false, 0L),
            Row("chat:has", false, 500L)
        )
        assertEquals(listOf("chat:has", "chat:aaa", "chat:zzz"), order(rows))
    }

    @Test
    fun equalTimestampsOrderIsStableRegardlessOfInputOrder() {
        val a = listOf(Row("chat:b", false, 7_000L), Row("chat:a", false, 7_000L))
        val b = listOf(Row("chat:a", false, 7_000L), Row("chat:b", false, 7_000L))
        assertEquals(order(a), order(b))
        assertEquals(listOf("chat:a", "chat:b"), order(a))
    }

    @Test
    fun communityWithFreshestMessageComesFirst() {
        val rows = listOf(
            Row("cg_a1", false, 1_000L, "شغل", 5_000L),
            Row("cg_b1", false, 4_500L, "عيلة", 4_500L),
            Row("cg_a2", false, 3_000L, "شغل", 5_000L)
        )
        // قسم "شغل" فيه أحدث رسالة (٤٥٠٠ في b1 بس القسم كله أحدث؟) — b1 عند ٤٥٠٠، و"شغل" أحدث وقت فيها ٥٠٠٠
        assertEquals(listOf("cg_a2", "cg_a1", "cg_b1"), sectioned(rows))
    }

    @Test
    fun aNewGroupMessageRaisesItsSection() {
        val before = listOf(
            Row("cg_work", false, 1_000L, "شغل", 1_000L),
            Row("cg_family", false, 9_000L, "عيلة", 9_000L)
        )
        assertEquals(listOf("cg_family", "cg_work"), sectioned(before))
        // نفس الجروبين بعد ما وصلت رسالة في "شغل"
        val after = listOf(
            Row("cg_work", false, 20_000L, "شغل", 20_000L),
            Row("cg_family", false, 9_000L, "عيلة", 9_000L)
        )
        assertEquals(listOf("cg_work", "cg_family"), sectioned(after))
    }

    @Test
    fun pinnedGroupStaysFirstInsideItsSectionOnly() {
        val rows = listOf(
            Row("cg_work_new", false, 8_000L, "شغل", 8_000L),
            Row("cg_work_pin", true, 1_000L, "شغل", 8_000L),
            Row("cg_family", false, 9_000L, "عيلة", 9_000L)
        )
        // "عيلة" أحدث فقسمها فوق، وجوه "شغل" المثبت قبل الأحدث
        assertEquals(listOf("cg_family", "cg_work_pin", "cg_work_new"), sectioned(rows))
    }
}

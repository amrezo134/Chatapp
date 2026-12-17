package com.creatix.chatapp

import com.creatix.chatapp.util.ChatListOrder
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ترتيب المحادثات: الأحدث فوق، المثبت الأول، والوقت المتساوي بيتكسر بمفتاح ثابت.
 */
class ChatListOrderTest {

    private data class Row(val key: String, val pinned: Boolean, val ts: Long)

    private fun order(rows: List<Row>): List<String> {
        val cmp = ChatListOrder.comparator<Row>({ it.key }, { it.pinned }, { it.ts })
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
}

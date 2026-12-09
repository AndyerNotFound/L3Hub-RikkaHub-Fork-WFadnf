package me.rerere.rikkahub.data.ai.subagent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.uuid.Uuid

class SubAgentResultStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun store() = SubAgentResultStore(temp.root, Dispatchers.IO)
    private fun result(round: Int, text: String) = "Sub-agent finished round $round.\n$text"

    @Test
    fun `newer undelivered round replaces the previous round for that child`() = runTest {
        val store = store()
        val parent = Uuid.random()
        val child = Uuid.random()

        store.append(parent, child, result(1, "第一轮"), round = 1)
        store.append(parent, child, result(2, "第二轮"), round = 2)

        assertEquals(listOf(result(2, "第二轮")), store.peekDeliverable(parent).texts)
        assertEquals(result(2, "第二轮"), store.take(parent, child))
        assertNull(store.take(parent, child))
    }

    @Test
    fun `older claimed round cannot overwrite a newer undelivered round`() = runTest {
        val store = store()
        val parent = Uuid.random()
        val child = Uuid.random()

        store.append(parent, child, result(3, "新结果"), round = 3)
        store.append(parent, child, result(2, "迟到的旧认领"), round = 2)

        assertEquals(listOf(result(3, "新结果")), store.peekDeliverable(parent).texts)
    }

    @Test
    fun `different children keep independent pending results`() = runTest {
        val store = store()
        val parent = Uuid.random()
        val first = Uuid.random()
        val second = Uuid.random()

        store.append(parent, first, result(1, "甲"), round = 1)
        store.append(parent, second, result(1, "乙"), round = 1)
        store.append(parent, first, result(2, "甲的新结果"), round = 2)

        assertEquals(listOf(result(1, "乙"), result(2, "甲的新结果")), store.peekDeliverable(parent).texts)
    }

    @Test
    fun `commit snapshot keeps a replacement that arrives during delivery`() = runTest {
        val store = store()
        val parent = Uuid.random()
        val child = Uuid.random()
        store.append(parent, child, result(1, "旧结果"), round = 1)

        val batch = store.peekDeliverable(parent)
        store.append(parent, child, result(2, "新结果"), round = 2)
        store.commit(parent, batch)

        assertEquals(listOf(result(2, "新结果")), store.peekDeliverable(parent).texts)
    }

    @Test
    fun `commit removes delivered entries and preserves other children`() = runTest {
        val store = store()
        val parent = Uuid.random()
        val delivered = Uuid.random()
        val later = Uuid.random()
        store.append(parent, delivered, result(1, "送达"), round = 1)

        val batch = store.peekDeliverable(parent)
        store.append(parent, later, result(1, "投递期间到达"), round = 1)
        store.commit(parent, batch)

        assertEquals(listOf(result(1, "投递期间到达")), store.peekDeliverable(parent).texts)
    }

    @Test
    fun `eligible children restrict automatic delivery`() = runTest {
        val store = store()
        val parent = Uuid.random()
        val completed = Uuid.random()
        val running = Uuid.random()
        store.append(parent, completed, result(1, "已完成"), round = 1)
        store.append(parent, running, result(1, "旧结果但任务正在续跑"), round = 1)

        assertEquals(
            listOf(result(1, "已完成")),
            store.peekDeliverable(parent, setOf(completed)).texts,
        )
    }

    @Test
    fun `taking a result clears only that child`() = runTest {
        val store = store()
        val parent = Uuid.random()
        val first = Uuid.random()
        val second = Uuid.random()
        store.append(parent, first, result(1, "甲"), round = 1)
        store.append(parent, second, result(1, "乙"), round = 1)

        assertEquals(result(1, "甲"), store.take(parent, first))
        assertEquals(listOf(result(1, "乙")), store.peekDeliverable(parent).texts)
    }

    @Test
    fun `old files without rounds and entry ids remain readable and normalize duplicates`() = runTest {
        val parent = Uuid.random()
        val child = Uuid.random()
        File(temp.root, "$parent.json").writeText(
            """{"results":["Sub-agent finished round 1. old","Sub-agent finished round 2. latest"],"conversationIds":["$child","$child"],"holds":{"$child":4}}"""
        )

        assertEquals(listOf("Sub-agent finished round 2. latest"), store().peekDeliverable(parent).texts)
    }

    @Test
    fun `legacy anonymous results stay readable`() = runTest {
        val store = store()
        val parent = Uuid.random()
        File(temp.root, "$parent.json").writeText("""{"results":["老格式结果"]}""")

        assertEquals(listOf("老格式结果"), store.peekDeliverable(parent).texts)
    }

    @Test
    fun `committing final result deletes the queue file`() = runTest {
        val store = store()
        val parent = Uuid.random()
        store.append(parent, Uuid.random(), result(1, "唯一一份"), round = 1)

        store.commit(parent, store.peekDeliverable(parent))

        assertTrue(store.peekDeliverable(parent).texts.isEmpty())
        assertFalse(File(temp.root, "$parent.json").exists())
    }

    @Test
    fun `listAll only reports parents with pending results`() = runTest {
        val store = store()
        val kept = Uuid.random()
        val emptied = Uuid.random()
        store.append(kept, Uuid.random(), result(1, "还在"), round = 1)
        store.append(emptied, Uuid.random(), result(1, "已投递"), round = 1)
        store.commit(emptied, store.peekDeliverable(emptied))

        assertEquals(setOf(kept), store.listAll().toSet())
    }
}

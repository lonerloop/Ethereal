package com.music.etherealv2

import com.music.etherealv2.data.sources.module.QuickJsExecutor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleEngineEvictionTest {
    private fun victims(
        order: List<String>,
        busy: Map<String, Int>,
        excess: Int,
    ) = QuickJsExecutor.evictionVictims(
        lruOrder = order,
        inUse = { busy[it] ?: 0 },
        excess = excess,
    )

    @Test
    fun `the least recently used idle module goes first`() {
        assertEquals(listOf("a"), victims(listOf("a", "b", "c"), emptyMap(), 1))
    }

    @Test
    fun `a module serving a call is never closed`() {
        assertEquals(listOf("b"), victims(listOf("a", "b", "c"), mapOf("a" to 1), 1))
    }

    @Test
    fun `a fully busy cache closes nothing rather than the oldest thing it has`() {
        val order = listOf("a", "b", "c")

        assertEquals(emptyList<String>(), victims(order, mapOf("a" to 1, "b" to 3, "c" to 1), 1))
    }

    @Test
    fun `two slots are filled from two idle modules in LRU order`() {
        assertEquals(
            listOf("b", "c"),
            victims(listOf("a", "b", "c", "d"), mapOf("a" to 1), 2),
        )
    }

    @Test
    fun `only as many victims are returned as are idle`() {
        assertEquals(listOf("c"), victims(listOf("a", "b", "c"), mapOf("a" to 1, "b" to 2), 3))
    }

    @Test
    fun `asking for no room closes nothing`() {
        assertTrue(victims(listOf("a"), emptyMap(), 0).isEmpty())
    }
}

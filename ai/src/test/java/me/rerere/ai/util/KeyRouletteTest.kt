package me.rerere.ai.util

import me.rerere.ai.provider.ProviderSetting
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyRouletteTest {
    @Test
    fun `disabled keys are never picked`() {
        val roulette = KeyRoulette.default()
        val keys = "sk-a\nsk-b\nsk-c"
        val picked = buildSet {
            repeat(200) { add(roulette.next(keys, "provider", listOf("sk-b"))) }
        }
        assertEquals(setOf("sk-a", "sk-c"), picked)
    }

    @Test
    fun `disabling every key falls back to the raw text instead of sending nothing`() {
        val roulette = KeyRoulette.default()
        // 全部停用时 splitKey 为空，沿用原行为把原文发出去——由上游报鉴权失败，
        // 比在这里悄悄拼出一个空 Bearer 更容易排查
        assertEquals("sk-a", roulette.next("sk-a", "provider", listOf("sk-a")))
    }

    @Test
    fun `the provider setting overload passes its own disabled list`() {
        val roulette = KeyRoulette.default()
        val setting = ProviderSetting.OpenAI(
            apiKey = "sk-a\nsk-b",
            disabledApiKeys = listOf("sk-a"),
        )
        val picked = buildSet { repeat(100) { add(roulette.next(setting)) } }
        assertEquals(setOf("sk-b"), picked)
    }

    @Test
    fun `a single enabled key is always chosen`() {
        val roulette = KeyRoulette.default()
        val setting = ProviderSetting.OpenAI(
            apiKey = "sk-a\nsk-b",
            disabledApiKeys = listOf("sk-b"),
        )
        repeat(20) { assertEquals("sk-a", roulette.next(setting)) }
    }
}

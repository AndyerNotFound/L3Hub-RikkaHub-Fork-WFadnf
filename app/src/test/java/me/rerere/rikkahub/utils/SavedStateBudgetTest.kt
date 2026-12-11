package me.rerere.rikkahub.utils

import android.app.Application
import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 闸门要验两件事：摘得动，且只摘该摘的。
 *
 * Bundle 的形状照着这次崩溃现场的 stats 搭：外面一层 lifecycle registry，
 * 里面 activity-result / ViewModel / Compose saveable 三块。
 *
 * 体积一律用 `measure = estimateSize` 注入。Robolectric 的 Parcel 只是个壳，
 * 量出来的字节数不作数；真机上那一趟由 `SavedStateBudget` 默认的 parcel 测量负责，
 * 单元测试钉的是「决策对了、结构没被破坏」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SavedStateBudgetTest {

    private val frameworkKey = "android:support:activity-result"
    private val lifecycleKey = "androidx.lifecycle.BundlableSavedStateRegistry.key"
    private val composeKey = "SaveableStateRegistry:-1"
    private val limit = 700 * 1024

    private val estimate: (Bundle) -> Int = { SavedStateBudget.estimateSize(it) }

    /** 一条 300,000 字的串，装进 Parcel 约 600KB；两条就是这次现场的 1.27MB 量级 */
    private fun bigText(seed: Char) = seed.toString().repeat(300_000)

    private fun crashShaped(): Bundle = Bundle().apply {
        putBundle(
            lifecycleKey,
            Bundle().apply {
                putBundle(frameworkKey, Bundle().apply { putString("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS", "x") })
                putBundle("RootRetainedComponent", Bundle().apply { putInt("STATE_KEEPER_INDEX", 12) })
                putBundle(
                    composeKey,
                    Bundle().apply {
                        putString("SaveableStateRegistry#0", bigText('x'))
                        putString("SaveableStateRegistry#1", bigText('y'))
                        putBoolean("SaveableStateRegistry#2", true)
                    },
                )
            },
        )
    }

    private fun composeRegistry(bundle: Bundle): Bundle =
        bundle.getBundle(lifecycleKey)!!.getBundle(composeKey)!!

    @Test
    fun `oversized saved state is trimmed to budget without touching framework keys`() {
        val outState = crashShaped()

        val dropped = SavedStateBudget.trim(outState, limitBytes = limit, measure = estimate)

        assertTrue("应该摘掉东西", dropped.isNotEmpty())
        // 最大的那条先走；摘一条就够落地，另一条留着——不是一刀切清空
        assertNull(composeRegistry(outState).getString("SaveableStateRegistry#0"))
        assertNotNull(composeRegistry(outState).getString("SaveableStateRegistry#1"))
        // 框架自己的账本原样还在，否则 activity-result 恢复会塌
        val lifecycle = outState.getBundle(lifecycleKey)!!
        assertNotNull(lifecycle.getBundle(frameworkKey))
        assertEquals(12, lifecycle.getBundle("RootRetainedComponent")!!.getInt("STATE_KEEPER_INDEX"))
        // 摘完确实落回预算内
        assertTrue(SavedStateBudget.estimateSize(outState) <= limit)
    }

    @Test
    fun `small saved state never even measures`() {
        val outState = Bundle().apply {
            putBundle(
                lifecycleKey,
                Bundle().apply {
                    putBundle(composeKey, Bundle().apply { putString("SaveableStateRegistry#0", "草稿") })
                },
            )
        }

        // measure 直接抛：小包本来就不该走到量体积那一步
        val dropped = SavedStateBudget.trim(
            outState,
            limitBytes = limit,
            measure = { error("预算内不该量体积") },
        )

        assertTrue(dropped.isEmpty())
        assertEquals("草稿", composeRegistry(outState).getString("SaveableStateRegistry#0"))
    }

    @Test
    fun `tight budget keeps trimming until it fits`() {
        val outState = crashShaped()

        val dropped = SavedStateBudget.trim(outState, limitBytes = 64 * 1024, measure = estimate)

        // 64KB 连一条 600KB 都放不下：两条都摘，布尔留着
        assertEquals(2, dropped.size)
        assertTrue(composeRegistry(outState).getBoolean("SaveableStateRegistry#2"))
    }
}

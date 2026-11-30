package me.rerere.rikkahub.ui.pages.chat

import android.app.Dialog
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.savedstate.compose.LocalSavedStateRegistryOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.views.chat.NativeComposeHost
import me.rerere.rikkahub.ui.views.chat.NativeNicknameSheet
import me.rerere.ui.toast.ToasterState
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 侧栏那几段 Compose 的挂载契约。
 *
 * <p>这一层原来只搬 ViewTree owner，没有把宿主的组合交出去。`ComposeView` 于是退到
 * 窗口 recomposer 起一段独立组合，`LocalToaster` 这类应用下发的 provider 一个都没有 ——
 * 昵称弹层里的头像一进组合就抛 `IllegalStateException: Not provided`。
 *
 * <p>两条用例分别钉住「外来窗口里能读到宿主的 local」与「弹层关掉时组合被收掉」。
 */
@RunWith(AndroidJUnit4::class)
class NativeComposeHostTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    /** 弹层/PopupWindow 这类外来窗口里的 ComposeView 必须继承宿主那一段组合。 */
    @Test
    fun composeViewInForeignWindowInheritsHostLocals() {
        val hostToaster = AtomicReference<ToasterState?>()
        val env = AtomicReference<NativeComposeHost.Env?>()
        val seenToaster = AtomicReference<ToasterState?>()

        composeRule.setContent {
            val toaster = rememberToasterState()
            val parentComposition = rememberCompositionContext()
            val lifecycleOwner = LocalLifecycleOwner.current
            val savedStateOwner = LocalSavedStateRegistryOwner.current
            val viewModelStoreOwner = LocalViewModelStoreOwner.current
            // 组合期间只写引用、不写 snapshot state：这里要的是「当前那一份」，不需要观察
            SideEffect {
                hostToaster.set(toaster)
                env.set(
                    NativeComposeHost.Env(
                        parentComposition,
                        lifecycleOwner,
                        savedStateOwner,
                        viewModelStoreOwner,
                    )
                )
            }
        }
        composeRule.waitForIdle()

        // 另起一个窗口，模拟昵称弹层：它既不在 Activity 的视图树下，也不在 AndroidView 里
        val container = AtomicReference<ViewGroup?>()
        val dialog = composeRule.runOnUiThread {
            Dialog(composeRule.activity).apply {
                val frame = FrameLayout(composeRule.activity)
                setContentView(frame)
                container.set(frame)
                show()
            }
        }

        composeRule.runOnUiThread {
            NativeComposeHost.mount(container.get()!!, env.get()!!) { view ->
                view.setContent { seenToaster.set(LocalToaster.current) }
            }
        }
        composeRule.waitUntil(5_000) { seenToaster.get() != null }

        composeRule.runOnIdle {
            // 读到的必须是宿主那一份实例，不能是别处新起的一份
            assertSame(hostToaster.get(), seenToaster.get())
        }
        composeRule.runOnUiThread { dialog.dismiss() }
    }

    /** 昵称弹层关掉时，头像那一段组合跟着销毁，容器不留下死视图。 */
    @Test
    fun nicknameSheetReleasesAvatarCompositionOnDismiss() {
        val env = AtomicReference<NativeComposeHost.Env?>()
        val slot = AtomicReference<ViewGroup?>()
        val avatarView = AtomicReference<ComposeView?>()
        val composed = AtomicBoolean(false)

        composeRule.setContent {
            val parentComposition = rememberCompositionContext()
            val lifecycleOwner = LocalLifecycleOwner.current
            val savedStateOwner = LocalSavedStateRegistryOwner.current
            val viewModelStoreOwner = LocalViewModelStoreOwner.current
            SideEffect {
                env.set(
                    NativeComposeHost.Env(
                        parentComposition,
                        lifecycleOwner,
                        savedStateOwner,
                        viewModelStoreOwner,
                    )
                )
            }
        }
        composeRule.waitForIdle()

        // View 体系要 Material 主题；Activity 本身故意不带
        val themed = ContextThemeWrapper(composeRule.activity, R.style.Theme_L3Hub_NativeChat)
        val sheet = composeRule.runOnUiThread {
            NativeNicknameSheet(themed).apply {
                setAvatarBinder { container ->
                    slot.set(container)
                    avatarView.set(
                        NativeComposeHost.mount(container, env.get()!!) { view ->
                            view.setContent { composed.set(true) }
                        }
                    )
                }
            }
        }

        composeRule.runOnUiThread { sheet.show("Neko") }
        composeRule.waitUntil(5_000) { composed.get() }
        composeRule.runOnIdle {
            assertTrue(sheet.isShowing)
            assertEquals(1, slot.get()!!.childCount)
            assertTrue(avatarView.get()!!.hasComposition)
        }

        composeRule.runOnUiThread { sheet.dismiss() }
        composeRule.runOnIdle {
            assertFalse(sheet.isShowing)
            assertEquals(0, slot.get()!!.childCount)
            assertFalse(avatarView.get()!!.hasComposition)
        }
    }
}

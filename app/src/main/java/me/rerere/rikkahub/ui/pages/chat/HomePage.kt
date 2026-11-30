package me.rerere.rikkahub.ui.pages.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.ChatFontFamily
import me.rerere.rikkahub.data.datastore.applyDisplaySettingEdit
import me.rerere.rikkahub.ui.activity.SettingsActivity
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.CustomFontMimeTypes
import me.rerere.rikkahub.ui.theme.importCustomChatFont
import me.rerere.rikkahub.ui.theme.resolveCustomFontFiles
import me.rerere.rikkahub.ui.theme.withImportedChatFont
import me.rerere.rikkahub.ui.views.chat.NativeHomeTitleBar
import me.rerere.rikkahub.ui.views.chat.NativeHomeTitleSheet
import me.rerere.rikkahub.ui.views.chat.rememberNativeChatContext
import me.rerere.rikkahub.ui.views.chat.nativeChatTheme
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import kotlin.uuid.Uuid

/**
 * 首页概览整页，整条历史的栈根。
 *
 * 它先是 ModalNavigationDrawer 里的抽屉，后来变成历史里的一页，但一直带着
 * 「入口不是一层」的旧身份 —— 从它往里走会把它弹掉，返回也回不到它。
 * 现在是真正的目的地：它是栈根，从它点开的会话是往上一页，返回落回这里。
 *
 * 内容由 [NativeHomeHost] 提供：布局本体是 Java View（外壳、快捷入口、文件夹条、
 * 底部按钮、会话列表），图标与几块需要 koin 的组件用 ComposeView 嵌进去。
 *
 * 顶栏没有返回按钮：返回靠系统手势与返回键，由 NavScaffold 统一注册的那一个处理。
 * 那个位置留给标题 —— 它是一颗左对齐的 Label button，点开底部弹层改两件事：
 * 标题文案（24 字上限）与它的字体（复用「聊天字体」那四档）。
 *
 * @param fromChatId 从哪个会话回到首页的，只用于会话行高亮；冷启动时为 null。
 */
@Composable
fun HomePage(fromChatId: Uuid?) {
    val listVm: ConversationListVM = koinViewModel()
    val settings = LocalSettings.current
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current

    val themedContext = rememberNativeChatContext()
    val theme = nativeChatTheme()
    val appContext = LocalContext.current
    // 首页的入口全部落在这条逻辑栈上：点一行 = 入栈一页会话，返回回到首页。
    // 不再各自 startActivity —— 那样首页进不了历史，返回直接退出应用。
    val navController = LocalNavController.current

    // 标题文案：存进设置，空串表示没改过
    val savedTitle = settings.displaySetting.homeTitle
    val defaultTitle = stringResource(R.string.home_page_overview_title)
    val title = savedTitle.ifBlank { defaultTitle }
    // 标题字体直接复用「聊天字体」那一档 —— 两边必须是同一个值，
    // 否则用户在设置里改了字体、标题却不跟着动，就成了两套设置
    val fontKey = settings.displaySetting.chatFontFamily.name
    // 自定义字体的绝对路径（按回退顺序）。View 侧要 Typeface，得自己拿文件；
    // 「哪些文件算有效」的判断与 Compose 侧共用同一个函数，别让两处判断分叉。
    // 只认字体相关的三个字段：整份 displaySetting 里改别的东西（比如气泡透明度）
    // 不该让这里重读一遍文件
    val customFontFiles = remember(
        settings.displaySetting.chatFontFamily,
        settings.displaySetting.chatCustomFontPath,
        settings.displaySetting.chatCustomFontPaths,
    ) {
        settings.displaySetting.resolveCustomFontFiles(appContext).map { it.absolutePath }
    }

    // 弹层里选「自定义」但一款字体都没导入时，从这儿拉起系统文件选择器。
    // 导入逻辑与设置页「聊天字体」共用同一份（importCustomChatFont / withImportedChatFont），
    // 弹层自己只负责把「还没有字体」这件事喊出来 —— 两边各写一份的话，
    // 迟早变成「设置页能导入、弹层只会弹一句提示」
    val importSuccessMsg = stringResource(R.string.setting_display_page_custom_font_import_success)
    val importFailedMsg = stringResource(R.string.setting_display_page_custom_font_import_failed)
    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    importCustomChatFont(appContext, uri)
                }
            }.onSuccess { importedFont ->
                listVm.updateSettings { latest ->
                    latest.applyDisplaySettingEdit { withImportedChatFont(importedFont) }
                }
                toaster.show(importSuccessMsg, type = ToastType.Success)
            }.onFailure { error ->
                toaster.show(importFailedMsg.format(error.message.orEmpty()), type = ToastType.Error)
            }
        }
    }

    val sheetHolder = remember(themedContext) { HomeTitleSheetHolder() }
    DisposableEffect(themedContext) {
        onDispose { sheetHolder.sheet?.dismiss() }
    }

    // 返回键交给窗口默认行为，不自己吃掉。
    //
    // 原来这里是 BackHandler { popBackStack() }：它在窗口栈底时会 finish()，
    // 结果是「关掉侧栏窗口」，但由 Compose 直接触发，绕过了 Activity 的
    // 返回转场 —— 退回去那一下没有任何动画，只有一帧硬切。
    //
    // 不拦的话，系统返回会走 Activity 默认路径
    // （onBackPressed → finishAfterTransition + returnTransition），
    // 转场才有地方播。栈里还有下钻页时也不需要这里管：
    // 那个由 RootComponent 的 BackHandler 接（NavScaffold 里统一注册）。

    Scaffold(
        topBar = {
            key(themedContext) {
                AndroidView(
                    // 顶栏槽里的 insets 得自己让。
                    //
                    // Scaffold 只在「没有 topBar」时才把顶部 inset 交给 content；
                    // 有 topBar 时它认定 topBar 自己会让（见 Scaffold.kt：
                    // top = if (topBarPlaceables.isEmpty()) insets.calculateTopPadding()
                    //       else topBarHeight）。M3 的 TopAppBar 确实会让 ——
                    // 而这颗是 Java View，它只会按自己那 48dp 的高度画，
                    // 所以标题正好压在状态栏底下。
                    //
                    // 让多少：直接用 TopAppBarDefaults.windowInsets。
                    // 那正是原来那颗 TopAppBar 自己会让的一份（systemBars 的顶边 + 左右），
                    // 换掉控件但不能换掉这笔账 —— 用 safeDrawing 会把输入法也算进来，
                    // 而这一页没有输入框，多算的那一截只是把标题往上顶。
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(TopAppBarDefaults.windowInsets),
                    factory = {
                        // 弹层跟着侧栏走：同一份主题 Context，颜色才一致
                        val sheet = NativeHomeTitleSheet(themedContext).apply {
                            setTheme(theme)
                            setCustomFontFiles(customFontFiles)
                            setListener(object : NativeHomeTitleSheet.Listener {
                                // 参数名避开外层的 title / fontKey：
                                // 同名遮蔽能编过，但读的人得回头数一遍才敢确定指的是哪个
                                override fun onSave(newTitle: String, newFontKey: String) {
                                    val family = ChatFontFamily.entries
                                        .firstOrNull { it.name == newFontKey }
                                        ?: ChatFontFamily.DEFAULT
                                    scope.launch {
                                        listVm.updateSettings {
                                            it.copy(
                                                displaySetting = it.displaySetting.copy(
                                                    homeTitle = newTitle,
                                                    chatFontFamily = family,
                                                )
                                            )
                                        }
                                    }
                                }

                                override fun onPickCustomFont() {
                                    // 还没导入过字体：直接拉起系统选择器。导入与合并逻辑
                                    // 跟设置页「聊天字体」共用一份，这里只是另一个入口。
                                    // 用户取消也不要紧 —— 弹层保存时会把「选了 CUSTOM
                                    // 但没有字体」回落成默认，不会写进一个空字体设置
                                    fontPickerLauncher.launch(CustomFontMimeTypes)
                                }
                            })
                        }
                        sheetHolder.sheet = sheet

                        NativeHomeTitleBar(themedContext).apply {
                            setTheme(theme)
                            setTitle(title)
                            setFontFamily(fontKey, customFontFiles)
                        }
                    },
                    update = { bar ->
                        bar.setTheme(theme)
                        bar.setTitle(title)
                        bar.setFontFamily(fontKey, customFontFiles)
                        // 点标题时弹层要拿「当前」的标题与字体做初值。
                        // 这个 listener 每帧重设，所以它捕获的 title / fontKey
                        // 永远是最新的 —— 放在 factory 里就只在建视图那一刻捕获一次，
                        // 用户改完标题再点开，输入框里还是旧的。
                        bar.setListener(object : NativeHomeTitleBar.Listener {
                            override fun onTitleClick() {
                                sheetHolder.sheet?.show(title, fontKey)
                            }
                        })
                        sheetHolder.sheet?.setTheme(theme)
                        sheetHolder.sheet?.setCustomFontFiles(customFontFiles)
                    },
                )
            }
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        NativeHomeHost(
            listVm = listVm,
            currentConversationId = fromChatId,
            // 新会话：换掉栈底那一页，侧边栏跟着退场
            // 新会话：首页是逻辑栈的根，这里是一次真正的入栈 ——
            // 从会话返回落在首页，而不是退出应用。连续点「新对话」不会叠空会话，
            // 那是 AppNavigator 里 Screen.Chat 那条规则管的事
            onNewChat = {
                navController.navigate(Screen.Chat(id = Uuid.random().toString()))
            },
            // 备份卡与助手选择器里的「设置」也走同一个窗口。
            // 它们没有可以当锚点的按钮，退化成普通的窗口进场
            onOpenSettings = { SettingsActivity.launch(appContext) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        )
    }
}

/**
 * 顶栏弹层的持有者。
 *
 * 用普通对象而不是 MutableState：它在 AndroidView 的 factory 里被赋值，
 * 而 factory 是在组合期间跑的，往 snapshot state 里写会白白触发一轮重组。
 */
private class HomeTitleSheetHolder {
    var sheet: NativeHomeTitleSheet? = null
}

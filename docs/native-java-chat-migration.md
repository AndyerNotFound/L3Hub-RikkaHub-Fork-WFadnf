# Java/XML 聊天界面渐进迁移（第一批）

## 设计与回滚基线

- 设计来源：用户的 Neko Chat Demo，目录 `~/WorkSpace/DbWctbWrcDAv7Mww`，参考提交 `0d4c75d`。
- 迁移前 L3Hub 基线：`b9f996fa6d6dc2c452cd590e6499ea232a878a5b`。
- 工作分支：`feat/native-java-chat`。
- Demo 的 MIT 许可完整保留于 [`licenses/neko-chat-demo-MIT.txt`](licenses/neko-chat-demo-MIT.txt)，并以同样内容放入 `app/src/main/assets/licenses/neko-chat-demo-MIT.txt`，随 APK 保留。
- 不搬 Demo 的 Activity、包名、签名、假回复、假录音、假模型、固定用量或固定任务数据。

这一批采用 **Java/XML View + Kotlin 薄桥 + 既有 Compose 富内容**，不是重新用 Compose 仿写整个 Demo，也不是把 Kotlin 业务层一次性翻成 Java。

## 输入卡的两套外观（参考 Operit）

竖屏原生输入卡有两套布局，设置 → 偏好设置 → 显示 → **输入框样式** 里切换，取值存在
`DisplaySetting.inputStyle`（`InputStyle.CLASSIC` / `InputStyle.AGENT`，默认 `AGENT`）：

| 样式 | 布局 | 形态 |
| --- | --- | --- |
| `agent` | `l3_native_chat_composer.xml` | 两行卡片：第一行输入框（全屏入口浮在框内右侧），第二行左侧模型胶囊 + 右侧按钮组（插话 / 语音 / 快捷 / 附件 / 发送） |
| `classic` | `l3_native_chat_composer_classic.xml` | 一行窄条：带 1dp 描边的输入框（框内是模型入口、文字、语音、全屏）+ 附件圆钮 + 发送圆钮，没有外层卡片 |

两套的差别只落在外观与容器上，行为完全共用：

- 文字与选区仍以 `ChatInputState.textContent` 为唯一真相，`bindText` 双向同步；
- 发送 / 停止 / 长按不回答 / 插话 / ASR / 附件 / 全屏 / 快捷消息都调同一组 `Listener` 回调；
- classic 一行放不下第四颗按钮，**快捷消息挂在附件圆钮的长按**上（短按仍是文件面板）；
- classic 的输入框描边随「框里有没有字」在 `outline 72%` 与 `outline` 之间切换，
  底色与描边由 `NativeChatComposer#applyClassicBox` 用 `GradientDrawable` 画（运行期调色板只有 Java 侧拿得到）；
- 切换样式时宿主按 `key(themedContext, composerStyle)` 重建视图 —— 两套控件树不同，原地改可见性拼不出来。

横屏三栏仍走 Compose 输入区，不读这一项。

## 已接入范围

| 区域 | 实现 | 数据与操作来源 |
| --- | --- | --- |
| 竖屏 56dp 顶栏、48dp 固定四标签 | `NativeChatHeader.kt`、`NativeChatTabs.kt`、XML | 会话标题、运行态、真实文件夹 ID；侧栏、新建、模型、详情、预览、导出、删除、设置继续调用原导航/VM |
| 竖屏多行输入卡 | `NativeChatComposer.kt`、XML | 同一份 `ChatInputState.textContent`；发送、停止、长按不回答、插话、ASR、附件仍走原处理链 |
| 分支地图 | `NativeConversationMap.kt` + Kotlin 投影/宿主 | `Conversation.messageNodes` 与每个节点的候选消息；点选回原 VM 切分支并定位聊天 |
| 任务标签 | `ChatPortraitTabs.kt`（Compose） | 真实 todo、引导、待答 ask_user、绑定工作区、子代理树和后台任务入口 |
| 用量标签 | `ChatPortraitTabs.kt`（Compose） | 复用 `ConversationUsageDetails` 的真实用量及全局统计入口 |

四标签只响应点击，不使用 ViewPager、不接受横向滑页。输入卡常驻 bottomBar，切标签不清草稿。竖屏空会话按 Demo 输入贴底；横屏三栏沿用既有 Compose 顶栏、输入与布局。

### 保留的既有能力

- Room → Repository → ChatService → ChatVM 的状态/持久化链保持不变。
- `ChatSendActions` 与发送门限保持不变：真正受理后才清草稿，不绕过上下文限制/压缩确认。
- 历史消息编辑仍由 `ChatInputState` 合并原始 parts；签名思考、原附件的保护不变。
- workspace 内联补全与 Compose 文字框共享采集、排序和应用逻辑；快捷消息、引导菜单共用原实现。
- 全屏正文/思考编辑、模型/推理面板、媒体附件、语音模式、消息队列、工具批准、复杂 Markdown/公式/代码渲染继续复用 Compose。
- IME 贴图、图片粘贴/拖拽、长文本转附件先经 `FilesManager` 复制到受管目录，不直接持久化临时 `content://` URI。

## 主题、生命周期与性能边界

- Material Views 1.14.0 + AppCompat 1.7.1 仅供 View 控件，使用独立 `ContextThemeWrapper`，不替换 Activity 主题。
- 颜色由当前 Compose `ColorScheme` 下发；Demo 青绿/陶土色仅作 XML fallback，不改写用户主题偏好。
- 原生资源统一 `l3_native_` 前缀；简中与默认英文分表。
- 顶栏由 Compose 应用顶部及水平 safeDrawing insets；输入沿用原系统导航栏/IME inset 管理，不重复消费。
- View 在 `AndroidView.onRelease` 清理回调；临时 detach 只关闭窗口相关状态，避免重挂后失联。
- 地图按真实主链和候选投影，不捏造父子关系、时间、数量、费用或进度。动画只在前台、可见、已挂载、运行中且允许动画时进行；离开地图标签停止。
- 非当前标签解除组合，避免隐藏地图/内容继续刷新；`SaveableStateHolder` 保存可保存的标签状态，聊天列表滚动与草稿位于外层。只用 `remember` 的消息卡片局部展开态不保证跨标签保留。
- 根 ChatPage 仍只订阅派生字段；完整逐 token 正文只在窄内容组件读取。

## 本批不包含

- 消息列表、Markdown/思考工具卡、侧栏、设置页的完整 Java 化。
- Demo 自带的模拟业务、工作区 Git/磁盘等虚构状态。
- 全套 Demo 配色预设或强制替换用户高级外观设置。
- 新导航栈、额外 Activity、权限扩张、安装、覆盖安装或发布。
- 版本号变更：本批保持 `399 / L.3.3.1.4`，没有生成或部署 APK。

## 回迁 Kotlin：第一批（纯逻辑层）

Java 化当初的收益在「XML 布局 + 运行期调色板」上，而纯数据与纯函数那一层留在 Java
只增加转换成本：Kotlin 侧要穿 Java 的静态工厂，Java 侧又要被 `kotlin.uuid.Uuid` 挡一道。
所以先迁这一层 —— 零 View 依赖，有现成单测兜底。

| 原 Java | 现 Kotlin | 说明 |
| --- | --- | --- |
| `HomeRow.java` | `HomeRow.kt` | 不可变行模型；`Kind` / `Status` 两个枚举跟着走 |
| `HomeSectionRows.java` | `HomeSectionRows.kt` | 段模型，构造时仍拷一份行列表 |
| `HomeRowComposer.java` | `HomeRowComposer.kt` | `object` + `@JvmStatic`，`ALL_CHATS_KEY` 改成 `const val` |
| `HomeListWindow.java` | `HomeListWindow.kt` | 纯裁剪函数，行为逐行照搬 |
| `HomeListWindowTest.java` | `HomeListWindowTest.kt` | 断言一条没减，改成 Kotlin 命名 |

边界处理：`NativeHome` 与 `NativeHomeAdapter` 仍是 Java，所以 `HomeRow` 的字段保留
`@JvmField`、伴生对象的方法保留 `@JvmStatic`，Java 侧调用点一个字都不用改。
等那批 View 也迁回 Kotlin，`@JvmField` 就可以摘掉、改成普通 `val`。

`HomeRowComposer.folderTab` 返回 `emptyList()` 而不是 Java 的 `new ArrayList<>()`：
调用方从不往里写，`ArrayList` 那一层没有意义。

## 回迁 Kotlin：第二批（纯计算与主题）

这一批仍然零 View 依赖，都是「算出一个值交给 View 去画」的东西：

| 原 Java | 现 Kotlin | 说明 |
| --- | --- | --- |
| `NativeChatTheme.java` | `NativeChatTheme.kt` | 运行期调色板 + `surfaceAtElevation` + `colorFor` + 三种按钮着色 |
| `HomeTabFadeThrough.java` | `HomeTabFadeThrough.kt` | 切 Tab 的两段曲线与时长拆分 |
| `HomeTitleFonts.java` | `HomeTitleFonts.kt` | 字体枚举名 → `Typeface`，含 API 29 的字形回退链 |
| `ChainOfThoughtModelState.java` | `ChainOfThoughtModelState.kt` | 思维链步骤登记与展开态 |
| `UserBubbleShape.java` | `UserBubbleShape.kt` | 用户气泡四角解算 |

同样保留 `@JvmField` / `@JvmStatic` / `const val`，Java 侧调用点没改：
`theme.primary`、`HomeTabFadeThrough.outAlpha(...)`、`UserBubbleShape.TOP_START`
读起来跟原来一样。

两处刻意「不像 Kotlin」的地方：

- `ChainOfThoughtModelState` 的 `isChainExpanded()` / `setChainExpanded()` 保持方法形状。
  写成 Kotlin 属性的话 Java 侧会变成 `getChainExpanded()`，`ChainOfThoughtCard` 全得改；
  这次只换语言，不顺手改调用点。
- `HomeTitleFonts` 的 API 29 回退链仍放在嵌套 `object Chain` 里。`android.graphics.fonts.*`
  直接出现在外层方法体里，低版本解析外层类时会 `NoClassDefFoundError` ——
  androidx 的 `TypefaceCompatApi29Impl` 也是这么隔的。

## 回迁 Kotlin：第三批（用户气泡与思维链卡）

前两批是纯逻辑，这一批把两块真正的 View 实现搬回 Compose。

### 用户气泡

| 原 Java | 现 | 说明 |
| --- | --- | --- |
| `UserMessageBubbleView.java` | 删除 | 形状 / 按压弹簧 / 水波纹都回到 `ChatMessageBubble` |
| `NativeUserMessageBubble.kt` | 删除 | 那颗 `ComposeView` 槽位不再需要 |

顺带发现一处功能退化：`UserMessageBubbleView#rebuild` 只认

```java
int family = cut ? CornerFamily.CUT : CornerFamily.ROUNDED;
```

`CornerStyle` 七个值里只有 `CUT` / `ROUNDED` 生效。不过七种圆角本身是已被放弃的改动
（`f755cb5ba` 从 ImageToolbox 搬来），所以这一批不恢复它们，气泡形状直接写死
`RoundedCornerShape`；七种圆角的清理单独一批做。

几何沿用 `UserBubbleShape` 的四种拼接态（单条 / 多条·首 / 中 / 尾），
`UserBubbleShape.lerpDp` 做静止↔按下两态插值，`UserBubbleShapeTest` 不动。

### 思维链卡

| 原 | 现 | 说明 |
| --- | --- | --- |
| `ChainOfThoughtCard.java` | 删除 | 卡片外壳回到 `ChainOfThought` |
| `ChainOfThoughtStepRow.java` | 删除 | 连线回到 `drawBehind` |
| `ChainOfThoughtMotion.java` | 删除 | 收放回到 `MotionExpandCollapse` |
| `ChainOfThoughtModelState.kt` | 删除 | 换成 `ChainOfThoughtStepStates` + `ReasoningStateRegistry` |
| `NativeChainOfThought.kt` | 删除 | 681 行桥接不再需要 |

**那个 bug 是怎么修的**：`0388b35c3` 把它归因为「Compose 的折叠步骤在 `AnimatedVisibility`
里，展开即全新组合，状态跟着组合生灭」，诊断是对的，但结论跳了一步 —— 真正的病根是
**状态被放在了会离开组合的子树里**，与用不用 Compose 无关。所以这一批的做法是状态提升：

- `ChainOfThoughtStepStates`：按步骤 id 记展开态，由 `ChainOfThought` 在卡片层持有，
  经 `CompositionLocal` 下发；步骤离开组合只是不再读，值一直在。
- `ReasoningStateRegistry`：思考段的 `ReasoningState`（展开态 + 滚动位置）同样按 id 存在卡片层。
- `ChainOfThought` 新增 `stepKey` 参数：流式输出时 `steps` 每帧重建，元素引用不稳定，
  必须显式传 id。`ThinkingStep.stableKey()` 按当初 Java 版 `buildStepMeta` 的规则造 id。

`ChainOfThoughtStepStatesTest` 钉住这条语义（写入后重新取必须还在）。

## 回迁 Kotlin：第四批（选择菜单与悬浮菜单）

| 原 Java | 现 | 说明 |
| --- | --- | --- |
| `NativeSelectMenu.java` | `NativeSelectMenu.kt` | 类名、构造签名、`IconBinder` / `Item` 结构不变，仍被 XML 与 Compose 按全限定名引用 |
| `NativeFloatingMenu.java` | `NativeFloatingMenu.kt` | 同上；`OpenMenu` 改为 `private inner class` |

两处签名变化，都是 Kotlin 的隐式能力在 Java 里不成立带来的：

1. `menuBounds` 新增 `density: Float`。原 Java 版在类里有一个私有 `dp()` 读
   `context.resources.displayMetrics`，`NativeFloatingMenu` 是同一个包里的另一个类，
   直接调那个私有 `menuBounds` 时**顺手借了 NativeSelectMenu 的 `dp()`**。
   Kotlin 的 `internal` 成员方法不跨实例借上下文，所以密度必须显式传。
2. `Runnable` 全部换成 `() -> Unit`。Kotlin 里 `Runnable` 是 SAM 接口，`addItem("x", null, false) { }`
   这类尾随 lambda 在 Kotlin 侧要写成 `Runnable { }` 才转得过去，而调用点有二十多处。
   换成函数类型之后，调用点原样不动；`NativeFloatingMenuHost` 的
   `items.map { Runnable { ... } }` 也跟着去掉那层包装。

渲染逻辑一字未改：分组卡片圆角仍按 M3 `MenuDefaults.groupShape` 的
「首组上大下小 / 中间四角小 / 末组上小下大」，收起仍走
`MaterialContainerTransform` → `fadeOutAndDismiss` 两级退路，`isShowing` 仍是只读属性。

## 回迁 Kotlin：第五批（顶栏 / 适配器 / 输入卡 / 地图 / 侧栏）

| 原 Java | 现 | 说明 |
| --- | --- | --- |
| `NativeHomeTitleSheet.java` | `NativeHomeTitleSheet.kt` | 类名、`Listener`、`setTheme` / `setCustomFontFiles` / `setListener` / `show` / `dismiss` / `isShowing` 照旧 |
| `NativeChatHeader.java` | `NativeChatHeader.kt` | `Callbacks`、`State` 的链式 setter、`TAB_*` / `FOLDER_UNCATEGORIZED` 照旧 |
| `NativeHomeAdapter.java` | `NativeHomeAdapter.kt` | `Listener` 与 `setXxx` 照旧；`RowHolder` 是 `inner class` |
| `NativeChatComposer.java` | `NativeChatComposer.kt` | `STYLE_AGENT` / `STYLE_CLASSIC`、`Listener` 十七个回调照旧 |
| `NativeConversationMap.java` | `NativeConversationMap.kt` | `KIND_*`、`OnNodeClickListener`、`NodeSpec` / `NodeGroup` 照旧 |
| `NativeHome.java` | `NativeHome.kt` | `SLOT_*` / `ALL_CHATS_KEY`、两个 Listener 照旧 |

四处签名变化，都是「Kotlin 没有 Java 的隐式能力」带来的：

1. `NativeSelectMenu.menuBounds` 收 `density: Float`。原 Java 版 `NativeFloatingMenu`
   借了同包 `NativeSelectMenu` 的私有 `dp()`，Kotlin 里 `internal` 成员方法不跨实例借上下文。
2. `Runnable` 全部换成 `() -> Unit`。`addItem("x", null, false) { }` 这类尾随 lambda
   在 Kotlin 侧要写成 `Runnable { }` 才转得过去，而调用点有二十多处。
3. `PopupWindow` 背景只能走 `setBackgroundDrawable`。Kotlin 把 `getBackground()`
   合成成只读属性，而 `PopupWindow` 没有 `setBackground`。
4. `TextView.setSingleLine` / `setIncludeFontPadding` / `setAllCaps` 没有对应 getter，
   合成不出属性，只能显式调方法。

已无 Java 调用方的 `@JvmField` / `@JvmStatic` 一并摘掉。`HomeRow` 与 `NativeChatTheme`
上那两批暂时保留 —— 它们的字段是跨类直接读的，摘掉要连带改一批调用点的写法，
不属于本轮范围。

## 验证与待验收

手机 Termux **不执行 Gradle/javac/原生编译**。本地只做文本级检查（XML/TOML 解析、资源引用和重复键、diff whitespace、源码审阅）；它们不能代表 Android 资源链接或编译通过。

单元测试交给既有 GitHub Actions `CI`，其中 `:app:testGithubDebugUnitTest` 覆盖混合源码编译、资源链接与新增状态/地图投影测试。最终构建结果以对应提交的 Actions 运行记录为准。

新增状态边界测试覆盖反向选区、选区越界夹取、附件/思考不丢、共享补全应用/关闭；地图投影测试覆盖真实主链与候选。它们不替代设备测试。

真机验收仍需另行安排，不能把本次静态检查或 CI 当成已验收：

1. 亮屏且解锁后，核对顶部/底部 inset、刘海、窄屏与大字体、深色及自定义主题。
2. 默认 SINGLE 设置下竖屏仍显示原生多行卡；横屏三栏不变。
3. 中文输入法 composing、双向选区、补全、IME 表情/图片、拖拽与长文本粘贴。
4. 发送/停止/长按/插话、队列暂停、上下文拒绝/压缩确认后草稿留存。
5. 正文和思考编辑、原附件保护、签名思考不可编辑。
6. 标签来回切换草稿/滚动不丢；地图选择真实候选后准确定位；后台或切标签不持续地图刷新。
7. 抽屉与弹层优先处理返回键；配置/主题切换及临时 detach 后控件仍可操作。

验收结束必须关闭所有测试弹层；没有安装授权前不部署 APK。

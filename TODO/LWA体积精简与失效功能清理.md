# LWA 体积精简与失效功能清理

审计基线：`f7afec2e3` · `L.3.4.0.4`（409）· GitHub arm64-v8a APK。当前只有源码审计结果，尚无 APK 实测。62 个 `Screen` 均有分发分支，是否可达仍要看入口与运行条件。

先做 P0 的包体基线，再按实测收益安排 P1、P2。P3、P4 涉及现有功能取舍，逐项决定后再实施。每项核对调用方、补齐相应回归检查并记录结果后再勾选。

## P0 · 建立基线，处理明确失效项

- [x] **P0-01 记录基准包。** 取现有 APK，记录提交、变体、ABI、R8 和 Web UI 是否打入。按 ZIP 条目统计 DEX、原生库、字体、静态资源和 Web UI 的压缩后字节数，填入文末表格。CI 与本地的 Web UI 配置可能不同。
- [x] **P0-02 核实 Google Sans Flex。** 检查 `res/font/google_sans_flex.ttf` 是否进包，必要时按字体内容比对。源文件 4,153,300 字节，普通 DEFLATE 估算 2.31 MiB。若已被裁剪，减包收益记 0。清理 `GoogleSans.kt` 和 `Type.kt` 注释残留，验证默认字体、自定义字体回退、全局应用及终端等宽字体。
- [x] **P0-03 清理旧 Markdown 预览。** 核对并移除 `MarkdownWeb.kt`、`assets/html/mark.html`。断网验证整条消息预览，另测 HTML、SVG 和 Mermaid 代码块；保留仍在调用的 `mermaid.min.js`。
- [x] **P0-04 处理「开关类型」「滑块类型」。** `SettingPreferencesGeneralPage.kt` 仍可写入，但 `AppSwitch.kt`、`AppSlider.kt` 未读取。精简方案为移除无效选项和未使用的 `LocalSwitchType`、`LocalSliderType`；验证旧备份可导入、按钮阴影和边角设置仍生效。
- [x] **P0-05 清理上游应用更新检查。** `UPDATE_CHECK_ENABLED=false`。核对 `UpdateChecker`、`UpdateCard`、依赖注入、聊天和个人页状态、通知设置中暂停提醒的对话框。保留模型目录更新、实时通知和数据中心版本同步，核对共享版本解析逻辑。
- [x] **P0-06 移除空白调试标签。** `DebugPage.kt` 的 `DebugTab.LOGGING` 只渲染 `Box {}`。验证长按关于页仍可进入调试页，恢复工具和独立请求日志可用。

### P0 核对记录

- **P0-01**：本地仅有 `bridge-evidence/apk-dae02a121/L3Hub-L.*-arm64-v8a.apk`，包名 `com.rikkahub.l3hub.wfadnf.debug`、`versionCode=400`，验证记录对应提交 `dae02a121`（审计提交 `f7afec2e3` 没有本地 APK 产物，本轮未获准编译，未新建包）。该包为 githubDebug / arm64-v8a / R8 开启 / CI 打入 Web UI（`static/` 有 930,838 压缩字节）。ZIP 压缩后统计：DEX 10,556,418；原生库 8,791,108；字体 456,271；静态资源（res 非字体 394,470 + assets 1,969,061 + resources.arsc 1,824,800）4,188,331；Web UI 930,838；其他 219,682。APK 文件 25,297,504 字节，ZIP 条目压缩后合计 25,142,648 字节。
- **P0-02**：逐条目与 `resources.arsc` 核对，APK 内没有 4,153,300 字节的字体条目，也没有 `google_sans_flex` 资源名；`GoogleSansFlex` 无调用方，已被 R8/资源裁剪移除，减包收益记 0。`res/zy.ttf`（303,144 字节）内容 SHA-256 与 `jetbrains_mono.ttf` 一致。已清理 `GoogleSans.kt` 里失真的 `// Google Sans` / fallback 注释，以及 `Type.kt` 的注释掉的旧 Typography 块和死变量 `base`。静态核对默认字体、自定义字体回退链、全局应用和 `JetbrainsMono` 引用未改动；未做设备验证。
- **P0-03**：已删除 `MarkdownWeb.kt` 与 `assets/html/mark.html`，更新 `OfflinePreview.kt` 里对旧模板的说明；保留 `mermaid.min.js`。静态确认整条消息预览走 `ChatMessage` → `WebViewContentCache.storeOfflineMessage` → `OfflineMessagePreviewPage` → `buildOfflinePreviewHtml`；HTML/SVG 代码块走 `HighlightCodeBlock.PREVIEWABLE_LANGUAGES`，Mermaid 仍引用 `html/mermaid.min.js`。`OfflinePreviewTest` 已覆盖离线预览转义与截断；未做断网设备验证。
- **P0-04**：已移除设置页「开关类型」「滑块类型」两个选项及标签函数、`LocalSwitchType`/`LocalSliderType`、`SwitchType`/`SliderType` 枚举和 `DisplaySetting` 中对应字段、各语言相关字符串；保留 `cornerStyle`/`cornerScale`/`buttonShadow`。新增 `SettingsFieldsTest` 用例验证含旧 `switchType`/`sliderType` 字段的旧设置能导入且写入后丢弃这些字段；未运行单测。
- **P0-05**：已移除 `UpdateChecker`、`UpdateCard`、`Version`/`VersionTest`、DI 注册、`ChatVM`/`ProfileVM` 的 updateState 参数与状态、抽屉与个人页更新卡、通知设置页暂停提醒对话框及更新相关字符串，并移除 `BuildConfig.UPDATE_CHECK_ENABLED` 与 `DisplaySetting.updateCheckDisabledUntilEpochMillis`（旧字段由 `ignoreUnknownKeys` 兼容并已补导入测试）。核对 `ModelsDevUpdater`、实时通知（`enableLiveUpdateNotification`）与数据中心 `VersionSync*` 均不依赖 `utils.Version`，保留不动。未运行构建/单测。
- **P0-06**：已移除 `DebugTab.LOGGING`、其 `Box {}` 分支与 `File01` 导入；`SettingAboutPage` 长按进入 `Screen.Debug`、`DebugTab.MAIN`/`COLORS`/`RECOVERY` 仍保留。未做设备运行验证。

## P1 · 清理旧组件与导航残留

- [x] **P1-01 复核独立聊天窗口。** `HomeChatActivity` 仅见 Manifest 注册、类内构造与测试引用。核对任务恢复及启动路径后清理旧窗口、注册和专用辅助方法。测试首页点会话、FAB 新建、通知跳转和返回栈。
- [x] **P1-02 清理旧设置首页。** 核对 `rememberSettingsCardLauncher()`、`SettingsCardSource.kt`、`SettingsGridCard(entry, …)`、`settingsSections` 和恒为 false 的 `LocalSettingsCards` 分支。保留设置与统计共用的 `SettingsCardActivity`、侧边栏、主题切换及 `Screen.Setting` 旧栈重定向。
- [x] **P1-03 逐项复核聊天旧控件。** 检查 `TokenSpeed.kt`、`AsrButton.kt`、`ChatCapsule.kt`、`McpPickerButton()`、`SendButton()`、`BackgroundTasksButton()` 及 `ChatListSwipe.kt` 中的 `previewSwipeGesture()`、`treeEdgeSwipe()`。保留现用速度读数、听写、发送、后台任务和消息页切换。
- [x] **P1-04 复核通用组件。** 检查 `AnimatedShape.kt`、`PermissionCards.kt`、`CustomThemeButton.kt`、`SettingProviderModelTags.kt`、`FabScaffold.kt`、旧社区图标及 `Leaderboard.kt`。查清别名导入、测试、序列化与跨模块引用再删；保留有效行为测试。
- [x] **P1-05 核对资源与旧偏好。** 复查静态扫描未直接命中的 143 个默认字符串和 `patreon.xml`，排除动态加载后同步各语言。核对 `developerMode` 的持久化与 Web 契约；保留 Web 在读的 `contextMeterAbsolute` 及旧归档兼容字段。

### P1 核对记录

- **P1-01**：核对 Manifest、类内构造、测试与启动路径，无生产入口创建 `HomeChatActivity`。删除 `HomeChatActivity.kt`、`HomeChatActivityTest.kt` 与 Manifest 注册；移除 `RouteActivity.replaceChatRoot`、`childHost.root is Screen.Chat` 分支、`Navigator.chatWindow` 与旧 `isSettingsSubpage` 分支及其仅存的测试。保留 `ChildHost.openChat` 让设置/快捷入口把会话请求交回主栈，`FabPageActivity` 继续拒绝把 Chat 交给独立窗口。静态核对首页会话点击/新建 FAB 走 `navigateToChat`，通知/分享经 `RouteActivity.handleIntent` 进入主栈，返回键继续由 NavDisplay/BackHandler 处理；未做设备运行验证，未执行 Gradle 编译。
- **P1-02**：核对 `rememberSettingsCardLauncher()`、`SettingsCardSource.kt`、旧 `SettingsGridCard(entry, …)`、`settingsSections` 与 `LocalSettingsCards` 全为无调用方/恒 false；删除上述文件及 `SettingsCards.kt`、`SettingsGrid.kt`、`SettingsGridScrollTest.kt`，移除 `rememberSettingsCardLauncher` 与 View 快照逻辑，把 `SettingsSection.iconColors()` 合并到 `SettingsLinks.kt`。组件与页面统一走列表布局：`CardGroup`、`ExpressiveGridCard`、`SettingFilesPage`、`SettingMcpDetailPage`、`SettingPreferencesThemePage`、`SettingThemePage`、`AssistantExtensionsPage`、`AssistantMcpPage`、`StyledComponents` 去掉网格/LocalSettingsCards 分支及无用的 `settingsCardBorder`/`subpageCardShape`/`GridCardShape`/`GridCardMinWidth`/网格图标形状分支；`SettingsEntry` 的 section 与 description 元数据已无读取方，一并移除并由 `SettingsLinks.kt` 直接使用 `SettingsSection` 配色。保留 `SettingsCardActivity`（`HOME`/`STATS` 直达）、侧边栏、主题切换、`Screen.Setting` 旧栈重定向及 `SettingsSubpageLayoutTest` 列表断言；更新 `CardGroupRevealTest` 去掉 cards 变体。未编译/未做设备验证。
- **P1-03**：逐项核对 `TokenSpeed.kt`（含 `rememberGenerationSpeed`/`TokenSpeedGauge` 与 ChatPage 残留 import）、`AsrButton.kt`、`ChatCapsule.kt`、`McpPickerButton()`、`SendButton()`、`BackgroundTasksButton()`、`ChatListSwipe.kt` 的 `previewSwipeGesture()`/`treeEdgeSwipe()`/`settlePreview`/`treeEdgeProgress` 均无生产调用方后删除，`ChatMessageNerdLine` 孤立 `usageTokenSpeed` 一并移除。保留现用速度读数（`ContextUsageMeter`/`NerdStats`）、听写入口（`ComposerActions`/`ChatInputContainer`）、发送按钮（`ComposerActions` 的 `chat_send_button`）、后台任务（`ChatSidePanel`/`BackgroundTasksSheet`）、消息页状态与切换动画（`ChatPageView`/`rememberPreviewSwipeProgress`/`messagePageMotion`）；删除仅测试旧手势的用例，`ChatMotionInterruptionTest` 保留高度回归，`ChatPageViewTest` 保留页面模型回归。
- **P1-04**：`AnimatedShape.kt`、`PermissionCards.kt`、`CustomThemeButton.kt`、`SettingProviderModelTags.kt`、`Leaderboard.kt`、`ui/src/main/java/me/rerere/ui/icons/DiscordIcon.kt`、`TencentQQIcon.kt` 经全仓引用、测试、序列化与跨模块核对后删除；`ContextUtil.joinQQGroup` 与 `qq_group_title` 一并清掉。`FabScaffold.kt` 仍被 50 个页面与 `FabPaddingTest` 使用，保留；`Heart.kt`/`Reasoning.kt` 仍被选择器使用，保留。静态核对无别名导入或跨模块引用；未编译。
- **P1-05**：逐项核对无 `getIdentifier` 或动态拼接 key 载入应用字符串（仅 `OverlayWindow` 查 Android `status_bar_height` dimen，不涉及应用字符串）。起点静态扫描 142 个未引用默认字符串（审计记录 143，统计口径差异）；P1 清理旧控件后增至 145 个，再移除 `SettingsEntry` 死元数据独占的 22 个，共删除 167 个默认 `strings.xml` 条目，并从 9 个语言文件同步删除对应项及泰语 1 个多余旧键；当前静态扫描为 0。`patreon.xml` 无引用删除。`developerMode` 仅剩声明无读写方：移除 `Settings.developerMode`、`SettingsFields` 映射、`SettingsStore.DEVELOPER_MODE` key 与 web-ui 类型字段，并补 `developer_mode` 旧键忽略回归测试；保留 Web 在读的 `contextMeterAbsolute` 以及 `showTokenUsage`/`contextMeterStyle`/`floatingBarAutoHide`/`floatingBarScale` 等旧归档兼容字段。所有 `values*/strings.xml` XML 解析通过，`tools/tests` 226 项通过；未运行 Gradle/Android 单测/设备。

## P2 · 复核并退役旧聊天布局

- [ ] **P2-01 先证明不可达。** 对照 `RouteActivity.kt:492`、`NavContext.kt:75`、`ChatPage.kt:281,404`。正常主栈走 IM，旧抽屉和三栏要求非 IM。覆盖冷启动、旧栈恢复、通知、分享、快捷方式及子窗口返回；仍能进入非 IM 时先记录复现路径并保留该分支。
- [ ] **P2-02 拆分旧抽屉。** 在 P2-01 通过后，核对 `ChatDrawer.kt`、`ChatDrawerVM.kt`、`ConversationSectionList.kt` 和注入注册。先保留 `FolderSettings.kt` 依赖，再移除抽屉专用状态。验证首页分组、置顶、多选、重命名和文件夹编辑。
- [ ] **P2-03 拆分旧横屏三栏。** 清理 `ChatPage.kt`、`ChatPageState.kt` 的专用状态和回调，复查 `ChatSidePanel.kt`、`ChatPaneHost.kt`、`ChatWorkspaceFilesPane.kt`。保留首页宽屏双栏和 `ChatPickerSheets.kt` 复用的 `WorkspaceTerminalPane`。
- [ ] **P2-04 验收导航与面板。** 在窄屏、宽屏和旋转后验证会话位置、返回首页、FAB、详情、用量、文件、终端、任务树和后台任务。确认清理布局后这些功能都有可用入口。

## P3 · 旧图像生成（待决定）

- [ ] **P3-01 决定是否退役。** `ImgGenPage.kt` 已显示弃用提示，但「我的」和聊天菜单仍可进入。比较媒体创作的模型、参考图与编辑能力，确定旧图片历史的查看或导出方式。
- [ ] **P3-02 获准退役后迁移入口。** 处理 `Screen.ImageGen`、`FloatingBarItem.IMAGE_GEN`、轮盘、旧保存栈和快捷入口。核对 `ImgGenVM`、仓库、注入及旧生成接口的独占引用。保留媒体创作、聊天图片输出和 Responses 的 `image_generation` 工具。
- [ ] **P3-03 用旧数据验收。** 保留 `GenMediaEntity`、图片文件、数据库合并与备份恢复能力。用包含旧菜单配置和历史图片的备份验证升级、恢复及访问，确认后再收尾。

## P4 · 仍在使用的模块（逐项评估，默认保留）

- [ ] **P4-01 Web UI。** 单独统计 `static/` 成本，再决定是否独立分发前端；区分网页资源与服务端 API。
- [ ] **P4-02 SSH 服务端。** 评估 Apache SSHD 和整包保留规则的实际成本，区分手机 SSH 服务端与工作区 SSH 客户端。验证连接和终端功能。
- [ ] **P4-03 实时扫码。** 评估 CameraX 独占体积及改用相册识别的影响，保留二维码生成和普通拍照入口。
- [ ] **P4-04 图表与媒体。** 分别评估 Mermaid 离线渲染和 Media3 播放器；核对语音模块共享依赖，避免重复计算收益。
- [ ] **P4-05 图标、语言与音效。** 按实际包内占用排序，核对动态匹配的 AI 图标、多语言覆盖和关于页彩蛋；区分听写提示音。
- [ ] **P4-06 原生库。** 检查 APK 中 arm64 `libsimple.so` 是否仍含调试段，保留全文搜索分词功能。仓库内 x86_64 文件不计入 arm64 减包收益。

## 验收与实测记录

- [ ] 每批核对变更范围与回退点，更新相关导航、配置兼容、备份及 UI 测试。获准构建后集中跑静态检查、类型检查、定向测试及同配置打包，记录未验证项。
- [ ] 同口径比对 APK，记录实际差值；被 R8 或资源裁剪提前移除的内容只计维护收益。多批合并构建时只填合计，避免把估算拆成各项实测。

| 样本 | 提交 / 变体 / Web UI | APK 字节 | 比基线减少字节 | 回归结果与备注 |
| --- | --- | ---: | ---: | --- |
| 基线 | `dae02a121` / githubDebug / Web UI 打入 | 25,297,504 | — | 本地仅有该现有 APK（versionCode 400，非审计提交 `f7afec2e3`；审计提交无本地 APK 且未获准构建）。DEX 10,556,418；原生库 8,791,108；字体 456,271；静态资源 4,188,331（res 非字体 394,470 + assets 1,969,061 + arsc 1,824,800）；Web UI 930,838；其他 219,682 |
| P0–P2 | 待填 | 待测 | 待测 | 待验证 |
| P3–P4 已选项 | 待决定 | 待测 | 待测 | 按实际批次追加 |

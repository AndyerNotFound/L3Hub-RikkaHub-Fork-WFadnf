# L3Hub Fork 功能总览

本仓库是 [RikkaHub](https://github.com/rikkahub/rikkahub) 的二次开发版，对外名称 **L3Hub**。
本文按功能域清点 L3Hub 相对上游新增或实质改造的能力，作为查阅入口与验收清单使用；
逐项改动的来龙去脉、失败记录与实现细节仍在 [`FORK.md`](../FORK.md)，两份文档分工不同。

## 口径与依据

- 清点对象为当前工作树：`versionName L.3.3.0.4`、`versionCode 358`，数据库版本 38，
  相对 `upstream/master` 领先 669 个提交。
- “新增”指仓库内不存在于上游的代码；“上游改”指功能源自上游、L3Hub 做了实质改造。
  仅换配色、换样式路由的上游功能不计入。
- 结论来自对代码与提交历史的只读核查，未执行 Gradle 构建，也未做真机验证；
  涉及观感、手势与解码器的条目以真机表现为准。
- 入口写法统一为“设置 → …”或“聊天页 …”；“—”表示没有独立界面，随其他流程生效。

## 目录

1. [品牌与共存](#1-品牌与共存)
2. [界面框架](#2-界面框架)
3. [布局与导航](#3-布局与导航)
4. [聊天页与会话呈现](#4-聊天页与会话呈现)
5. [生成控制](#5-生成控制)
6. [子代理](#6-子代理)
7. [工作区、终端与服务](#7-工作区终端与服务)
8. [提供商、模型与计费](#8-提供商模型与计费)
9. [数据、备份与同步](#9-数据备份与同步)
10. [构建、测试与发布](#10-构建测试与发布)
11. [与上游的边界](#11-与上游的边界)

## 1 品牌与共存

### 1.1 双应用共存

| 项 | 值 | 说明 |
| --- | --- | --- |
| `namespace` | `me.rerere.rikkahub` | 保留，数百个文件的 import 不必改动 |
| `applicationId` | `com.rikkahub.l3hub.wfadnf` | 与上游不同，系统视为独立应用 |
| Debug 变体 | `com.rikkahub.l3hub.wfadnf.debug` | `applicationIdSuffix` 自带 |
| Canary | `com.rikkahub.l3hub.wfadnf.canary` | 由 `-PappIdSuffix=.canary` 注入 |
| 桌面名 | `L3Hub` / `L3Hub Canary` / `L3Hub Nightly` / `L3Hub Preview` | 由 `-PappLabel` 注入 |

- 不同 `applicationId` 加独立签名，才能与原版并排安装；同一 `applicationId` 换签名会报
  `INSTALL_FAILED_UPDATE_INCOMPATIBLE`。
- 数据目录随包名独立，原版数据只能经备份导出再导入，不能在运行时直接读取。

### 1.2 移除 Firebase 与自更新

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 去 Firebase | — | 移除 `google-services`、`firebase-crashlytics` 两个插件与 bom / analytics / crashlytics 依赖；`AppModule` 去掉两个单例，`ChatVM` 去掉埋点与构造参数。上游的 `google-services.json` 由 CI 注入，本地缺失会让构建直接失败，去掉后本地与 CI 都不再依赖该文件 |
| 关闭更新检查 | — | `BuildConfig.UPDATE_CHECK_ENABLED = false`，聊天抽屉与通知设置里的更新入口随之隐藏；Play 渠道原本就不检查更新 |
| 版本目录残留 | — | `gradle/libs.versions.toml` 仍保留 firebase 相关条目，但没有任何模块引用，不影响构建 |

### 1.3 名称、图标与关于页

- 应用名改为 L3Hub；各密度 `ic_launcher` / `_background` / `_foreground` 整体反色，
  深底白兔改为浅底黑兔。`ic_launcher_monochrome` 保持原样，主题图标按 alpha 取形，反色会变透明。
- 关于页标题改为 L3Hub，注明基于 RikkaHub；GitHub 与 LICENSE 链接指向本仓库，
  另保留“上游项目”一项指向 `rikkahub/rikkahub`。

### 1.4 应用内语言

| 项 | 说明 |
| --- | --- |
| 支持语言 | `en` / `zh-CN` / `zh-TW` / `ja` / `ko` / `ru` / `de` / `ar`，与 `res/values-*` 一一对应 |
| 存储 | SharedPreferences（`app_language`），`attachBaseContext` 需要同步读取，不能放 DataStore |
| 生效 | `Application` 与 `RouteActivity` 各包一层 `configuration`，选完 `recreate()` |
| 备份 | `settings.json` 另存 `appLanguageTag`；仅覆盖式恢复写回，合并恢复保留当前语言 |

### 1.5 应用锁

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 应用锁 | 设置 → 通用 → 应用锁 | `appLockEnabled` 与 `appLockTimeoutMinutes`（离开指定分钟数后要求验证）。独立 `AppLockActivity` 用 `KeyguardManager` 校验设备锁屏凭据，并提供“返回桌面”；不是单独维护一份应用密码 |
| 超时 | 同上 | 分钟数存 `Settings`，随备份走 |

## 2 界面框架

### 2.1 组件风格：原生与 Miuix

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 界面风格 | 设置 → 偏好设置 → 界面风格 | `UiStyle.NATIVE` / `MIUIX`。选 Miuix 后整棵树包一层 `MiuixTheme`，卡片分组、开关、按钮、复选框、单选、分隔线等骨架组件换实现；未迁移的页面保持原样，属于分阶段迁移而非整套重做 |
| 组件路由 | — | `ui/style/StyledComponents.kt` 用同名函数包住原生与 Miuix 两套实现，调用点只改 import；共享视觉组件集中在 `ui/style`，终端包不放应用级组件 |
| 配色来源 | 设置 → 偏好设置 → Miuix | `THEME`（把 L3Hub 的位置色逐项映射）/ `GENERATED`（从主色生成）/ `DEFAULT`（Miuix 自带蓝）。默认 `THEME`，避免暗色下生成出近乎全黑的面板 |
| 配色风格 | 同上 | 九档：`TONAL_SPOT` / `NEUTRAL` / `VIBRANT` / `EXPRESSIVE` / `RAINBOW` / `FRUIT_SALAD` / `MONOCHROME` / `FIDELITY` / `CONTENT`，仅在自动生成下有效 |
| 按压反馈 | 同上 | `NONE` / `SINK` / `TILT`，经 CompositionLocal 下发 |
| 滚动回弹 | 同上 | 关闭时把 `LocalOverscrollFactory` 压回 `null`，沿用系统滚动 |
| 卡片圆角 | 同上 | `miuixCornerRadius`，整数 dp，默认 16 |
| 设置页嵌入 | 设置 → 偏好设置 | 仅在 Miuix 档插入独立的 Miuix 偏好分组，原生档不显示 |

### 2.2 调色板

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 调色板总开关 | 设置 → 偏好设置 → 主题 → 调色板 | `Settings.palette` 三个字段均可空：`presetId == null` 表示不启用、行为与上游一致；`light` / `dark` 分别表示该侧被逐个改过 |
| 48 个颜色角色 | 调色板 → 自定义编辑 | 覆盖 `ColorScheme` 全部 48 项，按主色 / 辅色与第三色 / 表面与背景 / 错误与线条 / 高级五组呈现，高级组默认折叠。每个字段可空表示“没动过、跟着种子派生”，旧的九色配置仍可读 |
| 六套预设 | 调色板页顶部 | 默认紫、海洋蓝、森林绿、落日橙、玫瑰、单色灰；单色灰另给中性种子，其余预设的中性色跟随主色 |
| 配色生成算法 | 调色板页编辑模式 | `MONO` / `ANALOGOUS` / `TRIAD` / `COMPLEMENT` / `VIVID` / `MUTED`，按色相偏移、彩度倍率与中性彩度区分 |
| 表面族接管 | 调色板 → 表面与背景 | `withSurfaceFamily()` 取 surface 的 HCT 色相与彩度（上限 12），在 scheme 自带音调上按表面色深浅整体平移；只换色相不平移会让“表层色”在大量 `surfaceContainer*` 上看不出变化 |
| 位置色层 | — | `UiSlots` 按位置定色（页面底、卡片、列表项、正文、标题、描边），调色板与 AMOLED 压黑都作用在这层 |
| 取色器 | 调色板任一角色 | HSV / RGB 双模式、色卡、色号输入、可选 A 通道；边输边生效，失焦只做规范化 |
| 色号解析 | 同上 | `#RRGGBB` / `#AARRGGBB` / `#RGB`，纯函数并有 JVM 单测 |
| 从色号生成 | 调色板页顶部 | `PaletteColors.fromSeed()` 当场展开深浅两套色卡，可只应用到一侧 |
| 探针与点屏取色 | 调色板 → 探针 | 界面刷成着色地图，点屏幕上任意一处读色并当场修改；另有“一键填色” |
| 编辑预览 | 调色板页 | 一屏假界面、角色影响预览、种子预览，改一格立刻看到落点 |
| 导出 / 导入 | 调色板页底部 | 外套既有 `ExportData`（version + type + data）；导入也接受裸 `PaletteSetting`，便于粘贴手写片段 |
| 优先级 | — | `dynamicColor`（跟随系统取色）> 调色板 > `themeId`。动态取色开着时调色板整块不生效，页面顶部可关 |

### 2.3 字体

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 字体回退链 | 设置 → 偏好设置 → 界面 → 自定义字体 | `chatCustomFontPaths` 有序列表组成 `FontFamily(*fonts)`，缺字形顺延到下一款（如英文→中文→俄文）；可调优先级、单项删除 |
| 兼容旧配置 | 同上 | 旧的单字体 `chatCustomFontPath` / `chatCustomFontName` 仍读取；坏字体只丢自己，不拖垮整条链 |
| 全局应用 | 同上 | `fontApplyGlobal` 打开后用自定义字体替换全局 typography；终端与默认字体档禁用 |
| 字号缩放 | 设置 → 偏好设置 → 界面 → 字号 | `fontSizeRatio` 滑块，带输入框与实时预览 |

### 2.4 背景特效与玻璃

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 背景特效三档 | 设置 → 偏好设置 → 通用 → 背景特效 | `OFF` / `BLUR` / `GLASS`。`OFF` 时一条 haze 都不挂，直接回实色，低端机不为美化付代价 |
| 模糊浓度 | 同页 | `blurOpacity`，默认 0.45 |
| 玻璃透明度 | 同页 | `glassOpacity`，默认 0.35，只在玻璃档显示 |
| 统一特效链路 | — | `Modifier.effectSurface` 把两档收敛成一条：模糊档背景色置空、着色叠在模糊之后，玻璃档着色交给 `GlassStyle.tint`；气泡、思考链、输入框、顶栏胶囊、设置项、抽屉、右栏、BottomSheet 共用，浓度才随滑杆一致变化 |
| 可读性下限 | — | `glassOverlayAlpha(floor)`：详情面板与右栏 0.5、抽屉 0.65、两张 BottomSheet 0.88；下限之上仍跟滑杆线性变化 |
| 多色网格背景 | 助手背景 / 聊天背景 | 四个光斑（蓝 / 青 / 紫品红 / 橙琥珀）加 31 秒色相慢时钟，来回摆动 ±10~18°；深色压明度与 alpha、浅色彩度封顶 0.6；光斑渐隐改用同色 alpha=0，边缘不发灰 |
| AMOLED 纯黑 | 设置 → 主题 | 上游功能；L3Hub 让 AMOLED 压黑在 `UiSlots` 位置层的优先级高于调色板底色槽 |

### 2.5 动态模糊与动效

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 动态模糊 | 设置 → 偏好设置 → 界面 → 动态模糊 | `MotionBlurSetting`：开关、基准半径 6dp、时长 280ms、滚动行程 32dp、滚动模糊独立开关；经 `LocalMotionBlur` 全局下发 |
| 作用范围 | — | 列表滚动、卡片收放、消息入场、正文气泡伸缩共用一套参数，各处按相对强度缩放 |
| 复合动画 | — | `MotionExpandCollapse` / `MotionExpandCollapseHorizontal` 统一收放时长与模糊；关闭动效时直接 `snap()`，模糊不会拖在动画后面 |
| 按钮阴影 | 设置 → 偏好设置 → 界面 | `appButtonShadow`，填充与描边按钮挂投影；Miuix 档仍关闭 |
| 思考强度样式 | 设置 → 偏好设置 → 界面 | `useL3HubReasoningStyle`，用自有的强度图标与圆形滑块替代上游样式 |

### 2.6 版式、缩放与显示模式

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 全宽组件 | 设置 → 偏好设置 → 通用 → 全宽组件 | 气泡撑满、`MaterialTheme.shapes` 换 `SquareShapes`（五档全 0dp）、贴边组件去掉左右留白并改用 `safeDrawing` 横向 insets；统一入口是 `LocalFullWidthComponents` 与 `adaptiveShape` / `adaptiveCornerRadius` / `adaptiveHorizontalPadding`，关着时每个分支退回改造前取值 |
| 界面缩放 | 设置 → 偏好设置 → 界面 → 界面缩放 | 50%–200%，每档 5%。主题用缩放后的 `LocalDensity` 提供整棵树，dp 与 sp 一起变；嵌套主题带 `applyUiScale=false`，避免终端等界面乘两遍 |
| 显示模式 | 设置 → 偏好设置 → 界面 | 竖屏 / 横屏 / 自动 / 跟随系统，映射到 `requestedOrientation` 即时生效。Android 16 起，targetSdk 36+ 在最小宽度 ≥ 600dp 的屏幕上会忽略固定方向；自动与跟随系统不受限 |
| 横屏隐藏状态栏 | — | 横屏时顶栏贴到屏幕顶边，回竖屏恢复；按窗口尺寸判定，`onResume` 补判 |
| 刘海避让 | — | 横屏把 `displayCutout` 的左右内侧收到 `RouteActivity` 外层统一让开，页面不再各自让一遍 |

### 2.7 页面转场与底部抽屉

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 页面转场规格 | — | `ui/navigation/NavTransitions.kt` 一份给中列与设置右列共用：容器变换页（`heroEntry` 全部页面与媒体创作）从卡片展开、返回收回，进出都不位移；滑入页（会话、设置首页）从下方滑入、返回原路滑出；被盖住的页面 `ExitTransition.None`；返回与预测性返回同参；曲线在转场开始时读取，改动画速度不必重建 spec |
| 返回 | — | 与上游同口径：`Navigator.popBackStack()` 只做「栈深大于 1 就弹一层」，不设去重窗口、不排队等转场落定 |
| 离场标记 | — | `NavEntryPoppedDecorator` 给离场且已不在返回栈的 entry 提供 `LocalNavEntryPopped`，供 `heroAnimation` 摘掉页内共享元素；不拦截指针输入 |
| 底部抽屉统一退场 | — | `AnimatedModalBottomSheet(visible, onDismissRequest)` 把窗口存活与可见性拆开：`visible=false` 先 `hide()`，播完再拆窗口。全部 `ModalBottomSheet` 调用点统一替换，不再出现“打开有动画、关闭硬切” |
| 共享元素 | — | 可配对页面走 `heroEntry`：进场从条目展开、返回收回条目，两个方向都配对容器变换；页内元素（`heroAnimation`）只在进场配对，返回时通过 `LocalNavEntryPopped` 摘掉，避免“整页收回条目 + 元素飞回”两种过渡同时出现；模型卡片进入编辑页即走这一条 |
| 退场后再执行 | — | `rememberSheetDismiss()` 与对话框的 `LocalDialogDismiss` 同一约定；没有 sheet 包着时退化为直接执行 |
| 动效档位 | 设置 → 偏好设置 → 界面 | `animationSpeed`：`SYSTEM` / `FAST` / `GENTLE` 各给一套 `MotionScheme` 交给主题，material3 自带的抽屉收放、菜单、遮罩、拖拽吸附只读这一个口子 |
| 关闭动效 | 同上 | `disableAnimations`：motionScheme 换 `snap`，手写动画先读 `LocalAnimationsEnabled`，避免关掉后侧边栏还滑 300ms |
| 滑入曲线 | — | `rememberSlideSpec` 用 ImageToolbox 的 `FancyTransitionEasing`（尾段 3% 过冲），三档时长不变 |
| 转场三件套 | — | 滑入页进场与返回 = fade(`AlphaEasing`) + slide(`FancyTransitionEasing`) + scale(`PointToPointEasing`, 0.9→1)，三条同档时长同时开始；容器变换页不加缩放，位移仍交给 `sharedBounds` |
| 形状动画 | — | `ui/shape/AnimatedShape.kt`：四角各一条 `Animatable`（弹簧 0.4 / StiffnessLow），目标值 `Channel.CONFLATED`；`CardGroup` 的列表项与表单项用它，插入/删除条目与换轮廓时四角各自收放 |
| 触感强度 | 设置 → 偏好设置 → 通用 | `hapticsStrength`：跟随系统 / 轻 / 重；后两档带 `FLAG_IGNORE_GLOBAL_SETTING` 绕过系统"触摸时震动"，读屏开着时不发 |
| 按压轮廓 | — | `rememberShapeByInteraction` / `MorphShape` 逐角插值；`Modifier.pressScale(restShape=, pressedShape=)` 可与缩放叠加。首个调用点：设置页色板缩略图 |
| 形状类型 | 设置 → 偏好设置 → 通用 | `cornerStyle` 七种：圆角 / 切角 / 超椭圆 / 连续圆角 / 波浪边 / 凹角 / 缺口角；`Theme.kt` 五档 shapes、`CardGroup`、容器变换起始形状三处一起换 |
| 边角大小 | 同上 | `cornerScale` 0–200%，等比缩放所有圆角；Miuix 卡片的 `miuixCornerRadius` 同步缩放 |
| 边角动画节流 | 同上 | `cornerAnimThrottle` 0–500ms；按压轮廓先立刻生效，窗口内连点只补最后一下 |
| 开关类型 | 设置 → 偏好设置 → 通用 | `switchType` 八档：跟随皮肤 / Compose / Pixel / Fluent / iOS / 液态玻璃 / HyperOS / OneUI。跟随皮肤时用原生 M3 与 Miuix 的开关，其余七档是 `ui/components/ui/switch/` 里的自绘实现 |
| 滑块类型 | 设置 → 偏好设置 → 通用 | `sliderType` 四档：跟随 M3 / 精致 / Material 2 / HyperOS；滑杆引擎与四档外观在 `ui/components/ui/slider/`，所有设置滑杆经 `AppSlider` 分发 |

## 3 布局与导航

### 3.1 侧边栏抽屉

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 抽屉开关 | 聊天页左侧 | 竖屏用 Material 的 `ModalNavigationDrawer` + `DrawerState`：边缘手势、拖拽仲裁、scrim 与收放曲线全部由 MD3 与当前 `motionScheme` 决定；点外侧与返回键收起 |
| 抽屉内容作用域 | — | 抽屉内容不订阅流式会话，只拿当前会话 id；底部列表生成中不按 token 重组 |
| 底部胶囊 | 抽屉底部 | 左侧大胶囊“新聊天”，右侧用户头像；头像点击进设置，并带一段从抽屉飞向设置页顶部头像的过渡 |
| 个人资料移位 | 设置 → 通用 → 个人资料 | 顶部用户信息（头像 / 昵称 / 问候）移除，改到设置；设置首页顶部改为紧凑标题栏加居中大头像，正好承接飞行动画 |
| 日期分组折叠 | 抽屉会话列表 | 日期标题可点折叠/展开，折叠后只隐藏会话，不吞掉下一个标题，也不留空白间隙；走 `MotionExpandCollapse` |
| 文件夹折叠与排序 | 抽屉顶部文件夹芯片 | 文件夹段可折叠；按段内最新会话时间排序，不再手工拖拽排序 |
| 文件夹菜单 | 芯片长按 | 绑定工作区、重命名等操作；绑了工作区的芯片带一个小盒子标记 |
| 入口排布 | 抽屉中部 | 去掉“图像生成”入口；助手、收藏、统计三个入口改为“AI 翻译”下面的三行 |

### 3.2 横屏三栏

| 功能 | 说明 |
| --- | --- |
| 判定 | 宽 > 高且宽 ≥ 600dp 进入三栏；竖屏仍用原有弹层 |
| 整体缩放 | 整块 UI 用 `LocalDensity` 缩到 0.75（`LANDSCAPE_UI_SCALE`），字号、行高、控件一起缩；insets 按密度换算，物理高度不变 |
| 左列 | 默认 300dp、默认展开，顶栏菜单按钮做宽度动画收合；拖动范围 200–440dp |
| 中列 | 宽度固定为“窗口 / 0.75 × 0.4”，夹在 360–640dp；收起左栏时整体左移、宽度不变，腾出的空间全给右列。宽度用可空 `Dp?` 表达，竖屏传 `null` |
| 右列 | 标签页式看板，宽度吃剩余空间；非模态——不盖聊天区、点聊天区不收、不接管返回键 |
| 列宽拖动 | 左/中、中/右之间各一个 `ColumnResizeHandle`（10dp 抓取区加一条短竖线）；拖动时宽度动画切 `snap()`，手柄不落后于手指 |
| 右列看板 | 九项：会话详情、任务树、清单与引导、用量、附件与工具、工作区文件、终端、模型、后台任务；标签条用 `SecondaryScrollableTabRow`，末尾 `+` 新建标签、标签上的 × 关闭 |
| 自动开标签 | 清单或引导出现、一轮里首次改文件、首次进终端时自动打开对应标签，但不抢当前看板；同一轮手动关掉后不再弹回 |
| 内容复用 | 附件 / 工作区 / 搜索 / 扩展、任务树、后台命令、模型列表、会话详情都抽成不带外壳的 composable，竖屏套 Sheet、横屏塞右列 |

### 3.3 设置分区与多列

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 设置分区栏 | 横屏宽屏（宽 > 高且 ≥ 700dp）的设置路由 | `SettingRail` 十五项：偏好设置 / 助手 / 扩展功能 / 默认模型 / 提供商 / 搜索 / 语音 / 媒体 / MCP / 工具覆写 / Web 服务器 / 数据备份 / 聊天存储 / 关于 / 请求日志。挂在 `NavDisplay` 外层 `Row`，点项走 `popUpTo(Setting)` 加 `launchSingleTop` |
| 显示条件 | — | 返回栈里存在分区页时才显示；从聊天抽屉直接打开的扩展页仍是整页单列 |
| 设置三列 | 横屏设置详情页 | 中列停在分区页，右列显示其后的下钻页；两个 `NavDisplay` 共用同一条返回栈与 entryProvider。中/右比例可拖（0.28–0.66），右列进出做宽度动画；右列比中列宽时从右侧盖住中列，不压缩中列布局 |
| 返回顺序 | — | 先退右列详情，再退中列 |
| 模型编辑三栏 | 横屏 ≥ 700dp 的模型编辑页 | 最左标签列（基础 / 高级 / 内置工具），中列常驻模型 ID、名称、类型，右列是当前标签的其余选项；窄屏仍是 PagerTabs 加 HorizontalPager |

### 3.4 模型选择与模型编辑

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 双列模型选择弹窗 | 所有选模型入口 | `ModelPickerTwoPane`：左栏 88dp，层级为收藏 → 可折叠分组 → 组内供应商 Logo → 未分组；长按分组名排序、长按 Logo 进供应商详情、底部齿轮进供应商设置。左上箭头把左栏收成 0 宽，收起后箭头移到标题左边 |
| 搜索 | 弹窗标题下方 | 占满主视图一整行，带清空按钮；同时匹配供应商名、`displayName` 与 `modelId`，命中供应商时连带该供应商全部模型，结果卡片带供应商名 |
| 卡片 | 同上 | 图标方块加模型名、`MAX x`（没设 MAX 时不显示）与标签行（供应商覆盖 / 类型 / 模态 / 能力） |
| 窄屏紧凑卡片 | 屏幕宽度小于 360dp | 图标缩小，标签独占一行，名称不被收藏按钮挤没 |
| 手势收敛 | 模型选择弹窗 | 关掉 `sheetGesturesEnabled`、去掉把手，只留点外部与右上 X 关闭，避免与列表纵向滑动抢手势 |
| 模型编辑独立页 | 提供商 → 模型卡片点击 / 长按 | `Screen.ModelEditor(providerId, modelId)` 取代原 BottomSheet；卡片挂 `heroSource` 展开成整页。编辑对象是页内 draft，右上确认才写回；新建时 `modelId` 与 `displayName` 都非空才可确认 |

### 3.5 悬浮栏与悬浮窗

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 输入框下悬浮栏 | 设置 → 偏好设置 → 界面 → 悬浮栏 | 有序槽位（上限由 `MAX_FLOATING_BAR_ITEMS` 约束）、高度与图标缩放、静默五秒自动收起（关掉则常驻，仅输入框聚焦时让位） |
| 胶囊容器 | 顶栏与悬浮栏共用 | `ChatCapsule`：`surfaceContainerLow` 底、50% 圆角、按钮投影；模糊与 1dp 描边走顶栏同一条路径；按钮按段裁切，两头收圆、中间直角，段间细线高度取胶囊高度的 40% |
| 顶栏会话胶囊 | 聊天页顶栏标题位 | 左半是会话文件夹（点开选单 / 新建文件夹），右半是当前模型；文件夹名过长按剩余宽度截断；横屏三栏时不显示 |
| 悬浮聊天窗 | 设置 → 偏好设置 → 通知 → 悬浮窗 | 上游 FloatingX 功能；L3Hub 新增面板宽高比例、预览区最大高度与悬浮球图标，并支持点面板外侧收起 |

## 4 聊天页与会话呈现

### 4.1 上下文用量

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 用量样式 | 设置 → 偏好设置 → 界面 → 上下文预警 | `BAR` / `RING` / `OFF` 三档；Input 按模型的 MAX 门限，Output 使用独立显示上限 |
| 占用量 | — | 门限只看最近一次请求的 Input（promptTokens，含缓存输入、不含 Output）；新会话或刚压缩完显示 0，Output 与总量统计独立保留 |
| 绝对值 / 百分比 | 点按用量条 | 在百分比与 `12.3K / 200K` 之间切换，选择存 `contextMeterAbsolute` |
| 状态色 | — | 占用 ≥ 80% 转提醒色；满格转 error 色并显示提示 |
| 样式切换 | 左右滑动 | 带动态模糊的样式切换 |
| 隐藏 | — | `contextMeterStyle = OFF`，或模型没有正的 MAX（留空或 0）时整块不显示 |

### 4.2 统计与费用

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 生成速度表盘 | 用量条右端 / 环形图右侧 | 按相对本轮峰值的档位给三档配色（≤15% 灰、50% 冰蓝、≥85% 红），加载图标颜色跟随速度；统计行不再写 tok/s |
| 技术统计行 | 消息下方 | 固定两行：生成指标在上，token 与上下文在下，超宽末尾省略；显示本轮累计 token 与费用 |
| token 去向 | 统计行明细 | `usagePieChart` 可切饼图 / 条形图 |
| 费用 | 同上 | 按请求开始时的价目表结算，支持变价规则；单位随二进制 / 十进制口径切换（见 8.4） |
| 统计页 | 抽屉 → 统计 | 上游页面；L3Hub 增加按模型价目估算消耗金额，切换与刷新带动态模糊 |
| 统计导出 | 统计页 | 图表导出为 PNG 或单页 PDF，走 MediaStore |

### 4.3 顶栏限额折叠条

| 项 | 说明 |
| --- | --- |
| 开关 | 设置 → 偏好设置 → 界面 → 限额显示，存 `DisplaySetting.showQuotaBar`，默认关闭 |
| 收起态 | 聊天页顶栏下方一行：提供商名、最近一分钟 RPM / TPM、各时间窗用量，以及能查到的余额或订阅用量 |
| 展开态 | 点整条展开看板，再次点按收起；`expandVertically` / `shrinkVertically`，箭头同步旋转，速度跟随动画速度设置 |
| 数据 | `ProviderGate.status()`（RPM / TPM / 自定义时间段限额，每 5 秒刷新）与 `getQuota()`（余额或订阅用量，按“余额刷新间隔”查询） |
| 呈现 | 每个限流与额度窗口带 `LinearWavyProgressIndicator`，满格转 error；余额与定时锁定各占一行；最高 280dp，内容超出在看板内滚动 |
| 空状态 | 既没配限流也没有额度查询时显示一条说明，不伪造数字 |

### 4.4 消息呈现

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 消息双层折叠 | 助手消息正文之前 | 最后一段正文之前的块整体折叠成“展开前面的 N 步”；展开后思考与工具仍按上游方式折叠；正文前只有一条工具循环链时同样折叠；生成中与含待审批工具时不折叠 |
| 正文气泡弹性伸缩 | 生成中的助手正文 | 只改报告给父布局的高度，内容按自然高度贴顶排版，超出由形状裁掉，伸缩过程不会重新换行；模糊按“离目标还差多少”给，追上目标回清晰；关动态模糊只伸缩不糊，关动效直接落位 |
| 思考卡摘要 | 思考卡折叠态 | `showThinkingSummary`（默认开）取思考内容第一句当标题，截句是纯函数 `extractThinkingSummary()` 并带单测；没有正文或关掉开关退回“思考了 N 秒” |
| 段落拆泡 | 设置 → 偏好设置 → 界面 | 上游 3.3.0 功能；L3Hub 保留自有的气泡配色、haze 与弹性伸缩，拆段后仅首段沿用 `joinedToPrevious`、末段沿用 `joinedToNext` |
| 消息入场 | — | 只给新追加的消息播位移入场，其余不动 |
| 空会话标语 | 设置 → 偏好设置 → 界面 → 新对话标语 | `emptyChatSlogan`，显示在新对话界面中央 |
| 上拉新建会话 | 消息列表底部 | 滚到最底后继续上拉，拉满并松手才触发新建；短会话同样生效 |
| 导出 | 顶栏菜单 → 导出 / 消息多选 | 上游导出面板（Markdown / 图片 / 保存或分享）；L3Hub 保留自有的 XML 格式作为第三种，子代理回投消息记作 `system` |

### 4.5 工具调用详情

| 功能 | 说明 |
| --- | --- |
| 按内容渲染 | JSON 格式化高亮；Markdown 渲染富文本并可切源码；其它代码按扩展名高亮；纯文本按正文排版、可长按选择、其中的 URL 可点 |
| 大文件保护 | 超过 60K 字符的 Markdown 默认只显示源码；记忆与技能文件开头的 YAML frontmatter 只在源码里显示 |
| 工作区工具专用 UI | `workspace_read_file` / `workspace_write_file` 按扩展名推断语言，`.md` 直接渲染 |
| 记忆工具预览 | 记忆读取、写入、追加与片段替换分别显示排版后的正文与 diff |
| 横屏侧滑 | 横屏点开工具调用改从右侧滑入的看板（普通 Compose 覆盖，不另开窗口，不会把隐藏的状态栏带回来）；竖屏仍用 BottomSheet |
| 子代理任务树 | 工具调用用等宽代码块，输入按 JSON 格式化，shell 输出拆出 exit code 与 stdout，长内容折叠、可逐条展开 |

### 4.6 会话详情

| 功能 | 说明 |
| --- | --- |
| 形态 | 竖屏从顶栏下方展开改为挂在 `Scaffold` 内容层的浮层，不占布局，展开收起不推聊天区；高度固定为可用高度的 75%，内容在面板内滚动 |
| 工具定义 | `Tool.parameters()` 按 provider 相同的序列化方式转成 JSON，用 `JsonTree` 展开 |
| 工具说明 | `Tool.description` 与追加到系统提示词的 `Tool.systemPrompt` |
| 当前提示词 | 按 `buildStep` 的顺序拼系统提示词（用户提示词、只读工作区指令、记忆、工具说明），再套一遍 `PromptInjectionTransformer`，显示注入前后结果 |
| 提示注入 | 逐条列出模式注入与世界书条目的来源、位置与内容，不再只显示数量 |
| 工作区 | 板块上移到会话之后，打开详情即可看到绑定的工作区与文件夹接管情况 |
| 计算时机 | 详情可见时才计算快照；横屏需选中右栏“详情”标签才加载；MCP 工具列表读内存设置，不主动连服务器 |

### 4.7 输入区

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 单行输入框展开 | 设置 → 界面 → 输入框样式 → 单行 | 聚焦时展开成两行，逐字渲染只在文案真的变化时运行，动画结束退回普通文本 |
| 快捷消息与引导选单 | 输入框左侧闪电按钮 | 短按开选单：上半截快捷消息（进输入框），下半截引导消息（直接加进本轮）；长按把输入框内容当引导发出，为空时长按退回展开选单 |
| 引导卡片 | 输入框上方 | 一行一条，点一下切换单轮 / 多轮，右边叉取消；单轮插入后自行消失 |
| 任务清单卡片 | 输入框上方 / 横屏右栏“状态” | 支持手动编辑、新增 cancelled 状态、插入提醒开关；全部完成后按 `hideCompletedTodoCard` 从输入区收起，回看入口在输入框旁的“+”菜单 |
| 任务清单工具 | 助手设置 → 本地工具 → 任务清单 | 默认关闭；工具与提醒共用开关判定，关掉后模型既拿不到 `todo_write` 也看不到清单 |
| 上下文拦截提示 | 发送时 | 到达 MAX 门限时的 toast、确认与拦截见 5.1 |

### 4.8 流式生成的重组范围

| 项 | 说明 |
| --- | --- |
| 不做时间节流 | 会话状态按 token 全速到 UI，聊天页没有采样或降频 |
| 缩小重组作用域 | 会话以 `State<Conversation>` 交给消息列表；聊天页只派生自己关心的字段（有无消息、文件夹、清单、上下文占用等）。token 变化只重组列表，输入框、顶栏、背景与抽屉不跟着走 |
| 抽屉 | 不订阅流式会话，只拿当前会话 id；底部列表生成中不会按 token 重组 |
| 顶栏与回调 | 顶栏只拿会话 id 与有无消息；旧消息的分享回调不再捕获整份会话；模型对象按节点缓存 |
| 玻璃底 | 输入框的玻璃底取静息背景源，不在每个 token 到达时重新模糊聊天列表 |
| 贴底跟随 | 生成中的贴底是程序滚动，不叠整屏滚动模糊；用户自己往回翻时照常保留 |
| 动画收敛 | 弹性伸缩只保留高度动画，不按高度差挂 RenderEffect；头像旋转只给生成中的那一个头像，其余头像不挂无限动画；思考预览直接贴底，避免每个 token 重启滚动动画 |

## 5 生成控制

### 5.1 MAX 门限与预设

模型上只保留一个门限：MAX，表示硬上限。

| 门限 | 含义 | 行为 |
| --- | --- | --- |
| Input MAX | Input 到达后禁止继续发送 | 发送时 toast、`ChatService.sendMessage`、语音入队、队列派发四处硬拦截；`Model.enforceMaxContext` 关闭后只提示不拦截 |

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 门限输入 | 模型编辑页 → 上下文预警 | MAX 数字是 Input 上限；留空表示不设上限 |
| 旧值兼容 | 设置读取 / 备份恢复 | 原 MAX 数值直接沿用为 Input 上限，保留 `maxContextTokens` 字段，不清空、不换算、不改数据库版本 |
| 预设 | 模型编辑页 | `data/model/ContextThresholdPresets.kt` 只填 MAX，基准 `524288`，按模型已知窗口的 90% 封顶、下限 1；`contextThresholdsAuto` 为真且 MAX 为空时才填，已有 MAX 原样保留，用户手填后不再覆盖，页面提供“使用预设”恢复 |
| 新建模型 | 自动模式下新建 | 与读盘同一条路径，未手填 MAX 的新模型也会拿到预设 |
| 隐藏预警条 | 设置 → 偏好设置 → 界面 | 关闭后把 `contextMeterStyle` 置为 `OFF`，输入框上方的用量条整行隐藏 |

预设表：

| 型号 | MAX |
| --- | --- |
| 全部（含未知型号） | 524288；窗口更小时 `min(524288, contextLength × 90%)`，至少 1 |

### 5.2 自动压缩

| 项 | 说明 |
| --- | --- |
| 入口 | 助手 → 记忆 → 自动压缩；开关与触发比例（`autoCompressRatio`，50%–95%，按 5% 取整） |
| 配置粒度 | 每个助手一套，不放在全局偏好里 |
| 触发点 | `Model.autoCompressTriggerTokens()` = 比例 × 模型 Input MAX，四舍五入到 token；没有正的 MAX 就不自动压缩，不再有 WARN 预警线，也不用窗口兜底 |
| 时机 | 回复结束后、派发收件箱之前检查一次；一轮中途每批工具执行完再检查一次 |
| 判据 | 最近一次请求的 Input（promptTokens，缓存输入只计一次、不计 Output）达到触发点；检查点之前的 usage 不算数 |
| 任务槽 | 压缩与生成共用会话任务槽 `SessionActivity.Compressing`：期间新消息照常排队、停止生成可取消、重新生成先取消它 |
| 压缩范围 | 上一个检查点之后到末尾；自动压缩不留保留区，整段进摘要；手动压缩可另填保留条数 |
| 摘要输入 | 上一个检查点加检查点之后的原文；检查点之前的原文不再重发 |
| 写入 | 与手动压缩共用 `insertCompressionCheckpoint`，在原位置插入 `isContextCheckpoint` 摘要消息 |
| 状态 | 最后一条消息不再显示生成中；前台通知与 Live Update 显示“正在压缩……” |
| Input 已满 | Input 到达 MAX 后确认发送会先弹窗；开了自动压缩则先放行，由压缩处理 |
| 限制 | provider 在流式输出中途才报超限时，这一轮直接失败，不整轮重跑、不重装这一步 |

### 5.3 消息队列与强制插话

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 消息队列开关 | 设置 → 偏好设置 → 通用 → 消息队列 | `enableMessageQueue`，默认开。关闭后一条用户消息都不进队列 |
| 关闭后的行为 | 同上 | 生成中或等工具审批时打断当前回复、立即发送（待审批工具标成取消）；正在压缩上下文、或队列暂停还压着旧消息时拒绝并提示，输入框内容保留；语音模式改为一轮说完再开麦 |
| 判定收敛 | — | 判定集中在 `service/MessageQueuePolicy.kt`，发送、插话、语音共用 |
| 强制插话 | 生成中输入框右侧按钮 | 仅队列开启时出现；`MessageQueue.enqueueFirst` 加取消当前 job，生成结束立刻派发队首 |

### 5.4 引导提示词

生成过程中追加一句指令，插进正在跑的工具间隙，模型下一步就读到它，不必掐断再重发。

| 项 | 说明 |
| --- | --- |
| 实现 | 不新增协议、不改 agent 循环：引导被包成一条合成工具调用（`tool_use` + `tool_result`）写进当前助手消息，随消息落库与导出 |
| 工具名 | `guidance`，不注册进工具表，模型调不到；声明了反而会诱导它去调用 |
| id | `g_<16 位十六进制>`，不带连字符（OpenAI 的 `tool_call_id` 上限 40 字符，整套 uuid 会到 45）；每次插入用新 id，避免同一条消息里出现两个相同 `tool_use` 被 Anthropic 整条拒掉 |
| 请求组装 | `expandInjectedTools` 把它拆成一条 user 消息，和通知的 `expandNotices` 同一层，位置在工具结果之后；模型在历史里看不到这个工具 |
| 插入顺序 | 通知 → 任务清单 → 引导，模型最后读到的是用户新给的指令 |
| 第一步 | 本轮第一步只放通知，不插引导与清单，避免回答开头凭空出现一条工具调用 |
| 去重 | 只有当前助手消息中、同一步且位于批次尾部的清单提醒参与去重；同批过时提醒在请求副本原位校对，重复只留一份；否则由 `TodoStateTransformer` 追加独立消息，历史提醒不能挡住最新状态 |
| 生效判断 | 清单按每一步的最新设置判断，中途关掉后下一个工具间隙就停，请求尾部与历史里已插的提醒也一起不再发；本地工具开关关掉时提醒同样停发 |
| 清单回传 | 提醒只含当前任务一行，为 `Current task: <序号>. <正文> [id=<稳定ID>]`；新增必须 `{action:"add", content}`，更新必须 `{id, status?, content?}`，index 只作可选校验、不单独定位；附正文仍是更新，当前项改变状态后沿用自动接续规则 |
| 清单兼容与失败 | 旧版已知 ID 行兼容更新，不整表替换；裸序号、无定位旧快照、未知/歧义 ID、冲突定位、非法参数、超容量整批拒绝且零写入。仅成功回 `Succeed`，失败带工具错误标记；省略更新字段保留原值，已有 ID 和纯更新归属不变 |
| 清单身份迁移 | 完整加载旧会话时，缺 ID 项先经清单列条件写补齐落库，再供模型使用；支持数组与 owner/items 格式，冲突重读，已有 ID 不变，不迁移归属，不改数据库结构 |
| 清单工具覆写 | 保留保存的自定义内容；运行时 schema 固定为当前协议，自定义描述/指令末尾附加协议约束，防止旧覆写恢复整表追加或裸序号更新。UI/模型原子更新、取消保护、归属和删空复活仍由后续修复处理 |
| 模式 | 单轮 `SINGLE` 插一次即从收件箱删除；多轮 `REPEAT` 每批工具后都再插，直到取消 |
| 存储 | 待发引导放 `ConversationInbox.guidances`，不落库；插入后成为消息的一部分，随消息持久化 |
| 预设 | 设置 → 扩展功能 → 快捷消息 → 引导提示词，存 `Settings.guideMessages`，与快捷消息分开 |
| 单测 | `GuidanceInjectionTest`、`GuidanceInboxTest`、`AgentLoopTest` 的 current 取值用例 |

### 5.5 工作区权限三档

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 三档权限 | 助手 → 基础 → 工作区权限 | `READ_ONLY` 只注册读类工具、shell 仅只读命令；`APPROVAL`（默认）按工作区里每个工具的三态（关闭 / 需审批 / 免审批）逐条确认，不是每次写入都弹窗，细节见 7.2；`FULL` 只跳过审批，关闭的工具在任何档位下都不注册 |
| 迁移 | 读取旧设置或备份时 | 旧的 `READ_WRITE` 迁移为 `APPROVAL`；若旧配置启用了计划模式（`planMode=true`），则优先迁移为 `READ_ONLY` |
| 计划模式 | — | 独立开关和聊天提示条已移除；只读权限同时限制工作区工具的操作，并在系统提示词中说明限制 |
| 工具覆写 | 设置 → 工具覆写 | 按来源分组（本地 / 记忆 / 搜索 / 会话 / 工作区 / 任务 / 技能 / MCP）列出工具定义快照；覆写内容单独存为 `toolOverrides`，不随应用或 MCP 自动更新，也不再随会话注册变化 |

### 5.6 网络与重试

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 自定义重试 | 设置 → 偏好设置 → 网络 | `enableAutoRetry`（沿用旧字段名，升级不丢状态）、`retryMaxCount`、`retryIntervalSeconds`、`retryErrorCodes`（逗号分隔的 HTTP 错误码，空表示只重试网络错误） |
| User-Agent | 同上 | `networkSetting.userAgent` |
| 全局代理 | 同上 | `proxyUrl` / 用户名 / 密码 |
| 按域名代理 | 提供商 → 高级设置 | `providerProxies`（host → proxyUrl）与独立的用户名、密码映射，按接口域名分别走代理 |
| 自签 CA | 设置 → 偏好设置 → 网络 | `customCaCertificates`，PEM 文本列表，追加信任自签 CA |

### 5.7 心跳

| 项 | 说明 |
| --- | --- |
| 入口 | 助手 → 心跳 |
| 行为 | 每隔一段时间让助手主动说一句；`intervalMinutes` 夹在 1–1440 |
| 活跃时段 | `startHour` / `endHour`，左闭右开，`start > end` 表示跨夜 |
| 无模型 | `modelId` 为空时只当闹钟，到点发系统通知，不调用模型 |
| 有模型 | 在专属会话里把 `prompt` 发给它，回复留在历史里 |

### 5.8 记忆

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 记忆只读 | 助手 → 记忆 → 允许修改记忆 | `enableMemoryWrite`，默认开。关闭后对话里的助手只拿到读取工具，不能写、追加或替换片段 |
| 助手独立 Dreaming 模型 | 助手 → 记忆 | `dreamingModelId`，为 null 时跟随全局记忆模型；每个助手可以用不同模型整理记忆。是否在对话停下后自动整理仍由上游的“自动做梦”开关控制 |

## 6 子代理

三处开关配合，形成最小的多代理协作。子代理的循环跑在 L3Hub 自己的 Kotlin 循环里：一条子会话就是一条普通会话，带 `parentConversationId`，用 `ChatService.sendMessage` 开跑：

| 开关 | 位置 | 作用 |
| --- | --- | --- |
| 设为子代理 | 助手 → 基础 | 该助手才会出现在别的助手的派发列表里，表示“能被派发”，不附带派发工具 |
| 派发子代理 | 助手 → 本地工具 | 助手拿到 `dispatch_sub_agent`、`await_sub_agent` 与 `list_agents` 三个工具；子代理会话沿用同一开关与它自己的允许列表，可继续派发下一层 |
| 允许派发的子代理 | 本地工具开关下方 | 多选目标；勾选后工具目录与 `SubAgentRunner` 只认这些助手。**一项都不勾表示不授权任何目标**，不再等于“不限制”，老配置需要重新选一遍 |
| 子代理并行上限 | 设置 → 偏好设置 → 子代理 | 1–8，默认 3；整棵任务树共用运行池，满载时新任务进入 Queued，释放槽位后按创建顺序启动 |
| 子代理最大层级 | 设置 → 偏好设置 → 子代理 | 1–8，默认 2；只计算主会话下方的子代理层数 |
| 任务树 | 聊天页右上角 / 横屏右栏 | 展开当前会话下所有子代理会话，以及每个会话里执行过的工具调用与输出 |

| 项 | 说明 |
| --- | --- |
| 工具参数 | `dispatch_sub_agent(assistant, task, wait, timeout_seconds)`；`await_sub_agent(conversation_id, timeout_seconds)`；`list_agents()` |
| 执行方式 | 子代理的循环、层级与并发由 L3Hub 自己的 Kotlin 循环负责（`SubAgentRunner` → `ChatService.sendMessage`）；没有独立进程，也没有反代回调 |
| 会话模型 | 子代理跑在独立会话里，带 `parentConversationId`，挂在父会话下，不占主对话上下文；能力快照存在会话配置的 `bridgeDelegation` 里，不新增数据库列 |
| 层数 | 最多三代（主 → 子 → 孙），超过后工具直接返回提示；不能把任务派发给自己 |
| 权限 | 派发时按“父 ∩ 子”取交集：工作区、本地工具、MCP 服务器、技能、联网搜索都收紧；执行权限取更严的一侧（只读 > 需审批 > 完全）。这份快照桥接时代写入，`createContext` 仍然读它；新派发的子会话暂时不写，补上时不用动数据库 |
| 审批 | `ask_user` 有真人可答：请求以“待审批”写进子会话的工具卡，用户确认/拒绝/回答后接着跑。审批按“会话 + 调用 id”一次性生效，弹窗期间设置变了会重新解析 |
| `wait=true` | 父回合停在这次工具调用里，等子代理跑完第一轮，结果直接作为工具结果返回；默认等 600 秒，可传 `timeout_seconds`（夹在 30–1800 之间）。超时或进程结束就返回“还在跑或被中断”，结果照常自动投递 |
| `background`（默认） | 派发后立即返回；每一轮结束把结果排进发件箱，父会话正在生成时先攒着，空闲后合并成一条系统通知送进去 |
| 发件箱 | 待投递结果落在 `filesDir/sub_agent_results`（`SubAgentResultStore`），按「排队数 − 欠账数」记账：正常结尾 +1，被 `await_sub_agent` 当场接走 +1 后立刻 -1，异常中止记一笔欠账。父会话收下才清掉这一段，进程被杀后重启补投 |
| 停止与续聊 | 停止走普通的 `stopGeneration`，连带把三层以内的后代一起停；续聊就是给子会话再发一条消息（它本来就能非激活执行，不受父会话打开与否影响） |
| 崩溃恢复 | 派发前先落“运行中”存档再发命令，进程被杀不会留下永远在跑的空会话；恢复时把没结束的会话标成失败并释放前台服务 |
| 中间层 | 中间层子代理会话没有页面打开时也继续跑：收到孙代理回传就直接开下一轮，否则整条链会断在中间层 |
| 回投消息 | 角色存成 USER 以便各家 provider 带进请求，但带 `isSubAgentNotice` 标记；聊天页按“子代理任务完成 · 系统自动回传”的卡片渲染，导出 XML 记为 `system`，组装请求时补一句“不是你输入的内容” |
| 结果回传 | 单个工具关闭回传后，读取类结果也压成回执；失败的调用回传失败摘要，成功的写入只回传调用参数；压缩请求走同一规则 |
| 可见性 | 子代理会话就是普通会话：出现在侧边栏与历史里，也能被搜索；打开时侧边栏切到它自己的助手，`parentConversationId` 只用来画任务树 |
| WebUI | `GET /api/conversations/{id}/subagents` 读直接子会话摘要，面板按树列出并可跳转；回投消息按标记画成系统卡片 |

## 7 工作区、终端与服务

### 7.1 检索工具与分段读取

| 工具 | 说明 |
| --- | --- |
| `workspace_list` | 列目录，走 backend 的 `listFiles`，本地 Rootfs 与 SSH 工作区共用同一套实现；条目上限 500，超出置 `truncated` |
| `workspace_glob` | 按通配符匹配文件名，默认 500 条、可传 `max_files`（上限 2000）；整棵跳过 `.git` / `node_modules` / `build` / `dist` / `target` 等目录，层数上限 12、扫描条目上限 4000 |
| `workspace_grep` | 逐文件内容匹配，默认 200 行、可传 `limit`（上限 1000）；单文件 512KB、最多扫 800 个文件、单行截到 400 字符，遍历与 glob 共用跳过规则 |
| `workspace_read_file` | 新增 `offset` / `limit`（1-based 行号）与返回里的 `startLine` / `endLine` / `totalLines` / `truncated`；整文件读取仍受字节上限约束 |
| `repo_map` | 带 `max_files`（上限 800）产出符号级文件地图 |
| `workspace_apply_patch` | 走统一 diff |
| `workspace_git` / `workspace_test` | 只读权限下 Git 仅允许只读操作，不注册测试工具 |
| `workspace_shell` | 支持 `background=true`，stdout / stderr 合并写入日志文件；配套 `workspace_shell_output`（按 offset 读增量）与 `workspace_shell_kill` |

### 7.2 工作区工具三态与审批

| 项 | 说明 |
| --- | --- |
| 入口 | 工作区详情 → 安全 → 工作区工具 |
| 三态循环 | 点击整行按 关闭 → 需审批 → 免审批 → 关闭 循环；右侧显示状态圆点与文字，关闭为暗色、需审批为黄色、免审批为绿色 |
| 长按设置 | 长按整行打开运行设置抽屉（详见 7.2.1）；状态行右侧会挂 `不细` / `1/N` / `N 种查询` 小字，不必进去才知道改过什么 |
| 关闭 | 所有权限档位都不允许在该工作区调用此工具；绑定的工作区均不可用时不向模型注册此工具 |
| 完全权限 | 跳过已启用工具的审批，不会重新启用关闭项；后端文件与路径保护仍适用 |
| 逐项确认 | 明确按各工具的需审批 / 免审批执行，包括只读的 Git / Shell 调用 |
| 危险命令 | 逐项确认档下危险 Shell 命令与可写区外写入仍保留原来的确认保护，工具设成免审批也不跳过 |
| 助手只读权限 | 保持不注册写文件与测试工具，Git 与 Shell 只允许只读操作；不会借三态把已关闭的工具重新启用 |
| 边界 | 三态只管每个工具入口，不是对工作区能力的全面沙箱 |
| 后台任务 | `workspace_shell_output` / `workspace_shell_kill` 按任务所属工作区的 Shell 设置检查；只读权限不提供终止工具，关闭 Shell 不会结束已启动的任务 |
| 多工作区 | 调用只允许落在启用了该工具的目标上；显式指定禁用了该工具的工作区时不改投别的目标；默认工作区不因过滤而变化，默认工作区不可用时要求指定一个可用工作区 |
| 执行前复查 | 还没开始的调用在执行前再查一次关闭状态 |
| 旧数据 | 旧的布尔值 `true` → 需审批，`false` → 免审批；没有记录的工具保留原默认值，不会自动关闭 |
| 默认值 | Shell / Git / 测试默认需审批，其余工具默认免审批 |
| 存储 | 继续复用 `tool_approvals` 数据列，不升数据库版本（运行设置另开 `tool_runtime` 列，见 7.2.1） |
| 判定位置 | `WorkspaceCommandPolicy` 仍负责把命令分档（只读 / 写入 / 危险），纯函数并有单测 |
| 保守原则 | 命令按分号、换行、管道符、`&&` 逐段判定；无法确认是只读命令时，在只读权限下拒绝执行 |
| 提示同步 | 系统提示按工作区列出本轮实际可用的工具 |

### 7.2.1 单个工具的运行设置（长按抽屉）

| 项 | 说明 |
| --- | --- |
| 入口 | 工作区工具行长按；本地工具页长按开关行；MCP 工具卡片展开后的「运行设置」 |
| 抽屉高度 | `SheetDetent.Large` 吃满整屏，顶部安全区由 Salt 的 `contentInsets` 让开，内容不再补 `statusBarsPadding` |
| 状态模式 | 只在工作区工具出现，等同点击整行的三态，直接选目标值（内部仍走 `cycleToolMode`，连点不会互相覆盖） |
| 回传开关 | 关掉后省略成功结果正文（优先于选择器），保留失败摘要、参数回执和托管句柄；历史调用参数仍回放，不是脱敏/防外传措施 |
| 调用频率 | 滑块 1..12 轮；`1` 为不限流。轮次按「一批工具调用」计，同一个工具每 N 轮才允许调一次 |
| 限流提示 | 提前调用不执行，直接把 `Please wait N more round(s) before using this tool (<name>).` 当工具结果交回模型，模型自己等下一轮 |
| 结果查询模式 | 多选 行号（坐标）/ 字段匹配 / 正则匹配；勾选后收窄工具定义里 `result_selector.mode` 的枚举并裁掉没开的键，全不选则不注入且执行时拒绝选择器；普通调用仍遵守回传开关 |
| 模型提示 | 只有本轮至少一个工具 schema 暴露 `result_selector` 时，系统提示才添加一条共享的简短使用说明；不按工具重复注入，无可用选择器时不添加 |
| 定义同步 | 收窄发生在 `Tool.modelParameters()`，provider 拿到的 schema 与运行设置一致；工具自己的字段与必填项不动 |
| 存储 | 工作区工具存 `workspaces.tool_runtime`（Room 43 → 44，`Migration_43_44` 逐列 `ALTER`，默认 `{}`）；本地 / MCP / 子代理工具存 `Settings.toolRuntime`，按工具名生效 |
| 多工作区合并 | 查询方式取并集、限流取最严格的一档；回传按调用实际落到的工作区求值，不跟随其他工作区；后台输出/停止使用结果里固化的任务工作区 |
| Shell 子工具 | `workspace_shell_output` / `workspace_shell_kill` 没单独配过时跟着 `workspace_shell` 的设置走 |
| 与覆写的关系 | 工具覆写改的是定义文本（描述 / 说明 / schema），运行设置改的是行为，两者叠加时运行设置后应用 |

### 7.2.2 托管工具原始结果与投影预算

| 项 | 说明 |
| --- | --- |
| 原始结果 | 超过 32K 字符的普通结果与带选择器的结果走同一归档流程；完整 `UIMessagePart`（含 metadata / 失败状态）原子保存到 app-private `tool_output_archives/<会话 ID>/<附件 ID>.json`，消息内只存预览与 ID、字节数、SHA-256；搜索结构化结果保留原样 |
| 恢复 | 选择器从校验后的完整归档取视图，保持原始 part 索引；缺失/损坏只回明确错误，不误选预览或退回全文。归档失败则保留完整内联结果，不丢数据 |
| 生命周期 | 不再启动时整体删除 `tool_outputs`；可选 Shell 副本保持原路径。启动时仅回收超过 7 天且在所有会话分支/草稿中均无引用的归档及同 ID 副本，每次最多删除 128 个；本进程新结果不参与回收。引用读取失败则跳过清理；托管归档与 Shell 副本进入原生备份/同步，未提交 `.partial` 不参与 |
| 回执预算 | 已知写入工具只提取地址/控制字段；未知工具递归省略正文键（含 `old_text` / `new_text`），限制深度、节点与数组长度；总回执最多 4 KiB UTF-8，始终为合法 JSON |
| 选择预算 | 单输入最多 2 MiB，JSON 深度 64 / 结构 token 100000；整次请求最多 8 MiB 输入、64 KiB 选择结果正文，单个选择仍最多 8 KiB。超限回明确状态，不回落到全文 |
| 前缀稳定 | 只缓存稳定选择视图，不修改历史 `input`；缓存命中也按原始归档大小扣预算，按历史顺序处理，追加新轮不改旧轮投影；不保证供应商实际命中率，也不把回传开关当成脱敏 |
| 失败语义 | 失败状态独立于正文长度；Claude `tool_result` 映射 `is_error=true`，成功结果不加错误标记 |

### 7.3 路径安全

| 项 | 说明 |
| --- | --- |
| 软链逃逸 | 写文件前按可写根做 canonical path 校验，软链把路径带出可写区即拒绝写入并说明原因 |
| 路径语义 | `WorkspacePaths` 按字面处理、不跟软链；宿主侧另用 canonical path 拦截 |
| 解析收敛 | 路径解析收敛为两套内核供工具复用，失败按拒绝处理，不放行 |
| 补全索引 | `WorkspaceIgnoreMatcher` 按目录逐级累积 `.gitignore` 并补默认忽略集，规则解析复用检索工具同一套 `GitIgnoreMatcher`，避免两处语义漂移 |
| 开关 | 上面这些是**常开**的基础边界；`pathShieldEnabled` 是额外收窄，关掉它也不会撤回这些校验 |

### 7.4 文件夹绑定工作区

| 项 | 说明 |
| --- | --- |
| 入口 | 抽屉文件夹芯片长按 → 绑定工作区（多选） |
| 语义 | 文件夹持有一组工作区，落在组里的会话统一使用；会话 `config` 里固定的工作区保持原样 |
| 运行时解析 | `FolderRepository.workspaceBindingOf(conversation)` 现取文件夹绑定，盖在 `Settings.getAssistantOf(conversation)` 上；换绑立即对全组生效，移出文件夹即恢复自己的绑定 |
| 子代理 | 子代理会话自己没有分组，沿 `parentConversationId` 向上找父会话文件夹，最多 3 跳 |
| 写回还原 | 聊天页拿到的助手带着“不是自己的”工作区，`ChatService` 写回前还原成会话自己的绑定，防止绑定被固化成快照 |
| 界面 | 聊天页工作区入口在文件夹接管时只显示“由文件夹 X 提供”，不可改写；芯片带小盒子标记 |
| 删除工作区 | `WorkspaceRepository.delete` 调 `FolderRepository.detachWorkspace`，摘掉文件夹引用 |
| 数据 | `conversation_folder` 加 `workspace_id` / `workspace_ids` 两列，Room 35 → 36 |
| Web API | `FolderDto` 增加两个字段，新增 `POST /api/folders/{id}/workspaces`（留空即解绑） |

### 7.5 SSH 工作区修复

| 问题 | 处理 |
| --- | --- |
| 远程目录不可读导致“测试连接”整体失败 | 目录探测失败只作为 `SshProbeResult.remoteDirIssue` 返回（不存在 / 不是目录 / 权限不足 / 其他），连接照样判成功；编辑页说明原因，并在成功后提供“主目录”按钮一键填回远程用户 home |
| 换机或换包名后凭据解不开 | 导入时 `SshCredentialSanitizer.dropUnreadable()` 清掉解不开的字段；打开编辑页时 `usableSavedSecrets()` 再校验并回写，界面如实显示“未填写”，不再沿用坏密文去连服务器 |
| 目录列表慢 | `listFiles` 不再对目标目录多 stat 一次；含软链的目录改成一条 `exec` 一次问出哪些子项是目录，服务器不允许 exec 或输出截断时退回逐个 stat |
| SSH 工作区工具不齐（无写文件、无后台命令） | 翻转 `fileWriteTools` / `backgroundShell` 两个能力位，SSH 工作区与本地工作区工具集一致：写文件走 SFTP；后台命令在远程 `/tmp/rikkahub/background/<taskId>.{log,pid,status}` 上运行，`setsid`（回退 `nohup`）脱离会话，`waitFor` / 区间读日志 / 进程组 kill 都走远程脚本 |

### 7.6 内置 SSH 服务端

| 项 | 说明 |
| --- | --- |
| 入口 | 设置 → Web 服务器 → 在终端中使用 |
| 依赖 | `org.apache.sshd:sshd-core`（版本走 `libs.versions.toml` 的 `apache-sshd`），SLF4J 走已有 `slf4j-android` |
| 认证 | 只开密码认证，密码复用 Web 服务器访问密码，不维护第二份令牌；用户名任意（示例 `l3hub`） |
| 绑定 | 默认 `127.0.0.1`；打开“允许局域网访问”才绑 `0.0.0.0`；端口默认 2222 |
| 主机密钥 | `filesDir/ssh/hostkey.ser`，首次由 sshd 生成后复用（RSA，避免 Android 上没有 EdDSA） |
| 通道 | 不申请 PTY，按行读命令；shell 请求进交互循环，exec 请求跑一条即退出 |
| 命令 | `help`、`conversations`、`models`、`send <id> <text>`、`tail <id>`、`whoami`、`exit`；直接调 `ChatService` / `ConversationRepository` / `SettingsStore`，不绕 HTTP |
| 令牌为空 | 拒绝启动，通知被收掉，界面显示错误 |
| 服务复用 | 与 Web 服务器共用一个前台服务 `WebServerService` 与同一条通知，两个开关互相独立 |

### 7.7 终端

| 项 | 说明 |
| --- | --- |
| 模块来源 | `:terminal` 取自 termux-app 的 `terminal-emulator`（上游引入），包名保持 `com.termux.terminal` 以兼容 `terminal-view` aar；`TerminalSession` 改为经 `TerminalTransport` 收发，本地 pty 走 `LocalPtyTransport`，原生部分为 `termux_pty.cpp` |
| 终端页 | 扩展 → 工作区 → 工作区详情 → 终端；多标签、后台运行，会话由 `WorkspaceTerminalSessionManager` 缓存复用 |
| 横屏终端看板 | 右栏“终端”标签复用同一批会话，切回整页终端还能接上；顶部是工作区、页签、新建与关闭，面板窄所以不搬 160dp 标签条 |
| 主题 | 终端固定深色，嵌套 `RikkahubTheme(colorMode = DARK, applyUiScale = false)`，不二次缩放 |
| 键盘 | 看板用 `imePadding()` 上收，底部行不被盖住 |

### 7.8 Web 服务器与 WebUI

| 功能 | 说明 |
| --- | --- |
| Web 服务器 | 上游 Ktor 嵌入式服务加 mDNS 广播；启动前检查端口占用并显示错误；L3Hub 与 SSH 服务端共用前台服务 |
| WebUI 上下文用量条 | 输入框上方按模型 MAX 画一条进度条，数据取最近一次回复的 usage（检查点之前不算），沿用 `contextMeterStyle` 与绝对值切换；模型没有正的 MAX 时整块不显示 |
| WebUI 渠道额度 | `GET /api/providers/{id}/quota` 复用 `ProviderManager.getQuota`，模型选择器与顶栏显示余额或订阅用量 |
| WebUI 引导 | `GET` / `POST /api/conversations/{id}/guidance` 走会话收件箱，支持单轮 / 多轮、预设与取消 |
| WebUI 子代理 | `GET /api/conversations/{id}/subagents` 按树列出直接子会话并可跳转；回投消息按系统卡片渲染 |
| WebUI 文件夹绑定 | 文件夹菜单多选工作区、星标主工作区与解绑，走 `POST /api/folders/{id}/workspaces`；`GET /api/workspaces` 只回名称与类型 |
| 类型检查 | CI 增加 `Web UI typecheck`，每次 push 跑 `pnpm run typecheck`，后端 DTO 与前端类型对不上在合入前就红 |

### 7.9 后台运行

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 电池优化白名单 | 设置 → 偏好设置 → 通知 | 已加入白名单显示状态；未加入时点按拉起系统授权，没有弹窗的系统退回电池优化列表页；对应 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 权限 |
| 前台服务与通知 | — | 生成期间挂前台服务避免被杀；Live Update 通知按 Thinking / Tool / Writing / Compressing 分片更新 |
| 后台任务面板 | 聊天页“后台任务” / 横屏右栏 | 列出当前会话在跑的后台命令，可看输出、终止；横屏时挂右栏不再弹层 |
| 子代理后台 | 助手 → 本地工具 | 默认后台执行、结果回投；需要结果时用 `wait=true` 在工具调用里阻塞等待，不空转、不轮询 |

### 7.10 工作区安全（安全 Tab）

| 项 | 说明 |
| --- | --- |
| 入口 | 工作区详情 → 安全（基本与文件之间的独立 Tab）；安全与工作区工具两个区块都从基本页迁到这里 |
| 数据 | `workspaces` 加 `allow_network`（默认 1）、`path_shield_enabled`（默认 0）、`path_mask_enabled`（默认 0）、`command_intercept_enabled`（默认 0）与 `command_intercept_rules`（默认空）；Room 40 → 41 → 42 → 43，`Migration_40_41` / `41_42` / `42_43` 逐列 `ALTER TABLE`，并用列存在性检查兼容从旧分支或归档安装升级的库 |
| 写入 | 每个开关一条单列 `UPDATE`，各带 `updated_at`，连点两个开关不会互相覆盖；改后端相关开关后清 `backendCache`，同毫秒改两次也不会拿到旧后端 |
| 允许联网 | 关掉后由 `libworkspace_exec.so` 在 `exec proot` 前装 seccomp 过滤器，被 proot 及全部 tracee 继承：拒绝 `socket()` 的非 `AF_UNIX` 域（含 `AF_INET`/`AF_INET6`/`AF_NETLINK`/`AF_PACKET`/`AF_VSOCK`）、`io_uring_setup`、`pidfd_getfd`；`AF_UNIX` 放行以保住 PRoot 自身的 IPC。启动器用 `execv` 换掉自己，pid / `$PPID` / `TracerPid` 都不变，`terminateProot` 与 PTY 的 kill 逻辑不受影响 |
| 失败关闭 | 启动器缺失、过滤器装不上、自检（联网必须失败 + `AF_UNIX` 必须可用）不通过时一律拒绝启动（退出码 126 / 127），不静默放行；`HostShellRunner` 声明 `supportsNetworkIsolation = false`，被要求断网时同样拒绝 |
| 生效范围 | 只覆盖 shell / 终端 / 后台命令，且只对**此后启动的进程**生效；已在跑的任务不会被 kill。应用自身（模型请求、同步、rootfs 下载）不受影响 |
| 已知不覆盖 | 已继承的 `AF_INET` fd、`SCM_RIGHTS` 传来的 fd、`AF_UNIX` 连到本机 daemon（如 `/dev/socket/dnsproxyd`）、32 位 ABI 的 `socketcall` |
| 路径屏蔽 | 挂载源落在应用私有目录且未标 `allowFromAppData` 时拒绝启动（技能 / 内置技能 / 工具输出 / 上传四个目录是显式放行的共享目录）；`/proc` 与 `/sys` 不再整体 bind，`/dev` 只逐节点给；文件工具按绝对路径读时，落点不在工作区目录或共享挂载里就拒绝 |
| 路径掩盖 | 把绑定工作区文件区的真实根路径对外显示为 `~/`：提示词、路径参数说明、结构化结果、命令输出与后台日志路径都走同一套掩盖；工具输入接受 `~` 与 `~/...` 并还原成真实路径执行，文件正文不改写。本地与 SSH 工作区都可用，默认关闭 |
| 拦截命令 | 每行一条规则：`glob:rm -rf *`（或直接写通配符）按整段匹配，`regex:` 后接正则做包含匹配，`#` 开头为注释，默认不区分大小写；同时检查整条命令与 `;` / 换行 / 管道 / `&&` 分段，`\` + 换行按 shell 续行合并后再匹配。拦截点在 `WorkspaceRepository.executeCommand` / `startBackgroundCommand`，每次执行前读库，后台命令 wrapper 只按原始命令匹配。开启时输入框里未保存的规则先落库再启用，语法错误就地提示且不允许保存 |
| 拦截边界 | 文本层面的启发式拦截，不是沙箱：引号与 `$(...)` 里的命令整段通配符匹配不到（`regex:` 覆盖面更广），写成脚本再执行任何按命令名写的规则都拦不住；交互式终端的逐键盘输入不经过这个检查。被拦下的命令按工具 JSON 回给模型（带命中规则与片段），不暴露异常栈 |
| 文案边界 | 说明里明确「PRoot 路径遮蔽 + 文件工具检查，不是系统沙箱」，不承诺无法逃逸；确认弹窗只说清后果，不替用户 kill 任务 |

## 8 提供商、模型与计费

### 8.1 多密钥与轮换

| 项 | 说明 |
| --- | --- |
| 录入 | `apiKey` 按空格、换行或逗号分隔多个 key，自动去重、去空 |
| 轮换 | `KeyRoulette` 两种：随机，或 LRU（持久化到 `cacheDir/lru_key_roulette.json`，按 `providerId` 分桶，单 key 记录最近使用时间，一天过期） |
| 停用 | `disabledApiKeys` 记住停用的 key，不参与轮换 |
| 标签 | `apiKeyLabels` 给每个 key 起名，便于在界面上辨认 |
| 失败转移 | `KeyFailoverProvider` 每次请求从轮换的 key 开始，失败时自动换下一个；流式请求一旦已经吐过内容就不再重试，避免重复输出。聊天、标题、OCR 等请求共用 |

### 8.2 提供商管理

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 分组 | 设置 → 提供商 | `providerGroups` 有序分组名与 `providerGroupAssignments`（提供商 → 分组）映射；模型选择弹窗按分组折叠展示，长按调整顺序 |
| 删除内置提供商 | 同上 | `deletedBuiltInProviderIds` 记住删过的内置 id，读盘时不再自动补回；可从“添加提供商”里恢复（用默认配置重建，不保留原 key 与模型） |
| 按域名代理 | 提供商 → 高级设置 | `providerProxies` / `providerProxyUsernames` / `providerProxyPasswords`，按接口域名分别走代理 |
| 自签 CA | 设置 → 偏好设置 → 网络 | 见 5.6 |

### 8.3 模型配置

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 模型编辑页 | 提供商 → 模型卡片 | 独立页面与横屏三栏见 3.4；身份、计费、门限、覆写不放在提供商页里维护 |
| 上下文门限 | 模型编辑页 | 只有 MAX 一个输入与预设，见 5.1 |
| 类型 | 同上 | 支持多类型模型（聊天加 OCR）；`ModelType.OCR` 让同一个模型条目可被选作 OCR 辅助模型 |
| OCR 辅助模型 | 设置 → 模型 → OCR 辅助模型，或单个模型自己的 OCR 辅助模型 | 候选顺序：模型指定 → 全局 OCR → 快速模型；提供商必须是支持视觉或 OCR 接口的一方 |
| 能力与模态 | 模型编辑页 | 图片、视频、音频、工具调用等能力标记，供模型选择器与转换器判断 |
| 覆盖配置 | 同上 | 请求头、请求体、模型参数覆盖 |

### 8.4 模型计费

| 项 | 说明 |
| --- | --- |
| 价目 | `ModelPricing`：输入、输出、缓存命中、缓存写入、缓存读取、每次请求固定费用；每项按 `priceUnitTokens(binaryUnits)` 个 token 计价，十进制口径为每 1M token，二进制口径为每 Mi token |
| 变价规则 | `PriceRule` 三种条件：时间段（本机时区）、本次请求输入 token 数、自定义表达式；按顺序匹配，第一条启用且命中的规则整张替换价目表；规则优先级与启用状态在模型编辑页维护 |
| 结算时机 | 请求开始那一刻的价目表；写进 `usage_record` 与消息统计 |
| 中途改价 | 对话循环里改价目表后，下一步请求按新价目算：`ChatRequestFactory` 每步按最新设置重新取价（`Model.repriced`），只换价格表，模型身份仍用轮次快照 |
| 在途请求 | 按开始时的价目结算，不因中途改价重算；压缩、标题、翻译等即时取设置的后台请求按最新价目 |
| 单位 | 二进制 / 十进制口径随显示设置切换 |

### 8.5 余额与额度

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 余额精度 | 提供商设置 → 获取账户余额 | 最多 12 位小数，去掉末尾 0、至少保留 2 位；`unlimited` 这类非数字文本原样显示；多 key 求和保留各自小数位 |
| 余额预警值 | 同上，开关打开时出现 | 接受 `10`、`CNY 10`、`$10`、`10 USD`、`¥10` 等写法；带单位只与同币种比较，不带单位比较第一笔（多币种以第一笔为主币种）；余额小于或等于预警值时，余额文字与图标转 error 色 |
| 余额刷新间隔 | 提供商 → 高级设置 | `quotaRefreshSeconds`，0 表示关闭；关闭后只在打开页面时查一次 |
| 额度查询 | 提供商设置 | `QuotaQuery` 支持自定义请求头与解析规则，复用 `getQuota`；WebUI 同一份 |
| 展示 | 设置页与聊天页 | 设置页最多两行；聊天页环形用量条里余额与左侧用量各占一半宽度，过长时在自己格子里省略 |

### 8.6 请求调度（ProviderGuard）

| 设置 | 行为 |
| --- | --- |
| RPM 限制 | 最近 60 秒请求数达到上限后直接拦截，提示还要等多久 |
| TPM 限制 | 最近 60 秒 token 用量加本次请求输入估算超过上限后拦截；请求开始按估算占位，结束换成真实用量 |
| 自定义时间段限额 | 多条，每条独立选择时长（分钟 / 小时 / 天 / 周 / 月）、计量（请求次数 / Token / 费用）与上限 |
| 窗口算法 | 滚动：从当前时刻往前推，用量逐条释放；固定：从起算日期时刻对齐，每满一个周期整段归零；首条请求：设定后第一条请求起算，归零后由下一条请求重新起算 |
| 自动锁定 | 多条计划；“仅一次”在指定日期时刻触发，“每天”或“每周指定一个或多个星期几”从开始日期起重复，可设截止日期；支持跨午夜；锁定期间所有请求直接拦截 |
| 覆盖范围 | 校验在 `UsageRecorder` 包住每一次模型请求的位置，聊天、标题、翻译、记忆整理、OCR 等共用同一套计数 |
| 序列化 | `ProviderSetting.guard`，随提供商配置序列化、备份与分享；`copy(apiKey = ...)` 与 `copyProvider(...)` 都不会丢 |
| 兼容 | 旧备份没有 `mode` / `anchorDate` / `anchorTime` / `effectiveAt`，反序列化后按滚动窗口处理，行为与升级前一致 |
| 历史用量 | 从 `usage_record` 读回进程启动前的部分，进程内记在内存；长窗口重启后仍有效 |

### 8.7 覆写请求命令

| 项 | 说明 |
| --- | --- |
| 位置 | 提供商 → 高级设置 → 覆写请求命令 |
| 形式 | 一条 cURL 模板，替换 OpenAI / Claude / Google 的聊天请求 |
| 占位符 | `{{apiKey}}`、`{{baseUrl}}`、`{{model}}`、`{{stream}}`、`{{body}}`、`{{messages}}`、`{{tools}}` |
| 范围 | 只对聊天请求生效；OCR、生图与余额查询仍走原请求构建 |
| 响应 | 仍按原提供商协议解析 |
| 解析 | `ai/.../RequestOverride.kt`，纯 JVM 单测 `CurlCommandTest` |

### 8.8 OCR、视频与语音

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| OCR 辅助模型 | 设置 → 模型 → OCR 辅助模型 | 把图片读成文字并固化到图片 metadata，请求里替换成文本；模型级与全局两级配置 |
| 视频消息 | 聊天页“+” → 视频 | 对所有模型开放；`encodeMedia` 按文件头识别 MP4 / MOV / 3GP / WebM / Matroska / AVI / FLV / WMV，Google provider 不再一律标 `video/mp4`；内联视频上限 20MB |
| 视频识别 | 自动 | 主模型不是 Google 时，`VideoRecognitionTransformer` 找支持视频的 OCR 辅助模型把视频读成文字，用 `<video_file_ocr>` 替换请求里的视频，结果固化到 metadata |
| 识别失败 | 视频消息下方 | 错误原因写进请求让主模型转告用户，同时经 `onInputError` 弹错误卡片；失败结果会固化但下一轮重试，补好设置后不用重发视频 |
| 静默场景 | — | 错误回调只用于聊天轮次，压缩摘要、标题生成这类只读请求保持静默 |
| DeepSeek 搜索 | 设置 → 搜索服务 → DeepSeek | `search_web` / `scrape_web` 走 `POST /v1/tools/search` 与 `/v1/tools/fetch` |
| DeepSeek OCR | 模型列表中的 `deepseek-ocr` | 走 `POST /v1/tools/ocr`（multipart，`purpose=text_recognition`），逐页文本拼成一条 assistant 消息；版面标记与坐标在进入上下文前去掉 |
| DeepSeek ASR | 设置 → 语音 → 添加 ASR 提供商 → DeepSeek | `POST /v1/tools/asr`，16 位 PCM WAV 分段上传（单段最多 120 秒、8MiB），返回文本按段拼接，中文段之间不加空格 |
| DeepSeek TTS | 设置 → 语音 → 添加 TTS 提供商 → DeepSeek | `POST /v1/tools/tts`，音色 `stella` / `tide`，输出 `wav` 或 24kHz PCM；沿用现有 150 字分片管线 |
| 与上游的差异 | — | 上游 3.3.0 也带 DeepSeek 语音；L3Hub 保留自有实现（`baseUrl` 带不带 `/v1` 都能拼出端点、中文段拼接规则、TTS 格式与 Markdown 过滤），只移植上游“停止录音先等协程退出”与 `flowOn(Dispatchers.IO)` 两处 |

### 8.9 动图与视频素材

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| 动图裁剪保留动画 | 助手详情 / 背景 / 头像选图 | 裁剪确认返回 `CropResult`：第一帧图、归一化裁剪区域（`NormalizedCrop`）与源文件是否为动图；`CroppedImage` 按裁剪区域旋转、缩放、平移后绘制，GIF / WebP / 动画 HEIF 的动画不被压掉 |
| 视频头像与背景 | 助手详情 → 头像 / 背景 | `Avatar.Video` 与 `backgroundIsVideo`：视频静音循环播放，编码支持取决于设备 MediaCodec；小于 72dp 的头像只显示一帧封面，避免一个列表挂多个解码器；背景视频的不透明度直接设在 View 上，模糊用 RenderEffect（Android 12+） |
| 聊天选图 | 聊天页“+” → 图片 | 源文件是动图时跳过裁剪直接发原图，避免 GIF 被裁成静态图 |
| 清理 | — | 头像与背景按 URL 比较，换裁剪区域不会误删同一个文件；复制、删除、备份路径都覆盖 `Avatar.Video` |

## 9 数据、备份与同步

### 9.1 分层备份格式 `.l3b`

| 项 | 说明 |
| --- | --- |
| 格式开关 | 设置 → 数据备份 → 本地 → 备份格式：`INCREMENTAL`（默认，`.l3b`）或 `FULL`（旧整份 zip） |
| 容器 | 文件头 `L3HUBBND1`，之后是若干记录：`L3B1` + `headerLen u32` + header JSON + `payloadLen u64` + payload（一段旧格式 zip） |
| 层头 | `kind`（base / delta）、`createdAt`、水位 `since`、`schemaVersion`、`deviceId`、`hasDatabase`、设置指纹、本层附件与 `deletedFiles`；只描述本层，不描述整链累计状态 |
| 追加 | 纯字节追加，已有记录不重写；尾部半截记录（断电、上传中断）读取时丢弃，下次追加前按有效长度截断 |
| 增量内容 | 按会话 `update_at` 的水位切：整条会话与消息节点、搜索行、删除墓碑、记忆、工作区、附件登记、媒体创作、用量流水，以及这段时间变化或新增的附件；没有时间戳的小表（分组、收藏）整表带上 |
| 远端形态 | WebDAV / S3 不能原地追加，一个备份集是 `backup_x.l3b`（带文件头）加 `backup_x.l3b.d001…`（裸记录）；恢复时按序拼成一份完整包，删除时整套一起删 |
| 重开链 | 无可接链、链状态丢失、结构版本变化、`hasDatabase` 与链首不同、层数达到 10、链首超过 7 天、链首属别的设备；远端追加前还核对链首对象是否仍在 |
| 水位 | 取上一层创建时刻往前让 2 秒，导出期间正在写入的会话宁可下次多带一遍，也不漏掉 |
| 幂等 | 增量合并按主键补、对端较新整条替换，重复应用同一层不产生第二份数据 |
| 设备身份 | 存在应用私有目录的偏好里，只用于决定能否接着追加 |
| 兼容 | 旧 zip 的恢复路径未改，`.l3b` 只是在外面多包一层；协议 2 的构建之间仍按增量 zip 互换，协议 3 起改走 `.l3b`，接收侧按文件头识别，旧构建收到未知方法会失败、调用方据此降级 |
| 原版兼容导出 | 设置 → 数据备份 → 本地 → 导出为原版 RikkaHub 兼容包：整份 zip。库的 `user_version` 改到原版 3.3.0 的 34、`room_master_table` 的结构指纹换成原版编译进去的那个；设置里原版解码会报错的多态取值与枚举按最近值降级或丢弃：`OCR` 模型、本地工具 `sub_agent`、视频头像，以及 `minimal` / `ultra` 思考档与 `off` 背景；附件只收原版白名单目录，路径改写到 `me.rerere.rikkahub`。原版升级数据库版本后要同步常量 |

### 9.2 备份范围

| 项 | 说明 |
| --- | --- |
| 包内容 | `settings.json`、数据库快照，以及 `upload/`、`images/`、`skills/`、`fonts/`、`media_creation/` |
| 新增目录 | `images/`（AI 生图输出）加入备份范围，否则换包名恢复后生成的图片找不回来；旧备份没有该目录，恢复时跳过 |
| 不备份 | `workspaces/` 不参与：文件可能很大，换设备后 proot 路径会变，按需自行导出；`drafts` 与工作区同属运行时状态 |
| 软链 | 一律跳过，不下探也不打包；软链可能指向目录之外或成环，跳过并记警告日志，不再让整份导出作废 |
| 未完成文件 | `media_creation` 下 `.partial` 结尾的文件不入包（下载完才改名） |
| 提醒 | 上游功能：开关、1 / 3 / 7 / 14 / 30 天间隔、上次备份时间；L3Hub 改为 `visible` 注册以走展开动效 |

### 9.3 恢复

| 项 | 说明 |
| --- | --- |
| 恢复选项 | 内容分设置 / 聊天记录 / 文件，方式分合并 / 覆盖；默认合并、三项全选，覆盖模式额外给一次警示；选择随待安装目录存到下次启动 |
| 合并 | 不替换库文件，`DatabaseMerge` 在启动早期用原生连接把备份库里缺的行补进现有库，整个合并一个事务、按主键去重；消息节点、FTS、附件登记、用量流水等按专门规则处理 |
| 覆盖 | 整库换成备份的库 |
| 待安装目录 | 恢复一律先落 `pending`（`payload/`、`options.json`、`journal.json`），全部安装前原子改名；失败进 `failed-*` 并回滚 `originals/`；中断的安装下次启动按 journal 续做 |
| 安装时序 | `RikkaHubApp` 在 Koin / Room / SettingsStore 之前先 `applyPendingRestore`，再 `PendingDelta.applyPending`；运行中的进程换不掉数据库 |
| 附件路径改写 | `settings.json` 整段正则替换；数据库遍历所有非 FTS 文本列，每列取样最多 4 个前缀后 `REPLACE()` 批量改；兼容 `file://` 与裸路径、`/data/user/N` 与 `/data/data`，前缀相同则不动，可重复执行 |
| SSH 凭据 | 解不开的密文段丢弃并回写，界面据实显示“未填写” |
| 应用语言 | 只有覆盖模式把 `appLanguageTag` 写回 SharedPreferences，合并模式保留当前语言 |
| `.l3b` 物化 | 取最后一条完整的链；base 层的库落到待安装目录，后续 delta 按序 `SyncDelta.apply` 打进同一副本；对不上 `user_version` 直接失败，不留半份数据；设置取最后一个带设置的层，附件逐层覆盖 |
| 纯增量包 | 没有 base 层的 `.l3b` 不进整份恢复，交 `PendingDelta` 在启动时直接合并进现有库 |
| 校验取舍 | 手动与云端恢复做整库 `integrity_check`；IPC 同步传的归档跳过（字节已由 zip CRC 校验，1.2GB 整库扫一遍几十秒），坏库仍会在 Room 打开时报出来 |
| 设置迁移 | `settings.json` 先过 `SettingsJsonMigrator`，再解码并要求 `init == true`，否则整份恢复中止；迁移后的值连生成 ID 一起写回，重启与重试保持一致 |

### 9.4 版本同步（跨构建 IPC）

| 项 | 说明 |
| --- | --- |
| 入口 | 设置 → 数据备份 → 版本同步 |
| provider | 每个构建导出 `<applicationId>.sync`（`exported=true`），方法走 `ContentProvider.call`，不塞 Binder 事务；中转文件经 `openFile` 只读取走 |
| 信任 | 正式版 / Canary / Nightly 签名密钥不同，signature 级权限反而挡人，改为按 UID 反查包名，且同 UID 的包必须全在可信清单内；数据中心也在清单里 |
| 清单 | 先换清单：会话只给 `id` 与 `update_at`，墓碑单独一段，文件只给相对路径与字节数；超过 400 个待补文件就请对端整份目录打过来 |
| 水位 | 每端各记“上次成功同步到对方哪个时刻”，拉取用对方写入时间、推送用自己写入时间，取开始同步那一刻；存独立 SharedPreferences，不随设置导入导出 |
| 删除墓碑 | `sync_tombstone(kind, target_id, deleted_at)` 表达“对方删了什么”，保留 180 天；表不进 Room 实体，每次开库 `IF NOT EXISTS` 建，避免为它把数据库版本推到 39 |
| 增量 SQL | `DeltaSync.export/apply` 在 `:syncproto`，app 与数据中心共用；导出整段包在一个事务里钉住写连接（ATTACH 被 SQLite 判成只读，池化会把后续建表派给另一条连接），DETACH 另开空事务回到同一连接 |
| 协议 3 | 对端自报 ≥3 时用 `exportBundle` 取一层（base 或 delta），否则退回增量 zip；自报值为常量表达式，`PROTOCOL_VERSION`（增量）仍为 2 |
| 不压缩 | 同设备中转的归档用 `Deflater.NO_COMPRESSION`；手动备份与 WebDAV / S3 上传仍压缩（那里省的是网络流量） |
| 结构上报 | 新增 `schema` 方法，直接读运行中的 `sqlite_master`，报库版本、`identity_hash`、页大小、体积、主表行数与全部表 / 索引 / 触发器 / 视图 DDL，不依赖编译期导出的 schema 文件 |
| 状态提示 | 对方未装、无响应、已有一份待重启恢复、库版本比本机新、本机有待重启恢复，各自一句文案并禁用按钮 |

### 9.5 数据中心

| 项 | 说明 |
| --- | --- |
| 形态 | 独立应用 `com.l3hub.database.wfadnf`（`:datacenter` 模块），单独的桌面图标，与 L3Hub 一并构建 |
| 用途 | 在本机各构建（正式版 / Canary / Nightly / 改过包名的分支）之间搬运数据，不依赖备份文件，全部经 ContentProvider 走 IPC |
| 结构上报 | 每个构建报运行中的 `sqlite_master`；数据中心把结构与数据分开处理，结构由目标自报、数据按目标结构重建，于是跨版本、跨分支都能投递 |
| 页面 | 构建、快照、数据库、同步四页 |
| 构建发现 | 已知包名照旧列出（未装显示“未安装”）；未知包必须真答上 `ping` 且自报包名一致才收进列表；历史遗留的既非已知构建又无快照的记录在加载索引时清掉，有快照的保留 |
| 快照仓库 | `files/hub/index.json`、`packages/<包名>/snapshots/<id>/{rikka_hub.db,schema.json}`、`packages/<包名>/mirror/<相对路径>`；每包留最近 3 份，最近的“同步前备份”始终保留 |
| 数据库浏览 | 运行中的库只走 `schema`，无内容；快照只读打开，可看结构（行数、列、索引触发器视图 DDL、前 40 行）、会话（最多 300 条，读消息节点里的正文与附件路径）、附件（`managed_files` 最多 500 条加镜像目录统计）；读取失败显示原因，不静默为空 |
| 导出裸库 | SAF 选位置，文件名 `<label>_rikka_hub_<yyyyMMdd_HHmmss>.db`；快照直接复制，运行中的库先落一份不带附件的快照再复制；不压缩、不打包 |
| 跨结构换算 | 按目标建表语句重建空库，逐表按列名取交集抄数据；目标多出的列用自身 `DEFAULT`（无默认值且非空则整表跳过并报告），源多出的列丢弃并记录；`message_fts` 连 rowid 一起抄，`message_fts_rowid` 按抄完的索引重建；写回目标 `identity_hash` 与 `user_version` |
| 合并 / 替换 | 合并先把目标现状拉一份作回滚点，再在副本上合（墓碑先落地、对端较新的会话整条替换、缺的补、分组收藏补缺、工作区与记忆按 `updated_at` 取新、用量流水只补本地新会话名下）；替换整库换掉，附件以镜像为准并清掉目标多出来的；目标库七张计数表全为 0 时合并退化成整库投递 |
| 增量拉取 / 投递 | 协议 3 起拉取第一次要 base 层，之后只取水位之后的层并套在上一份快照副本上（快照本身仍是整份库）；合并模式投递第一次整库并记时刻，之后按 `pushWatermark` 导一层增量以 `.l3b` 投给目标；结构不一致或替换模式仍走整库 |
| 附件差异 | 按清单与“路径 + 字节数”差异分批补，单批最多 400 个文件；内容变了但大小恰好相同的会漏一次 |
| 归档不压缩 | 同设备中转一律不压缩；1.2GB 的库压缩 level 6 约 70 秒，整份复制 0.7 秒 |
| 出包 | `DB-v*.*.*` tag 或手动触发，产物 `L3Hub-DataCenter-DB-v*.apk`，内含 `libsimple.so` 供 simple 分词器注册；CI 核对 tag 与 `versionName` 一致 |
| 边界 | 目标构建需先更新到含数据中心授权的版本；跨结构换算只做列级映射，字段含义与 JSON 内部结构变化不在自动换算范围内 |

### 9.6 云端备份与素材存储

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| WebDAV 增量备份 | 设置 → 数据备份 → WebDAV | `incremental=true` 时按链上传 `.l3b`（首层整份、其后裸记录）；列目录时把 `xxx.l3b` 与其 `.d001…` 归成一个条目 |
| S3 增量备份 | 设置 → 数据备份 → S3 | 同上，`rikkahub_backups/` 前缀下按链累积对象；不用增量时仍是每次重打的整份 zip |
| 云端恢复 | WebDAV / S3 | 与本地恢复共用恢复选项与同一套待安装目录，不再只有整份覆盖一条路 |
| 备份项选择 | WebDAV / S3 配置 | 数据库与文件两类勾选；上游功能，L3Hub 继续往下传 |
| 素材上传后端 | 设置 → 媒体 → 素材存储 | `S3` 或 `WebDAV` 二选一，`RemoteFileStore` 抽象为 `RemoteObjectStorage`，上传后取临时地址供只接受 URL 的接口使用；缓存键含后端类型，换后端不复用旧映射 |

### 9.7 导入与导出

| 功能 | 入口 | 说明 |
| --- | --- | --- |
| Markdown 聊天导入 | 设置 → 数据备份 → 本地 → 从其他 APP 导入 → 从 Markdown 导入 | 认 `**User**:` / `User:` / `## User` 三类标记（含中文“用户 / 助手 / 系统”），代码块内不切分，`# 标题` 作会话标题，`Exported on …` 行忽略 |
| XML 聊天导入 | 同上 → 从 XML 导入 | 支持 `<message role="user">` / `<content>` 与 `<user>` / `<assistant>` 两种写法，根节点下多个会话分别导入 |
| DeepSeek ZIP 导入 | 同上 → 从 DeepSeek 导入 | 上游 3.3.0 功能，本仓库文件与上游一致 |
| SillyTavern 角色卡 | 助手编辑 → 导入 | 上游功能，L3Hub 只改按钮来源与样式路由 |
| 调色板导入导出 | 设置 → 主题 → 调色板 | 外套 `ExportData`，导入也接受裸 `PaletteSetting`；`data` 为空或字段缺失即失败并给原因 |
| 日志导出 | 日志页 | 直接序列化界面用的 `LogEntry`，文件名 `l3hub-logs-<时间戳>.json` |

### 9.8 设置容错与数据库

| 项 | 说明 |
| --- | --- |
| 宽松解码 | 提供商、媒体生成、TTS、ASR 这类多态列表整体解码失败时改为逐条解码，只丢认不出的那一条（例如别的分支写进来的 `deepseek-account`），不再让整份设置读不出来导致应用起不来 |
| 不再 halt | 判定为 `SerializationException` 才降级；连 JSON 数组都解析不出来时记错误并返回空列表；读盘失败退回默认设置继续启动，`persisted` 同步设为默认值，之后只写改过的字段，不拿默认值盖掉磁盘原数据 |
| 合并语义 | 恢复的合并模式只合并用户维护的集合（提供商、助手、提示词、主题、服务商、MCP、工具覆写、世界书、快捷消息等），同 id 以当前为准、缺的模型补进来；单值偏好（主题模式、模型选择、界面与网络偏好、语言）不被备份改动 |
| 字段守卫 | 新增 `Settings` 顶层字段必须同时进 `SettingsFields.SETTINGS_FIELDS` 与 `PreferencesStore` 的键，否则 `SettingsFieldsTest` 失败；`backup_format` 已有键与样本值 |
| 数据库版本 | `AppDatabase` version 43；35→36 加文件夹工作区两列，36→37 加 `usage_record.cost`，37→38 补齐上游的 `message_node(conversation_id, node_index)` 索引与 `workspaces.storage_mounts`，39→40 加 `is_archived`，40→41 加工作区安全的 `allow_network` / `path_shield_enabled`，41→42 加 `path_mask_enabled`，42→43 加 `command_intercept_enabled` / `command_intercept_rules` |
| 迁移策略 | 上游 32→33 的 schema 与 fork 同名但内容不同，不照搬，改为一次性 `Migration_37_38` 补齐；每个手写迁移前后打 `DatabaseMigrationTracker` 标记，恢复阶段失败时能定位卡在哪一步 |
| schema 文件 | 补 `35.json`，按实际结构修正 `33.json` / `34.json` 的 `identityHash` 与 `createSql`，让 Room 下次升版时能找到完整链条 |

## 10 构建、测试与发布

### 10.1 渠道

| 通道 | tag | 变体 | 包名 | Release |
| --- | --- | --- | --- | --- |
| 正式版 | `v3.3.0.2`、`v3.3.0` | `githubRelease` | `com.rikkahub.l3hub.wfadnf` | 正式 Release，自动成为 latest |
| Canary | `Canary-Build` | `githubRelease` + `-PappIdSuffix=.canary` | `com.rikkahub.l3hub.wfadnf.canary` | Pre-release，滚动覆盖同一 Release |
| Nightly | `Nightly-Build` | `githubDebug` | `com.rikkahub.l3hub.wfadnf.debug` | Pre-release，每夜自动 |
| 旧预览 | `v3.3.0-preview.102` | `githubDebug` | `com.rikkahub.l3hub.wfadnf.debug` | Pre-release，仅历史兼容 |

三个包名互相独立，正式版、Canary、Nightly 可同装在一台手机上，数据互不影响。

### 10.2 出包与产物

| 项 | 说明 |
| --- | --- |
| 正式版产物 | `L3Hub-<tag>-arm64-v8a.apk`，单包含全部功能，附 `.sha256` |
| 产物形态 | 每个通道只产出一个 APK，不再区分含不含 LiteRT 的两个版本 |
| 测试通道 | Canary / Nightly / 旧预览各出单包，功能与正式版一致 |
| 轮询通道资产 | 滚动 tag 的 Release 每次删掉本次未产出的旧资产，下载列表不留上一版的包 |
| 发布说明 | 按“上一个 tag..本 tag”的提交生成；正式版取区间时排除预发布 tag，预发布反过来不排除；`ci:` / `test:` / `build:` 开头或作用域为这三者的提交不进入说明；超过 60 条截断；Canary / Nightly 用说明末尾的 `<!-- canary:from=… head=… -->` 记起点 |

### 10.3 版本号与签名

| 项 | 说明 |
| --- | --- |
| 版本号 | `versionCode` 每次递增，`versionName` 形如 `L.3.3.0.4`，与 tag 对齐；三段 tag 要求 `L.<tag 去 v>.NNN`，四段 tag 直接用 `L.<tag 去 v>` |
| 递增校验 | `versionCode` 必须大于上一个正式版 tag，否则覆盖安装时系统会当成没更新；滚动通道的 tag 不带版本号，不核对前缀 |
| 正式版密钥 | 走 repository secrets 四项：keystore base64、store 口令、alias、key 口令；流程还原到 `$RUNNER_TEMP` 并写入 `local.properties` |
| 指纹校验 | Release 变体的签名证书 SHA-256 与 `build-apk.yml` 中写死的值比对，不符即失败，避免 secret 被换后一路绿灯发出去 |
| 调试包密钥 | Nightly 与旧预览用仓库里公开的 `keystore/l3hub-debug.jks`，无保密价值，流程跳过密钥还原 |
| 密钥备份 | release key 丢失后无法再发出能覆盖安装的更新，需单独备份 |

### 10.4 CI

| 工作流 | 触发 | 内容 |
| --- | --- | --- |
| `ci.yml` | push 到任意分支 | JVM 单测；`Web UI typecheck` job 跑 `pnpm run typecheck` |
| `build-apk.yml` | `v*` / `Canary-Build` / `Nightly-Build` tag、Nightly schedule、手动 | 校验 tag 与版本号、装 web-ui、按渠道选变体与包名、出包、核对签名、建 Release |
| `build-datacenter.yml` | `DB-v*.*.*` tag 或手动 | 出数据中心 APK，核对 `versionName`，附 `libsimple.so` |
| NDK 缓存 | — | `:terminal` 与 `:workspace` 的 CMake 需要 NDK 28.2.13676358（约 700MB），两个工作流都缓存；不缓存时现下，曾出现下载包损坏导致整轮失败 |

### 10.5 工程约束

| 项 | 说明 |
| --- | --- |
| 本机不编译 | Termux 上不跑 Gradle；验证走 CI 单测与云端 runner，本机只做静态检查与文档 |
| Debug 按 release 编译 | `debug` 变体 `isDebuggable = false`，包名与 debug 签名不变，仍可覆盖安装；安装时 ART 做 AOT，启动与滚动快于调试构建，体积由 57MB 降到 42MB |
| R8 | `optimization { enable = true }` 默认注释掉：R8 在这台机器上单步要 8 分钟，改一行再出包太慢；最终版或 CI 再开 |
| 国际化 | `tools/i18n`（Bun）增删与翻译字符串；页面级 key 带页面前缀 |
| 单元测试 | 导航、聊天发送判定、数字草稿、模型草稿、MAX 预设、自动压缩触发、命令策略、引导、设置字段等纯逻辑均有 JVM 用例 |

## 11 与上游的边界

### 11.1 未并入或有意保留的差异

| 项 | 说明 |
| --- | --- |
| SSH 跳板机 | 上游把连接重构成 endpoint 加 `ProxyJump` 隧道，与 fork 的认证失败指纹、远程目录探测改动叠在同一段代码上；本仓库保持自有 SSH 实现，`SshJumpHostTest` 不引入。以后要跳板机，需要把两处修复移植到新的 `connectSession` / `SshProbeResult` 上 |
| 自动压缩开关 | 上游在偏好设置里重新加了全局开关与触发比例，L3Hub 仍按助手配置，`Settings` 不加那三个字段，偏好页也不加对应条目 |
| 深链与 action | `AndroidManifest.xml` 仍是 `rikkahub://`，action 仍是 `me.rerere.rikkahub.action.*`；两版共存时外部应用触发这些会弹选择器。要彻底分开需同步改 `res/xml/shortcuts.xml` 与 `RouteActivity` |
| 网关移植内容 | 只移植数据侧能力（用量条、额度、引导、子代理、文件夹绑定），不移植网关的配色、MD3 换肤、模型菜单折叠与流式篡改（如句末加“喵”） |

### 11.2 上游来源、L3Hub 局部改造

| 功能 | 上游来源 | L3Hub 的改动 |
| --- | --- | --- |
| 消息概览 | `ChatListSwipe.kt` / `ChatListPreview.kt` | 删掉自有内联实现后沿用上游；保留“滚回最新消息用短动画” |
| 顶栏三点菜单与导出面板 | `ChatPageMenu` / `ChatExportSheet` | 保留自有 XML 导出格式；消息多选与长按分享共用同一份选择状态 |
| 统计页 | `StatsPage.kt` | 增加按模型价目估算消耗金额，切换与刷新带动态模糊 |
| 多色网格背景 | `MeshGradientBackground.kt` | 改成四光斑配色与 31 秒色相慢时钟 |
| AMOLED 纯黑 | `Theme.kt` | 压黑在 `UiSlots` 位置层的优先级高于调色板底色槽 |
| 快捷消息 | `QuickMessagesPage.kt` | 拆出第二个“引导提示词”Tab，预设单独存 |
| 终端模块 | `:terminal`（termux-app） | 新增横屏终端看板，共用同一批会话 |
| 工作区共享存储挂载 | 3.3.0 | 保留上游实现，未另起一套 |
| 技能 | `SkillsTools.kt` | 详情页与工具输出按 Markdown 渲染 |
| 媒体生成 | `:mediagen` | 生图输出目录并入备份范围 |
| 悬浮聊天窗 | FloatingX | 新增面板宽高、预览高度与悬浮球图标参数 |
| 备份提醒 | `ReminderTab.kt` | 条件注册改 `visible`，卡片样式路由到 `ui/style` |

### 11.3 平台与实现限制

| 限制 | 说明 |
| --- | --- |
| 屏幕方向 | Android 16 起，targetSdk 36+ 在最小宽度 ≥ 600dp 的屏幕上忽略固定竖屏 / 横屏；`PROPERTY_COMPAT_ALLOW_RESTRICTED_RESIZABILITY` 只恢复 resizability，不恢复方向锁，API 37 起连这个属性也没有，所以没有加 |
| Miuix 覆盖 | 只迁移骨架组件与已改造页面，未迁移的页面在 Miuix 档保持原生外观，属分阶段状态 |
| 视频播放 | AVC / HEVC / AV1 / VPX 能否播放取决于设备 MediaCodec，容器由 ExoPlayer 负责；小尺寸头像只取一帧封面，避免列表挂多个解码器 |
| 数据中心 | 目标构建需先更新到含授权 provider 的版本；附件按“路径 + 字节数”判断是否需要重传，内容变了但大小恰好相同的会漏一次；跨结构只做列级映射 |
| 备份 | `workspaces/` 不参与备份；软链不打包；`.l3b` 的远端形态是多个对象，恢复时需要整套对象都在 |
| 压缩与截断 | 自动压缩不留保留区，摘要请求按正常对话组装；provider 流式中途报超限时这一轮直接失败，不整轮重跑 |

### 11.4 文档维护

- 新增 fork 功能时，在对应章节补一行“功能 / 入口 / 说明”，并同步 `docs/` 下的专题文档。
- 实现细节、取舍过程与失败记录写 `FORK.md`；本文只保留可验收的行为与入口。
- 涉及观感、手势、解码器、跨进程同步的条目，在真机验证前不要标为已验证。

# L3Hub · M3 Web 输入框样板

参考 `/storage/emulated/0/Download/GLM 5.3 Flash.html`（「从一行，到两行」输入卡展开演示），
用 Material 3 Web 重做的**只有输入框**的样板页。没有页眉、HUD、锚定标线、逐字动画和重播——
原演示里属于输入框的语义全部保留，其余全部去掉。

这份样板同时是「逐步迁移 Java」路线里 **WebView 方向**的模板：页面本体是
`@material/web` 组件，宿主是 Java（`android/ComposerWebActivity.java`），
交互结果通过 `window.AndroidComposer.send(text)` 桥回 Java。

## 结构

```
demo/composer/
  index.html                       样板页（单文件：结构 + 样式 + 行为）
  vendor -> ../m3/vendor           依赖复用 demo/m3 的 vendor（符号链接）
  android/ComposerWebActivity.java WebView 宿主（Java 模板，不在编译路径里）
```

## GLM → M3 Web 映射

| GLM 原件（`GLM 5.3 Flash.html`） | 本样板的 M3 Web 落点 |
| --- | --- |
| 自绘 `.composer` 容器（68→122px、22px 圆角） | 自绘容器保留；圆角走 `--md-sys-shape-corner-extra-large`（28px），底色 `surface-container`，描边 `outline-variant`，展开描边换 primary 32% |
| 透明 `textarea` | `md-filled-text-field`，token 重定：容器透明、指示线归零、圆角归零，光标 `primary`，占位 `on-surface-variant` |
| 麦克风 / + / 菜单（描边方钮） | `md-filled-tonal-icon-button`（M3 圆钮，带 ripple 与 state layer） |
| 发送钮（有内容时变柠檬绿实心） | 常态 `md-filled-tonal-icon-button`，有内容时切 `md-filled-icon-button`（primary 实心） |
| 模型胶囊（圆点 + 名称 + 箭头） | `md-assist-chip elevated`，默认槽放圆点 / 等宽字体名称 / expand_more 箭头 |
| 「+」附加面板 | `md-menu`（`quick`，锚定 + 按钮，向 anchors 顶部对齐）+ `md-menu-item` |
| Toast（柠檬绿圆点） | M3 Snackbar 形态：`inverse-surface` 底、`inverse-on-surface` 字、`inverse-primary` 圆点 |
| 柠檬绿 `#C8F551` 直写 | 只作为 MCU 种子色；48 个 `--md-sys-color-*` 由 `material-color-utilities` Tonal Spot 现场生成，明暗随系统 |
| GLM 缓动 `cubic-bezier(.3,.75,.2,1)` | 保留为 `--ease-spatial`（近 M3 emphasized），淡入淡出用 M3 standard |

故意砍掉 / 简化的地方：

- 逐字模糊渐变的占位文案动画：改为展开/收起时直接换 `placeholder`；
- HUD、锚定标线、重播、页眉：整段删除（「仅有输入框」）；
- GLM 第三项「屏幕截图」换成「附件」（图标集里有现成的 `attach_file`，截图图标不在其中）；
- GLM 的 44px 圆角方钮换成 M3 圆形 icon button（README 不追求像素级复刻，语义对齐）。

行为与 GLM 完全一致的部分：聚焦展开（单行→双行、底边固定向上生长、按钮坐标不动、
胶囊与右侧工具错峰滑入）；失焦且为空时收起；点击外部 / Esc 收起；有内容保持展开；
Enter 发送；空内容发送抖动提醒；发送后清空并收起；模型胶囊循环切换并同步展开态占位文案。

## 跑起来

```bash
cd demo
python3 -m http.server 8799
# 浏览器打开 http://127.0.0.1:8799/composer/
```

ES module + import map 不支持 `file://` 直开（vendor 是符号链接，`http.server` 会正常跟随）。
需要支持 ES module、import map、`color-mix()` 的现代浏览器。

主题跟着系统明暗走；柠檬绿种子下 dark primary ≈ `#BACF83`，light primary ≈ `#536525`。

## 接入 Android（Java 宿主）

`android/ComposerWebActivity.java` 是可直接落地的模板，步骤写在其 javadoc 里，概要：

1. `cp -rL demo/composer/index.html demo/composer/vendor → app/src/main/assets/composer/`
   （`cp -rL` 解符号链接；页面 importmap 用 `./vendor` 相对路径，不用改）；
2. Java 文件复制到 `app/src/main/java/me/rerere/rikkahub/ui/views/web/`；
3. Manifest 注册 `<activity android:name=".ui.views.web.ComposerWebActivity" android:exported="false" />`。

要点：只装载 assets 自带内容（不开网络加载）；`@JavascriptInterface` 只暴露 `send(text)`，
回调在桥线程、UI 操作 `post` 回主线程；页面用 import map，需要 WebView（Chromium）≥ 105，
更老设备走 androidx.webkit `WebViewAssetLoader`；状态栏/导航栏透明，底部内边距由页面
`env(safe-area-inset-bottom)` 处理。

## 验证过什么

Termux 环境没有图形浏览器、不执行 Gradle/javac（见 `docs/native-java-chat-migration.md`
的验证边界），本次做的是文本级与运行时逻辑验证：

- 内联 module script 抽取后通过 `node --check`；
- 自写 import 闭包检查器：从页面 10 条 import 出发，按 import map 递归解析，109 个
  vendor 文件全部落盘存在（含 lit / tslib / MCU 依赖链）；
- MCU 冒烟：Node 里直接跑 vendored material-color-utilities，用种子色 `#C8F551`
  按 Tonal Spot 生成明暗两套 48 roles，输出正常（dark primary `#BACF83`、
  light primary `#536525`）；
- `android/ComposerWebActivity.java` 只做源码审阅，未编译。

浏览器渲染、WebView 内 import map 行为、真机键盘与手势均未实测；接入 App 后按
`docs/native-java-chat-migration.md` 的真机验收清单走一遍。

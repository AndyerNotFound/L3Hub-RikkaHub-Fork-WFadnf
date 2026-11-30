package me.rerere.rikkahub.ui.views.chat

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.R as AppCompatR
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.OneShotPreDrawListener
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.transition.Transition
import androidx.transition.TransitionManager
import com.google.android.material.R as MaterialR
import com.google.android.material.card.MaterialCardView
import com.google.android.material.shape.CornerFamily
import com.google.android.material.transition.MaterialContainerTransform
import me.rerere.rikkahub.R
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 公用选择菜单：点击某个按钮，在原地长出一张选择卡。
 *
 * 展开 / 收起走 [MaterialContainerTransform]：从触发按钮那一小块，
 * 原地长成整张菜单卡。不是淡入淡出，也不是缩放 —— 容器变换的起点是按钮的屏幕矩形，
 * 所以看起来是「这个按钮变大了」，而不是「旁边冒出一张卡」。
 *
 * [PopupWindow] 铺满窗口。透明背景层接收菜单外的点击，占位 View 提供锚点矩形，
 * 可滚动区域容纳各组菜单卡。容器变换绘制在弹层根的 overlay 上。
 *
 * 为什么不用 M3 的 `DropdownMenu`：它内部的进出场是 `DropdownMenuContent` 里写死的
 * scale + alpha（`ExpandedScaleTarget` / `ClosedScaleTarget`），没有参数可以覆盖，
 * 也拿不到它内部那两个 View。
 *
 * 边缘避让复用 M3 的规则（`DropdownMenuPositionProvider`）：
 * 优先在按钮下方展开，放不下就翻到上方；水平方向超界就向内收，同时保持与按钮的边对齐。
 *
 * 用法：
 * ```
 * val menu = NativeSelectMenu(context)
 * menu.addHeader("会话文件夹")
 * menu.addItem("未归类", null, true) { ... }
 * menu.addItem("工作", folderIcon, false) { ... }
 * menu.addDivider()
 * menu.addItem("新建文件夹", addIcon, false) { ... }
 * menu.show(anchorView)
 * ```
 */
class NativeSelectMenu(private val context: Context) {

    /**
     * 往菜单项的图标位里填东西。
     *
     * 抽成接口而不是直接收 `ComposeView`：这个类要保持纯 View，
     * 不依赖 Compose 运行时，方便单独预览和测试。
     *
     * 为什么需要它：菜单项的图标在调用方是 Compose 的 `ImageVector`（HugeIcons），
     * 这里拿不到 pathData —— 那些图标是编译后的 `ImageVector.Builder` 字节码调用序列，
     * 不是资源文件。所以图标交给 Compose 渲染，容器与动画归这里。
     */
    interface IconBinder {
        /**
         * 这一项有没有图标。没有就不占位，文字直接靠左 ——
         * 否则空槽会留下 20dp + 12dp 的空白。
         *
         * @param index 第几项（按 [addItem] 的添加顺序，不含 header 与 divider）
         */
        fun hasIcon(index: Int): Boolean

        /**
         * @param container 目标容器（菜单项里那个 20dp 的图标位）
         * @param index     第几项（按 [addItem] 的添加顺序，不含 header 与 divider）
         * @param tint      图标着色。危险项是 error 色，其余是 onSurfaceVariant
         */
        fun bindIcon(container: ViewGroup, index: Int, tint: Int)
    }

    /** 菜单里的一行。分组标题与分隔线也用它表示，[kind] 区分。 */
    class Item internal constructor(
        val kind: Kind,
        val label: String?,
        /** 第二行小字。null 表示单行项。 */
        val subtitle: String?,
        val iconRes: Int?,
        val selected: Boolean,
        val enabled: Boolean,
        val destructive: Boolean,
        val action: (() -> Unit)?,
        /** 长按时的动作。null 表示不支持长按。 */
        val longAction: (() -> Unit)?,
        /** 属于第几组。同组的项连成一张卡。 */
        val groupIndex: Int,
        /** 第几项（只数 ENTRY），给 [IconBinder] 用。 */
        val entryIndex: Int,
    ) {
        enum class Kind { ENTRY, HEADER, DIVIDER }
    }

    private val items = ArrayList<Item>()

    /** 当前分组序号，[startGroup] 递增。 */
    private var currentGroup = 0

    private var popup: PopupWindow? = null
    private var closing = false

    /** 关闭时要不要回调 `onDismiss`。宿主主动关时为 false。 */
    private var notifyOnDismiss = true
    private var pendingAction: (() -> Unit)? = null
    private var dismissListener: (() -> Unit)? = null
    private var iconBinder: IconBinder? = null
    private var theme: NativeChatTheme? = null
    private var transformDurationMillis = 300
    private var animationsEffective = true

    /**
     * 运行期调色板。菜单是用静态的 `Theme.L3Hub.NativeChat` inflate 的，
     * 那套是 Neko 的青绿色卡；不接这一份，菜单配色就跟界面其余部分对不上。
     *
     * 菜单**开着**的时候换调色板（用户在设置里切主题、系统进夜间模式）要重刷一遍：
     * [colorAttr] 是现读的，但已经渲染出来的 View 不会自己回去重读。
     * 重刷的做法是把内容整块重建一次 —— 逐项改颜色要覆盖卡片、分隔线、标题、
     * 主标题、副标题、图标、对勾七处，漏一处就是一块不对的颜色。
     */
    fun setTheme(value: NativeChatTheme?) {
        val changed = theme !== value
        theme = value
        if (!changed || !isShowing) return
        val shown = popup ?: return
        // 重建内容：与 show() 里那一段同一条路径（先清空、再按 items 重铺）。
        // 不动位置与可见性 —— 用户正看着这张菜单，不该跳一下
        val root = shown.contentView as FrameLayout
        val groups = root.findViewById<LinearLayout>(R.id.l3_native_select_groups)
        val firstCard = root.findViewById<MaterialCardView>(R.id.l3_native_select_card)
        // 先把第二组起的那几张卡摘掉（首卡留在 XML 里的位置上）
        for (i in groups.childCount - 1 downTo 1) groups.removeViewAt(i)
        val itemContainer = firstCard.findViewById<LinearLayout>(R.id.l3_native_select_items)
        itemContainer.removeAllViews()
        bindItems(groups, firstCard) { action -> dismissWithAnimation(shown, action) }
    }

    /** 菜单自行关闭（点选、点外部或系统返回）时通知宿主。 */
    fun setOnDismissListener(listener: (() -> Unit)?) {
        dismissListener = listener
    }

    fun setIconBinder(binder: IconBinder?) {
        iconBinder = binder
    }

    /** 系统关掉动画时直接切。 */
    fun setAnimationsEnabled(enabled: Boolean) {
        animationsEffective = enabled
    }

    /**
     * 容器变换时长。
     *
     * 调用方从 Compose 的「动画速度」档位读出来传进来 —— 这个类读不到
     * `MaterialTheme.motionScheme`。
     */
    fun setTransformDuration(millis: Int) {
        transformDurationMillis = max(1, millis)
    }

    /** 清空已加的项。桥接层在每次展开前重建内容时调用。 */
    fun clearItems(): NativeSelectMenu {
        items.clear()
        currentGroup = 0
        return this
    }

    /** 加一个可选中的项。[selected] 决定右侧是否打勾。 */
    fun addItem(
        label: String,
        iconRes: Int? = null,
        selected: Boolean = false,
        action: (() -> Unit)? = null,
    ): NativeSelectMenu = addItem(label, iconRes, selected, true, false, action)

    /**
     * 加一个项，带禁用与危险色。
     *
     * @param enabled     false 时置灰且不可点
     * @param destructive true 时文字与图标用 error 色（删除这类不可逆操作）
     */
    fun addItem(
        label: String,
        iconRes: Int?,
        selected: Boolean,
        enabled: Boolean,
        destructive: Boolean,
        action: (() -> Unit)?,
    ): NativeSelectMenu = addItem(label, null, iconRes, selected, enabled, destructive, action, null)

    /**
     * 加一个双行项：标题 + 副标题。
     *
     * [longAction] 非空时支持长按 —— 快捷消息菜单用的就是这种：
     * 短按追加到输入框，长按替换输入框内容。
     */
    fun addItem(
        label: String,
        subtitle: String?,
        iconRes: Int?,
        selected: Boolean,
        enabled: Boolean,
        destructive: Boolean,
        action: (() -> Unit)?,
        longAction: (() -> Unit)?,
    ): NativeSelectMenu {
        items.add(
            Item(
                Item.Kind.ENTRY, label, subtitle, iconRes, selected, enabled, destructive,
                action, longAction, currentGroup, nextEntryIndex(),
            ),
        )
        return this
    }

    /**
     * 加一条分隔线。
     *
     * 用于把破坏性操作与普通项隔开；与 [startGroup] 的区别是它不出新卡片，
     * 只在同一张卡里画一条细线。
     */
    fun addDivider(): NativeSelectMenu {
        items.add(
            Item(Item.Kind.DIVIDER, null, null, null, false, true, false, null, null, currentGroup, -1),
        )
        return this
    }

    /** 加一个分组标题：不可点、字号更小。 */
    fun addHeader(label: String): NativeSelectMenu {
        items.add(
            Item(Item.Kind.HEADER, label, null, null, false, true, false, null, null, currentGroup, -1),
        )
        return this
    }

    /**
     * 起一个新分组。之后的项会放进另一张卡，与上一组之间留 2dp 空隙。
     *
     * 对应 M3 的 `DropdownMenuGroup`：把删除这类破坏性操作单独隔开，避免误触。
     * 每组的圆角按位置算（首组上圆下平、末组上平下圆、中间四角小）。
     */
    fun startGroup(): NativeSelectMenu {
        currentGroup++
        return this
    }

    private fun nextEntryIndex(): Int = items.count { it.kind == Item.Kind.ENTRY }

    val isShowing: Boolean get() = popup?.isShowing == true

    /**
     * 按触发位置的窗口矩形展开。[windowAnchor] 提供宿主窗口的 token 和坐标系，
     * 可以传已经 attach 的 Compose LocalView。没有有效矩形时在安全区域左上显示。
     */
    fun show(anchorBounds: Rect?, windowAnchor: View) {
        val hostRoot = windowAnchor.rootView
        if (popup != null || items.isEmpty() || hostRoot.windowToken == null) return
        val anchor = anchorBounds?.takeIf { !it.isEmpty }?.let { Rect(it) }
        val root = LayoutInflater.from(context)
            .inflate(R.layout.l3_native_select_menu, null) as FrameLayout
        val backdrop = root.findViewById<View>(R.id.l3_native_select_backdrop)
        val placeholder = root.findViewById<View>(R.id.l3_native_select_anchor)
        val viewport = root.findViewById<ScrollView>(R.id.l3_native_select_viewport)
        val groups = root.findViewById<LinearLayout>(R.id.l3_native_select_groups)
        val firstCard = root.findViewById<MaterialCardView>(R.id.l3_native_select_card)

        val shown = PopupWindow(
            root,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            true, // 让弹层窗口先处理系统返回
        )
        // 点击全屏弹层内的空白处由 backdrop 接收。保留窗口外事件用于弹层被系统裁剪的情形。
        // 只能走 setBackgroundDrawable：PopupWindow 没有 setBackground(Drawable)，
        // Kotlin 把 getBackground() 合成成只读属性，写不进去
        @Suppress("DEPRECATION")
        shown.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        shown.isOutsideTouchable = true
        shown.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        shown.animationStyle = 0
        shown.setOnDismissListener { onDismissed(shown) }
        backdrop.setOnClickListener { dismissWithAnimation(shown, null) }
        bindItems(groups, firstCard) { action -> dismissWithAnimation(shown, action) }

        shown.showAtLocation(hostRoot, Gravity.TOP or Gravity.LEFT, 0, 0)
        popup = shown
        OneShotPreDrawListener.add(root) {
            if (popup !== shown || closing) return@add
            val popupScreen = IntArray(2)
            root.getLocationOnScreen(popupScreen)
            if (anchor != null) {
                val hostScreen = IntArray(2)
                val hostWindow = IntArray(2)
                hostRoot.getLocationOnScreen(hostScreen)
                hostRoot.getLocationInWindow(hostWindow)
                anchor.offset(
                    hostScreen[0] - hostWindow[0] - popupScreen[0],
                    hostScreen[1] - hostWindow[1] - popupScreen[1],
                )
                place(placeholder, anchor.left, anchor.top, anchor.width(), anchor.height())
            }
            val safe = safeBoundsInLayer(hostRoot, root, popupScreen)
            if (safe.isEmpty) {
                shown.dismiss()
                return@add
            }
            val bounds = menuBounds(groups, safe, anchor, false, false, context.resources.displayMetrics.density)
            place(viewport, bounds.left, bounds.top, bounds.width(), bounds.height())

            // LayoutParams 生效后才定位；容器变换的终点也要等这一帧的布局。
            OneShotPreDrawListener.add(root) {
                if (popup !== shown || closing) return@add
                viewport.visibility = View.VISIBLE
                val animated = anchor != null &&
                    placeholder.width > 0 && placeholder.height > 0 &&
                    canTransform(viewport)
                if (!animated) {
                    firstCard.visibility = View.VISIBLE
                    return@add
                }
                // 这一帧先整组压成透明，别让菜单露出来。
                // beginDelayedTransition 只在这一刻同步捕获了起点；终点捕获、overlay 挂载、
                // 两端 alpha 归零都要等到下一帧的 pre-draw。这一帧若照常绘制，
                // 会先整张实心闪一下，下一帧再缩回锚点重新长一遍 —— 那一下就是闪烁。
                // 压暗的是整组容器而不是首卡：变换直接把首卡画到根的 overlay 上
                // （endView.draw），不经过父级 alpha，所以压暗只挡住「真身」，动画照常。
                groups.alpha = 0f
                firstCard.visibility = View.VISIBLE
                beginTransform(root, placeholder, firstCard, true)
                // 这个监听登记在变换之后，下一帧排在它后面跑：那时变换已经接管首卡
                // （drawable 挂上 overlay、真身 alpha 归零），把整组放回来正好接上，
                // 首卡由变换负责长大，不会重复画出两张。
                OneShotPreDrawListener.add(root) { fadeGroupsIn(groups, shown) }
                // 兜底：万一变换没登记上、或者上面那个 pre-draw 因为别的原因错过了，
                // 整组会一直透明着。到点无条件放回来一次。
                root.postDelayed(
                    { fadeGroupsIn(groups, shown) },
                    (transformDurationMillis + REVEAL_FALLBACK_MS).toLong(),
                )
            }
        }
    }

    /** 以某个 View 的窗口矩形为起点展开。非 Compose 场景用。 */
    fun show(anchor: View) {
        val location = IntArray(2)
        anchor.getLocationInWindow(location)
        show(
            Rect(
                location[0],
                location[1],
                location[0] + anchor.width,
                location[1] + anchor.height,
            ),
            anchor,
        )
    }

    /**
     * 立刻关掉，不播收起动画、不回调。
     *
     * 用在「宿主离开组合」这类场合：那一帧视图都要拆了，动画没有意义。
     * 想按用户的动作收起（点外面、选了某项、宿主把显隐开关拨回 false），
     * 用 [dismissAnimated]。
     */
    fun dismiss() {
        val shown = popup ?: return
        shown.setOnDismissListener(null)
        shown.dismiss()
        resetPopup()
    }

    /**
     * 播收起动画再关。
     *
     * 给宿主用：`expanded` 从 true 拨回 false 时，观感应当是
     * 「这张卡缩回它长出来的那一行」，与展开对称。原来的 [dismiss] 是硬关 ——
     * 只有点遮罩、点菜单项、系统返回这三条内部路径才走动画，
     * 所以从 Compose 侧拨开关关掉时永远是「啪」一下没了。
     *
     * 不回调 `onDismiss`：是宿主让它关的，宿主自己已经知道，
     * 再回调一次只会让状态来回绕。
     */
    fun dismissAnimated() {
        val shown = popup ?: return
        notifyOnDismiss = false
        dismissWithAnimation(shown, null)
    }

    // region 内部

    private fun canTransform(viewport: ScrollView): Boolean =
        // 变换会把卡绘制到根的 overlay，长菜单不能借此绕过滚动区域的裁剪。
        animationsEffective && viewport.isShown &&
            viewport.getChildAt(0).height <= viewport.height

    /**
     * 把展开时压成透明的整组卡片淡回来。
     *
     * 只在展开那一刻用：那一帧整组被压成 0，挡住「变换还没接管」时菜单的实心闪现；
     * 等变换接管后再淡回来。首张卡由变换绘制，不受这个 alpha 影响。
     */
    private fun fadeGroupsIn(groups: View, shown: PopupWindow) {
        // 已经在收起了就别再往回淡：那条兜底 postDelayed 会排在收起之后，
        // 不挡的话第二组起的卡片会在收起动画中途重新冒出来
        if (popup !== shown || closing || groups.alpha >= 1f) return
        groups.animate().cancel()
        groups.animate().alpha(1f).setDuration(GROUPS_FADE_MS.toLong()).start()
    }

    private fun beginTransform(root: FrameLayout, start: View, end: View, opening: Boolean) {
        beginTransform(root, start, end, opening, null)
    }

    /**
     * 起一个容器变换。
     *
     * @param listener 需要在变换起跑那一刻做事的调用方带进来（收起时要把整组真身藏掉）。
     *                 M3 的 `MaterialContainerTransform` 自己会在 `createAnimator`
     *                 里挂一个 listener 去 `setAlpha(0)` 两侧视图；那个 listener 比这里的
     *                 晚注册，所以本方法带进来的 listener 先跑 —— 不能在它里面读
     *                 `startView.alpha`，那一帧还没被归零
     */
    private fun beginTransform(
        root: FrameLayout,
        start: View,
        end: View,
        opening: Boolean,
        listener: Transition.TransitionListener?,
    ) {
        val transform = MaterialContainerTransform(context, opening)
        transform.startView = start
        transform.endView = end
        transform.addTarget(end)
        transform.scrimColor = Color.TRANSPARENT
        transform.drawingViewId = root.id
        // 变换自己会照着 endView 的 elevation 给这块 drawable 画一层阴影
        // （Android 9+ 默认开）。卡片那边 cardElevation 是 3dp，于是形状边缘就多了
        // 一圈深色 —— 看起来像描边，收起时也一并被带出来。
        // 阴影由卡片本体在变换结束后自己画，这里只画填充
        transform.isElevationShadowEnabled = false
        transform.duration = transformDurationMillis.toLong()
        listener?.let(transform::addListener)
        TransitionManager.beginDelayedTransition(root, transform)
        // beginDelayedTransition 只往 ViewTreeObserver 挂了个 pre-draw 监听，
        // 它自己不会申请下一帧：这一帧没有别的绘制请求时，pre-draw 就不来，
        // 变换永远不启动，等 postDelayed 到点直接 dismiss —— 看起来就是硬切。
        // 展开那边碰巧有 place() / setVisibility() 的布局请求兜着，收起这边没有。
        // 显式踢一帧，两边的起点才是同一个
        root.invalidate()
    }

    /** 聊天悬浮按钮只有一张可滚动的卡；复用选择菜单的行渲染。 */
    internal fun bindRows(container: LinearLayout, selectAction: (action: (() -> Unit)?) -> Unit) {
        for (item in items) addItemView(container, item, selectAction)
    }

    private fun bindItems(
        groupsContainer: LinearLayout,
        firstCard: MaterialCardView,
        selectAction: (action: (() -> Unit)?) -> Unit,
    ) {
        val itemContainer = firstCard.findViewById<LinearLayout>(R.id.l3_native_select_items)

        // 按 groupIndex 切成若干段，每段一张卡
        val groups = ArrayList<MutableList<Item>>()
        for (item in items) {
            while (groups.size <= item.groupIndex) groups.add(ArrayList())
            groups[item.groupIndex].add(item)
        }

        // 第一张卡的圆角也要按组数算：只有一组时四角 16dp，
        // 多组时它是首组（上 16、下 8）。XML 里写死的 16dp 只适用于单组
        applyGroupCorners(firstCard, 0, groups.size)
        // 首卡是从 XML inflate 的，底色与描边在那边写的是 ?attr ——
        // 那走静态的 Theme.L3Hub.NativeChat（Neko 的青绿色卡）。
        // 第二组起是 createGroupContainer 现建的、已走 colorAttr，
        // 只有首卡漏了，会变成「首卡绿、其余组正常」
        applyCardColors(firstCard)

        for (g in groups.indices) {
            val container = if (g == 0) {
                itemContainer
            } else {
                createGroupContainer(groupsContainer, g, groups.size)
            }
            for (item in groups[g]) addItemView(container, item, selectAction)
        }
    }

    /**
     * 第一组之后的分组：新建一张卡插到 groups 容器里，与前一组留 2dp。
     *
     * 圆角按 M3 的 `MenuDefaults.groupShape` 规则：
     * 只有一组时四角 16dp；首组上 16 下 8；末组上 8 下 16；中间四角 8。
     */
    private fun createGroupContainer(
        groupsContainer: LinearLayout,
        groupIndex: Int,
        groupCount: Int,
    ): LinearLayout {
        val groupCard = MaterialCardView(context)
        val cardLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        cardLp.topMargin = dp(2)
        groupCard.layoutParams = cardLp
        applyCardColors(groupCard)
        applyGroupCorners(groupCard, groupIndex, groupCount)

        val inner = LinearLayout(context)
        inner.orientation = LinearLayout.VERTICAL
        val pad = dp(6)
        inner.setPadding(0, pad, 0, pad)
        groupCard.addView(
            inner,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        groupsContainer.addView(groupCard)
        return inner
    }

    /**
     * 一张分组卡的底色、高度与描边。
     *
     * 首卡是从 XML inflate 的，那几处写的是 `?attr`，解析出来是静态主题的
     * 青绿色卡；第二组起是 [createGroupContainer] 现建的。两边都走这一个方法，
     * 才不会出现「首卡绿、其余组正常」。
     *
     * 不描边也不抬 elevation：[MaterialContainerTransform] 画出来的形状只有填充色，
     * 描边是卡片自己沿着轮廓内侧描的一圈 —— 两边一叠，展开的最后几帧和收起的
     * 头几帧就能看到那圈线浮在变换的形状外面。阴影同理：它为 0 时卡片矩形与变换的
     * 矩形才逐像素对齐，不会在边缘露出一圈深色。
     *
     * 层次靠容器色差（`colorSurfaceContainer` 对侧栏的 `surfaceContainerLow`）表达，
     * 不靠投影。
     */
    private fun applyCardColors(card: MaterialCardView) {
        card.setCardBackgroundColor(colorAttr(MaterialR.attr.colorSurfaceContainer))
        card.cardElevation = 0f
        card.strokeWidth = 0
    }

    /**
     * 按 M3 的 `MenuDefaults.groupShape` 设四角圆角。
     *
     * 不能只用 `setRadius()` —— 那是四角同值，而 M3 的分组规则是
     * 「朝外的一侧圆角大、朝内的一侧小」：
     * - 只有一组：四角 16dp（`CornerValueLarge`）
     * - 首组：上 16、下 8（`CornerValueSmall`）
     * - 中间组：四角 8
     * - 末组：上 8、下 16
     */
    private fun applyGroupCorners(target: MaterialCardView, index: Int, count: Int) {
        val large = dp(16).toFloat()
        val small = dp(8).toFloat()

        val top: Float
        val bottom: Float
        when {
            count <= 1 -> {
                top = large
                bottom = large
            }

            index == 0 -> {
                top = large
                bottom = small
            }

            index == count - 1 -> {
                top = small
                bottom = large
            }

            else -> {
                top = small
                bottom = small
            }
        }

        val model = target.shapeAppearanceModel
            .toBuilder()
            .setTopLeftCorner(CornerFamily.ROUNDED, top)
            .setTopRightCorner(CornerFamily.ROUNDED, top)
            .setBottomLeftCorner(CornerFamily.ROUNDED, bottom)
            .setBottomRightCorner(CornerFamily.ROUNDED, bottom)
            .build()
        target.shapeAppearanceModel = model
    }

    /** 往某个分组里放一项。 */
    private fun addItemView(container: LinearLayout, item: Item, selectAction: (action: (() -> Unit)?) -> Unit) {
        when (item.kind) {
            Item.Kind.DIVIDER -> {
                val divider = View(context)
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
                lp.topMargin = dp(6)
                lp.bottomMargin = dp(6)
                divider.layoutParams = lp
                divider.setBackgroundColor(colorAttr(MaterialR.attr.colorOutlineVariant))
                container.addView(divider)
            }

            Item.Kind.HEADER -> {
                val header = TextView(context)
                header.text = item.label
                header.setTextAppearance(MaterialR.style.TextAppearance_Material3_LabelMedium)
                header.setTextColor(colorAttr(MaterialR.attr.colorOnSurfaceVariant))
                val hPad = dp(16)
                header.setPadding(hPad, dp(6), hPad, dp(4))
                container.addView(header)
            }

            else -> {
                val row = LayoutInflater.from(context)
                    .inflate(R.layout.l3_native_select_menu_item, container, false)
                val text = row.findViewById<TextView>(R.id.l3_native_select_item_text)
                val subtitle = row.findViewById<TextView>(R.id.l3_native_select_item_subtitle)
                val icon = row.findViewById<ImageView>(R.id.l3_native_select_item_icon)
                val check = row.findViewById<ImageView>(R.id.l3_native_select_item_check)

                text.text = item.label

                // 按压高亮不能用 XML 里那个 ?attr/selectableItemBackground：
                // 它解析的是静态主题的 colorControlHighlight（Neko 青绿），
                // 而这一层其余颜色都走运行期调色板 —— 按一下就会闪一圈绿。
                // 按 onSurface 的 12% 自己造一片涟漪，与别处同源
                val rippleColor = ColorUtils.setAlphaComponent(
                    colorAttr(MaterialR.attr.colorOnSurface), 0x1F,
                )
                row.background = RippleDrawable(ColorStateList.valueOf(rippleColor), null, null)

                // 双行项：第二行小字
                if (item.subtitle != null) {
                    subtitle.text = item.subtitle
                    subtitle.visibility = View.VISIBLE
                } else {
                    subtitle.visibility = View.GONE
                }

                val iconTint = colorAttr(
                    if (item.destructive) AppCompatR.attr.colorError else MaterialR.attr.colorOnSurfaceVariant,
                )

                // 下面这几处的颜色在 XML 里都是 ?attr，解析出来是静态主题的 baseline 紫灰，
                // 跟界面其余部分对不上 —— 逐个按运行期调色板重灌。
                // 危险项的文字走 error（删除这类不可逆操作），普通项走 onSurface
                text.setTextColor(
                    colorAttr(if (item.destructive) AppCompatR.attr.colorError else MaterialR.attr.colorOnSurface),
                )
                subtitle.setTextColor(colorAttr(MaterialR.attr.colorOnSurfaceVariant))
                // 对勾是「选中」的标记，与选中态的文字同色系，走 primary
                check.imageTintList = ColorStateList.valueOf(colorAttr(AppCompatR.attr.colorPrimary))

                val binder = iconBinder
                if (binder != null && binder.hasIcon(item.entryIndex)) {
                    // 图标交给 Compose 画：HugeIcons 的 pathData 是编译后的
                    // ImageVector.Builder 字节码，这里取不到，只能靠 ComposeView
                    val parent = icon.parent as ViewGroup
                    val slotIndex = parent.indexOfChild(icon)
                    parent.removeView(icon)

                    val iconSlot = LinearLayout(context)
                    val slotLp = LinearLayout.LayoutParams(dp(20), dp(20))
                    slotLp.marginEnd = dp(12)
                    iconSlot.layoutParams = slotLp
                    iconSlot.gravity = Gravity.CENTER
                    parent.addView(iconSlot, slotIndex)
                    binder.bindIcon(iconSlot, item.entryIndex, iconTint)
                } else if (item.iconRes != null) {
                    icon.setImageResource(item.iconRes)
                    icon.imageTintList = ColorStateList.valueOf(iconTint)
                    icon.visibility = View.VISIBLE
                }

                // 禁用：整体压到 38% 不透明度，与 M3 的 disabled 一致。
                // 放在图标之后，否则 icon 已被移除、setEnabled 落空
                if (!item.enabled) {
                    row.isEnabled = false
                    row.isClickable = false
                    row.alpha = 0.38f
                    text.isEnabled = false
                    check.isEnabled = false
                }
                // 危险项不显示对勾：它是动作，不是选项
                check.visibility =
                    if (item.selected && !item.destructive) View.VISIBLE else View.GONE

                if (item.enabled) {
                    row.setOnClickListener { selectAction(item.action) }
                    // 长按：快捷消息菜单用来「替换」而不是「追加」
                    item.longAction?.let { longAction ->
                        row.setOnLongClickListener {
                            selectAction(longAction)
                            true
                        }
                    }
                }
                container.addView(row)
            }
        }
    }

    private fun dismissWithAnimation(shown: PopupWindow, action: (() -> Unit)?) {
        if (popup !== shown || closing) return
        closing = true
        pendingAction = action

        val root = shown.contentView as FrameLayout
        val viewport = root.findViewById<ScrollView>(R.id.l3_native_select_viewport)
        val placeholder = root.findViewById<View>(R.id.l3_native_select_anchor)
        val firstCard = root.findViewById<View>(R.id.l3_native_select_card)
        val groups = root.findViewById<View>(R.id.l3_native_select_groups)
        // 收起期间不再接手势：真身已经藏掉，剩下的是根的 overlay 在画
        viewport.isClickable = false
        root.findViewById<View>(R.id.l3_native_select_backdrop)?.isClickable = false

        if (placeholder.width == 0 || placeholder.height == 0 || !canTransform(viewport)) {
            // 没有可用的起点（调用方没带 anchorBounds），或者动效被关掉：
            // 容器变换无从谈起。但也不能硬切 —— 整组淡出，把退场讲完
            fadeOutAndDismiss(shown, groups)
            return
        }

        // 同一个根上如果还有上一段过渡没结束（比如刚展开到一半就点了外面），
        // beginDelayedTransition 会静默跳过 —— 那样收起就完全没有动画。
        // 先把它收尾（M3 的 onTransitionEnd 会把两侧 alpha 恢复、drawable 摘掉），
        // 再起自己这一段
        TransitionManager.endTransitions(root)
        beginTransform(root, firstCard, placeholder, false)
        // 变换要到下一帧的 pre-draw 才真正接管：drawable 挂到根的 overlay，
        // M3 自己把 firstCard 的 alpha 归零。
        //
        // 原来这里是把 viewport 整个设成 INVISIBLE。那有两个毛病：
        // 一是它触发一次重新布局；二是只要变换没生成（beginDelayedTransition 被同根上
        // 还没清掉的待办挡掉、或者 createAnimator 返回 null），菜单就在这一帧直接不见 ——
        // 展开是有的，收起就成「啪」一下。
        //
        // 现在改成读 firstCard 的 alpha 判断变换有没有接管：下一帧它已经是 0，
        // 说明 drawable 开始画了，这时才把整组压暗（第二组起的卡片不在变换里，得一起藏）；
        // 还是 1，说明变换没跑起来，就退化成淡出 —— 至少不是硬切
        OneShotPreDrawListener.add(root) {
            if (popup !== shown) return@add
            if (firstCard.alpha > 0f) {
                fadeOutAndDismiss(shown, groups)
                return@add
            }
            groups.alpha = 0f
        }
        root.postDelayed(
            { if (popup === shown) shown.dismiss() },
            transformDurationMillis.toLong(),
        )
    }

    /**
     * 收起时走不了容器变换的退路：整组淡出，再关掉弹层。
     *
     * 不是「硬切」—— 硬切是 [dismiss]，连一帧过渡都没有。这里把
     * 「这张卡正在退场」讲完再拆窗口；关掉动效时退化成 1ms，等于直接关。
     */
    private fun fadeOutAndDismiss(shown: PopupWindow, groups: View?) {
        if (popup !== shown) return
        val target = groups ?: shown.contentView
        target.animate().cancel()
        target.animate()
            .alpha(0f)
            .setDuration(if (animationsEffective) CLOSE_FADE_MS.toLong() else 1L)
            .withEndAction { if (popup === shown) shown.dismiss() }
            .start()
    }

    private fun onDismissed(shown: PopupWindow) {
        if (popup !== shown) return
        val action = pendingAction
        val notify = notifyOnDismiss
        resetPopup()
        if (notify) dismissListener?.invoke()
        action?.invoke()
    }

    private fun resetPopup() {
        popup = null
        closing = false
        pendingAction = null
        notifyOnDismiss = true
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).roundToInt()

    private fun colorAttr(attr: Int): Int {
        val value = TypedValue()
        context.theme.resolveAttribute(attr, value, true)
        val fallback = if (value.resourceId != 0) {
            ContextCompat.getColor(context, value.resourceId)
        } else {
            value.data
        }
        // 优先取运行期调色板：静态主题那套是 baseline 紫灰，和界面其余部分对不上
        return theme?.colorFor(attr, fallback) ?: fallback
    }

    // endregion

    internal companion object {
        private const val MIN_WIDTH_DP = 200
        private const val MAX_WIDTH_DP = 320

        /** 与屏幕边缘的最小距离。M3 的菜单也用 8dp 这个档。 */
        private const val EDGE_MARGIN_DP = 8

        /**
         * 展开时整组卡片从透明淡回来的时长。
         *
         * 展开那一帧整组被压成 0，挡住「变换还没接管」那一帧的实心闪现；
         * 等变换接管后再淡回来。比容器变换短，收尾时不会拖在动画后面。
         */
        private const val GROUPS_FADE_MS = 120

        /** 淡回来的兜底余量：变换没跑起来时也得有个尽头，不能让菜单一直透明着。 */
        private const val REVEAL_FALLBACK_MS = 64

        /**
         * 收起时若容器变换接不上（没有起点矩形、动效关掉、或变换没生成），
         * 退化成整组淡出的时长。
         *
         * 没有这一步就只能硬切 —— 菜单在下一帧直接不见，观感是「啪」一下。
         * 淡出至少把「这一张卡正在退场」讲完。
         */
        private const val CLOSE_FADE_MS = 120

        /** 宿主窗口的安全区，换算到 [layer] 的坐标系里。 */
        internal fun safeBoundsInLayer(hostRoot: View, layer: View, layerScreen: IntArray): Rect {
            val safe = Rect()
            val windowInsets = ViewCompat.getRootWindowInsets(hostRoot)
            if (windowInsets != null) {
                val insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or
                        WindowInsetsCompat.Type.displayCutout() or
                        WindowInsetsCompat.Type.ime(),
                )
                val hostScreen = IntArray(2)
                hostRoot.getLocationOnScreen(hostScreen)
                safe.set(
                    hostScreen[0] + insets.left,
                    hostScreen[1] + insets.top,
                    hostScreen[0] + hostRoot.width - insets.right,
                    hostScreen[1] + hostRoot.height - insets.bottom,
                )
            } else {
                hostRoot.getWindowVisibleDisplayFrame(safe)
            }
            safe.offset(-layerScreen[0], -layerScreen[1])
            // 弹层可能已由系统栏或分屏窗口裁过，取交集，避免在弹层上再扣一次 insets。
            if (!safe.intersect(0, 0, layer.width, layer.height)) safe.setEmpty()
            return safe
        }

        /** 按 M3 的定位规则算菜单矩形。 */
        internal fun menuBounds(
            groups: LinearLayout,
            safe: Rect,
            anchor: Rect?,
            alignRight: Boolean,
            preferAbove: Boolean,
            density: Float,
        ): Rect {
            fun dp(value: Int): Int = (value * density).roundToInt()
            val margin = dp(EDGE_MARGIN_DP)
            safe.inset(
                min(margin, (safe.width() - 1) / 2),
                min(margin, (safe.height() - 1) / 2),
            )
            val anchorWidth = anchor?.width() ?: 0
            val width = min(
                safe.width(),
                max(dp(MIN_WIDTH_DP), min(anchorWidth, dp(MAX_WIDTH_DP))),
            )
            groups.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            var height = min(safe.height(), groups.measuredHeight)
            var x = safe.left
            var y = safe.top
            if (anchor != null) {
                val left = if (alignRight) anchor.right - width else anchor.left
                x = max(safe.left, min(left, safe.right - width))
                val top = max(safe.top, min(anchor.top, safe.bottom))
                val bottom = max(safe.top, min(anchor.bottom, safe.bottom))
                val above = top - safe.top
                val below = safe.bottom - bottom
                when {
                    preferAbove && height <= above -> y = top - height
                    height <= below -> y = bottom
                    height <= above -> y = top - height
                    // 两侧都放不下一项时允许盖住锚点，给可滚动区域留足高度。
                    max(above, below) < dp(48) -> y = min(bottom, safe.bottom - height)
                    else -> {
                        val chooseAbove = if (preferAbove) above >= below else above > below
                        if (chooseAbove) {
                            height = above
                            y = top - height
                        } else {
                            height = below
                            y = bottom
                        }
                    }
                }
            }
            return Rect(x, y, x + width, y + height)
        }

        /** 把 View 摆到 [left], [top]，尺寸 [width] × [height]。 */
        internal fun place(view: View, left: Int, top: Int, width: Int, height: Int) {
            // 实体边距使用物理坐标，让 FrameLayout 重排时仍把触摸区域摆在原处。
            val lp = FrameLayout.LayoutParams(
                width, height, Gravity.LEFT or Gravity.TOP,
            )
            lp.leftMargin = left
            lp.topMargin = top
            view.layoutParams = lp
        }
    }
}

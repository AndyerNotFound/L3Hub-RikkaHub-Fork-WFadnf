/*
 * Derived from the L3Hub chat demo's ChatMapView (dev.neko.chatdemo.ui.ChatMapView),
 * MIT License. The dot grid, the cubic Bezier links, the rounded node cards and the
 * pulsing "live head" ring are carried over from that file; the layout, the data model,
 * scrolling/zooming and accessibility are new.
 *
 * 这个 View 只认一份投影好的模型（NodeGroup/NodeSpec），不知道 Uuid、不知道会话结构：
 * 谁选中、有几条分支、每个节点是哪条消息，全部由 Kotlin 侧的 ConversationMapProjection 决定。
 * 好处是 HashMap 里的 key 是纯字符串，做 diff 时不必回头读会话；坏处是这里不能自己造节点。
 */
package me.rerere.rikkahub.ui.views.chat

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewParent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.view.animation.DecelerateInterpolator
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import me.rerere.rikkahub.R

/**
 * 对话地图的 Canvas 实现：沿时间的一条主链 + 每个节点上的候选分支。
 *
 * 数据来源只有一个入口 [setModel]。这里不读会话、不读数据库、
 * 不知道分支是怎么产生的：Kotlin 侧投影好 [NodeGroup] 送进来，点中哪张卡就回哪张卡的
 * `(nodeIndex, messageIndex)`，由调用方去切分支。
 *
 * 绘制规则同 demo：背景点阵、Bezier 连线、圆角卡片、运行中的 head 有脉冲环。区别是
 * 主链是纵向排列的（长会话要能滚），分支挂在主卡两侧。
 *
 * 动画只在 running && isShown && windowVisibility == VISIBLE && 已 attach 时跑，
 * 也没用常驻 postInvalidate 循环：靠稳态下的 `postInvalidateOnAnimation()` 一帧一帧推，
 * 一旦不满足条件就停在最后一帧。[setAnimationEnabled] 直接落到静止画面（intro=1，无脉冲）。
 */
class NativeConversationMap @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    /**
     * 点中一张卡：主卡或分支卡。
     *
     * [nodeId] / [messageId] 是稳定标识：点击发生时 Kotlin 侧可能已经切过分支、
     * 插入了新消息，这份快照里的下标未必还对得上，回调要凭 id 回最新会话里重新定位。
     * 下标照旧传，方便调用方做日志或就近提示，但不要拿它直接取消息。
     */
    fun interface OnNodeClickListener {
        fun onNodeClick(nodeId: String, messageId: String, nodeIndex: Int, messageIndex: Int)
    }

    /**
     * 一张卡：某个节点的某一条消息（变体）。
     *
     * [nodeIndex] 是它在 `Conversation.messageNodes` 里的下标，
     * [messageIndex] 是它在 `MessageNode.messages` 里的下标。
     */
    class NodeSpec(
        /** 稳定标识，只用来做文本宽度缓存和 diff，不参与点击 */
        val key: String,
        /** 节点 / 消息的稳定 id（Uuid 字符串）。索引会随会话变化，id 不会。 */
        val nodeId: String,
        val messageId: String,
        val nodeIndex: Int,
        val messageIndex: Int,
        /** 这个节点一共几条变体；>1 时卡片上会带 n/m 角标 */
        val variantCount: Int,
        val kind: Int,
        /** 已截断的可见文字；可能为空，空时只画角色名 */
        val title: String,
        val toolCount: Int,
        val reasoningCount: Int,
        /** 是不是这个节点当前选中的那条 */
        val selected: Boolean,
        /** 是不是整张图的 head（最后一个节点 + 选中变体） */
        val head: Boolean,
    )

    /** 一个节点：主链上的一格，外加它的候选分支。 */
    class NodeGroup(val nodeIndex: Int, nodes: List<NodeSpec>) {

        val nodes: List<NodeSpec> = java.util.Collections.unmodifiableList(ArrayList(nodes))

        fun selected(): NodeSpec? =
            nodes.firstOrNull { it.selected } ?: nodes.firstOrNull()

        fun alternatives(): List<NodeSpec> = nodes.filter { !it.selected }
    }

    /** 复用的小方块，避免每次 setModel 都 new */
    private class Card {
        var spec: NodeSpec? = null
        var compact = false
        var maxWidth = 0f
        var describedWhileRunning = false
        var label = ""
        var meta = ""
        var description = ""
        val rect = RectF()
    }

    private class Link {
        val path = Path()

        /** 世界坐标包围盒：onDraw 靠它剔除视口外的连线，不必去碰 Path */
        val bounds = RectF()
        var main = true
        var shader: Shader? = null
        var x0 = 0f
        var y0 = 0f
        var x1 = 0f
        var y1 = 0f
        var hasGeometry = false
    }

    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val branchPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val emptyTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val emptyBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val scratchRect = RectF()
    private val locationOnScreen = IntArray(2)

    private val groups = ArrayList<NodeGroup>()

    /** 卡片对象池：layout 时复用前 [cardCount] 个，避免每帧 new */
    private val cards = ArrayList<Card>()
    private val links = ArrayList<Link>()
    private var cardCount = 0
    private var linkCount = 0

    /** 文本宽度缓存，key = spec.key + '\u0000' + 文本 */
    private val widthCache = HashMap<String, Float>()

    private val density: Float = resources.displayMetrics.density
    private val touchSlop: Int = ViewConfiguration.get(context).scaledTouchSlop
    private val scaleDetector = ScaleGestureDetector(context, ScaleListener())

    /** 主线程下发的不可变调色板；按实例去重，避免每次 update 都重建渐变 */
    private var theme: NativeChatTheme? = null
    private var nodeClickListener: OnNodeClickListener? = null
    private var accessibilityManager: AccessibilityManager? =
        context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager?
    private var nodeProvider: MapNodeProvider? = null
    private var introAnimator: ValueAnimator? = null

    private var isRunning = false
    private var animationsEnabled = true
    private var intro = 1f

    private var worldWidth = 0f
    private var worldHeight = 0f
    private var scale = 1f
    private var panX = 0f
    private var panY = 0f

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private var scaled = false

    private var hoveredVirtualId = INVALID_ID
    private var accessibilityFocusedId = INVALID_ID

    private var introPlayed = false

    /**
     * 第一次拿到有效尺寸时先贴到底部（head 在末尾）；之后只有「用户本来就在底部」才跟随。
     * setViewport 恢复过来时置 false：位置是外部给的，不许被自动贴底覆盖。
     */
    private var firstLayoutPending = true

    /** 结构 + 选中的签名：变了才补发一次 TYPE_WINDOW_CONTENT_CHANGED */
    private var structureSignature = 0L

    /** 当前跟踪的手指 id；抬指后要重新种坐标，否则 pinching 结束会跳一段 */
    private var activePointerId = MotionEvent.INVALID_POINTER_ID

    private var emptyTitle: String
    private var emptyBody: String
    private var branchCount = 0

    init {
        emptyTitle = context.getString(R.string.l3_native_map_empty_title)
        emptyBody = context.getString(R.string.l3_native_map_empty_body)

        setWillNotDraw(false)
        isFocusable = true
        isClickable = true
        contentDescription = emptyTitle

        initPaints()
        applyPalette()
    }

    private fun initPaints() {
        titlePaint.textSize = sp(12.5f)
        titlePaint.typeface = Typeface.create("sans-serif-medium", 0)
        titlePaint.textAlign = Paint.Align.CENTER

        captionPaint.textSize = sp(9.5f)
        captionPaint.textAlign = Paint.Align.CENTER

        emptyTitlePaint.textSize = sp(15f)
        emptyTitlePaint.textAlign = Paint.Align.CENTER
        emptyBodyPaint.textSize = sp(12.5f)
        emptyBodyPaint.textAlign = Paint.Align.CENTER

        cardPaint.style = Paint.Style.FILL
        strokePaint.style = Paint.Style.STROKE
        strokePaint.strokeWidth = dp(1f)
        mainPaint.style = Paint.Style.STROKE
        mainPaint.strokeWidth = dp(2.6f)
        mainPaint.strokeCap = Paint.Cap.ROUND
        branchPaint.style = Paint.Style.STROKE
        branchPaint.strokeWidth = dp(1.4f)
        branchPaint.strokeCap = Paint.Cap.ROUND
        branchPaint.pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(4f)), 0f)
        glowPaint.style = Paint.Style.STROKE
        glowPaint.strokeWidth = dp(9f)
        glowPaint.strokeCap = Paint.Cap.ROUND
        glowPaint.alpha = 30
        pulsePaint.style = Paint.Style.STROKE
        pulsePaint.strokeWidth = dp(1.5f)
        dotPaint.style = Paint.Style.FILL
        dotPaint.alpha = 90
    }

    // ---------------------------------------------------------------- public API

    /** 送一份新投影。running 只影响 head 的脉冲，不改布局。 */
    fun setModel(newGroups: List<NodeGroup>, running: Boolean) {
        isRunning = running
        groups.clear()
        groups.addAll(newGroups)
        branchCount = 0
        for (group in groups) {
            branchCount += max(0, group.nodes.size - 1)
        }
        updateSummaryDescription()
        relayout(true)
        dropStaleVirtualIds()
        notifyContentChanged(newGroups)
        invalidate()
    }

    /**
     * 卡片数量变了以后，旧的 hover / 无障碍焦点虚拟 id 可能指到别的卡（或越界）上，清掉。
     * 虚拟 id = 卡片下标 + 1，所以合法值只到 cardCount。
     */
    private fun dropStaleVirtualIds() {
        if (hoveredVirtualId > cardCount) hoveredVirtualId = INVALID_ID
        if (accessibilityFocusedId > cardCount) accessibilityFocusedId = INVALID_ID
    }

    /**
     * 结构或选中变体变了才发一次 window content change。
     *
     * 流式输出时 setModel 每个 token 都来一次，但只有文字在长、卡片数量与选中没动，
     * 那种情况不该打断读屏。签名只用 int/字符串 hash 累加，不建字符串，也不算贵。
     */
    private fun notifyContentChanged(newGroups: List<NodeGroup>) {
        val signature = computeStructureSignature(newGroups)
        if (signature == structureSignature) return
        structureSignature = signature
        val manager = accessibilityManager
        if (manager == null || !manager.isEnabled) return
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        event.packageName = context.packageName
        event.className = View::class.java.name
        event.contentChangeTypes = AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE
        event.setSource(this)
        sendToParent(event)
    }

    fun setRunning(running: Boolean) {
        if (isRunning == running) return
        isRunning = running
        invalidate()
    }

    /** 关掉动效时不要再起动画：intro 直接落位，head 不脉冲。 */
    fun setAnimationEnabled(enabled: Boolean) {
        val next = enabled && ValueAnimator.areAnimatorsEnabled()
        if (animationsEnabled == next) return
        animationsEnabled = next
        if (!next) {
            cancelIntro()
            intro = 1f
        }
        invalidate()
    }

    /** 主题色与 NativeChatHeader / NativeChatComposer 走同一个来源；实例没变就直接跳过。 */
    fun applyTheme(value: NativeChatTheme) {
        if (theme === value) return
        theme = value
        applyPalette()
        // 主链的渐变 shader 是按端点 + 颜色建的。换调色板不会改几何，光靠几何比较
        // 会把旧渐变一直用下去，所以这里必须先把 shader 作废再重排。
        resetLinkShaders()
        layoutContent()
        clampPan()
        invalidate()
    }

    /** 调色板换了：所有连线的渐变都作废，下一次 layout 重建。 */
    private fun resetLinkShaders() {
        for (link in links) {
            link.hasGeometry = false
            link.shader = null
        }
    }

    /**
     * 缩放 / 平移读数：给 Compose 侧在释放或保存时取一次，不参与每帧重组。
     */
    val viewportScale: Float get() = scale

    val viewportPanX: Float get() = panX

    val viewportPanY: Float get() = panY

    /**
     * 恢复缩放与平移（配置变化 / 切 tab 回来）。
     *
     * 尺寸还没出来时只记住值，等 onSizeChanged 收进范围；恢复过位置之后不再「打开贴底」，
     * 否则用户刚摆好的视角会被新的 head 拽走。
     */
    fun setViewport(newScale: Float, newPanX: Float, newPanY: Float) {
        scale = clamp(newScale, MIN_SCALE, MAX_SCALE)
        panX = newPanX
        panY = newPanY
        firstLayoutPending = false
        clampPan()
        invalidate()
    }

    fun setOnNodeClickListener(listener: OnNodeClickListener?) {
        nodeClickListener = listener
    }

    /** 交给 Compose 的 onRelease 调用：停动画，不再持有 ValueAnimator。 */
    fun release() {
        cancelIntro()
        isRunning = false
        nodeClickListener = null
    }

    // ---------------------------------------------------------------- theme / dp

    private fun applyPalette() {
        val p = theme ?: return
        mainPaint.color = p.primary
        glowPaint.color = p.primary
        branchPaint.color = p.outlineVariant
        pulsePaint.color = p.primary
        dotPaint.color = p.outlineVariant
        captionPaint.color = p.onSurfaceVariant
        emptyTitlePaint.color = p.onSurface
        emptyBodyPaint.color = p.onSurfaceVariant
    }

    private fun dp(value: Float): Float = value * density

    private fun sp(value: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        value,
        resources.displayMetrics,
    )

    // ---------------------------------------------------------------- layout

    private fun obtainCard(): Card {
        if (cardCount < cards.size) {
            return cards[cardCount++]
        }
        val card = Card()
        cards.add(card)
        cardCount++
        return card
    }

    private fun obtainLink(): Link {
        if (linkCount < links.size) {
            return links[linkCount++]
        }
        val link = Link()
        links.add(link)
        linkCount++
        return link
    }

    /**
     * 重排。几何只由「节点数、每个节点的变体数、控件宽度」决定，跟文字内容无关：
     * 流式输出时宽度会变（文字变长），位置不会跳，仍按 O(节点数) 的算术跑一遍。
     * 文字宽度有缓存，同一段文字不会重复 measure。
     */
    private fun layoutContent() {
        cardCount = 0
        linkCount = 0
        val width = this.width
        if (width <= 0) {
            worldWidth = 0f
            worldHeight = 0f
            return
        }
        val rowHeight = dp(88f)
        val topPadding = dp(64f)
        val amplitude = clamp(width * 0.15f, dp(26f), dp(56f))
        val centerX = width / 2f
        val maxMainWidth = max(dp(112f), width * 0.52f)
        val maxBranchWidth = max(dp(88f), width * 0.40f)

        var previousMain: Card? = null
        var row = 0
        for (group in groups) {
            val mainSpec = group.selected() ?: continue
            val mainX = centerX + if (row and 1 == 0) -amplitude else amplitude
            val mainY = topPadding + row * rowHeight
            val mainCard = obtainCard()
            fillCard(mainCard, mainSpec, maxMainWidth, false)
            placeCard(mainCard, mainX, mainY)

            previousMain?.let { fillSpineLink(obtainLink(), it, mainCard) }
            previousMain = mainCard

            val alternatives = group.alternatives()
            val side = if (row and 1 == 0) 1f else -1f
            val branchOffset = amplitude + dp(64f)
            for (k in alternatives.indices) {
                val branchCard = obtainCard()
                fillCard(branchCard, alternatives[k], maxBranchWidth, true)
                val halfWidth = branchCard.rect.width() / 2f
                val branchX = clamp(
                    mainX + side * branchOffset,
                    halfWidth + dp(6f),
                    width - halfWidth - dp(6f),
                )
                val branchY = mainY + (k - (alternatives.size - 1) / 2f) * dp(46f)
                placeCard(branchCard, branchX, branchY)
                fillBranchLink(obtainLink(), mainCard, branchCard, side)
            }
            row++
        }

        // 对象池里超出的卡片不再参与绘制/无障碍，下次 layout 直接复用
        worldWidth = width.toFloat()
        worldHeight = topPadding + row * rowHeight + dp(40f)
    }

    private fun fillCard(card: Card, spec: NodeSpec, maxWidth: Float, compact: Boolean) {
        if (card.spec === spec &&
            card.compact == compact &&
            card.maxWidth == maxWidth &&
            card.describedWhileRunning == isRunning
        ) {
            // Kotlin 侧复用过同一个 spec：文字、宽度、无障碍描述都不用重算
            return
        }
        card.spec = spec
        card.compact = compact
        card.maxWidth = maxWidth
        card.describedWhileRunning = isRunning
        val horizontalPadding = if (compact) dp(12f) else dp(16f)
        val raw = spec.title.trim().ifEmpty { roleLabel(spec.kind) }
        card.label = ellipsize(
            titlePaint,
            raw,
            spec.key,
            max(dp(24f), maxWidth - horizontalPadding * 2f),
        )
        val textWidth = measure(titlePaint, card.label, spec.key)
        val cardWidth = clamp(
            textWidth + horizontalPadding * 2f,
            if (compact) dp(74f) else dp(92f),
            maxWidth,
        )
        val cardHeight = if (compact) dp(34f) else dp(42f)
        card.rect.set(-cardWidth / 2f, -cardHeight / 2f, cardWidth / 2f, cardHeight / 2f)
        card.meta = buildMeta(spec, true)
        card.description = describe(spec)
    }

    private fun placeCard(card: Card, centerX: Float, centerY: Float) {
        val halfWidth = card.rect.width() / 2f
        val halfHeight = card.rect.height() / 2f
        card.rect.set(
            centerX - halfWidth,
            centerY - halfHeight,
            centerX + halfWidth,
            centerY + halfHeight,
        )
    }

    private fun fillSpineLink(link: Link, from: Card, to: Card) {
        link.main = true
        link.path.reset()
        val x0 = from.rect.centerX()
        val y0 = from.rect.bottom
        val x1 = to.rect.centerX()
        val y1 = to.rect.top
        val midY = (y0 + y1) / 2f
        link.path.moveTo(x0, y0)
        link.path.cubicTo(x0, midY, x1, midY, x1, y1)
        // 三次贝塞尔的 x/y 都落在端点组成的矩形里，包围盒直接用端点算
        link.bounds.set(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1))
        val activeTheme = theme
        if (!link.hasGeometry ||
            link.x0 != x0 || link.y0 != y0 || link.x1 != x1 || link.y1 != y1
        ) {
            link.x0 = x0
            link.y0 = y0
            link.x1 = x1
            link.y1 = y1
            link.hasGeometry = true
            link.shader = activeTheme?.let {
                LinearGradient(
                    x0, y0, x1, y1,
                    it.primary, it.tertiaryContainer,
                    Shader.TileMode.CLAMP,
                )
            }
        }
    }

    private fun fillBranchLink(link: Link, from: Card, to: Card, side: Float) {
        link.main = false
        link.shader = null
        link.hasGeometry = false
        link.path.reset()
        val x0 = from.rect.centerX() + side * from.rect.width() / 2f
        val y0 = from.rect.centerY()
        val x1 = to.rect.centerX() - side * to.rect.width() / 2f
        val y1 = to.rect.centerY()
        val midX = (x0 + x1) / 2f
        link.path.moveTo(x0, y0)
        link.path.cubicTo(midX, y0, midX, y1, x1, y1)
        link.bounds.set(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1))
    }

    private fun buildMeta(spec: NodeSpec, includeVariants: Boolean): String {
        val parts = ArrayList<String>(3)
        if (includeVariants && spec.variantCount > 1) {
            parts.add(
                context.getString(
                    R.string.l3_native_map_badge_variant,
                    spec.messageIndex + 1,
                    spec.variantCount,
                ),
            )
        }
        if (spec.toolCount > 0) {
            parts.add(
                resources.getQuantityString(
                    R.plurals.l3_native_map_meta_tools,
                    spec.toolCount,
                    spec.toolCount,
                ),
            )
        }
        if (spec.reasoningCount > 0) {
            parts.add(
                resources.getQuantityString(
                    R.plurals.l3_native_map_meta_reasoning,
                    spec.reasoningCount,
                    spec.reasoningCount,
                ),
            )
        }
        return TextUtils.join(" · ", parts)
    }

    private fun describe(spec: NodeSpec): String {
        val pieces = ArrayList<String>(5)
        val raw = spec.title.trim()
        if (raw.isNotEmpty()) pieces.add(raw)
        pieces.add(roleLabel(spec.kind))
        if (spec.variantCount > 1) {
            pieces.add(
                context.getString(
                    R.string.l3_native_map_a11y_variant,
                    spec.messageIndex + 1,
                    spec.variantCount,
                ),
            )
        }
        val meta = buildMeta(spec, false)
        if (meta.isNotEmpty()) pieces.add(meta)
        if (spec.head && isRunning) {
            pieces.add(context.getString(R.string.l3_native_map_a11y_running))
        }
        return TextUtils.join(context.getString(R.string.l3_native_map_a11y_separator), pieces)
    }

    private fun roleLabel(kind: Int): String = context.getString(
        when (kind) {
            KIND_USER -> R.string.l3_native_map_role_user
            KIND_ASSISTANT -> R.string.l3_native_map_role_assistant
            KIND_TOOL -> R.string.l3_native_map_role_tool
            KIND_NOTICE -> R.string.l3_native_map_role_notice
            else -> R.string.l3_native_map_role_system
        },
    )

    private fun updateSummaryDescription() {
        if (groups.isEmpty()) {
            contentDescription = emptyTitle
            return
        }
        contentDescription = context.getString(
            R.string.l3_native_map_a11y_summary,
            groups.size,
            branchCount,
        )
    }

    // ---------------------------------------------------------------- text helpers

    private fun measure(paint: Paint, text: String, key: String?): Float {
        if (text.isEmpty()) return 0f
        val cacheKey = (key ?: "") + '\u0000' + text
        widthCache[cacheKey]?.let { return it }
        val width = paint.measureText(text)
        if (widthCache.size > 512) widthCache.clear()
        widthCache[cacheKey] = width
        return width
    }

    private fun ellipsize(paint: Paint, text: String, key: String, maxWidth: Float): String {
        if (text.isEmpty()) return ""
        if (measure(paint, text, key) <= maxWidth) return text
        val fit = paint.breakText(text, true, maxWidth, null)
        if (fit <= 1) return "…"
        return text.substring(0, fit - 1).trim() + "…"
    }

    // ---------------------------------------------------------------- drawing

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val width = this.width
        val height = this.height
        if (width == 0 || height == 0) return
        canvas.drawColor(theme?.surface ?: 0xFF000000.toInt())
        drawDotGrid(canvas, width, height)

        if (cardCount == 0) {
            drawEmptyState(canvas, width, height)
            return
        }

        val alpha = (255 * intro).toInt()
        canvas.save()
        canvas.scale(scale, scale)
        canvas.translate(-panX, -panY)

        // 视口换算到世界坐标：world -> screen 是 (world - pan) * scale，
        // 所以可见世界区间是 [pan, pan + viewport / scale]。长会话只画这一段，
        // 不必每帧把所有 Bezier 都 drawPath 一遍。
        val viewLeft = panX
        val viewTop = panY
        val viewRight = panX + width / scale
        val viewBottom = panY + height / scale
        // 描边、呼吸环、卡片下方的 meta、上方 LIVE 标签都会溢出卡片本身
        val margin = dp(28f)
        for (i in 0 until linkCount) {
            val link = links[i]
            if (isOutside(link.bounds, viewLeft, viewTop, viewRight, viewBottom, margin)) continue
            drawLink(canvas, link, alpha)
        }
        for (i in 0 until cardCount) {
            val card = cards[i]
            if (isOutside(card.rect, viewLeft, viewTop, viewRight, viewBottom, margin)) continue
            drawCard(canvas, card, alpha)
        }
        canvas.restore()

        if (shouldAnimate()) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawDotGrid(canvas: Canvas, width: Int, height: Int) {
        val step = dp(26f)
        val radius = dp(1.05f)
        var x = step
        while (x < width) {
            var y = step
            while (y < height) {
                canvas.drawCircle(x, y, radius, dotPaint)
                y += step
            }
            x += step
        }
    }

    private fun drawEmptyState(canvas: Canvas, width: Int, height: Int) {
        val centerX = width / 2f
        val centerY = height / 2f
        drawCentered(canvas, emptyTitle, centerX, centerY - dp(6f), emptyTitlePaint, width - dp(48f))
        drawCentered(canvas, emptyBody, centerX, centerY + dp(18f), emptyBodyPaint, width - dp(48f))
    }

    private fun drawCentered(
        canvas: Canvas,
        text: String,
        centerX: Float,
        baselineY: Float,
        paint: Paint,
        maxWidth: Float,
    ) {
        if (text.isEmpty() || maxWidth <= 0f) return
        var shown = text
        if (paint.measureText(shown) > maxWidth) {
            val fit = paint.breakText(shown, true, maxWidth, null)
            shown = if (fit <= 1) "…" else shown.substring(0, fit - 1).trim() + "…"
        }
        canvas.drawText(shown, centerX, baselineY, paint)
    }

    private fun drawLink(canvas: Canvas, link: Link, alpha: Int) {
        if (link.main) {
            glowPaint.alpha = (30 * intro).toInt()
            canvas.drawPath(link.path, glowPaint)
            mainPaint.shader = link.shader
            mainPaint.alpha = alpha
            canvas.drawPath(link.path, mainPaint)
            mainPaint.shader = null
        } else {
            branchPaint.alpha = (170 * intro).toInt()
            canvas.drawPath(link.path, branchPaint)
        }
    }

    private fun drawCard(canvas: Canvas, card: Card, alpha: Int) {
        val p = theme ?: return
        val spec = card.spec ?: return
        val fill: Int
        val textColor: Int
        var stroke = 0
        when (spec.kind) {
            KIND_USER -> {
                fill = p.primary
                textColor = p.onPrimary
            }

            KIND_SYSTEM -> {
                fill = p.secondaryContainer
                textColor = p.onSecondaryContainer
            }

            KIND_TOOL -> {
                fill = p.tertiaryContainer
                textColor = p.onTertiaryContainer
            }

            KIND_NOTICE -> {
                fill = p.surfaceContainerLow
                textColor = p.onSurfaceVariant
                stroke = p.outlineVariant
            }

            else -> {
                fill = p.surfaceContainerHigh
                textColor = p.onSurface
            }
        }
        if (spec.head && spec.selected) {
            stroke = p.primary
            drawHeadPulse(canvas, card)
        }
        if (card.compact && stroke == 0) {
            stroke = p.outlineVariant
        }

        val radius = if (card.compact) dp(12f) else dp(14f)
        cardPaint.color = fill
        cardPaint.alpha = if (card.compact) (235 * intro).toInt() else alpha
        canvas.drawRoundRect(card.rect, radius, radius, cardPaint)
        if (stroke != 0) {
            strokePaint.color = stroke
            strokePaint.alpha =
                (if (spec.selected) 200 * intro else 120 * intro).toInt()
            canvas.drawRoundRect(card.rect, radius, radius, strokePaint)
        }

        titlePaint.color = textColor
        titlePaint.alpha = alpha
        val metrics = titlePaint.fontMetrics
        val baseline = card.rect.centerY() - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(card.label, card.rect.centerX(), baseline, titlePaint)

        if (card.meta.isNotEmpty() && !card.compact) {
            captionPaint.color = p.onSurfaceVariant
            captionPaint.alpha = (220 * intro).toInt()
            canvas.drawText(card.meta, card.rect.centerX(), card.rect.bottom + dp(14f), captionPaint)
        } else if (card.meta.isNotEmpty()) {
            captionPaint.color = p.onSurfaceVariant
            captionPaint.alpha = (200 * intro).toInt()
            canvas.drawText(card.meta, card.rect.centerX(), card.rect.bottom + dp(12f), captionPaint)
        }

        if (spec.head && spec.selected) {
            captionPaint.color = p.primary
            captionPaint.alpha = alpha
            canvas.drawText(
                context.getString(R.string.l3_native_map_head_label),
                card.rect.centerX(),
                card.rect.top - dp(10f),
                captionPaint,
            )
        }
    }

    private fun drawHeadPulse(canvas: Canvas, card: Card) {
        val p = theme ?: return
        pulsePaint.color = p.primary
        if (!shouldAnimate() || !isRunning) {
            pulsePaint.alpha = 90
            scratchRect.set(card.rect)
            scratchRect.inset(-dp(5f), -dp(5f))
            canvas.drawRoundRect(scratchRect, dp(19f), dp(19f), pulsePaint)
            return
        }
        val phase = (SystemClock.uptimeMillis() % PULSE_PERIOD_MS) / PULSE_PERIOD_MS.toFloat()
        val grow = dp(4f) + phase * dp(9f)
        pulsePaint.alpha = (80 * (1f - phase)).toInt() + 20
        scratchRect.set(card.rect)
        scratchRect.inset(-grow, -grow)
        canvas.drawRoundRect(scratchRect, dp(16f) + grow, dp(16f) + grow, pulsePaint)
    }

    private fun shouldAnimate(): Boolean = isRunning &&
        animationsEnabled &&
        ValueAnimator.areAnimatorsEnabled() &&
        isAttachedToWindow &&
        isShown &&
        windowVisibility == View.VISIBLE

    // ---------------------------------------------------------------- lifecycle

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startIntroIfNeeded()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelIntro()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != View.VISIBLE) {
            cancelIntro()
        } else if (isAttachedToWindow) {
            startIntroIfNeeded()
        }
        invalidate()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != View.VISIBLE) {
            cancelIntro()
        } else if (isAttachedToWindow) {
            startIntroIfNeeded()
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        relayout(true)
        invalidate()
    }

    private fun startIntroIfNeeded() {
        if (!animationsEnabled || !ValueAnimator.areAnimatorsEnabled()) {
            intro = 1f
            return
        }
        if (introPlayed || introAnimator != null) return
        if (!isAttachedToWindow || !isShown) return
        introPlayed = true
        intro = 0f
        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = INTRO_DURATION_MS
        animator.interpolator = DecelerateInterpolator()
        animator.addUpdateListener { valueAnimator ->
            intro = valueAnimator.animatedValue as Float
            invalidate()
        }
        animator.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    intro = 1f
                    if (introAnimator === animation) introAnimator = null
                    invalidate()
                }
            },
        )
        introAnimator = animator
        animator.start()
    }

    private fun cancelIntro() {
        val animator = introAnimator
        introAnimator = null
        animator?.cancel()
    }

    // ---------------------------------------------------------------- touch: zoom / pan / tap

    private fun worldX(screenX: Float): Float = screenX / scale + panX

    private fun worldY(screenY: Float): Float = screenY / scale + panY

    private fun screenX(worldX: Float): Float = (worldX - panX) * scale

    private fun screenY(worldY: Float): Float = (worldY - panY) * scale

    /**
     * 重排 + 收 pan。
     *
     * 贴底是有条件的：只有「第一次拿到有效尺寸」或者「用户本来就停底部」时，才把 pan 拉到
     * 新的 head 上。手动上滚之后新消息进来不该抢位置，所以这件事不能塞进
     * [clampPan] 里每次 pan 都做一遍。
     */
    private fun relayout(allowStickToHead: Boolean) {
        val stick = allowStickToHead && (firstLayoutPending || isAtBottom())
        layoutContent()
        if (width <= 0 || height <= 0 || worldWidth <= 0f) {
            // 尺寸/内容还没就绪，等下一次 onSizeChanged 或 setModel 再收
            return
        }
        clampPan()
        if (stick) panY = bottomPanY()
        firstLayoutPending = false
    }

    private fun clampPan() {
        if (width <= 0 || height <= 0 || worldWidth <= 0f) {
            // 还没布局：pan 原样保留，等 onSizeChanged/relayout 再收
            return
        }
        panX = clampPanAxis(panX, worldWidth, visibleWorldWidth())
        panY = clampPanAxis(panY, worldHeight, visibleWorldHeight())
    }

    private fun visibleWorldWidth(): Float = width / scale

    private fun visibleWorldHeight(): Float = height / scale

    /** 贴底时的 panY；世界不比视口高时就是 0。 */
    private fun bottomPanY(): Float = maxPanY()

    private fun maxPanY(): Float = max(0f, worldHeight - visibleWorldHeight())

    /** 用户有没有停在底部：只有这种情况新 head 进来才跟着往下走。 */
    private fun isAtBottom(): Boolean {
        val max = maxPanY()
        return max <= 0f || panY >= max - dp(2f)
    }

    private fun panBy(dx: Float, dy: Float) {
        panX += dx
        panY += dy
        clampPan()
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (cardCount == 0) return super.onTouchEvent(event)
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                downX = event.getX(0)
                downY = event.getY(0)
                lastX = downX
                lastY = downY
                dragging = false
                scaled = false
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                // 第二根手指落下就是缩放手势：这一轮不该再算成点击
                scaled = true
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (scaleDetector.isInProgress) {
                    scaled = true
                    return true
                }
                val index = event.findPointerIndex(activePointerId)
                if (index < 0) return true
                val x = event.getX(index)
                val y = event.getY(index)
                if (!dragging && hypot(x - downX, y - downY) > touchSlop) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) {
                    // 位移只按这一帧算：scale 可能刚被缩放改过，用抬指前的旧坐标会跳一段
                    panBy(-(x - lastX) / scale, -(y - lastY) / scale)
                }
                lastX = x
                lastY = y
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                // 抬起的是当前跟踪的那根：换成剩下那根，并把坐标基线重种在它身上，
                // 这样从双指变单指的下一帧不会拿旧 lastX/lastY 算出一段假位移
                val upIndex = event.actionIndex
                if (event.getPointerId(upIndex) == activePointerId) {
                    val remaining = if (upIndex == 0) 1 else 0
                    if (remaining < event.pointerCount) {
                        activePointerId = event.getPointerId(remaining)
                        val x = event.getX(remaining)
                        val y = event.getY(remaining)
                        downX = x
                        downY = y
                        lastX = x
                        lastY = y
                    } else {
                        activePointerId = MotionEvent.INVALID_POINTER_ID
                    }
                }
                scaled = true
                dragging = false
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (!dragging && !scaled) handleTap(event.x, event.y)
                dragging = false
                scaled = false
                activePointerId = MotionEvent.INVALID_POINTER_ID
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                scaled = false
                activePointerId = MotionEvent.INVALID_POINTER_ID
                return true
            }

            else -> return true
        }
    }

    private fun handleTap(screenX: Float, screenY: Float) {
        val x = worldX(screenX)
        val y = worldY(screenY)
        for (i in cardCount - 1 downTo 0) {
            if (cards[i].rect.contains(x, y)) {
                clickCard(i)
                return
            }
        }
    }

    private fun clickCard(index: Int) {
        if (index < 0 || index >= cardCount) return
        val card = cards[index]
        // 点击事件走虚拟子节点，不要调 performClick()：它会给 host 自己发一个
        // TYPE_VIEW_CLICKED，读屏上就会出现一次「整块地图被点击」的假事件。
        sendVirtualViewClicked(index + 1, card)
        val spec = card.spec
        if (spec != null) {
            nodeClickListener?.onNodeClick(
                spec.nodeId,
                spec.messageId,
                spec.nodeIndex,
                spec.messageIndex,
            )
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return cardCount > 0
    }

    private inner class ScaleListener : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val focusX = detector.focusX
            val focusY = detector.focusY
            val worldFocusX = worldX(focusX)
            val worldFocusY = worldY(focusY)
            scale = clamp(scale * detector.scaleFactor, MIN_SCALE, MAX_SCALE)
            panX = worldFocusX - focusX / scale
            panY = worldFocusY - focusY / scale
            clampPan()
            invalidate()
            return true
        }
    }

    // ---------------------------------------------------------------- accessibility

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider {
        if (nodeProvider == null) nodeProvider = MapNodeProvider()
        return nodeProvider!!
    }

    /**
     * host 是「可上下滚动的容器」，不是按钮。
     *
     * 卡片本身是虚拟子节点，点击落在它们身上；host 上不该出现 CLICK（读屏会在整块地图上
     * 报「双击激活」，点下去却没有意义），而应该提供滚动动作，让用户不用手势也能挪动地图。
     */
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = View::class.java.name
        info.isClickable = false
        info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
        val forward = canScrollForward()
        val backward = canScrollBackward()
        info.isScrollable = forward || backward
        if (forward) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        }
        if (backward) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        }
    }

    @Suppress("DEPRECATION")
    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> scrollByAccessibility(accessibilityScrollStep())
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> scrollByAccessibility(-accessibilityScrollStep())
        else -> super.performAccessibilityAction(action, arguments)
    }

    /** 一屏的 80%，换算成世界单位；读屏滚动按页走比按像素走更好用。 */
    private fun accessibilityScrollStep(): Float =
        max(dp(48f), height * 0.8f / max(scale, 0.01f))

    private fun scrollByAccessibility(delta: Float): Boolean {
        if (if (delta > 0f) !canScrollForward() else !canScrollBackward()) return false
        panY = if (delta > 0f) min(bottomPanY(), panY + delta) else max(0f, panY + delta)
        invalidate()
        return true
    }

    private fun canScrollForward(): Boolean = panY < maxPanY() - 0.5f

    private fun canScrollBackward(): Boolean = maxPanY() > 0f && panY > 0.5f

    private fun virtualNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
        val index = virtualViewId - 1
        if (index < 0 || index >= cardCount) return null
        val card = cards[index]
        val info = AccessibilityNodeInfo.obtain()
        info.setSource(this, virtualViewId)
        info.setParent(this)
        info.packageName = context.packageName
        info.className = "android.widget.Button"
        info.contentDescription = card.description
        info.isClickable = true
        info.isEnabled = true
        info.isFocusable = true
        info.isVisibleToUser = true
        val bounds = Rect()
        boundsOnScreen(card, bounds)
        info.setBoundsInScreen(bounds)
        info.addAction(AccessibilityNodeInfo.ACTION_CLICK)
        if (accessibilityFocusedId == virtualViewId) {
            info.isAccessibilityFocused = true
            info.addAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS)
        } else {
            info.addAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
        }
        return info
    }

    private fun boundsOnScreen(card: Card, out: Rect) {
        getLocationOnScreen(locationOnScreen)
        out.set(
            (locationOnScreen[0] + screenX(card.rect.left)).roundToInt(),
            (locationOnScreen[1] + screenY(card.rect.top)).roundToInt(),
            (locationOnScreen[0] + screenX(card.rect.right)).roundToInt(),
            (locationOnScreen[1] + screenY(card.rect.bottom)).roundToInt(),
        )
    }

    private fun virtualIdAt(x: Float, y: Float): Int {
        val wx = worldX(x)
        val wy = worldY(y)
        for (i in cardCount - 1 downTo 0) {
            if (cards[i].rect.contains(wx, wy)) return i + 1
        }
        return INVALID_ID
    }

    private fun sendVirtualViewClicked(virtualViewId: Int, card: Card) {
        val manager = accessibilityManager
        if (manager == null || !manager.isEnabled) return
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_CLICKED)
        event.packageName = context.packageName
        event.className = "android.widget.Button"
        event.contentDescription = card.description
        event.setSource(this, virtualViewId)
        sendToParent(event)
    }

    private fun sendToParent(event: AccessibilityEvent) {
        parent?.requestSendAccessibilityEvent(this, event)
    }

    private fun sendVirtualHoverEvent(virtualViewId: Int, eventType: Int) {
        val provider = getAccessibilityNodeProvider()
        val info = provider.createAccessibilityNodeInfo(virtualViewId) ?: return
        val event = AccessibilityEvent.obtain(eventType)
        event.packageName = context.packageName
        event.className = "android.widget.Button"
        event.contentDescription = info.contentDescription
        event.setSource(this, virtualViewId)
        sendToParent(event)
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        val manager = accessibilityManager
        if (manager != null && manager.isEnabled && manager.isTouchExplorationEnabled) {
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                    val id = virtualIdAt(event.x, event.y)
                    if (id != hoveredVirtualId) {
                        if (hoveredVirtualId != INVALID_ID) {
                            sendVirtualHoverEvent(
                                hoveredVirtualId,
                                AccessibilityEvent.TYPE_VIEW_HOVER_EXIT,
                            )
                        }
                        hoveredVirtualId = id
                        if (id != INVALID_ID) {
                            sendVirtualHoverEvent(id, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)
                        }
                    }
                    return true
                }

                MotionEvent.ACTION_HOVER_EXIT -> {
                    if (hoveredVirtualId != INVALID_ID) {
                        sendVirtualHoverEvent(
                            hoveredVirtualId,
                            AccessibilityEvent.TYPE_VIEW_HOVER_EXIT,
                        )
                        hoveredVirtualId = INVALID_ID
                    }
                    return true
                }

                else -> Unit
            }
        }
        return super.dispatchHoverEvent(event)
    }

    private inner class MapNodeProvider : AccessibilityNodeProvider() {
        override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
            if (virtualViewId == AccessibilityNodeProvider.HOST_VIEW_ID) {
                val info = AccessibilityNodeInfo.obtain(this@NativeConversationMap)
                onInitializeAccessibilityNodeInfo(info)
                info.contentDescription = this@NativeConversationMap.contentDescription
                for (i in 0 until cardCount) {
                    info.addChild(this@NativeConversationMap, i + 1)
                }
                return info
            }
            return virtualNodeInfo(virtualViewId)
        }

        override fun performAction(
            virtualViewId: Int,
            action: Int,
            arguments: Bundle?,
        ): Boolean {
            if (virtualViewId == AccessibilityNodeProvider.HOST_VIEW_ID) {
                return performAccessibilityAction(action, arguments)
            }
            val index = virtualViewId - 1
            if (index < 0 || index >= cardCount) return false
            when (action) {
                AccessibilityNodeInfo.ACTION_CLICK -> {
                    clickCard(index)
                    return true
                }

                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
                    if (accessibilityFocusedId == virtualViewId) return false
                    accessibilityFocusedId = virtualViewId
                    val event = AccessibilityEvent.obtain(
                        AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED,
                    )
                    event.setSource(this@NativeConversationMap, virtualViewId)
                    event.className = "android.widget.Button"
                    sendToParent(event)
                    invalidate()
                    return true
                }

                AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> {
                    if (accessibilityFocusedId != virtualViewId) return false
                    accessibilityFocusedId = INVALID_ID
                    val event = AccessibilityEvent.obtain(
                        AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED,
                    )
                    event.setSource(this@NativeConversationMap, virtualViewId)
                    sendToParent(event)
                    invalidate()
                    return true
                }

                else -> return false
            }
        }

        override fun findFocus(focus: Int): AccessibilityNodeInfo? {
            if (focus == AccessibilityNodeInfo.FOCUS_ACCESSIBILITY &&
                accessibilityFocusedId != INVALID_ID
            ) {
                return virtualNodeInfo(accessibilityFocusedId)
            }
            return null
        }
    }

    companion object {
        /** 用户消息 */
        const val KIND_USER = 0

        /** 助手消息 */
        const val KIND_ASSISTANT = 1

        /** 系统消息、压缩检查点 */
        const val KIND_SYSTEM = 2

        /** 工具消息 */
        const val KIND_TOOL = 3

        /** 子代理回投、只有 Notice 的消息 */
        const val KIND_NOTICE = 4

        private const val INTRO_DURATION_MS = 620L

        /** head 脉冲一圈的时长 */
        private const val PULSE_PERIOD_MS = 1500L

        private const val MIN_SCALE = 0.72f
        private const val MAX_SCALE = 2.2f

        private const val INVALID_ID = Int.MIN_VALUE

        private fun clamp(value: Float, min: Float, max: Float): Float =
            if (value < min) min else if (value > max) max else value

        /** 世界坐标里的包围盒是否完全落在视口之外（margin 用来兜住描边与标签）。 */
        private fun isOutside(
            bounds: RectF,
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            margin: Float,
        ): Boolean = bounds.right < left - margin ||
            bounds.left > right + margin ||
            bounds.bottom < top - margin ||
            bounds.top > bottom + margin

        /** 卡片数量、节点下标、选中变体的 key 共同决定结构；纯文字增长不影响签名。 */
        private fun computeStructureSignature(list: List<NodeGroup>): Long {
            var hash = 1125899906842597L
            for (group in list) {
                val selected = group.selected()
                hash = hash * 31 + group.nodeIndex
                hash = hash * 31 + group.nodes.size
                hash = hash * 31 + (selected?.key?.hashCode() ?: 0)
            }
            return hash
        }

        /**
         * 单个轴收 pan。
         *
         * 世界比视口小（缩到 1 倍以下）时内容应该居中。世界 -> 屏幕的映射是
         * `(world - pan) * scale`，要让内容居中，屏幕两端留白相等，解得
         * `pan = (worldSize - viewportSize) / 2`——这个值是**负**的。所以不能像以前
         * 那样死守 `[0, max]`，否则缩小之后内容会黏在左上角。
         */
        private fun clampPanAxis(pan: Float, worldSize: Float, visibleSize: Float): Float {
            if (worldSize <= visibleSize) return (worldSize - visibleSize) / 2f
            return clamp(pan, 0f, worldSize - visibleSize)
        }
    }
}

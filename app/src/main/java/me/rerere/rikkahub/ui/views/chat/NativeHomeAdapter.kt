package me.rerere.rikkahub.ui.views.chat

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.R as AppCompatR
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MaterialR
import com.google.android.material.button.MaterialButton
import me.rerere.rikkahub.R
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 侧栏会话列表的适配器。
 *
 * 行只有五种（见 [HomeRow.Kind]），全部由 [HomeRow] 一个类描述，
 * 所以这里只有一个 ViewHolder 类型 + 一个 `when`，不按类型拆多个 holder。
 *
 * 图标不在这里画：HugeIcons 的 pathData 是编译后的 `ImageVector.Builder`
 * 字节码调用序列，View 侧取不到。图标位留一个 [FrameLayout]，
 * 由 [Listener.bindIcon] 交给 Compose 渲染。
 *
 * 方法名一律保留 `setXxx` 形态而不是 Kotlin 属性：[NativeHome] 的调用点写的是
 * `adapter.setTheme(theme)` 这一类，一次语言迁移不该顺手改调用点。
 */
class NativeHomeAdapter : RecyclerView.Adapter<NativeHomeAdapter.RowHolder>() {

    /** 行上的交互回调。全部转给桥接层，这里不自己动数据。 */
    interface Listener {
        /**
         * 点了一条会话。
         *
         * @param rowView 那一行本身。容器变换要拿它的窗口矩形当起点 ——
         *                没有起点就只能是整窗淡入，看不出「这一行长成了会话页」
         */
        fun onConversationClick(conversationId: String, rowView: View)

        /** 长按了一条会话 —— 开操作菜单。参数是行本身，菜单要拿它的矩形当起点。 */
        fun onConversationLongClick(rowView: View, row: HomeRow)

        /**
         * 多选态下点了一条会话 —— 切换勾选，不导航。
         *
         * @param checked 这一下之后应该是勾上还是取消
         */
        fun onConversationToggle(conversationId: String, checked: Boolean)

        /** 点了分区标题（折叠 / 展开）。 */
        fun onHeaderClick(row: HomeRow)

        /**
         * 点了「查看更多」—— 把整张列表换成完整版。
         *
         * 只换当前这一个 Tab：别的 Tab 各有自己的窗口，用户没在看的那些
         * 不必跟着展开。
         */
        fun onExpandAll()

        /** 长按了文件夹标题 —— 开编辑菜单。 */
        fun onFolderHeaderLongClick(rowView: View, row: HomeRow)

        /**
         * 往图标位里填图标。
         *
         * @param container 目标容器
         * @param iconKey   图标标识，由桥接层解释（"folder" / "pin" / "chevron_down" …）
         * @param tint      着色
         */
        fun bindIcon(container: ViewGroup, iconKey: String, tint: Int)
    }

    private val rows = ArrayList<HomeRow>()

    /** 「查看更多」那一行的文案。由宿主灌进来，不在这里读资源。 */
    private var moreLabel = ""

    private var listener: Listener? = null

    /** 多选模式：会话行左侧出现勾选圈。 */
    private var selectionMode = false

    /** 当前打开的会话 id，高亮用。 */
    private var currentConversationId: String? = null

    /** 由 [NativeHome] 在构造时注入，给 [colorAttr] 解析主题用。 */
    private var appContext: Context? = null

    /** 运行期调色板，见 [NativeChatTheme.colorFor]。 */
    private var theme: NativeChatTheme? = null

    fun setListener(value: Listener?) {
        listener = value
    }

    /** 「查看更多」那一行的文案。 */
    fun setMoreLabel(label: String) {
        if (moreLabel == label) return
        moreLabel = label
        // 只刷这一行：整表重绘会把滚动位置与展开态一起抖一下
        for (i in rows.indices) {
            if (rows[i].kind == HomeRow.Kind.MORE) {
                notifyItemChanged(i)
                break
            }
        }
    }

    fun setSelectionMode(enabled: Boolean) {
        if (selectionMode == enabled) return
        selectionMode = enabled
        // 换 viewType 只能整表重绘：RecyclerView 不支持同一个位置换 holder 类型，
        // 用 payload 局部更新会留下旧布局
        notifyDataSetChanged()
    }

    fun setCurrentConversationId(id: String?) {
        if (currentConversationId == id) return
        currentConversationId = id
        notifyItemRangeChanged(0, rows.size, PAYLOAD_CURRENT)
    }

    /**
     * 换一批行。
     *
     * 用 [DiffUtil] 而不是 `notifyDataSetChanged`：会话列表会随流式输出
     * 频繁刷新标题与「运行中」状态，整表重绘会让滚动位置和展开动画都跳。
     */
    fun submitList(next: List<HomeRow>) {
        val diff = DiffUtil.calculateDiff(RowDiff(rows, next), true)
        rows.clear()
        rows.addAll(next)
        diff.dispatchUpdatesTo(this)
    }

    /** Tab 切换时整批替换，由列表容器负责淡入。 */
    fun replaceList(next: List<HomeRow>) {
        rows.clear()
        rows.addAll(next)
        notifyDataSetChanged()
    }

    fun snapshot(): List<HomeRow> = ArrayList(rows)

    fun rowAt(position: Int): HomeRow? = rows.getOrNull(position)

    fun attachContext(context: Context) {
        appContext = context
        // 「查看更多」的文案在这里取：适配器不持有 Activity，也不该自己去读资源表
        setMoreLabel(context.getString(R.string.home_page_show_more))
    }

    fun setTheme(value: NativeChatTheme?) {
        theme = value
    }

    override fun getItemCount(): Int = rows.size

    override fun getItemViewType(position: Int): Int {
        val row = rows[position]
        // 多选态下会话行换成 Outline Toggle 按钮，是另一种布局，
        // 所以 viewType 要分开 —— 否则 RecyclerView 会复用旧的 ViewHolder，
        // 布局对不上
        if (row.kind == HomeRow.Kind.CONVERSATION && selectionMode) {
            return VIEW_TYPE_CONVERSATION_TOGGLE
        }
        return row.kind.ordinal
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder {
        val inflater = LayoutInflater.from(parent.context)
        if (viewType == VIEW_TYPE_CONVERSATION_TOGGLE) {
            val view = inflater.inflate(R.layout.l3_native_home_conversation_toggle, parent, false)
            return RowHolder(view, HomeRow.Kind.CONVERSATION)
        }
        val kind = HomeRow.Kind.entries[viewType]
        val view = when (kind) {
            HomeRow.Kind.CONVERSATION -> inflater.inflate(R.layout.l3_native_home_conversation, parent, false)
            HomeRow.Kind.MORE -> inflater.inflate(R.layout.l3_native_home_more, parent, false)
            else -> inflater.inflate(R.layout.l3_native_home_section_header, parent, false)
        }
        return RowHolder(view, kind)
    }

    override fun onBindViewHolder(holder: RowHolder, position: Int) {
        holder.bind(rows[position])
    }

    override fun onBindViewHolder(holder: RowHolder, position: Int, payloads: List<Any>) {
        if (payloads.isEmpty()) {
            holder.bind(rows[position])
            return
        }
        // 只换了选中态或当前高亮，不必整行重建 —— 重建会把行内 ComposeView 也拆了重挂
        val row = rows[position]
        if (payloads.contains(PAYLOAD_SELECTION) && row.kind == HomeRow.Kind.CONVERSATION) {
            holder.bindCheck(row)
        }
        if (payloads.contains(PAYLOAD_CURRENT) && row.kind == HomeRow.Kind.CONVERSATION) {
            holder.bindCurrent(row)
        }
    }

    inner class RowHolder(itemView: View, private val kind: HomeRow.Kind) :
        RecyclerView.ViewHolder(itemView) {

        // 会话行
        private val check: FrameLayout?
        private val title: TextView?
        private val pin: FrameLayout?
        private val status: FrameLayout?
        private val conversationRoot: LinearLayout?

        // 多选态的会话行
        private val toggle: MaterialButton?
        private val toggleRoot: View?

        // 标题行
        private val sectionIcon: FrameLayout?
        private val sectionLabel: TextView?
        private val sectionCount: TextView?
        private val sectionChevron: FrameLayout?
        private val sectionRoot: LinearLayout?

        // 「查看更多」：整行是热区（48dp），字在里面对齐居中
        private val moreRoot: View?
        private val moreText: TextView?

        init {
            when (kind) {
                HomeRow.Kind.CONVERSATION -> {
                    // 两种布局：普通行与多选态的 toggle 行。按 id 探测实际是哪一种
                    toggle = itemView.findViewById(R.id.l3_native_toggle_button)
                    toggleRoot = itemView.findViewById(R.id.l3_native_toggle_root)
                    conversationRoot = itemView.findViewById(R.id.l3_native_conv_root)
                    check = itemView.findViewById(R.id.l3_native_conv_check)
                    title = itemView.findViewById(R.id.l3_native_conv_title)
                    pin = itemView.findViewById(R.id.l3_native_conv_pin)
                    status = itemView.findViewById(R.id.l3_native_conv_status)
                    sectionIcon = null
                    sectionLabel = null
                    sectionCount = null
                    sectionChevron = null
                    sectionRoot = null
                    moreRoot = null
                    moreText = null
                }

                HomeRow.Kind.MORE -> {
                    moreRoot = itemView.findViewById(R.id.l3_native_more_root)
                    moreText = itemView.findViewById(R.id.l3_native_more_label)
                    sectionRoot = null
                    sectionIcon = null
                    sectionLabel = null
                    sectionCount = null
                    sectionChevron = null
                    conversationRoot = null
                    check = null
                    title = null
                    pin = null
                    status = null
                    toggle = null
                    toggleRoot = null
                }

                else -> {
                    sectionRoot = itemView.findViewById(R.id.l3_native_section_root)
                    sectionIcon = itemView.findViewById(R.id.l3_native_section_icon)
                    sectionLabel = itemView.findViewById(R.id.l3_native_section_label)
                    sectionCount = itemView.findViewById(R.id.l3_native_section_count)
                    sectionChevron = itemView.findViewById(R.id.l3_native_section_chevron)
                    conversationRoot = null
                    check = null
                    title = null
                    pin = null
                    status = null
                    toggle = null
                    toggleRoot = null
                    moreRoot = null
                    moreText = null
                }
            }
        }

        fun bind(row: HomeRow) {
            when (row.kind) {
                HomeRow.Kind.CONVERSATION -> bindConversation(row)
                HomeRow.Kind.MORE -> bindMore(row)
                else -> bindSection(row)
            }
        }

        /**
         * 「查看更多」那一行。
         *
         * 整行就是 48dp 的可点区域（M3 列表项高度、Android 最小触摸目标），
         * 字在中间居中、字号小一号 —— 视觉上仍是一条轻行，但不用瞄着点。
         *
         * 这里**不挂 TouchDelegate**。早先那一版把行高压到 13dp、再用
         * `setTouchDelegate(new TouchDelegate(rect, view))` 把热区补回 48dp，
         * 结果是必崩：委托的目标就是 View 自己，`View.onTouchEvent` 一开头
         * 查 mTouchDelegate，委托把事件平移进本 View 的边界后 dispatch 回来，
         * 又命中同一条委托 —— `View.dispatchTouchEvent → TouchDelegate.onTouchEvent
         * → View.onTouchEvent → performOnTouchCallback → dispatchTouchEvent` 无限递归，
         * 直到 StackOverflowError。触摸区只能靠布局本身给够，不能自指委托。
         *
         * 缩进用 margin 而不是 padding：这一行的字是居中的，
         * [applyIndent] 会把左右 padding 改成缩进量，居中就被推歪了。
         */
        private fun bindMore(row: HomeRow) {
            val root = moreRoot ?: return
            moreText?.apply {
                text = moreLabel
                setTextColor(colorAttr(AppCompatR.attr.colorPrimary))
            }
            val raw = root.layoutParams
            if (raw is ViewGroup.MarginLayoutParams) {
                val margin = dp(12) + max(0, row.depth) * dp(16)
                raw.marginStart = margin
                raw.marginEnd = margin
                root.layoutParams = raw
            }
            // 按下反馈跟会话行 / 段标题同一套：运行期 onSurface 的 12% 涟漪。
            // 不用 ?attr/selectableItemBackground —— 那是静态主题的青绿
            root.background = rippleBackground(colorAttr(MaterialR.attr.colorOnSurface))
            root.setOnClickListener { listener?.onExpandAll() }
        }

        private fun bindConversation(row: HomeRow) {
            // 多选态：整行是一颗 Outline Toggle 按钮
            if (toggle != null) {
                bindConversationToggle(row)
                return
            }
            val root = conversationRoot ?: return
            val label = title ?: return
            label.text = row.title
            // 原版会话标题走默认 bodyLarge 的 onSurface；布局里的 ?attr 是静态主题，得覆盖
            label.setTextColor(colorAttr(MaterialR.attr.colorOnSurface))

            applyIndent(root, row.depth)
            bindCheck(row)
            bindCurrent(row)

            pin?.let { pinView ->
                if (row.pinned) {
                    pinView.visibility = View.VISIBLE
                    bindIconInto(pinView, ICON_PIN, colorAttr(AppCompatR.attr.colorPrimary))
                } else {
                    pinView.visibility = View.GONE
                    pinView.removeAllViews()
                }
            }
            bindStatus(row)

            root.setOnClickListener { listener?.onConversationClick(row.conversationId, it) }
            root.setOnLongClickListener {
                listener?.onConversationLongClick(it, row)
                true
            }
        }

        /**
         * 行首那颗状态图标。
         *
         * 四种状态各一套形状与颜色：运行中绿圈、跑完灰勾、失败红叹号、归档黄盒。
         * 后两种桥接层目前不会产出（会话模型上还没那两个字段），画法与配色先备在这儿。
         */
        private fun bindStatus(row: HomeRow) {
            val container = status ?: return
            val key: String
            val color: Int
            when (row.status) {
                HomeRow.Status.RUNNING -> {
                    key = ICON_STATUS_RUNNING
                    color = STATUS_COLOR_RUNNING
                }

                HomeRow.Status.FAILED -> {
                    key = ICON_STATUS_FAILED
                    color = STATUS_COLOR_FAILED
                }

                HomeRow.Status.ARCHIVED -> {
                    key = ICON_STATUS_ARCHIVED
                    color = STATUS_COLOR_ARCHIVED
                }

                HomeRow.Status.DONE -> {
                    key = ICON_STATUS_DONE
                    color = STATUS_COLOR_DONE
                }
            }
            bindIconInto(container, key, color)
        }

        /**
         * 多选态的一行：Outline Toggle 按钮。
         *
         * 勾选状态由 MaterialButton 自己的 checked 管，图标与底色跟着
         * `checkedIcon` / `checkedIconTint` 切换，这里只负责把状态写进去。
         */
        private fun bindConversationToggle(row: HomeRow) {
            val button = toggle ?: return
            val root = toggleRoot ?: return

            button.text = row.title
            button.isChecked = row.checked

            // 描边、文字、图标、底色全都要按运行期调色板重灌一遍 ——
            // 布局里那些 @color/l3_native_toggle_* 与 ?attr 解析的是静态主题的 baseline 紫灰。
            // 原版多选行是 M3 的 outlined toggle：选中 primary / onPrimary，未选中透明 + outline。
            applyToggleColors(button)

            // 图标本身没有 checked 变体（checkedIcon 是 MaterialCardView 的属性），
            // 所以这一个还得按状态换。
            button.setIconResource(
                if (row.checked) R.drawable.l3_native_ic_toggle_on else R.drawable.l3_native_ic_toggle_off,
            )

            applyIndent(root, row.depth)

            // 点击切换勾选，不直接进会话 —— 多选态下点一行是选它
            button.setOnClickListener {
                listener?.onConversationToggle(row.conversationId, !row.checked)
            }
            // 长按仍然开操作菜单，与其他状态一致
            button.setOnLongClickListener {
                listener?.onConversationLongClick(it, row)
                true
            }
        }

        /**
         * 多选行那颗 Outline Toggle 的配色，按运行期调色板重灌。
         *
         * 对应原版的 M3 outlined toggle：选中时底色 primary、文字与图标 onPrimary；
         * 未选中时底色透明、文字 onSurface、图标 onSurfaceVariant，描边 outline。
         * 禁用态压 38%，与 M3 一致。
         */
        private fun applyToggleColors(button: MaterialButton) {
            val primary = colorAttr(AppCompatR.attr.colorPrimary)
            val onPrimary = colorAttr(MaterialR.attr.colorOnPrimary)
            val onSurface = colorAttr(MaterialR.attr.colorOnSurface)
            val onSurfaceVariant = colorAttr(MaterialR.attr.colorOnSurfaceVariant)
            val outline = colorAttr(MaterialR.attr.colorOutline)

            button.backgroundTintList = ColorStateList(
                TOGGLE_STATES,
                intArrayOf(dim(primary), primary, Color.TRANSPARENT, Color.TRANSPARENT),
            )
            button.setTextColor(
                ColorStateList(
                    TOGGLE_STATES,
                    intArrayOf(dim(onPrimary), onPrimary, dim(onSurface), onSurface),
                ),
            )
            button.setIconTint(
                ColorStateList(
                    TOGGLE_STATES,
                    intArrayOf(dim(onPrimary), onPrimary, dim(onSurfaceVariant), onSurfaceVariant),
                ),
            )
            button.strokeColor = ColorStateList.valueOf(outline)
            button.setRippleColor(ColorStateList.valueOf((onPrimary and 0x00FFFFFF) or 0x1F000000))
        }

        /** M3 的禁用态：压到 38% 不透明度。 */
        private fun dim(color: Int): Int = (color and 0x00FFFFFF) or 0x61000000

        /**
         * 按层级加左缩进。
         *
         * 层级靠缩进表达，不是只靠折叠箭头：收起时那一层还在，
         * 看缩进就知道它属于哪一段。
         */
        private fun applyIndent(view: View, depth: Int) {
            val base = dp(12)
            val step = dp(16)
            val start = base + max(0, depth) * step
            view.setPaddingRelative(start, view.paddingTop, view.paddingEnd, view.paddingBottom)
        }

        fun bindCheck(row: HomeRow) {
            val container = check ?: return
            if (!selectionMode) {
                container.visibility = View.GONE
                container.removeAllViews()
                return
            }
            container.visibility = View.VISIBLE
            container.removeAllViews()

            val size = dp(14)
            val circle = FrameLayout(container.context)
            circle.layoutParams = FrameLayout.LayoutParams(size, size)

            if (row.checked) {
                circle.background = circleBackground(colorAttr(AppCompatR.attr.colorPrimary))
                bindIconInto(circle, ICON_CHECK, colorAttr(MaterialR.attr.colorOnPrimary))
            } else {
                circle.background = circleBackground(colorAttr(MaterialR.attr.colorOutlineVariant))
            }
            container.addView(circle)
        }

        fun bindCurrent(row: HomeRow) {
            val root = conversationRoot ?: return
            if (row.conversationId == currentConversationId) {
                // 当前会话的高亮底 = 原版的 surfaceColorAtElevation(8.dp)：
                // surfaceTint 按 8dp 算出的透明度压到 surface 上，不是写死的 surfaceContainerHigh。
                // 原版还套了一层 glassColor，那一层在当前实现里是恒等函数，不必再乘一遍。
                root.background = roundedBackground(surfaceAtElevation(8f))
            } else {
                // 其余行回到带涟漪的默认底。
                //
                // 不能再用 ?attr/selectableItemBackground：它解析的是静态主题的
                // colorControlHighlight（Neko 青绿），而这一整行的文字、图标、
                // 高亮底都走运行期调色板 —— 点一下整行亮一层绿，和整体对不上。
                // 按运行期 onSurface 的 12% 自己造一片涟漪
                root.background = rippleBackground(colorAttr(MaterialR.attr.colorOnSurface))
            }
        }

        /** 运行期色的一片涟漪。没有 mask：整行铺满，与原来的默认底同形。 */
        private fun rippleBackground(color: Int): Drawable {
            val layer = ColorUtils.setAlphaComponent(color, 0x1F)
            return RippleDrawable(ColorStateList.valueOf(layer), null, null)
        }

        private fun bindSection(row: HomeRow) {
            val label = sectionLabel ?: return
            val root = sectionRoot ?: return

            label.text = row.label
            // 原版 FolderSectionHeader / DateHeaderItem 的标题与箭头都是 colorScheme.primary，
            // 数量是 onSurfaceVariant。布局里的 ?attr 解析的是静态主题，得用运行期调色板覆盖
            label.setTextColor(colorAttr(AppCompatR.attr.colorPrimary))
            applyIndent(root, row.depth)

            sectionCount?.let { count ->
                if (row.count > 0) {
                    count.text = row.count.toString()
                    count.setTextColor(colorAttr(MaterialR.attr.colorOnSurfaceVariant))
                    count.visibility = View.VISIBLE
                } else {
                    count.visibility = View.GONE
                }
            }

            // 置顶段是唯一铺底的标题：原版 PinnedHeader 用 surfaceContainerLow 铺满整行、
            // 不带圆角（它也不是可点项）。日期标题与文件夹标题都不铺底，只留可点区域 ——
            // 层级因此一眼分得出来。
            if (row.kind == HomeRow.Kind.PINNED_HEADER) {
                root.setBackgroundColor(colorAttr(MaterialR.attr.colorSurfaceContainerLow))
            } else {
                // 与会话行同一个理由：?attr 那条走静态主题的青绿
                root.background = rippleBackground(colorAttr(MaterialR.attr.colorOnSurface))
            }

            sectionIcon?.let { icon ->
                if (row.kind == HomeRow.Kind.FOLDER_HEADER || row.kind == HomeRow.Kind.PINNED_HEADER) {
                    icon.visibility = View.VISIBLE
                    bindIconInto(icon, ICON_FOLDER, colorAttr(AppCompatR.attr.colorPrimary))
                } else {
                    icon.visibility = View.GONE
                    icon.removeAllViews()
                }
            }

            sectionChevron?.let { chevron ->
                if (row.isCollapsible) {
                    chevron.visibility = View.VISIBLE
                    bindIconInto(
                        chevron,
                        if (row.collapsed) ICON_CHEVRON_DOWN else ICON_CHEVRON_UP,
                        colorAttr(AppCompatR.attr.colorPrimary),
                    )
                } else {
                    chevron.visibility = View.GONE
                    chevron.removeAllViews()
                }
            }

            // 置顶段不可折叠，点了不该有反应
            if (row.isCollapsible) {
                root.setOnClickListener { listener?.onHeaderClick(row) }
            } else {
                root.setOnClickListener(null)
                root.isClickable = false
            }

            // 只有真实文件夹能长按编辑：「未归类」与日期段都不行
            if (row.isEditable) {
                root.setOnLongClickListener {
                    listener?.onFolderHeaderLongClick(it, row)
                    true
                }
            } else {
                root.setOnLongClickListener(null)
                root.isLongClickable = false
            }
        }

        /** 把一个图标位交给桥接层。每次都清空重挂 —— 图标 key 变了就得换内容。 */
        private fun bindIconInto(container: ViewGroup, iconKey: String, tint: Int) {
            container.removeAllViews()
            listener?.bindIcon(container, iconKey, tint)
        }
    }

    private fun circleBackground(color: Int): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun roundedBackground(color: Int): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        // 原版条目是 clip(RoundedCornerShape(50f)) —— 50 是像素不是百分比，
        // 换算成 dp 大约 16~17dp。这里跟行高对齐取 20dp，观感与圆角胶囊一致。
        cornerRadius = dp(20).toFloat()
        setColor(color)
    }

    private fun dp(value: Int): Int {
        val density = appContext?.resources?.displayMetrics?.density
            ?: Resources.getSystem().displayMetrics.density
        return (value * density).roundToInt()
    }

    private fun colorAttr(attr: Int): Int {
        // 这里没有 Context，走 Resources 的默认主题拿不到 attr；
        // 用系统当前主题的解析结果（与 NativeSelectMenu 同一套做法，但在 adapter 里
        // 只能依赖 Application context 的主题，见 NativeHome 注入的 theme 主题）
        val ctx = appContext
        var fallback = Color.GRAY
        if (ctx != null) {
            val value = TypedValue()
            if (ctx.theme.resolveAttribute(attr, value, true)) {
                fallback = if (value.resourceId != 0) {
                    ContextCompat.getColor(ctx, value.resourceId)
                } else {
                    value.data
                }
            }
        }
        // 优先取运行期调色板：静态主题那套是 baseline 紫灰，和界面其余部分对不上
        return theme?.colorFor(attr, fallback) ?: fallback
    }

    /**
     * 抬升后的表面色，对齐 Compose 的 `surfaceColorAtElevation`。
     *
     * 没有运行期调色板时退回静态主题的 surfaceContainerHigh —— 那是原来写死的近似值，
     * 只在主题还没推下来的极短窗口里会用到。
     */
    private fun surfaceAtElevation(elevationDp: Float): Int =
        theme?.surfaceAtElevation(elevationDp)
            ?: colorAttr(MaterialR.attr.colorSurfaceContainerHigh)

    /** 两个列表的差异比对。 */
    private class RowDiff(oldRows: List<HomeRow>, private val newRows: List<HomeRow>) :
        DiffUtil.Callback() {

        private val oldRows = ArrayList(oldRows)

        override fun getOldListSize(): Int = oldRows.size

        override fun getNewListSize(): Int = newRows.size

        override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean =
            oldRows[oldPos].key == newRows[newPos].key

        override fun areContentsTheSame(oldPos: Int, newPos: Int): Boolean {
            val a = oldRows[oldPos]
            val b = newRows[newPos]
            return a.kind == b.kind &&
                a.label == b.label &&
                a.count == b.count &&
                a.collapsed == b.collapsed &&
                a.title == b.title &&
                a.pinned == b.pinned &&
                a.status == b.status &&
                a.checked == b.checked
        }
    }

    private companion object {
        /** 多选态的会话行。取一个不和 [HomeRow.Kind.ordinal] 撞的值。 */
        const val VIEW_TYPE_CONVERSATION_TOGGLE = 100

        val PAYLOAD_SELECTION = Any()
        val PAYLOAD_CURRENT = Any()

        /** 图标 key。桥接层按这些字符串决定画哪个 HugeIcons。 */
        const val ICON_FOLDER = "folder"
        const val ICON_PIN = "pin"
        const val ICON_CHEVRON_DOWN = "chevron_down"
        const val ICON_CHEVRON_UP = "chevron_up"
        const val ICON_CHECK = "check"
        const val ICON_STATUS_RUNNING = "status_running"
        const val ICON_STATUS_DONE = "status_done"
        const val ICON_STATUS_FAILED = "status_failed"
        const val ICON_STATUS_ARCHIVED = "status_archived"

        /**
         * 会话行状态图标的四个固定色。
         *
         * 不从调色板取：这是语义色，像红绿灯 —— 换一套品牌配色不该让「失败」变成
         * 另一个红，也不该让「归档」跟「在跑」撞色。取值对齐 `extendColors`
         * 的浅色那一套，深色主题下也够亮。
         */
        const val STATUS_COLOR_RUNNING = 0xFF00B42A.toInt()
        const val STATUS_COLOR_DONE = 0xFF9E9E9E.toInt()
        const val STATUS_COLOR_FAILED = 0xFFF53F3F.toInt()
        const val STATUS_COLOR_ARCHIVED = 0xFFE0A030.toInt()

        /** 多选 toggle 的四态：禁用+选中、选中、禁用、常态。 */
        val TOGGLE_STATES: Array<IntArray> = arrayOf(
            intArrayOf(-android.R.attr.state_enabled, android.R.attr.state_checked),
            intArrayOf(android.R.attr.state_checked),
            intArrayOf(-android.R.attr.state_enabled),
            intArrayOf(),
        )
    }
}

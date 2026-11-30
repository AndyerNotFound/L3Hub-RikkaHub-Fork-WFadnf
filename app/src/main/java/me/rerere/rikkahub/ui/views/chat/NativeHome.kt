package me.rerere.rikkahub.ui.views.chat

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.IdRes
import androidx.appcompat.R as AppCompatR
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MaterialR
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.tabs.TabLayout
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt
import me.rerere.rikkahub.R

/**
 * 侧边栏的 View 外壳：顶部固定区 + 会话列表 + 底部固定区。
 *
 * 布局对齐原版 RikkaHub 的 `ChatDrawer` —— 会话历史以外的部分保持原版形态：
 * - 顶部：更新提醒、备份提醒、用户信息（头像/昵称/问候语）、三条快捷入口、文件夹条
 * - 底部：助手选择器、五颗圆形按钮（助手/菜单/收藏/统计/设置）
 *
 * 哪些东西不在这个类里画：
 * - **图标** —— HugeIcons 的 pathData 是编译后的 `ImageVector.Builder`
 *   字节码调用序列，View 侧取不到，只能靠 [IconBinder] 交给 Compose；
 * - **更新卡 / 备份卡 / 头像 / 问候语 / 助手选择器** —— 这些要读 koin 与
 *   CompositionLocal，整块用 ComposeView 嵌，由桥接层填。
 *
 * 数据全部由桥接层推进来，这个类不持有任何业务状态，也不自己改数据。
 *
 * 会话列表是**每个文件夹 Tab 一份**：各自的 [RecyclerView]、各自的适配器、
 * 各自的滚动位置。早先所有 Tab 共用同一个列表，切 Tab 只是整批换行 —— 于是两个 Tab
 * 其实是同一个 View，手快连点时数据还没落定、指示条已经走了，再点一下就被带去了别的
 * Tab；而「聊天」那一份又正好是共用的那块，所以它总像在显示所有对话。
 *
 * 方法名一律保留 `setXxx` 形态而不是 Kotlin 属性：调用点写的是 `home.setTheme(theme)`
 * 这一类，一次语言迁移不该顺手改调用点。
 */
class NativeHome @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    /** 图标交给 Compose 画。 */
    fun interface IconBinder {
        /**
         * @param container 目标容器
         * @param iconKey   图标标识，由实现方解释
         * @param tint      着色
         */
        fun bindIcon(container: ViewGroup, iconKey: String, tint: Int)
    }

    /** 顶栏与底栏里那些「整块交给 Compose」的插槽。 */
    fun interface SlotBinder {
        /**
         * @param container 目标容器
         * @param slot      插槽标识，见 [SLOT_UPDATE_CARD] 等常量
         */
        fun bindSlot(container: ViewGroup, slot: String)
    }

    /** 侧栏上的交互，全部转给桥接层。 */
    interface Listener {
        /**
         * 开一个新会话。
         *
         * 与会话行走同一条路：开独立窗口 + 容器变换，会话页从这一行长出来，
         * 返回时收回这一行。不因为它「是新建的」就走另一条路 ——
         * 那样同一个会话页会有两种返回语义。
         *
         * @param anchor 触发的那一行。容器变换要拿它的窗口矩形当起点
         */
        fun onNewChat(anchor: View)

        /**
         * 打开设置。
         *
         * @param anchor 触发的那颗按钮。容器变换要用它的窗口矩形当起点 ——
         *               没有起点就只能是整窗淡入，看不出「这个按钮变成了那一页」
         */
        fun onOpenSettings(anchor: View)

        /**
         * 下面这八个都把触发的那一行交上去。
         *
         * 它们各自要开一个独立窗口，容器变换需要起点 —— 没有起点就只能是整窗淡入，
         * 看不出「这一行长成了那一页」。
         */
        fun onOpenAssistant(anchor: View)

        fun onOpenImageGen(anchor: View)

        fun onOpenFavorite(anchor: View)

        fun onOpenStats(anchor: View)

        fun onOpenHistory(anchor: View)

        fun onOpenMessageSearch(anchor: View)

        fun onOpenMediaCreation(anchor: View)

        fun onOpenTranslator(anchor: View)

        fun onEditNickname()

        fun onSelectFolder(folderId: String?)

        fun onCreateFolder()

        fun onRenameFolder(folderId: String)

        fun onDeleteFolder(folderId: String)

        /** 长按文件夹 Tab：开编辑菜单。[anchor] 是那个 Tab 在窗口里的矩形。 */
        fun onFolderLongClick(folderId: String, anchor: View)

        fun onSortClick(anchorView: View)

        fun onAssistantPickerClick(anchorView: View)

        fun onAssistantSettingClick()

        /** 退出多选模式。 */
        fun onExitSelection()

        /** 多选态下的批量删除。参数是选中的会话 id。 */
        fun onDeleteSelected(conversationIds: List<String>)
    }

    /**
     * 会话列表那一层的事件。
     *
     * 单独开一个接口而不是塞进 [Listener]：列表里的事件带着行与 View，
     * 与顶栏底栏那些「开某个页面」的导航事件不是一类。
     */
    interface ConversationListListener {
        /**
         * 点了一条会话。
         *
         * @param rowView 那一行本身，容器变换拿它当起点
         */
        fun onConversationClick(conversationId: String, rowView: View)

        fun onConversationLongClick(rowView: View, row: HomeRow)

        /** 多选态下点一条会话 —— 切换勾选，不导航。 */
        fun onConversationToggle(conversationId: String, checked: Boolean)

        fun onHeaderClick(row: HomeRow)

        fun onFolderHeaderLongClick(rowView: View, row: HomeRow)
    }

    private val header: LinearLayout

    /**
     * 包住 header 的裁剪窗口。收起时改的是这一层的高度，不是 header 自己的。
     *
     * 改 header 自己的高度会让子视图被 layout 到溢出位置：MaterialCard /
     * MaterialButton 的涟漪画在自己的 canvas 上，溢出的部分直接画到下面的列表上，
     * 触摸也会漏下去 —— 表现就是「按列表，涟漪从整个滚动区扩散出来」。
     * 容器裁剪同时管绘制和命中，两个毛病一起没有。
     */
    private val headerClip: FrameLayout

    /** Tab 条那一层：夹在可收起区与列表之间，不参与收起。 */
    private val tabBar: FrameLayout

    /** 会话列表的容器：每个 Tab 一个 [RecyclerView]，切 Tab 只换可见的那一个。 */
    private val listContainer: FrameLayout
    private val bottom: LinearLayout

    /**
     * 每个 Tab 一份列表（View）。键是文件夹 id，空串 [ALL_CHATS_KEY] 表示「聊天」全量视图。
     *
     * 为什么不是一份列表换数据：早先所有 Tab 共用同一个 [RecyclerView] 与适配器，
     * 切 Tab 只是整批换行。那样两个 Tab 其实是同一个 View —— 快速连点时数据还没落定，
     * 指示条已经走了、内容还是上一份，再点一下就被带去别的 Tab；而「聊天」那一份
     * 又恰好是共用的那块，所以它总像在显示所有对话。分开之后每个 Tab 有自己的行、
     * 自己的滚动位置，切过去就是它自己。
     *
     * View 是懒建的：没露过面的 Tab 只留数据（[tabRows]），不占一个 RecyclerView。
     */
    private val tabLists = LinkedHashMap<String, TabList>()

    /** 每个 Tab 该显示的行。与 [tabLists] 分开存，这样没建 View 的 Tab 也有数据。 */
    private val tabRows = LinkedHashMap<String, List<HomeRow>>()

    /**
     * 已经点过「查看更多」的 Tab。
     *
     * 按 Tab 分开记：展开一个文件夹不该把「聊天」全量视图也一起铺开。
     * 用普通集合而不是 Saveable：这是一次浏览里的临时状态，重进首页回到「先看最近几条」
     * 才是它想省的东西。
     */
    private val expandedTabs = HashSet<String>()

    /** 外部挂上来的滚动监听。新列表建出来时要补挂，否则切 Tab 后监听就断了。 */
    private val scrollListeners = ArrayList<RecyclerView.OnScrollListener>()

    /** 当前可见的那一份。还没推过数据时为 null。 */
    private var visibleTab: TabList? = null

    /** 正在跑的 fade through。切 Tab 时新的一条会顶掉旧的。 */
    private var tabFade: ValueAnimator? = null

    /** 正在退场 / 进场的那两份。被打断时靠它俩把状态摆回去。 */
    private var fadingOut: View? = null
    private var fadingIn: View? = null

    /** 多选态。新列表建出来时要按这个值初始化。 */
    private var selectionMode = false

    /** 当前打开的会话。新列表建出来时要按这个值初始化。 */
    private var currentConversationId: String? = null

    private var iconBinder: IconBinder? = null
    private var slotBinder: SlotBinder? = null
    private var listener: Listener? = null

    /** 运行期调色板，见 [NativeChatTheme.colorFor]。 */
    private var theme: NativeChatTheme? = null

    // 顶栏里那些需要在数据变化时改文字 / 重挂图标的 View
    private var userName: TextView? = null
    private var folderTabs: TabLayout? = null

    /** 上一轮推下来的文件夹 id / 名称，用来判断要不要重建 Tab。 */
    private var folderIdsSnapshot: List<String> = ArrayList()
    private var folderNamesSnapshot: List<String> = ArrayList()

    /** 程序化选中 Tab 时用来抑制回调，避免和桥接层各推一次。 */
    private var suppressTabCallback = false

    /**
     * 用户刚点过、但桥接层还没推回来的那个 Tab 的键。
     *
     * 点 Tab 到数据落定之间隔着一次 Compose 重组。手快的时候，上一轮的推送会在
     * 这中间到达，内容还是旧 Tab 的 —— 照单全收就会把指示条拽回去。这里记下用户
     * 点的那一个，在它被承认之前，别的推送先搁着。
     */
    private var pendingTabKey: String? = null

    /** [pendingTabKey] 记下来的时刻。超过 [PENDING_TAB_TIMEOUT_MS] 就不再拦。 */
    private var pendingTabAt = 0L

    private var updateCardSlot: View? = null
    private var backupCardSlot: View? = null

    /**
     * 已登记的图标位。
     *
     * 图标绑定器可能在视图建好之后才设进来，那时要把已建的图标位重挂一遍。
     * 早先的做法是整棵顶栏底栏重建 —— 那会把多选工具条一起换掉、计数指向旧实例，
     * 也会丢掉文件夹条的选中态。现在只记下「哪个容器要画哪个图标」，
     * 重挂时逐个刷新，不动结构。
     */
    private val iconSlots = ArrayList<IconSlot>()

    /**
     * 「换配色时要重跑一遍」的上色动作。
     *
     * 为什么要有这一层：`colorAttr()` 是把 attr 当场解析成 int 的，
     * 建视图那一刻解析出来的是什么就永远是什么。而构造 [NativeHome] 时
     * 运行期调色板还没推下来（`theme == null`），于是所有颜色都落到静态的
     * `Theme.L3Hub.NativeChat` —— 那是 Neko 的青绿色卡，底栏五颗按钮全绿。
     *
     * 与其给每一处补一个 `applyXxxColors()`（补漏一处就是一排绿按钮），
     * 不如让「上色」本身成为一个可重跑的动作：建的时候跑一次，拿到调色板再跑一次。
     */
    private val tintJobs = ArrayList<TintJob>()

    private var selectionBar: LinearLayout? = null
    private var selectionCount: TextView? = null

    /** 多选工具条上的「删除」，配色要随调色板重灌。 */
    private var selectionDelete: TextView? = null

    /** 顶部那张用户卡：整卡可点，开昵称/头像弹层。 */
    private var userCard: MaterialCardView? = null

    /** 用户头像位，整块交给 Compose。 */
    private var avatarSlot: FrameLayout? = null

    private var animationsEnabled = true
    private var transformDurationMillis = 300

    private var conversationClickListener: ConversationListListener? = null

    /** 顶部那一块展开时的自然高度。收起时按它做插值，展开后不再重新量。 */
    private var headerNaturalHeight = -1

    /** 0 = 完全展开，1 = 完全收起。 */
    private var headerCollapse = 0f

    /** 收起动画进行中的那一条。方向反转时要先停掉它。 */
    private var headerAnimator: ValueAnimator? = null

    /** 上一次滚动事件里手指的方向：向下滚（内容上移）为 +1，向上滚为 -1。 */
    private var lastScrollDirection = 0

    init {
        orientation = VERTICAL
        val pad = dp(8)
        setPadding(pad, pad, pad, pad)

        LayoutInflater.from(context).inflate(R.layout.l3_native_home, this, true)
        header = findViewById(R.id.l3_native_home_header)
        headerClip = findViewById(R.id.l3_native_home_header_clip)
        tabBar = findViewById(R.id.l3_native_home_tab_bar)
        listContainer = findViewById(R.id.l3_native_home_list_container)
        bottom = findViewById(R.id.l3_native_home_bottom)

        buildHeader()
        buildBottom()
        // 主题还没推下来的那一小段用静态主题兜底；setTheme 会立刻覆盖成运行期调色板。
        // 文件夹条那几处没有走 tintJobs（TabLayout 的配色有自己的 apply），
        // 所以这里补一次，免得调色板一直没推下来时 Tab 是没色的
        applySurfaceColor()
        applyFolderTabColors()
    }

    // region 对外 API

    fun setIconBinder(binder: IconBinder?) {
        iconBinder = binder
        // 已经建好的图标位要重挂一遍，否则绑定器设进来之前画的那批还是空的
        rebuildIcons()
    }

    fun setSlotBinder(binder: SlotBinder?) {
        slotBinder = binder
        rebuildSlots()
    }

    fun setListener(value: Listener?) {
        listener = value
    }

    fun setConversationListListener(value: ConversationListListener?) {
        conversationClickListener = value
    }

    /**
     * 运行期调色板。侧边栏是用静态的 `Theme.L3Hub.NativeChat` inflate 的，
     * 那套是 Neko 的青绿色卡（`#2C6A63` 那一族）；不接这一份，侧边栏的强调色
     * 就跟界面其余部分对不上 —— 最显眼的是底栏那五颗按钮，全是绿的。
     */
    fun setTheme(value: NativeChatTheme?) {
        // 桥接层每帧都会推一次配色；实例没换就别让每个 Tab 重绑一遍
        if (theme === value) return
        theme = value

        for (tab in tabLists.values) {
            tab.adapter.setTheme(value)
            tab.adapter.notifyDataSetChanged()
        }
        applyFolderTabColors()
        applyHeaderTextColors()
        applySurfaceColor()
        applyUserCardColors()
        // 上面那几条只覆盖了「后来补了 apply 方法」的地方。剩下那些
        // ——底栏五颗按钮、快捷入口那几行、排序按钮、多选工具条——
        // 是在建视图时就把 colorAttr() 解析成 int 写死的，之后再也不看主题。
        // 它们登记在 tintJobs 里，这里统一重跑一遍。
        applyTintJobs()
    }

    /** 系统关掉动画时直接切换列表，也停止尚未播完的过渡。 */
    fun setAnimationsEnabled(enabled: Boolean) {
        if (animationsEnabled == enabled) return
        animationsEnabled = enabled
        if (!enabled) {
            // 半途关掉动效：正在跑的那条 fade through 得立刻收干净，
            // 否则它会停在半透明上，看起来像侧栏没加载完
            cancelTabFade()
            for (tab in tabLists.values) {
                tab.list.animate().cancel()
                settle(tab.list)
            }
        }
    }

    /** 容器变换时长。调用方从 Compose 的动画档位读出来传进来。 */
    fun setTransformDuration(millis: Int) {
        transformDurationMillis = max(1, millis)
    }

    /** 给菜单用：当前动画开关与时长。 */
    internal fun isAnimationsEnabled(): Boolean = animationsEnabled

    internal fun transformDuration(): Int = transformDurationMillis

    /**
     * 进出多选模式。
     *
     * 顶栏在多选时换成一条工具条（选中数 + 删除 + 取消），
     * 正常那几块整组让位 —— 否则侧栏上半截全是入口，选中的行被挤到看不见。
     */
    fun setSelectionMode(enabled: Boolean) {
        selectionMode = enabled
        for (tab in tabLists.values) tab.adapter.setSelectionMode(enabled)
        selectionBar?.visibility = if (enabled) View.VISIBLE else View.GONE
        setNormalHeaderVisible(!enabled)
        if (enabled) updateSelectionCount(0)
        // 进出多选都把顶部恢复成展开：多选期间不收起，
        // 退出时若还停在收起态，工具条换回来会看不见
        resetHeaderCollapse()
    }

    /** 多选工具条上的计数。 */
    fun updateSelectionCount(count: Int) {
        selectionCount?.text = context.getString(R.string.chat_page_selected_count, count)
    }

    fun setCurrentConversationId(id: String?) {
        currentConversationId = id
        for (tab in tabLists.values) tab.adapter.setCurrentConversationId(id)
    }

    /** 顶部用户名。问候语那一行已随布局一并移除。 */
    fun setUser(name: String) {
        userName?.text = name
    }

    /**
     * 更新提醒卡是否显示。
     *
     * 卡片本体是 Compose，这里只负责给它一个位置 —— 显示时挂进去，隐藏时摘掉。
     */
    fun setUpdateCardVisible(visible: Boolean) {
        updateCardSlot?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    /**
     * 同步渲染一份快照：文件夹 Tab、选中态、以及每个 Tab 各自的会话列表。
     *
     * [rowsByKey] 是「Tab 键 → 这一份的行」。键为 [ALL_CHATS_KEY] 的是
     * 「聊天」全量视图，其余是文件夹 id。一次把每一份都推下来，切 Tab 就完全是本地动作 ——
     * 指示条和内容在同一个帧里换，不用等 Compose 绕一圈回来。
     *
     * 手快连点时，Compose 那边可能还在推上一轮的状态（用户已经点走了）。
     * 那种推送要是照单全收，指示条会被拽回旧 Tab、列表也跟着跳一下 —— 看着就像
     * 「点了别的 Tab 却跑到第一个 Tab 去了」。所以先认一下是不是过期的：
     * 用户点过但还没被承认的那一份 [pendingTabKey] 还活着，就说明手上这份是旧的。
     */
    fun setHistory(
        ids: List<String>,
        names: List<String>,
        selectedId: String?,
        rowsByKey: Map<String, List<HomeRow>>,
    ) {
        val key = selectedId ?: ALL_CHATS_KEY
        val stale = isStalePush(ids, key)
        // 过期的那一份不抢选中态：指示条留在用户刚点的那个 Tab 上
        val selectKey = if (stale) pendingTabKey else key
        updateFolderTabs(ids, names, selectKey)

        // 每一份都记下来。即便这一份是过期的也不影响：填的是各 Tab 自己的内容，
        // 不碰「哪一份可见」，用户眼前那一帧不会因此换掉
        for ((entryKey, rows) in rowsByKey) {
            storeRows(entryKey, rows)
        }
        pruneTabs(ids)

        // 已经建过 View 的 Tab 就地刷新，包括看不见的那几个 ——
        // 切回去时它们要已经是新的，不然会先看到上一轮的内容再跳一下
        for (tab in tabLists.values) tab.submit()

        if (stale) {
            // 这一份是过期的：可见列表留在用户点的那个 Tab 上。
            // 唯一要兜的是它刚好被 pruneTabs 摘掉（文件夹已删）—— 那时退回全量视图
            if (visibleTab == null) showTabImmediately(selectKey ?: key)
            return
        }
        pendingTabKey = null
        showTab(key, rowsByKey[key])
    }

    /** 滚动到指定行。用于恢复上次的位置。 */
    fun scrollToPosition(index: Int, offset: Int) {
        val list = currentList() ?: return
        (list.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(index, offset)
    }

    /**
     * 换排序之后把列表滚回顶部，而且要等新行真的到齐之后再滚。
     *
     * 换排序是「写设置 → 仓库重查 → 新行推回来」三段异步。当场滚是没用的：
     * 那一刻列表里还是旧顺序的那批行，等新行到齐时 `submitList` 会把滚动位置
     * 按 item id 迁到新位置上去 —— 于是又停在半路上。所以每个 Tab 记一个待办，
     * 由它自己的适配器数据变化（[TabList.settlePendingScroll]）兑现。
     *
     * 待办带时限（[PENDING_SCROLL_TIMEOUT_MS]）：排序结果跟原来完全一样时
     * 适配器不会报变化，待办就一直挂着，下一次无关的刷新会把列表莫名拉回顶部。
     */
    fun requestScrollToTop() {
        val now = SystemClock.uptimeMillis()
        for (tab in tabLists.values) {
            tab.pendingScrollAt = now
            tab.scrollToTop()
        }
    }

    /** 当前滚到第几行、偏移多少。 */
    fun firstVisibleIndex(): Int {
        val list = currentList() ?: return 0
        return (list.layoutManager as? LinearLayoutManager)?.findFirstVisibleItemPosition() ?: 0
    }

    fun firstVisibleOffset(): Int {
        val list = currentList() ?: return 0
        val first = list.getChildAt(0) ?: return 0
        val manager = list.layoutManager as? LinearLayoutManager ?: return 0
        return if (manager.findViewByPosition(firstVisibleIndex()) === first) first.top else 0
    }

    /** 当前可见的列表。还没推过数据时为 null。 */
    fun recyclerView(): RecyclerView? = currentList()

    /**
     * 挂一个滚动监听。
     *
     * 会记下来并在每个新建的列表上补挂 —— 每个 Tab 一个列表，
     * 只挂当前那个的话，切过去的新 Tab 就不报了。
     */
    fun addOnScrollListener(l: RecyclerView.OnScrollListener) {
        scrollListeners.add(l)
        for (tab in tabLists.values) tab.list.addOnScrollListener(l)
    }

    // endregion

    // region 上色

    /**
     * 把登记过的上色动作全部重跑一遍。
     *
     * 已经不在视图树上的登记先摘掉：顶栏与底栏会整块重建
     * （[buildHeader] / [buildBottom] 都是先 `removeAllViews()`），
     * 旧的那批 lambda 抓着已经摘下来的 View，重跑只是白做功。
     *
     * 判存活用「锚点的最近祖先是不是 this」—— 但**建视图期间不算**：
     * [buildEntry] 里登记时那一行还没 addView 进来，那一刻判必然为 false，
     * 于是第一次 setTheme 就会把它当死引用扔掉，那几行永远停在静态主题的颜色上。
     * 所以 TintJob 分两段：登记时无条件先跑一次，之后才看存活。
     */
    private fun applyTintJobs() {
        for (i in tintJobs.indices.reversed()) {
            val job = tintJobs[i]
            if (!job.isAlive()) {
                tintJobs.removeAt(i)
                continue
            }
            job.run()
        }
    }

    /** 带存活判断的上色动作：锚在一个 View 上，那个 View 离开视图树后就不用再跑了。 */
    private inner class TintJob(val anchor: View, private val body: () -> Unit) {

        /**
         * 锚点还在这一层视图树里吗。
         *
         * 「还没挂上来」与「已经摘下去」在 [isSlotAlive] 眼里是同一件事
         * （祖先链里找不到 this），所以这里补一条：锚点自己还没 attach 到任何窗口时，
         * 说明它正处在「刚建好、马上要 addView」的中间态，算活着。
         */
        fun isAlive(): Boolean {
            if (!anchor.isAttachedToWindow) return true
            return isSlotAlive(anchor)
        }

        fun run() {
            body()
        }
    }

    /**
     * 摘掉锚在 [root] 这棵子树里的上色登记。
     *
     * 整块重建之前调一次：`removeAllViews()` 之后那些 View 已经离开树，
     * 靠 [TintJob.isAlive] 也能慢慢筛掉，但要等到下一次 `setTheme` ——
     * 中间这段时间它们还占着内存、也可能被误跑一遍。这里当场清干净。
     */
    private fun dropTintJobsUnder(root: View) {
        for (i in tintJobs.indices.reversed()) {
            val anchor = tintJobs[i].anchor
            if (anchor === root || isDescendantOf(anchor, root)) {
                tintJobs.removeAt(i)
            }
        }
    }

    /**
     * 登记一个锚在 [anchor] 上的上色动作，并立刻执行一次。
     *
     * 立刻执行这一下是必要的：调用方建完这个 View 就返回了，不指望下一次
     * `setTheme` 才把颜色刷上 —— 那一帧会是空白的。
     */
    private fun tint(anchor: View, body: () -> Unit) {
        tintJobs.add(TintJob(anchor, body))
        body()
    }

    /**
     * 文件夹条的配色，按运行期调色板重灌。
     *
     * TabLayout 的 `tabTextColor` / `tabIndicatorColor` 来自静态主题的
     * `Widget.Material3.TabLayout`：选中 primary、未选中 onSurfaceVariant、指示线 primary
     * （见 material-components-android 的 `tabs/res/color/m3_tabs_text_color.xml`
     * 与 `tokens.xml`）。那套 attr 解析出来是 baseline 紫灰，所以这里整份覆盖。
     */
    private fun applyFolderTabColors() {
        val tabs = folderTabs ?: return
        val primary = colorAttr(AppCompatR.attr.colorPrimary)
        val onSurfaceVariant = colorAttr(MaterialR.attr.colorOnSurfaceVariant)
        tabs.setTabTextColors(onSurfaceVariant, primary)
        tabs.setSelectedTabIndicatorColor(primary)
        tabs.setTabRippleColor(
            ColorStateList.valueOf((onSurfaceVariant and 0x00FFFFFF) or 0x1F000000),
        )
    }

    /**
     * 侧栏自己的底板色。
     *
     * 原版抽屉底板是 `surfaceContainerLow`（`ModalDrawerSheet` 的
     * `drawerContainerColor`）。这里给它刷上同一份，否则竖屏整页形态会直接露出
     * 聊天页的底色，侧栏和页面糊成一片。
     */
    private fun applySurfaceColor() {
        setBackgroundColor(colorAttr(MaterialR.attr.colorSurfaceContainerLow))
    }

    /**
     * 顶栏里那些纯文字控件的颜色。
     *
     * 布局里的 `?attr/colorOnSurface` 走静态主题，跟运行期调色板对不上；
     * 这里在每次推配色时补一遍。多选工具条的三颗字同理。
     */
    private fun applyHeaderTextColors() {
        userName?.setTextColor(colorAttr(MaterialR.attr.colorOnSurface))
        selectionCount?.setTextColor(colorAttr(MaterialR.attr.colorOnSurface))
        selectionDelete?.setTextColor(colorAttr(AppCompatR.attr.colorError))
        selectionBar?.background = roundedBarBackground(
            colorAttr(MaterialR.attr.colorSurfaceContainerHigh),
            12,
        )
        applyUserCardColors()
    }

    /**
     * 顶部用户卡的配色。
     *
     * 用 M3 的 Filled Card：底色 `surfaceContainerHighest`、无描边、无阴影。
     * 布局里的 `?attr` 走静态主题，所以这里按运行期调色板重灌一遍。
     */
    private fun applyUserCardColors() {
        val card = userCard ?: return
        card.setCardBackgroundColor(colorAttr(MaterialR.attr.colorSurfaceContainerHighest))
        card.strokeWidth = 0
        card.rippleColor = stateLayer(colorAttr(MaterialR.attr.colorOnSurface))
    }

    /** 一块圆角纯色底。多选工具条与排序按钮共用。 */
    private fun roundedBarBackground(color: Int, radiusDp: Int): Drawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
        }

    // endregion

    // region 切 Tab

    /**
     * 切到某个 Tab 的那一份。
     *
     * 每个 Tab 有自己的 [RecyclerView] 与适配器，所以这里不是「换数据」而是
     * 「换可见的那一份」：指示条落在哪个 Tab，下面的列表就是那个 Tab 自己的 View。
     *
     * 换的过程走 fade through：旧的先退干净（淡出），再让新的进场
     * （淡入 + 从 0.92 放大回原尺寸）。不是 crossfade —— 那两层会同时半透明地叠着，
     * 看起来像同一层在换颜色；fade through 中间有一小段两层都不可见，观感才是「换了一层」。
     */
    private fun showTab(key: String, rows: List<HomeRow>?) {
        storeRows(key, rows)
        val target = obtainTab(key)
        target.submit()
        switchTo(target)
        revealOnce(target)
    }

    /**
     * 这个 Tab 第一次带着内容露面时淡入一次。
     *
     * 只覆盖一种情形：用户已经在看着这个 Tab 了（切过来时它还是空的），数据随后才落定。
     * 切 Tab 本身的进出场由 [switchTo] 的 fade through 负责，不经过这里 ——
     * 两条路都动 alpha 会互相按掉。
     */
    private fun revealOnce(tab: TabList) {
        if (tab.shown || tab.rows().isEmpty()) return
        tab.shown = true
        if (!animationsEnabled) return
        // 正在为这个列表播 fade through 时别插手：进场那一段还没轮到它显形
        if (fadingIn === tab.list) return
        tab.list.animate().cancel()
        tab.list.alpha = 0f
        // 时长取 fade through 进场那一段，跟切 Tab 的节奏是同一套，不另写一个数
        tab.list.animate()
            .alpha(1f)
            .setDuration(HomeTabFadeThrough.inDuration(transformDurationMillis).toLong())
            .start()
    }

    /**
     * 立刻把可见列表换成某个 Tab 的那一份，不等桥接层推数据。
     *
     * 点 Tab 的那一刻，TabLayout 的指示条是同步画过去的；列表要是等 Compose 那一圈
     * 重组回来才换，中间就有几帧「指示条在新 Tab、内容还是旧 Tab」。这一份列表只要
     * 以前建过就还留着自己的行，切过去直接是对的；第一次进才是空的，随后填上。
     */
    private fun showTabImmediately(key: String) {
        val target = obtainTab(key)
        target.submit()
        switchTo(target)
        // 直接换过去就是「已经露过面」：之后的数据刷新不该再补一次淡入
        if (target.rows().isNotEmpty()) target.shown = true
    }

    /**
     * 把可见列表换成 [target] 那一份。
     *
     * 三种情况直接换，不播过渡：
     * - 还没有可见列表（第一次进侧栏）；
     * - 用户关了动效；
     * - 目标 Tab 还没有行 —— 淡进来一个空列表只是白闪一下，
     *   等数据落定再走 [revealOnce] 更干净。
     */
    private fun switchTo(target: TabList) {
        if (visibleTab === target) return
        val outgoing = visibleTab
        // 退场从它「现在」的 alpha / 缩放起步：连点时上一轮可能正播到一半，
        // 强行拉回 1 / 原尺寸会跳一下。这两个值要在 cancelTabFade 之前取 —— 它会把状态摆平。
        val outStartAlpha = outgoing?.list?.alpha ?: 1f
        val outStartScale = outgoing?.list?.scaleX ?: 1f
        visibleTab = target
        // 上一次没播完的先收干净：否则两个动画会同时改 alpha，落点谁都说不准
        cancelTabFade()

        target.list.animate().cancel()
        outgoing?.list?.animate()?.cancel()
        target.list.visibility = View.VISIBLE

        if (outgoing == null || !animationsEnabled || target.rows().isEmpty()) {
            if (outgoing != null) {
                settle(outgoing.list)
                outgoing.list.visibility = View.GONE
            }
            settle(target.list)
            return
        }
        // cancelTabFade 会把「不是新可见列表」的那几份都藏起来，包括即将退场的这一份。
        // 要退场就得先让它上屏，否则它是在 GONE 状态下淡出的 —— 画面上什么都没有。
        outgoing.list.visibility = View.VISIBLE
        // 把刚才取到的起点写回去：cancelTabFade 已把它摆成 alpha 1 / 原尺寸，
        // 不写回去的话第一帧会从「满」跳到「半」，看得出一次闪。
        outgoing.list.alpha = outStartAlpha
        outgoing.list.scaleX = outStartScale
        outgoing.list.scaleY = outStartScale
        // 这一份已经由 fade through 负责显形了。不标上，之后每次数据刷新都会
        // 再走一遍 revealOnce，从 0 淡一次 —— 看着就是侧栏隔一会儿闪一下。
        target.shown = true
        playFadeThrough(outgoing.list, outStartAlpha, outStartScale, target.list)
    }

    /**
     * 播一次 fade through。
     *
     * 用一条线性 [ValueAnimator] 驱动两个 View：曲线分段在
     * [HomeTabFadeThrough] 里给，这里再叠一次缓动就把两段的形状二次塑形了。
     * 缩放走 `setScaleX/Y`，只影响绘制，不触发重新布局 —— 切 Tab 时列表不该量一遍。
     *
     * 退场只淡不缩：整列会话从中间缩一圈会空出边框，看着像列表变小了而不是换了一层。
     *
     * @param outStartAlpha 退场那一份的起始透明度。正常是 1；连点打断时为它当时的值
     * @param outStartScale 退场那一份的起始缩放。同上
     */
    private fun playFadeThrough(
        outgoing: View,
        outStartAlpha: Float,
        outStartScale: Float,
        incoming: View,
    ) {
        fadingOut = outgoing
        fadingIn = incoming

        // 新的那份压在上面：fade through 是「新的盖着旧的浮出来」。
        // 用 translationZ 而不是 bringToFront —— 后者会改子 View 顺序、触发一次
        // 容器重新布局，正好卡在动画起始那一帧上。
        outgoing.translationZ = 0f
        incoming.translationZ = 1f
        incoming.alpha = 0f
        incoming.scaleX = HomeTabFadeThrough.IN_START_SCALE
        incoming.scaleY = HomeTabFadeThrough.IN_START_SCALE

        val fade = ValueAnimator.ofFloat(0f, 1f)
        fade.duration = transformDurationMillis.toLong()
        fade.interpolator = LinearInterpolator()
        fade.addUpdateListener { animation ->
            if (tabFade !== animation) return@addUpdateListener
            val progress = animation.animatedValue as Float
            outgoing.alpha = HomeTabFadeThrough.outAlphaFrom(outStartAlpha, progress)
            val outScale = HomeTabFadeThrough.outScaleToNatural(outStartScale, progress)
            outgoing.scaleX = outScale
            outgoing.scaleY = outScale
            val inScale = HomeTabFadeThrough.inScale(progress)
            incoming.alpha = HomeTabFadeThrough.inAlpha(progress)
            incoming.scaleX = inScale
            incoming.scaleY = inScale
        }
        fade.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    // 被下一次切换顶掉了：新过渡已经接管这两个 View，别在这里改它们
                    if (tabFade !== animation) return
                    tabFade = null
                    fadingOut = null
                    fadingIn = null
                    settle(outgoing)
                    outgoing.visibility = View.GONE
                    settle(incoming)
                }
            },
        )
        tabFade = fade
        fade.start()
    }

    /**
     * 停掉正在跑的 fade through，把两个 View 摆回稳态。
     *
     * 被打断时落点不能停在半透明：那一份要么是新的可见列表（该是 alpha 1、原尺寸），
     * 要么已经切走（该收起来）。
     */
    private fun cancelTabFade() {
        val running = tabFade
        val out = fadingOut
        val incoming = fadingIn
        tabFade = null
        fadingOut = null
        fadingIn = null
        // 先清 tabFade 再 cancel：listener 里的 onAnimationEnd 会因此认成「已被顶掉」
        running?.cancel()
        val visible = visibleTab?.list
        if (out != null) {
            settle(out)
            if (out !== visible) out.visibility = View.GONE
        }
        if (incoming != null) {
            settle(incoming)
            if (incoming !== visible) incoming.visibility = View.GONE
        }
    }

    /** 取某个 Tab 的列表，没有就现建一个。 */
    private fun obtainTab(key: String): TabList {
        tabLists[key]?.let { return it }
        val created = TabList(key)
        tabLists[key] = created
        listContainer.addView(
            created.list,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        return created
    }

    /** 文件夹删掉之后，它那份列表也要摘掉，否则一直挂在容器里占着内存。 */
    private fun pruneTabs(ids: List<String>) {
        if (tabLists.isEmpty() && tabRows.isEmpty()) return
        val keep = HashSet<String>()
        keep.add(ALL_CHATS_KEY)
        keep.addAll(ids)

        val iterator = tabLists.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (keep.contains(entry.key)) continue
            val tab = entry.value
            // 正在淡进 / 淡出的那一份被删了：先把过渡收干净，否则动画还在改一个
            // 已经离开容器的 View
            if (tab.list === fadingOut || tab.list === fadingIn) cancelTabFade()
            tab.list.animate().cancel()
            listContainer.removeView(tab.list)
            if (visibleTab === tab) visibleTab = null
            iterator.remove()
        }
        tabRows.keys.retainAll(keep)
    }

    /** 某个 Tab 该显示的行。没推过时是空列表。 */
    private fun rowsOf(key: String): List<HomeRow> =
        // 共用同一个空列表实例：[TabList.submit] 靠引用比认「没变」，
        // 每次 new 一个空表会让这一比永远不成立
        tabRows[key] ?: EMPTY_ROWS

    /**
     * 记下某个 Tab 该显示的行。
     *
     * 直接存引用，不复制：桥接层的 `rowsByKey` 是 `remember` 出来的，
     * 数据没变时推下来的是同一批实例 —— 存引用才能靠 `===` 认出「没变」，
     * 省掉每个 Tab 的 DiffUtil。这些列表在本类里只读，不会被就地改动。
     */
    private fun storeRows(key: String, rows: List<HomeRow>?) {
        if (rows == null || tabRows[key] === rows) return
        tabRows[key] = rows
    }

    /**
     * 这份推送是不是已经被用户的下一次点击超车了。
     *
     * 用户点过 [pendingTabKey]，而这一份还是别的 Tab —— 那就是旧的。
     * 两种例外都算正常：pending 的那个文件夹已经没了（被删掉，回退是对的），
     * 或者这一份已经等太久（多半是那一下没被接住，再拦就成了「点了没反应」）。
     */
    private fun isStalePush(ids: List<String>, incomingKey: String): Boolean {
        val pending = pendingTabKey ?: return false
        if (pending == incomingKey) return false
        if (SystemClock.uptimeMillis() - pendingTabAt > PENDING_TAB_TIMEOUT_MS) {
            pendingTabKey = null
            return false
        }
        return ALL_CHATS_KEY == pending || ids.contains(pending)
    }

    /**
     * 同步文件夹 Tab 条。
     *
     * @param selectKey 要选中的 Tab 键，null 或找不到时退回第一个
     */
    private fun updateFolderTabs(ids: List<String>, names: List<String>, selectKey: String?) {
        val tabs = folderTabs ?: return
        suppressTabCallback = true
        try {
            if (tabs.tabCount == 0 || ids != folderIdsSnapshot || names != folderNamesSnapshot) {
                rebuildFolderTabs(tabs, ids, names)
                folderIdsSnapshot = ArrayList(ids)
                folderNamesSnapshot = ArrayList(names)
            }

            var target = tabs.getTabAt(0)
            if (selectKey != null) {
                for (i in 1 until tabs.tabCount) {
                    val tab = tabs.getTabAt(i)
                    if (tab != null && selectKey == tab.tag) {
                        target = tab
                        break
                    }
                }
            }
            if (target != null && !target.isSelected) target.select()
        } finally {
            suppressTabCallback = false
        }
    }

    private fun rebuildFolderTabs(tabs: TabLayout, ids: List<String>, names: List<String>) {
        tabs.removeAllTabs()
        tabs.addTab(tabs.newTab().setText(R.string.chat_page_folder_default), false)
        for (i in ids.indices) {
            val tab = tabs.newTab().setTag(ids[i]).setText(names[i])
            tabs.addTab(tab, false)
            bindFolderTabLongPress(tab, ids[i])
        }
    }

    /**
     * 给一个文件夹 Tab 挂长按。
     *
     * 「聊天」那个 Tab 没有 folderId，不挂 —— 它不是真实文件夹，没有可编辑的东西。
     *
     * 为什么挂到 `tab.view` 上：TabLayout 只提供点击（选中）语义，
     * 没有长按回调；`Tab.view` 是它内部那个 TabView，就是用户真正按住的那块。
     * 挂在那里，长按的触摸范围与点击完全一致。
     *
     * 长按要 return true 吃掉事件，否则松手时还会补一个点击、把 Tab 切走。
     */
    private fun bindFolderTabLongPress(tab: TabLayout.Tab, folderId: String) {
        tab.view.setOnLongClickListener { view ->
            val target = listener ?: return@setOnLongClickListener false
            // 菜单的容器变换要从这个 Tab 长出来，所以给的是它在窗口里的矩形
            target.onFolderLongClick(folderId, view)
            true
        }
    }

    // endregion

    // region 滚动收起顶部内容

    /**
     * 滚动时收起 / 展开顶部内容。
     *
     * 方向按「内容怎么动」算，与手指相反：手指往下拖，内容往上走，
     * 这时把顶部收起来，把空间让给列表；往回滑（内容往下走）再展开。
     *
     * 只管 [header]：Tab 条在 [tabBar] 那一层，列表在下面，
     * 两者都不参与收起。顶栏（聊天页那条工具条）根本不在这个 View 里，
     * 所以它天然不受影响。
     *
     * 只在跨过阈值时切一次，不在每个像素上调高度：那会让列表每帧重新量一次，
     * 滚动会抖。
     */
    private val headerCollapseListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            if (dy == 0) return
            val direction = if (dy > 0) 1 else -1
            lastScrollDirection = direction
            // 内容往上走 = 用户往下翻，收起；反之展开
            if (direction > 0 && headerCollapse < 1f) {
                setHeaderCollapsed(true)
            } else if (direction < 0 && headerCollapse > 0f) {
                setHeaderCollapsed(false)
            }
        }
    }

    /**
     * 收起 / 展开顶部内容。
     *
     * 多选态不收：那时顶部换成工具条，收起会把「已选 N 项」一起藏掉。
     * 关掉动效时直接落到终态。
     */
    internal fun setHeaderCollapsed(collapsed: Boolean) {
        val target = if (collapsed) 1f else 0f
        if (headerCollapse == target) return
        if (selectionMode) return

        headerAnimator?.cancel()
        headerAnimator = null
        if (headerNaturalHeight <= 0) headerNaturalHeight = headerClip.height
        if (headerNaturalHeight <= 0) {
            // 还没量过：直接按可见性切，别去插值一个未知高度
            headerClip.visibility = if (collapsed) View.GONE else View.VISIBLE
            headerCollapse = target
            return
        }
        if (!animationsEnabled) {
            applyHeaderCollapse(target)
            return
        }
        val animator = ValueAnimator.ofFloat(headerCollapse, target)
        animator.duration = transformDurationMillis.toLong()
        animator.interpolator = DecelerateInterpolator()
        animator.addUpdateListener { a -> applyHeaderCollapse(a.animatedValue as Float) }
        headerAnimator = animator
        animator.start()
    }

    /** 把收起比例落到裁剪窗口上：高度插值 + 透明度跟着走。 */
    private fun applyHeaderCollapse(fraction: Float) {
        headerCollapse = fraction
        val lp = headerClip.layoutParams
        if (lp != null) {
            if (fraction <= 0f) {
                // 展开到底：还原成自适应高度。留着插值算出来的固定值，
                // 之后更新卡 / 备份卡出现时就会被那个旧高度裁掉。
                //
                // 这里**不清** headerNaturalHeight：清掉之后下一次收起会去读
                // headerClip.height，而此刻它刚被设成 wrap_content、还没重新布局，
                // 读回来是 0 —— 于是「收起」直接跳成 GONE，动画没了。
                // 缓存失效只发生在 buildHeader 重建子视图时。
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            } else {
                lp.height = max(0, (headerNaturalHeight * (1f - fraction)).roundToInt())
            }
            headerClip.layoutParams = lp
        }
        headerClip.alpha = 1f - fraction
        // 收到 0 时彻底不占位，也不参与命中测试
        headerClip.visibility = if (fraction >= 1f) View.GONE else View.VISIBLE
    }

    /** 多选态结束时把顶部恢复成展开：那时工具条已经换回来了。 */
    internal fun resetHeaderCollapse() {
        if (headerCollapse == 0f) return
        headerAnimator?.cancel()
        headerAnimator = null
        // 不在这里清 headerNaturalHeight：同 applyHeaderCollapse 的理由 ——
        // 复位之后 View 还没重新布局，下一次收起读 height 会读到 0
        headerCollapse = 0f
        val lp = headerClip.layoutParams
        if (lp != null) {
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            headerClip.layoutParams = lp
        }
        headerClip.alpha = 1f
        headerClip.visibility = View.VISIBLE
    }

    // endregion

    /**
     * 一个 Tab 自己的列表：RecyclerView + 适配器 + 滚动位置。
     *
     * 三样都归它自己，切走再切回来还是原来的滚动位置 —— 早先共用一份列表时，
     * 换 Tab 会顺手 `scrollToPosition(0, 0)`，于是来回切一次位置就没了。
     */
    private inner class TabList(val key: String) {

        val list = RecyclerView(context)
        val adapter = NativeHomeAdapter()

        /** 已经提交给适配器的行。用来判断「其实没变」。 */
        private var rows: List<HomeRow> = ArrayList()

        /** 上一次取自 [tabRows] 的那个实例。按引用比就能跳过没变的刷新。 */
        private var source: List<HomeRow>? = null

        /** 这个 Tab 露过面没有。淡入只在第一次播。 */
        var shown = false

        /**
         * 欠着的那次「滚回顶部」，记的是请求时刻（[SystemClock.uptimeMillis]）。
         * 0 表示没有待办。见 [requestScrollToTop]。
         */
        var pendingScrollAt = 0L

        init {
            list.id = View.generateViewId()
            list.layoutManager = LinearLayoutManager(context)
            list.clipToPadding = false
            // 会话历史区显示滚动条：列表可能很长，得让人知道自己在哪一段。
            // 只要纵向那一条，横向没有滚动内容；滚动条画在 padding 内侧，不压文字
            list.isVerticalScrollBarEnabled = true
            list.scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
            list.visibility = View.GONE
            adapter.attachContext(context)
            adapter.setTheme(theme)
            adapter.setSelectionMode(selectionMode)
            adapter.setCurrentConversationId(currentConversationId)
            adapter.setListener(AdapterBridge())
            list.adapter = adapter
            for (l in scrollListeners) list.addOnScrollListener(l)
            // 滚动收起顶部内容：每个列表都挂，切 Tab 之后照样生效
            list.addOnScrollListener(headerCollapseListener)
            // 换排序的待办要等新行真的填进来才兑现：submitList 的 DiffUtil 是异步的，
            // 提交那一刻列表里还是旧顺序的那批行，滚下去也没用。
            // 只覆盖两参的 onItemRangeChanged：三参版在基类里就是转发给它，
            // 两个都覆盖会重复触发一次
            adapter.registerAdapterDataObserver(
                object : RecyclerView.AdapterDataObserver() {
                    override fun onChanged() = settlePendingScroll()

                    override fun onItemRangeChanged(positionStart: Int, itemCount: Int) =
                        settlePendingScroll()

                    override fun onItemRangeInserted(positionStart: Int, itemCount: Int) =
                        settlePendingScroll()

                    override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) =
                        settlePendingScroll()

                    override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) =
                        settlePendingScroll()
                },
            )
        }

        /** 滚到第一条。`scrollToPositionWithOffset` 让第一行贴着列表顶，不留半行。 */
        fun scrollToTop() {
            (list.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(0, 0)
        }

        /**
         * 兑现换排序欠下的那次滚动。
         *
         * 带时限：新顺序恰好跟旧的一样时适配器不会报变化，待办就一直挂着 ——
         * 下一次无关的刷新会把它兑现，用户会看到列表莫名回到顶部。
         *
         * 走 `post` 而不是当场滚：这个回调是在 `dispatchUpdatesTo`
         * 里发的，那时 RecyclerView 正处在自己的一次更新中，立刻改滚动位置
         * 会跟它排下来的布局打架。挪到下一帧，布局已经按新顺序排好，滚得准。
         */
        private fun settlePendingScroll() {
            if (pendingScrollAt == 0L) return
            val fresh = SystemClock.uptimeMillis() - pendingScrollAt <= PENDING_SCROLL_TIMEOUT_MS
            pendingScrollAt = 0
            if (fresh) list.post { scrollToTop() }
        }

        /**
         * 把 [tabRows] 里属于这个 Tab 的那一份推给适配器。
         *
         * 切 Tab 与刷数据都走这里：View 只认自己那一份，数据在别处存着 ——
         * 于是「没露过面的 Tab 不用建 View」和「切过去立刻有内容」可以同时成立。
         *
         * 内容一模一样就直接跳过：每次推快照都会把所有 Tab 走一遍，
         * 没变的那些再算一次 DiffUtil 只是白费。
         *
         * 首次填充走 `replaceList`：那时还没有任何 ViewHolder，
         * DiffUtil 算出的增删只会让新列表白播一遍插入动画。
         */
        fun submit() {
            val source = rowsOf(key)
            // 裁剪：默认只给最近几条会话 + 最近几个段，点「查看更多」才铺全量。
            // 按引用比放在裁剪之前：桥接层没变时这里连裁剪都不用算
            if (this.source === source) return
            this.source = source
            val next = HomeListWindow.apply(source, expandedTabs.contains(key))
            if (rows == next) return
            val firstFill = rows.isEmpty()
            rows = ArrayList(next)
            if (firstFill) {
                adapter.replaceList(next)
            } else {
                adapter.submitList(next)
            }
        }

        /**
         * 不管缓存，按当前展开状态重推一次。
         *
         * 点「查看更多」时用：[source] 那一份数据没变，直接 [submit]
         * 会被引用比挡回去，可显示的内容其实该变了。
         */
        fun forceSubmit() {
            source = null
            submit()
        }

        fun rows(): List<HomeRow> = rows
    }

    /** 当前可见的列表。还没推过数据时为 null。 */
    private fun currentList(): RecyclerView? = visibleTab?.list

    // region 顶栏

    private fun buildHeader() {
        header.removeAllViews()
        // 子视图换了一批，缓存的高度不再代表这一块 —— 下次收起时重量一次
        headerNaturalHeight = -1
        // 整块重建：下面每一行都会重新登记，旧的那批抓着刚被摘掉的 View
        dropTintJobsUnder(header)

        // 多选工具条：进入多选后才出现，顶栏其余部分让位。
        // 原版是一条 surfaceContainerHigh 的圆角条（SelectionBar，RoundedCornerShape(12.dp)），
        // 这里同样铺底 —— 纯透明的工具条压在侧栏上分不出边界。
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        selectionBar = bar
        // 背景与三颗字的颜色由 applyHeaderTextColors() 负责 —— 它本来就在 setTheme 里跑，
        // 这里不再登记，免得同一次换配色刷两遍

        val count = TextView(context)
        count.setTextAppearance(MaterialR.style.TextAppearance_Material3_TitleMedium)
        selectionCount = count
        bar.addView(count, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val delete = TextView(context)
        delete.text = context.getString(R.string.chat_page_delete)
        delete.setTextAppearance(MaterialR.style.TextAppearance_Material3_LabelLarge)
        delete.setPadding(dp(12), dp(6), dp(12), dp(6))
        selectionDelete = delete
        delete.setOnClickListener {
            val target = listener ?: return@setOnClickListener
            // 多选态下文件夹条是藏起来的（见 setNormalHeaderVisible），切不了 Tab，
            // 所以勾选只可能在当前可见那一份里 —— 读它最准。
            val ids = ArrayList<String>()
            val tab = visibleTab
            if (tab == null) {
                target.onDeleteSelected(ids)
                return@setOnClickListener
            }
            for (row in tab.rows()) {
                if (row.kind == HomeRow.Kind.CONVERSATION && row.checked) {
                    ids.add(row.conversationId)
                }
            }
            target.onDeleteSelected(ids)
        }
        bar.addView(delete)

        val cancel = TextView(context)
        cancel.text = context.getString(R.string.chat_page_cancel)
        cancel.setTextAppearance(MaterialR.style.TextAppearance_Material3_LabelLarge)
        cancel.setPadding(dp(12), dp(6), dp(12), dp(6))
        // 「取消」这一颗 applyHeaderTextColors() 里没有，只能自己登记
        tint(bar) { cancel.setTextColor(colorAttr(MaterialR.attr.colorOnSurfaceVariant)) }
        cancel.setOnClickListener { listener?.onExitSelection() }
        bar.addView(cancel)

        val barLp = matchWrap()
        barLp.topMargin = dp(4)
        barLp.bottomMargin = dp(4)
        header.addView(bar, barLp)

        // 更新提醒：整块交给 Compose，这里只留一个空壳
        val updateSlot = FrameLayout(context)
        updateSlot.id = R.id.l3_native_home_update_slot
        updateSlot.visibility = View.GONE
        updateCardSlot = updateSlot
        header.addView(updateSlot, matchWrap())

        // 备份提醒：同上
        val backupSlot = FrameLayout(context)
        backupSlot.id = R.id.l3_native_home_backup_slot
        backupCardSlot = backupSlot
        header.addView(backupSlot, matchWrap())

        // 用户区：整块是一张 Filled Card，点一下开昵称/头像的底部弹层
        val user = LayoutInflater.from(context).inflate(R.layout.l3_native_home_user, header, false)
        header.addView(user, matchWrap())
        val card = user as MaterialCardView
        userCard = card
        userName = user.findViewById(R.id.l3_native_user_name)
        avatarSlot = user.findViewById(R.id.l3_native_user_avatar)
        avatarSlot?.tag = SLOT_USER_AVATAR
        card.setOnClickListener { listener?.onEditNickname() }
        applyUserCardColors()
        applyHeaderTextColors()

        // 三条快捷入口
        header.addView(
            buildEntry(
                ICON_HISTORY,
                context.getString(R.string.chat_page_history),
                ICON_SEARCH,
                context.getString(R.string.chat_page_search_chats),
                { v -> listener?.onOpenHistory(v) },
                { v -> listener?.onOpenMessageSearch(v) },
            ),
            entryLp(),
        )
        header.addView(
            buildEntry(
                ICON_MEDIA,
                context.getString(R.string.media_creation_title),
                null,
                null,
                { v -> listener?.onOpenMediaCreation(v) },
                null,
            ),
            entryLp(),
        )
        header.addView(
            buildEntry(
                ICON_TRANSLATE,
                context.getString(R.string.chat_page_menu_ai_translator),
                null,
                null,
                { v -> listener?.onOpenTranslator(v) },
                null,
            ),
            entryLp(),
        )
        // 新会话：紧接在「AI 翻译」下方，用 Tonal 形态 —— 它是这几行里唯一「开新东西」
        // 的动作，其余都是去某个已有页面，底色该和它们区分开。
        //
        // 导航与会话行完全一致：压一页会话到首页之上，返回落回首页。
        // 不交 anchor：容器变换要跨 Activity，而这里和会话行走的是同一条栈 ——
        // 为了动画把同一个页面拆成两种返回语义，不值得。
        header.addView(
            buildEntry(
                ICON_NEW_CHAT,
                context.getString(R.string.chat_page_new_chat),
                null,
                null,
                { v -> listener?.onNewChat(v) },
                null,
                true,
            ),
            entryLp(),
        )

        // 文件夹条 + 排序。挂到 tab_bar 而不是 header：header 会随滚动收起，
        // 而 Tab 要留在列表正上方不动
        val folderBar = LayoutInflater.from(context)
            .inflate(R.layout.l3_native_home_folder_bar, tabBar, false)
        val folderLp = matchWrap()
        folderLp.topMargin = dp(4)
        tabBar.addView(folderBar, folderLp)
        val tabs = folderBar.findViewById<TabLayout>(R.id.l3_native_folder_tabs)
        folderTabs = tabs
        tabs.addOnTabSelectedListener(
            object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab) {
                    // 程序化选中时不上报：那是桥接层同步下来的结果，再报回去会绕一圈
                    if (suppressTabCallback) return
                    val target = listener ?: return
                    val key = tab.tag as String?
                    val normalized = key ?: ALL_CHATS_KEY
                    // 先把可见列表换成这一份，再上报。指示条是 TabLayout 自己立刻画的，
                    // 列表要是等 Compose 重组完才换，中间那几帧就是「指示条在 B、内容还是 A」——
                    // 手快连点时那几帧正好落在两次点击之间，看起来就像点了个假的 Tab。
                    showTabImmediately(normalized)
                    // 记下用户要的是哪个 Tab：在桥接层推回来之前，晚到的旧推送一律不认
                    pendingTabKey = normalized
                    pendingTabAt = SystemClock.uptimeMillis()
                    target.onSelectFolder(key)
                }

                override fun onTabUnselected(tab: TabLayout.Tab) = Unit

                override fun onTabReselected(tab: TabLayout.Tab) {
                    // 再次点同一个 Tab 不做任何事。
                    //
                    // 早先这里是「跳回聊天全量视图」，于是连点两下就会莫名其妙跑到全部对话去，
                    // 看着就像「点文件夹却显示了所有会话」。M3 的 Tab 语义里 reselect 只是
                    // 一次无副作用的重复确认，不切内容 —— 想回全量视图点第一个 Tab 就是了。
                }
            },
        )

        val sortButton = folderBar.findViewById<MaterialButton>(R.id.l3_native_sort_button)
        sortButton.setOnClickListener { v ->
            // 起点交上去：菜单的容器变换要从这颗按钮长出来，没有矩形就只能整窗淡入
            listener?.onSortClick(v)
        }
        // Tab 的配色有自己的 applyFolderTabColors()，setTheme 里已经直调，这里不重复登记。
        // 排序按钮是 M3 的 Standard 形态（透明容器、无描边、只剩状态层），
        // 只剩涟漪与图标两处颜色要灌 —— 布局里写 ?attr 只会拿到静态主题的 baseline 色。
        // 底色与描边由样式写死成透明 / 0dp，图标不是 Drawable（Compose 画），
        // 所以 setBackgroundTintList / setIconTint 在这里都是多余的
        tint(folderBar) {
            bindIconNow(
                folderBar.findViewById(R.id.l3_native_sort_icon),
                ICON_SORT,
                colorAttr(MaterialR.attr.colorOnSurfaceVariant),
            )
            sortButton.rippleColor = stateLayer(colorAttr(MaterialR.attr.colorOnSurfaceVariant))
        }

        // 顶栏里的两个 Compose 插槽
        rebuildSlots()
    }

    /**
     * 一条快捷入口，[tonal] 决定它是 Tonal 还是 Text 形态。
     *
     * 两种形态在 M3 Expressive 里几何完全同源：都继承
     * `Widget.Material3.Button` + Expressive 基类，行高、圆角状态列表、按压形变
     * 一模一样。`Widget.Material3Expressive.Button.TonalButton` 相对 TextButton
     * 只多一条 `materialThemeOverlay`，而那一条换的正是
     * `colorContainer` / `colorOnContainer` 这组颜色。
     *
     * 所以这里不复制布局、也不换 `style`：颜色本来就必须由运行期调色板显式灌入
     * （XML 里的 `?attr` 解析的是静态主题的 Neko 青绿，跟当前配色对不上），
     * 按 Tonal 的色规范灌一遍，效果与套用 Tonal 样式逐像素一致。
     * Tonal 用 `secondaryContainer` / `onSecondaryContainer`，
     * Text 用 `surfaceContainer` / `onSurface`。
     */
    private fun buildEntry(
        iconKey: String,
        text: String,
        trailingIconKey: String?,
        trailingDescription: String?,
        onClick: (View) -> Unit,
        onTrailingClick: ((View) -> Unit)?,
        tonal: Boolean = false,
    ): View {
        val row = LayoutInflater.from(context).inflate(R.layout.l3_native_home_entry, header, false)
        val button = row.findViewById<MaterialButton>(R.id.l3_native_entry_button)
        val label = row.findViewById<TextView>(R.id.l3_native_entry_text)
        label.text = text
        tint(row) {
            val container = colorAttr(
                if (tonal) {
                    MaterialR.attr.colorSecondaryContainer
                } else {
                    MaterialR.attr.colorSurfaceContainer
                },
            )
            val content = colorAttr(
                if (tonal) {
                    MaterialR.attr.colorOnSecondaryContainer
                } else {
                    MaterialR.attr.colorOnSurface
                },
            )
            button.backgroundTintList = ColorStateList.valueOf(container)
            button.rippleColor = stateLayer(content)
            label.setTextColor(content)
            bindIconNow(row.findViewById(R.id.l3_native_entry_icon), iconKey, content)
        }
        button.setOnClickListener { v -> onClick(v) }

        val trailing = row.findViewById<FrameLayout>(R.id.l3_native_entry_trailing)
        val trailingButton = row.findViewById<MaterialButton>(R.id.l3_native_entry_trailing_button)
        if (trailingIconKey != null) {
            trailing.visibility = View.VISIBLE
            if (trailingDescription != null) {
                trailingButton.contentDescription = trailingDescription
            }
            // Filled：容器是主色、图标与状态层落在 onPrimary 上。
            // 搜索是这一行里的第二个动作，给它主色才分得清「点整行进历史」
            // 和「点这里去搜索」
            tint(trailing) {
                trailingButton.backgroundTintList =
                    ColorStateList.valueOf(colorAttr(AppCompatR.attr.colorPrimary))
                trailingButton.rippleColor =
                    stateLayer(colorAttr(MaterialR.attr.colorOnPrimary))
                // 图标挂在里面那个 18dp 的位里，不是铺满按钮 ——
                // 后者会把图标撑到 40dp 可见容器那么大，比其余各行的图标粗一圈
                bindIconNow(
                    row.findViewById(R.id.l3_native_entry_trailing_icon),
                    trailingIconKey,
                    colorAttr(MaterialR.attr.colorOnPrimary),
                )
            }
            if (onTrailingClick != null) {
                trailingButton.setOnClickListener { v -> onTrailingClick(v) }
            }
        } else {
            trailing.visibility = View.GONE
        }
        return row
    }

    // endregion

    // region 底栏

    private fun buildBottom() {
        bottom.removeAllViews()
        dropTintJobsUnder(bottom)

        // 助手选择器：整块交给 Compose
        val pickerSlot = FrameLayout(context)
        pickerSlot.id = R.id.l3_native_home_assistant_slot
        pickerSlot.tag = SLOT_ASSISTANT_PICKER
        bottom.addView(pickerSlot, matchWrap())

        // 一排圆按钮：四颗靠左，spacer 撑开，设置那颗在最右
        val actions = LayoutInflater.from(context)
            .inflate(R.layout.l3_native_home_bottom_actions, bottom, false)
        bottom.addView(actions, matchWrap())

        bindActionButton(
            actions.findViewById(R.id.l3_native_action_assistant),
            R.id.l3_native_action_assistant_icon,
            ICON_ACTION_ASSISTANT,
            R.string.assistant_page_title,
        ) { v -> listener?.onOpenAssistant(v) }

        // 「菜单」那颗：点开是图生入口（原版是 Sparkles 星芒，不是汉堡菜单）
        bindActionButton(
            actions.findViewById(R.id.l3_native_action_menu),
            R.id.l3_native_action_menu_icon,
            ICON_ACTION_MENU,
            R.string.menu,
        ) { v -> listener?.onOpenImageGen(v) }

        bindActionButton(
            actions.findViewById(R.id.l3_native_action_favorite),
            R.id.l3_native_action_favorite_icon,
            ICON_ACTION_FAVORITE,
            R.string.favorite_page_title,
        ) { v -> listener?.onOpenFavorite(v) }

        bindActionButton(
            actions.findViewById(R.id.l3_native_action_stats),
            R.id.l3_native_action_stats_icon,
            ICON_ACTION_STATS,
            R.string.chat_page_stats,
        ) { v -> listener?.onOpenStats(v) }

        bindActionButton(
            actions.findViewById(R.id.l3_native_action_settings),
            R.id.l3_native_action_settings_icon,
            ICON_ACTION_SETTINGS,
            R.string.settings,
        ) { v -> listener?.onOpenSettings(v) }

        rebuildSlots()
    }

    /**
     * 底栏的一颗圆图标按钮。
     *
     * 用 [MaterialCardView] 而不是 `MaterialButton`：这五颗的图标是
     * HugeIcons（原版 `ChatDrawer` 的 `DrawerAction` 用的那一套），
     * 而 HugeIcons 的 pathData 是编译后的 `ImageVector.Builder` 字节码调用序列，
     * View 侧取不到；`MaterialButton` 的 `app:icon` 是 Drawable 槽位，
     * 塞不进子 View。所以留一个 [FrameLayout] 图标位，走
     * [bindIconNow] 交给 Compose 画。
     *
     * 配色沿用这一排原来的 Filled 配色（`primary` 底 + `onPrimary` 图标），只换图标来源：
     * 形状、尺寸、状态层都跟改造前一致，这次动的是「画什么」，不是「画成什么样」。
     * 底色、描边、涟漪、图标色全部从运行期调色板灌进来 —— 布局里的 `?attr`
     * 解析的是静态 `Theme.L3Hub.NativeChat`，那是 Neko 青绿，跟界面对不上。
     *
     * 这些动作都登记在 [tint] 上：构造这颗按钮时运行期调色板还没推下来，
     * 当场解析拿到的是静态主题的颜色，之后 `setTheme` 也不会再碰它。
     */
    private fun bindActionButton(
        card: MaterialCardView?,
        @IdRes iconViewId: Int,
        iconKey: String,
        descriptionRes: Int,
        onClick: (View) -> Unit,
    ) {
        if (card == null) return
        card.contentDescription = context.getString(descriptionRes)
        val iconSlot = card.findViewById<ViewGroup>(iconViewId)
        // 颜色与图标都要能随调色板重跑：构造这颗按钮时运行期调色板还没推下来，
        // 当场解析会拿到静态主题的青绿（Neko 色卡），之后 setTheme 也不会再碰它
        tint(card) {
            card.setCardBackgroundColor(colorAttr(AppCompatR.attr.colorPrimary))
            card.strokeWidth = 0
            card.rippleColor = stateLayer(colorAttr(MaterialR.attr.colorOnPrimary))
            bindIconNow(iconSlot, iconKey, colorAttr(MaterialR.attr.colorOnPrimary))
        }
        card.setOnClickListener { v -> onClick(v) }
    }

    // endregion

    // region 图标与插槽

    /**
     * 挂上窗口后再补一次图标。
     *
     * 绑定器通常在建视图时设进来，那一刻容器还没挂窗口，ComposeView 也就还没
     * 开始合成。晚一拍的补挂能兜住这类时序；重复调用是安全的 ——
     * [rebuildIcons] 每次都先清空容器再挂。
     */
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        rebuildIcons()
    }

    /**
     * 侧栏被摘下时把正在跑的 fade through 收掉。
     *
     * [ValueAnimator] 自己会跟着窗口走，但这里两个 View 的 alpha / scale
     * 是靠它逐帧改的 —— 半路被摘掉的话它们会停在半透明上，下次挂回来看着像没加载完。
     */
    override fun onDetachedFromWindow() {
        cancelTabFade()
        super.onDetachedFromWindow()
    }

    /**
     * 把一个图标位交给 Compose，并登记下来。
     *
     * 登记是为了 [setIconBinder] 之后能重挂：绑定器通常在视图建好之后
     * 才设进来，那时这些容器还是空的。
     */
    private fun bindIconNow(container: ViewGroup?, iconKey: String, tint: Int) {
        if (container == null) return
        // 同一个容器可能被反复 bind（比如列表滚动），先摘掉旧登记
        for (i in iconSlots.indices.reversed()) {
            if (iconSlots[i].container === container) iconSlots.removeAt(i)
        }
        iconSlots.add(IconSlot(container, iconKey, tint))
        NativeComposeHost.disposeChildren(container)
        iconBinder?.bindIcon(container, iconKey, tint)
    }

    /**
     * 已登记的图标位全部重挂一遍。绑定器换过之后要调。
     *
     * 只刷新图标内容，不重建结构 —— 重建会把多选工具条、文件夹选中态
     * 和 Compose 插槽一起换掉。
     */
    private fun rebuildIcons() {
        val binder = iconBinder ?: return
        // 先摘掉已经不在视图树上的登记：文件夹条重建过、行被回收过都会留下死引用
        for (i in iconSlots.indices.reversed()) {
            val slot = iconSlots[i]
            if (!isSlotAlive(slot.container)) {
                iconSlots.removeAt(i)
                continue
            }
            NativeComposeHost.disposeChildren(slot.container)
            binder.bindIcon(slot.container, slot.iconKey, slot.tint)
        }
    }

    /**
     * 这个图标位是否还挂在侧边栏自己的视图树上。
     *
     * 不能拿 [View.isAttachedToWindow] 判断。绑定器是 `AndroidView`
     * 的 factory 里设进来的，那一刻整棵侧边栏还没挂上窗口，所有容器都返回 false ——
     * 一重建就把登记全删了，顶栏、底栏、排序这些一次性的图标位再也补不回来。
     *
     * 真正要判断的是「死引用」：容器已经不在本 View 下面（文件夹条重建、
     * 列表行回收）。顺着 parent 往上找到自己就算活着。
     */
    private fun isSlotAlive(container: View): Boolean {
        var parent: ViewParent? = container.parent
        while (parent != null) {
            if (parent === this) return true
            if (parent !is View) return false
            parent = parent.parent
        }
        return false
    }

    /**
     * 把标记了 slot 的容器交给 Compose。
     *
     * 每次都先清空容器：这个方法会在 [setSlotBinder] 与
     * [rebuildIcons] 里各调一次，不清就会挂两份 ComposeView 上去，
     * 叠在一起还会抢触摸。
     */
    private fun rebuildSlots() {
        val binder = slotBinder ?: return
        avatarSlot?.let { slot ->
            NativeComposeHost.disposeChildren(slot)
            binder.bindSlot(slot, SLOT_USER_AVATAR)
            // 头像本体是 Compose 的 UIAvatar，它的 Surface 自带 onClick、会吃掉触摸 ——
            // 不铺一层转发，点头像那一片就点不开卡片了（整卡可点的语义会在这里断掉）。
            shieldAvatar()
        }
        (updateCardSlot as? ViewGroup)?.let { slot ->
            NativeComposeHost.disposeChildren(slot)
            binder.bindSlot(slot, SLOT_UPDATE_CARD)
        }
        (backupCardSlot as? ViewGroup)?.let { slot ->
            NativeComposeHost.disposeChildren(slot)
            binder.bindSlot(slot, SLOT_BACKUP_CARD)
        }
        (bottom.findViewById<View>(R.id.l3_native_home_assistant_slot) as? ViewGroup)?.let { picker ->
            NativeComposeHost.disposeChildren(picker)
            binder.bindSlot(picker, SLOT_ASSISTANT_PICKER)
        }
    }

    /**
     * 在头像上盖一层透明的点击转发。
     *
     * `UIAvatar` 是 Compose 的 Surface + onClick，触摸会被它自己吃掉；
     * 而侧栏这张卡是「整卡可点」—— 头像那一片要是漏了，用户点上去会以为卡坏了。
     * 所以盖一层：透明、可点、把点击交给卡片本体。换头像在弹层里做，不在这里。
     *
     * 每次 [rebuildSlots] 之后都要补一次：它会清空容器，连带把这一层也清掉。
     */
    private fun shieldAvatar() {
        val slot = avatarSlot ?: return
        val shield = View(context)
        shield.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        shield.isClickable = true
        shield.isFocusable = false
        shield.setOnClickListener { userCard?.performClick() }
        slot.addView(shield)
    }

    // endregion

    // region 小工具

    private fun matchWrap(): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    )

    /**
     * 快捷入口那一行的外边距。
     *
     * 三行必须完全等距，否则「聊天历史」那行看着比下面两行缩进一点。
     * 横向 8dp 在这里统一给 —— XML 里的 `layout_marginHorizontal` 会被这个
     * LayoutParams 覆盖掉，写在那里是不生效的（entry 布局里的卡片因此写 0dp）。
     * 纵向 4dp 是行距。
     */
    private fun entryLp(): LinearLayout.LayoutParams {
        val lp = matchWrap()
        val horizontal = dp(8)
        lp.marginStart = horizontal
        lp.marginEnd = horizontal
        lp.topMargin = dp(4)
        return lp
    }

    /** M3 的状态层：把颜色压到 12% 透明度当涟漪，跟 Compose 那边的 stateLayer 对齐。 */
    private fun stateLayer(color: Int): ColorStateList =
        ColorStateList.valueOf((color and 0x00FFFFFF) or 0x1F000000)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun colorAttr(attr: Int): Int {
        val value = TypedValue()
        var fallback = Color.GRAY
        if (context.theme.resolveAttribute(attr, value, true)) {
            fallback = if (value.resourceId != 0) {
                ContextCompat.getColor(context, value.resourceId)
            } else {
                value.data
            }
        }
        // 优先取运行期调色板：静态主题那套是 baseline 紫灰，和界面其余部分对不上
        return theme?.colorFor(attr, fallback) ?: fallback
    }

    /**
     * 顶栏里除工具条之外的那几块一起显隐。
     *
     * Tab 条也要一起藏：多选态下切 Tab 会换掉整份可见列表，
     * 而勾选只记在当前那一份里 —— 换 Tab 等于把勾选丢了。
     * 它已经从 header 移到 tabBar 那一层，所以这里要单独处理。
     */
    private fun setNormalHeaderVisible(visible: Boolean) {
        for (i in 0 until header.childCount) {
            val child = header.getChildAt(i)
            if (child === selectionBar) continue
            child.visibility = if (visible) View.VISIBLE else View.GONE
        }
        tabBar.visibility = if (visible) View.VISIBLE else View.GONE
    }

    // endregion

    /** 适配器上的交互转给 [Listener]。 */
    private inner class AdapterBridge : NativeHomeAdapter.Listener {

        override fun onConversationClick(conversationId: String, rowView: View) {
            // 会话点击由桥接层导航，这里没有对应项 —— 交给 listener 的 onOpenHistory 不对，
            // 所以走单独一条路径：桥接层把「进会话」接在 adapter 之外
            conversationClickListener?.onConversationClick(conversationId, rowView)
        }

        override fun onConversationLongClick(rowView: View, row: HomeRow) {
            conversationClickListener?.onConversationLongClick(rowView, row)
        }

        override fun onConversationToggle(conversationId: String, checked: Boolean) {
            conversationClickListener?.onConversationToggle(conversationId, checked)
        }

        override fun onHeaderClick(row: HomeRow) {
            conversationClickListener?.onHeaderClick(row)
        }

        /**
         * 「查看更多」：就地展开当前 Tab，不绕到桥接层。
         *
         * 完整行一直在 [tabRows] 里，展开只是把裁剪关掉重推一次 ——
         * 不需要向 Kotlin 再要一遍数据，也不会因此触发一次仓库查询。
         */
        override fun onExpandAll() {
            val tab = visibleTab ?: return
            if (!expandedTabs.add(tab.key)) return
            // 展开后要整段重推：source 那一份没变，直接 submit 会被引用比挡回去
            tab.forceSubmit()
        }

        override fun onFolderHeaderLongClick(rowView: View, row: HomeRow) {
            conversationClickListener?.onFolderHeaderLongClick(rowView, row)
        }

        override fun bindIcon(container: ViewGroup, iconKey: String, tint: Int) {
            iconBinder?.bindIcon(container, iconKey, tint)
        }
    }

    /** 一个图标位的登记项。 */
    private class IconSlot(val container: ViewGroup, val iconKey: String, val tint: Int)

    companion object {
        const val SLOT_UPDATE_CARD = "update_card"
        const val SLOT_BACKUP_CARD = "backup_card"
        const val SLOT_USER_AVATAR = "user_avatar"
        const val SLOT_ASSISTANT_PICKER = "assistant_picker"

        /** 「聊天」全量视图的键。null 的文件夹 id 在桥接层就折成这个空串。 */
        const val ALL_CHATS_KEY = HomeRowComposer.ALL_CHATS_KEY

        /**
         * 等待桥接层承认的上限。
         *
         * 为什么要有这个：万一某次 `onSelectFolder` 没被接住（比如文件夹刚被删），
         * pending 会一直挂着，之后所有推送都被当成过期而丢掉 —— 那就成了「点了没反应」。
         * 一秒足够走完一次重组，超时之后照旧认新推送。
         */
        private const val PENDING_TAB_TIMEOUT_MS = 1000L

        /**
         * 换排序之后那次「滚回顶部」的有效期。
         *
         * 待办由适配器的数据变化兑现（见 [requestScrollToTop]）。新顺序恰好
         * 跟旧的一样时适配器不会报变化，待办就一直挂着 —— 下一次无关的刷新会把它兑现，
         * 用户会看到列表莫名回到顶部。一秒够走完一次重查与重排。
         */
        private const val PENDING_SCROLL_TIMEOUT_MS = 1000L

        /** 共用的空行表：让 [TabList.submit] 的引用比在空表上也成立。 */
        private val EMPTY_ROWS: List<HomeRow> = ArrayList()

        /** 快捷入口的图标 key。 */
        private const val ICON_HISTORY = "history"
        private const val ICON_SEARCH = "search"
        private const val ICON_MEDIA = "media"
        private const val ICON_TRANSLATE = "translate"

        /** 新会话那一行：原版抽屉底栏那颗「新聊天」也是 PencilEdit01，别换成加号。 */
        private const val ICON_NEW_CHAT = "new_chat"
        private const val ICON_SORT = "sort"

        /**
         * 底栏五颗圆按钮的图标 key。
         *
         * 与原版 `ChatDrawer` 底栏一一对应：LookTop / Sparkles / InLove /
         * ChartColumn / Settings03。别拿形状相近的顶替 —— 「菜单」那颗在原版是星芒
         * （点开是图生入口），不是汉堡菜单；「收藏」是 InLove，不是 Material 那款实心心形。
         */
        private const val ICON_ACTION_ASSISTANT = "assistant"
        private const val ICON_ACTION_MENU = "menu"
        private const val ICON_ACTION_FAVORITE = "favorite"
        private const val ICON_ACTION_STATS = "stats"
        private const val ICON_ACTION_SETTINGS = "settings"

        /** 把一份列表摆回稳态：不透明、原尺寸、不额外抬高。 */
        private fun settle(list: View) {
            list.alpha = 1f
            list.scaleX = 1f
            list.scaleY = 1f
            list.translationZ = 0f
        }

        /** [view] 是不是 [ancestor] 的后代（含自身）。 */
        private fun isDescendantOf(view: View, ancestor: View): Boolean {
            var parent: ViewParent? = view.parent
            while (parent != null) {
                if (parent === ancestor) return true
                if (parent !is View) return false
                parent = parent.parent
            }
            return false
        }

        /** 把字符串转 UUID 的口子，给桥接层用。 */
        @JvmStatic
        fun toUuid(raw: String?): UUID? {
            if (raw == null) return null
            return try {
                UUID.fromString(raw)
            } catch (e: IllegalArgumentException) {
                null
            }
        }
    }
}

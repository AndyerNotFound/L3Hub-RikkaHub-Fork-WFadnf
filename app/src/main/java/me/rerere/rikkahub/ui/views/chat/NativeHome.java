package me.rerere.rikkahub.ui.views.chat;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.tabs.TabLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import me.rerere.rikkahub.R;

/**
 * 侧边栏的 View 外壳：顶部固定区 + 会话列表 + 底部固定区。
 *
 * <p>布局对齐原版 RikkaHub 的 {@code ChatDrawer} —— 会话历史以外的部分保持原版形态：
 * <ul>
 *   <li>顶部：更新提醒、备份提醒、用户信息（头像/昵称/问候语）、三条快捷入口、文件夹条</li>
 *   <li>底部：助手选择器、五颗圆形按钮（助手/菜单/收藏/统计/设置）</li>
 * </ul>
 *
 * <p>哪些东西不在这个类里画：
 * <ul>
 *   <li><b>图标</b> —— HugeIcons 的 pathData 是编译后的 {@code ImageVector.Builder}
 *       字节码调用序列，Java 侧取不到，只能靠 {@link IconBinder} 交给 Compose；</li>
 *   <li><b>更新卡 / 备份卡 / 头像 / 问候语 / 助手选择器</b> —— 这些要读 koin 与
 *       CompositionLocal，整块用 ComposeView 嵌，由桥接层填。</li>
 * </ul>
 *
 * <p>数据全部由桥接层推进来，这个类不持有任何业务状态，也不自己改数据。
 *
 * <p>会话列表是<b>每个文件夹 Tab 一份</b>：各自的 {@link RecyclerView}、各自的适配器、
 * 各自的滚动位置。早先所有 Tab 共用同一个列表，切 Tab 只是整批换行 —— 于是两个 Tab
 * 其实是同一个 View，手快连点时数据还没落定、指示条已经走了，再点一下就被带去了别的
 * Tab；而「聊天」那一份又正好是共用的那块，所以它总像在显示所有对话。
 */
public final class NativeHome extends LinearLayout {

    /** 图标交给 Compose 画。 */
    public interface IconBinder {
        /**
         * @param container 目标容器
         * @param iconKey   图标标识，由实现方解释
         * @param tint      着色
         */
        void bindIcon(@NonNull ViewGroup container, @NonNull String iconKey, int tint);
    }

    /** 顶栏与底栏里那些「整块交给 Compose」的插槽。 */
    public interface SlotBinder {
        /**
         * @param container 目标容器
         * @param slot      插槽标识，见 {@link #SLOT_UPDATE} 等常量
         */
        void bindSlot(@NonNull ViewGroup container, @NonNull String slot);
    }

    /** 侧栏上的交互，全部转给桥接层。 */
    public interface Listener {
        /**
         * 开一个新会话。
         *
         * <p>与会话行走同一条路：开独立窗口 + 容器变换，会话页从这一行长出来，
         * 返回时收回这一行。不因为它「是新建的」就走另一条路 ——
         * 那样同一个会话页会有两种返回语义。
         *
         * @param anchor 触发的那一行。容器变换要拿它的窗口矩形当起点
         */
        void onNewChat(@NonNull View anchor);
        /**
         * 打开设置。
         *
         * @param anchor 触发的那颗按钮。容器变换要用它的窗口矩形当起点 ——
         *               没有起点就只能是整窗淡入，看不出「这个按钮变成了那一页」
         */
        void onOpenSettings(@NonNull View anchor);
        /**
         * 下面这七个都把触发的那一行交上去。
         *
         * <p>它们各自要开一个独立窗口，容器变换需要起点 —— 没有起点就只能是整窗淡入，
         * 看不出「这一行长成了那一页」。
         */
        void onOpenAssistant(@NonNull View anchor);
        void onOpenImageGen(@NonNull View anchor);
        void onOpenFavorite(@NonNull View anchor);
        void onOpenStats(@NonNull View anchor);
        void onOpenHistory(@NonNull View anchor);
        void onOpenMessageSearch(@NonNull View anchor);
        void onOpenMediaCreation(@NonNull View anchor);
        void onOpenTranslator(@NonNull View anchor);
        void onEditNickname();
        void onSelectFolder(@Nullable String folderId);
        void onCreateFolder();
        void onRenameFolder(@NonNull String folderId);
        void onDeleteFolder(@NonNull String folderId);
        /** 长按文件夹 Tab：开编辑菜单。{@code anchor} 是那个 Tab 在窗口里的矩形。 */
        void onFolderLongClick(@NonNull String folderId, @NonNull View anchor);
        void onSortClick(@NonNull View anchorView);
        void onAssistantPickerClick(@NonNull View anchorView);
        void onAssistantSettingClick();
        /** 退出多选模式。 */
        void onExitSelection();
        /** 多选态下的批量删除。参数是选中的会话 id。 */
        void onDeleteSelected(@NonNull List<String> conversationIds);
    }

    public static final String SLOT_UPDATE_CARD = "update_card";
    public static final String SLOT_BACKUP_CARD = "backup_card";
    public static final String SLOT_USER_AVATAR = "user_avatar";
    public static final String SLOT_ASSISTANT_PICKER = "assistant_picker";

    /** 快捷入口的图标 key。 */
    private static final String ICON_HISTORY = "history";
    private static final String ICON_SEARCH = "search";
    private static final String ICON_MEDIA = "media";
    private static final String ICON_TRANSLATE = "translate";
    /** 新会话那一行：原版抽屉底栏那颗「新聊天」也是 PencilEdit01，别换成加号。 */
    private static final String ICON_NEW_CHAT = "new_chat";
    private static final String ICON_SORT = "sort";
    private static final String ICON_FOLDER = "folder";

    /**
     * 底栏五颗圆按钮的图标 key。
     *
     * <p>与原版 {@code ChatDrawer} 底栏一一对应：LookTop / Sparkles / InLove /
     * ChartColumn / Settings03。别拿形状相近的顶替 —— 「菜单」那颗在原版是星芒
     * （点开是图生入口），不是汉堡菜单；「收藏」是 InLove，不是 Material 那款实心心形。
     */
    private static final String ICON_ACTION_ASSISTANT = "assistant";
    private static final String ICON_ACTION_MENU = "menu";
    private static final String ICON_ACTION_FAVORITE = "favorite";
    private static final String ICON_ACTION_STATS = "stats";
    private static final String ICON_ACTION_SETTINGS = "settings";

    private final LinearLayout header;
    /**
     * 包住 header 的裁剪窗口。收起时改的是这一层的高度，不是 header 自己的。
     *
     * <p>改 header 自己的高度会让子视图被 layout 到溢出位置：MaterialCard /
     * MaterialButton 的涟漪画在自己的 canvas 上，溢出的部分直接画到下面的列表上，
     * 触摸也会漏下去 —— 表现就是「按列表，涟漪从整个滚动区扩散出来」。
     * 容器裁剪同时管绘制和命中，两个毛病一起没有。
     */
    private final FrameLayout headerClip;
    /** Tab 条那一层：夹在可收起区与列表之间，不参与收起。 */
    private final FrameLayout tabBar;
    /** 会话列表的容器：每个 Tab 一个 {@link RecyclerView}，切 Tab 只换可见的那一个。 */
    private final FrameLayout listContainer;
    private final LinearLayout bottom;

    /**
     * 每个 Tab 一份列表（View）。键是文件夹 id，空串 {@link #ALL_CHATS_KEY} 表示「聊天」全量视图。
     *
     * <p>为什么不是一份列表换数据：早先所有 Tab 共用同一个 {@link RecyclerView} 与适配器，
     * 切 Tab 只是整批换行。那样两个 Tab 其实是同一个 View —— 快速连点时数据还没落定，
     * 指示条已经走了、内容还是上一份，再点一下就被带去别的 Tab；而「聊天」那一份
     * 又恰好是共用的那块，所以它总像在显示所有对话。分开之后每个 Tab 有自己的行、
     * 自己的滚动位置，切过去就是它自己。
     *
     * <p>View 是懒建的：没露过面的 Tab 只留数据（{@link #tabRows}），不占一个 RecyclerView。
     */
    private final Map<String, TabList> tabLists = new LinkedHashMap<>();
    /** 每个 Tab 该显示的行。与 {@link #tabLists} 分开存，这样没建 View 的 Tab 也有数据。 */
    private final Map<String, List<HomeRow>> tabRows = new LinkedHashMap<>();

    /**
     * 已经点过「查看更多」的 Tab。
     *
     * <p>按 Tab 分开记：展开一个文件夹不该把「聊天」全量视图也一起铺开。
     * 用普通集合而不是 Saveable：这是一次浏览里的临时状态，重进首页回到「先看最近几条」
     * 才是它想省的东西。
     */
    private final java.util.Set<String> expandedTabs = new java.util.HashSet<>();
    /** 外部挂上来的滚动监听。新列表建出来时要补挂，否则切 Tab 后监听就断了。 */
    private final List<RecyclerView.OnScrollListener> scrollListeners = new ArrayList<>();
    /** 当前可见的那一份。还没推过数据时为 null。 */
    @Nullable private TabList visibleTab;
    /** 正在跑的 fade through。切 Tab 时新的一条会顶掉旧的。 */
    @Nullable private ValueAnimator tabFade;
    /** 正在退场 / 进场的那两份。被打断时靠它俩把状态摆回去。 */
    @Nullable private View fadingOut;
    @Nullable private View fadingIn;

    /** 「聊天」全量视图的键。null 的文件夹 id 在桥接层就折成这个空串。 */
    public static final String ALL_CHATS_KEY = HomeRowComposer.ALL_CHATS_KEY;

    /** 多选态。新列表建出来时要按这个值初始化。 */
    private boolean selectionMode;
    /** 当前打开的会话。新列表建出来时要按这个值初始化。 */
    @Nullable private String currentConversationId;

    @Nullable private IconBinder iconBinder;
    @Nullable private SlotBinder slotBinder;
    @Nullable private Listener listener;
    /** 运行期调色板，见 {@link NativeChatTheme#colorFor}。 */
    @Nullable private NativeChatTheme theme;

    // 顶栏里那些需要在数据变化时改文字 / 重挂图标的 View
    @Nullable private TextView userName;
    @Nullable private TabLayout folderTabs;
    /** 上一轮推下来的文件夹 id / 名称，用来判断要不要重建 Tab。 */
    private List<String> folderIdsSnapshot = new ArrayList<>();
    private List<String> folderNamesSnapshot = new ArrayList<>();
    /** 程序化选中 Tab 时用来抑制回调，避免和桥接层各推一次。 */
    private boolean suppressTabCallback;
    /**
     * 用户刚点过、但桥接层还没推回来的那个 Tab 的键。
     *
     * <p>点 Tab 到数据落定之间隔着一次 Compose 重组。手快的时候，上一轮的推送会在
     * 这中间到达，内容还是旧 Tab 的 —— 照单全收就会把指示条拽回去。这里记下用户
     * 点的那一个，在它被承认之前，别的推送先搁着。
     */
    @Nullable private String pendingTabKey;
    /** {@link #pendingTabKey} 记下来的时刻。超过 {@link #PENDING_TAB_TIMEOUT_MS} 就不再拦。 */
    private long pendingTabAt;
    /**
     * 等待桥接层承认的上限。
     *
     * <p>为什么要有这个：万一某次 {@code onSelectFolder} 没被接住（比如文件夹刚被删），
     * pending 会一直挂着，之后所有推送都被当成过期而丢掉 —— 那就成了「点了没反应」。
     * 一秒足够走完一次重组，超时之后照旧认新推送。
     */
    private static final long PENDING_TAB_TIMEOUT_MS = 1000L;
    /**
     * 换排序之后那次「滚回顶部」的有效期。
     *
     * <p>待办由适配器的数据变化兑现（见 {@link #requestScrollToTop()}）。新顺序恰好
     * 跟旧的一样时适配器不会报变化，待办就一直挂着 —— 下一次无关的刷新会把它兑现，
     * 用户会看到列表莫名回到顶部。一秒够走完一次重查与重排。
     */
    private static final long PENDING_SCROLL_TIMEOUT_MS = 1000L;
    @Nullable private View updateCardSlot;
    @Nullable private View backupCardSlot;
    /**
     * 已登记的图标位。
     *
     * <p>图标绑定器可能在视图建好之后才设进来，那时要把已建的图标位重挂一遍。
     * 早先的做法是整棵顶栏底栏重建 —— 那会把多选工具条一起换掉、计数指向旧实例，
     * 也会丢掉文件夹条的选中态。现在只记下「哪个容器要画哪个图标」，
     * 重挂时逐个刷新，不动结构。
     */
    private final List<IconSlot> iconSlots = new ArrayList<>();

    /**
     * 「换配色时要重跑一遍」的上色动作。
     *
     * <p>为什么要有这一层：{@code colorAttr()} 是把 attr 当场解析成 int 的，
     * 建视图那一刻解析出来的是什么就永远是什么。而构造 {@code NativeHome} 时
     * 运行期调色板还没推下来（{@code theme == null}），于是所有颜色都落到静态的
     * {@code Theme.L3Hub.NativeChat} —— 那是 Neko 的青绿色卡，底栏五颗按钮全绿。
     *
     * <p>与其给每一处补一个 {@code applyXxxColors()}（补漏一处就是一排绿按钮），
     * 不如让「上色」本身成为一个可重跑的动作：建的时候跑一次，拿到调色板再跑一次。
     */
    private final List<Runnable> tintJobs = new ArrayList<>();

    /**
     * 把登记过的上色动作全部重跑一遍。
     *
     * <p>已经不在视图树上的登记先摘掉：顶栏与底栏会整块重建
     * （{@code buildHeader()} / {@code buildBottom()} 都是先 {@code removeAllViews()}），
     * 旧的那批 Runnable 抓着已经摘下来的 View，重跑只是白做功。
     *
     * <p>判存活用「锚点的最近祖先是不是 this」—— 但**建视图期间不算**：
     * {@code buildEntry()} 里登记时那一行还没 addView 进来，那一刻判必然为 false，
     * 于是第一次 setTheme 就会把它当死引用扔掉，那几行永远停在静态主题的颜色上。
     * 所以 TintJob 分两段：登记时无条件先跑一次，之后才看存活。
     */
    private void applyTintJobs() {
        for (int i = tintJobs.size() - 1; i >= 0; i--) {
            Runnable job = tintJobs.get(i);
            if (job instanceof TintJob && !((TintJob) job).isAlive()) {
                tintJobs.remove(i);
                continue;
            }
            job.run();
        }
    }

    /** 带存活判断的上色动作：锚在一个 View 上，那个 View 离开视图树后就不用再跑了。 */
    private final class TintJob implements Runnable {
        @NonNull private final View anchor;
        @NonNull private final Runnable body;

        TintJob(@NonNull View anchor, @NonNull Runnable body) {
            this.anchor = anchor;
            this.body = body;
        }

        /**
         * 锚点还在这一层视图树里吗。
         *
         * <p>「还没挂上来」与「已经摘下去」在 {@link #isSlotAlive} 眼里是同一件事
         * （祖先链里找不到 this），所以这里补一条：锚点自己还没 attach 到任何窗口时，
         * 说明它正处在「刚建好、马上要 addView」的中间态，算活着。
         */
        boolean isAlive() {
            if (!anchor.isAttachedToWindow()) return true;
            return isSlotAlive(anchor);
        }

        @Override
        public void run() {
            body.run();
        }
    }

    /**
     * 摘掉锚在 [root] 这棵子树里的上色登记。
     *
     * <p>整块重建之前调一次：{@code removeAllViews()} 之后那些 View 已经离开树，
     * 靠 {@link TintJob#isAlive()} 也能慢慢筛掉，但要等到下一次 {@code setTheme} ——
     * 中间这段时间它们还占着内存、也可能被误跑一遍。这里当场清干净。
     */
    private void dropTintJobsUnder(@NonNull View root) {
        for (int i = tintJobs.size() - 1; i >= 0; i--) {
            Runnable job = tintJobs.get(i);
            if (job instanceof TintJob) {
                View anchor = ((TintJob) job).anchor;
                if (anchor == root || isDescendantOf(anchor, root)) {
                    tintJobs.remove(i);
                }
            }
        }
    }

    /** [view] 是不是 [ancestor] 的后代（含自身）。 */
    private static boolean isDescendantOf(@NonNull View view, @NonNull View ancestor) {
        ViewParent parent = view.getParent();
        while (parent != null) {
            if (parent == ancestor) return true;
            if (!(parent instanceof View)) return false;
            parent = parent.getParent();
        }
        return false;
    }

    /**
     * 登记一个锚在 [anchor] 上的上色动作，并立刻执行一次。
     *
     * <p>立刻执行这一下是必要的：调用方建完这个 View 就返回了，不指望下一次
     * {@code setTheme} 才把颜色刷上 —— 那一帧会是空白的。
     */
    private void tint(@NonNull View anchor, @NonNull Runnable body) {
        tintJobs.add(new TintJob(anchor, body));
        body.run();
    }

    /** 一个图标位的登记项。 */
    private static final class IconSlot {
        @NonNull final ViewGroup container;
        @NonNull final String iconKey;
        int tint;

        IconSlot(@NonNull ViewGroup container, @NonNull String iconKey, int tint) {
            this.container = container;
            this.iconKey = iconKey;
            this.tint = tint;
        }
    }

    @Nullable private LinearLayout selectionBar;
    @Nullable private TextView selectionCount;
    /** 多选工具条上的「删除」，配色要随调色板重灌。 */
    @Nullable private TextView selectionDelete;
    /** 顶部那张用户卡：整卡可点，开昵称/头像弹层。 */
    @Nullable private MaterialCardView userCard;
    /** 非多选态时顶栏里那几块，多选时整组隐藏。 */
    @Nullable private View normalHeaderGroup;
    /** 用户头像位，整块交给 Compose。 */
    @Nullable private FrameLayout avatarSlot;

    private boolean animationsEnabled = true;
    private int transformDurationMillis = 300;

    public NativeHome(@NonNull Context context) {
        this(context, null);
    }

    public NativeHome(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        int pad = dp(8);
        setPadding(pad, pad, pad, pad);

        LayoutInflater.from(context).inflate(R.layout.l3_native_home, this, true);
        header = findViewById(R.id.l3_native_home_header);
        headerClip = findViewById(R.id.l3_native_home_header_clip);
        tabBar = findViewById(R.id.l3_native_home_tab_bar);
        listContainer = findViewById(R.id.l3_native_home_list_container);
        bottom = findViewById(R.id.l3_native_home_bottom);

        buildHeader();
        buildBottom();
        // 主题还没推下来的那一小段用静态主题兜底；setTheme 会立刻覆盖成运行期调色板。
        // 文件夹条那几处没有走 tintJobs（TabLayout 的配色有自己的 apply），
        // 所以这里补一次，免得调色板一直没推下来时 Tab 是没色的
        applySurfaceColor();
        applyFolderTabColors();
    }

    // region 对外 API

    public void setIconBinder(@Nullable IconBinder binder) {
        this.iconBinder = binder;
        // 已经建好的图标位要重挂一遍，否则绑定器设进来之前画的那批还是空的
        rebuildIcons();
    }

    public void setSlotBinder(@Nullable SlotBinder binder) {
        this.slotBinder = binder;
        rebuildSlots();
    }

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    /**
     * 运行期调色板。侧边栏是用静态的 {@code Theme.L3Hub.NativeChat} inflate 的，
     * 那套是 Neko 的青绿色卡（{@code #2C6A63} 那一族）；不接这一份，侧边栏的强调色
     * 就跟界面其余部分对不上 —— 最显眼的是底栏那五颗按钮，全是绿的。
     */
    public void setTheme(@Nullable NativeChatTheme theme) {
        // 桥接层每帧都会推一次配色；实例没换就别让每个 Tab 重绑一遍
        if (this.theme == theme) return;
        this.theme = theme;

        for (TabList tab : tabLists.values()) {
            tab.adapter.setTheme(theme);
            tab.adapter.notifyDataSetChanged();
        }
        applyFolderTabColors();
        applyHeaderTextColors();
        applySurfaceColor();
        applyUserCardColors();
        // 上面那几条只覆盖了「后来补了 apply 方法」的地方。剩下那些
        // ——底栏五颗按钮、快捷入口那几行、排序按钮、多选工具条——
        // 是在建视图时就把 colorAttr() 解析成 int 写死的，之后再也不看主题。
        // 它们登记在 tintJobs 里，这里统一重跑一遍。
        applyTintJobs();
    }

    /**
     * 文件夹条的配色，按运行期调色板重灌。
     *
     * <p>TabLayout 的 {@code tabTextColor} / {@code tabIndicatorColor} 来自静态主题的
     * {@code Widget.Material3.TabLayout}：选中 primary、未选中 onSurfaceVariant、指示线 primary
     * （见 material-components-android 的 {@code tabs/res/color/m3_tabs_text_color.xml}
     * 与 {@code tokens.xml}）。那套 attr 解析出来是 baseline 紫灰，所以这里整份覆盖。
     */
    private void applyFolderTabColors() {
        TabLayout tabs = folderTabs;
        if (tabs == null) return;
        int primary = colorAttr(androidx.appcompat.R.attr.colorPrimary);
        int onSurfaceVariant = colorAttr(
                com.google.android.material.R.attr.colorOnSurfaceVariant);
        tabs.setTabTextColors(onSurfaceVariant, primary);
        tabs.setSelectedTabIndicatorColor(primary);
        tabs.setTabRippleColor(ColorStateList.valueOf(
                (onSurfaceVariant & 0x00FFFFFF) | 0x1F000000));
    }

    /**
     * 侧栏自己的底板色。
     *
     * <p>原版抽屉底板是 {@code surfaceContainerLow}（{@code ModalDrawerSheet} 的
     * {@code drawerContainerColor}）。这里给它刷上同一份，否则竖屏整页形态会直接露出
     * 聊天页的底色，侧栏和页面糊成一片。
     */
    private void applySurfaceColor() {
        setBackgroundColor(colorAttr(
                com.google.android.material.R.attr.colorSurfaceContainerLow));
    }

    /**
     * 顶栏里那些纯文字控件的颜色。
     *
     * <p>布局里的 {@code ?attr/colorOnSurface} 走静态主题，跟运行期调色板对不上；
     * 这里在每次推配色时补一遍。多选工具条的三颗字同理。
     */
    private void applyHeaderTextColors() {
        if (userName != null) {
            userName.setTextColor(colorAttr(com.google.android.material.R.attr.colorOnSurface));
        }
        if (selectionCount != null) {
            selectionCount.setTextColor(colorAttr(
                    com.google.android.material.R.attr.colorOnSurface));
        }
        if (selectionDelete != null) {
            selectionDelete.setTextColor(colorAttr(androidx.appcompat.R.attr.colorError));
        }
        if (selectionBar != null) {
            selectionBar.setBackground(roundedBarBackground(colorAttr(
                    com.google.android.material.R.attr.colorSurfaceContainerHigh), 12));
        }
        applyUserCardColors();
    }

    /**
     * 顶部用户卡的配色。
     *
     * <p>用 M3 的 Filled Card：底色 {@code surfaceContainerHighest}、无描边、无阴影。
     * 布局里的 {@code ?attr} 走静态主题，所以这里按运行期调色板重灌一遍。
     */
    private void applyUserCardColors() {
        if (userCard == null) return;
        userCard.setCardBackgroundColor(colorAttr(
                com.google.android.material.R.attr.colorSurfaceContainerHighest));
        userCard.setStrokeWidth(0);
        userCard.setRippleColor(stateLayer(colorAttr(
                com.google.android.material.R.attr.colorOnSurface)));
    }

    /** 一块圆角纯色底。多选工具条与排序按钮共用。 */
    @NonNull
    private android.graphics.drawable.Drawable roundedBarBackground(int color, int radiusDp) {
        android.graphics.drawable.GradientDrawable shape =
                new android.graphics.drawable.GradientDrawable();
        shape.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        shape.setCornerRadius(dp(radiusDp));
        shape.setColor(color);
        return shape;
    }

    /** 系统关掉动画时直接切换列表，也停止尚未播完的过渡。 */
    public void setAnimationsEnabled(boolean enabled) {
        if (animationsEnabled == enabled) return;
        animationsEnabled = enabled;
        if (!enabled) {
            // 半途关掉动效：正在跑的那条 fade through 得立刻收干净，
            // 否则它会停在半透明上，看起来像侧栏没加载完
            cancelTabFade();
            for (TabList tab : tabLists.values()) {
                tab.list.animate().cancel();
                settle(tab.list);
            }
        }
    }

    /** 容器变换时长。调用方从 Compose 的动画档位读出来传进来。 */
    public void setTransformDuration(int millis) {
        this.transformDurationMillis = Math.max(1, millis);
    }

    /** 给菜单用：当前动画开关与时长。 */
    boolean isAnimationsEnabled() {
        return animationsEnabled;
    }

    int transformDuration() {
        return transformDurationMillis;
    }

    /**
     * 切到某个 Tab 的那一份。
     *
     * <p>每个 Tab 有自己的 {@link RecyclerView} 与适配器，所以这里不是「换数据」而是
     * 「换可见的那一份」：指示条落在哪个 Tab，下面的列表就是那个 Tab 自己的 View。
     *
     * <p>换的过程走 fade through：旧的先退干净（淡出 + 轻微放大），再让新的进场
     * （淡入 + 从 0.8 放大回原尺寸）。不是 crossfade —— 那两层会同时半透明地叠着，
     * 看起来像同一层在换颜色；fade through 中间有一小段两层都不可见，观感才是「换了一层」。
     */
    private void showTab(@NonNull String key, @Nullable List<HomeRow> rows) {
        storeRows(key, rows);
        TabList target = obtainTab(key);
        target.submit();
        switchTo(target);
        revealOnce(target);
    }

    /**
     * 这个 Tab 第一次带着内容露面时淡入一次。
     *
     * <p>只覆盖一种情形：用户已经在看着这个 Tab 了（切过来时它还是空的），数据随后才落定。
     * 切 Tab 本身的进出场由 {@link #switchTo} 的 fade through 负责，不经过这里 ——
     * 两条路都动 alpha 会互相按掉。
     */
    private void revealOnce(@NonNull TabList tab) {
        if (tab.shown || tab.rows().isEmpty()) return;
        tab.shown = true;
        if (!animationsEnabled) return;
        // 正在为这个列表播 fade through 时别插手：进场那一段还没轮到它显形
        if (fadingIn == tab.list) return;
        tab.list.animate().cancel();
        tab.list.setAlpha(0f);
        // 时长取 fade through 进场那一段，跟切 Tab 的节奏是同一套，不另写一个数
        tab.list.animate()
                .alpha(1f)
                .setDuration(HomeTabFadeThrough.inDuration(transformDurationMillis))
                .start();
    }

    /**
     * 立刻把可见列表换成某个 Tab 的那一份，不等桥接层推数据。
     *
     * <p>点 Tab 的那一刻，TabLayout 的指示条是同步画过去的；列表要是等 Compose 那一圈
     * 重组回来才换，中间就有几帧「指示条在新 Tab、内容还是旧 Tab」。这一份列表只要
     * 以前建过就还留着自己的行，切过去直接是对的；第一次进才是空的，随后填上。
     */
    private void showTabImmediately(@NonNull String key) {
        TabList target = obtainTab(key);
        target.submit();
        switchTo(target);
        // 直接换过去就是「已经露过面」：之后的数据刷新不该再补一次淡入
        if (!target.rows().isEmpty()) target.shown = true;
    }

    /**
     * 把可见列表换成 {@code target} 那一份。
     *
     * <p>三种情况直接换，不播过渡：
     * <ul>
     *   <li>还没有可见列表（第一次进侧栏）；</li>
     *   <li>用户关了动效；</li>
     *   <li>目标 Tab 还没有行 —— 淡进来一个空列表只是白闪一下，
     *       等数据落定再走 {@link #revealOnce} 更干净。</li>
     * </ul>
     */
    private void switchTo(@NonNull TabList target) {
        if (visibleTab == target) return;
        TabList outgoing = visibleTab;
        // 退场从它「现在」的 alpha / 缩放起步：连点时上一轮可能正播到一半，
        // 强行拉回 1 / 原尺寸会跳一下。这两个值要在 cancelTabFade 之前取 —— 它会把状态摆平。
        float outStartAlpha = outgoing == null ? 1f : outgoing.list.getAlpha();
        float outStartScale = outgoing == null ? 1f : outgoing.list.getScaleX();
        visibleTab = target;
        // 上一次没播完的先收干净：否则两个动画会同时改 alpha，落点谁都说不准
        cancelTabFade();

        target.list.animate().cancel();
        if (outgoing != null) outgoing.list.animate().cancel();
        target.list.setVisibility(VISIBLE);

        if (outgoing == null || !animationsEnabled || target.rows().isEmpty()) {
            if (outgoing != null) {
                settle(outgoing.list);
                outgoing.list.setVisibility(GONE);
            }
            settle(target.list);
            return;
        }
        // cancelTabFade 会把「不是新可见列表」的那几份都藏起来，包括即将退场的这一份。
        // 要退场就得先让它上屏，否则它是在 GONE 状态下淡出的 —— 画面上什么都没有。
        outgoing.list.setVisibility(VISIBLE);
        // 把刚才取到的起点写回去：cancelTabFade 已把它摆成 alpha 1 / 原尺寸，
        // 不写回去的话第一帧会从「满」跳到「半」，看得出一次闪。
        outgoing.list.setAlpha(outStartAlpha);
        outgoing.list.setScaleX(outStartScale);
        outgoing.list.setScaleY(outStartScale);
        // 这一份已经由 fade through 负责显形了。不标上，之后每次数据刷新都会
        // 再走一遍 revealOnce，从 0 淡一次 —— 看着就是侧栏隔一会儿闪一下。
        target.shown = true;
        playFadeThrough(outgoing.list, outStartAlpha, outStartScale, target.list);
    }

    /**
     * 播一次 fade through。
     *
     * <p>用一条线性 {@link ValueAnimator} 驱动两个 View：曲线分段在
     * {@link HomeTabFadeThrough} 里给，这里再叠一次缓动就把两段的形状二次塑形了。
     * 缩放走 {@code setScaleX/Y}，只影响绘制，不触发重新布局 —— 切 Tab 时列表不该量一遍。
     *
     * <p>退场只淡不缩：整列会话从中间缩一圈会空出边框，看着像列表变小了而不是换了一层。
     *
     * @param outStartAlpha 退场那一份的起始透明度。正常是 1；连点打断时为它当时的值
     * @param outStartScale 退场那一份的起始缩放。同上
     */
    private void playFadeThrough(
            @NonNull View outgoing,
            float outStartAlpha,
            float outStartScale,
            @NonNull View incoming
    ) {
        fadingOut = outgoing;
        fadingIn = incoming;

        // 新的那份压在上面：fade through 是「新的盖着旧的浮出来」。
        // 用 translationZ 而不是 bringToFront —— 后者会改子 View 顺序、触发一次
        // 容器重新布局，正好卡在动画起始那一帧上。
        outgoing.setTranslationZ(0f);
        incoming.setTranslationZ(1f);
        incoming.setAlpha(0f);
        incoming.setScaleX(HomeTabFadeThrough.IN_START_SCALE);
        incoming.setScaleY(HomeTabFadeThrough.IN_START_SCALE);

        ValueAnimator fade = ValueAnimator.ofFloat(0f, 1f);
        fade.setDuration(transformDurationMillis);
        fade.setInterpolator(new LinearInterpolator());
        fade.addUpdateListener(animation -> {
            if (tabFade != animation) return;
            float progress = (float) animation.getAnimatedValue();
            outgoing.setAlpha(HomeTabFadeThrough.outAlphaFrom(outStartAlpha, progress));
            float outScale = HomeTabFadeThrough.outScaleToNatural(outStartScale, progress);
            outgoing.setScaleX(outScale);
            outgoing.setScaleY(outScale);
            float inScale = HomeTabFadeThrough.inScale(progress);
            incoming.setAlpha(HomeTabFadeThrough.inAlpha(progress));
            incoming.setScaleX(inScale);
            incoming.setScaleY(inScale);
        });
        fade.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                // 被下一次切换顶掉了：新过渡已经接管这两个 View，别在这里改它们
                if (tabFade != animation) return;
                tabFade = null;
                fadingOut = null;
                fadingIn = null;
                settle(outgoing);
                outgoing.setVisibility(GONE);
                settle(incoming);
            }
        });
        tabFade = fade;
        fade.start();
    }

    /**
     * 停掉正在跑的 fade through，把两个 View 摆回稳态。
     *
     * <p>被打断时落点不能停在半透明：那一份要么是新的可见列表（该是 alpha 1、原尺寸），
     * 要么已经切走（该收起来）。
     */
    private void cancelTabFade() {
        ValueAnimator running = tabFade;
        View out = fadingOut;
        View in = fadingIn;
        tabFade = null;
        fadingOut = null;
        fadingIn = null;
        if (running != null) {
            // 先清 tabFade 再 cancel：listener 里的 onAnimationEnd 会因此认成「已被顶掉」
            running.cancel();
        }
        View visible = visibleTab == null ? null : visibleTab.list;
        if (out != null && out != visible) {
            settle(out);
            out.setVisibility(GONE);
        } else if (out != null) {
            settle(out);
        }
        if (in != null && in != visible) {
            settle(in);
            in.setVisibility(GONE);
        } else if (in != null) {
            settle(in);
        }
    }

    /** 把一份列表摆回稳态：不透明、原尺寸、不额外抬高。 */
    private static void settle(@NonNull View list) {
        list.setAlpha(1f);
        list.setScaleX(1f);
        list.setScaleY(1f);
        list.setTranslationZ(0f);
    }

    /** 取某个 Tab 的列表，没有就现建一个。 */
    @NonNull
    private TabList obtainTab(@NonNull String key) {
        TabList existing = tabLists.get(key);
        if (existing != null) return existing;
        TabList created = new TabList(key);
        tabLists.put(key, created);
        listContainer.addView(created.list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return created;
    }

    /** 文件夹删掉之后，它那份列表也要摘掉，否则一直挂在容器里占着内存。 */
    private void pruneTabs(@NonNull List<String> ids) {
        if (tabLists.isEmpty() && tabRows.isEmpty()) return;
        Set<String> keep = new HashSet<>();
        keep.add(ALL_CHATS_KEY);
        keep.addAll(ids);

        Iterator<Map.Entry<String, TabList>> it = tabLists.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, TabList> entry = it.next();
            if (keep.contains(entry.getKey())) continue;
            TabList tab = entry.getValue();
            // 正在淡进 / 淡出的那一份被删了：先把过渡收干净，否则动画还在改一个
            // 已经离开容器的 View
            if (tab.list == fadingOut || tab.list == fadingIn) cancelTabFade();
            tab.list.animate().cancel();
            listContainer.removeView(tab.list);
            if (visibleTab == tab) visibleTab = null;
            it.remove();
        }
        tabRows.keySet().retainAll(keep);
    }

    /** 某个 Tab 该显示的行。没推过时是空列表。 */
    @NonNull
    private List<HomeRow> rowsOf(@NonNull String key) {
        List<HomeRow> rows = tabRows.get(key);
        // 共用同一个空列表实例：{@link TabList#submit} 靠引用比认「没变」，
        // 每次 new 一个空表会让这一比永远不成立
        return rows != null ? rows : Collections.<HomeRow>emptyList();
    }

    /**
     * 记下某个 Tab 该显示的行。
     *
     * <p>直接存引用，不复制：桥接层的 {@code rowsByKey} 是 {@code remember} 出来的，
     * 数据没变时推下来的是同一批实例 —— 存引用才能靠 {@code ==} 认出「没变」，
     * 省掉每个 Tab 的 DiffUtil。这些列表在本类里只读，不会被就地改动。
     */
    private void storeRows(@NonNull String key, @Nullable List<HomeRow> rows) {
        if (rows == null || tabRows.get(key) == rows) return;
        tabRows.put(key, rows);
    }

    /**
     * 进出多选模式。
     *
     * <p>顶栏在多选时换成一条工具条（选中数 + 删除 + 取消），
     * 正常那几块整组让位 —— 否则侧栏上半截全是入口，选中的行被挤到看不见。
     */
    public void setSelectionMode(boolean enabled) {
        this.selectionMode = enabled;
        for (TabList tab : tabLists.values()) tab.adapter.setSelectionMode(enabled);
        if (selectionBar != null) {
            selectionBar.setVisibility(enabled ? VISIBLE : GONE);
        }
        setNormalHeaderVisible(!enabled);
        if (enabled) updateSelectionCount(0);
        // 进出多选都把顶部恢复成展开：多选期间不收起，
        // 退出时若还停在收起态，工具条换回来会看不见
        resetHeaderCollapse();
    }

    /** 多选工具条上的计数。 */
    public void updateSelectionCount(int count) {
        if (selectionCount == null) return;
        selectionCount.setText(getContext().getString(
                R.string.chat_page_selected_count, count));
    }

    /**
     * 顶栏里除工具条之外的那几块一起显隐。
     *
     * <p>Tab 条也要一起藏：多选态下切 Tab 会换掉整份可见列表，
     * 而勾选只记在当前那一份里 —— 换 Tab 等于把勾选丢了。
     * 它已经从 header 移到 tabBar 那一层，所以这里要单独处理。
     */
    private void setNormalHeaderVisible(boolean visible) {
        if (header != null) {
            for (int i = 0; i < header.getChildCount(); i++) {
                View child = header.getChildAt(i);
                if (child == selectionBar) continue;
                child.setVisibility(visible ? VISIBLE : GONE);
            }
        }
        if (tabBar != null) {
            tabBar.setVisibility(visible ? VISIBLE : GONE);
        }
    }

    public void setCurrentConversationId(@Nullable String id) {
        currentConversationId = id;
        for (TabList tab : tabLists.values()) tab.adapter.setCurrentConversationId(id);
    }

    /** 顶部用户名。问候语那一行已随布局一并移除。 */
    public void setUser(@NonNull String name) {
        if (userName != null) userName.setText(name);
    }

    /**
     * 更新提醒卡是否显示。
     *
     * <p>卡片本体是 Compose，这里只负责给它一个位置 —— 显示时挂进去，隐藏时摘掉。
     */
    public void setUpdateCardVisible(boolean visible) {
        if (updateCardSlot == null) return;
        updateCardSlot.setVisibility(visible ? VISIBLE : GONE);
    }

    /**
     * 同步渲染一份快照：文件夹 Tab、选中态、以及每个 Tab 各自的会话列表。
     *
     * <p>{@code rowsByKey} 是「Tab 键 → 这一份的行」。键为 {@link #ALL_CHATS_KEY} 的是
     * 「聊天」全量视图，其余是文件夹 id。一次把每一份都推下来，切 Tab 就完全是本地动作 ——
     * 指示条和内容在同一个帧里换，不用等 Compose 绕一圈回来。
     *
     * <p>手快连点时，Compose 那边可能还在推上一轮的状态（用户已经点走了）。
     * 那种推送要是照单全收，指示条会被拽回旧 Tab、列表也跟着跳一下 —— 看着就像
     * 「点了别的 Tab 却跑到第一个 Tab 去了」。所以先认一下是不是过期的：
     * 用户点过但还没被承认的那一份 {@link #pendingTabKey} 还活着，就说明手上这份是旧的。
     */
    public void setHistory(
            @NonNull List<String> ids,
            @NonNull List<String> names,
            @Nullable String selectedId,
            @NonNull Map<String, List<HomeRow>> rowsByKey
    ) {
        String key = selectedId == null ? ALL_CHATS_KEY : selectedId;
        boolean stale = isStalePush(ids, key);
        // 过期的那一份不抢选中态：指示条留在用户刚点的那个 Tab 上
        String selectKey = stale ? pendingTabKey : key;
        updateFolderTabs(ids, names, selectKey);

        // 每一份都记下来。即便这一份是过期的也不影响：填的是各 Tab 自己的内容，
        // 不碰「哪一份可见」，用户眼前那一帧不会因此换掉
        for (Map.Entry<String, List<HomeRow>> entry : rowsByKey.entrySet()) {
            storeRows(entry.getKey(), entry.getValue());
        }
        pruneTabs(ids);

        // 已经建过 View 的 Tab 就地刷新，包括看不见的那几个 ——
        // 切回去时它们要已经是新的，不然会先看到上一轮的内容再跳一下
        for (TabList tab : tabLists.values()) tab.submit();

        if (stale) {
            // 这一份是过期的：可见列表留在用户点的那个 Tab 上。
            // 唯一要兜的是它刚好被 pruneTabs 摘掉（文件夹已删）—— 那时退回全量视图
            if (visibleTab == null) showTabImmediately(selectKey != null ? selectKey : key);
            return;
        }
        pendingTabKey = null;
        showTab(key, rowsByKey.get(key));
    }

    /**
     * 这份推送是不是已经被用户的下一次点击超车了。
     *
     * <p>用户点过 {@code pendingTabKey}，而这一份还是别的 Tab —— 那就是旧的。
     * 两种例外都算正常：pending 的那个文件夹已经没了（被删掉，回退是对的），
     * 或者这一份已经等太久（多半是那一下没被接住，再拦就成了「点了没反应」）。
     */
    private boolean isStalePush(@NonNull List<String> ids, @NonNull String incomingKey) {
        String pending = pendingTabKey;
        if (pending == null || pending.equals(incomingKey)) return false;
        if (SystemClock.uptimeMillis() - pendingTabAt > PENDING_TAB_TIMEOUT_MS) {
            pendingTabKey = null;
            return false;
        }
        return ALL_CHATS_KEY.equals(pending) || ids.contains(pending);
    }

    /**
     * 同步文件夹 Tab 条。
     *
     * @param selectKey 要选中的 Tab 键，null 或找不到时退回第一个
     */
    private void updateFolderTabs(
            @NonNull List<String> ids,
            @NonNull List<String> names,
            @Nullable String selectKey
    ) {
        TabLayout tabs = folderTabs;
        if (tabs == null) return;
        suppressTabCallback = true;
        try {
            if (tabs.getTabCount() == 0
                    || !ids.equals(folderIdsSnapshot) || !names.equals(folderNamesSnapshot)) {
                rebuildFolderTabs(tabs, ids, names);
                folderIdsSnapshot = new ArrayList<>(ids);
                folderNamesSnapshot = new ArrayList<>(names);
            }

            TabLayout.Tab target = tabs.getTabAt(0);
            if (selectKey != null) {
                for (int i = 1; i < tabs.getTabCount(); i++) {
                    TabLayout.Tab tab = tabs.getTabAt(i);
                    if (tab != null && selectKey.equals(tab.getTag())) {
                        target = tab;
                        break;
                    }
                }
            }
            if (target != null && !target.isSelected()) target.select();
        } finally {
            suppressTabCallback = false;
        }
    }

    private void rebuildFolderTabs(
            @NonNull TabLayout tabs,
            @NonNull List<String> ids,
            @NonNull List<String> names
    ) {
        tabs.removeAllTabs();
        tabs.addTab(tabs.newTab().setText(R.string.chat_page_folder_default), false);
        for (int i = 0; i < ids.size(); i++) {
            TabLayout.Tab tab = tabs.newTab().setTag(ids.get(i)).setText(names.get(i));
            tabs.addTab(tab, false);
            bindFolderTabLongPress(tab, ids.get(i));
        }
    }

    /**
     * 给一个文件夹 Tab 挂长按。
     *
     * <p>「聊天」那个 Tab 没有 folderId，不挂 —— 它不是真实文件夹，没有可编辑的东西。
     *
     * <p>为什么挂到 {@code tab.view} 上：TabLayout 只提供点击（选中）语义，
     * 没有长按回调；{@code Tab.view} 是它内部那个 TabView，就是用户真正按住的那块。
     * 挂在那里，长按的触摸范围与点击完全一致。
     *
     * <p>长按要 return true 吃掉事件，否则松手时还会补一个点击、把 Tab 切走。
     */
    private void bindFolderTabLongPress(@NonNull TabLayout.Tab tab, @NonNull String folderId) {
        View tabView = tab.view;
        tabView.setOnLongClickListener(v -> {
            if (listener == null) return false;
            // 菜单的容器变换要从这个 Tab 长出来，所以给的是它在窗口里的矩形
            listener.onFolderLongClick(folderId, v);
            return true;
        });
    }

    /** 滚动到指定行。用于恢复上次的位置。 */
    public void scrollToPosition(int index, int offset) {
        RecyclerView list = currentList();
        if (list == null) return;
        if (list.getLayoutManager() instanceof LinearLayoutManager) {
            ((LinearLayoutManager) list.getLayoutManager())
                    .scrollToPositionWithOffset(index, offset);
        }
    }

    /**
     * 换排序之后把列表滚回顶部，而且要等新行真的到齐之后再滚。
     *
     * <p>换排序是「写设置 → 仓库重查 → 新行推回来」三段异步。当场滚是没用的：
     * 那一刻列表里还是旧顺序的那批行，等新行到齐时 {@code submitList} 会把滚动位置
     * 按 item id 迁到新位置上去 —— 于是又停在半路上。所以每个 Tab 记一个待办，
     * 由它自己的适配器数据变化（{@link TabList#settlePendingScroll()}）兑现。
     *
     * <p>待办带时限（{@link #PENDING_SCROLL_TIMEOUT_MS}）：排序结果跟原来完全一样时
     * 适配器不会报变化，待办就一直挂着，下一次无关的刷新会把列表莫名拉回顶部。
     */
    public void requestScrollToTop() {
        long now = SystemClock.uptimeMillis();
        for (TabList tab : tabLists.values()) {
            tab.pendingScrollAt = now;
            tab.scrollToTop();
        }
    }

    /** 当前滚到第几行、偏移多少。 */
    public int firstVisibleIndex() {
        RecyclerView list = currentList();
        if (list == null) return 0;
        if (list.getLayoutManager() instanceof LinearLayoutManager) {
            return ((LinearLayoutManager) list.getLayoutManager())
                    .findFirstVisibleItemPosition();
        }
        return 0;
    }

    public int firstVisibleOffset() {
        RecyclerView list = currentList();
        if (list == null) return 0;
        View first = list.getChildAt(0);
        if (first == null) return 0;
        if (list.getLayoutManager() instanceof LinearLayoutManager) {
            return ((LinearLayoutManager) list.getLayoutManager())
                    .findViewByPosition(firstVisibleIndex()) == first
                    ? first.getTop()
                    : 0;
        }
        return 0;
    }

    /**
     * 挂一个滚动监听。
     *
     * <p>会记下来并在每个新建的列表上补挂 —— 每个 Tab 一个列表，
     * 只挂当前那个的话，切过去的新 Tab 就不报了。
     */
    public void addOnScrollListener(@NonNull RecyclerView.OnScrollListener l) {
        scrollListeners.add(l);
        for (TabList tab : tabLists.values()) tab.list.addOnScrollListener(l);
    }

    // region 滚动收起顶部内容

    /** 顶部那一块展开时的自然高度。收起时按它做插值，展开后不再重新量。 */
    private int headerNaturalHeight = -1;

    /** 0 = 完全展开，1 = 完全收起。 */
    private float headerCollapse;

    /** 收起动画进行中的那一条。方向反转时要先停掉它。 */
    @Nullable
    private ValueAnimator headerAnimator;

    /** 上一次滚动事件里手指的方向：向下滚（内容上移）为 +1，向上滚为 -1。 */
    private int lastScrollDirection;

    /**
     * 滚动时收起 / 展开顶部内容。
     *
     * <p>方向按「内容怎么动」算，与手指相反：手指往下拖，内容往上走，
     * 这时把顶部收起来，把空间让给列表；往回滑（内容往下走）再展开。
     *
     * <p>只管 {@link #header}：Tab 条在 {@link #tabBar} 那一层，列表在下面，
     * 两者都不参与收起。顶栏（聊天页那条工具条）根本不在这个 View 里，
     * 所以它天然不受影响。
     *
     * <p>只在跨过阈值时切一次，不在每个像素上调高度：那会让列表每帧重新量一次，
     * 滚动会抖。
     */
    private final RecyclerView.OnScrollListener headerCollapseListener =
            new RecyclerView.OnScrollListener() {
                @Override
                public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                    if (dy == 0) return;
                    int direction = dy > 0 ? 1 : -1;
                    lastScrollDirection = direction;
                    // 内容往上走 = 用户往下翻，收起；反之展开
                    if (direction > 0 && headerCollapse < 1f) {
                        setHeaderCollapsed(true);
                    } else if (direction < 0 && headerCollapse > 0f) {
                        setHeaderCollapsed(false);
                    }
                }
            };

    /**
     * 收起 / 展开顶部内容。
     *
     * <p>多选态不收：那时顶部换成工具条，收起会把「已选 N 项」一起藏掉。
     * 关掉动效时直接落到终态。
     */
    void setHeaderCollapsed(boolean collapsed) {
        float target = collapsed ? 1f : 0f;
        if (headerCollapse == target) return;
        if (selectionMode) return;

        if (headerAnimator != null) {
            headerAnimator.cancel();
            headerAnimator = null;
        }
        if (headerNaturalHeight <= 0) headerNaturalHeight = headerClip.getHeight();
        if (headerNaturalHeight <= 0) {
            // 还没量过：直接按可见性切，别去插值一个未知高度
            headerClip.setVisibility(collapsed ? GONE : VISIBLE);
            headerCollapse = target;
            return;
        }
        if (!animationsEnabled) {
            applyHeaderCollapse(target);
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(headerCollapse, target);
        animator.setDuration(transformDurationMillis);
        animator.setInterpolator(new android.view.animation.DecelerateInterpolator());
        animator.addUpdateListener(a -> applyHeaderCollapse((float) a.getAnimatedValue()));
        headerAnimator = animator;
        animator.start();
    }

    /** 把收起比例落到裁剪窗口上：高度插值 + 透明度跟着走。 */
    private void applyHeaderCollapse(float fraction) {
        headerCollapse = fraction;
        ViewGroup.LayoutParams lp = headerClip.getLayoutParams();
        if (lp != null) {
            if (fraction <= 0f) {
                // 展开到底：还原成自适应高度。留着插值算出来的固定值，
                // 之后更新卡 / 备份卡出现时就会被那个旧高度裁掉。
                //
                // 这里**不清** headerNaturalHeight：清掉之后下一次收起会去读
                // headerClip.getHeight()，而此刻它刚被设成 wrap_content、还没重新布局，
                // 读回来是 0 —— 于是「收起」直接跳成 GONE，动画没了。
                // 缓存失效只发生在 buildHeader 重建子视图时。
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            } else {
                int height = Math.round(headerNaturalHeight * (1f - fraction));
                lp.height = Math.max(0, height);
            }
            headerClip.setLayoutParams(lp);
        }
        headerClip.setAlpha(1f - fraction);
        // 收到 0 时彻底不占位，也不参与命中测试
        headerClip.setVisibility(fraction >= 1f ? GONE : VISIBLE);
    }

    /** 多选态结束时把顶部恢复成展开：那时工具条已经换回来了。 */
    void resetHeaderCollapse() {
        if (headerCollapse == 0f) return;
        if (headerAnimator != null) {
            headerAnimator.cancel();
            headerAnimator = null;
        }
        // 不在这里清 headerNaturalHeight：同 applyHeaderCollapse 的理由 ——
        // 复位之后 View 还没重新布局，下一次收起读 getHeight() 会读到 0
        headerCollapse = 0f;
        ViewGroup.LayoutParams lp = headerClip.getLayoutParams();
        if (lp != null) {
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            headerClip.setLayoutParams(lp);
        }
        headerClip.setAlpha(1f);
        headerClip.setVisibility(VISIBLE);
    }

    // endregion

    /** 当前可见的列表。还没推过数据时为 null。 */
    @Nullable
    public RecyclerView recyclerView() {
        return currentList();
    }

    @Nullable
    private RecyclerView currentList() {
        return visibleTab != null ? visibleTab.list : null;
    }

    /**
     * 一个 Tab 自己的列表：RecyclerView + 适配器 + 滚动位置。
     *
     * <p>三样都归它自己，切走再切回来还是原来的滚动位置 —— 早先共用一份列表时，
     * 换 Tab 会顺手 {@code scrollToPosition(0, 0)}，于是来回切一次位置就没了。
     */
    private final class TabList {

        @NonNull final String key;
        @NonNull final RecyclerView list;
        @NonNull final NativeHomeAdapter adapter = new NativeHomeAdapter();
        /** 已经提交给适配器的行。用来判断「其实没变」。 */
        @NonNull private List<HomeRow> rows = new ArrayList<>();
        /** 上一次取自 {@link #tabRows} 的那个实例。按引用比就能跳过没变的刷新。 */
        @Nullable private List<HomeRow> source;
        /** 这个 Tab 露过面没有。淡入只在第一次播。 */
        boolean shown;
        /**
         * 欠着的那次「滚回顶部」，记的是请求时刻（{@link SystemClock#uptimeMillis}）。
         * 0 表示没有待办。见 {@link #requestScrollToTop()}。
         */
        long pendingScrollAt;

        TabList(@NonNull String key) {
            this.key = key;
            this.list = new RecyclerView(getContext());
            list.setId(View.generateViewId());
            list.setLayoutManager(new LinearLayoutManager(getContext()));
            list.setClipToPadding(false);
            // 会话历史区显示滚动条：列表可能很长，得让人知道自己在哪一段。
            // 只要纵向那一条，横向没有滚动内容；滚动条画在 padding 内侧，不压文字
            list.setVerticalScrollBarEnabled(true);
            list.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
            list.setVisibility(GONE);
            adapter.attachContext(getContext());
            adapter.setTheme(theme);
            adapter.setSelectionMode(selectionMode);
            adapter.setCurrentConversationId(currentConversationId);
            adapter.setListener(new AdapterBridge());
            list.setAdapter(adapter);
            for (RecyclerView.OnScrollListener l : scrollListeners) list.addOnScrollListener(l);
            // 滚动收起顶部内容：每个列表都挂，切 Tab 之后照样生效
            list.addOnScrollListener(headerCollapseListener);
            // 换排序的待办要等新行真的填进来才兑现：submitList 的 DiffUtil 是异步的，
            // 提交那一刻列表里还是旧顺序的那批行，滚下去也没用。
            // 只覆盖两参的 onItemRangeChanged：三参版在基类里就是转发给它，
            // 两个都覆盖会重复触发一次
            adapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
                @Override
                public void onChanged() {
                    settlePendingScroll();
                }

                @Override
                public void onItemRangeChanged(int positionStart, int itemCount) {
                    settlePendingScroll();
                }

                @Override
                public void onItemRangeInserted(int positionStart, int itemCount) {
                    settlePendingScroll();
                }

                @Override
                public void onItemRangeRemoved(int positionStart, int itemCount) {
                    settlePendingScroll();
                }

                @Override
                public void onItemRangeMoved(int fromPosition, int toPosition, int itemCount) {
                    settlePendingScroll();
                }
            });
        }

        /** 滚到第一条。{@code scrollToPositionWithOffset} 让第一行贴着列表顶，不留半行。 */
        void scrollToTop() {
            RecyclerView.LayoutManager manager = list.getLayoutManager();
            if (manager instanceof LinearLayoutManager) {
                ((LinearLayoutManager) manager).scrollToPositionWithOffset(0, 0);
            }
        }

        /**
         * 兑现换排序欠下的那次滚动。
         *
         * <p>带时限：新顺序恰好跟旧的一样时适配器不会报变化，待办就一直挂着 ——
         * 下一次无关的刷新会把它兑现，用户会看到列表莫名回到顶部。
         *
         * <p>走 {@code post} 而不是当场滚：这个回调是在 {@code dispatchUpdatesTo}
         * 里发的，那时 RecyclerView 正处在自己的一次更新中，立刻改滚动位置
         * 会跟它排下来的布局打架。挪到下一帧，布局已经按新顺序排好，滚得准。
         */
        private void settlePendingScroll() {
            if (pendingScrollAt == 0) return;
            boolean fresh = SystemClock.uptimeMillis() - pendingScrollAt
                    <= PENDING_SCROLL_TIMEOUT_MS;
            pendingScrollAt = 0;
            if (fresh) list.post(this::scrollToTop);
        }

        /**
         * 把 {@link #tabRows} 里属于这个 Tab 的那一份推给适配器。
         *
         * <p>切 Tab 与刷数据都走这里：View 只认自己那一份，数据在别处存着 ——
         * 于是「没露过面的 Tab 不用建 View」和「切过去立刻有内容」可以同时成立。
         *
         * <p>内容一模一样就直接跳过：每次推快照都会把所有 Tab 走一遍，
         * 没变的那些再算一次 DiffUtil 只是白费。
         *
         * <p>首次填充走 {@code replaceList}：那时还没有任何 ViewHolder，
         * DiffUtil 算出的增删只会让新列表白播一遍插入动画。
         */
        void submit() {
            List<HomeRow> next = rowsOf(key);
            // 裁剪：默认只给最近几条会话 + 最近几个段，点「查看更多」才铺全量。
            // 按引用比放在裁剪之前：桥接层没变时这里连裁剪都不用算
            if (source == next) return;
            source = next;
            next = HomeListWindow.apply(next, expandedTabs.contains(key));
            if (rows.equals(next)) return;
            boolean firstFill = rows.isEmpty();
            rows = new ArrayList<>(next);
            if (firstFill) {
                adapter.replaceList(next);
            } else {
                adapter.submitList(next);
            }
        }

        /**
         * 不管缓存，按当前展开状态重推一次。
         *
         * <p>点「查看更多」时用：{@link #source} 那一份数据没变，直接 {@link #submit()}
         * 会被引用比挡回去，可显示的内容其实该变了。
         */
        void forceSubmit() {
            source = null;
            submit();
        }

        @NonNull
        List<HomeRow> rows() {
            return rows;
        }
    }

    // endregion

    // region 顶栏

    private void buildHeader() {
        header.removeAllViews();
        // 子视图换了一批，缓存的高度不再代表这一块 —— 下次收起时重量一次
        headerNaturalHeight = -1;
        // 整块重建：下面每一行都会重新登记，旧的那批抓着刚被摘掉的 View
        dropTintJobsUnder(header);

        // 多选工具条：进入多选后才出现，顶栏其余部分让位。
        // 原版是一条 surfaceContainerHigh 的圆角条（SelectionBar，RoundedCornerShape(12.dp)），
        // 这里同样铺底 —— 纯透明的工具条压在侧栏上分不出边界。
        selectionBar = new LinearLayout(getContext());
        selectionBar.setOrientation(HORIZONTAL);
        selectionBar.setGravity(Gravity.CENTER_VERTICAL);
        selectionBar.setVisibility(GONE);
        selectionBar.setPadding(dp(12), dp(4), dp(12), dp(4));
        // 背景与三颗字的颜色由 applyHeaderTextColors() 负责 —— 它本来就在 setTheme 里跑，
        // 这里不再登记，免得同一次换配色刷两遍

        TextView count = new TextView(getContext());
        count.setTextAppearance(
                com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        selectionCount = count;
        selectionBar.addView(count, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView delete = new TextView(getContext());
        delete.setText(getContext().getString(R.string.chat_page_delete));
        delete.setTextAppearance(
                com.google.android.material.R.style.TextAppearance_Material3_LabelLarge);
        delete.setPadding(dp(12), dp(6), dp(12), dp(6));
        selectionDelete = delete;
        delete.setOnClickListener(v -> {
            if (listener == null) return;
            // 多选态下文件夹条是藏起来的（见 setNormalHeaderVisible），切不了 Tab，
            // 所以勾选只可能在当前可见那一份里 —— 读它最准。
            List<String> ids = new ArrayList<>();
            if (visibleTab == null) {
                listener.onDeleteSelected(ids);
                return;
            }
            for (HomeRow row : visibleTab.rows()) {
                if (row.kind == HomeRow.Kind.CONVERSATION && row.checked) {
                    ids.add(row.conversationId);
                }
            }
            listener.onDeleteSelected(ids);
        });
        selectionBar.addView(delete);

        TextView cancel = new TextView(getContext());
        cancel.setText(getContext().getString(R.string.chat_page_cancel));
        cancel.setTextAppearance(
                com.google.android.material.R.style.TextAppearance_Material3_LabelLarge);
        cancel.setPadding(dp(12), dp(6), dp(12), dp(6));
        // 「取消」这一颗 applyHeaderTextColors() 里没有，只能自己登记
        tint(selectionBar, () -> cancel.setTextColor(
                colorAttr(com.google.android.material.R.attr.colorOnSurfaceVariant)));
        cancel.setOnClickListener(v -> {
            if (listener != null) listener.onExitSelection();
        });
        selectionBar.addView(cancel);

        LinearLayout.LayoutParams barLp = matchWrap();
        barLp.topMargin = dp(4);
        barLp.bottomMargin = dp(4);
        header.addView(selectionBar, barLp);

        // 更新提醒：整块交给 Compose，这里只留一个空壳
        updateCardSlot = new FrameLayout(getContext());
        updateCardSlot.setId(R.id.l3_native_home_update_slot);
        updateCardSlot.setVisibility(GONE);
        header.addView(updateCardSlot, matchWrap());

        // 备份提醒：同上
        backupCardSlot = new FrameLayout(getContext());
        backupCardSlot.setId(R.id.l3_native_home_backup_slot);
        header.addView(backupCardSlot, matchWrap());

        // 用户区：整块是一张 Filled Card，点一下开昵称/头像的底部弹层
        View user = LayoutInflater.from(getContext())
                .inflate(R.layout.l3_native_home_user, header, false);
        header.addView(user, matchWrap());
        userCard = (MaterialCardView) user;
        userName = user.findViewById(R.id.l3_native_user_name);
        avatarSlot = user.findViewById(R.id.l3_native_user_avatar);
        avatarSlot.setTag(SLOT_USER_AVATAR);
        userCard.setOnClickListener(v -> {
            if (listener != null) listener.onEditNickname();
        });
        applyUserCardColors();
        applyHeaderTextColors();

        // 三条快捷入口
        header.addView(buildEntry(
                ICON_HISTORY,
                getContext().getString(R.string.chat_page_history),
                ICON_SEARCH,
                getContext().getString(R.string.chat_page_search_chats),
                v -> {
                    if (listener != null) listener.onOpenHistory(v);
                },
                v -> {
                    if (listener != null) listener.onOpenMessageSearch(v);
                }
        ), entryLp());
        header.addView(buildEntry(
                ICON_MEDIA,
                getContext().getString(R.string.media_creation_title),
                null,
                null,
                v -> {
                    if (listener != null) listener.onOpenMediaCreation(v);
                },
                null
        ), entryLp());
        header.addView(buildEntry(
                ICON_TRANSLATE,
                getContext().getString(R.string.chat_page_menu_ai_translator),
                null,
                null,
                v -> {
                    if (listener != null) listener.onOpenTranslator(v);
                },
                null
        ), entryLp());
        // 新会话：紧接在「AI 翻译」下方，用 Tonal 形态 —— 它是这几行里唯一「开新东西」
        // 的动作，其余都是去某个已有页面，底色该和它们区分开。
        //
        // 导航与会话行完全一致：压一页会话到首页之上，返回落回首页。
        // 不交 anchor：容器变换要跨 Activity，而这里和会话行走的是同一条栈 ——
        // 为了动画把同一个页面拆成两种返回语义，不值得。
        header.addView(buildEntry(
                ICON_NEW_CHAT,
                getContext().getString(R.string.chat_page_new_chat),
                null,
                null,
                v -> {
                    if (listener != null) listener.onNewChat(v);
                },
                null,
                true
        ), entryLp());

        // 文件夹条 + 排序。挂到 tab_bar 而不是 header：header 会随滚动收起，
        // 而 Tab 要留在列表正上方不动
        View folderBar = LayoutInflater.from(getContext())
                .inflate(R.layout.l3_native_home_folder_bar, tabBar, false);
        LinearLayout.LayoutParams folderLp = matchWrap();
        folderLp.topMargin = dp(4);
        tabBar.addView(folderBar, folderLp);
        folderTabs = folderBar.findViewById(R.id.l3_native_folder_tabs);
        folderTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                // 程序化选中时不上报：那是桥接层同步下来的结果，再报回去会绕一圈
                if (suppressTabCallback || listener == null) return;
                String key = (String) tab.getTag();
                String normalized = key == null ? ALL_CHATS_KEY : key;
                // 先把可见列表换成这一份，再上报。指示条是 TabLayout 自己立刻画的，
                // 列表要是等 Compose 重组完才换，中间那几帧就是「指示条在 B、内容还是 A」——
                // 手快连点时那几帧正好落在两次点击之间，看起来就像点了个假的 Tab。
                showTabImmediately(normalized);
                // 记下用户要的是哪个 Tab：在桥接层推回来之前，晚到的旧推送一律不认
                pendingTabKey = normalized;
                pendingTabAt = SystemClock.uptimeMillis();
                listener.onSelectFolder(key);
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) { }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
                // 再次点同一个 Tab 不做任何事。
                //
                // 早先这里是「跳回聊天全量视图」，于是连点两下就会莫名其妙跑到全部对话去，
                // 看着就像「点文件夹却显示了所有会话」。M3 的 Tab 语义里 reselect 只是
                // 一次无副作用的重复确认，不切内容 —— 想回全量视图点第一个 Tab 就是了。
            }
        });

        MaterialButton sortButton = folderBar.findViewById(R.id.l3_native_sort_button);
        sortButton.setOnClickListener(v -> {
            // 起点交上去：菜单的容器变换要从这颗按钮长出来，没有矩形就只能整窗淡入
            if (listener != null) listener.onSortClick(v);
        });
        // Tab 的配色有自己的 applyFolderTabColors()，setTheme 里已经直调，这里不重复登记。
        // 排序按钮是 M3 的 Standard 形态（透明容器、无描边、只剩状态层），
        // 只剩涟漪与图标两处颜色要灌 —— 布局里写 ?attr 只会拿到静态主题的 baseline 色。
        // 底色与描边由样式写死成透明 / 0dp，图标不是 Drawable（Compose 画），
        // 所以 setBackgroundTintList / setIconTint 在这里都是多余的
        tint(folderBar, () -> {
            bindIconNow(folderBar.findViewById(R.id.l3_native_sort_icon), ICON_SORT,
                    colorAttr(com.google.android.material.R.attr.colorOnSurfaceVariant));
            sortButton.setRippleColor(stateLayer(colorAttr(
                    com.google.android.material.R.attr.colorOnSurfaceVariant)));
        });

        // 顶栏里的两个 Compose 插槽
        rebuildSlots();
    }

    /** 一条快捷入口。{@code trailingIcon} 为 null 时不显示行尾那颗独立小按钮。 */
    @NonNull
    private View buildEntry(
            @NonNull String iconKey,
            @NonNull String text,
            @Nullable String trailingIconKey,
            @Nullable String trailingDescription,
            @NonNull Consumer<View> onClick,
            @Nullable Consumer<View> onTrailingClick
    ) {
        return buildEntry(iconKey, text, trailingIconKey, trailingDescription, onClick,
                onTrailingClick, false);
    }

    /**
     * 一条快捷入口，{@code tonal} 决定它是 Tonal 还是 Text 形态。
     *
     * <p>两种形态在 M3 Expressive 里几何完全同源：都继承
     * {@code Widget.Material3.Button} + Expressive 基类，行高、圆角状态列表、按压形变
     * 一模一样。{@code Widget.Material3Expressive.Button.TonalButton} 相对 TextButton
     * 只多一条 {@code materialThemeOverlay}，而那一条换的正是
     * {@code colorContainer} / {@code colorOnContainer} 这组颜色。
     *
     * <p>所以这里不复制布局、也不换 {@code style}：颜色本来就必须由运行期调色板显式灌入
     * （XML 里的 {@code ?attr} 解析的是静态主题的 Neko 青绿，跟当前配色对不上），
     * 按 Tonal 的色规范灌一遍，效果与套用 Tonal 样式逐像素一致。
     * Tonal 用 {@code secondaryContainer} / {@code onSecondaryContainer}，
     * Text 用 {@code surfaceContainer} / {@code onSurface}。
     */
    @NonNull
    private View buildEntry(
            @NonNull String iconKey,
            @NonNull String text,
            @Nullable String trailingIconKey,
            @Nullable String trailingDescription,
            @NonNull Consumer<View> onClick,
            @Nullable Consumer<View> onTrailingClick,
            boolean tonal
    ) {
        View row = LayoutInflater.from(getContext())
                .inflate(R.layout.l3_native_home_entry, header, false);
        MaterialButton button = row.findViewById(R.id.l3_native_entry_button);
        TextView label = row.findViewById(R.id.l3_native_entry_text);
        label.setText(text);
        tint(row, () -> {
            int container = colorAttr(tonal
                    ? com.google.android.material.R.attr.colorSecondaryContainer
                    : com.google.android.material.R.attr.colorSurfaceContainer);
            int content = colorAttr(tonal
                    ? com.google.android.material.R.attr.colorOnSecondaryContainer
                    : com.google.android.material.R.attr.colorOnSurface);
            button.setBackgroundTintList(ColorStateList.valueOf(container));
            button.setRippleColor(stateLayer(content));
            label.setTextColor(content);
            bindIconNow(row.findViewById(R.id.l3_native_entry_icon), iconKey, content);
        });
        button.setOnClickListener(v -> onClick.accept(v));

        FrameLayout trailing = row.findViewById(R.id.l3_native_entry_trailing);
        MaterialButton trailingButton = row.findViewById(R.id.l3_native_entry_trailing_button);
        if (trailingIconKey != null) {
            trailing.setVisibility(VISIBLE);
            if (trailingDescription != null) {
                trailingButton.setContentDescription(trailingDescription);
            }
            // Filled：容器是主色、图标与状态层落在 onPrimary 上。
            // 搜索是这一行里的第二个动作，给它主色才分得清「点整行进历史」
            // 和「点这里去搜索」
            tint(trailing, () -> {
                trailingButton.setBackgroundTintList(ColorStateList.valueOf(
                        colorAttr(androidx.appcompat.R.attr.colorPrimary)));
                trailingButton.setRippleColor(stateLayer(colorAttr(
                        com.google.android.material.R.attr.colorOnPrimary)));
                // 图标挂在里面那个 18dp 的位里，不是铺满按钮 ——
                // 后者会把图标撑到 40dp 可见容器那么大，比其余各行的图标粗一圈
                bindIconNow(
                        row.findViewById(R.id.l3_native_entry_trailing_icon),
                        trailingIconKey,
                        colorAttr(com.google.android.material.R.attr.colorOnPrimary));
            });
            if (onTrailingClick != null) {
                trailingButton.setOnClickListener(v -> onTrailingClick.accept(v));
            }
        } else {
            trailing.setVisibility(GONE);
        }
        return row;
    }

    // endregion

    // region 底栏

    private void buildBottom() {
        bottom.removeAllViews();
        dropTintJobsUnder(bottom);

        // 助手选择器：整块交给 Compose
        FrameLayout pickerSlot = new FrameLayout(getContext());
        pickerSlot.setId(R.id.l3_native_home_assistant_slot);
        pickerSlot.setTag(SLOT_ASSISTANT_PICKER);
        bottom.addView(pickerSlot, matchWrap());

        // 一排圆按钮：四颗靠左，spacer 撑开，设置那颗在最右
        View actions = LayoutInflater.from(getContext())
                .inflate(R.layout.l3_native_home_bottom_actions, bottom, false);
        bottom.addView(actions, matchWrap());

        bindActionButton(actions.findViewById(R.id.l3_native_action_assistant),
                R.id.l3_native_action_assistant_icon,
                ICON_ACTION_ASSISTANT,
                R.string.assistant_page_title,
                v -> {
                    if (listener != null) listener.onOpenAssistant(v);
                });

        // 「菜单」那颗：点开是图生入口（原版是 Sparkles 星芒，不是汉堡菜单）
        bindActionButton(actions.findViewById(R.id.l3_native_action_menu),
                R.id.l3_native_action_menu_icon,
                ICON_ACTION_MENU,
                R.string.menu,
                v -> {
                    if (listener != null) listener.onOpenImageGen(v);
                });

        bindActionButton(actions.findViewById(R.id.l3_native_action_favorite),
                R.id.l3_native_action_favorite_icon,
                ICON_ACTION_FAVORITE,
                R.string.favorite_page_title,
                v -> {
                    if (listener != null) listener.onOpenFavorite(v);
                });

        bindActionButton(actions.findViewById(R.id.l3_native_action_stats),
                R.id.l3_native_action_stats_icon,
                ICON_ACTION_STATS,
                R.string.chat_page_stats,
                v -> {
                    if (listener != null) listener.onOpenStats(v);
                });

        bindActionButton(actions.findViewById(R.id.l3_native_action_settings),
                R.id.l3_native_action_settings_icon,
                ICON_ACTION_SETTINGS,
                R.string.settings,
                v -> {
                    if (listener != null) listener.onOpenSettings(v);
                });

        rebuildSlots();
    }

    /**
     * 底栏的一颗圆图标按钮。
     *
     * <p>用 {@link MaterialCardView} 而不是 {@code MaterialButton}：这五颗的图标是
     * HugeIcons（原版 {@code ChatDrawer} 的 {@code DrawerAction} 用的那一套），
     * 而 HugeIcons 的 pathData 是编译后的 {@code ImageVector.Builder} 字节码调用序列，
     * Java 侧取不到；{@code MaterialButton} 的 {@code app:icon} 是 Drawable 槽位，
     * 塞不进子 View。所以留一个 {@link FrameLayout} 图标位，走
     * {@link #bindIconNow} 交给 Compose 画。
     *
     * <p>配色沿用这一排原来的 Filled 配色（`primary` 底 + `onPrimary` 图标），只换图标来源：
     * 形状、尺寸、状态层都跟改造前一致，这次动的是「画什么」，不是「画成什么样」。
     * 底色、描边、涟漪、图标色全部从运行期调色板灌进来 —— 布局里的 {@code ?attr}
     * 解析的是静态 {@code Theme.L3Hub.NativeChat}，那是 Neko 青绿，跟界面对不上。
     *
     * <p>这些动作都登记在 {@link #tint} 上：构造这颗按钮时运行期调色板还没推下来，
     * 当场解析拿到的是静态主题的颜色，之后 {@code setTheme} 也不会再碰它。
     */
    private void bindActionButton(
            @Nullable MaterialCardView card,
            @IdRes int iconViewId,
            @NonNull String iconKey,
            int descriptionRes,
            @NonNull Consumer<View> onClick
    ) {
        if (card == null) return;
        card.setContentDescription(getContext().getString(descriptionRes));
        ViewGroup iconSlot = card.findViewById(iconViewId);
        // 颜色与图标都要能随调色板重跑：构造这颗按钮时运行期调色板还没推下来，
        // 当场解析会拿到静态主题的青绿（Neko 色卡），之后 setTheme 也不会再碰它
        tint(card, () -> {
            card.setCardBackgroundColor(colorAttr(
                    androidx.appcompat.R.attr.colorPrimary));
            card.setStrokeWidth(0);
            card.setRippleColor(stateLayer(colorAttr(
                    com.google.android.material.R.attr.colorOnPrimary)));
            bindIconNow(iconSlot, iconKey, colorAttr(
                    com.google.android.material.R.attr.colorOnPrimary));
        });
        card.setOnClickListener(v -> onClick.accept(v));
    }

    // endregion

    // region 图标与插槽

    /**
     * 挂上窗口后再补一次图标。
     *
     * <p>绑定器通常在建视图时设进来，那一刻容器还没挂窗口，ComposeView 也就还没
     * 开始合成。晚一拍的补挂能兜住这类时序；重复调用是安全的 ——
     * {@link #rebuildIcons()} 每次都先清空容器再挂。
     */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        rebuildIcons();
    }

    /**
     * 侧栏被摘下时把正在跑的 fade through 收掉。
     *
     * <p>{@link ValueAnimator} 自己会跟着窗口走，但这里两个 View 的 alpha / scale
     * 是靠它逐帧改的 —— 半路被摘掉的话它们会停在半透明上，下次挂回来看着像没加载完。
     */
    @Override
    protected void onDetachedFromWindow() {
        cancelTabFade();
        super.onDetachedFromWindow();
    }

    /**
     * 把一个图标位交给 Compose，并登记下来。
     *
     * <p>登记是为了 {@link #setIconBinder} 之后能重挂：绑定器通常在视图建好之后
     * 才设进来，那时这些容器还是空的。
     */
    private void bindIconNow(
            @Nullable ViewGroup container,
            @NonNull String iconKey,
            int tint
    ) {
        if (container == null) return;
        // 同一个容器可能被反复 bind（比如列表滚动），先摘掉旧登记
        for (int i = iconSlots.size() - 1; i >= 0; i--) {
            if (iconSlots.get(i).container == container) iconSlots.remove(i);
        }
        iconSlots.add(new IconSlot(container, iconKey, tint));
        NativeComposeHost.disposeChildren(container);
        if (iconBinder != null) {
            iconBinder.bindIcon(container, iconKey, tint);
        }
    }

    /**
     * 已登记的图标位全部重挂一遍。绑定器换过之后要调。
     *
     * <p>只刷新图标内容，不重建结构 —— 重建会把多选工具条、文件夹选中态
     * 和 Compose 插槽一起换掉。
     */
    private void rebuildIcons() {
        if (iconBinder == null) return;
        // 先摘掉已经不在视图树上的登记：文件夹条重建过、行被回收过都会留下死引用
        for (int i = iconSlots.size() - 1; i >= 0; i--) {
            IconSlot slot = iconSlots.get(i);
            if (!isSlotAlive(slot.container)) {
                iconSlots.remove(i);
                continue;
            }
            NativeComposeHost.disposeChildren(slot.container);
            iconBinder.bindIcon(slot.container, slot.iconKey, slot.tint);
        }
    }

    /**
     * 这个图标位是否还挂在侧边栏自己的视图树上。
     *
     * <p>不能拿 {@link View#isAttachedToWindow()} 判断。绑定器是 {@code AndroidView}
     * 的 factory 里设进来的，那一刻整棵侧边栏还没挂上窗口，所有容器都返回 false ——
     * 一重建就把登记全删了，顶栏、底栏、排序这些一次性的图标位再也补不回来。
     *
     * <p>真正要判断的是「死引用」：容器已经不在本 View 下面（文件夹条重建、
     * 列表行回收）。顺着 parent 往上找到自己就算活着。
     */
    private boolean isSlotAlive(@NonNull View container) {
        ViewParent parent = container.getParent();
        while (parent != null) {
            if (parent == this) return true;
            if (!(parent instanceof View)) return false;
            parent = parent.getParent();
        }
        return false;
    }

    /**
     * 把标记了 slot 的容器交给 Compose。
     *
     * <p>每次都先清空容器：这个方法会在 {@link #setSlotBinder} 与
     * {@link #rebuildIcons} 里各调一次，不清就会挂两份 ComposeView 上去，
     * 叠在一起还会抢触摸。
     */
    private void rebuildSlots() {
        if (slotBinder == null) return;
        if (avatarSlot != null) {
            NativeComposeHost.disposeChildren(avatarSlot);
            slotBinder.bindSlot(avatarSlot, SLOT_USER_AVATAR);
            // 头像本体是 Compose 的 UIAvatar，它的 Surface 自带 onClick、会吃掉触摸 ——
            // 不铺一层转发，点头像那一片就点不开卡片了（整卡可点的语义会在这里断掉）。
            shieldAvatar();
        }
        if (updateCardSlot instanceof ViewGroup) {
            NativeComposeHost.disposeChildren((ViewGroup) updateCardSlot);
            slotBinder.bindSlot((ViewGroup) updateCardSlot, SLOT_UPDATE_CARD);
        }
        if (backupCardSlot instanceof ViewGroup) {
            NativeComposeHost.disposeChildren((ViewGroup) backupCardSlot);
            slotBinder.bindSlot((ViewGroup) backupCardSlot, SLOT_BACKUP_CARD);
        }
        View picker = bottom.findViewById(R.id.l3_native_home_assistant_slot);
        if (picker instanceof ViewGroup) {
            NativeComposeHost.disposeChildren((ViewGroup) picker);
            slotBinder.bindSlot((ViewGroup) picker, SLOT_ASSISTANT_PICKER);
        }
    }

    /**
     * 在头像上盖一层透明的点击转发。
     *
     * <p>{@code UIAvatar} 是 Compose 的 Surface + onClick，触摸会被它自己吃掉；
     * 而侧栏这张卡是「整卡可点」—— 头像那一片要是漏了，用户点上去会以为卡坏了。
     * 所以盖一层：透明、可点、把点击交给卡片本体。换头像在弹层里做，不在这里。
     *
     * <p>每次 {@link #rebuildSlots()} 之后都要补一次：它会清空容器，连带把这一层也清掉。
     */
    private void shieldAvatar() {
        if (avatarSlot == null) return;
        View shield = new View(getContext());
        shield.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        shield.setClickable(true);
        shield.setFocusable(false);
        shield.setOnClickListener(v -> {
            if (userCard != null) userCard.performClick();
        });
        avatarSlot.addView(shield);
    }

    // endregion

    // region 小工具

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /**
     * 快捷入口那一行的外边距。
     *
     * <p>三行必须完全等距，否则「聊天历史」那行看着比下面两行缩进一点。
     * 横向 8dp 在这里统一给 —— XML 里的 {@code layout_marginHorizontal} 会被这个
     * LayoutParams 覆盖掉，写在那里是不生效的（entry 布局里的卡片因此写 0dp）。
     * 纵向 4dp 是行距。
     */
    private LinearLayout.LayoutParams entryLp() {
        LinearLayout.LayoutParams lp = matchWrap();
        int horizontal = dp(8);
        lp.setMarginStart(horizontal);
        lp.setMarginEnd(horizontal);
        lp.topMargin = dp(4);
        return lp;
    }

    /** M3 的状态层：把颜色压到 12% 透明度当涟漪，跟 Compose 那边的 stateLayer 对齐。 */
    private ColorStateList stateLayer(int color) {
        return ColorStateList.valueOf((color & 0x00FFFFFF) | 0x1F000000);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int colorAttr(int attr) {
        TypedValue value = new TypedValue();
        int fallback = Color.GRAY;
        if (getContext().getTheme().resolveAttribute(attr, value, true)) {
            if (value.resourceId != 0) {
                fallback = ContextCompat.getColor(getContext(), value.resourceId);
            } else {
                fallback = value.data;
            }
        }
        // 优先取运行期调色板：静态主题那套是 baseline 紫灰，和界面其余部分对不上
        NativeChatTheme current = theme;
        return current != null ? current.colorFor(attr, fallback) : fallback;
    }

    // endregion

    /** 适配器上的交互转给 {@link Listener}。 */
    private final class AdapterBridge implements NativeHomeAdapter.Listener {

        @Override
        public void onConversationClick(@NonNull String conversationId, @NonNull View rowView) {
            // 会话点击由桥接层导航，这里没有对应项 —— 交给 listener 的 onOpenHistory 不对，
            // 所以走单独一条路径：桥接层把「进会话」接在 adapter 之外
            if (conversationClickListener != null) {
                conversationClickListener.onConversationClick(conversationId, rowView);
            }
        }

        @Override
        public void onConversationLongClick(
                @NonNull View rowView,
                @NonNull HomeRow row
        ) {
            if (conversationClickListener != null) {
                conversationClickListener.onConversationLongClick(rowView, row);
            }
        }

        @Override
        public void onConversationToggle(@NonNull String conversationId, boolean checked) {
            if (conversationClickListener != null) {
                conversationClickListener.onConversationToggle(conversationId, checked);
            }
        }

        @Override
        public void onHeaderClick(@NonNull HomeRow row) {
            if (conversationClickListener != null) {
                conversationClickListener.onHeaderClick(row);
            }
        }

        /**
         * 「查看更多」：就地展开当前 Tab，不绕到桥接层。
         *
         * <p>完整行一直在 {@link #tabRows} 里，展开只是把裁剪关掉重推一次 ——
         * 不需要向 Kotlin 再要一遍数据，也不会因此触发一次仓库查询。
         */
        @Override
        public void onExpandAll() {
            TabList tab = visibleTab;
            if (tab == null) return;
            if (!expandedTabs.add(tab.key)) return;
            // 展开后要整段重推：source 那一份没变，直接 submit 会被引用比挡回去
            tab.forceSubmit();
        }

        @Override
        public void onFolderHeaderLongClick(
                @NonNull View rowView,
                @NonNull HomeRow row
        ) {
            if (conversationClickListener != null) {
                conversationClickListener.onFolderHeaderLongClick(rowView, row);
            }
        }

        @Override
        public void bindIcon(
                @NonNull ViewGroup container,
                @NonNull String iconKey,
                int tint
        ) {
            if (iconBinder != null) iconBinder.bindIcon(container, iconKey, tint);
        }
    }

    /**
     * 会话列表那一层的事件。
     *
     * <p>单独开一个接口而不是塞进 {@link Listener}：列表里的事件带着行与 View，
     * 与顶栏底栏那些「开某个页面」的导航事件不是一类。
     */
    public interface ConversationListListener {
        /**
         * 点了一条会话。
         *
         * @param rowView 那一行本身，容器变换拿它当起点
         */
        void onConversationClick(@NonNull String conversationId, @NonNull View rowView);
        void onConversationLongClick(@NonNull View rowView, @NonNull HomeRow row);
        /** 多选态下点一条会话 —— 切换勾选，不导航。 */
        void onConversationToggle(@NonNull String conversationId, boolean checked);
        void onHeaderClick(@NonNull HomeRow row);
        void onFolderHeaderLongClick(@NonNull View rowView, @NonNull HomeRow row);
    }

    @Nullable private ConversationListListener conversationClickListener;

    public void setConversationListListener(@Nullable ConversationListListener l) {
        this.conversationClickListener = l;
    }

    /** 把字符串转 UUID 的口子，给桥接层用。 */
    @Nullable
    public static UUID toUuid(@Nullable String raw) {
        if (raw == null) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}

package me.rerere.rikkahub.ui.views.chat;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.transition.Transition;
import androidx.transition.TransitionManager;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.shape.CornerFamily;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.google.android.material.transition.MaterialContainerTransform;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import me.rerere.rikkahub.R;

/**
 * 公用选择菜单：点击某个按钮，在原地长出一张选择卡。
 *
 * <p>展开 / 收起走 {@link MaterialContainerTransform}：从触发按钮那一小块，
 * 原地长成整张菜单卡。不是淡入淡出，也不是缩放 —— 容器变换的起点是按钮的屏幕矩形，
 * 所以看起来是「这个按钮变大了」，而不是「旁边冒出一张卡」。
 *
 * <p>{@link PopupWindow} 铺满窗口。透明背景层接收菜单外的点击，占位 View 提供锚点矩形，
 * 可滚动区域容纳各组菜单卡。容器变换绘制在弹层根的 overlay 上。
 *
 * <p>为什么不用 M3 的 {@code DropdownMenu}：它内部的进出场是
 * {@code DropdownMenuContent} 里写死的 scale + alpha（{@code ExpandedScaleTarget} /
 * {@code ClosedScaleTarget}），没有参数可以覆盖，也拿不到它内部那两个 View。
 *
 * <p>边缘避让复用 M3 的规则（{@code DropdownMenuPositionProvider}）：
 * 优先在按钮下方展开，放不下就翻到上方；水平方向超界就向内收，同时保持与按钮的边对齐。
 *
 * <p>用法：
 * <pre>{@code
 * NativeSelectMenu menu = new NativeSelectMenu(context);
 * menu.addHeader("会话文件夹");
 * menu.addItem("未归类", null, true, () -> ...);
 * menu.addItem("工作", folderIcon, false, () -> ...);
 * menu.addDivider();
 * menu.addItem("新建文件夹", addIcon, false, () -> ...);
 * menu.show(anchorView);
 * }</pre>
 */
public final class NativeSelectMenu {

    /**
     * 往菜单项的图标位里填东西。
     *
     * <p>抽成接口而不是直接 import {@code ComposeView}：这个类要保持纯 View，
     * 不依赖 Compose 运行时，方便单独预览和测试。
     *
     * <p>为什么需要它：菜单项的图标在调用方是 Compose 的 {@code ImageVector}
     * （HugeIcons），Java 侧拿不到 pathData —— 那些图标是编译后的
     * {@code ImageVector.Builder} 字节码调用序列，不是资源文件。
     * 所以图标交给 Compose 渲染，容器与动画归 Java。
     */
    public interface IconBinder {
        /**
         * 这一项有没有图标。没有就不占位，文字直接靠左 ——
         * 否则空槽会留下 20dp + 12dp 的空白。
         *
         * @param index 第几项（按 {@link #addItem} 的添加顺序，不含 header 与 divider）
         */
        boolean hasIcon(int index);

        /**
         * @param container 目标容器（菜单项里那个 20dp 的图标位）
         * @param index     第几项（按 {@link #addItem} 的添加顺序，不含 header 与 divider）
         * @param tint      图标着色。危险项是 error 色，其余是 onSurfaceVariant
         */
        void bindIcon(@NonNull ViewGroup container, int index, int tint);
    }

    /** 菜单里的一行。分组标题与分隔线也用它表示，{@code kind} 区分。 */
    public static final class Item {
        public enum Kind { ENTRY, HEADER, DIVIDER }

        public final Kind kind;
        @Nullable public final String label;
        /** 第二行小字。null 表示单行项。 */
        @Nullable public final String subtitle;
        @Nullable public final Integer iconRes;
        public final boolean selected;
        public final boolean enabled;
        public final boolean destructive;
        @Nullable public final Runnable action;
        /** 长按时的动作。null 表示不支持长按。 */
        @Nullable public final Runnable longAction;
        /** 属于第几组。同组的项连成一张卡。 */
        public final int groupIndex;
        /** 第几项（只数 ENTRY），给 {@link IconBinder} 用。 */
        public final int entryIndex;

        private Item(
                @NonNull Kind kind,
                @Nullable String label,
                @Nullable String subtitle,
                @Nullable Integer iconRes,
                boolean selected,
                boolean enabled,
                boolean destructive,
                @Nullable Runnable action,
                @Nullable Runnable longAction,
                int groupIndex,
                int entryIndex
        ) {
            this.kind = kind;
            this.label = label;
            this.subtitle = subtitle;
            this.iconRes = iconRes;
            this.selected = selected;
            this.enabled = enabled;
            this.destructive = destructive;
            this.action = action;
            this.longAction = longAction;
            this.groupIndex = groupIndex;
            this.entryIndex = entryIndex;
        }
    }

    private static final int MIN_WIDTH_DP = 200;
    private static final int MAX_WIDTH_DP = 320;
    /** 与屏幕边缘的最小距离。M3 的菜单也用 8dp 这个档。 */
    private static final int EDGE_MARGIN_DP = 8;
    /**
     * 展开时整组卡片从透明淡回来的时长。
     *
     * <p>展开那一帧整组被压成 0，挡住「变换还没接管」那一帧的实心闪现；
     * 等变换接管后再淡回来。比容器变换短，收尾时不会拖在动画后面。
     */
    private static final int GROUPS_FADE_MS = 120;
    /** 淡回来的兜底余量：变换没跑起来时也得有个尽头，不能让菜单一直透明着。 */
    private static final int REVEAL_FALLBACK_MS = 64;
    /**
     * 收起时若容器变换接不上（没有起点矩形、动效关掉、或变换没生成），退化成整组淡出的时长。
     *
     * <p>没有这一步就只能硬切 —— 菜单在下一帧直接不见，观感是「啪」一下。
     * 淡出至少把「这一张卡正在退场」讲完。
     */
    private static final int CLOSE_FADE_MS = 120;

    private final Context context;
    private final List<Item> items = new ArrayList<>();
    /** 当前分组序号，{@link #startGroup()} 递增。 */
    private int currentGroup;

    @Nullable
    private PopupWindow popup;
    private boolean closing;
    /** 关闭时要不要回调 {@code onDismiss}。宿主主动关时为 false。 */
    private boolean notifyOnDismiss = true;
    @Nullable
    private Runnable pendingAction;
    @Nullable
    private PopupWindow.OnDismissListener dismissListener;
    @Nullable
    private IconBinder iconBinder;
    @Nullable
    private NativeChatTheme theme;
    private int transformDurationMillis = 300;
    private boolean animationsEffective = true;

    public NativeSelectMenu(@NonNull Context context) {
        this.context = context;
    }

    /**
     * 运行期调色板。菜单是用静态的 {@code Theme.L3Hub.NativeChat} inflate 的，
     * 那套是 Neko 的青绿色卡；不接这一份，菜单配色就跟界面其余部分对不上。
     *
     * <p>菜单**开着**的时候换调色板（用户在设置里切主题、系统进夜间模式）要重刷一遍：
     * {@link #colorAttr} 是现读的，但已经渲染出来的 View 不会自己回去重读。
     * 重刷的做法是把内容整块重建一次 —— 逐项改颜色要覆盖卡片、分隔线、标题、
     * 主标题、副标题、图标、对勾七处，漏一处就是一块不对的颜色。
     */
    public void setTheme(@Nullable NativeChatTheme theme) {
        boolean changed = this.theme != theme;
        this.theme = theme;
        if (!changed || !isShowing()) return;
        PopupWindow shown = popup;
        if (shown == null) return;
        // 重建内容：与 show() 里那一段同一条路径（先清空、再按 items 重铺）。
        // 不动位置与可见性 —— 用户正看着这张菜单，不该跳一下
        FrameLayout root = (FrameLayout) shown.getContentView();
        LinearLayout groups = root.findViewById(R.id.l3_native_select_groups);
        MaterialCardView firstCard = root.findViewById(R.id.l3_native_select_card);
        // 先把第二组起的那几张卡摘掉（首卡留在 XML 里的位置上）
        for (int i = groups.getChildCount() - 1; i >= 1; i--) {
            groups.removeViewAt(i);
        }
        LinearLayout itemContainer = firstCard.findViewById(R.id.l3_native_select_items);
        itemContainer.removeAllViews();
        bindItems(groups, firstCard, action -> dismissWithAnimation(shown, action));
    }

    /** 菜单自行关闭（点选、点外部或系统返回）时通知宿主。 */
    public void setOnDismissListener(@Nullable PopupWindow.OnDismissListener listener) {
        dismissListener = listener;
    }

    public void setIconBinder(@Nullable IconBinder binder) {
        iconBinder = binder;
    }

    /** 系统关掉动画时直接切。 */
    public void setAnimationsEnabled(boolean enabled) {
        animationsEffective = enabled;
    }

    /**
     * 容器变换时长。
     *
     * <p>调用方从 Compose 的「动画速度」档位读出来传进来 —— 这个类读不到
     * {@code MaterialTheme.motionScheme}。
     */
    public void setTransformDuration(int millis) {
        transformDurationMillis = Math.max(1, millis);
    }

    /** 清空已加的项。桥接层在每次展开前重建内容时调用。 */
    public NativeSelectMenu clearItems() {
        items.clear();
        currentGroup = 0;
        return this;
    }

    /** 加一个可选中的项。{@code selected} 决定右侧是否打勾。 */
    public NativeSelectMenu addItem(
            @NonNull String label,
            @Nullable Integer iconRes,
            boolean selected,
            @Nullable Runnable action
    ) {
        return addItem(label, iconRes, selected, true, false, action);
    }

    /**
     * 加一个项，带禁用与危险色。
     *
     * @param enabled     false 时置灰且不可点
     * @param destructive true 时文字与图标用 error 色（删除这类不可逆操作）
     */
    public NativeSelectMenu addItem(
            @NonNull String label,
            @Nullable Integer iconRes,
            boolean selected,
            boolean enabled,
            boolean destructive,
            @Nullable Runnable action
    ) {
        return addItem(label, null, iconRes, selected, enabled, destructive, action, null);
    }

    /**
     * 加一个双行项：标题 + 副标题。
     *
     * <p>{@code longAction} 非空时支持长按 —— 快捷消息菜单用的就是这种：
     * 短按追加到输入框，长按替换输入框内容。
     */
    public NativeSelectMenu addItem(
            @NonNull String label,
            @Nullable String subtitle,
            @Nullable Integer iconRes,
            boolean selected,
            boolean enabled,
            boolean destructive,
            @Nullable Runnable action,
            @Nullable Runnable longAction
    ) {
        items.add(new Item(
                Item.Kind.ENTRY,
                label,
                subtitle,
                iconRes,
                selected,
                enabled,
                destructive,
                action,
                longAction,
                currentGroup,
                nextEntryIndex()
        ));
        return this;
    }

    /**
     * 加一条分隔线。
     *
     * <p>用于把破坏性操作与普通项隔开；与 {@link #startGroup()} 的区别是它不出新卡片，
     * 只在同一张卡里画一条细线。
     */
    public NativeSelectMenu addDivider() {
        items.add(new Item(
                Item.Kind.DIVIDER, null, null, null, false, true, false, null, null,
                currentGroup, -1));
        return this;
    }

    /** 加一个分组标题：不可点、字号更小。 */
    public NativeSelectMenu addHeader(@NonNull String label) {
        items.add(new Item(
                Item.Kind.HEADER, label, null, null, false, true, false, null, null,
                currentGroup, -1));
        return this;
    }

    /**
     * 起一个新分组。之后的项会放进另一张卡，与上一组之间留 2dp 空隙。
     *
     * <p>对应 M3 的 {@code DropdownMenuGroup}：把删除这类破坏性操作单独隔开，避免误触。
     * 每组的圆角按位置算（首组上圆下平、末组上平下圆、中间四角小）。
     */
    public NativeSelectMenu startGroup() {
        currentGroup++;
        return this;
    }

    private int nextEntryIndex() {
        int entryIndex = 0;
        for (Item existing : items) {
            if (existing.kind == Item.Kind.ENTRY) entryIndex++;
        }
        return entryIndex;
    }

    public boolean isShowing() {
        return popup != null && popup.isShowing();
    }

    /**
     * 按触发位置的窗口矩形展开。{@code windowAnchor} 提供宿主窗口的 token 和坐标系，
     * 可以传已经 attach 的 Compose LocalView。没有有效矩形时在安全区域左上显示。
     */
    public void show(@Nullable Rect anchorBounds, @NonNull View windowAnchor) {
        View hostRoot = windowAnchor.getRootView();
        if (popup != null || items.isEmpty() || hostRoot.getWindowToken() == null) return;
        Rect anchor = anchorBounds != null && !anchorBounds.isEmpty() ? new Rect(anchorBounds) : null;
        FrameLayout root = (FrameLayout) LayoutInflater.from(context)
                .inflate(R.layout.l3_native_select_menu, null);
        View backdrop = root.findViewById(R.id.l3_native_select_backdrop);
        View placeholder = root.findViewById(R.id.l3_native_select_anchor);
        ScrollView viewport = root.findViewById(R.id.l3_native_select_viewport);
        LinearLayout groups = root.findViewById(R.id.l3_native_select_groups);
        MaterialCardView firstCard = root.findViewById(R.id.l3_native_select_card);

        PopupWindow shown = new PopupWindow(
                root, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                true // 让弹层窗口先处理系统返回
        );
        // 点击全屏弹层内的空白处由 backdrop 接收。保留窗口外事件用于弹层被系统裁剪的情形。
        shown.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        shown.setOutsideTouchable(true);
        shown.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        shown.setAnimationStyle(0);
        shown.setOnDismissListener(() -> onDismissed(shown));
        backdrop.setOnClickListener(v -> dismissWithAnimation(shown, null));
        bindItems(groups, firstCard, action -> dismissWithAnimation(shown, action));

        shown.showAtLocation(hostRoot, Gravity.TOP | Gravity.LEFT, 0, 0);
        popup = shown;
        OneShotPreDrawListener.add(root, () -> {
            if (popup != shown || closing) return;
            int[] popupScreen = new int[2];
            root.getLocationOnScreen(popupScreen);
            if (anchor != null) {
                int[] hostScreen = new int[2];
                int[] hostWindow = new int[2];
                hostRoot.getLocationOnScreen(hostScreen);
                hostRoot.getLocationInWindow(hostWindow);
                anchor.offset(
                        hostScreen[0] - hostWindow[0] - popupScreen[0],
                        hostScreen[1] - hostWindow[1] - popupScreen[1]);
                place(placeholder, anchor.left, anchor.top, anchor.width(), anchor.height());
            }
            Rect safe = safeBoundsInLayer(hostRoot, root, popupScreen);
            if (safe.isEmpty()) {
                shown.dismiss();
                return;
            }
            Rect bounds = menuBounds(groups, safe, anchor, false, false);
            place(viewport, bounds.left, bounds.top, bounds.width(), bounds.height());

            // LayoutParams 生效后才定位；容器变换的终点也要等这一帧的布局。
            OneShotPreDrawListener.add(root, () -> {
                if (popup != shown || closing) return;
                viewport.setVisibility(View.VISIBLE);
                boolean animated = anchor != null
                        && placeholder.getWidth() > 0 && placeholder.getHeight() > 0
                        && canTransform(viewport);
                if (!animated) {
                    firstCard.setVisibility(View.VISIBLE);
                    return;
                }
                // 这一帧先整组压成透明，别让菜单露出来。
                // beginDelayedTransition 只在这一刻同步捕获了起点；终点捕获、overlay 挂载、
                // 两端 alpha 归零都要等到下一帧的 pre-draw。这一帧若照常绘制，
                // 会先整张实心闪一下，下一帧再缩回锚点重新长一遍 —— 那一下就是闪烁。
                // 压暗的是整组容器而不是首卡：变换直接把首卡画到根的 overlay 上
                // （endView.draw），不经过父级 alpha，所以压暗只挡住「真身」，动画照常。
                groups.setAlpha(0f);
                firstCard.setVisibility(View.VISIBLE);
                beginTransform(root, placeholder, firstCard, true);
                // 这个监听登记在变换之后，下一帧排在它后面跑：那时变换已经接管首卡
                // （drawable 挂上 overlay、真身 alpha 归零），把整组放回来正好接上，
                // 首卡由变换负责长大，不会重复画出两张。
                OneShotPreDrawListener.add(root, () -> fadeGroupsIn(groups, shown));
                // 兜底：万一变换没登记上、或者上面那个 pre-draw 因为别的原因错过了，
                // 整组会一直透明着。到点无条件放回来一次。
                root.postDelayed(() -> fadeGroupsIn(groups, shown),
                        transformDurationMillis + REVEAL_FALLBACK_MS);
            });
        });
    }

    /** 以某个 View 的窗口矩形为起点展开。非 Compose 场景用。 */
    public void show(@NonNull View anchor) {
        int[] location = new int[2];
        anchor.getLocationInWindow(location);
        show(new Rect(
                location[0],
                location[1],
                location[0] + anchor.getWidth(),
                location[1] + anchor.getHeight()
        ), anchor);
    }

    /**
     * 立刻关掉，不播收起动画、不回调。
     *
     * <p>用在「宿主离开组合」这类场合：那一帧视图都要拆了，动画没有意义。
     * 想按用户的动作收起（点外面、选了某项、宿主把显隐开关拨回 false），
     * 用 {@link #dismissAnimated()}。
     */
    public void dismiss() {
        PopupWindow shown = popup;
        if (shown == null) return;
        shown.setOnDismissListener(null);
        shown.dismiss();
        resetPopup();
    }

    /**
     * 播收起动画再关。
     *
     * <p>给宿主用：{@code expanded} 从 true 拨回 false 时，观感应当是
     * 「这张卡缩回它长出来的那一行」，与展开对称。原来的 {@link #dismiss()} 是硬关 ——
     * 只有点遮罩、点菜单项、系统返回这三条内部路径才走动画，
     * 所以从 Compose 侧拨开关关掉时永远是「啪」一下没了。
     *
     * <p>不回调 {@code onDismiss}：是宿主让它关的，宿主自己已经知道，
     * 再回调一次只会让状态来回绕。
     */
    public void dismissAnimated() {
        PopupWindow shown = popup;
        if (shown == null) return;
        notifyOnDismiss = false;
        dismissWithAnimation(shown, null);
    }

    // region 内部

    @NonNull
    static Rect safeBoundsInLayer(
            @NonNull View hostRoot, @NonNull View layer, @NonNull int[] layerScreen
    ) {
        Rect safe = new Rect();
        WindowInsetsCompat windowInsets = ViewCompat.getRootWindowInsets(hostRoot);
        if (windowInsets != null) {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            int[] hostScreen = new int[2];
            hostRoot.getLocationOnScreen(hostScreen);
            safe.set(hostScreen[0] + insets.left, hostScreen[1] + insets.top,
                    hostScreen[0] + hostRoot.getWidth() - insets.right,
                    hostScreen[1] + hostRoot.getHeight() - insets.bottom);
        } else {
            hostRoot.getWindowVisibleDisplayFrame(safe);
        }
        safe.offset(-layerScreen[0], -layerScreen[1]);
        // 弹层可能已由系统栏或分屏窗口裁过，取交集，避免在弹层上再扣一次 insets。
        if (!safe.intersect(0, 0, layer.getWidth(), layer.getHeight())) safe.setEmpty();
        return safe;
    }

    @NonNull
    Rect menuBounds(
            @NonNull LinearLayout groups, @NonNull Rect safe, @Nullable Rect anchor,
            boolean alignRight, boolean preferAbove
    ) {
        int margin = dp(EDGE_MARGIN_DP);
        safe.inset(Math.min(margin, (safe.width() - 1) / 2),
                Math.min(margin, (safe.height() - 1) / 2));
        int anchorWidth = anchor != null ? anchor.width() : 0;
        int width = Math.min(safe.width(), Math.max(dp(MIN_WIDTH_DP),
                Math.min(anchorWidth, dp(MAX_WIDTH_DP))));
        groups.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = Math.min(safe.height(), groups.getMeasuredHeight());
        int x = safe.left;
        int y = safe.top;
        if (anchor != null) {
            int left = alignRight ? anchor.right - width : anchor.left;
            x = Math.max(safe.left, Math.min(left, safe.right - width));
            int top = Math.max(safe.top, Math.min(anchor.top, safe.bottom));
            int bottom = Math.max(safe.top, Math.min(anchor.bottom, safe.bottom));
            int above = top - safe.top;
            int below = safe.bottom - bottom;
            if (preferAbove && height <= above) {
                y = top - height;
            } else if (height <= below) {
                y = bottom;
            } else if (height <= above) {
                y = top - height;
            } else if (Math.max(above, below) < dp(48)) {
                // 两侧都放不下一项时允许盖住锚点，给可滚动区域留足高度。
                y = Math.min(bottom, safe.bottom - height);
            } else {
                boolean chooseAbove = preferAbove ? above >= below : above > below;
                if (chooseAbove) {
                    height = above;
                    y = top - height;
                } else {
                    height = below;
                    y = bottom;
                }
            }
        }
        return new Rect(x, y, x + width, y + height);
    }

    static void place(@NonNull View view, int left, int top, int width, int height) {
        // 实体边距使用物理坐标，让 FrameLayout 重排时仍把触摸区域摆在原处。
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, height,
                Gravity.LEFT | Gravity.TOP);
        lp.leftMargin = left;
        lp.topMargin = top;
        view.setLayoutParams(lp);
    }

    private boolean canTransform(@NonNull ScrollView viewport) {
        // 变换会把卡绘制到根的 overlay，长菜单不能借此绕过滚动区域的裁剪。
        return animationsEffective && viewport.isShown()
                && viewport.getChildAt(0).getHeight() <= viewport.getHeight();
    }

    /**
     * 把展开时压成透明的整组卡片淡回来。
     *
     * <p>只在展开那一刻用：那一帧整组被压成 0，挡住「变换还没接管」时菜单的实心闪现；
     * 等变换接管后再淡回来。首张卡由变换绘制，不受这个 alpha 影响。
     */
    private void fadeGroupsIn(@NonNull View groups, @NonNull PopupWindow shown) {
        // 已经在收起了就别再往回淡：那条兜底 postDelayed 会排在收起之后，
        // 不挡的话第二组起的卡片会在收起动画中途重新冒出来
        if (popup != shown || closing || groups.getAlpha() >= 1f) return;
        groups.animate().cancel();
        groups.animate().alpha(1f).setDuration(GROUPS_FADE_MS).start();
    }

    private void beginTransform(
            @NonNull FrameLayout root, @NonNull View start, @NonNull View end, boolean opening
    ) {
        beginTransform(root, start, end, opening, null);
    }

    /**
     * 起一个容器变换。
     *
     * @param listener 需要在变换起跑那一刻做事的调用方带进来（收起时要把整组真身藏掉）。
     *                 M3 的 {@code MaterialContainerTransform} 自己会在 {@code createAnimator}
     *                 里挂一个 listener 去 {@code setAlpha(0)} 两侧视图；那个 listener 比这里的
     *                 晚注册，所以本方法带进来的 listener 先跑 —— 不能在它里面读
     *                 {@code startView.getAlpha()}，那一帧还没被归零
     */
    private void beginTransform(
            @NonNull FrameLayout root,
            @NonNull View start,
            @NonNull View end,
            boolean opening,
            @Nullable Transition.TransitionListener listener
    ) {
        MaterialContainerTransform transform = new MaterialContainerTransform(context, opening);
        transform.setStartView(start);
        transform.setEndView(end);
        transform.addTarget(end);
        transform.setScrimColor(Color.TRANSPARENT);
        transform.setDrawingViewId(root.getId());
        // 变换自己会照着 endView 的 elevation 给这块 drawable 画一层阴影
        // （Android 9+ 默认开）。卡片那边 cardElevation 是 3dp，于是形状边缘就多了
        // 一圈深色 —— 看起来像描边，收起时也一并被带出来。
        // 阴影由卡片本体在变换结束后自己画，这里只画填充
        transform.setElevationShadowEnabled(false);
        transform.setDuration(transformDurationMillis);
        if (listener != null) transform.addListener(listener);
        TransitionManager.beginDelayedTransition(root, transform);
        // beginDelayedTransition 只往 ViewTreeObserver 挂了个 pre-draw 监听，
        // 它自己不会申请下一帧：这一帧没有别的绘制请求时，pre-draw 就不来，
        // 变换永远不启动，等 postDelayed 到点直接 dismiss —— 看起来就是硬切。
        // 展开那边碰巧有 place() / setVisibility() 的布局请求兜着，收起这边没有。
        // 显式踢一帧，两边的起点才是同一个
        root.invalidate();
    }

    /** The chat FAB has one scrollable card; reuse the selection menu's row renderer. */
    void bindRows(@NonNull LinearLayout container, @NonNull Consumer<Runnable> selectAction) {
        for (Item item : items) addItemView(container, item, selectAction);
    }

    private void bindItems(
            @NonNull LinearLayout groupsContainer, @NonNull MaterialCardView firstCard,
            @NonNull Consumer<Runnable> selectAction
    ) {
        LinearLayout itemContainer = firstCard.findViewById(R.id.l3_native_select_items);

        // 按 groupIndex 切成若干段，每段一张卡
        List<List<Item>> groups = new ArrayList<>();
        for (Item item : items) {
            while (groups.size() <= item.groupIndex) {
                groups.add(new ArrayList<>());
            }
            groups.get(item.groupIndex).add(item);
        }

        // 第一张卡的圆角也要按组数算：只有一组时四角 16dp，
        // 多组时它是首组（上 16、下 8）。XML 里写死的 16dp 只适用于单组
        applyGroupCorners(firstCard, 0, groups.size());
        // 首卡是从 XML inflate 的，底色与描边在那边写的是 ?attr ——
        // 那走静态的 Theme.L3Hub.NativeChat（Neko 的青绿色卡）。
        // 第二组起是 createGroupContainer 现建的、已走 colorAttr，
        // 只有首卡漏了，会变成「首卡绿、其余组正常」
        applyCardColors(firstCard);

        for (int g = 0; g < groups.size(); g++) {
            LinearLayout container = g == 0 ? itemContainer
                    : createGroupContainer(groupsContainer, g, groups.size());
            for (Item item : groups.get(g)) {
                addItemView(container, item, selectAction);
            }
        }
    }

    /**
     * 第一组之后的分组：新建一张卡插到 groups 容器里，与前一组留 2dp。
     *
     * <p>圆角按 M3 的 {@code MenuDefaults.groupShape} 规则：
     * 只有一组时四角 16dp；首组上 16 下 8；末组上 8 下 16；中间四角 8。
     */
    @NonNull
    private LinearLayout createGroupContainer(
            @NonNull LinearLayout groupsContainer, int groupIndex, int groupCount
    ) {
        MaterialCardView groupCard = new MaterialCardView(context);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = dp(2);
        groupCard.setLayoutParams(cardLp);
        applyCardColors(groupCard);
        applyGroupCorners(groupCard, groupIndex, groupCount);

        LinearLayout inner = new LinearLayout(context);
        inner.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(6);
        inner.setPadding(0, pad, 0, pad);
        groupCard.addView(inner, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        groupsContainer.addView(groupCard);
        return inner;
    }

    /**
     * 按 M3 的 {@code MenuDefaults.groupShape} 设四角圆角。
     *
     * <p>不能只用 {@code setRadius()} —— 那是四角同值，而 M3 的分组规则是
     * 「朝外的一侧圆角大、朝内的一侧小」：
     * <ul>
     *   <li>只有一组：四角 16dp（{@code CornerValueLarge}）</li>
     *   <li>首组：上 16、下 8（{@code CornerValueSmall}）</li>
     *   <li>中间组：四角 8</li>
     *   <li>末组：上 8、下 16</li>
     * </ul>
     */
    /**
     * 一张分组卡的底色、高度与描边。
     *
     * <p>首卡是从 XML inflate 的，那几处写的是 {@code ?attr}，解析出来是静态主题的
     * 青绿色卡；第二组起是 {@link #createGroupContainer} 现建的。两边都走这一个方法，
     * 才不会出现「首卡绿、其余组正常」。
     *
     * <p>不描边也不抬 elevation：{@link MaterialContainerTransform} 画出来的形状只有
     * 填充色，描边是卡片自己沿着轮廓内侧描的一圈 —— 两边一叠，展开的最后几帧和收起的
     * 头几帧就能看到那圈线浮在变换的形状外面。阴影同理：它为 0 时卡片矩形与变换的
     * 矩形才逐像素对齐，不会在边缘露出一圈深色。
     *
     * <p>层次靠容器色差（{@code colorSurfaceContainer} 对侧栏的
     * {@code surfaceContainerLow}）表达，不靠投影。
     */
    private void applyCardColors(@NonNull MaterialCardView card) {
        card.setCardBackgroundColor(colorAttr(
                com.google.android.material.R.attr.colorSurfaceContainer));
        card.setCardElevation(0);
        card.setStrokeWidth(0);
    }

    private void applyGroupCorners(
            @NonNull MaterialCardView target,
            int index,
            int count
    ) {
        float large = dp(16);
        float small = dp(8);

        float top;
        float bottom;
        if (count <= 1) {
            top = large;
            bottom = large;
        } else if (index == 0) {
            top = large;
            bottom = small;
        } else if (index == count - 1) {
            top = small;
            bottom = large;
        } else {
            top = small;
            bottom = small;
        }

        ShapeAppearanceModel model = target.getShapeAppearanceModel()
                .toBuilder()
                .setTopLeftCorner(CornerFamily.ROUNDED, top)
                .setTopRightCorner(CornerFamily.ROUNDED, top)
                .setBottomLeftCorner(CornerFamily.ROUNDED, bottom)
                .setBottomRightCorner(CornerFamily.ROUNDED, bottom)
                .build();
        target.setShapeAppearanceModel(model);
    }

    /** 往某个分组里放一项。 */
    private void addItemView(
            @NonNull LinearLayout container,
            @NonNull Item item,
            @NonNull Consumer<Runnable> selectAction
    ) {
        switch (item.kind) {
            case DIVIDER: {
                View divider = new View(context);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
                lp.topMargin = dp(6);
                lp.bottomMargin = dp(6);
                divider.setLayoutParams(lp);
                divider.setBackgroundColor(colorAttr(
                        com.google.android.material.R.attr.colorOutlineVariant));
                container.addView(divider);
                break;
            }
            case HEADER: {
                TextView header = new TextView(context);
                header.setText(item.label);
                header.setTextAppearance(
                        com.google.android.material.R.style.TextAppearance_Material3_LabelMedium);
                header.setTextColor(colorAttr(
                        com.google.android.material.R.attr.colorOnSurfaceVariant));
                int hPad = dp(16);
                header.setPadding(hPad, dp(6), hPad, dp(4));
                container.addView(header);
                break;
            }
            case ENTRY:
            default: {
                View row = LayoutInflater.from(context)
                        .inflate(R.layout.l3_native_select_menu_item, container, false);
                TextView text = row.findViewById(R.id.l3_native_select_item_text);
                TextView subtitle = row.findViewById(R.id.l3_native_select_item_subtitle);
                ImageView icon = row.findViewById(R.id.l3_native_select_item_icon);
                ImageView check = row.findViewById(R.id.l3_native_select_item_check);

                text.setText(item.label);

                // 按压高亮不能用 XML 里那个 ?attr/selectableItemBackground：
                // 它解析的是静态主题的 colorControlHighlight（Neko 青绿），
                // 而这一层其余颜色都走运行期调色板 —— 按一下就会闪一圈绿。
                // 按 onSurface 的 12% 自己造一片涟漪，与别处同源
                int rippleColor = androidx.core.graphics.ColorUtils.setAlphaComponent(
                        colorAttr(com.google.android.material.R.attr.colorOnSurface), 0x1F);
                row.setBackground(new android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(rippleColor), null, null));

                // 双行项：第二行小字
                if (item.subtitle != null) {
                    subtitle.setText(item.subtitle);
                    subtitle.setVisibility(View.VISIBLE);
                } else {
                    subtitle.setVisibility(View.GONE);
                }

                int iconTint = colorAttr(item.destructive
                        ? androidx.appcompat.R.attr.colorError
                        : com.google.android.material.R.attr.colorOnSurfaceVariant);

                // 下面这几处的颜色在 XML 里都是 ?attr，解析出来是静态主题的 baseline 紫灰，
                // 跟界面其余部分对不上 —— 逐个按运行期调色板重灌。
                // 危险项的文字走 error（删除这类不可逆操作），普通项走 onSurface
                text.setTextColor(colorAttr(item.destructive
                        ? androidx.appcompat.R.attr.colorError
                        : com.google.android.material.R.attr.colorOnSurface));
                subtitle.setTextColor(colorAttr(
                        com.google.android.material.R.attr.colorOnSurfaceVariant));
                // 对勾是「选中」的标记，与选中态的文字同色系，走 primary
                check.setImageTintList(android.content.res.ColorStateList.valueOf(colorAttr(
                        androidx.appcompat.R.attr.colorPrimary)));

                if (iconBinder != null && iconBinder.hasIcon(item.entryIndex)) {
                    // 图标交给 Compose 画：HugeIcons 的 pathData 是编译后的
                    // ImageVector.Builder 字节码，Java 侧取不到，只能靠 ComposeView
                    ViewGroup parent = (ViewGroup) icon.getParent();
                    int slotIndex = parent.indexOfChild(icon);
                    parent.removeView(icon);

                    LinearLayout iconSlot = new LinearLayout(context);
                    LinearLayout.LayoutParams slotLp =
                            new LinearLayout.LayoutParams(dp(20), dp(20));
                    slotLp.setMarginEnd(dp(12));
                    iconSlot.setLayoutParams(slotLp);
                    iconSlot.setGravity(Gravity.CENTER);
                    parent.addView(iconSlot, slotIndex);
                    iconBinder.bindIcon(iconSlot, item.entryIndex, iconTint);
                } else if (item.iconRes != null) {
                    icon.setImageResource(item.iconRes);
                    icon.setImageTintList(android.content.res.ColorStateList.valueOf(iconTint));
                    icon.setVisibility(View.VISIBLE);
                }

                // 禁用：整体压到 38% 不透明度，与 M3 的 disabled 一致。
                // 放在图标之后，否则 icon 已被移除、setEnabled 落空
                if (!item.enabled) {
                    row.setEnabled(false);
                    row.setClickable(false);
                    row.setAlpha(0.38f);
                    text.setEnabled(false);
                    check.setEnabled(false);
                }
                // 危险项不显示对勾：它是动作，不是选项
                check.setVisibility(
                        item.selected && !item.destructive ? View.VISIBLE : View.GONE);

                if (item.enabled) {
                    row.setOnClickListener(v -> selectAction.accept(item.action));
                    // 长按：快捷消息菜单用来「替换」而不是「追加」
                    if (item.longAction != null) {
                        row.setOnLongClickListener(v -> {
                            selectAction.accept(item.longAction);
                            return true;
                        });
                    }
                }
                container.addView(row);
                break;
            }
        }
    }

    private void dismissWithAnimation(@NonNull PopupWindow shown, @Nullable Runnable action) {
        if (popup != shown || closing) return;
        closing = true;
        pendingAction = action;

        FrameLayout root = (FrameLayout) shown.getContentView();
        ScrollView viewport = root.findViewById(R.id.l3_native_select_viewport);
        View placeholder = root.findViewById(R.id.l3_native_select_anchor);
        View firstCard = root.findViewById(R.id.l3_native_select_card);
        View groups = root.findViewById(R.id.l3_native_select_groups);
        // 收起期间不再接手势：真身已经藏掉，剩下的是根的 overlay 在画
        viewport.setClickable(false);
        View backdrop = root.findViewById(R.id.l3_native_select_backdrop);
        if (backdrop != null) backdrop.setClickable(false);

        if (placeholder.getWidth() == 0 || placeholder.getHeight() == 0
                || !canTransform(viewport)) {
            // 没有可用的起点（调用方没带 anchorBounds），或者动效被关掉：
            // 容器变换无从谈起。但也不能硬切 —— 整组淡出，把退场讲完
            fadeOutAndDismiss(shown, groups);
            return;
        }

        // 同一个根上如果还有上一段过渡没结束（比如刚展开到一半就点了外面），
        // beginDelayedTransition 会静默跳过 —— 那样收起就完全没有动画。
        // 先把它收尾（M3 的 onTransitionEnd 会把两侧 alpha 恢复、drawable 摘掉），
        // 再起自己这一段
        TransitionManager.endTransitions(root);
        beginTransform(root, firstCard, placeholder, false);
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
        OneShotPreDrawListener.add(root, () -> {
            if (popup != shown) return;
            if (firstCard.getAlpha() > 0f) {
                fadeOutAndDismiss(shown, groups);
                return;
            }
            groups.setAlpha(0f);
        });
        root.postDelayed(() -> {
            if (popup == shown) shown.dismiss();
        }, transformDurationMillis);
    }

    /**
     * 收起时走不了容器变换的退路：整组淡出，再关掉弹层。
     *
     * <p>不是「硬切」—— 硬切是 {@link #dismiss()}，连一帧过渡都没有。这里把
     * 「这张卡正在退场」讲完再拆窗口；关掉动效时退化成 1ms，等于直接关。
     */
    private void fadeOutAndDismiss(@NonNull PopupWindow shown, @Nullable View groups) {
        if (popup != shown) return;
        View target = groups != null ? groups : shown.getContentView();
        target.animate().cancel();
        target.animate()
                .alpha(0f)
                .setDuration(animationsEffective ? CLOSE_FADE_MS : 1)
                .withEndAction(() -> {
                    if (popup == shown) shown.dismiss();
                })
                .start();
    }

    private void onDismissed(@NonNull PopupWindow shown) {
        if (popup != shown) return;
        Runnable action = pendingAction;
        boolean notify = notifyOnDismiss;
        resetPopup();
        if (notify && dismissListener != null) dismissListener.onDismiss();
        if (action != null) action.run();
    }

    private void resetPopup() {
        popup = null;
        closing = false;
        pendingAction = null;
        notifyOnDismiss = true;
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private int colorAttr(int attr) {
        TypedValue value = new TypedValue();
        context.getTheme().resolveAttribute(attr, value, true);
        int fallback = value.resourceId != 0
                ? ContextCompat.getColor(context, value.resourceId)
                : value.data;
        // 优先取运行期调色板：静态主题那套是 baseline 紫灰，和界面其余部分对不上
        NativeChatTheme current = theme;
        return current != null ? current.colorFor(attr, fallback) : fallback;
    }

    // endregion
}

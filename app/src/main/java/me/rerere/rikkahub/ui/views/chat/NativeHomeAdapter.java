package me.rerere.rikkahub.ui.views.chat;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import me.rerere.rikkahub.R;

/**
 * 侧栏会话列表的适配器。
 *
 * <p>行只有四种（见 {@link HomeRow.Kind}），全部由 {@link HomeRow} 一个类描述，
 * 所以这里只有一个 ViewHolder 类型 + 一个 {@code switch}，不按类型拆多个 holder。
 *
 * <p>图标不在这里画：HugeIcons 的 pathData 是编译后的 {@code ImageVector.Builder}
 * 字节码调用序列，Java 侧取不到。图标位留一个 {@code FrameLayout}，
 * 由 {@link Listener#bindIcon} 交给 Compose 渲染。
 */
public final class NativeHomeAdapter
        extends RecyclerView.Adapter<NativeHomeAdapter.RowHolder> {

    /** 行上的交互回调。全部转给桥接层，Java 不自己动数据。 */
    public interface Listener {
        /**
         * 点了一条会话。
         *
         * @param rowView 那一行本身。容器变换要拿它的窗口矩形当起点 ——
         *                没有起点就只能是整窗淡入，看不出「这一行长成了会话页」
         */
        void onConversationClick(@NonNull String conversationId, @NonNull View rowView);
        /** 长按了一条会话 —— 开操作菜单。参数是行本身，菜单要拿它的矩形当起点。 */
        void onConversationLongClick(@NonNull View rowView, @NonNull HomeRow row);
        /**
         * 多选态下点了一条会话 —— 切换勾选，不导航。
         *
         * @param checked 这一下之后应该是勾上还是取消
         */
        void onConversationToggle(@NonNull String conversationId, boolean checked);
        /** 点了分区标题（折叠 / 展开）。 */
        void onHeaderClick(@NonNull HomeRow row);
        /**
         * 点了「查看更多」—— 把整张列表换成完整版。
         *
         * <p>只换当前这一个 Tab：别的 Tab 各有自己的窗口，用户没在看的那些
         * 不必跟着展开。
         */
        void onExpandAll();
        /** 长按了文件夹标题 —— 开编辑菜单。 */
        void onFolderHeaderLongClick(@NonNull View rowView, @NonNull HomeRow row);
        /**
         * 往图标位里填图标。
         *
         * @param container 目标容器
         * @param iconKey   图标标识，由桥接层解释（"folder" / "pin" / "chevron_down" …）
         * @param tint      着色
         */
        void bindIcon(@NonNull ViewGroup container, @NonNull String iconKey, int tint);
    }

    private final List<HomeRow> rows = new ArrayList<>();

    /** 「查看更多」那一行的文案。由宿主灌进来，不在这里读资源。 */
    @NonNull
    private String moreLabel = "";

    @Nullable
    private Listener listener;
    /** 多选模式：会话行左侧出现勾选圈。 */
    private boolean selectionMode;
    /** 当前打开的会话 id，高亮用。 */
    @Nullable
    private String currentConversationId;

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    /** 「查看更多」那一行的文案。 */
    public void setMoreLabel(@NonNull String label) {
        if (moreLabel.equals(label)) return;
        moreLabel = label;
        // 只刷这一行：整表重绘会把滚动位置与展开态一起抖一下
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).kind == HomeRow.Kind.MORE) {
                notifyItemChanged(i);
                break;
            }
        }
    }

    public void setSelectionMode(boolean enabled) {
        if (selectionMode == enabled) return;
        selectionMode = enabled;
        // 换 viewType 只能整表重绘：RecyclerView 不支持同一个位置换 holder 类型，
        // 用 payload 局部更新会留下旧布局
        notifyDataSetChanged();
    }

    public void setCurrentConversationId(@Nullable String id) {
        if (id == null ? currentConversationId == null : id.equals(currentConversationId)) return;
        currentConversationId = id;
        notifyItemRangeChanged(0, rows.size(), PAYLOAD_CURRENT);
    }

    /**
     * 换一批行。
     *
     * <p>用 {@code DiffUtil} 而不是 {@code notifyDataSetChanged}：会话列表会随流式输出
     * 频繁刷新标题与「运行中」状态，整表重绘会让滚动位置和展开动画都跳。
     */
    public void submitList(@NonNull List<HomeRow> next) {
        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new RowDiff(rows, next), true);
        rows.clear();
        rows.addAll(next);
        diff.dispatchUpdatesTo(this);
    }

    /** Tab 切换时整批替换，由列表容器负责淡入。 */
    void replaceList(@NonNull List<HomeRow> next) {
        rows.clear();
        rows.addAll(next);
        notifyDataSetChanged();
    }

    @NonNull
    public List<HomeRow> snapshot() {
        return new ArrayList<>(rows);
    }

    @Nullable
    public HomeRow rowAt(int position) {
        if (position < 0 || position >= rows.size()) return null;
        return rows.get(position);
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    @Override
    public int getItemViewType(int position) {
        HomeRow row = rows.get(position);
        // 多选态下会话行换成 Outline Toggle 按钮，是另一种布局，
        // 所以 viewType 要分开 —— 否则 RecyclerView 会复用旧的 ViewHolder，
        // 布局对不上
        if (row.kind == HomeRow.Kind.CONVERSATION && selectionMode) {
            return VIEW_TYPE_CONVERSATION_TOGGLE;
        }
        return row.kind.ordinal();
    }

    /** 多选态的会话行。取一个不和 {@link HomeRow.Kind#ordinal()} 撞的值。 */
    private static final int VIEW_TYPE_CONVERSATION_TOGGLE = 100;

    @NonNull
    @Override
    public RowHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == VIEW_TYPE_CONVERSATION_TOGGLE) {
            View view = inflater.inflate(
                    R.layout.l3_native_home_conversation_toggle, parent, false);
            return new RowHolder(view, HomeRow.Kind.CONVERSATION);
        }
        HomeRow.Kind kind = HomeRow.Kind.values()[viewType];
        View view;
        if (kind == HomeRow.Kind.CONVERSATION) {
            view = inflater.inflate(R.layout.l3_native_home_conversation, parent, false);
        } else if (kind == HomeRow.Kind.MORE) {
            view = inflater.inflate(R.layout.l3_native_home_more, parent, false);
        } else {
            view = inflater.inflate(R.layout.l3_native_home_section_header, parent, false);
        }
        return new RowHolder(view, kind);
    }

    @Override
    public void onBindViewHolder(@NonNull RowHolder holder, int position) {
        holder.bind(rows.get(position));
    }

    @Override
    public void onBindViewHolder(
            @NonNull RowHolder holder,
            int position,
            @NonNull List<Object> payloads
    ) {
        if (payloads.isEmpty()) {
            holder.bind(rows.get(position));
            return;
        }
        // 只换了选中态或当前高亮，不必整行重建 —— 重建会把行内 ComposeView 也拆了重挂
        HomeRow row = rows.get(position);
        if (payloads.contains(PAYLOAD_SELECTION) && row.kind == HomeRow.Kind.CONVERSATION) {
            holder.bindCheck(row);
        }
        if (payloads.contains(PAYLOAD_CURRENT) && row.kind == HomeRow.Kind.CONVERSATION) {
            holder.bindCurrent(row);
        }
    }

    private static final Object PAYLOAD_SELECTION = new Object();
    private static final Object PAYLOAD_CURRENT = new Object();

    /** 图标 key。桥接层按这些字符串决定画哪个 HugeIcons。 */
    private static final String ICON_FOLDER = "folder";
    private static final String ICON_PIN = "pin";
    private static final String ICON_CHEVRON_DOWN = "chevron_down";
    private static final String ICON_CHEVRON_UP = "chevron_up";
    private static final String ICON_CHECK = "check";
    private static final String ICON_STATUS_RUNNING = "status_running";
    private static final String ICON_STATUS_DONE = "status_done";
    private static final String ICON_STATUS_FAILED = "status_failed";
    private static final String ICON_STATUS_ARCHIVED = "status_archived";

    /**
     * 会话行状态图标的四个固定色。
     *
     * <p>不从调色板取：这是语义色，像红绿灯 —— 换一套品牌配色不该让「失败」变成
     * 另一个红，也不该让「归档」跟「在跑」撞色。取值对齐 {@code extendColors}
     * 的浅色那一套，深色主题下也够亮。
     */
    private static final int STATUS_COLOR_RUNNING = 0xFF00B42A;
    private static final int STATUS_COLOR_DONE = 0xFF9E9E9E;
    private static final int STATUS_COLOR_FAILED = 0xFFF53F3F;
    private static final int STATUS_COLOR_ARCHIVED = 0xFFE0A030;

    final class RowHolder extends RecyclerView.ViewHolder {

        @NonNull
        private final HomeRow.Kind kind;

        // 会话行
        @Nullable private final FrameLayout check;
        @Nullable private final TextView title;
        @Nullable private final FrameLayout pin;
        @Nullable private final FrameLayout status;
        @Nullable private final LinearLayout conversationRoot;

        // 多选态的会话行
        @Nullable private final com.google.android.material.button.MaterialButton toggle;
        @Nullable private final View toggleRoot;

        // 标题行
        @Nullable private final FrameLayout sectionIcon;
        @Nullable private final TextView sectionLabel;
        @Nullable private final TextView sectionCount;
        @Nullable private final FrameLayout sectionChevron;
        @Nullable private final LinearLayout sectionRoot;

        // 「查看更多」：整行是热区（48dp），字在里面对齐居中
        @Nullable private final View moreRoot;
        @Nullable private final TextView moreText;

        RowHolder(@NonNull View itemView, @NonNull HomeRow.Kind kind) {
            super(itemView);
            this.kind = kind;
            if (kind == HomeRow.Kind.CONVERSATION) {
                // 两种布局：普通行与多选态的 toggle 行。按 id 探测实际是哪一种
                toggle = itemView.findViewById(R.id.l3_native_toggle_button);
                toggleRoot = itemView.findViewById(R.id.l3_native_toggle_root);
                conversationRoot = itemView.findViewById(R.id.l3_native_conv_root);
                check = itemView.findViewById(R.id.l3_native_conv_check);
                title = itemView.findViewById(R.id.l3_native_conv_title);
                pin = itemView.findViewById(R.id.l3_native_conv_pin);
                status = itemView.findViewById(R.id.l3_native_conv_status);
                sectionIcon = null;
                sectionLabel = null;
                sectionCount = null;
                sectionChevron = null;
                sectionRoot = null;
                moreRoot = null;
                moreText = null;
            } else if (kind == HomeRow.Kind.MORE) {
                moreRoot = itemView.findViewById(R.id.l3_native_more_root);
                moreText = itemView.findViewById(R.id.l3_native_more_label);
                sectionRoot = null;
                sectionIcon = null;
                sectionLabel = null;
                sectionCount = null;
                sectionChevron = null;
                conversationRoot = null;
                check = null;
                title = null;
                pin = null;
                status = null;
                toggle = null;
                toggleRoot = null;
            } else {
                sectionRoot = itemView.findViewById(R.id.l3_native_section_root);
                sectionIcon = itemView.findViewById(R.id.l3_native_section_icon);
                sectionLabel = itemView.findViewById(R.id.l3_native_section_label);
                sectionCount = itemView.findViewById(R.id.l3_native_section_count);
                sectionChevron = itemView.findViewById(R.id.l3_native_section_chevron);
                conversationRoot = null;
                check = null;
                title = null;
                pin = null;
                status = null;
                toggle = null;
                toggleRoot = null;
                moreRoot = null;
                moreText = null;
            }
        }

        void bind(@NonNull HomeRow row) {
            if (row.kind == HomeRow.Kind.CONVERSATION) {
                bindConversation(row);
            } else if (row.kind == HomeRow.Kind.MORE) {
                bindMore(row);
            } else {
                bindSection(row);
            }
        }

        /**
         * 「查看更多」那一行。
         *
         * <p>整行就是 48dp 的可点区域（M3 列表项高度、Android 最小触摸目标），
         * 字在中间居中、字号小一号 —— 视觉上仍是一条轻行，但不用瞄着点。
         *
         * <p>这里<b>不挂 TouchDelegate</b>。早先那一版把行高压到 13dp、再用
         * {@code setTouchDelegate(new TouchDelegate(rect, view))} 把热区补回 48dp，
         * 结果是必崩：委托的目标就是 View 自己，{@code View.onTouchEvent} 一开头
         * 查 mTouchDelegate，委托把事件平移进本 View 的边界后 dispatch 回来，
         * 又命中同一条委托 —— {@code View.dispatchTouchEvent → TouchDelegate.onTouchEvent
         * → View.onTouchEvent → performOnTouchCallback → dispatchTouchEvent} 无限递归，
         * 直到 StackOverflowError。触摸区只能靠布局本身给够，不能自指委托。
         *
         * <p>缩进用 margin 而不是 padding：这一行的字是居中的，
         * {@link #applyIndent} 会把左右 padding 改成缩进量，居中就被推歪了。
         */
        private void bindMore(@NonNull HomeRow row) {
            View root = moreRoot;
            if (root == null) return;
            if (moreText != null) {
                moreText.setText(moreLabel);
                moreText.setTextColor(colorAttr(androidx.appcompat.R.attr.colorPrimary));
            }
            ViewGroup.LayoutParams raw = root.getLayoutParams();
            if (raw instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) raw;
                int margin = dp(12) + Math.max(0, row.depth) * dp(16);
                lp.setMarginStart(margin);
                lp.setMarginEnd(margin);
                root.setLayoutParams(lp);
            }
            // 按下反馈跟会话行 / 段标题同一套：运行期 onSurface 的 12% 涟漪。
            // 不用 ?attr/selectableItemBackground —— 那是静态主题的青绿
            root.setBackground(rippleBackground(
                    colorAttr(com.google.android.material.R.attr.colorOnSurface)));
            root.setOnClickListener(v -> {
                if (listener != null) listener.onExpandAll();
            });
        }

        private void bindConversation(@NonNull HomeRow row) {
            // 多选态：整行是一颗 Outline Toggle 按钮
            if (toggle != null) {
                bindConversationToggle(row);
                return;
            }
            if (title == null || conversationRoot == null) return;
            title.setText(row.title);
            // 原版会话标题走默认 bodyLarge 的 onSurface；布局里的 ?attr 是静态主题，得覆盖
            title.setTextColor(colorAttr(com.google.android.material.R.attr.colorOnSurface));

            applyIndent(conversationRoot, row.depth);
            bindCheck(row);
            bindCurrent(row);

            if (pin != null) {
                if (row.pinned) {
                    pin.setVisibility(View.VISIBLE);
                    bindIconInto(pin, ICON_PIN, colorAttr(
                            androidx.appcompat.R.attr.colorPrimary));
                } else {
                    pin.setVisibility(View.GONE);
                    pin.removeAllViews();
                }
            }
            bindStatus(row);

            conversationRoot.setOnClickListener(v -> {
                if (listener != null) listener.onConversationClick(row.conversationId, v);
            });
            conversationRoot.setOnLongClickListener(v -> {
                if (listener != null) listener.onConversationLongClick(v, row);
                return true;
            });
        }

        /**
         * 行首那颗状态图标。
         *
         * <p>四种状态各一套形状与颜色：运行中绿圈、跑完灰勾、失败红叹号、归档黄盒。
         * 后两种桥接层目前不会产出（会话模型上还没那两个字段），画法与配色先备在这儿。
         */
        private void bindStatus(@NonNull HomeRow row) {
            if (status == null) return;
            String key;
            int color;
            switch (row.status) {
                case RUNNING:
                    key = ICON_STATUS_RUNNING;
                    color = STATUS_COLOR_RUNNING;
                    break;
                case FAILED:
                    key = ICON_STATUS_FAILED;
                    color = STATUS_COLOR_FAILED;
                    break;
                case ARCHIVED:
                    key = ICON_STATUS_ARCHIVED;
                    color = STATUS_COLOR_ARCHIVED;
                    break;
                case DONE:
                default:
                    key = ICON_STATUS_DONE;
                    color = STATUS_COLOR_DONE;
                    break;
            }
            bindIconInto(status, key, color);
        }

        /**
         * 多选态的一行：Outline Toggle 按钮。
         *
         * <p>勾选状态由 MaterialButton 自己的 checked 管，图标与底色跟着
         * `checkedIcon` / `checkedIconTint` 切换，这里只负责把状态写进去。
         */
        private void bindConversationToggle(@NonNull HomeRow row) {
            if (toggle == null || toggleRoot == null) return;

            toggle.setText(row.title);
            toggle.setChecked(row.checked);

            // 描边、文字、图标、底色全都要按运行期调色板重灌一遍 ——
            // 布局里那些 @color/l3_native_toggle_* 与 ?attr 解析的是静态主题的 baseline 紫灰。
            // 原版多选行是 M3 的 outlined toggle：选中 primary / onPrimary，未选中透明 + outline。
            applyToggleColors();

            // 图标本身没有 checked 变体（checkedIcon 是 MaterialCardView 的属性），
            // 所以这一个还得按状态换。
            toggle.setIconResource(row.checked
                    ? R.drawable.l3_native_ic_toggle_on
                    : R.drawable.l3_native_ic_toggle_off);

            applyIndent(toggleRoot, row.depth);

            // 点击切换勾选，不直接进会话 —— 多选态下点一行是选它
            toggle.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onConversationToggle(row.conversationId, !row.checked);
                }
            });
            // 长按仍然开操作菜单，与其他状态一致
            toggle.setOnLongClickListener(v -> {
                if (listener != null) listener.onConversationLongClick(v, row);
                return true;
            });
        }

        /**
         * 多选行那颗 Outline Toggle 的配色，按运行期调色板重灌。
         *
         * <p>对应原版的 M3 outlined toggle：选中时底色 primary、文字与图标 onPrimary；
         * 未选中时底色透明、文字 onSurface、图标 onSurfaceVariant，描边 outline。
         * 禁用态压 38%，与 M3 一致。
         */
        private void applyToggleColors() {
            if (toggle == null) return;
            int primary = colorAttr(androidx.appcompat.R.attr.colorPrimary);
            int onPrimary = colorAttr(com.google.android.material.R.attr.colorOnPrimary);
            int onSurface = colorAttr(com.google.android.material.R.attr.colorOnSurface);
            int onSurfaceVariant = colorAttr(
                    com.google.android.material.R.attr.colorOnSurfaceVariant);
            int outline = colorAttr(com.google.android.material.R.attr.colorOutline);

            toggle.setBackgroundTintList(new ColorStateList(
                    new int[][] {
                            new int[] {-android.R.attr.state_enabled, android.R.attr.state_checked},
                            new int[] {android.R.attr.state_checked},
                            new int[] {-android.R.attr.state_enabled},
                            new int[] {}
                    },
                    new int[] {
                            dim(primary), primary, Color.TRANSPARENT, Color.TRANSPARENT
                    }));

            toggle.setTextColor(new ColorStateList(
                    new int[][] {
                            new int[] {-android.R.attr.state_enabled, android.R.attr.state_checked},
                            new int[] {android.R.attr.state_checked},
                            new int[] {-android.R.attr.state_enabled},
                            new int[] {}
                    },
                    new int[] {dim(onPrimary), onPrimary, dim(onSurface), onSurface}));

            toggle.setIconTint(new ColorStateList(
                    new int[][] {
                            new int[] {-android.R.attr.state_enabled, android.R.attr.state_checked},
                            new int[] {android.R.attr.state_checked},
                            new int[] {-android.R.attr.state_enabled},
                            new int[] {}
                    },
                    new int[] {
                            dim(onPrimary), onPrimary, dim(onSurfaceVariant), onSurfaceVariant
                    }));

            toggle.setStrokeColor(ColorStateList.valueOf(outline));
            toggle.setRippleColor(ColorStateList.valueOf(
                    (onPrimary & 0x00FFFFFF) | 0x1F000000));
        }

        /** M3 的禁用态：压到 38% 不透明度。 */
        private int dim(int color) {
            return (color & 0x00FFFFFF) | 0x61000000;
        }

        /**
         * 按层级加左缩进。
         *
         * <p>层级靠缩进表达，不是只靠折叠箭头：收起时那一层还在，
         * 看缩进就知道它属于哪一段。
         */
        private void applyIndent(@NonNull View view, int depth) {
            int base = dp(12);
            int step = dp(16);
            int start = base + Math.max(0, depth) * step;
            view.setPaddingRelative(
                    start,
                    view.getPaddingTop(),
                    view.getPaddingEnd(),
                    view.getPaddingBottom()
            );
        }

        void bindCheck(@NonNull HomeRow row) {
            if (check == null) return;
            if (!selectionMode) {
                check.setVisibility(View.GONE);
                check.removeAllViews();
                return;
            }
            check.setVisibility(View.VISIBLE);
            check.removeAllViews();

            int size = dp(14);
            FrameLayout circle = new FrameLayout(check.getContext());
            circle.setLayoutParams(new FrameLayout.LayoutParams(size, size));

            if (row.checked) {
                circle.setBackground(circleBackground(
                        colorAttr(androidx.appcompat.R.attr.colorPrimary)));
                bindIconInto(circle, ICON_CHECK, colorAttr(
                        com.google.android.material.R.attr.colorOnPrimary));
            } else {
                circle.setBackground(circleBackground(colorAttr(
                        com.google.android.material.R.attr.colorOutlineVariant)));
            }
            check.addView(circle);
        }

        void bindCurrent(@NonNull HomeRow row) {
            if (conversationRoot == null) return;
            boolean current = row.conversationId.equals(currentConversationId);
            if (current) {
                // 当前会话的高亮底 = 原版的 surfaceColorAtElevation(8.dp)：
                // surfaceTint 按 8dp 算出的透明度压到 surface 上，不是写死的 surfaceContainerHigh。
                // 原版还套了一层 glassColor，那一层在当前实现里是恒等函数，不必再乘一遍。
                conversationRoot.setBackground(roundedBackground(surfaceAtElevation(8f)));
            } else {
                // 其余行回到带涟漪的默认底。
                //
                // 不能再用 ?attr/selectableItemBackground：它解析的是静态主题的
                // colorControlHighlight（Neko 青绿），而这一整行的文字、图标、
                // 高亮底都走运行期调色板 —— 点一下整行亮一层绿，和整体对不上。
                // 按运行期 onSurface 的 12% 自己造一片涟漪
                conversationRoot.setBackground(rippleBackground(
                        colorAttr(com.google.android.material.R.attr.colorOnSurface)));
            }
        }

        /** 运行期色的一片涟漪。没有 mask：整行铺满，与原来的默认底同形。 */
        @NonNull
        private android.graphics.drawable.Drawable rippleBackground(int color) {
            int layer = androidx.core.graphics.ColorUtils.setAlphaComponent(color, 0x1F);
            return new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(layer), null, null);
        }

        private void bindSection(@NonNull HomeRow row) {
            if (sectionLabel == null || sectionRoot == null) return;

            sectionLabel.setText(row.label);
            // 原版 FolderSectionHeader / DateHeaderItem 的标题与箭头都是 colorScheme.primary，
            // 数量是 onSurfaceVariant。布局里的 ?attr 解析的是静态主题，得用运行期调色板覆盖
            sectionLabel.setTextColor(colorAttr(androidx.appcompat.R.attr.colorPrimary));
            applyIndent(sectionRoot, row.depth);

            if (sectionCount != null) {
                if (row.count > 0) {
                    sectionCount.setText(String.valueOf(row.count));
                    sectionCount.setTextColor(colorAttr(
                            com.google.android.material.R.attr.colorOnSurfaceVariant));
                    sectionCount.setVisibility(View.VISIBLE);
                } else {
                    sectionCount.setVisibility(View.GONE);
                }
            }

            // 置顶段是唯一铺底的标题：原版 PinnedHeader 用 surfaceContainerLow 铺满整行、
            // 不带圆角（它也不是可点项）。日期标题与文件夹标题都不铺底，只留可点区域 ——
            // 层级因此一眼分得出来。
            if (row.kind == HomeRow.Kind.PINNED_HEADER) {
                sectionRoot.setBackgroundColor(colorAttr(
                        com.google.android.material.R.attr.colorSurfaceContainerLow));
            } else {
                // 与会话行同一个理由：?attr 那条走静态主题的青绿
                sectionRoot.setBackground(rippleBackground(
                        colorAttr(com.google.android.material.R.attr.colorOnSurface)));
            }

            if (sectionIcon != null) {
                if (row.kind == HomeRow.Kind.FOLDER_HEADER
                        || row.kind == HomeRow.Kind.PINNED_HEADER) {
                    sectionIcon.setVisibility(View.VISIBLE);
                    bindIconInto(sectionIcon, ICON_FOLDER, colorAttr(
                            androidx.appcompat.R.attr.colorPrimary));
                } else {
                    sectionIcon.setVisibility(View.GONE);
                    sectionIcon.removeAllViews();
                }
            }

            if (sectionChevron != null) {
                if (row.isCollapsible()) {
                    sectionChevron.setVisibility(View.VISIBLE);
                    bindIconInto(
                            sectionChevron,
                            row.collapsed ? ICON_CHEVRON_DOWN : ICON_CHEVRON_UP,
                            colorAttr(androidx.appcompat.R.attr.colorPrimary));
                } else {
                    sectionChevron.setVisibility(View.GONE);
                    sectionChevron.removeAllViews();
                }
            }

            // 置顶段不可折叠，点了不该有反应
            if (row.isCollapsible()) {
                sectionRoot.setOnClickListener(v -> {
                    if (listener != null) listener.onHeaderClick(row);
                });
            } else {
                sectionRoot.setOnClickListener(null);
                sectionRoot.setClickable(false);
            }

            // 只有真实文件夹能长按编辑：「未归类」与日期段都不行
            if (row.isEditable()) {
                sectionRoot.setOnLongClickListener(v -> {
                    if (listener != null) listener.onFolderHeaderLongClick(v, row);
                    return true;
                });
            } else {
                sectionRoot.setOnLongClickListener(null);
                sectionRoot.setLongClickable(false);
            }
        }

        /** 把一个图标位交给桥接层。每次都清空重挂 —— 图标 key 变了就得换内容。 */
        private void bindIconInto(
                @NonNull ViewGroup container,
                @NonNull String iconKey,
                int tint
        ) {
            container.removeAllViews();
            if (listener != null) listener.bindIcon(container, iconKey, tint);
        }
    }

    private android.graphics.drawable.Drawable circleBackground(int color) {
        android.graphics.drawable.GradientDrawable shape =
                new android.graphics.drawable.GradientDrawable();
        shape.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        shape.setColor(color);
        return shape;
    }

    private android.graphics.drawable.Drawable roundedBackground(int color) {
        android.graphics.drawable.GradientDrawable shape =
                new android.graphics.drawable.GradientDrawable();
        shape.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        // 原版条目是 clip(RoundedCornerShape(50f)) —— 50 是像素不是百分比，
        // 换算成 dp 大约 16~17dp。这里跟行高对齐取 20dp，观感与圆角胶囊一致。
        shape.setCornerRadius(dp(20));
        shape.setColor(color);
        return shape;
    }

    private int dp(int value) {
        android.content.Context ctx = appContext;
        float density = ctx != null
                ? ctx.getResources().getDisplayMetrics().density
                : android.content.res.Resources.getSystem().getDisplayMetrics().density;
        return Math.round(value * density);
    }

    private int colorAttr(int attr) {
        // 这里没有 Context，走 Resources 的默认主题拿不到 attr；
        // 用系统当前主题的解析结果（与 NativeSelectMenu 同一套做法，但在 adapter 里
        // 只能依赖 Application context 的主题，见 NativeHome 注入的 theme 主题）
        android.util.TypedValue value = new android.util.TypedValue();
        android.content.Context ctx = appContext;
        int fallback = android.graphics.Color.GRAY;
        if (ctx != null && ctx.getTheme().resolveAttribute(attr, value, true)) {
            fallback = value.resourceId != 0
                    ? ContextCompat.getColor(ctx, value.resourceId)
                    : value.data;
        }
        // 优先取运行期调色板：静态主题那套是 baseline 紫灰，和界面其余部分对不上
        NativeChatTheme current = theme;
        return current != null ? current.colorFor(attr, fallback) : fallback;
    }

    /**
     * 抬升后的表面色，对齐 Compose 的 {@code surfaceColorAtElevation}。
     *
     * <p>没有运行期调色板时退回静态主题的 surfaceContainerHigh —— 那是原来写死的近似值，
     * 只在主题还没推下来的极短窗口里会用到。
     */
    private int surfaceAtElevation(float elevationDp) {
        NativeChatTheme current = theme;
        if (current != null) return current.surfaceAtElevation(elevationDp);
        return colorAttr(com.google.android.material.R.attr.colorSurfaceContainerHigh);
    }

    /** 由 {@link NativeHome} 在构造时注入，给 {@link #colorAttr} 解析主题用。 */
    @Nullable
    private android.content.Context appContext;

    /** 运行期调色板，见 {@link NativeChatTheme#colorFor}。 */
    @Nullable
    private NativeChatTheme theme;

    void setTheme(@Nullable NativeChatTheme theme) {
        this.theme = theme;
    }

    void attachContext(@NonNull android.content.Context context) {
        this.appContext = context;
        // 「查看更多」的文案在这里取：适配器不持有 Activity，也不该自己去读资源表
        setMoreLabel(context.getString(R.string.home_page_show_more));
    }

    /** 两个列表的差异比对。 */
    private static final class RowDiff extends DiffUtil.Callback {

        @NonNull private final List<HomeRow> oldRows;
        @NonNull private final List<HomeRow> newRows;

        RowDiff(@NonNull List<HomeRow> oldRows, @NonNull List<HomeRow> newRows) {
            this.oldRows = new ArrayList<>(oldRows);
            this.newRows = newRows;
        }

        @Override
        public int getOldListSize() {
            return oldRows.size();
        }

        @Override
        public int getNewListSize() {
            return newRows.size();
        }

        @Override
        public boolean areItemsTheSame(int oldPos, int newPos) {
            return oldRows.get(oldPos).key.equals(newRows.get(newPos).key);
        }

        @Override
        public boolean areContentsTheSame(int oldPos, int newPos) {
            HomeRow a = oldRows.get(oldPos);
            HomeRow b = newRows.get(newPos);
            return a.kind == b.kind
                    && a.label.equals(b.label)
                    && a.count == b.count
                    && a.collapsed == b.collapsed
                    && a.title.equals(b.title)
                    && a.pinned == b.pinned
                    && a.status == b.status
                    && a.checked == b.checked;
        }
    }
}

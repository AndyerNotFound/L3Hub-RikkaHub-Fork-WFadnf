package me.rerere.rikkahub.ui.views.chat;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.AbsoluteSizeSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.List;

import me.rerere.rikkahub.R;

/**
 * 侧边栏标题的底部弹层：改标题 + 选字体。
 *
 * <p>版式：上行 Outline 单行输入框（24 字上限），中间一排连接式单选按钮选字体，
 * 最后是取消 / 保存。
 *
 * <p>为什么故意不写 {@code android:maxLength}：那是硬截断，用户敲到第 25 个字就没反应了，
 * 也看不到「为什么」。这里让它照打，靠 {@code counterMaxLength} 把计数器变红、
 * 再加一行 error 说明 —— 与昵称那个弹层同一套做法。
 *
 * <p>字体那四档直接复用界面偏好设置里的「聊天字体」（{@code ChatFontFamily}）：
 * 默认 / 衬线体 / 等宽 / 自定义。文案与样字也一样 —— 每颗按钮上行一个 Aa、
 * 下行档位名，整颗用该档自己的字渲染。选「自定义」但还没导入过字体时，
 * 由宿主拉起系统文件选择器（导入走的是设置页那一份实现），弹层自己只负责喊一声。
 *
 * <p>为什么这块是 Java 而不是 Compose：侧栏本体已经是 View 体系，弹层跟着走同一套，
 * 颜色从 {@link NativeChatTheme} 灌进来才和侧栏一致。
 */
public final class NativeSidebarTitleSheet {

    /**
     * 标题长度上限。与布局里的 {@code counterMaxLength} 保持一致。
     *
     * <p>24 个字：侧栏标题是单行、超出会省略，但改的时候要能写下一个完整的中文句子。
     * 12 那个档位连「与某某的对话记录」都放不下。
     */
    public static final int MAX_TITLE_LENGTH = 24;

    /**
     * 字体四档，顺序与布局里的四颗按钮一一对应。
     *
     * <p>值是 {@code ChatFontFamily} 的枚举名 —— Java 侧不 import 那个 Kotlin 枚举，
     * 桥接层负责名字与枚举之间的翻译。
     */
    public static final String[] FONT_KEYS = {"DEFAULT", "SERIF", "MONOSPACE", "CUSTOM"};

    /**
     * 字体四档的标签，与 {@link #FONT_KEYS} 一一对应。
     *
     * <p>文案借设置页「聊天字体」那一份 resource，不另写 —— 两边说的必须是同一件事，
     * 文案分叉了就成了两套设置。
     */
    private static final int[] FONT_LABELS = {
            R.string.setting_display_page_chat_font_family_default,
            R.string.setting_display_page_chat_font_family_serif,
            R.string.setting_display_page_chat_font_family_monospace,
            R.string.setting_display_page_chat_font_family_custom,
    };

    /** {@link #FONT_KEYS} 里「自定义」那一档。 */
    private static final String FONT_CUSTOM = "CUSTOM";

    /** 弹层上的动作。 */
    public interface Listener {
        /**
         * 用户点了保存，且标题合法。
         *
         * @param title   trim 过的标题
         * @param fontKey 选中的字体（{@code ChatFontFamily} 的枚举名）
         */
        void onSave(@NonNull String title, @NonNull String fontKey);

        /**
         * 用户选了「自定义」但一款字体都没导入。
         *
         * <p>由宿主拉起系统文件选择器 —— 与设置页「聊天字体」走同一条导入路径，
         * 只是入口不同。弹层自己不碰 ActivityResult：那属于页面层的事。
         */
        void onPickCustomFont();
    }

    private final BottomSheetDialog dialog;
    private final TextInputLayout titleLayout;
    private final TextInputEditText titleField;
    private final TextView heading;
    private final TextView fontLabel;
    private final MaterialButtonToggleGroup fontGroup;
    private final MaterialButton saveButton;
    private final MaterialButton cancelButton;
    /** 四颗字体按钮，顺序与 {@link #FONT_KEYS} 对应。 */
    private final List<MaterialButton> fontButtons = new ArrayList<>();
    /** 自定义字体的绝对路径，按回退顺序。只有 CUSTOM 那一颗用得上。 */
    private final List<String> customFontFiles = new ArrayList<>();
    /**
     * 用户点了「自定义」但因为还没有字体被送去导入，正在等结果。
     *
     * <p>这期间勾选暂时退回默认 —— 让人盯着一颗「已选中」但保存时会被回落的按钮，
     * 比看到它自己弹回去更费解。导入成功（{@link #setCustomFontFiles} 收到非空列表）后
     * 再自动勾回 CUSTOM。
     */
    private boolean awaitingCustomFont;
    /** 正在按外部状态勾选（{@link #checkFont}）。用来挡掉程序化触发的那次 checked 回调。 */
    private boolean programmaticCheck;

    @Nullable private Listener listener;
    @Nullable private NativeChatTheme theme;

    public NativeSidebarTitleSheet(@NonNull Context context) {
        // BottomSheetDialog 自己会套一层 ThemeOverlay.Material3.BottomSheetDialog，
        // 所以这里传进来的必须是 Material 主题的 Context（rememberNativeChatContext 那份）。
        dialog = new BottomSheetDialog(context);
        View content = LayoutInflater.from(context)
                .inflate(R.layout.l3_native_sidebar_title_sheet, null, false);
        dialog.setContentView(content);

        heading = content.findViewById(R.id.l3_native_sidebar_title_sheet_heading);
        titleLayout = content.findViewById(R.id.l3_native_sidebar_title_layout);
        titleField = content.findViewById(R.id.l3_native_sidebar_title_field);
        fontLabel = content.findViewById(R.id.l3_native_sidebar_title_font_label);
        fontGroup = content.findViewById(R.id.l3_native_sidebar_title_font_group);
        saveButton = content.findViewById(R.id.l3_native_sidebar_title_save);
        cancelButton = content.findViewById(R.id.l3_native_sidebar_title_cancel);

        fontButtons.add(content.findViewById(R.id.l3_native_sidebar_title_font_default));
        fontButtons.add(content.findViewById(R.id.l3_native_sidebar_title_font_serif));
        fontButtons.add(content.findViewById(R.id.l3_native_sidebar_title_font_monospace));
        fontButtons.add(content.findViewById(R.id.l3_native_sidebar_title_font_custom));
        applyFontSamples();

        // 输入时实时校验：超长当场变红，不用等按保存
        titleField.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                validate(s == null ? 0 : s.length());
            }
        });

        saveButton.setOnClickListener(v -> commit());
        cancelButton.setOnClickListener(v -> dismiss());

        // 「自定义」还没导入字体时把人送去导入。监听器挂在 group 上而不是按钮上：
        // ToggleGroup 的 checked 变化只有这一个出口。
        // 用 programmaticCheck 挡住 checkFont() 触发的程序化勾选 ——
        // 打开弹层时不该因为当前就是 CUSTOM 就先弹一次选择器。
        fontGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked || programmaticCheck || listener == null) return;
            boolean custom = checkedId == R.id.l3_native_sidebar_title_font_custom;
            if (!custom) {
                awaitingCustomFont = false;
                return;
            }
            if (!customFontFiles.isEmpty()) return;
            // 没有字体可选：勾选先退回默认，等导入结果回来再由 setCustomFontFiles 勾上
            awaitingCustomFont = true;
            checkFont(FONT_KEYS[0]);
            listener.onPickCustomFont();
        });

        // 键盘弹起时整块上推，输入框不会被盖住
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }

    /** 弹层要读的调色板。必须在 {@link #show} 之前设。 */
    public void setTheme(@Nullable NativeChatTheme theme) {
        this.theme = theme;
        applyColors();
    }

    /**
     * 自定义字体的绝对路径，按回退顺序。
     *
     * <p>「自定义」那颗按钮要用它自己的字来写自己 —— 否则用户选之前根本看不到
     * 那款字长什么样。路径由桥接层从设置里解析好再传进来。
     */
    public void setCustomFontFiles(@NonNull List<String> paths) {
        if (customFontFiles.equals(paths)) return;
        customFontFiles.clear();
        customFontFiles.addAll(paths);
        applyFontSamples();
        // 刚导入完，把刚才退回默认的勾选接回来
        if (awaitingCustomFont && !customFontFiles.isEmpty()) {
            awaitingCustomFont = false;
            checkFont(FONT_CUSTOM);
        }
    }

    /**
     * 每颗字体按钮用自己那款字写自己：选之前就看得见效果，不用先切过去再看。
     *
     * <p>版式照设置页「聊天字体」那一块：上行一个 Aa 样字、下行档位名，两行字号不同。
     * 只写档位名是看不出差别的 —— 中文在系统的 Serif / Monospace 下常常回退到同一款字，
     * 用户点了「衬线」跟没点一样。Aa 是拉丁字母，四档的差异一眼就在。
     *
     * <p>MaterialButton 是 TextView，一行里塞不下两种字号，所以用 {@link SpannableString}
     * 分行分号；整颗按钮的字体仍是该档自己的字，样字和名字一起变，看到的就是最终效果。
     *
     * <p>「自定义」那档在没有导入字体时退回系统默认字 —— 它本来也没有字可显示。
     */
    private void applyFontSamples() {
        for (int index = 0; index < fontButtons.size(); index++) {
            MaterialButton button = fontButtons.get(index);
            button.setText(fontSample(button.getContext(), index));
            button.setTypeface(
                    SidebarTitleFonts.typefaceFor(FONT_KEYS[index], customFontFiles),
                    Typeface.NORMAL);
            // 布局里写的是单行（还没填内容时最省高度），这里按实际的两行改回来
            button.setSingleLine(false);
            button.setMaxLines(2);
            button.setEllipsize(TextUtils.TruncateAt.END);
            button.setGravity(Gravity.CENTER);
            button.setAllCaps(false);
            // 两行拼在同一个 TextView 里，默认的字体留白会把行距撑得很开
            button.setIncludeFontPadding(false);
        }
    }

    /**
     * 「Aa / 档位名」两行样字：上行 16sp、下行 10sp，与设置页那边的
     * titleMedium / labelSmall 对齐。
     *
     * <p>字号走 {@link AbsoluteSizeSpan} 而不是给按钮设 textSize：两行要不一样大，
     * 而按钮的 textSize 是整颗一起的。
     */
    @NonNull
    private CharSequence fontSample(@NonNull Context context, int index) {
        String raw = "Aa\n" + context.getString(FONT_LABELS[index]);
        SpannableString text = new SpannableString(raw);
        text.setSpan(new AbsoluteSizeSpan(sp(16)), 0, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new AbsoluteSizeSpan(sp(10)), 3, raw.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    private int sp(int value) {
        float scaledDensity = dialog.getContext().getResources()
                .getDisplayMetrics().scaledDensity;
        return Math.round(value * scaledDensity);
    }

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    /**
     * 打开弹层。
     *
     * @param currentTitle   当前标题，作为输入框的初值
     * @param currentFontKey 当前字体（{@code ChatFontFamily} 的枚举名），null 当作 DEFAULT
     */
    public void show(@NonNull String currentTitle, @Nullable String currentFontKey) {
        titleField.setText(currentTitle);
        // 光标落在末尾：直接接着改，不用先点一下
        titleField.setSelection(titleField.getText() == null ? 0 : titleField.getText().length());
        validate(titleField.getText() == null ? 0 : titleField.getText().length());
        // 上一次「等导入」的标记不该跨次生效
        awaitingCustomFont = false;
        checkFont(currentFontKey == null ? FONT_KEYS[0] : currentFontKey);
        applyColors();
        dialog.show();
        // show() 会给 design_bottom_sheet 重铺一次背景（BottomSheetBehavior 自己的
        // MaterialShapeDrawable），把构造期上好的底板色盖回静态主题那一份 ——
        // 于是第一次打开是青绿、第二次才对。所以这一遍要排在 show() 之后，
        // 再等一帧让布局落定
        dialog.getWindow().getDecorView().post(this::applyColors);
    }

    public void dismiss() {
        if (dialog.isShowing()) dialog.dismiss();
    }

    public boolean isShowing() {
        return dialog.isShowing();
    }

    /** 当前选中的字体。没选中任何一颗时给 DEFAULT。 */
    @NonNull
    public String selectedFontKey() {
        int index = indexOfChecked();
        return index < 0 ? FONT_KEYS[0] : FONT_KEYS[index];
    }

    /**
     * 真正要写回去的字体。
     *
     * <p>选了「自定义」但一款字体都没有时回落默认：否则设置里存下 CUSTOM，
     * 下次加载又拿不到字体，正文和标题一起退回系统字 —— 用户以为选上了，其实什么都没变。
     * 在导入对话框里点取消就会走到这条路上。
     */
    @NonNull
    private String effectiveFontKey() {
        String key = selectedFontKey();
        if (FONT_CUSTOM.equals(key) && customFontFiles.isEmpty()) return FONT_KEYS[0];
        return key;
    }

    /**
     * 勾上某一颗。传不认识的名字时退回 DEFAULT。
     *
     * <p>这是「按外部状态摆好」，不是用户动作：期间的 checked 回调要挡掉，
     * 否则打开弹层时若字体本来就是 CUSTOM 且没导过字，会先弹一句提示。
     */
    private void checkFont(@NonNull String key) {
        int target = 0;
        for (int index = 0; index < FONT_KEYS.length; index++) {
            if (FONT_KEYS[index].equalsIgnoreCase(key)) {
                target = index;
                break;
            }
        }
        if (target >= fontButtons.size()) return;
        programmaticCheck = true;
        try {
            // check 而不是给按钮逐个 setChecked：ToggleGroup 自己维护 checkedIds，
            // 绕过它直接设按钮的 checked 会让两边的状态对不上
            fontGroup.check(fontButtons.get(target).getId());
        } finally {
            programmaticCheck = false;
        }
    }

    /** 哪一颗被勾上了。没有时 -1。 */
    private int indexOfChecked() {
        int checkedId = fontGroup.getCheckedButtonId();
        if (checkedId == View.NO_ID) return -1;
        for (int index = 0; index < fontButtons.size(); index++) {
            if (fontButtons.get(index).getId() == checkedId) return index;
        }
        return -1;
    }

    /** 保存：trim 之后校验，过了才回调。 */
    private void commit() {
        String raw = titleField.getText() == null ? "" : titleField.getText().toString();
        String trimmed = raw.trim();
        // validate 已经拦掉空与超长，这里再挡一次是因为按钮状态与输入长度之间
        // 只靠 TextWatcher 连着，中间隔了一次 trim —— 全是空格时长度不为 0，trim 完才是 0
        if (!validate(trimmed.length())) return;
        if (listener != null) listener.onSave(trimmed, effectiveFontKey());
        dismiss();
    }

    /**
     * 校验长度并同步错误态。
     *
     * @return 合法时 true
     */
    private boolean validate(int length) {
        if (length > MAX_TITLE_LENGTH) {
            titleLayout.setError(dialog.getContext().getString(
                    R.string.l3_native_sidebar_title_too_long, MAX_TITLE_LENGTH));
            saveButton.setEnabled(false);
            return false;
        }
        // 空标题存不下去：清空等于「没设过」，界面会回退到默认文案，
        // 用户却以为自己改成功了。所以按钮灰着拦住它。
        // 这里不弹红字：刚清空就报错太吵，按钮的状态已经说明了。
        titleLayout.setError(null);
        saveButton.setEnabled(length > 0);
        return length > 0;
    }

    /**
     * 把颜色从运行期调色板灌进来。
     *
     * <p>弹层里的 {@code ?attr} 解析的是静态主题（baseline 紫灰），跟侧栏那套运行期
     * 调色板对不上；这里逐项覆盖：标题、描边、hint、计数器、错误色、按钮。
     */
    private void applyColors() {
        NativeChatTheme current = theme;
        if (current == null) return;

        int onSurface = current.onSurface;
        int onSurfaceVariant = current.onSurfaceVariant;
        int primary = current.primary;
        int onPrimary = current.onPrimary;
        int outline = current.outline;
        int error = current.error;

        heading.setTextColor(onSurface);
        fontLabel.setTextColor(onSurfaceVariant);

        // 描边：未聚焦 outline、聚焦 primary，与 M3 outlined 一致
        titleLayout.setBoxStrokeColorStateList(new ColorStateList(
                new int[][] {
                        new int[] {android.R.attr.state_focused},
                        new int[] {android.R.attr.state_hovered},
                        new int[] {}
                },
                new int[] {primary, onSurface, outline}));
        titleLayout.setHintTextColor(ColorStateList.valueOf(onSurfaceVariant));
        titleLayout.setCounterTextColor(ColorStateList.valueOf(onSurfaceVariant));
        // 超限时计数器本身也会变红（M3 的 counterOverflow 态），这里给它同一份 error
        titleLayout.setCounterOverflowTextColor(ColorStateList.valueOf(error));
        titleLayout.setErrorTextColor(ColorStateList.valueOf(error));
        if (titleField != null) {
            titleField.setTextColor(onSurface);
            titleField.setHintTextColor(onSurfaceVariant);
        }

        // 字体按钮：未选中透明底 + outline 边，选中 primaryContainer。
        // ToggleGroup 自己会画连接处的圆角与描边，这里只给内容色
        for (MaterialButton button : fontButtons) {
            button.setTextColor(new ColorStateList(
                    new int[][] {
                            new int[] {android.R.attr.state_checked},
                            new int[] {}
                    },
                    new int[] {current.onPrimaryContainer, onSurfaceVariant}));
            button.setBackgroundTintList(new ColorStateList(
                    new int[][] {
                            new int[] {android.R.attr.state_checked},
                            new int[] {}
                    },
                    new int[] {current.primaryContainer, android.graphics.Color.TRANSPARENT}));
            button.setStrokeColor(ColorStateList.valueOf(outline));
        }

        saveButton.setBackgroundTintList(ColorStateList.valueOf(primary));
        saveButton.setTextColor(onPrimary);
        saveButton.setRippleColor(ColorStateList.valueOf(
                (onPrimary & 0x00FFFFFF) | 0x1F000000));
        cancelButton.setTextColor(primary);

        // 底板：底色要跟运行期调色板走，但 setBackgroundColor 会把主题那份带形状的
        // 背景整个换掉 —— 圆角跟着一起没，顶部成了直角。按同一份形状重造一个
        View sheet = dialog.findViewById(
                com.google.android.material.R.id.design_bottom_sheet);
        if (sheet != null) {
            NativeSheetBackground.apply(sheet, current.surfaceContainerLow,
                    dialog.getContext().getResources().getDisplayMetrics().density);
        }
    }
}

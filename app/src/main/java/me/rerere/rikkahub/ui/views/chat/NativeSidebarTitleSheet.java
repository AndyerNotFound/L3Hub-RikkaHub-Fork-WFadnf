package me.rerere.rikkahub.ui.views.chat;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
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
 * <p>版式：上行 Outline 单行输入框（12 字上限），中间一排连接式单选按钮选字体，
 * 最后是取消 / 保存。
 *
 * <p>为什么故意不写 {@code android:maxLength}：那是硬截断，用户敲到第 13 个字就没反应了，
 * 也看不到「为什么」。这里让它照打，靠 {@code counterMaxLength} 把计数器变红、
 * 再加一行 error 说明 —— 与昵称那个弹层同一套做法。
 *
 * <p>字体那四档直接复用界面偏好设置里的「聊天字体」（{@code ChatFontFamily}）：
 * 默认 / 衬线体 / 等宽 / 自定义。文案也从那边借，不另写一份 ——
 * 两边说的必须是同一件事，文案分叉了就成了两套设置。
 *
 * <p>为什么这块是 Java 而不是 Compose：侧栏本体已经是 View 体系，弹层跟着走同一套，
 * 颜色从 {@link NativeChatTheme} 灌进来才和侧栏一致。
 */
public final class NativeSidebarTitleSheet {

    /** 标题长度上限。与布局里的 {@code counterMaxLength} 保持一致。 */
    public static final int MAX_TITLE_LENGTH = 12;

    /**
     * 字体四档，顺序与布局里的四颗按钮一一对应。
     *
     * <p>值是 {@code ChatFontFamily} 的枚举名 —— Java 侧不 import 那个 Kotlin 枚举，
     * 桥接层负责名字与枚举之间的翻译。
     */
    public static final String[] FONT_KEYS = {"DEFAULT", "SERIF", "MONOSPACE", "CUSTOM"};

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
         * <p>这里不替用户拉起文件选择器：侧栏这一页没有导入用的 ActivityResult 通道，
         * 而且导入是设置页的事（那边导完还会把字体切到 CUSTOM）。
         * 只报一声，让用户知道该去哪。
         */
        void onCustomFontMissing();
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

        // 「自定义」还没导入字体时提醒一声。监听器挂在 group 上而不是按钮上：
        // ToggleGroup 的 checked 变化只有这一个出口。
        // 用 userPicked 挡住 checkFont() 触发的程序化勾选 —— 打开弹层时不该先弹一句提示。
        fontGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked || programmaticCheck || listener == null) return;
            if (checkedId == R.id.l3_native_sidebar_title_font_custom
                    && customFontFiles.isEmpty()) {
                listener.onCustomFontMissing();
            }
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
    }

    /**
     * 每颗字体按钮用自己那款字写自己：选之前就看得见效果，不用先切过去再看。
     *
     * <p>「自定义」那档在没有导入字体时退回系统默认字 —— 它本来也没有字可显示。
     */
    private void applyFontSamples() {
        for (int index = 0; index < fontButtons.size(); index++) {
            fontButtons.get(index).setTypeface(
                    SidebarTitleFonts.typefaceFor(FONT_KEYS[index], customFontFiles),
                    Typeface.NORMAL);
        }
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
        checkFont(currentFontKey == null ? FONT_KEYS[0] : currentFontKey);
        applyColors();
        dialog.show();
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
        if (listener != null) listener.onSave(trimmed, selectedFontKey());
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

        View content = dialog.findViewById(
                com.google.android.material.R.id.design_bottom_sheet);
        if (content != null) {
            content.setBackgroundColor(current.surfaceContainerLow);
        }
    }
}

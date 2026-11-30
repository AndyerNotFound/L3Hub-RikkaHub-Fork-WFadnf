package me.rerere.rikkahub.ui.views.chat;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import me.rerere.rikkahub.R;

/**
 * 昵称编辑的底部弹层。
 *
 * <p>上行是居中的大头像（点一下换头像），下行是 Outline 多行输入框改昵称。
 * 64 字上限，超了直接红字报错 —— 不是截断：用户看得见自己写了什么、为什么存不下去，
 * 比默默吞掉后半截好。
 *
 * <p>为什么这块是 Java 而不是 Compose：侧栏本体已经是 View 体系，弹层跟着走同一套，
 * 颜色从 {@link NativeChatTheme} 灌进来才和侧栏一致。头像本身仍是 Compose 的
 * {@code UIAvatar}（选图 / 裁剪 / emoji / URL 那一整套都在里面），由一个槽位挂进来。
 *
 * <p>槽位的挂载与销毁也归这里：{@link AvatarBinder} 只管把内容交给
 * {@link NativeComposeHost#mount}，弹层关掉时由 {@link #releaseAvatar()} 把组合一起收掉。
 * 弹层是独立窗口，{@code ComposeView} 拿不到宿主的组合 —— 只搬 owner 不够，
 * 头像一进组合就会因为读不到 {@code LocalToaster} 而崩。
 */
public final class NativeNicknameSheet {

    /** 昵称长度上限。与 {@code counterMaxLength} 保持一致。 */
    public static final int MAX_NICKNAME_LENGTH = 64;

    /**
     * 头像槽位的回调：由桥接层把 Compose 内容挂进容器。
     *
     * <p>容器每次 show 都是空的，挂载走 {@link NativeComposeHost#mount}，别自己
     * {@code new ComposeView} —— 少了父组合，头像进组合就崩。
     */
    public interface AvatarBinder {
        void bindAvatar(@NonNull ViewGroup container);
    }

    /** 弹层上的动作。 */
    public interface Listener {
        /** 用户点了保存，且昵称合法。参数是 trim 过的。 */
        void onSave(@NonNull String nickname);
    }

    private final BottomSheetDialog dialog;
    private final TextInputLayout nameLayout;
    private final TextInputEditText nameField;
    private final TextView avatarHint;
    private final MaterialButton saveButton;
    private final MaterialButton cancelButton;

    @Nullable private Listener listener;
    @Nullable private NativeChatTheme theme;
    @Nullable private AvatarBinder avatarBinder;
    @Nullable private View avatarSlot;

    public NativeNicknameSheet(@NonNull Context context) {
        // BottomSheetDialog 自己会套一层 ThemeOverlay.Material3.BottomSheetDialog，
        // 所以这里传进来的必须是 Material 主题的 Context（rememberNativeChatContext 那份）。
        dialog = new BottomSheetDialog(context);
        View content = LayoutInflater.from(context)
                .inflate(R.layout.l3_native_nickname_sheet, null, false);
        dialog.setContentView(content);

        nameLayout = content.findViewById(R.id.l3_native_sheet_name_layout);
        nameField = content.findViewById(R.id.l3_native_sheet_name);
        avatarHint = content.findViewById(R.id.l3_native_sheet_avatar_hint);
        saveButton = content.findViewById(R.id.l3_native_sheet_save);
        cancelButton = content.findViewById(R.id.l3_native_sheet_cancel);
        avatarSlot = content.findViewById(R.id.l3_native_sheet_avatar);

        // 输入时实时校验：超长当场变红，不用等按保存
        nameField.addTextChangedListener(new android.text.TextWatcher() {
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

        // 弹层关掉（保存、取消、点外面、按返回）就把头像那一段组合收掉：
        // 窗口已经没了，再等 detach 去收会晚一拍，DisposableEffect 的清理也跟着拖
        dialog.setOnDismissListener(d -> releaseAvatar());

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

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    /** 头像槽位：每次 show 都会重挂一次，因为 ComposeView 不能跨弹层复用。 */
    public void setAvatarBinder(@Nullable AvatarBinder binder) {
        this.avatarBinder = binder;
    }

    /**
     * 打开弹层。
     *
     * @param currentNickname 当前昵称，作为输入框的初值
     */
    public void show(@NonNull String currentNickname) {
        nameField.setText(currentNickname);
        // 光标落在末尾：直接接着改，不用先点一下
        nameField.setSelection(nameField.getText() == null ? 0 : nameField.getText().length());
        validate(nameField.getText() == null ? 0 : nameField.getText().length());
        applyColors();
        bindAvatar();
        dialog.show();
        // 同 NativeSidebarTitleSheet：show() 会把底板背景重铺一次，上色要排在它之后
        dialog.getWindow().getDecorView().post(this::applyColors);
    }

    public void dismiss() {
        if (dialog.isShowing()) dialog.dismiss();
    }

    public boolean isShowing() {
        return dialog.isShowing();
    }

    /** 把头像塞进槽位。每次 show 都重挂 —— ComposeView 不能跨弹层复用。 */
    private void bindAvatar() {
        if (!(avatarSlot instanceof ViewGroup)) return;
        ViewGroup container = (ViewGroup) avatarSlot;
        NativeComposeHost.disposeChildren(container);
        if (avatarBinder != null) avatarBinder.bindAvatar(container);
    }

    /** 收掉头像那一段组合。弹层关掉时调，容器本身留着下次 show 重挂。 */
    private void releaseAvatar() {
        if (avatarSlot instanceof ViewGroup) {
            NativeComposeHost.disposeChildren((ViewGroup) avatarSlot);
        }
    }

    /** 保存：trim 之后校验，过了才回调。 */
    private void commit() {
        String raw = nameField.getText() == null ? "" : nameField.getText().toString();
        String trimmed = raw.trim();
        if (!validate(trimmed.length())) return;
        if (listener != null) listener.onSave(trimmed);
        dismiss();
    }

    /**
     * 校验长度并同步错误态。
     *
     * @return 合法时 true
     */
    private boolean validate(int length) {
        boolean tooLong = length > MAX_NICKNAME_LENGTH;
        nameLayout.setError(tooLong
                ? dialog.getContext().getString(
                        R.string.l3_native_nickname_sheet_too_long, MAX_NICKNAME_LENGTH)
                : null);
        saveButton.setEnabled(!tooLong);
        return !tooLong;
    }

    /**
     * 把颜色从运行期调色板灌进来。
     *
     * <p>弹层里的 {@code ?attr} 解析的是静态主题（baseline 紫灰），跟侧栏那套运行期
     * 调色板对不上；这里逐项覆盖：描边、hint、计数器、错误色、按钮底色。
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

        // 描边：未聚焦 outline、聚焦 primary，与 M3 outlined 一致
        nameLayout.setBoxStrokeColorStateList(new ColorStateList(
                new int[][] {
                        new int[] {android.R.attr.state_focused},
                        new int[] {android.R.attr.state_hovered},
                        new int[] {}
                },
                new int[] {primary, onSurface, outline}));
        nameLayout.setHintTextColor(ColorStateList.valueOf(onSurfaceVariant));
        nameLayout.setCounterTextColor(ColorStateList.valueOf(onSurfaceVariant));
        // 超限时计数器本身也会变红（M3 的 counterOverflow 态），这里给它同一份 error
        nameLayout.setCounterOverflowTextColor(ColorStateList.valueOf(error));
        nameLayout.setErrorTextColor(ColorStateList.valueOf(error));
        if (nameField != null) {
            nameField.setTextColor(onSurface);
            nameField.setHintTextColor(onSurfaceVariant);
        }

        avatarHint.setTextColor(onSurfaceVariant);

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

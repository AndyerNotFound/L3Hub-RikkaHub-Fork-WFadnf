package me.rerere.rikkahub.ui.views.chat

import android.content.Context
import android.content.res.ColorStateList
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import me.rerere.rikkahub.R

/**
 * 昵称编辑的底部弹层。
 *
 * 上行是居中的大头像（点一下换头像），下行是 Outline 多行输入框改昵称。
 * 64 字上限，超了直接红字报错 —— 不是截断：用户看得见自己写了什么、为什么存不下去，
 * 比默默吞掉后半截好。
 *
 * 为什么这块还是 View 而不是 Compose：侧栏本体仍是 View 体系，弹层跟着走同一套，
 * 颜色从 [NativeChatTheme] 灌进来才和侧栏一致。头像本身仍是 Compose 的
 * `UIAvatar`（选图 / 裁剪 / emoji / URL 那一整套都在里面），由一个槽位挂进来。
 *
 * 槽位的挂载与销毁也归这里：[AvatarBinder] 只管把内容交给
 * [NativeComposeHost.mount]，弹层关掉时由 [releaseAvatar] 把组合一起收掉。
 * 弹层是独立窗口，`ComposeView` 拿不到宿主的组合 —— 只搬 owner 不够，
 * 头像一进组合就会因为读不到 `LocalToaster` 而崩。
 */
class NativeNicknameSheet(context: Context) {

    /** 头像槽位的回调：由桥接层把 Compose 内容挂进容器。 */
    fun interface AvatarBinder {
        /**
         * 容器每次 show 都是空的，挂载走 [NativeComposeHost.mount]，
         * 别自己 new ComposeView —— 少了父组合，头像进组合就崩。
         */
        fun bindAvatar(container: ViewGroup)
    }

    /** 弹层上的动作。 */
    fun interface Listener {
        /** 用户点了保存，且昵称合法。参数是 trim 过的。 */
        fun onSave(nickname: String)
    }    // BottomSheetDialog 自己会套一层 ThemeOverlay.Material3.BottomSheetDialog，
    // 所以这里传进来的必须是 Material 主题的 Context（rememberNativeChatContext 那份）。
    private val dialog = BottomSheetDialog(context)
    private val nameLayout: TextInputLayout
    private val nameField: TextInputEditText
    private val avatarHint: TextView
    private val saveButton: MaterialButton
    private val cancelButton: MaterialButton
    private val avatarSlot: View?

    private var listener: Listener? = null
    private var theme: NativeChatTheme? = null
    private var avatarBinder: AvatarBinder? = null

    init {
        val content = LayoutInflater.from(context)
            .inflate(R.layout.l3_native_nickname_sheet, null, false)
        dialog.setContentView(content)

        nameLayout = content.findViewById(R.id.l3_native_sheet_name_layout)
        nameField = content.findViewById(R.id.l3_native_sheet_name)
        avatarHint = content.findViewById(R.id.l3_native_sheet_avatar_hint)
        saveButton = content.findViewById(R.id.l3_native_sheet_save)
        cancelButton = content.findViewById(R.id.l3_native_sheet_cancel)
        avatarSlot = content.findViewById(R.id.l3_native_sheet_avatar)

        // 输入时实时校验：超长当场变红，不用等按保存
        nameField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                validate(s?.length ?: 0)
            }
        })

        saveButton.setOnClickListener { commit() }
        cancelButton.setOnClickListener { dismiss() }

        // 弹层关掉（保存、取消、点外面、按返回）就把头像那一段组合收掉：
        // 窗口已经没了，再等 detach 去收会晚一拍，DisposableEffect 的清理也跟着拖
        dialog.setOnDismissListener { releaseAvatar() }

        // 键盘弹起时整块上推，输入框不会被盖住
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    /** 弹层要读的调色板。必须在 [show] 之前设。 */
    fun setTheme(value: NativeChatTheme?) {
        theme = value
        applyColors()
    }

    /**
     * 保存回调。
     *
     * 保留 `setXxx` 方法名而不是 Kotlin 属性：调用点写的是
     * `setListener(object : NativeNicknameSheet.Listener { ... })`，
     * 改成属性会让那边变成 `listener = ...`，一次语言迁移不该顺手改调用点。
     */
    fun setListener(value: Listener?) {
        listener = value
    }

    /** 头像槽位：每次 show 都会重挂一次，因为 ComposeView 不能跨弹层复用。 */
    fun setAvatarBinder(binder: AvatarBinder?) {
        avatarBinder = binder
    }

    /**
     * 打开弹层。
     *
     * @param currentNickname 当前昵称，作为输入框的初值
     */
    fun show(currentNickname: String) {
        nameField.setText(currentNickname)
        // 光标落在末尾：直接接着改，不用先点一下
        nameField.setSelection(nameField.text?.length ?: 0)
        validate(nameField.text?.length ?: 0)
        applyColors()
        bindAvatar()
        dialog.show()
        // 同 NativeHomeTitleSheet：show() 会把底板背景重铺一次，上色要排在它之后
        dialog.window?.decorView?.post { applyColors() }
    }

    fun dismiss() {
        if (dialog.isShowing) dialog.dismiss()
    }

    val isShowing: Boolean get() = dialog.isShowing

    /** 把头像塞进槽位。每次 show 都重挂 —— ComposeView 不能跨弹层复用。 */
    private fun bindAvatar() {
        val container = avatarSlot as? ViewGroup ?: return
        NativeComposeHost.disposeChildren(container)
        avatarBinder?.bindAvatar(container)
    }

    /** 收掉头像那一段组合。弹层关掉时调，容器本身留着下次 show 重挂。 */
    private fun releaseAvatar() {
        (avatarSlot as? ViewGroup)?.let(NativeComposeHost::disposeChildren)
    }

    /** 保存：trim 之后校验，过了才回调。 */
    private fun commit() {
        val trimmed = nameField.text?.toString().orEmpty().trim()
        if (!validate(trimmed.length)) return
        listener?.onSave(trimmed)
        dismiss()
    }

    /**
     * 校验长度并同步错误态。
     *
     * @return 合法时 true
     */
    private fun validate(length: Int): Boolean {
        val tooLong = length > MAX_NICKNAME_LENGTH
        nameLayout.error = if (tooLong) {
            dialog.context.getString(R.string.l3_native_nickname_sheet_too_long, MAX_NICKNAME_LENGTH)
        } else {
            null
        }
        saveButton.isEnabled = !tooLong
        return !tooLong
    }

    /**
     * 把颜色从运行期调色板灌进来。
     *
     * 弹层里的 `?attr` 解析的是静态主题（baseline 紫灰），跟侧栏那套运行期
     * 调色板对不上；这里逐项覆盖：描边、hint、计数器、错误色、按钮底色。
     */
    private fun applyColors() {
        val current = theme ?: return

        val onSurface = current.onSurface
        val onSurfaceVariant = current.onSurfaceVariant
        val primary = current.primary
        val onPrimary = current.onPrimary
        val outline = current.outline
        val error = current.error

        // 描边：未聚焦 outline、聚焦 primary，与 M3 outlined 一致
        nameLayout.setBoxStrokeColorStateList(
            ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_focused),
                    intArrayOf(android.R.attr.state_hovered),
                    intArrayOf(),
                ),
                intArrayOf(primary, onSurface, outline),
            ),
        )
        nameLayout.setHintTextColor(ColorStateList.valueOf(onSurfaceVariant))
        nameLayout.setCounterTextColor(ColorStateList.valueOf(onSurfaceVariant))
        // 超限时计数器本身也会变红（M3 的 counterOverflow 态），这里给它同一份 error
        nameLayout.setCounterOverflowTextColor(ColorStateList.valueOf(error))
        nameLayout.setErrorTextColor(ColorStateList.valueOf(error))
        nameField.setTextColor(onSurface)
        nameField.setHintTextColor(onSurfaceVariant)

        avatarHint.setTextColor(onSurfaceVariant)

        saveButton.backgroundTintList = ColorStateList.valueOf(primary)
        saveButton.setTextColor(onPrimary)
        saveButton.rippleColor = ColorStateList.valueOf((onPrimary and 0x00FFFFFF) or 0x1F000000)
        cancelButton.setTextColor(primary)

        // 底板：底色要跟运行期调色板走，但 setBackgroundColor 会把主题那份带形状的
        // 背景整个换掉 —— 圆角跟着一起没，顶部成了直角。按同一份形状重造一个
        val sheet: View? = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet)
        if (sheet != null) {
            NativeSheetBackground.apply(
                sheet,
                current.surfaceContainerLow,
                dialog.context.resources.displayMetrics.density,
            )
        }
    }

    companion object {
        /** 昵称长度上限。与 `counterMaxLength` 保持一致。 */
        const val MAX_NICKNAME_LENGTH: Int = 64
    }
}

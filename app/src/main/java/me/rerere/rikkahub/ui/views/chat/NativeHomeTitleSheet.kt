package me.rerere.rikkahub.ui.views.chat

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.AbsoluteSizeSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import me.rerere.rikkahub.R
import kotlin.math.roundToInt

/**
 * 侧边栏标题的底部弹层：改标题 + 选字体。
 *
 * 版式：上行 Outline 单行输入框（24 字上限），中间一排连接式单选按钮选字体，
 * 最后是取消 / 保存。
 *
 * 为什么故意不写 `android:maxLength`：那是硬截断，用户敲到第 25 个字就没反应了，
 * 也看不到「为什么」。这里让它照打，靠 `counterMaxLength` 把计数器变红、
 * 再加一行 error 说明 —— 与昵称那个弹层同一套做法。
 *
 * 字体那四档直接复用界面偏好设置里的「聊天字体」（`ChatFontFamily`）：
 * 默认 / 衬线体 / 等宽 / 自定义。文案与样字也一样 —— 每颗按钮上行一个 Aa、
 * 下行档位名，整颗用该档自己的字渲染。选「自定义」但还没导入过字体时，
 * 由宿主拉起系统文件选择器（导入走的是设置页那一份实现），弹层自己只负责喊一声。
 *
 * 为什么这块是 View 而不是 Compose：侧栏本体已经是 View 体系，弹层跟着走同一套，
 * 颜色从 [NativeChatTheme] 灌进来才和侧栏一致。
 */
class NativeHomeTitleSheet(context: Context) {

    /** 弹层上的动作。 */
    interface Listener {
        /**
         * 用户点了保存，且标题合法。
         *
         * @param title   trim 过的标题
         * @param fontKey 选中的字体（`ChatFontFamily` 的枚举名）
         */
        fun onSave(title: String, fontKey: String)

        /**
         * 用户选了「自定义」但一款字体都没导入。
         *
         * 由宿主拉起系统文件选择器 —— 与设置页「聊天字体」走同一条导入路径，
         * 只是入口不同。弹层自己不碰 ActivityResult：那属于页面层的事。
         */
        fun onPickCustomFont()
    }

    // BottomSheetDialog 自己会套一层 ThemeOverlay.Material3.BottomSheetDialog，
    // 所以这里传进来的必须是 Material 主题的 Context（rememberNativeChatContext 那份）。
    private val dialog = BottomSheetDialog(context)
    private val titleLayout: TextInputLayout
    private val titleField: TextInputEditText
    private val heading: TextView
    private val fontLabel: TextView
    private val fontGroup: MaterialButtonToggleGroup
    private val saveButton: MaterialButton
    private val cancelButton: MaterialButton

    /** 四颗字体按钮，顺序与 [FONT_KEYS] 对应。 */
    private val fontButtons = ArrayList<MaterialButton>()

    /** 自定义字体的绝对路径，按回退顺序。只有 CUSTOM 那一颗用得上。 */
    private val customFontFiles = ArrayList<String>()

    /**
     * 用户点了「自定义」但因为还没有字体被送去导入，正在等结果。
     *
     * 这期间勾选暂时退回默认 —— 让人盯着一颗「已选中」但保存时会被回落的按钮，
     * 比看到它自己弹回去更费解。导入成功（[setCustomFontFiles] 收到非空列表）后
     * 再自动勾回 CUSTOM。
     */
    private var awaitingCustomFont = false

    /** 正在按外部状态勾选（[checkFont]）。用来挡掉程序化触发的那次 checked 回调。 */
    private var programmaticCheck = false

    private var listener: Listener? = null
    private var theme: NativeChatTheme? = null

    init {
        val content = LayoutInflater.from(context)
            .inflate(R.layout.l3_native_home_title_sheet, null, false)
        dialog.setContentView(content)

        heading = content.findViewById(R.id.l3_native_home_title_sheet_heading)
        titleLayout = content.findViewById(R.id.l3_native_home_title_layout)
        titleField = content.findViewById(R.id.l3_native_home_title_field)
        fontLabel = content.findViewById(R.id.l3_native_home_title_font_label)
        fontGroup = content.findViewById(R.id.l3_native_home_title_font_group)
        saveButton = content.findViewById(R.id.l3_native_home_title_save)
        cancelButton = content.findViewById(R.id.l3_native_home_title_cancel)

        fontButtons.add(content.findViewById(R.id.l3_native_home_title_font_default))
        fontButtons.add(content.findViewById(R.id.l3_native_home_title_font_serif))
        fontButtons.add(content.findViewById(R.id.l3_native_home_title_font_monospace))
        fontButtons.add(content.findViewById(R.id.l3_native_home_title_font_custom))
        applyFontSamples()

        // 输入时实时校验：超长当场变红，不用等按保存
        titleField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                validate(s?.length ?: 0)
            }
        })

        saveButton.setOnClickListener { commit() }
        cancelButton.setOnClickListener { dismiss() }

        // 「自定义」还没导入字体时把人送去导入。监听器挂在 group 上而不是按钮上：
        // ToggleGroup 的 checked 变化只有这一个出口。
        // 用 programmaticCheck 挡住 checkFont() 触发的程序化勾选 ——
        // 打开弹层时不该因为当前就是 CUSTOM 就先弹一次选择器。
        fontGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || programmaticCheck || listener == null) return@addOnButtonCheckedListener
            val custom = checkedId == R.id.l3_native_home_title_font_custom
            if (!custom) {
                awaitingCustomFont = false
                return@addOnButtonCheckedListener
            }
            if (customFontFiles.isNotEmpty()) return@addOnButtonCheckedListener
            // 没有字体可选：勾选先退回默认，等导入结果回来再由 setCustomFontFiles 勾上
            awaitingCustomFont = true
            checkFont(FONT_KEYS[0])
            listener?.onPickCustomFont()
        }

        // 键盘弹起时整块上推，输入框不会被盖住
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    /** 弹层要读的调色板。必须在 [show] 之前设。 */
    fun setTheme(value: NativeChatTheme?) {
        theme = value
        applyColors()
    }

    /**
     * 自定义字体的绝对路径，按回退顺序。
     *
     * 「自定义」那颗按钮要用它自己的字来写自己 —— 否则用户选之前根本看不到
     * 那款字长什么样。路径由桥接层从设置里解析好再传进来。
     */
    fun setCustomFontFiles(paths: List<String>) {
        if (customFontFiles == paths) return
        customFontFiles.clear()
        customFontFiles.addAll(paths)
        applyFontSamples()
        // 刚导入完，把刚才退回默认的勾选接回来
        if (awaitingCustomFont && customFontFiles.isNotEmpty()) {
            awaitingCustomFont = false
            checkFont(FONT_CUSTOM)
        }
    }

    /**
     * 保存回调。
     *
     * 保留 `setXxx` 方法名而不是 Kotlin 属性：调用点写的是
     * `setListener(object : NativeHomeTitleSheet.Listener { ... })`，
     * 改成属性会让那边变成 `listener = ...`，一次语言迁移不该顺手改调用点。
     */
    fun setListener(value: Listener?) {
        listener = value
    }

    /**
     * 打开弹层。
     *
     * @param currentTitle   当前标题，作为输入框的初值
     * @param currentFontKey 当前字体（`ChatFontFamily` 的枚举名），null 当作 DEFAULT
     */
    fun show(currentTitle: String, currentFontKey: String?) {
        titleField.setText(currentTitle)
        // 光标落在末尾：直接接着改，不用先点一下
        titleField.setSelection(titleField.text?.length ?: 0)
        validate(titleField.text?.length ?: 0)
        // 上一次「等导入」的标记不该跨次生效
        awaitingCustomFont = false
        checkFont(currentFontKey ?: FONT_KEYS[0])
        applyColors()
        dialog.show()
        // show() 会给 design_bottom_sheet 重铺一次背景（BottomSheetBehavior 自己的
        // MaterialShapeDrawable），把构造期上好的底板色盖回静态主题那一份 ——
        // 于是第一次打开是青绿、第二次才对。所以这一遍要排在 show() 之后，
        // 再等一帧让布局落定
        dialog.window?.decorView?.post { applyColors() }
    }

    fun dismiss() {
        if (dialog.isShowing) dialog.dismiss()
    }

    val isShowing: Boolean get() = dialog.isShowing

    /** 当前选中的字体。没选中任何一颗时给 DEFAULT。 */
    val selectedFontKey: String
        get() {
            val index = indexOfChecked()
            return if (index < 0) FONT_KEYS[0] else FONT_KEYS[index]
        }

    /**
     * 真正要写回去的字体。
     *
     * 选了「自定义」但一款字体都没有时回落默认：否则设置里存下 CUSTOM，
     * 下次加载又拿不到字体，正文和标题一起退回系统字 —— 用户以为选上了，其实什么都没变。
     * 在导入对话框里点取消就会走到这条路上。
     */
    private fun effectiveFontKey(): String {
        val key = selectedFontKey
        if (FONT_CUSTOM == key && customFontFiles.isEmpty()) return FONT_KEYS[0]
        return key
    }

    /**
     * 每颗字体按钮用自己那款字写自己：选之前就看得见效果，不用先切过去再看。
     *
     * 版式照设置页「聊天字体」那一块：上行一个 Aa 样字、下行档位名，两行字号不同。
     * 只写档位名是看不出差别的 —— 中文在系统的 Serif / Monospace 下常常回退到同一款字，
     * 用户点了「衬线」跟没点一样。Aa 是拉丁字母，四档的差异一眼就在。
     *
     * MaterialButton 是 TextView，一行里塞不下两种字号，所以用 [SpannableString]
     * 分行分号；整颗按钮的字体仍是该档自己的字，样字和名字一起变，看到的就是最终效果。
     *
     * 「自定义」那档在没有导入字体时退回系统默认字 —— 它本来也没有字可显示。
     */
    private fun applyFontSamples() {
        for (index in fontButtons.indices) {
            val button = fontButtons[index]
            button.text = fontSample(button.context, index)
            button.setTypeface(
                HomeTitleFonts.typefaceFor(FONT_KEYS[index], customFontFiles),
                Typeface.NORMAL,
            )
            // 布局里写的是单行（还没填内容时最省高度），这里按实际的两行改回来。
            // setSingleLine 没有对应的 getter，Kotlin 合成不出属性，只能直接调
            button.setSingleLine(false)
            button.maxLines = 2
            button.ellipsize = TextUtils.TruncateAt.END
            button.gravity = Gravity.CENTER
            button.setAllCaps(false)
            // 两行拼在同一个 TextView 里，默认的字体留白会把行距撑得很开
            button.setIncludeFontPadding(false)
        }
    }

    /**
     * 「Aa / 档位名」两行样字：上行 16sp、下行 10sp，与设置页那边的
     * titleMedium / labelSmall 对齐。
     *
     * 字号走 [AbsoluteSizeSpan] 而不是给按钮设 textSize：两行要不一样大，
     * 而按钮的 textSize 是整颗一起的。
     */
    private fun fontSample(context: Context, index: Int): CharSequence {
        val raw = "Aa\n" + context.getString(FONT_LABELS[index])
        val text = SpannableString(raw)
        text.setSpan(AbsoluteSizeSpan(sp(16)), 0, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(AbsoluteSizeSpan(sp(10)), 3, raw.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return text
    }

    private fun sp(value: Int): Int {
        val scaledDensity = dialog.context.resources.displayMetrics.scaledDensity
        return (value * scaledDensity).roundToInt()
    }

    /**
     * 勾上某一颗。传不认识的名字时退回 DEFAULT。
     *
     * 这是「按外部状态摆好」，不是用户动作：期间的 checked 回调要挡掉，
     * 否则打开弹层时若字体本来就是 CUSTOM 且没导过字，会先弹一句提示。
     */
    private fun checkFont(key: String) {
        var target = 0
        for (index in FONT_KEYS.indices) {
            if (FONT_KEYS[index].equals(key, ignoreCase = true)) {
                target = index
                break
            }
        }
        if (target >= fontButtons.size) return
        programmaticCheck = true
        try {
            // check 而不是给按钮逐个 setChecked：ToggleGroup 自己维护 checkedIds，
            // 绕过它直接设按钮的 checked 会让两边的状态对不上
            fontGroup.check(fontButtons[target].id)
        } finally {
            programmaticCheck = false
        }
    }

    /** 哪一颗被勾上了。没有时 -1。 */
    private fun indexOfChecked(): Int {
        val checkedId = fontGroup.checkedButtonId
        if (checkedId == View.NO_ID) return -1
        for (index in fontButtons.indices) {
            if (fontButtons[index].id == checkedId) return index
        }
        return -1
    }

    /** 保存：trim 之后校验，过了才回调。 */
    private fun commit() {
        val trimmed = titleField.text?.toString().orEmpty().trim()
        // validate 已经拦掉空与超长，这里再挡一次是因为按钮状态与输入长度之间
        // 只靠 TextWatcher 连着，中间隔了一次 trim —— 全是空格时长度不为 0，trim 完才是 0
        if (!validate(trimmed.length)) return
        listener?.onSave(trimmed, effectiveFontKey())
        dismiss()
    }

    /**
     * 校验长度并同步错误态。
     *
     * @return 合法时 true
     */
    private fun validate(length: Int): Boolean {
        if (length > MAX_TITLE_LENGTH) {
            titleLayout.error = dialog.context.getString(
                R.string.l3_native_home_title_too_long,
                MAX_TITLE_LENGTH,
            )
            saveButton.isEnabled = false
            return false
        }
        // 空标题存不下去：清空等于「没设过」，界面会回退到默认文案，
        // 用户却以为自己改成功了。所以按钮灰着拦住它。
        // 这里不弹红字：刚清空就报错太吵，按钮的状态已经说明了。
        titleLayout.error = null
        saveButton.isEnabled = length > 0
        return length > 0
    }

    /**
     * 把颜色从运行期调色板灌进来。
     *
     * 弹层里的 `?attr` 解析的是静态主题（baseline 紫灰），跟侧栏那套运行期
     * 调色板对不上；这里逐项覆盖：标题、描边、hint、计数器、错误色、按钮。
     */
    private fun applyColors() {
        val current = theme ?: return

        val onSurface = current.onSurface
        val onSurfaceVariant = current.onSurfaceVariant
        val primary = current.primary
        val onPrimary = current.onPrimary
        val outline = current.outline
        val error = current.error

        heading.setTextColor(onSurface)
        fontLabel.setTextColor(onSurfaceVariant)

        // 描边：未聚焦 outline、聚焦 primary，与 M3 outlined 一致
        titleLayout.setBoxStrokeColorStateList(
            ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_focused),
                    intArrayOf(android.R.attr.state_hovered),
                    intArrayOf(),
                ),
                intArrayOf(primary, onSurface, outline),
            ),
        )
        titleLayout.setHintTextColor(ColorStateList.valueOf(onSurfaceVariant))
        titleLayout.setCounterTextColor(ColorStateList.valueOf(onSurfaceVariant))
        // 超限时计数器本身也会变红（M3 的 counterOverflow 态），这里给它同一份 error
        titleLayout.setCounterOverflowTextColor(ColorStateList.valueOf(error))
        titleLayout.setErrorTextColor(ColorStateList.valueOf(error))
        titleField.setTextColor(onSurface)
        titleField.setHintTextColor(onSurfaceVariant)

        // 字体按钮：未选中透明底 + outline 边，选中 primaryContainer。
        // ToggleGroup 自己会画连接处的圆角与描边，这里只给内容色
        for (button in fontButtons) {
            button.setTextColor(
                ColorStateList(
                    arrayOf(
                        intArrayOf(android.R.attr.state_checked),
                        intArrayOf(),
                    ),
                    intArrayOf(current.onPrimaryContainer, onSurfaceVariant),
                ),
            )
            button.backgroundTintList = ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_checked),
                    intArrayOf(),
                ),
                intArrayOf(current.primaryContainer, Color.TRANSPARENT),
            )
            button.strokeColor = ColorStateList.valueOf(outline)
        }

        saveButton.backgroundTintList = ColorStateList.valueOf(primary)
        saveButton.setTextColor(onPrimary)
        saveButton.setRippleColor(
            ColorStateList.valueOf((onPrimary and 0x00FFFFFF) or 0x1F000000),
        )
        cancelButton.setTextColor(primary)

        // 底板：底色要跟运行期调色板走，但 setBackgroundColor 会把主题那份带形状的
        // 背景整个换掉 —— 圆角跟着一起没，顶部成了直角。按同一份形状重造一个
        val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
        if (sheet != null) {
            NativeSheetBackground.apply(
                sheet,
                current.surfaceContainerLow,
                dialog.context.resources.displayMetrics.density,
            )
        }
    }

    companion object {
        /**
         * 标题长度上限。与布局里的 `counterMaxLength` 保持一致。
         *
         * 24 个字：侧栏标题是单行、超出会省略，但改的时候要能写下一个完整的中文句子。
         * 12 那个档位连「与某某的对话记录」都放不下。
         */
        const val MAX_TITLE_LENGTH = 24

        /**
         * 字体四档，顺序与布局里的四颗按钮一一对应。
         *
         * 值是 `ChatFontFamily` 的枚举名 —— View 层不 import 那个业务枚举，
         * 桥接层负责名字与枚举之间的翻译。
         */
        val FONT_KEYS: List<String> = listOf("DEFAULT", "SERIF", "MONOSPACE", "CUSTOM")

        /**
         * 字体四档的标签，与 [FONT_KEYS] 一一对应。
         *
         * 文案借设置页「聊天字体」那一份 resource，不另写 —— 两边说的必须是同一件事，
         * 文案分叉了就成了两套设置。
         */
        private val FONT_LABELS = intArrayOf(
            R.string.setting_display_page_chat_font_family_default,
            R.string.setting_display_page_chat_font_family_serif,
            R.string.setting_display_page_chat_font_family_monospace,
            R.string.setting_display_page_chat_font_family_custom,
        )

        /** [FONT_KEYS] 里「自定义」那一档。 */
        private const val FONT_CUSTOM = "CUSTOM"
    }
}

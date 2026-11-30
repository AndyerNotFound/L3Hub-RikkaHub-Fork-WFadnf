package me.rerere.rikkahub.ui.views.chat

import android.animation.StateListAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.AttributeSet
import android.util.Log
import android.util.TypedValue
import android.view.DragAndDropPermissions
import android.view.DragEvent
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import androidx.core.view.ContentInfoCompat
import androidx.core.view.ViewCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.IdentityHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import me.rerere.rikkahub.R

/**
 * 原生（XML）输入卡，迁移自 Demo 的 `activity_main.xml` / `MainActivity.java`。
 *
 * 它是纯视图层：不持有业务状态，所有文字、选区、按钮可见性都由
 * `ui/components/ai/NativeChatComposer.kt` 从 `ChatInputState` 推下来，
 * 用户操作再通过 [Listener] 抛回去。Compose 侧的 `TextFieldState` 仍然是唯一真相。
 *
 * 两个刻意的实现选择：
 * - 输入框在这里创建（XML 的 TextInputLayout 故意留空）：只有子类才能覆写
 *   `onSelectionChanged` 与 `onCreateInputConnection`，把光标/选区同步回 Compose、
 *   并把输入法贴图接进来。Android 没有公开的选区监听器。
 * - 外部推文字时只在「真的不同」才 setText，并且全程用一个 suppress 标记挡住回调，
 *   避免每帧 setText 重置光标、打断输入法的 composing span。
 *
 * 内容入口有四条，最后都汇到 [Listener.onPasteImages] / [Listener.onPasteLongText]，
 * 短文本仍旧插进输入框并触发 TextWatcher 上报：
 * 1. 上下文菜单粘贴（`onTextContextMenuItem`）：所有 API 版本都走这条；
 *    `pasteAsPlainText` 只认文本，图片不会借这条通路变成附件；
 * 2. [ViewCompat.setOnReceiveContentListener]：API 31+ 由系统把剪贴板与拖拽内容交过来；
 *    API 26–30 上 androidx 把 listener 存成 view tag，由 AppCompat 的 `onReceiveContent` /
 *    `onDragEvent` 这两个公开入口转发，同样收得到；
 * 3. 拖拽（`onDragEvent`）：26–30 平台没有 receive content 通路，这里用
 *    [Activity.requestDragAndDropPermissions] 拿本窗口的读取授权，同步复制完立刻 release；
 *    31+ 交回系统原生通路，不插手；
 * 4. [InputConnectionCompat.createWrapper]：输入法自带的「贴图/GIF 键盘」走
 *    `commitContent`，这条覆盖全部 API。
 *
 * 一条 [ClipData] 按 item 逐个处理：图片和文本各走各的，不会「见到图片就整条吞掉」。
 * 重复投递只防同一次分发被 listener 回环重入（[handlingContent]），不做跨手势的时间窗去重：
 * 剪贴板里同一个 [ClipData] 实例会被用户连续粘贴两次，按实例 + 时间窗去重会吞掉第二次。
 * 复制到受管目录由 Kotlin 侧完成（`FilesManager.createChatFilesByContents`），
 * 这里只把 URI 抛出去：`content://` 这类临时授权不能存进消息里。
 *
 * 已知边界：原生 EditText 无法参与 Compose 的 text-composition 语义，内联补全面板
 * 挂在卡片外面（见 `NativeChatComposerHost`），由 `TextFieldState` 统一驱动。
 *
 * Ported from the "Neko chat demo" sample (MIT, Copyright (c) 2026 潇桦桉・洛｜WetherFlar);
 * see docs/licenses/neko-chat-demo-MIT.txt.
 */
class NativeChatComposer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    style: Int = STYLE_AGENT,
) : LinearLayout(context, attrs) {

    /** 用户操作与文字变化的出口，全部在主线程回调。 */
    interface Listener {
        /** 输入框文字变了：[text] 为当前全文，选区为 UTF-16 下标。 */
        fun onComposerTextChanged(text: String, selectionStart: Int, selectionEnd: Int)

        /** 只有选区变了（打字、长按选择、方向键）。反向选区时 [selectionStart] > [selectionEnd]。 */
        fun onComposerSelectionChanged(selectionStart: Int, selectionEnd: Int)

        fun onSendClick()

        fun onSendLongClick()

        fun onAttachClick()

        fun onQuickClick()

        fun onQuickLongClick()

        fun onFullscreenClick()

        fun onModelClick()

        fun onAsrClick()

        fun onInterjectClick()

        fun onEditChipClose()

        /** 点「正在编辑」chip 本体：打开思考内容编辑器（仅思考可编辑时 chip 可点）。 */
        fun onEditChipClick()

        fun onInputFocusChange(focused: Boolean)

        /** 软键盘的发送键或硬件回车（仅在 sendOnEnter 打开时）。 */
        fun onEditorSubmit()

        /** 待复制的图片/内容 URI：调用方负责复制进受管目录，这里不做持久化。 */
        fun onPasteImages(uris: List<Uri>)

        /** 粘贴的长文本：交给 Compose 侧转成文本附件。 */
        fun onPasteLongText(text: String)
    }

    /** 当前样式，供宿主判断是否要重挂视图。 */
    val composerStyle: Int = style

    private lateinit var editChip: Chip
    private lateinit var inputLayout: TextInputLayout
    private lateinit var field: TextInputEditText
    private lateinit var fullscreen: MaterialButton
    private lateinit var attach: MaterialButton
    private lateinit var quick: MaterialButton
    private lateinit var model: MaterialButton
    private lateinit var interject: MaterialButton
    private lateinit var asr: MaterialButton
    private lateinit var send: MaterialButton

    private var listener: Listener? = null
    private var theme: NativeChatTheme? = null

    // 上一次已经落过的调色板：NativeChatTheme 是不可变实例，按实例去重就不会每帧重刷 tint
    private var appliedTheme: NativeChatTheme? = null

    // 正在把一条 clip 往 listener 送：listener 若同步回调回本视图，不要再来一遍
    private var handlingContent = false

    // 同一次回车可能被 onEditorAction 与 onKey 各送一遍：按事件实例 + 极短窗口 + 文本选区去重
    private var lastSubmitEvent: KeyEvent? = null
    private var lastSubmitAt = 0L
    private var lastSubmitText = ""
    private var lastSubmitSelectionStart = 0
    private var lastSubmitSelectionEnd = 0

    // 回车 ACTION_DOWN 已被消费：对应的 ACTION_UP 也吞掉，免得 TextView 再补一次点击/换行
    private var enterUpConsumed = false

    // 按钮的 StateListAnimator 原实例：关动画时摘下来，恢复时装回去
    private val savedStateListAnimators = IdentityHashMap<View, StateListAnimator?>()
    private var animationsApplied = false
    private var animationsEffective = false

    private var suppress = false
    private var sendOnEnter = false
    private var pasteAsFile = false
    private var pasteLongTextThreshold = 1000
    private var showStop = false

    // 发送钮的「应该可用」状态：经典样式录音期间要临时置灰，恢复时按这个值还原
    private var sendEnabled = true
    private var editing = false
    private var reasoningEditable = false
    private var asrVisible = false
    private var asrRecording = false
    private var asrEnabled = true

    // 经典样式的输入框外壳（描边 + 圆角 + 底色都画在它身上）
    private var classicBox: View? = null

    // 经典样式里框里有没有字：只影响描边的深浅
    private var classicStrokeStrong = false

    init {
        orientation = VERTICAL
        LayoutInflater.from(context).inflate(
            if (style == STYLE_CLASSIC) {
                R.layout.l3_native_chat_composer_classic
            } else {
                R.layout.l3_native_chat_composer
            },
            this,
            true,
        )
        bindViews()
        createField(context)
        installReceiveContentListener()
        wireClicks()
    }

    // region 视图装配

    private fun bindViews() {
        editChip = findViewById(R.id.l3_native_edit_chip)
        inputLayout = findViewById(R.id.l3_native_input_layout)
        fullscreen = findViewById(R.id.l3_native_fullscreen)
        attach = findViewById(R.id.l3_native_btn_attach)
        quick = findViewById(R.id.l3_native_btn_quick)
        model = findViewById(R.id.l3_native_btn_model)
        interject = findViewById(R.id.l3_native_btn_interject)
        asr = findViewById(R.id.l3_native_btn_asr)
        send = findViewById(R.id.l3_native_btn_send)
        classicBox = findViewById<View>(R.id.l3_native_classic_box)
        // Chip 没有 closeIconContentDescription 这个 XML 属性，只有 setter
        editChip.setCloseIconContentDescription(
            context.getString(R.string.l3_native_composer_edit_chip_close),
        )
        // 默认不可点：只有在思考内容可编辑时，chip 本体才有「打开思考编辑器」这个语义
        editChip.isClickable = false
        editChip.isFocusable = false
    }

    private fun createField(context: Context) {
        val view = object : TextInputEditText(context) {
            override fun onSelectionChanged(selStart: Int, selEnd: Int) {
                super.onSelectionChanged(selStart, selEnd)
                val target = listener
                if (suppress || target == null) return
                // 反向选区（从后往前拖）的 selStart 大于 selEnd，原样上报，不要排序
                notifySelection(target, clamp(selStart), clamp(selEnd))
            }

            override fun onTextContextMenuItem(id: Int): Boolean {
                if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) {
                    // pasteAsPlainText 的语义是「只要纯文本」：这条通路上不能把图片变成附件
                    if (consumeClipboardPaste(id == android.R.id.paste)) return true
                }
                return super.onTextContextMenuItem(id)
            }

            /**
             * API 26–30 的拖拽入口。
             *
             * 31+ 平台在 `View.onDragEvent` 里把内容交给 OnReceiveContentListener，这里不插手。
             * 26–30 上 androidx 另有一条 AppCompat 通路（`AppCompatEditText.onDragEvent` →
             * `performReceiveContent`），但它依赖 listener 以 view tag 注册成功；这里自己申请
             * 本窗口的拖拽读取授权，不依赖那层转发，也不碰 `AppCompatReceiveContentHelper`
             * 这类 `@RestrictTo` 的内部 API。
             *
             * 权限只在这次 drop 内有效：request → 同步复制（[Listener.onPasteImages] 的契约
             * 是返回前复制完）→ release。图片/长文本被消费掉就 return true；纯短文本返回 false，
             * 交回 TextView 按落点插入。
             */
            override fun onDragEvent(event: DragEvent): Boolean {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
                    event.action == DragEvent.ACTION_DROP &&
                    event.localState == null
                ) {
                    val clip = event.clipData
                    if (clip != null && clip.itemCount > 0) {
                        val permissions = requestDropPermissions(event)
                        try {
                            // 图片/长文本在这里就消费掉；纯短文本交回 TextView 按落点插入
                            if (handleClip(clip, true)) return true
                            return super.onDragEvent(event)
                        } finally {
                            releaseDropPermissions(permissions)
                        }
                    }
                }
                return super.onDragEvent(event)
            }

            override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
                val base = super.onCreateInputConnection(outAttrs) ?: return null
                // 让支持贴图的输入法（GIF/表情键盘）知道这里收图片
                outAttrs.contentMimeTypes = arrayOf("image/*")
                // commitContent 走同一个出口：URI 还是送去受管复制，不在这里落盘
                return InputConnectionCompat.createWrapper(base, outAttrs) { info, flags, _ ->
                    handleCommitContent(info, flags)
                }
            }
        }
        field = view
        field.background = null
        // 经典样式是一行窄条：文字在框里竖直居中；两行卡片要顶对齐，
        // 多行时从第一行开始写，光标不会浮在中间
        field.gravity = if (composerStyle == STYLE_CLASSIC) {
            Gravity.CENTER_VERTICAL or Gravity.START
        } else {
            Gravity.TOP or Gravity.START
        }
        field.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SIZE_SP.toFloat())
        field.setLineSpacing(dp(2f).toFloat(), 1f)
        field.maxLines = 6
        field.minLines = 1
        field.setHorizontallyScrolling(false)
        field.isVerticalScrollBarEnabled = true
        if (composerStyle == STYLE_CLASSIC) {
            // 经典样式是一行窄条：文字区自己撑高会把整条撑开，最多四行就够
            field.maxLines = 4
        }
        field.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE
        inputLayout.addView(
            field,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
        )
        // 全屏按钮浮在输入框右上角，文字要提前让出这一块；addView 之后设，免得被
        // TextInputLayout 自己的 box 内边距算回去。
        //
        // 上下内边距取平均：FilledBox 的 EditText 样式是 24dp 上 / 10dp 下，
        // 那个不对称是给浮动 label 留的位置。这里关掉了 hint，label 不会出现，
        // 24dp 就变成文字上方一块空白，字看着往下掉。取平均之后总高度不变，
        // 文字回到垂直居中。
        val padV = (field.paddingTop + field.paddingBottom) / 2
        if (composerStyle == STYLE_CLASSIC) {
            // 经典样式的模型 / 语音 / 全屏都是 EditText 的兄弟节点（同一个框里的独立按钮），
            // 这里不必再为它们留位：左边 4dp 只用来和模型图标拉开一点，
            // 上下取 8dp 而不是上面的平均值 —— 那一半（17dp）是给浮动 label 留的高度，
            // 留着会把 44dp 的窄条撑到 54dp。
            field.setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
        } else {
            field.setPadding(field.paddingLeft, padV, dp(46f), padV)
        }
        // 提示文字用 EditText 自己的 hint，不用 TextInputLayout 的 placeholder。
        //
        // MDC 的 placeholder 只在「label 已收起」时才显示（hintExpanded=false，
        // 也就是聚焦或已有文字时）；静止的空态下 label 是展开的，placeholder 被压着
        // 一直不出现 —— 关掉 hint 之后这里就成了一块什么都没有的空白。
        //
        // hintEnabled=false 之后 TextInputLayout 不再代管 hint（isProvidingHint=false），
        // EditText 的 hint 由它自己画，空态就在框内显示，一打字自动消失。
        field.setHint(R.string.chat_input_placeholder)
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(s: Editable?) {
                val target = listener
                if (suppress || target == null) return
                notifyText(
                    target,
                    s?.toString().orEmpty(),
                    clamp(field.selectionStart),
                    clamp(field.selectionEnd),
                )
            }
        })
        field.setOnFocusChangeListener { _, hasFocus ->
            val target = listener ?: return@setOnFocusChangeListener
            try {
                target.onInputFocusChange(hasFocus)
            } catch (e: RuntimeException) {
                // 焦点回调里抛出去会直接崩在输入法事务里
                Log.w(TAG, "onInputFocusChange failed")
            }
        }
        // 软键盘发送键与硬件回车都走 handleEditorSubmit：同一次按键可能被两条通路各送一遍
        field.setOnEditorActionListener { _, actionId, event -> handleEditorSubmit(actionId, event) }
        // 硬件回车：多行 EditText 默认插换行，sendOnEnter 打开时才拦下来当发送
        field.setOnKeyListener { _, keyCode, event ->
            if (keyCode != KeyEvent.KEYCODE_ENTER) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_UP) {
                val consumed = enterUpConsumed
                enterUpConsumed = false
                return@setOnKeyListener consumed
            }
            val consumed = handleEditorSubmit(EditorInfo.IME_NULL, event)
            if (consumed) {
                // 吞掉的 DOWN 对应的 UP 也要吞：否则 TextView 会当成一次点击，可能再弹一次键盘
                enterUpConsumed = true
            }
            consumed
        }
        applyImeOptions()
    }

    /**
     * API 31+ 由系统把剪贴板/拖拽内容交过来；API 26–30 上 androidx 把 listener 与 MIME 白名单
     * 存成 view tag，由 AppCompat 的 `onReceiveContent` / `onDragEvent` 转发进来。
     * 就算这里注册不上，粘贴也还有 `onTextContextMenuItem` 与输入法 commitContent 兜底。
     */
    private fun installReceiveContentListener() {
        try {
            ViewCompat.setOnReceiveContentListener(field, RECEIVE_MIME_TYPES) { _, payload ->
                val clip = payload.clip
                if (clip == null || clip.itemCount == 0) {
                    payload
                } else {
                    // AppCompat 在 26–30 上用这个 flag 表示「按纯文本粘贴」：图片不能变成附件
                    val plainText =
                        (payload.flags and ContentInfoCompat.FLAG_CONVERT_TO_PLAIN_TEXT) != 0
                    if (handleClip(clip, !plainText)) null else payload
                }
            }
        } catch (e: RuntimeException) {
            // 注册不上不影响粘贴：上下文菜单与输入法 commitContent 是另外两条独立通路
            Log.w(TAG, "receive content listener registration failed")
        }
    }

    private fun wireClicks() {
        send.setOnClickListener { listener?.let { notifySend(it) } }
        send.setOnLongClickListener {
            val target = listener ?: return@setOnLongClickListener false
            notifySendLong(target)
            true
        }
        attach.setOnClickListener { listener?.let { notifySimple(it, Callback.ATTACH) } }
        // 经典样式一行里放不下第四颗按钮：快捷消息挂到附件的长按上，
        // 手势语义与原来那颗闪电按钮的「长按 = 把草稿当引导发出去」一致
        attach.setOnLongClickListener {
            val target = listener
            if (target == null || composerStyle != STYLE_CLASSIC) return@setOnLongClickListener false
            notifySimple(target, Callback.QUICK_LONG)
            true
        }
        quick.setOnClickListener { listener?.let { notifySimple(it, Callback.QUICK) } }
        quick.setOnLongClickListener {
            val target = listener ?: return@setOnLongClickListener false
            notifySimple(target, Callback.QUICK_LONG)
            true
        }
        fullscreen.setOnClickListener { listener?.let { notifySimple(it, Callback.FULLSCREEN) } }
        model.setOnClickListener { listener?.let { notifySimple(it, Callback.MODEL) } }
        asr.setOnClickListener {
            val target = listener ?: return@setOnClickListener
            // connecting / stopping 期间按钮是禁用的，这里再挡一层：
            // 重复点会开第二路录音，麦克风被两条流抢
            if (!asrEnabled || !asrVisible) return@setOnClickListener
            notifySimple(target, Callback.ASR)
        }
        interject.setOnClickListener { listener?.let { notifySimple(it, Callback.INTERJECT) } }
        editChip.setOnCloseIconClickListener {
            listener?.let { notifySimple(it, Callback.EDIT_CHIP_CLOSE) }
        }
        editChip.setOnClickListener {
            val target = listener ?: return@setOnClickListener
            if (!reasoningEditable) return@setOnClickListener
            notifySimple(target, Callback.EDIT_CHIP)
        }
    }

    // endregion

    // region 对外（Compose）接口

    fun setListener(value: Listener?) {
        listener = value
    }

    /**
     * 视图被 Compose 换掉/销毁时调：断开 listener，收回焦点与键盘。
     *
     * 输入法连接不单独保存：`onCreateInputConnection` 交给系统的那层 wrapper 每次都读
     * 本对象的 [listener]，这里把它置空之后，晚到的 `commitContent` 会直接返回
     * false，不会打到已经过期的 Compose 闭包上。
     */
    fun release() {
        listener = null
        handlingContent = false
        lastSubmitEvent = null
        lastSubmitAt = 0
        lastSubmitText = ""
        lastSubmitSelectionStart = 0
        lastSubmitSelectionEnd = 0
        enterUpConsumed = false
        if (!::field.isInitialized) return
        field.clearFocus()
        hideKeyboard()
    }

    /** 主题色与按钮 tint 只在这里落一次；主线程提供的 NativeChatTheme 是唯一色源。 */
    fun applyTheme(theme: NativeChatTheme) {
        if (appliedTheme === theme) return
        appliedTheme = theme
        this.theme = theme
        if (composerStyle == STYLE_CLASSIC) {
            // 经典样式：附件是中性的浅底圆钮（Operit 的 + 就是 surfaceVariant 底），
            // 发送是 primary 实心圆钮，其余都是无容器的图标钮
            tintNeutralCircle(attach, theme)
            theme.tintFilledButton(send)
            theme.tintIconButton(quick)
            theme.tintIconButton(fullscreen)
            theme.tintIconButton(asr)
            theme.tintIconButton(interject)
        } else {
            theme.tintIconButton(attach)
            theme.tintIconButton(quick)
            theme.tintIconButton(fullscreen)
            theme.tintIconButton(interject)
            theme.tintTonalButton(asr)
            theme.tintFilledButton(send)
        }
        theme.tintIconButton(model)
        // 模型胶囊的描边跟着调色板走；不设就是静态主题里那条 outline
        model.setStrokeColor(ColorStateList.valueOf(withAlpha(theme.outline, 0.5f)))
        editChip.setChipBackgroundColor(ColorStateList.valueOf(theme.secondaryContainer))
        editChip.setTextColor(theme.onSecondaryContainer)
        editChip.setChipIconTint(ColorStateList.valueOf(theme.onSecondaryContainer))
        editChip.setCloseIconTint(ColorStateList.valueOf(theme.onSecondaryContainer))
        field.setTextColor(theme.onSurface)
        // 输入框不画自己的容器：底板（Compose 那层 Surface）已经有圆角、描边和底色，
        // 这里再铺一层 surfaceContainerHighest 就成了「盒子套盒子」。
        //
        // 底色透明 + 指示线宽度 0（XML 里那两条），所以这里不需要再给
        // boxBackgroundColor / boxStrokeColor 接调色板 —— 没有东西可着色。
        // 文字色与 hint 色仍在 applyInputTextColors 里接。
        inputLayout.setBoxBackgroundColor(Color.TRANSPARENT)
        applyClassicBox(theme)
        applyInputTextColors(theme)
        applySendColors()
        applyAsrColors()
    }

    /**
     * 外部（ChatInputState / ASR / 编辑回填）推文字与选区。
     *
     * 文字相同就只补选区，不 setText：setText 会把光标挪到开头、并让输入法的
     * composing span 失效，等于每敲一下都打断一次输入。
     *
     * 选区两端各自夹到 `[0, length]`，不按 start 去挤 end：
     * 反向选区的 start 大于 end，一旦按 start 夹，选区方向就被掰正、长度也会变。
     */
    fun bindText(text: String, selectionStart: Int, selectionEnd: Int) {
        if (!::field.isInitialized) return
        val current = field.text?.toString().orEmpty()
        // 经典样式的描边深浅跟着「框里有没有字」走（Operit 也是这样）：
        // 空框用淡一点的描边，有字之后提亮，读起来是「这个框被用起来了」
        val active = theme
        if (composerStyle == STYLE_CLASSIC && active != null) {
            val hasText = text.isNotEmpty()
            if (hasText != classicStrokeStrong) {
                classicStrokeStrong = hasText
                applyClassicBox(active)
            }
        }
        if (current != text) {
            suppress = true
            try {
                field.setText(text)
                field.setSelection(
                    clampTo(selectionStart, text.length),
                    clampTo(selectionEnd, text.length),
                )
            } finally {
                suppress = false
            }
            return
        }
        val currentStart = clamp(field.selectionStart)
        val currentEnd = clamp(field.selectionEnd)
        val targetStart = clampTo(selectionStart, text.length)
        val targetEnd = clampTo(selectionEnd, text.length)
        if (currentStart == targetStart && currentEnd == targetEnd) return
        suppress = true
        try {
            field.setSelection(targetStart, targetEnd)
        } finally {
            suppress = false
        }
    }

    /** 发送中/空闲的图标与可用性，语义与 Compose 的 SendButton 一致。 */
    fun setSendState(showStop: Boolean, enabled: Boolean) {
        val previous = sendEnabled
        sendEnabled = enabled
        // 每次按键推一份快照，这里按结果去重：tint 会重新分配 ColorStateList，不必每帧来一遍
        if (this.showStop == showStop && previous == enabled) return
        this.showStop = showStop
        // 经典样式录音期间被临时置灰（见 setAsrState），恢复时按 sendEnabled 还原
        send.isEnabled = enabled && !(composerStyle == STYLE_CLASSIC && asrRecording)
        send.setIconResource(
            if (showStop) R.drawable.l3_native_ic_stop else R.drawable.l3_native_ic_send,
        )
        send.contentDescription = context.getString(
            if (showStop) R.string.l3_native_composer_stop else R.string.l3_native_composer_send,
        )
        applySendColors()
    }

    /**
     * 编辑态 chip。原生卡没有 EditingBanner，这里是唯一的编辑态提示与退出入口：
     * 关闭图标退出编辑；只有当思考内容可编辑（[reasoningEditable]）时，chip 本体
     * 才能点开思考编辑器 —— 否则点了没反应，等于给了一个假入口。
     */
    fun setEditing(editing: Boolean, label: CharSequence?, reasoningEditable: Boolean) {
        val visibilityChanged = this.editing != editing
        val reasoningChanged = this.reasoningEditable != reasoningEditable
        this.editing = editing
        this.reasoningEditable = reasoningEditable
        if (visibilityChanged) {
            editChip.visibility = if (editing) View.VISIBLE else View.GONE
        }
        // 文案只看 label：编辑对象换了（用户消息 -> 思考内容）但编辑状态没变时也要更新
        if (label != null && !TextUtils.equals(label, editChip.text)) {
            editChip.text = label
        }
        if (visibilityChanged || reasoningChanged) {
            // 可点性同时取决于「在编辑」与「思考可编辑」：两者任一变化都要重算
            val clickable = editing && reasoningEditable
            editChip.isClickable = clickable
            editChip.isFocusable = clickable
        }
    }

    /**
     * 语音输入按钮的三态：可见 / 录音中 / 可点。
     *
     * [visible] 为 false 时整颗按钮收起来（语音模式开着、或者 ASR 不可用）；
     * [enabled] 为 false 覆盖 connecting / stopping，这两个状态里再点会开第二路录音。
     */
    fun setAsrState(visible: Boolean, recording: Boolean, enabled: Boolean) {
        if (asrVisible == visible && asrRecording == recording && asrEnabled == enabled) return
        asrVisible = visible
        asrRecording = recording
        asrEnabled = enabled
        asr.visibility = if (visible) View.VISIBLE else View.GONE
        asr.isEnabled = enabled
        asr.alpha = if (enabled) 1f else 0.45f
        // 语音输入期间藏发送键，和 Compose 分支一致：录音时按发送没有意义
        // 经典样式例外：那一行只有这一颗动作钮，藏掉会留一个洞，
        // 改成置灰（录音结束自己恢复），位置不动
        if (composerStyle == STYLE_CLASSIC) {
            send.isEnabled = !recording && sendEnabled
            // 容器色是单一色值（不看 state），置灰要自己重新上一次色
            applySendColors()
        } else {
            send.visibility = if (recording) View.GONE else View.VISIBLE
        }
        applyAsrColors()
    }

    fun setInterjectVisible(visible: Boolean) {
        if ((interject.visibility == View.VISIBLE) == visible) return
        interject.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun setModelLabel(label: CharSequence?) {
        val text = label?.toString().orEmpty()
        if (composerStyle == STYLE_CLASSIC) {
            // 经典样式里这颗是 32dp 的图标钮：名字放进 contentDescription，
            // 写进 text 会把按钮撑开、把输入框挤窄
            val current = model.contentDescription
            if (current != null && text.contentEquals(current)) return
            model.contentDescription = text
            return
        }
        if (model.text != null && text.contentEquals(model.text)) return
        model.text = text
    }

    fun setFullscreenVisible(visible: Boolean) {
        if (composerStyle == STYLE_CLASSIC) {
            // 经典样式的全屏钮排在输入框里面：跟着焦点显隐会把文字区宽度一起改掉，
            // 键盘刚弹起的那一下文字就会重排。这里让它常驻，不参与显隐
            if (fullscreen.visibility != View.VISIBLE) fullscreen.visibility = View.VISIBLE
            return
        }
        if ((fullscreen.visibility == View.VISIBLE) == visible) return
        fullscreen.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun setSendOnEnter(enabled: Boolean) {
        if (sendOnEnter == enabled) return
        sendOnEnter = enabled
        applyImeOptions()
    }

    fun setPasteLongTextAsFile(enabled: Boolean, threshold: Int) {
        pasteAsFile = enabled
        pasteLongTextThreshold = max(1, threshold)
    }

    /**
     * 关闭 / 恢复按钮的按压抬升（StateListAnimator）动画。**主线程调用。**
     *
     * 系统打开「移除动画」时（[ValueAnimator.areAnimatorsEnabled] 为 false），
     * 即使传 true 也不恢复：系统偏好优先。关掉时缓存每个 View 原来的 StateListAnimator 实例，
     * 恢复时装回同一个实例，不是重新造一个——主题里自定义的动画不能丢。
     */
    fun setAnimationsEnabled(enabled: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Log.w(TAG, "setAnimationsEnabled must be called on the main thread")
            return
        }
        val effective = enabled && ValueAnimator.areAnimatorsEnabled()
        if (animationsApplied && animationsEffective == effective) return
        animationsApplied = true
        animationsEffective = effective
        for (view in animatedViews()) {
            if (effective) {
                val saved = savedStateListAnimators.remove(view)
                if (saved != null) view.stateListAnimator = saved
            } else {
                if (!savedStateListAnimators.containsKey(view)) {
                    savedStateListAnimators[view] = view.stateListAnimator
                }
                view.stateListAnimator = null
            }
        }
    }

    /** 跟随动画开关的按钮：卡片上的 MaterialButton 与编辑 chip。 */
    private fun animatedViews(): List<View> = listOf(
        editChip,
        fullscreen,
        attach,
        quick,
        model,
        interject,
        asr,
        send,
    )

    /** 发送/全屏前收起原生输入法的焦点与键盘（Compose 的 FocusManager 管不到这个 EditText）。 */
    fun clearInputFocus() {
        if (!::field.isInitialized) return
        field.clearFocus()
        hideKeyboard()
    }

    // endregion

    // region 内部

    private fun applyImeOptions() {
        if (!::field.isInitialized) return
        field.imeOptions = if (sendOnEnter) EditorInfo.IME_ACTION_SEND else EditorInfo.IME_ACTION_NONE
    }

    private fun applySendColors() {
        val active = theme ?: return
        if (showStop) {
            send.backgroundTintList = ColorStateList.valueOf(active.errorContainer)
            send.setIconTint(ColorStateList.valueOf(active.onErrorContainer))
            return
        }
        if (composerStyle == STYLE_CLASSIC) {
            // 经典样式的动作钮常驻主色：空框时降到 35%，读起来是「还按不动」，
            // 而不是 M3 filled 默认那种整颗变灰（那颗圆钮会掉出这一行的重心）
            // 录音期间同样降下来（见 setAsrState：那时按钮是置灰而不是隐藏）
            val ready = sendEnabled && !asrRecording
            send.backgroundTintList = ColorStateList.valueOf(
                if (ready) active.primary else withAlpha(active.primary, 0.35f),
            )
            send.setIconTint(
                ColorStateList.valueOf(
                    if (ready) active.onPrimary else withAlpha(active.onPrimary, 0.9f),
                ),
            )
        } else {
            active.tintFilledButton(send)
        }
    }

    private fun applyAsrColors() {
        val active = theme ?: return
        if (composerStyle == STYLE_CLASSIC) {
            // 经典样式的麦克风是输入框里的一颗无容器图标钮：录音时只换图标色，
            // 给它铺一块容器会在窄条里多出一个色块
            if (asrRecording) {
                asr.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
                asr.setIconTint(ColorStateList.valueOf(active.primary))
            } else {
                active.tintIconButton(asr)
            }
            return
        }
        if (asrRecording) {
            asr.backgroundTintList = ColorStateList.valueOf(active.primaryContainer)
            asr.setIconTint(ColorStateList.valueOf(active.onPrimaryContainer))
        } else {
            active.tintTonalButton(asr)
        }
    }

    /**
     * 经典样式的输入框外壳：1dp 描边 + 14dp 圆角 + 页面底色。
     *
     * Operit 的 classic 是「页面挖了个洞又描了道边」：框里是 surface、框外也是页面底色，
     * 靠一条 outline 把两者分开。这里照做 —— 底板那层卡片在经典样式下不铺底色，
     * 所以这个圆角矩形就是唯一的容器。
     *
     * 只用 [GradientDrawable]：不引额外 drawable 资源，描边色随调色板每帧可换。
     */
    private fun applyClassicBox(theme: NativeChatTheme) {
        val box = classicBox ?: return
        if (composerStyle != STYLE_CLASSIC) return
        val drawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14f).toFloat()
            setColor(theme.surface)
            // 空框用 outline 的 72%，有字之后用全值：和 Operit classic 的
            // `outline.copy(alpha = 0.72f) / outline` 是同一档
            val stroke = if (classicStrokeStrong) theme.outline else withAlpha(theme.outline, 0.72f)
            setStroke(max(1, dp(1f)), stroke)
        }
        box.background = drawable
    }

    /**
     * 中性圆钮：浅一档的容器底 + onSurfaceVariant 图标。
     *
     * 经典样式里附件按钮就落在页面底色上，用 primaryContainer 会抢走发送钮的主色；
     * 这里取 surfaceContainerHighest，读起来是「一个可以按的圆」，但不强调。
     */
    private fun tintNeutralCircle(button: MaterialButton, theme: NativeChatTheme) {
        button.backgroundTintList = ColorStateList(
            DISABLED_STATES,
            intArrayOf(withAlpha(theme.onSurface, 0.12f), theme.surfaceContainerHighest),
        )
        val foreground = ColorStateList(
            DISABLED_STATES,
            intArrayOf(withAlpha(theme.onSurface, 0.38f), theme.onSurfaceVariant),
        )
        button.setTextColor(foreground)
        button.setIconTint(foreground)
        button.setRippleColor(ColorStateList.valueOf(withAlpha(theme.onSurfaceVariant, 0.12f)))
    }

    /**
     * 提示色 / 光标 / 选区把手的 tint，尽量跟同一套 [NativeChatTheme]。
     *
     * 光标与选区把手只有 API 29+ 的公开 API（`setTextCursorDrawable`、
     * `setTextSelectHandle*`），29 以下保持系统默认：不反射、不碰隐藏属性。
     * 形状仍来自主题 attr 里的 drawable（只读 attr），这里只改 tint。
     */
    private fun applyInputTextColors(theme: NativeChatTheme) {
        if (!::field.isInitialized) return
        // 输入框是「无标题 Filled」：TextInputLayout 的 hint 关着，
        // 提示文字是 EditText 自己的 hint，所以着的是 hintTextColor。
        // 聚焦时提到 primary，平时 onSurfaceVariant，与 M3 的提示文字一致
        field.setHintTextColor(
            ColorStateList(
                FOCUSED_STATES,
                intArrayOf(theme.primary, theme.onSurfaceVariant),
            ),
        )
        // 选中文字的底色：primary 的 30%
        field.highlightColor = (theme.primary and 0x00ffffff) or SELECTION_HIGHLIGHT_ALPHA
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            // 拿不到主题 drawable 就不设：设成 null 会把系统默认的光标/把手弄没
            tintedCopy(themedDrawable(android.R.attr.textCursorDrawable), theme.primary)
                ?.let(field::setTextCursorDrawable)
            tintedCopy(themedDrawable(android.R.attr.textSelectHandle), theme.primary)
                ?.let(field::setTextSelectHandle)
            tintedCopy(themedDrawable(android.R.attr.textSelectHandleLeft), theme.primary)
                ?.let(field::setTextSelectHandleLeft)
            tintedCopy(themedDrawable(android.R.attr.textSelectHandleRight), theme.primary)
                ?.let(field::setTextSelectHandleRight)
        } catch (e: RuntimeException) {
            Log.w(TAG, "text decoration tint failed")
        }
    }

    /** 只读主题 attr 里的 drawable；拿不到就返回 null（调用方按「不设」处理）。 */
    private fun themedDrawable(attrRes: Int): Drawable? {
        val value = TypedValue()
        return try {
            if (!context.theme.resolveAttribute(attrRes, value, true)) return null
            if (value.resourceId == 0) return null
            context.getDrawable(value.resourceId)
        } catch (e: RuntimeException) {
            null
        }
    }

    /** 复制一份再 tint：主题里的 drawable 是共享实例，直接 tint 会改到别处。 */
    private fun tintedCopy(source: Drawable?, color: Int): Drawable? {
        if (source == null) return null
        val state = source.constantState
        val copy = (state?.newDrawable(resources) ?: source).mutate()
        copy.setTint(color)
        return copy
    }

    /**
     * 回车 / 发送键的统一入口：`onEditorAction` 与 `onKey` 两条通路都走这里。
     *
     * 去重只针对「同一次按键」：同一个 [KeyEvent] 实例，或者很短窗口内文本与选区都没变。
     * 用户明确按的第二下回车不会被吞——草稿被 accepted 之后是异步清空的，等它清完文本/选区就变了；
     * 长按回车下发的 `repeatCount > 0` 一律吞掉，不会连续发送。
     *
     * @return true 表示事件已被消费（调用方应返回 true），false 表示交回 TextView 默认处理
     */
    private fun handleEditorSubmit(actionId: Int, event: KeyEvent?): Boolean {
        if (!sendOnEnter) return false
        val enterEvent = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER
        if (event != null) {
            if (event.action != KeyEvent.ACTION_DOWN) return false
            // 长按回车下发的连续 ACTION_DOWN（repeatCount > 0）只认第一次
            if (enterEvent && event.repeatCount > 0) return true
            if (enterEvent && event.isShiftPressed) return false
        }
        if (!enterEvent &&
            actionId != EditorInfo.IME_ACTION_SEND &&
            actionId != EditorInfo.IME_ACTION_DONE
        ) {
            return false
        }
        val target = listener ?: return false
        val text = currentText()
        val selStart = clamp(field.selectionStart)
        val selEnd = clamp(field.selectionEnd)
        val now = SystemClock.uptimeMillis()
        // 同一个 KeyEvent 又被另一条通路送进来
        if (event != null && event === lastSubmitEvent) return true
        val sameSelection = text == lastSubmitText &&
            selStart == lastSubmitSelectionStart &&
            selEnd == lastSubmitSelectionEnd
        if (sameSelection && (now - lastSubmitAt) < SUBMIT_DEDUPE_WINDOW_MS) return true
        lastSubmitEvent = event
        lastSubmitAt = now
        lastSubmitText = text
        lastSubmitSelectionStart = selStart
        lastSubmitSelectionEnd = selEnd
        notifySubmit(target)
        return true
    }

    private fun currentText(): String {
        if (!::field.isInitialized) return ""
        return field.text?.toString().orEmpty()
    }

    /**
     * 上下文菜单「粘贴」：内容交给 [handleClip]，短文本仍让 EditText 自己插。
     *
     * `pasteAsPlainText` 传 `allowImages = false`：这条动作只认纯文本，
     * 图片不能从这里变成附件。
     */
    private fun consumeClipboardPaste(allowImages: Boolean): Boolean {
        return try {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager?
            val clip = manager?.primaryClip ?: return false
            handleClip(clip, allowImages)
        } catch (e: RuntimeException) {
            // 剪贴板在某些系统上会抛 SecurityException；退回 EditText 的默认粘贴
            Log.w(TAG, "clipboard read failed")
            false
        }
    }

    /**
     * 剪贴板 / 拖拽内容的统一出口，按 item 逐个处理：
     * - 图片 URI → [Listener.onPasteImages]（[allowImages] 为 false 时不算）；
     * - 长文本且开关打开 → [Listener.onPasteLongText]，转成文本附件；
     * - 其余文本 → 自己插进输入框，照常触发 TextWatcher 上报；
     * - 处理不了的 item（非图片 URI、Intent）不静默吞掉：记一条不含数据的 warn，
     *   并且一个 item 都没消费时返回 false，把整条交回平台默认处理。
     *
     * @return true 表示这条 clip 已被本卡消费，平台不要再插入；false 表示交回默认处理
     */
    private fun handleClip(clip: ClipData, allowImages: Boolean): Boolean {
        val target = listener ?: return false
        if (handlingContent) return false
        val images = ArrayList<Uri>()
        val text = StringBuilder()
        var unconsumed = 0
        for (i in 0 until clip.itemCount) {
            val item = clip.getItemAt(i)
            if (item == null) {
                unconsumed++
                continue
            }
            val uri = item.uri
            if (uri != null && allowImages && isImage(uri)) {
                images.add(uri)
                continue
            }
            val itemText = item.text
            if (itemText != null) {
                if (text.isNotEmpty()) text.append('\n')
                text.append(itemText)
                continue
            }
            // 非图片 URI / Intent：这里没有对应出口
            unconsumed++
        }
        val raw = text.toString()
        val hasImages = images.isNotEmpty()
        val longText = pasteAsFile && raw.length > pasteLongTextThreshold
        if (!hasImages && !longText) {
            // 没有需要特殊处理的内容（纯短文本等）：交给 EditText 默认插入
            return false
        }
        handlingContent = true
        try {
            if (raw.isNotEmpty() && !longText) {
                // 图文混贴：文本留在输入框里走 TextWatcher，不能因为带了图片就整条吞掉
                insertTextAtSelection(raw)
            }
            if (hasImages) {
                try {
                    target.onPasteImages(java.util.Collections.unmodifiableList(images))
                } catch (e: RuntimeException) {
                    // 复制失败由 Kotlin 侧提示，这里不能把异常抛到 UI 线程
                    Log.w(TAG, "onPasteImages failed")
                }
            }
            if (longText) {
                try {
                    target.onPasteLongText(raw)
                } catch (e: RuntimeException) {
                    Log.w(TAG, "onPasteLongText failed")
                }
            }
        } finally {
            handlingContent = false
        }
        if (unconsumed > 0) {
            Log.w(TAG, "clip has $unconsumed unhandled item(s)")
        }
        return true
    }

    /** 把文本插到当前选区。不设 [suppress]：这条插入要像用户输入一样触发 TextWatcher。 */
    private fun insertTextAtSelection(text: String) {
        if (!::field.isInitialized) return
        val editable = field.text ?: return
        val length = editable.length
        var start = field.selectionStart
        var end = field.selectionEnd
        if (start < 0 || start > length) start = length
        if (end < 0 || end > length) end = length
        editable.replace(min(start, end), max(start, end), text)
    }

    /**
     * 输入法 `commitContent`（GIF 键盘、表情键盘贴图）。
     *
     * 读授权是临时的，所以复制必须在回调返回之前完成：Kotlin 侧的
     * `onPasteImages` 会同步把内容复制进受管目录，这里才 `releasePermission`。
     */
    private fun handleCommitContent(info: InputContentInfoCompat?, flags: Int): Boolean {
        if (info == null) return false
        val target = listener ?: return false
        val image = try {
            info.description.hasMimeType("image/*")
        } catch (e: RuntimeException) {
            Log.w(TAG, "commitContent description unreadable")
            return false
        }
        // 只有图片走附件；其他类型交回输入法/EditText
        if (!image) return false
        var granted = false
        if ((flags and InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION) != 0) {
            try {
                info.requestPermission()
                granted = true
            } catch (e: Exception) {
                Log.w(TAG, "commitContent permission request failed")
                return false
            }
        }
        try {
            val uri = info.contentUri ?: return false
            try {
                target.onPasteImages(java.util.Collections.singletonList(uri))
            } catch (e: RuntimeException) {
                Log.w(TAG, "onPasteImages failed")
                return false
            }
            return true
        } finally {
            if (granted) {
                try {
                    info.releasePermission()
                } catch (e: Exception) {
                    // 授权已经随复制用完，释放失败不影响这次结果
                    Log.w(TAG, "commitContent permission release failed")
                }
            }
        }
    }

    /**
     * 申请本次拖拽对本窗口的读取授权（API 24+ 的公开 API）。
     *
     * 必须在 `ACTION_DROP` 分发期间、主线程调用；拿不到就返回 null，
     * 调用方照常尝试处理（URI 读不到会被当成处理不了的 item 跳过）。
     */
    private fun requestDropPermissions(event: DragEvent): DragAndDropPermissions? {
        return try {
            val activity = findActivity(context)
            if (activity == null) {
                Log.w(TAG, "drag permission: no activity in context chain")
                return null
            }
            activity.requestDragAndDropPermissions(event)
        } catch (e: RuntimeException) {
            Log.w(TAG, "drag permission request failed")
            null
        }
    }

    private fun releaseDropPermissions(permissions: DragAndDropPermissions?) {
        if (permissions == null) return
        try {
            permissions.release()
        } catch (e: RuntimeException) {
            Log.w(TAG, "drag permission release failed")
        }
    }

    private fun isImage(uri: Uri): Boolean {
        return try {
            val type = context.contentResolver.getType(uri)
            type != null && type.startsWith("image/")
        } catch (e: Exception) {
            // 跨 app 拖拽没拿到读取授权时这里会抛 SecurityException
            Log.w(TAG, "content type lookup failed")
            false
        }
    }

    /** 收键盘。没有 window token 时 hide 会静默失败（视图还没 attach），直接跳过。 */
    private fun hideKeyboard() {
        if (!::field.isInitialized) return
        val token: IBinder = field.windowToken ?: return
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager?
        if (imm == null) return
        try {
            imm.hideSoftInputFromWindow(token, 0)
        } catch (e: RuntimeException) {
            Log.w(TAG, "hideSoftInputFromWindow failed")
        }
    }

    /** 一次性回调的枚举，避免每个按钮各写一个 try/catch。 */
    private enum class Callback {
        ATTACH,
        QUICK,
        QUICK_LONG,
        FULLSCREEN,
        MODEL,
        ASR,
        INTERJECT,
        EDIT_CHIP_CLOSE,
        EDIT_CHIP,
    }

    private fun notifySimple(target: Listener, callback: Callback) {
        try {
            when (callback) {
                Callback.ATTACH -> target.onAttachClick()
                Callback.QUICK -> target.onQuickClick()
                Callback.QUICK_LONG -> target.onQuickLongClick()
                Callback.FULLSCREEN -> target.onFullscreenClick()
                Callback.MODEL -> target.onModelClick()
                Callback.ASR -> target.onAsrClick()
                Callback.INTERJECT -> target.onInterjectClick()
                Callback.EDIT_CHIP_CLOSE -> target.onEditChipClose()
                Callback.EDIT_CHIP -> target.onEditChipClick()
            }
        } catch (e: RuntimeException) {
            // 点击回调里抛出去会崩在 View 的 dispatchTouchEvent 里
            Log.w(TAG, "button callback failed")
        }
    }

    private fun notifySend(target: Listener) {
        try {
            target.onSendClick()
        } catch (e: RuntimeException) {
            Log.w(TAG, "onSendClick failed")
        }
    }

    private fun notifySendLong(target: Listener) {
        try {
            target.onSendLongClick()
        } catch (e: RuntimeException) {
            Log.w(TAG, "onSendLongClick failed")
        }
    }

    private fun notifySubmit(target: Listener) {
        try {
            target.onEditorSubmit()
        } catch (e: RuntimeException) {
            Log.w(TAG, "onEditorSubmit failed")
        }
    }

    private fun notifyText(target: Listener, text: String, start: Int, end: Int) {
        try {
            target.onComposerTextChanged(text, start, end)
        } catch (e: RuntimeException) {
            // 文本回调抛出去会把一次按键变成崩溃
            Log.w(TAG, "onComposerTextChanged failed")
        }
    }

    private fun notifySelection(target: Listener, start: Int, end: Int) {
        try {
            target.onComposerSelectionChanged(start, end)
        } catch (e: RuntimeException) {
            Log.w(TAG, "onComposerSelectionChanged failed")
        }
    }

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            resources.displayMetrics,
        ).roundToInt()

    // endregion

    companion object {
        /**
         * 「智能体」样式：两行卡片（输入框 + 模型胶囊 + 按钮组），见
         * `l3_native_chat_composer.xml`。
         */
        const val STYLE_AGENT = 0

        /**
         * 「经典」样式：一行窄条，输入框自带描边、按钮落在页面底色上，见
         * `l3_native_chat_composer_classic.xml`。
         */
        const val STYLE_CLASSIC = 1

        private const val TAG = "NativeChatComposer"

        private const val TEXT_SIZE_SP = 15

        /** 内容接收的 MIME 白名单：图片与文本，其余交给 EditText 自己处理。 */
        private val RECEIVE_MIME_TYPES = arrayOf("image/*", "text/*")

        /**
         * 同一次回车被两条通路各送一遍的时间窗。取值要短：草稿清空是异步的，
         * 窗口开大了会把用户明确按的第二下回车吞掉。
         */
        private const val SUBMIT_DEDUPE_WINDOW_MS = 120L

        /** 选中文字的底色：primary 的 30% 不透明。 */
        private const val SELECTION_HIGHLIGHT_ALPHA = 0x4D000000

        /** 两态：禁用、常态。M3 的 disabled 与 enabled 各一套色。 */
        private val DISABLED_STATES = arrayOf(
            intArrayOf(-android.R.attr.state_enabled),
            intArrayOf(),
        )

        /** 两态：聚焦、常态。提示文字用它分档。 */
        private val FOCUSED_STATES = arrayOf(
            intArrayOf(android.R.attr.state_focused),
            intArrayOf(),
        )

        private fun clamp(value: Int): Int = max(0, value)

        private fun clampTo(value: Int, max: Int): Int = max(0, min(value, max))

        /** 只改 alpha、保留 RGB：描边这类半透明色用它算，免得在调用点写位运算。 */
        private fun withAlpha(color: Int, alpha: Float): Int =
            (color and 0x00ffffff) or (Color.alpha(color) * alpha).roundToInt().shl(24)

        /** 沿 ContextWrapper 链找宿主 Activity：Compose 传下来的多半是 ContextThemeWrapper。 */
        private fun findActivity(context: Context): Activity? {
            var current: Context? = context
            while (current is ContextWrapper) {
                if (current is Activity) return current
                current = current.baseContext
            }
            return null
        }
    }
}

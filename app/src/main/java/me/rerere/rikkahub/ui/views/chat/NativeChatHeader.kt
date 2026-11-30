/*
 * Portions of the toolbar structure and popup behaviour are ported from the "Neko chat demo"
 * sample (activity_main.xml + MainActivity.java).
 *
 * MIT License, Copyright (c) 2026 潇桦桉・洛｜WetherFlar.
 * The full permission notice is carried in the project's license appendix.
 */
package me.rerere.rikkahub.ui.views.chat

import android.animation.StateListAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import com.google.android.material.button.MaterialButton
import com.google.android.material.tabs.TabLayout
import me.rerere.rikkahub.R
import kotlin.math.roundToInt

/**
 * The native chat header: a 64dp Material 3 Expressive toolbar row plus a 48dp fixed tab strip.
 *
 * The row is 64dp — the height every Compose TopAppBar in the app uses — not the demo's 56dp.
 *
 * This is a plain [View], not an Activity and not a Fragment host. It owns no page content,
 * no pager and no text field:
 *
 * - tab taps are reported through [Callbacks.onSelectTab]; the message body keeps living in
 *   Compose on the main thread, so switching a tab cannot clear a draft;
 * - [render] is silent — it never calls back into the caller, so a Compose recomposition that
 *   merely re-states the current selection cannot echo an `onSelectTab` back;
 * - every click, including folder selection and the overflow menu, is forwarded to the caller.
 *   Nothing here keeps a fake local state or posts a Snackbar/notice.
 *
 * Insets stay with the Compose bridge: this view installs no `setOnApplyWindowInsetsListener`
 * and does not consume insets. Colours come from [NativeChatTheme] (the Compose theme), applied
 * by [applyTheme].
 *
 * Lifetime: the view keeps no Activity reference of its own — [getContext] is only read while a
 * click is being handled. [release] drops the callbacks, the popup and the listeners on final
 * Compose disposal. Temporary detach only dismisses the popup, so reattaching the same view does
 * not silently lose its click listeners.
 */
class NativeChatHeader(context: Context) : LinearLayout(context) {

    /**
     * Everything the header can ask for. Implemented by the Kotlin bridge, which owns the real
     * navigation, sheet and confirm state.
     */
    interface Callbacks {
        /** @param tab one of [TAB_CHAT], [TAB_MAP], [TAB_MISSION], [TAB_USAGE]. */
        fun onSelectTab(tab: Int)

        fun onOpenHome()

        fun onNewChat()

        /** Model picker lives in the overflow menu, not on the toolbar. */
        fun onShowModelPicker()

        /** Stable folder identity, or null for the unassigned group. */
        fun onSelectFolder(folderId: String?)

        fun onCreateFolder()

        /** Real conversation details; a layout/status configuration entry, not a preset cycle. */
        fun onToggleDetails()

        /**
         * 点会话标题：打开重命名对话框。
         *
         * 和 [onToggleDetails] 分开：标题本身是「这条会话叫什么」，
         * 改它是最直接的动作；详情面板另有配置入口（右边那颗按钮）。
         */
        fun onRenameConversation()

        fun onShowTaskTree()

        fun onShowOverview()

        fun onExport()

        fun onDelete()

        fun onOpenSettings()
    }

    /**
     * One frame of header state. A fresh instance is built per Compose frame; the header copies
     * the values it needs and keeps nothing across frames.
     */
    class State {
        internal var title: String = ""
        internal var running: Boolean = false
        internal var folderNames: List<String> = emptyList()
        internal var folderIds: List<String> = emptyList()
        internal var selectedFolderIndex: Int = NativeChatHeader.FOLDER_UNCATEGORIZED
        internal var hasMessages: Boolean = false
        internal var selectedTab: Int = NativeChatHeader.TAB_CHAT

        fun title(value: String?): State = apply { title = value ?: "" }

        fun running(value: Boolean): State = apply { running = value }

        /** Labels in the same order as folderIds; callbacks always report the stable identity. */
        fun folderNames(value: List<String>?): State = apply { folderNames = value ?: emptyList() }

        fun folderIds(value: List<String>): State = apply { folderIds = value }

        fun selectedFolderIndex(value: Int): State = apply { selectedFolderIndex = value }

        fun hasMessages(value: Boolean): State = apply { hasMessages = value }

        /** 0 chat, 1 map, 2 mission, 3 usage. Out-of-range values leave the tabs untouched. */
        fun selectedTab(value: Int): State = apply { selectedTab = value }
    }

    private val homeButton: MaterialButton
    private val folderButton: MaterialButton
    private val sessionButton: MaterialButton
    private val configButton: MaterialButton
    private val newChatButton: MaterialButton
    private val overflowButton: MaterialButton
    private val tabs: NativeChatTabs
    private val toolbarRow: View
    private val toolbarButtons: Array<MaterialButton>
    private val buttonAnimators: Array<StateListAnimator>
    private var animationsEnabled = true

    private var callbacks: Callbacks? = null
    private var theme: NativeChatTheme? = null

    private var folderNames: List<String> = emptyList()
    private var folderIds: List<String> = emptyList()
    private var selectedFolderIndex = FOLDER_UNCATEGORIZED
    private var hasMessages = false
    private var running = false

    private var openPopup: PopupWindow? = null
    private var clickListenersWired = false
    private var tabListenerAttached = false
    private var suppressTabCallback = false
    private var sessionIconId: Int

    // Identity key for the palette pass. NativeChatTheme is immutable and only rebuilt when the
    // Compose colour scheme changes, so identity is enough to skip re-tinting on every streaming
    // recomposition — each tint call allocates three ColorStateLists.
    private var appliedTheme: NativeChatTheme? = null

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.TRANSPARENT)
        // Same 2dp lift as the demo's top_bar; the surface colour itself comes from the theme.
        elevation = dp(2f).toFloat()

        LayoutInflater.from(context).inflate(R.layout.l3_native_chat_header, this, true)

        toolbarRow = findViewById(R.id.l3_native_toolbar_row)
        homeButton = findViewById(R.id.l3_native_btn_home)
        folderButton = findViewById(R.id.l3_native_btn_folder)
        sessionButton = findViewById(R.id.l3_native_btn_session)
        configButton = findViewById(R.id.l3_native_btn_config)
        newChatButton = findViewById(R.id.l3_native_btn_new_chat)
        overflowButton = findViewById(R.id.l3_native_btn_more)
        tabs = findViewById(R.id.l3_native_tabs)

        toolbarButtons = arrayOf(
            homeButton,
            folderButton,
            sessionButton,
            configButton,
            newChatButton,
            overflowButton,
        )
        buttonAnimators = Array(toolbarButtons.size) { index -> toolbarButtons[index].stateListAnimator }

        sessionIconId = R.drawable.l3_native_ic_check_circle

        setupTabs()
        attachTabListener()
        wireClickListeners()
    }

    // ---------------------------------------------------------------- public surface

    /**
     * Applies the active Compose palette. Safe to call on every frame; material tint setters are
     * idempotent and cheap enough not to allocate beyond the state lists.
     */
    fun applyTheme(value: NativeChatTheme?) {
        if (appliedTheme === value) return
        dismissPopup()
        appliedTheme = value
        theme = value
        if (value == null) return
        setBackgroundColor(value.surface)
        toolbarRow.setBackgroundColor(value.surface)
        tabs.setBackgroundColor(Color.TRANSPARENT)
        tabs.setSelectedTabIndicatorColor(value.primary)
        tabs.setTabTextColors(value.onSurfaceVariant, value.primary)
        tabs.setTabRippleColor(ColorStateList.valueOf(withAlpha(value.primary, 0.12f)))

        value.tintIconButton(homeButton)
        value.tintIconButton(configButton)
        value.tintIconButton(newChatButton)
        value.tintIconButton(overflowButton)
        value.tintFilledButton(folderButton)
        applySessionTint()
    }

    /**
     * Silent state push. Updates the title, the running icon, the folder label, the overflow
     * availability and the selected tab without invoking any callback: a recomposition that
     * re-states the current values must not look like a user tap.
     */
    fun render(state: State, value: Callbacks?) {
        // Replacing the field (instead of mutating a remembered holder) is what keeps the
        // listeners from calling into a stale lambda after Compose hands over a newer one.
        callbacks = value
        wireClickListeners()
        attachTabListener()

        val shown = state.title.ifEmpty { context.getString(R.string.l3_native_session_untitled) }
        setTextIfChanged(sessionButton, shown)

        applyRunning(state.running)

        if (folderIds != state.folderIds || folderNames != state.folderNames) dismissPopup()
        folderNames = ArrayList(state.folderNames)
        folderIds = ArrayList(state.folderIds)
        selectedFolderIndex = state.selectedFolderIndex
        setTextIfChanged(folderButton, folderLabel(selectedFolderIndex, folderNames))

        // Read on popup build, so an old frame cannot leave Export/Delete enabled on an empty chat.
        hasMessages = state.hasMessages

        selectTabSilently(state.selectedTab)
    }

    /**
     * Drops everything that could outlive the screen: the popup, the callbacks, the click and tab
     * listeners, the cached folder names. Called by the Compose bridge on final release, not on
     * temporary detach; a later [render] can restore both listener sets if necessary.
     */
    fun release() {
        dismissPopup()
        callbacks = null
        clearClickListeners()
        tabs.clearOnTabSelectedListeners()
        tabListenerAttached = false
        theme = null
        appliedTheme = null
        folderNames = emptyList()
        folderIds = emptyList()
        selectedFolderIndex = FOLDER_UNCATEGORIZED
        hasMessages = false
    }

    /** Currently selected tab index, or [TAB_CHAT] when the strip is not built yet. */
    val selectedTab: Int
        get() {
            val position = tabs.selectedTabPosition
            return if (position >= 0) position else TAB_CHAT
        }

    // ---------------------------------------------------------------- wiring

    private fun wireClickListeners() {
        if (clickListenersWired) return
        homeButton.setOnClickListener { callbacks?.onOpenHome() }
        folderButton.setOnClickListener { showFolderMenu(it) }
        // 标题按钮改标题；配置按钮仍打开会话详情。
        sessionButton.setOnClickListener { callbacks?.onRenameConversation() }
        configButton.setOnClickListener { callbacks?.onToggleDetails() }
        newChatButton.setOnClickListener { callbacks?.onNewChat() }
        overflowButton.setOnClickListener { showSessionMenu(it) }
        clickListenersWired = true
    }

    private fun clearClickListeners() {
        homeButton.setOnClickListener(null)
        folderButton.setOnClickListener(null)
        sessionButton.setOnClickListener(null)
        configButton.setOnClickListener(null)
        newChatButton.setOnClickListener(null)
        overflowButton.setOnClickListener(null)
        clickListenersWired = false
    }

    private fun setupTabs() {
        val labels = intArrayOf(
            R.string.l3_native_tab_chat,
            R.string.l3_native_tab_map,
            R.string.l3_native_tab_mission,
            R.string.l3_native_tab_usage,
        )
        tabs.removeAllTabs()
        for (index in 0 until TAB_COUNT) {
            tabs.addTab(tabs.newTab().setText(labels[index]))
        }
    }

    private fun attachTabListener() {
        if (tabListenerAttached) return
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                if (suppressTabCallback) return
                val position = tab.position
                if (position in 0 until TAB_COUNT) callbacks?.onSelectTab(position)
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {
                // Selection is the only thing the caller needs to hear about.
            }

            override fun onTabReselected(tab: TabLayout.Tab) {
                // Re-tapping the current tab is not a page change.
            }
        })
        tabListenerAttached = true
    }

    /** Selects a tab on behalf of the caller without emitting [Callbacks.onSelectTab]. */
    private fun selectTabSilently(index: Int) {
        if (index < 0 || index >= TAB_COUNT) return
        val tab = tabs.getTabAt(index)
        if (tab == null || tab.isSelected) return
        suppressTabCallback = true
        try {
            tab.select()
        } finally {
            suppressTabCallback = false
        }
    }

    // ---------------------------------------------------------------- menus

    fun setAnimationsEnabled(enabled: Boolean) {
        val next = enabled && ValueAnimator.areAnimatorsEnabled()
        if (animationsEnabled == next) return
        animationsEnabled = next
        tabs.setAnimationsEnabled(next)
        for (index in toolbarButtons.indices) {
            toolbarButtons[index].stateListAnimator = if (next) buttonAnimators[index] else null
        }
    }

    private fun showFolderMenu(anchor: View) {
        val activeTheme = theme ?: return
        if (callbacks == null) return
        dismissPopup()
        val entries = ArrayList<NativeChatPopup.Entry>()
        entries.add(
            NativeChatPopup.Entry(
                context.getString(R.string.l3_native_folder_uncategorized),
                true,
                selectedFolderIndex == FOLDER_UNCATEGORIZED,
                false,
            ) { callbacks?.onSelectFolder(null) },
        )
        for (index in 0 until minOf(folderIds.size, folderNames.size)) {
            // Stable identity from the menu's snapshot, never a new frame's list index.
            val id = folderIds[index]
            entries.add(
                NativeChatPopup.Entry(folderNames[index], true, index == selectedFolderIndex, false) {
                    callbacks?.onSelectFolder(id)
                },
            )
        }
        entries.add(
            NativeChatPopup.Entry(
                context.getString(R.string.l3_native_folder_new),
                true,
                false,
                false,
            ) { callbacks?.onCreateFolder() },
        )
        openPopup = NativeChatPopup.show(anchor, activeTheme, entries, animationsEnabled)
    }

    private fun showSessionMenu(anchor: View) {
        val activeTheme = theme ?: return
        if (callbacks == null) return
        dismissPopup()
        val entries = ArrayList<NativeChatPopup.Entry>()
        entries.add(
            NativeChatPopup.Entry(
                context.getString(R.string.l3_native_menu_details),
                true,
                false,
                false,
            ) { callbacks?.onToggleDetails() },
        )
        entries.add(
            NativeChatPopup.Entry(
                context.getString(R.string.l3_native_menu_task_tree),
                true,
                false,
                false,
            ) { callbacks?.onShowTaskTree() },
        )
        entries.add(
            NativeChatPopup.Entry(
                context.getString(R.string.l3_native_menu_overview),
                hasMessages,
                false,
                false,
            ) { if (hasMessages) callbacks?.onShowOverview() },
        )
        entries.add(
            NativeChatPopup.Entry(
                context.getString(R.string.l3_native_menu_model),
                true,
                false,
                false,
            ) { callbacks?.onShowModelPicker() },
        )
        entries.add(
            NativeChatPopup.Entry(
                context.getString(R.string.l3_native_menu_export),
                hasMessages,
                false,
                false,
            ) { if (hasMessages) callbacks?.onExport() },
        )
        entries.add(
            NativeChatPopup.Entry(
                context.getString(R.string.l3_native_menu_delete),
                hasMessages,
                false,
                true,
            ) { if (hasMessages) callbacks?.onDelete() },
        )
        entries.add(
            NativeChatPopup.Entry(
                context.getString(R.string.l3_native_menu_settings),
                true,
                false,
                false,
            ) { callbacks?.onOpenSettings() },
        )
        openPopup = NativeChatPopup.show(anchor, activeTheme, entries, animationsEnabled)
    }

    private fun dismissPopup() {
        val popup = openPopup
        openPopup = null
        popup?.dismiss()
    }

    // ---------------------------------------------------------------- small helpers

    private fun applyRunning(value: Boolean) {
        // Only the transition matters: the icon, the description and the title tint are all a
        // function of this one bit, so an unchanged frame costs nothing.
        if (running == value) return
        running = value
        val icon = if (value) R.drawable.l3_native_ic_sync else R.drawable.l3_native_ic_check_circle
        if (sessionIconId != icon) {
            sessionButton.setIconResource(icon)
            sessionIconId = icon
        }
        applySessionTint()
        val description = context.getString(
            if (value) R.string.l3_native_cd_session_running else R.string.l3_native_cd_session,
        )
        if (!TextUtils.equals(sessionButton.contentDescription, description)) {
            sessionButton.contentDescription = description
        }
    }

    /**
     * The title is a text button rather than an icon button, so it needs its own foreground:
     * body colour for the label, primary while generating.
     */
    private fun applySessionTint() {
        val value = theme ?: return
        sessionButton.setTextColor(ColorStateList.valueOf(value.onSurface))
        sessionButton.setIconTint(
            ColorStateList.valueOf(if (running) value.primary else value.onSurfaceVariant),
        )
        sessionButton.setRippleColor(ColorStateList.valueOf(withAlpha(value.primary, 0.12f)))
    }

    private fun folderLabel(index: Int, names: List<String>): String {
        if (index in names.indices) return names[index]
        return context.getString(R.string.l3_native_folder_uncategorized)
    }

    private fun setTextIfChanged(button: MaterialButton, text: CharSequence) {
        if (!TextUtils.equals(button.text, text)) button.text = text
    }

    private fun withAlpha(color: Int, alpha: Float): Int =
        (color and 0x00ffffff) or (Color.alpha(color) * alpha).roundToInt().shl(24)

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).roundToInt()

    override fun onDetachedFromWindow() {
        // A temporary detach must not disable the toolbar; only its window-bound popup is closed.
        dismissPopup()
        super.onDetachedFromWindow()
    }

    companion object {
        /** Tab indices shared with Compose: 0 chat, 1 map, 2 mission, 3 usage. */
        const val TAB_CHAT = 0
        const val TAB_MAP = 1
        const val TAB_MISSION = 2
        const val TAB_USAGE = 3

        internal const val TAB_COUNT = 4

        /** Folder popup result meaning "no folder" / null folder id. */
        const val FOLDER_UNCATEGORIZED = -1
    }
}

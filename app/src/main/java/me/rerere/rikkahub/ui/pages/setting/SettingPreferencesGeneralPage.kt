package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import me.rerere.rikkahub.IM_MODE_PREFERENCE
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.BackgroundEffectType
import me.rerere.rikkahub.data.datastore.ChatScrollMode
import me.rerere.rikkahub.data.datastore.CornerStyle
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.HapticsStrength
import me.rerere.rikkahub.data.datastore.InputLayoutStyle
import me.rerere.rikkahub.data.datastore.SliderType
import me.rerere.rikkahub.data.datastore.SwitchType
import me.rerere.rikkahub.data.datastore.effectiveBackgroundEffect
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.animatedFormItem
import me.rerere.rikkahub.ui.components.ui.animatedSwitchItem
import me.rerere.rikkahub.ui.components.ui.AppSlider
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupValue
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.components.ui.NumberSlider
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.components.ui.shadow.Button
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.hooks.rememberSharedPreferenceBoolean
import me.rerere.rikkahub.ui.style.LargeFlexibleTopAppBar
import me.rerere.rikkahub.ui.style.RadioButton
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.adaptiveHorizontalPadding
import me.rerere.rikkahub.utils.AppLanguage
import me.rerere.rikkahub.utils.getActivity
import me.rerere.rikkahub.utils.hasDeviceCredential
import me.rerere.rikkahub.utils.plus
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.SaltModalSheet
import me.rerere.ui.components.rememberDialogDismiss
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel

@Composable
fun SettingPreferencesGeneralPage(embedded: Boolean = false, vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val deviceLockRequired = stringResource(R.string.setting_app_lock_requires_device_lock)
    var displaySetting by remember(settings) { mutableStateOf(settings.displaySetting) }
    var ttsPlaybackSpeed by remember(settings.defaultTTSPlaybackSpeed) {
        mutableFloatStateOf(settings.defaultTTSPlaybackSpeed)
    }

    fun updateDisplaySetting(setting: DisplaySetting) {
        displaySetting = setting
        vm.updateSettings { it.copy(displaySetting = setting) }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    

    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 全宽模式只留刘海安全区，普通模式补 16dp：CardGroup 自身不带外距
                .adaptiveHorizontalPadding(0.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            var editing by remember { mutableStateOf(false) }
            var nickname by remember { mutableStateOf("") }
            var avatar by remember { mutableStateOf(displaySetting.userAvatar) }
            val defaultName = stringResource(R.string.user_default_name)
            val name = displaySetting.userNickname.ifBlank { defaultName }
            val openEditor = {
                nickname = displaySetting.userNickname
                avatar = displaySetting.userAvatar
                editing = true
            }
            CardGroup {
                item(
                    onClick = openEditor,
                    leadingContent = {
                        UIAvatar(
                            name = name,
                            value = displaySetting.userAvatar,
                            avatarSize = 40.dp,
                            onClick = openEditor,
                        )
                    },
                    headlineContent = { Text(text = name, maxLines = 2) },
                    supportingContent = { Text(stringResource(R.string.setting_page_profile)) },
                )
            }
            SaltModalSheet(
                visible = editing,
                onDismissRequest = { editing = false },
                title = stringResource(R.string.setting_page_profile),
            ) {
                val focus = LocalFocusManager.current
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    UIAvatar(
                        name = nickname.trim().ifBlank { defaultName },
                        value = avatar,
                        avatarSize = 88.dp,
                        onClick = { focus.clearFocus() },
                        onUpdate = { avatar = it },
                    )
                    OutlinedTextField(
                        value = nickname,
                        onValueChange = { nickname = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.placeholder_nickname)) },
                        minLines = 2,
                        maxLines = 5,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { editing = false }) {
                            Text(stringResource(R.string.chat_page_cancel))
                        }
                        Button(onClick = {
                            updateDisplaySetting(
                                displaySetting.copy(userNickname = nickname.trim(), userAvatar = avatar)
                            )
                            editing = false
                        }) {
                            Text(stringResource(R.string.chat_page_save))
                        }
                    }
                }
            }

            var languageTag by remember { mutableStateOf(AppLanguage.currentTag(context)) }
            var showLanguageDialog by remember { mutableStateOf(false) }
            CardGroup {
                item(
                    onClick = { showLanguageDialog = true },
                    headlineContent = { Text(text = stringResource(R.string.setting_page_language)) },
                    trailingContent = {
                        CardGroupValue(
                            if (languageTag.isBlank()) {
                                stringResource(R.string.setting_page_language_system)
                            } else {
                                AppLanguage.displayName(languageTag)
                            }
                        )
                    },
                )
            }
            if (showLanguageDialog) {
                LanguagePickerDialog(
                    selected = languageTag,
                    onSelect = { tag ->
                        AppLanguage.setTag(context, tag)
                        languageTag = tag
                        showLanguageDialog = false
                        context.getActivity()?.recreate()
                    },
                    onDismiss = { showLanguageDialog = false },
                )
            }

            var imMode by rememberSharedPreferenceBoolean(IM_MODE_PREFERENCE, false)
            val navController = LocalNavController.current
            var createNewConversationOnStart by rememberSharedPreferenceBoolean(
                "create_new_conversation_on_start",
                true
            )
            CardGroup {
                switchItem(
                    checked = imMode,
                    onCheckedChange = {
                        imMode = it
                        navController.applyImMode(it)
                    },
                    supportingContent = { Text(stringResource(R.string.setting_page_im_mode_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_page_im_mode)) },
                )
                switchItem(
                    checked = createNewConversationOnStart,
                    onCheckedChange = { createNewConversationOnStart = it },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_create_new_conversation_on_start_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_create_new_conversation_on_start_title)) },
                )
                switchItem(
                    checked = displaySetting.sendOnEnter,
                    onCheckedChange = { updateDisplaySetting(displaySetting.copy(sendOnEnter = it)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_send_on_enter_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_send_on_enter_title)) },
                )
                switchItem(
                    checked = settings.enableMessageQueue,
                    onCheckedChange = { enabled ->
                        vm.updateSettings { it.copy(enableMessageQueue = enabled) }
                    },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_message_queue_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_message_queue_title)) },
                )
            }

            CardGroup {
                switchItem(
                    checked = displaySetting.showMessageJumper,
                    onCheckedChange = { updateDisplaySetting(displaySetting.copy(showMessageJumper = it)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_show_message_jumper_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_show_message_jumper_title)) },
                )
                    animatedSwitchItem(
                        visible = { displaySetting.showMessageJumper },
                        checked = displaySetting.messageJumperOnLeft,
                        onCheckedChange = { updateDisplaySetting(displaySetting.copy(messageJumperOnLeft = it)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_message_jumper_position_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_display_page_message_jumper_position_title)) },
                    )
                formItem(
                    headlineContent = { Text(stringResource(R.string.setting_display_page_chat_scroll_mode_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_chat_scroll_mode_desc)) },
                ) {
                    ConnectedChoiceButtons(
                        options = ChatScrollMode.entries,
                        selected = displaySetting.chatScrollMode,
                        onSelect = { updateDisplaySetting(displaySetting.copy(chatScrollMode = it)) },
                    ) { mode, selected ->
                        ConnectedChoiceLabel(
                            text = when (mode) {
                                ChatScrollMode.PIN_MESSAGE -> stringResource(R.string.setting_display_page_chat_scroll_mode_pin)
                                ChatScrollMode.FOLLOW_REPLY -> stringResource(R.string.setting_display_page_chat_scroll_mode_follow)
                            },
                            selected = selected,
                        )
                    }
                }
                switchItem(
                    checked = displaySetting.swipeToConversationMap,
                    onCheckedChange = { updateDisplaySetting(displaySetting.copy(swipeToConversationMap = it)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_swipe_to_conversation_map_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_swipe_to_conversation_map_title)) },
                )
                switchItem(
                    checked = displaySetting.swipeUpToNewChat,
                    onCheckedChange = { updateDisplaySetting(displaySetting.copy(swipeUpToNewChat = it)) },
                    supportingContent = { Text(stringResource(R.string.setting_swipe_up_new_chat_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_swipe_up_new_chat_title)) },
                )
            }

            CardGroup {
                formItem(
                    headlineContent = { Text(text = stringResource(R.string.setting_display_page_background_effect_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_background_effect_desc)) },
                ) {
                    ConnectedChoiceButtons(
                        options = BackgroundEffectType.entries,
                        selected = displaySetting.effectiveBackgroundEffect,
                        onSelect = { type ->
                            updateDisplaySetting(
                                displaySetting.copy(
                                    backgroundEffectType = type,
                                    enableBlurEffect = type != BackgroundEffectType.OFF,
                                )
                            )
                        },
                    ) { type, selected ->
                        ConnectedChoiceLabel(
                            text = when (type) {
                                BackgroundEffectType.OFF -> stringResource(R.string.setting_display_page_background_effect_off)
                                BackgroundEffectType.BLUR -> stringResource(R.string.setting_display_page_background_effect_blur)
                                BackgroundEffectType.GLASS -> stringResource(R.string.setting_display_page_background_effect_glass)
                            },
                            selected = selected,
                        )
                    }
                }
                    animatedFormItem(
                        visible = { displaySetting.effectiveBackgroundEffect == BackgroundEffectType.BLUR },
                        headlineContent = { Text(text = stringResource(R.string.setting_display_page_blur_opacity_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_blur_opacity_desc)) },
                        trailingContent = {
                            CardGroupValue("${(displaySetting.blurOpacity * 100).roundToInt()}%")
                        },
                    ) {
                        AppSlider(
                            value = displaySetting.blurOpacity,
                            onValueChange = {
                                updateDisplaySetting(displaySetting.copy(blurOpacity = it))
                            },
                            valueRange = 0f..1f,
                            steps = 19,
                        )
                    }
                    animatedFormItem(
                        visible = { displaySetting.effectiveBackgroundEffect == BackgroundEffectType.GLASS },
                        headlineContent = { Text(text = stringResource(R.string.setting_display_page_glass_opacity_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_glass_opacity_desc)) },
                        trailingContent = {
                            CardGroupValue("${(displaySetting.glassOpacity * 100).roundToInt()}%")
                        },
                    ) {
                        AppSlider(
                            value = displaySetting.glassOpacity,
                            onValueChange = {
                                updateDisplaySetting(displaySetting.copy(glassOpacity = it))
                            },
                            valueRange = 0f..1f,
                            steps = 19,
                        )
                    }
                switchItem(
                    checked = displaySetting.fullWidthComponents,
                    onCheckedChange = { updateDisplaySetting(displaySetting.copy(fullWidthComponents = it)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_full_width_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_full_width_title)) },
                )
                formItem(
                    headlineContent = { Text(text = stringResource(R.string.setting_display_page_input_layout_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_input_layout_desc)) },
                ) {
                    ConnectedChoiceButtons(
                        options = InputLayoutStyle.entries,
                        selected = displaySetting.inputLayoutStyle,
                        onSelect = { layout ->
                            updateDisplaySetting(displaySetting.copy(inputLayoutStyle = layout))
                        },
                    ) { layout, selected ->
                        ConnectedChoiceLabel(
                            text = when (layout) {
                                InputLayoutStyle.SINGLE -> stringResource(R.string.setting_display_page_input_layout_single)
                                InputLayoutStyle.DOUBLE -> stringResource(R.string.setting_display_page_input_layout_double)
                            },
                            selected = selected,
                        )
                    }
                }
                switchItem(
                    checked = displaySetting.enableMessageGenerationHapticEffect,
                    onCheckedChange = {
                        updateDisplaySetting(displaySetting.copy(enableMessageGenerationHapticEffect = it))
                    },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_enable_message_generation_haptic_effect_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_enable_message_generation_haptic_effect_title)) },
                )
                formItem(
                    headlineContent = { Text(text = stringResource(R.string.setting_display_page_haptics_strength_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_haptics_strength_desc)) },
                ) {
                    ConnectedChoiceButtons(
                        options = HapticsStrength.entries,
                        selected = displaySetting.hapticsStrength,
                        onSelect = { strength ->
                            updateDisplaySetting(displaySetting.copy(hapticsStrength = strength))
                        },
                    ) { strength, selected ->
                        ConnectedChoiceLabel(
                            text = when (strength) {
                                HapticsStrength.SYSTEM -> stringResource(R.string.setting_display_page_haptics_strength_system)
                                HapticsStrength.LIGHT -> stringResource(R.string.setting_display_page_haptics_strength_light)
                                HapticsStrength.STRONG -> stringResource(R.string.setting_display_page_haptics_strength_strong)
                            },
                            selected = selected,
                        )
                    }
                }
                // 轮廓：形状类型 / 边角大小 / 按压轮廓的节流，取自 ImageToolbox 的「布局」分组
                formItem(
                    headlineContent = { Text(text = stringResource(R.string.setting_display_page_corner_style_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_corner_style_desc)) },
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CornerStyle.entries.forEach { style ->
                            FilterChip(
                                selected = displaySetting.cornerStyle == style,
                                onClick = {
                                    updateDisplaySetting(displaySetting.copy(cornerStyle = style))
                                },
                                label = { Text(cornerStyleLabel(style)) },
                            )
                        }
                    }
                }
                formItem(
                    headlineContent = { Text(text = stringResource(R.string.setting_display_page_corner_scale_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_corner_scale_desc)) },
                    trailingContent = {
                        CardGroupValue("${(displaySetting.cornerScale * 100).roundToInt()}%")
                    },
                ) {
                    AppSlider(
                        value = displaySetting.cornerScale,
                        onValueChange = { scale ->
                            updateDisplaySetting(displaySetting.copy(cornerScale = scale))
                        },
                        valueRange = 0f..2f,
                    )
                }
                formItem(
                    headlineContent = { Text(text = stringResource(R.string.setting_display_page_corner_throttle_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_corner_throttle_desc)) },
                    trailingContent = {
                        CardGroupValue("${displaySetting.cornerAnimThrottle} ms")
                    },
                ) {
                    NumberSlider(
                        value = displaySetting.cornerAnimThrottle,
                        onValueChange = { throttle ->
                            updateDisplaySetting(displaySetting.copy(cornerAnimThrottle = throttle))
                        },
                        valueRange = 0..500,
                    )
                }
                formItem(
                    headlineContent = { Text(text = stringResource(R.string.setting_display_page_switch_type_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_switch_type_desc)) },
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SwitchType.entries.forEach { type ->
                            FilterChip(
                                selected = displaySetting.switchType == type,
                                onClick = {
                                    updateDisplaySetting(displaySetting.copy(switchType = type))
                                },
                                label = { Text(switchTypeLabel(type)) },
                            )
                        }
                    }
                }
                formItem(
                    headlineContent = { Text(text = stringResource(R.string.setting_display_page_slider_type_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_slider_type_desc)) },
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SliderType.entries.forEach { type ->
                            FilterChip(
                                selected = displaySetting.sliderType == type,
                                onClick = {
                                    updateDisplaySetting(displaySetting.copy(sliderType = type))
                                },
                                label = { Text(sliderTypeLabel(type)) },
                            )
                        }
                    }
                }
            }

            CardGroup {
                switchItem(
                    checked = displaySetting.skipCropImage,
                    onCheckedChange = { updateDisplaySetting(displaySetting.copy(skipCropImage = it)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_skip_crop_image_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_skip_crop_image_title)) },
                )
                switchItem(
                    checked = displaySetting.pasteLongTextAsFile,
                    onCheckedChange = { updateDisplaySetting(displaySetting.copy(pasteLongTextAsFile = it)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_paste_long_text_as_file_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_paste_long_text_as_file_title)) },
                )
                    animatedFormItem(
                        visible = { displaySetting.pasteLongTextAsFile },
                        headlineContent = { Text(text = stringResource(R.string.setting_display_page_paste_long_text_threshold_title)) },
                        trailingContent = {
                            CardGroupValue("${displaySetting.pasteLongTextThreshold}")
                        },
                    ) {
                        NumberSlider(
                            value = displaySetting.pasteLongTextThreshold,
                            onValueChange = {
                                updateDisplaySetting(displaySetting.copy(pasteLongTextThreshold = it))
                            },
                            valueRange = 100..10_000,
                        )
                    }
            }

            CardGroup {
                switchItem(
                    checked = displaySetting.enableVolumeKeyScroll,
                    onCheckedChange = { updateDisplaySetting(displaySetting.copy(enableVolumeKeyScroll = it)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_volume_key_scroll_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_volume_key_scroll_title)) },
                )
                    animatedFormItem(
                        visible = { displaySetting.enableVolumeKeyScroll },
                        headlineContent = { Text(text = stringResource(R.string.setting_display_page_volume_key_scroll_ratio)) },
                        trailingContent = {
                            CardGroupValue("${(displaySetting.volumeKeyScrollRatio * 100).toInt()}%")
                        },
                    ) {
                        AppSlider(
                            value = displaySetting.volumeKeyScrollRatio,
                            onValueChange = {
                                updateDisplaySetting(displaySetting.copy(volumeKeyScrollRatio = it))
                            },
                            valueRange = 0.25f..1.0f,
                            steps = 2,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
            }

            CardGroup(title = { Text(stringResource(R.string.setting_page_agent_settings)) }) {
                formItem(
                    headlineContent = { Text(text = stringResource(R.string.setting_page_agent_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_page_agent_desc)) },
                    trailingContent = {
                        CardGroupValue("${settings.subAgentMaxParallel}")
                    },
                ) {
                    NumberSlider(
                        value = settings.subAgentMaxParallel,
                        onValueChange = { value ->
                            vm.updateSettings { it.copy(subAgentMaxParallel = value) }
                        },
                        valueRange = 1..4,
                    )
                }
                formItem(
                    headlineContent = { Text(text = stringResource(R.string.setting_page_tool_parallel_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_page_tool_parallel_desc)) },
                    trailingContent = {
                        CardGroupValue("${settings.toolMaxParallel}")
                    },
                ) {
                    NumberSlider(
                        value = settings.toolMaxParallel,
                        onValueChange = { value ->
                            vm.updateSettings { it.copy(toolMaxParallel = value) }
                        },
                        valueRange = 1..12,
                    )
                }
                formItem(
                    headlineContent = { Text(text = stringResource(R.string.setting_page_agent_depth_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_page_agent_depth_desc)) },
                    trailingContent = {
                        CardGroupValue("${settings.subAgentMaxDepth}")
                    },
                ) {
                    NumberSlider(
                        value = settings.subAgentMaxDepth,
                        onValueChange = { value ->
                            vm.updateSettings { it.copy(subAgentMaxDepth = value) }
                        },
                        valueRange = 1..8,
                    )
                }
            }

            CardGroup(title = { Text(stringResource(R.string.setting_page_tts_settings)) }) {
                formItem(
                    headlineContent = { Text(text = stringResource(R.string.setting_tts_page_default_playback_speed)) },
                    supportingContent = { Text(stringResource(R.string.setting_tts_page_default_playback_speed_description)) },
                    trailingContent = {
                        CardGroupValue("x${"%.1f".format(ttsPlaybackSpeed)}")
                    },
                ) {
                    AppSlider(
                        value = ttsPlaybackSpeed,
                        onValueChange = {
                            ttsPlaybackSpeed = (it * 10).roundToInt() / 10f
                        },
                        onValueChangeFinished = {
                            vm.updateSettings {
                                it.copy(defaultTTSPlaybackSpeed = ttsPlaybackSpeed)
                            }
                        },
                        valueRange = 0.5f..2.0f,
                        steps = 14,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                switchItem(
                    checked = displaySetting.ttsOnlyReadQuoted,
                    onCheckedChange = { updateDisplaySetting(displaySetting.copy(ttsOnlyReadQuoted = it)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_tts_only_read_quoted_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_tts_only_read_quoted_title)) },
                )
                switchItem(
                    checked = displaySetting.ttsOnlyReadOutsideBrackets,
                    onCheckedChange = { updateDisplaySetting(displaySetting.copy(ttsOnlyReadOutsideBrackets = it)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_tts_read_outside_brackets_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_tts_read_outside_brackets_title)) },
                )
                switchItem(
                    checked = displaySetting.autoPlayTTSAfterGeneration,
                    onCheckedChange = { updateDisplaySetting(displaySetting.copy(autoPlayTTSAfterGeneration = it)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_auto_play_tts_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_auto_play_tts_title)) },
                )
                switchItem(
                    checked = displaySetting.voiceModeListenWhileReplying,
                    onCheckedChange = { updateDisplaySetting(displaySetting.copy(voiceModeListenWhileReplying = it)) },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_voice_listen_while_replying_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_voice_listen_while_replying_title)) },
                )
            }

            CardGroup(title = { Text(stringResource(R.string.setting_app_lock_title)) }) {
                switchItem(
                    checked = settings.appLockEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !context.hasDeviceCredential()) {
                            toaster.show(deviceLockRequired, ToastType.Warning)
                        } else {
                            vm.updateSettings { it.copy(appLockEnabled = enabled) }
                        }
                    },
                    supportingContent = { Text(stringResource(R.string.setting_app_lock_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_app_lock_switch)) },
                )
                    animatedFormItem(
                        visible = { settings.appLockEnabled },
                        headlineContent = { Text(text = stringResource(R.string.setting_app_lock_timeout)) },
                        supportingContent = { Text(stringResource(R.string.setting_app_lock_timeout_desc)) },
                    ) {
                        ConnectedChoiceButtons(
                            options = listOf(0, 1, 5, 15),
                            selected = settings.appLockTimeoutMinutes,
                            onSelect = { minutes ->
                                vm.updateSettings { it.copy(appLockTimeoutMinutes = minutes) }
                            },
                        ) { minutes, selected ->
                            ConnectedChoiceLabel(
                                text = if (minutes == 0) {
                                    stringResource(R.string.setting_app_lock_immediately)
                                } else {
                                    stringResource(R.string.setting_app_lock_minutes, minutes)
                                },
                                selected = selected,
                            )
                        }
                    }
            }

        }
    }
    if (embedded) {
        content()
    } else {
        Scaffold(
            topBar = {
                LargeFlexibleTopAppBar(
                    title = {
                        Text(stringResource(R.string.setting_page_preferences_general))
                    },
                    navigationIcon = {
                        BackButton()
                    },
                    scrollBehavior = scrollBehavior,
                    colors = CustomColors.topBarColors
                )
            },
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = CustomColors.topBarColors.containerColor
        ) { contentPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(contentPadding),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun LanguagePickerDialog(
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AnimatedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.setting_page_language)) },
        text = {
            val dismissThen = rememberDialogDismiss()
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                (listOf("") + AppLanguage.supportedTags).forEach { tag ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { dismissThen { onSelect(tag) } }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = tag == selected, onClick = { dismissThen { onSelect(tag) } })
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (tag.isBlank()) {
                                stringResource(R.string.setting_page_language_system)
                            } else {
                                AppLanguage.displayName(tag)
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            val dismissThen = rememberDialogDismiss()
            TextButton(onClick = { dismissThen { onDismiss() } }) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

/** 滑块类型标签；只给设置页用。 */
@Composable
private fun sliderTypeLabel(type: SliderType): String = stringResource(
    when (type) {
        SliderType.MATERIAL_YOU -> R.string.setting_display_page_slider_type_material_you
        SliderType.FANCY -> R.string.setting_display_page_slider_type_fancy
        SliderType.MATERIAL -> R.string.setting_display_page_slider_type_material
        SliderType.HYPEROS -> R.string.setting_display_page_slider_type_hyperos
    }
)

/** 开关类型标签；只给设置页用。 */
@Composable
private fun switchTypeLabel(type: SwitchType): String = stringResource(
    when (type) {
        SwitchType.MATERIAL_YOU -> R.string.setting_display_page_switch_type_material_you
        SwitchType.COMPOSE -> R.string.setting_display_page_switch_type_compose
        SwitchType.PIXEL -> R.string.setting_display_page_switch_type_pixel
        SwitchType.FLUENT -> R.string.setting_display_page_switch_type_fluent
        SwitchType.CUPERTINO -> R.string.setting_display_page_switch_type_cupertino
        SwitchType.LIQUID_GLASS -> R.string.setting_display_page_switch_type_liquid_glass
        SwitchType.HYPEROS -> R.string.setting_display_page_switch_type_hyperos
        SwitchType.ONE_UI -> R.string.setting_display_page_switch_type_one_ui
    }
)

/** 形状类型的中文/英文标签；只给设置页用，别在别处重复一份。 */
@Composable
private fun cornerStyleLabel(style: CornerStyle): String = stringResource(
    when (style) {
        CornerStyle.ROUNDED -> R.string.setting_display_page_corner_style_rounded
        CornerStyle.CUT -> R.string.setting_display_page_corner_style_cut
        CornerStyle.SQUIRCLE -> R.string.setting_display_page_corner_style_squircle
        CornerStyle.SMOOTH -> R.string.setting_display_page_corner_style_smooth
        CornerStyle.WAVY -> R.string.setting_display_page_corner_style_wavy
        CornerStyle.SCOOP -> R.string.setting_display_page_corner_style_scoop
        CornerStyle.NOTCH -> R.string.setting_display_page_corner_style_notch
    }
)


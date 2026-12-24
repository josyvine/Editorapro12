package com.vineyard.editoraPRO.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vineyard.editoraPRO.app.data.model.AppState
import com.vineyard.editoraPRO.app.data.model.TtsCatalog
import com.vineyard.editoraPRO.app.data.model.TtsVoice
import com.vineyard.editoraPRO.app.data.model.VoiceType
import com.vineyard.editoraPRO.app.data.model.VoiceTypeFilter
import com.vineyard.editoraPRO.app.ui.theme.EditoraAccent
import com.vineyard.editoraPRO.app.ui.theme.EditoraAccentCyan
import com.vineyard.editoraPRO.app.ui.theme.EditoraBg
import com.vineyard.editoraPRO.app.ui.theme.EditoraBorder
import com.vineyard.editoraPRO.app.ui.theme.EditoraDangerText
import com.vineyard.editoraPRO.app.ui.theme.EditoraMonoStyle
import com.vineyard.editoraPRO.app.ui.theme.EditoraSuccessGreen
import com.vineyard.editoraPRO.app.ui.theme.EditoraSurface
import com.vineyard.editoraPRO.app.ui.theme.EditoraSurface2
import com.vineyard.editoraPRO.app.ui.theme.EditoraTerminalBg
import com.vineyard.editoraPRO.app.ui.theme.EditoraTextMuted
import com.vineyard.editoraPRO.app.ui.theme.EditoraTextPrimary
import com.vineyard.editoraPRO.app.ui.theme.EditoraWarn
import java.util.Locale

/**
 * Collapsible TTS Voice Library card placed in Settings -> 2A. Server Models.
 * Matches Gemini API Keys (Auto-Cycle) minimize/expand UI and provides full live sync,
 * search, type filter, preview playback, custom voice deletion, and default voice selection.
 */
@Composable
fun TtsVoicesLibraryCard(
    state: AppState,
    onToggleExpanded: () -> Unit,
    onFetchLiveVoices: () -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onSelectFilter: (VoiceTypeFilter) -> Unit,
    onSelectDefaultVoice: (String) -> Unit,
    onPreviewVoice: (TtsVoice) -> Unit,
    onRequestDeleteVoice: (TtsVoice) -> Unit,
    onDismissDeleteVoice: () -> Unit,
    onConfirmDeleteVoice: () -> Unit,
    onShowToast: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val filtered = remember(state.ttsVoices, state.ttsVoiceSearchQuery, state.ttsVoiceTypeFilter) {
        state.filteredTtsVoices
    }

    EditoraCard(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button) { onToggleExpanded() }
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "TTS Voice Library",
                color = EditoraTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            StatusPill(
                text = "${state.ttsVoices.size} voices",
                tone = if (state.hasAiStudioKey) PillTone.READY else PillTone.NEUTRAL,
                modifier = Modifier.testTag("tts_voices_count_badge")
            )
            Spacer(modifier = Modifier.width(6.dp))

            val infiniteTransition = rememberInfiniteTransition(label = "tts_voice_spin")
            val spinAngle by infiniteTransition.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 850, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "tts_voice_spin_deg"
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = EditoraSurface2,
                border = BorderStroke(1.dp, EditoraBorder)
            ) {
                IconButton(
                    onClick = onFetchLiveVoices,
                    enabled = !state.isFetchingTtsVoices,
                    modifier = Modifier
                        .size(32.dp)
                        .testTag("tts_refresh_voices_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Sync live TTS voices",
                        tint = EditoraAccentCyan,
                        modifier = Modifier
                            .size(17.dp)
                            .rotate(if (state.isFetchingTtsVoices) spinAngle else 0f)
                    )
                }
            }
            Spacer(modifier = Modifier.width(6.dp))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = EditoraSurface2,
                border = BorderStroke(1.dp, EditoraBorder)
            ) {
                IconButton(
                    onClick = onToggleExpanded,
                    modifier = Modifier
                        .size(32.dp)
                        .testTag("tts_voices_toggle_btn")
                ) {
                    Icon(
                        imageVector = if (state.isTtsVoicesExpanded) {
                            Icons.Filled.KeyboardArrowUp
                        } else {
                            Icons.Filled.KeyboardArrowDown
                        },
                        contentDescription = if (state.isTtsVoicesExpanded) {
                            "Minimize TTS voices list"
                        } else {
                            "Expand TTS voices list"
                        },
                        tint = EditoraAccentCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (!state.isTtsVoicesExpanded) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onToggleExpanded() },
                shape = RoundedCornerShape(10.dp),
                color = EditoraTerminalBg,
                border = BorderStroke(1.dp, EditoraBorder)
            ) {
                Text(
                    text = "Minimized • Default: ${state.selectedDefaultTtsVoiceName} • ${state.ttsVoices.size} voices • Tap to expand",
                    style = EditoraMonoStyle.copy(fontSize = 11.sp),
                    color = EditoraTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }

        AnimatedVisibility(visible = state.isTtsVoicesExpanded) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Select a default voice character or preview & sync live studio/custom voices from Google AI Studio (v1beta).",
                    color = EditoraTextMuted,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )

                if (!state.hasAiStudioKey) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = EditoraWarn.copy(alpha = 0.10f),
                        border = BorderStroke(1.dp, EditoraWarn.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = "Add an AI Studio API key in 1. Keys to sync live voices or preview audio. 41 prebuilt fallback voices remain selectable.",
                            color = EditoraWarn,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }

                if (!state.ttsStatusMessage.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = EditoraTerminalBg,
                        border = BorderStroke(1.dp, EditoraBorder)
                    ) {
                        Text(
                            text = state.ttsStatusMessage,
                            style = EditoraMonoStyle.copy(fontSize = 11.sp),
                            color = if (state.ttsStatusMessage.contains("failed", ignoreCase = true) ||
                                state.ttsStatusMessage.contains("error", ignoreCase = true)
                            ) {
                                EditoraDangerText
                            } else {
                                EditoraSuccessGreen
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }

                EditoraTextField(
                    value = state.ttsVoiceSearchQuery,
                    onValueChange = onSearchQueryChanged,
                    placeholder = "Search voice, accent, pitch, style...",
                    testTag = "tts_voice_search_input"
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = EditoraSurface2,
                    border = BorderStroke(1.dp, EditoraBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        VoiceTypeFilter.entries.forEach { filter ->
                            val selected = state.ttsVoiceTypeFilter == filter
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) EditoraAccent.copy(alpha = 0.22f) else Color.Transparent)
                                    .clickable(role = Role.Tab) { onSelectFilter(filter) }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = filter.label,
                                    color = if (selected) EditoraAccentCyan else EditoraTextMuted,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Showing ${filtered.size} of ${state.ttsVoices.size} voices • Default: ${state.selectedDefaultTtsVoiceName}",
                    color = EditoraTextMuted,
                    fontSize = 11.sp
                )

                if (filtered.isEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = EditoraTerminalBg,
                        border = BorderStroke(1.dp, EditoraBorder)
                    ) {
                        Text(
                            text = "No matching voices found.",
                            color = EditoraTextMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filtered, key = { it.id }) { voice ->
                            val isDefault = voice.id.equals(state.selectedDefaultTtsVoiceId, ignoreCase = true)
                            val isPreviewing = state.previewingVoiceId == voice.id
                            val canDelete = voice.type == VoiceType.CUSTOM && voice.id.startsWith("voice_")
                            TtsVoiceRowCard(
                                voice = voice,
                                isDefault = isDefault,
                                isPreviewing = isPreviewing,
                                canDelete = canDelete,
                                onCopyId = {
                                    clipboard.setText(AnnotatedString(voice.id))
                                    onShowToast("Copied voice ID: ${voice.id}")
                                },
                                onPreview = { onPreviewVoice(voice) },
                                onDelete = { onRequestDeleteVoice(voice) },
                                onUseDefault = { onSelectDefaultVoice(voice.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    val pendingDelete = state.ttsVoicePendingDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = onDismissDeleteVoice,
            containerColor = EditoraSurface,
            title = {
                Text(
                    text = "Delete Custom Voice?",
                    color = EditoraTextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Permanently delete '${pendingDelete.name}' (${pendingDelete.id}) from your Gemini API voice library?",
                    color = EditoraTextMuted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirmDeleteVoice) {
                    Text(text = "Delete", color = EditoraDangerText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDeleteVoice) {
                    Text(text = "Cancel", color = EditoraAccentCyan)
                }
            }
        )
    }
}

@Composable
private fun TtsVoiceRowCard(
    voice: TtsVoice,
    isDefault: Boolean,
    isPreviewing: Boolean,
    canDelete: Boolean,
    onCopyId: () -> Unit,
    onPreview: () -> Unit,
    onDelete: () -> Unit,
    onUseDefault: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (isDefault) EditoraAccentCyan.copy(alpha = 0.08f) else EditoraSurface2,
        border = BorderStroke(
            width = 1.dp,
            color = if (isDefault) EditoraAccentCyan.copy(alpha = 0.55f) else EditoraBorder
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = voice.name,
                        color = EditoraTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    StatusPill(
                        text = if (voice.type == VoiceType.CUSTOM) "CUSTOM" else "PREBUILT",
                        tone = if (voice.type == VoiceType.CUSTOM) PillTone.NEXT else PillTone.NEUTRAL
                    )
                }
                if (isDefault) {
                    Spacer(modifier = Modifier.width(6.dp))
                    StatusPill(text = "DEFAULT", tone = PillTone.READY)
                }
            }

            if (voice.description.isNotBlank()) {
                Text(
                    text = voice.description,
                    color = EditoraTextMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = EditoraBg,
                    border = BorderStroke(1.dp, EditoraBorder),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { onCopyId() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "Copy voice ID",
                            tint = EditoraTextMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "ID",
                            color = EditoraTextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isPreviewing) EditoraAccentCyan.copy(alpha = 0.18f) else EditoraBg,
                    border = BorderStroke(
                        1.dp,
                        if (isPreviewing) EditoraAccentCyan else EditoraBorder
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { onPreview() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isPreviewing) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                            contentDescription = if (isPreviewing) "Stop preview" else "Preview voice",
                            tint = if (isPreviewing) EditoraAccentCyan else EditoraTextPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (isPreviewing) "Stop" else "Preview",
                            color = if (isPreviewing) EditoraAccentCyan else EditoraTextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (canDelete) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete custom voice ${voice.name}",
                            tint = EditoraDangerText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                EditoraButton(
                    text = if (isDefault) "Default ✓" else "Use",
                    onClick = onUseDefault,
                    tone = if (isDefault) EditoraButtonTone.SECONDARY else EditoraButtonTone.PRIMARY,
                    testTag = "tts_use_voice_${voice.id}"
                )
            }
        }
    }
}

/**
 * Collapsible TTS Voice Character, Emotion/Style, Expression Tags, and (optional) Audio Config card.
 * Used cleanly in Settings -> 2A (with full language/encoding/temperature) and Step 2B (quick selector).
 */
@Composable
fun TtsVoiceAndEmotionCard(
    state: AppState,
    isExpanded: Boolean,
    showFullAudioConfig: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectDefaultVoice: (String) -> Unit,
    onUpdateDefaultStyle: (String) -> Unit,
    onInsertExpressionTag: (String) -> Unit,
    onSelectLanguage: (String) -> Unit = {},
    onSelectEncoding: (String) -> Unit = {},
    onUpdateTemperature: (Float) -> Unit = {},
    onToggleSendTemperature: (Boolean) -> Unit = {},
    onOpenFullVoiceLibrary: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var voiceMenuOpen by remember { mutableStateOf(false) }
    var langMenuOpen by remember { mutableStateOf(false) }
    var encMenuOpen by remember { mutableStateOf(false) }

    val activeVoiceName = state.selectedDefaultTtsVoiceName
    val stylePreview = state.defaultTtsStyle.trim()
        .takeIf { it.isNotBlank() }
        ?.let { " • \"${it.take(28)}\"" }
        .orEmpty()

    EditoraCard(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button) { onToggleExpanded() }
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (showFullAudioConfig) "TTS Speech, Emotion & Audio Config" else "TTS Voice & Emotion (Optional)",
                color = EditoraTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            StatusPill(
                text = activeVoiceName,
                tone = if (state.hasAiStudioKey) PillTone.READY else PillTone.NEUTRAL
            )
            Spacer(modifier = Modifier.width(6.dp))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = EditoraSurface2,
                border = BorderStroke(1.dp, EditoraBorder)
            ) {
                IconButton(
                    onClick = onToggleExpanded,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = if (isExpanded) "Minimize TTS options" else "Expand TTS options",
                        tint = EditoraAccentCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (!isExpanded) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onToggleExpanded() },
                shape = RoundedCornerShape(10.dp),
                color = EditoraTerminalBg,
                border = BorderStroke(1.dp, EditoraBorder)
            ) {
                Text(
                    text = "Minimized • Voice: $activeVoiceName$stylePreview • Tap to customize",
                    style = EditoraMonoStyle.copy(fontSize = 11.sp),
                    color = EditoraTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }

        AnimatedVisibility(visible = isExpanded) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Used automatically whenever your prompt or script asks for TTS voiceover/narration (unless overridden in your prompt text).",
                    color = EditoraTextMuted,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp
                )

                // Default Voice Character Dropdown
                Text(text = "Default Voice Character", color = EditoraTextMuted, fontSize = 11.5.sp)
                Box(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .clickable(role = Role.DropdownList) { voiceMenuOpen = true },
                        shape = RoundedCornerShape(12.dp),
                        color = EditoraBg,
                        border = BorderStroke(1.dp, EditoraBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$activeVoiceName (${state.selectedDefaultTtsVoiceId})",
                                color = EditoraTextPrimary,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Filled.ArrowDropDown,
                                contentDescription = "Select default TTS voice",
                                tint = EditoraTextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = voiceMenuOpen,
                        onDismissRequest = { voiceMenuOpen = false },
                        modifier = Modifier
                            .background(EditoraSurface)
                            .heightIn(max = 320.dp)
                    ) {
                        state.ttsVoices.forEach { voice ->
                            val isSel = voice.id.equals(state.selectedDefaultTtsVoiceId, ignoreCase = true)
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = buildString {
                                            append(voice.name)
                                            if (voice.type == VoiceType.CUSTOM) append(" [Custom]")
                                            if (voice.description.isNotBlank()) {
                                                append(" — ")
                                                append(voice.description.take(36))
                                            }
                                        },
                                        color = if (isSel) EditoraAccentCyan else EditoraTextPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                onClick = {
                                    voiceMenuOpen = false
                                    onSelectDefaultVoice(voice.id)
                                }
                            )
                        }
                    }
                }

                // Default Emotion / Style + Inline Expression Chips
                Text(text = "Default Emotion / Style & Expression Tags", color = EditoraTextMuted, fontSize = 11.5.sp)
                EditoraTextField(
                    value = state.defaultTtsStyle,
                    onValueChange = onUpdateDefaultStyle,
                    placeholder = "e.g. warm storyteller, excited commentator, <chuckle>...",
                    singleLine = false,
                    minLines = 2,
                    maxLines = 3,
                    testTag = "tts_default_style_input"
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TtsCatalog.EXPRESSION_TAGS.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = EditoraSurface2,
                            border = BorderStroke(1.dp, EditoraBorder),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button) { onInsertExpressionTag(item.tag) }
                        ) {
                            Text(
                                text = item.label,
                                color = EditoraAccentCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                if (showFullAudioConfig) {
                    val activeLangLabel = TtsCatalog.LANGUAGE_OPTIONS
                        .firstOrNull { it.code == state.ttsLanguageCode }?.label
                        ?: state.ttsLanguageCode.ifBlank { "Auto-Detect Language" }

                    Text(text = "Language Code (BCP-47)", color = EditoraTextMuted, fontSize = 11.5.sp)
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 44.dp)
                                .clickable(role = Role.DropdownList) { langMenuOpen = true },
                            shape = RoundedCornerShape(12.dp),
                            color = EditoraBg,
                            border = BorderStroke(1.dp, EditoraBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = activeLangLabel,
                                    color = EditoraTextPrimary,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Filled.ArrowDropDown,
                                    contentDescription = "Select TTS language",
                                    tint = EditoraTextMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = langMenuOpen,
                            onDismissRequest = { langMenuOpen = false },
                            modifier = Modifier.background(EditoraSurface)
                        ) {
                            TtsCatalog.LANGUAGE_OPTIONS.forEach { lang ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = lang.label,
                                            color = if (lang.code == state.ttsLanguageCode) EditoraAccentCyan else EditoraTextPrimary,
                                            fontSize = 12.5.sp
                                        )
                                    },
                                    onClick = {
                                        langMenuOpen = false
                                        onSelectLanguage(lang.code)
                                    }
                                )
                            }
                        }
                    }

                    val activeEncLabel = TtsCatalog.findEncoding(state.ttsAudioEncoding).label
                    Text(text = "Output Audio Encoding", color = EditoraTextMuted, fontSize = 11.5.sp)
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 44.dp)
                                .clickable(role = Role.DropdownList) { encMenuOpen = true },
                            shape = RoundedCornerShape(12.dp),
                            color = EditoraBg,
                            border = BorderStroke(1.dp, EditoraBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = activeEncLabel,
                                    color = EditoraTextPrimary,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Filled.ArrowDropDown,
                                    contentDescription = "Select TTS encoding",
                                    tint = EditoraTextMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = encMenuOpen,
                            onDismissRequest = { encMenuOpen = false },
                            modifier = Modifier.background(EditoraSurface)
                        ) {
                            TtsCatalog.AUDIO_ENCODINGS.forEach { enc ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = enc.label,
                                            color = if (enc.id == state.ttsAudioEncoding) EditoraAccentCyan else EditoraTextPrimary,
                                            fontSize = 12.5.sp
                                        )
                                    },
                                    onClick = {
                                        encMenuOpen = false
                                        onSelectEncoding(enc.id)
                                    }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Temperature (${String.format(Locale.US, "%.1f", state.ttsTemperature)})",
                            color = EditoraTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Slider(
                        value = state.ttsTemperature,
                        onValueChange = onUpdateTemperature,
                        valueRange = 0f..2f,
                        steps = 19,
                        colors = SliderDefaults.colors(
                            thumbColor = EditoraAccentCyan,
                            activeTrackColor = EditoraAccentCyan,
                            inactiveTrackColor = EditoraSurface2
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Send temperature in payload (legacy 2.5 / 3.1 models)",
                            color = EditoraTextMuted,
                            fontSize = 11.5.sp,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        Switch(
                            checked = state.ttsSendTemperature,
                            onCheckedChange = onToggleSendTemperature,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = EditoraAccent,
                                uncheckedThumbColor = EditoraTextMuted,
                                uncheckedTrackColor = EditoraSurface2
                            )
                        )
                    }
                } else if (onOpenFullVoiceLibrary != null) {
                    EditoraButton(
                        text = "Open Full Voice Library & Preview (${state.ttsVoices.size})",
                        onClick = onOpenFullVoiceLibrary,
                        tone = EditoraButtonTone.SECONDARY,
                        testTag = "tts_open_library_btn",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
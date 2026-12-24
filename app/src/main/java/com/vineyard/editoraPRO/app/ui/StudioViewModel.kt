package com.vineyard.editoraPRO.app.ui

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.AudioAttributes
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Patterns
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vineyard.editoraPRO.app.EditoraApp
import com.vineyard.editoraPRO.app.StudioServiceContainer
import com.vineyard.editoraPRO.app.ads.RewardedAdManager
import com.vineyard.editoraPRO.app.data.model.ApiKeyEntry
import com.vineyard.editoraPRO.app.data.model.AppState
import com.vineyard.editoraPRO.app.data.model.ClipAsset
import com.vineyard.editoraPRO.app.data.model.ClipTrimmerState
import com.vineyard.editoraPRO.app.data.model.CustomVisionModelInfo
import com.vineyard.editoraPRO.app.data.model.CustomVisionModelType
import com.vineyard.editoraPRO.app.data.model.CustomVisionSlotProfile
import com.vineyard.editoraPRO.app.data.model.GeminiPart
import com.vineyard.editoraPRO.app.data.model.ImageExportFormat
import com.vineyard.editoraPRO.app.data.model.MainTab
import com.vineyard.editoraPRO.app.data.model.MaskPinMode
import com.vineyard.editoraPRO.app.data.model.ModelPricingRule
import com.vineyard.editoraPRO.app.data.model.OutputMode
import com.vineyard.editoraPRO.app.data.model.PcmAudioBuffer
import com.vineyard.editoraPRO.app.data.model.ProcessMonitorState
import com.vineyard.editoraPRO.app.data.model.ProviderMode
import com.vineyard.editoraPRO.app.data.model.QrInstructionInfo
import com.vineyard.editoraPRO.app.data.model.ReferenceBlueprint
import com.vineyard.editoraPRO.app.data.model.ReferenceSourceType
import com.vineyard.editoraPRO.app.data.model.SavedQrScriptEntry
import com.vineyard.editoraPRO.app.data.model.SectionUsageRecord
import com.vineyard.editoraPRO.app.data.model.SessionDiagnosticSnapshot
import com.vineyard.editoraPRO.app.data.model.Stage2PlanResult
import com.vineyard.editoraPRO.app.data.model.ThinkingLevel
import com.vineyard.editoraPRO.app.data.model.TokenUsageSnapshot
import com.vineyard.editoraPRO.app.data.model.TrackingExportFormatter
import com.vineyard.editoraPRO.app.data.model.TrimExportOptions
import com.vineyard.editoraPRO.app.data.model.TrimResolutionPreset
import com.vineyard.editoraPRO.app.data.model.TrimSegment
import com.vineyard.editoraPRO.app.data.model.TrimTimelineThumbnail
import com.vineyard.editoraPRO.app.data.model.TtsCatalog
import com.vineyard.editoraPRO.app.data.model.TtsVoice
import com.vineyard.editoraPRO.app.data.model.UsageStage
import com.vineyard.editoraPRO.app.data.model.VoiceType
import com.vineyard.editoraPRO.app.data.model.VoiceTypeFilter
import com.vineyard.editoraPRO.app.data.remote.GeminiTtsService
import com.vineyard.editoraPRO.app.data.remote.ModelPricingCatalog
import com.vineyard.editoraPRO.app.domain.engine.ExternalStudioScriptHelper
import com.vineyard.editoraPRO.app.domain.engine.ScriptAudioOrigin
import com.vineyard.editoraPRO.app.domain.engine.TtsRequest
import com.vineyard.editoraPRO.app.domain.engine.TtsRuntimeConfig
import com.vineyard.editoraPRO.app.domain.export.BackgroundOptimizationHelper
import com.vineyard.editoraPRO.app.domain.export.BackgroundTaskKind
import com.vineyard.editoraPRO.app.domain.export.PreviewProxyRenderer
import com.vineyard.editoraPRO.app.domain.export.StandaloneClipTrimmerExporter
import com.vineyard.editoraPRO.app.domain.export.WatermarkOverlayHelper
import com.vineyard.editoraPRO.app.domain.media.BeatDetector
import com.vineyard.editoraPRO.app.domain.media.FrameExtractor
import com.vineyard.editoraPRO.app.domain.media.FramePixelStats
import com.vineyard.editoraPRO.app.domain.media.InspectionSheetBuilder
import com.vineyard.editoraPRO.app.domain.media.TimelineThumbnailExtractor
import com.vineyard.editoraPRO.app.domain.media.TtsAudioDecoder
import com.vineyard.editoraPRO.app.domain.share.QrBitmapCodec
import com.vineyard.editoraPRO.app.domain.share.QrEncodeResult
import com.vineyard.editoraPRO.app.domain.share.QrScriptCodec
import com.vineyard.editoraPRO.app.domain.vision.MaskPatchTracker
import com.vineyard.editoraPRO.app.security.NativeBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ParsedYoutubeRef(val id: String, val watchUrl: String)

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as EditoraApp
    private val prefs = app.preferencesManager
    private val crashManager = app.crashReportManager
    private val geminiClient = app.geminiClient
    private val exportCoordinator = app.exportCoordinator
    private val qrRepo = app.qrScriptRepository
    private val rewardedAdManager = RewardedAdManager(app)
    private val prettyJson = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = true }
    private val compactJson = Json { prettyPrint = false; encodeDefaults = false; ignoreUnknownKeys = true }

    private val services = StudioServiceContainer(app) { msg -> appendLog(msg) }
    private val previewProxyRenderer = PreviewProxyRenderer(app, services.videoExporter)
    private val clipTrimmerExporter = StandaloneClipTrimmerExporter(app) { msg -> appendLog(msg) }
    private val audioPlayer = AudioPreviewPlayer()
    private val ttsService = GeminiTtsService()
    private val ttsMemoryCache = ConcurrentHashMap<String, PcmAudioBuffer>()
    private val drawMutex = Mutex()
    private val contactClient by lazy { OkHttpClient() }

    @Volatile
    private var currentBreadcrumbStage: String = "Idle"

    @Volatile
    private var isOperationInProgress: Boolean = false

    private val _uiState = MutableStateFlow(createInitialState())
    val uiState: StateFlow<AppState> = _uiState.asStateFlow()

    private var refAudioBuffer: PcmAudioBuffer? = null
    private var customAudioFile: File? = null
    private var customAudioBuffer: PcmAudioBuffer? = null
    private var refLoadJob: Job? = null
    private var activeStageJob: Job? = null
    private var trackingJob: Job? = null
    private var playbackJob: Job? = null
    private var seekJob: Job? = null
    private var previewProxyJob: Job? = null
    private var exportJob: Job? = null
    private var trimThumbJob: Job? = null
    private var trimExportJob: Job? = null
    private var trimThumbnailCache: List<TrimTimelineThumbnail> = emptyList()
    private var bakedPinIds: List<String> = emptyList()
    private var ttsPreviewPlayer: MediaPlayer? = null
    private var ttsPreviewTempFile: File? = null

    init {
        services.quickJsRunner.setDecodeMaxEdge(_uiState.value.maxCanvasEdge)
        services.quickJsRunner.setTtsSynthesisHandler { req -> synthesizeTtsForRuntime(req) }
        syncTtsRuntimeConfig()
        syncCustomModelsToSegmenter()
        observeRewardedAdState()
    }

    private fun observeRewardedAdState() {
        viewModelScope.launch {
            rewardedAdManager.isAdReady.collectLatest { ready ->
                _uiState.update { it.copy(isRewardedAdReady = ready) }
            }
        }
        viewModelScope.launch {
            rewardedAdManager.isAdLoading.collectLatest { loading ->
                _uiState.update { it.copy(isRewardedAdLoading = loading) }
            }
        }
    }

    private fun createInitialState(): AppState {
        val provider = prefs.getProviderMode()
        val keys = prefs.getApiKeys(provider)
        val rawModels = prefs.getModels(provider)
        val savedSelectedModel = prefs.getSelectedModel(provider)
        val savedTtsModels = prefs.getTtsModels()
        val (initialModels, initialTtsModels) = if (
            provider == ProviderMode.AI_STUDIO &&
            savedTtsModels.isEmpty() &&
            rawModels.isNotEmpty()
        ) {
            val (std, tts) = geminiClient.segregateModels(rawModels)
            std to (if (tts.isNotEmpty()) tts else TtsCatalog.DEFAULT_MODELS)
        } else {
            rawModels to (if (savedTtsModels.isNotEmpty()) savedTtsModels else TtsCatalog.DEFAULT_MODELS)
        }
        val initialSelectedModel = if (
            provider == ProviderMode.AI_STUDIO &&
            geminiClient.isTtsModelName(savedSelectedModel) &&
            initialModels.isNotEmpty()
        ) {
            initialModels.first().name
        } else {
            savedSelectedModel
        }
        val savedTtsVoices = prefs.getTtsVoices()
        val initialTtsVoices = if (savedTtsVoices.isNotEmpty()) {
            mergeAndSortTtsVoices(savedTtsVoices)
        } else {
            TtsCatalog.defaultVoicesSorted()
        }
        val hasAiStudioKey = prefs.getApiKeys(ProviderMode.AI_STUDIO).any { !it.isDisabled }

        val recoveredCrash = crashManager.loadOrRecoverCrashReport()
        val lastSnapshot = crashManager.getLatestSnapshot()
        val customPhotoInfo = resolveSavedCustomModelInfo(CustomVisionModelType.PHOTO_DETAIL)
        val customVideoInfo = resolveSavedCustomModelInfo(CustomVisionModelType.VIDEO_TRACKING)
        val qrEnabled = prefs.isQrGenerationEnabled()
        val savedQrs = qrRepo.loadAll()
        val cleanCredits = prefs.getCleanExportCredits()
        val base = AppState(
            apiProvider = provider,
            thinkingLevel = prefs.getThinkingLevel(),
            apiKeys = keys,
            isApiKeysExpanded = prefs.isApiKeysExpanded(defaultWhenUnset = keys.isEmpty()),
            isOptionsPromptExpanded = prefs.isOptionsPromptExpanded(defaultWhenUnset = true),
            cycleIdx = prefs.getCycleIndex(provider),
            models = initialModels,
            selectedModel = initialSelectedModel,
            exportFps = prefs.getExportFps(),
            maxCanvasEdge = prefs.getMaxCanvasEdge(),
            autoVisualQa = (provider == ProviderMode.AI_STUDIO),
            usageRecords = prefs.getLastEditUsageRecords(),
            customPricingOverrides = prefs.getCustomPricingOverrides(),
            estimateCostInFreeTier = prefs.getEstimateCostInFreeTier(),
            lifetimeTotalTokens = prefs.getLifetimeTotalTokens(),
            lifetimeTotalCostUsd = prefs.getLifetimeTotalCostUsd(),
            persistedCrashReport = recoveredCrash,
            customPhotoModelInfo = customPhotoInfo,
            customVideoModelInfo = customVideoInfo,
            isQrGenerationEnabled = qrEnabled,
            savedQrEntries = savedQrs,
            cleanExportCredits = cleanCredits,
            isIgnoringBatteryOptimizations = BackgroundOptimizationHelper.isIgnoringBatteryOptimizations(app),
            ttsModels = initialTtsModels,
            selectedTtsModel = prefs.getSelectedTtsModel().ifBlank { TtsCatalog.DEFAULT_TTS_MODEL },
            ttsVoices = initialTtsVoices,
            selectedDefaultTtsVoiceId = prefs.getDefaultTtsVoiceId().ifBlank { TtsCatalog.DEFAULT_VOICE_ID },
            defaultTtsStyle = prefs.getDefaultTtsStyle(),
            ttsLanguageCode = prefs.getTtsLanguageCode(),
            ttsAudioEncoding = prefs.getTtsAudioEncoding().ifBlank { "LINEAR16" },
            ttsTemperature = prefs.getTtsTemperature(),
            ttsSendTemperature = prefs.getTtsSendTemperature(),
            isTtsVoicesExpanded = prefs.isTtsVoicesExpanded(defaultWhenUnset = false),
            isTtsConfigExpanded = prefs.isTtsConfigExpanded(defaultWhenUnset = false),
            isTtsPromptOptionsExpanded = prefs.isTtsPromptOptionsExpanded(defaultWhenUnset = false),
            hasAiStudioKey = hasAiStudioKey
        )
        return if (recoveredCrash != null) {
            base.copy(
                executionLogs = recoveredCrash.executionLogsTail.ifEmpty { lastSnapshot.executionLogs }
                    .ifEmpty { base.executionLogs },
                liveStreamText = recoveredCrash.liveStreamTail.ifBlank { lastSnapshot.liveStreamText }
                    .ifBlank { base.liveStreamText },
                blueprintJsonText = recoveredCrash.blueprintJson.ifBlank { lastSnapshot.blueprintJsonText }
                    .ifBlank { base.blueprintJsonText },
                toolsCodeText = recoveredCrash.toolsCode.ifBlank { lastSnapshot.toolsCodeText }
                    .ifBlank { base.toolsCodeText },
                pipelineCodeText = recoveredCrash.pipelineCode.ifBlank { lastSnapshot.pipelineCodeText }
                    .ifBlank { base.pipelineCodeText },
                toastMessage = "Crash report recovered — open AI Logic to inspect.",
                toastCounter = 1L
            )
        } else {
            base
        }
    }

    private fun syncCrashCheckpoint(
        stage: String = currentBreadcrumbStage,
        inProgress: Boolean = isOperationInProgress,
        forceFlush: Boolean = false
    ) {
        currentBreadcrumbStage = stage
        isOperationInProgress = inProgress
        val st = _uiState.value
        crashManager.updateSessionSnapshot(
            snapshot = SessionDiagnosticSnapshot(
                activeStage = stage,
                inProgress = inProgress,
                providerAndModel = "${st.apiProvider.shortLabel}: ${st.selectedModel.ifBlank { "None" }}",
                executionLogs = st.executionLogs,
                liveStreamText = st.liveStreamText,
                blueprintJsonText = st.blueprintJsonText,
                toolsCodeText = st.toolsCodeText,
                pipelineCodeText = st.pipelineCodeText
            ),
            forceFlush = forceFlush
        )
    }

    fun clearCrashReport() {
        crashManager.clearCrashReport()
        _uiState.update { it.copy(persistedCrashReport = null) }
        showToast("Crash report cleared")
    }

    // ---- AdMob Rewarded Watermark Removal ----

    fun preloadRewardedAd() {
        rewardedAdManager.preloadAd()
    }

    fun watchAdForCleanExports(activity: Activity, autoStartExportMode: OutputMode? = null) {
        val st = _uiState.value
        if (st.isExporting || st.isBuildingPreviewProxy) {
            showToast("Wait for current render/export to finish first.")
            return
        }
        rewardedAdManager.showAd(
            activity = activity,
            onRewardEarned = { rewardAmount ->
                val granted = if (rewardAmount > 0) rewardAmount else 3
                val updatedTotal = (_uiState.value.cleanExportCredits + granted).coerceAtLeast(0)
                prefs.setCleanExportCredits(updatedTotal)
                _uiState.update { it.copy(cleanExportCredits = updatedTotal) }
                appendLog("Rewarded Ad completed: +$granted clean export credit(s) (Total available: $updatedTotal).")

                when (autoStartExportMode) {
                    OutputMode.IMAGE -> startImageExport(withWatermark = false)
                    OutputMode.VIDEO -> startVideoExport(withWatermark = false)
                    null -> showToast("+$granted clean exports unlocked! ($updatedTotal credits left)")
                }
            },
            onAdClosedWithoutReward = {
                appendLog("Rewarded Ad closed early without completing reward.")
                showToast("Watch the full ad to unlock 3 clean exports, or export free with watermark.")
            },
            onAdFailedToShow = { errMsg ->
                appendLog("Rewarded Ad unavailable: $errMsg")
                showToast("Ad is loading — please try again in a moment, or use Free Export with watermark.")
            }
        )
    }

    // ---- Navigation & Toast ----

    fun setActiveTab(tab: MainTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun setWizardStep(step: Int) {
        val target = step.coerceIn(1, 3)
        _uiState.update { st ->
            val nextSubStep = when {
                target == 2 && st.wizardStep < 2 -> 1
                target == 2 && st.wizardStep > 2 -> 2
                else -> st.step2SubStep
            }
            st.copy(wizardStep = target, step2SubStep = nextSubStep)
        }
    }

    fun setStep2SubStep(subStep: Int) {
        _uiState.update { it.copy(step2SubStep = subStep.coerceIn(1, 2)) }
    }

    fun setOptionsPromptExpanded(expanded: Boolean) {
        prefs.setOptionsPromptExpanded(expanded)
        _uiState.update { it.copy(isOptionsPromptExpanded = expanded) }
    }

    fun toggleOptionsPromptExpanded() {
        setOptionsPromptExpanded(!_uiState.value.isOptionsPromptExpanded)
    }

    fun refreshBatteryOptimizationStatus() {
        _uiState.update {
            it.copy(
                isIgnoringBatteryOptimizations = BackgroundOptimizationHelper.isIgnoringBatteryOptimizations(app)
            )
        }
    }

    fun setSettingsSubPage(page: Int) {
        val target = page.coerceIn(1, 3)
        _uiState.update { st ->
            st.copy(
                settingsSubPage = target,
                settingsModelsSubPage = if (target == 2 && st.settingsSubPage != 2) 1 else st.settingsModelsSubPage,
                settingsPricingSubPage = if (target == 3 && st.settingsSubPage != 3) 1 else st.settingsPricingSubPage
            )
        }
    }

    fun setSettingsModelsSubPage(subPage: Int) {
        _uiState.update {
            it.copy(
                settingsSubPage = 2,
                settingsModelsSubPage = subPage.coerceIn(1, 2)
            )
        }
    }

    fun setSettingsPricingSubPage(subPage: Int) {
        _uiState.update {
            it.copy(
                settingsSubPage = 3,
                settingsPricingSubPage = subPage.coerceIn(1, 2)
            )
        }
    }

    fun navigateSettingsPrevious() {
        _uiState.update { st ->
            when {
                st.settingsSubPage == 3 && st.settingsPricingSubPage > 1 ->
                    st.copy(settingsPricingSubPage = 1)
                st.settingsSubPage == 3 ->
                    st.copy(settingsSubPage = 2, settingsModelsSubPage = 2)
                st.settingsSubPage == 2 && st.settingsModelsSubPage > 1 ->
                    st.copy(settingsModelsSubPage = 1)
                st.settingsSubPage == 2 ->
                    st.copy(settingsSubPage = 1)
                else -> st
            }
        }
    }

    fun setHelpGuideOpen(open: Boolean) {
        _uiState.update {
            it.copy(
                isHelpGuideOpen = open,
                isDownloadModelsOpen = if (open) false else it.isDownloadModelsOpen
            )
        }
    }

    fun setDownloadModelsOpen(open: Boolean) {
        _uiState.update {
            it.copy(
                isDownloadModelsOpen = open,
                isHelpGuideOpen = if (open) false else it.isHelpGuideOpen
            )
        }
    }

    fun handleBackPress(): Boolean {
        val st = _uiState.value
        if (st.ttsVoicePendingDelete != null) {
            dismissDeleteTtsVoice()
            return true
        }
        if (st.clipTrimmer.isExportSheetOpen) {
            setTrimmerExportSheetOpen(false)
            return true
        }
        if (st.clipTrimmer.isOpen) {
            closeClipTrimmer()
            return true
        }
        if (st.pendingQrInstruction != null) {
            dismissQrInstructionPopup()
            return true
        }
        if (st.isQrScannerOpen) {
            setQrScannerOpen(false)
            return true
        }
        if (st.selectedQrEntry != null) {
            selectQrEntry(null)
            return true
        }
        if (st.isQrGalleryOpen) {
            setQrGalleryOpen(false)
            return true
        }
        if (st.isMaskEditActive) {
            toggleMaskEditMode()
            return true
        }
        if (st.activeTab == MainTab.HELP && st.isDownloadModelsOpen) {
            setDownloadModelsOpen(false)
            return true
        }
        if (st.activeTab == MainTab.HELP && st.isHelpGuideOpen) {
            setHelpGuideOpen(false)
            return true
        }
        if (st.activeTab == MainTab.SETTINGS && (
                st.settingsSubPage > 1 ||
                    (st.settingsSubPage == 2 && st.settingsModelsSubPage > 1) ||
                    (st.settingsSubPage == 3 && st.settingsPricingSubPage > 1)
                )
        ) {
            navigateSettingsPrevious()
            return true
        }
        if (st.activeTab != MainTab.STUDIO) {
            setActiveTab(MainTab.STUDIO)
            return true
        }
        if (st.wizardStep == 2 && st.step2SubStep > 1) {
            setStep2SubStep(st.step2SubStep - 1)
            return true
        }
        if (st.wizardStep > 1) {
            setWizardStep(st.wizardStep - 1)
            return true
        }
        return false
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun showToast(msg: String) {
        _uiState.update { it.copy(toastMessage = msg, toastCounter = it.toastCounter + 1L) }
    }

    fun appendLog(msg: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val line = "[$ts] $msg"
        _uiState.update { st ->
            val base = if (st.executionLogs.size == 1 && st.executionLogs[0].startsWith("Ready.")) emptyList() else st.executionLogs
            st.copy(executionLogs = (base + line).takeLast(400))
        }
        syncCrashCheckpoint(forceFlush = false)
    }

    fun clearExecutionLog() {
        _uiState.update { it.copy(executionLogs = listOf("Log cleared.")) }
        syncCrashCheckpoint(forceFlush = true)
    }

    // ---- Settings & Provider Management ----

    fun switchProvider(mode: ProviderMode) {
        if (mode == _uiState.value.apiProvider) return
        prefs.setProviderMode(mode)
        val keys = prefs.getApiKeys(mode)
        val cycle = prefs.getCycleIndex(mode)
        val models = prefs.getModels(mode)
        val selModel = prefs.getSelectedModel(mode)
        val qaDefault = (mode == ProviderMode.AI_STUDIO)
        val hasAiStudioKey = prefs.getApiKeys(ProviderMode.AI_STUDIO).any { !it.isDisabled }

        _uiState.update {
            it.copy(
                apiProvider = mode,
                apiKeys = keys,
                isApiKeysExpanded = prefs.isApiKeysExpanded(defaultWhenUnset = keys.isEmpty()),
                cycleIdx = cycle,
                models = models,
                selectedModel = selModel,
                autoVisualQa = qaDefault,
                hasAiStudioKey = hasAiStudioKey
            )
        }
        syncTtsRuntimeConfig()
        appendLog(
            "Switched API provider → ${if (mode == ProviderMode.AI_STUDIO) "AI Studio (v1beta)" else "Vertex AI (lunar-tag/global)"} " +
                "(${keys.size} key(s), ${models.size} cached model(s), Visual QA default: ${if (qaDefault) "ON" else "OFF"})."
        )
        showToast("Switched to ${if (mode == ProviderMode.AI_STUDIO) "AI Studio (v1beta)" else "Vertex AI"}")
    }

    fun setApiKeysExpanded(expanded: Boolean) {
        prefs.setApiKeysExpanded(expanded)
        _uiState.update { it.copy(isApiKeysExpanded = expanded) }
    }

    fun toggleApiKeysExpanded() {
        setApiKeysExpanded(!_uiState.value.isApiKeysExpanded)
    }

    fun addApiKey(rawKey: String) {
        val clean = rawKey.trim()
        if (clean.length < 10) {
            showToast("Enter a valid Gemini API key.")
            return
        }
        val st = _uiState.value
        if (st.apiKeys.any { it.key == clean }) {
            showToast("Key already added.")
            return
        }
        val updated = st.apiKeys + ApiKeyEntry(key = clean)
        prefs.saveApiKeys(st.apiProvider, updated)
        val hasAiStudioKey = prefs.getApiKeys(ProviderMode.AI_STUDIO).any { !it.isDisabled }
        _uiState.update { it.copy(apiKeys = updated, hasAiStudioKey = hasAiStudioKey) }
        syncTtsRuntimeConfig()
        appendLog("Added API key #${updated.size} for ${st.apiProvider.shortLabel}")
        showToast("API key added (${updated.size} total)")
    }

    fun removeApiKey(index: Int) {
        val st = _uiState.value
        if (index !in st.apiKeys.indices) return
        val updated = st.apiKeys.toMutableList().apply { removeAt(index) }
        val nextCycle = if (updated.isEmpty()) 0 else st.cycleIdx % updated.size
        prefs.saveApiKeys(st.apiProvider, updated)
        prefs.saveCycleIndex(st.apiProvider, nextCycle)
        val hasAiStudioKey = prefs.getApiKeys(ProviderMode.AI_STUDIO).any { !it.isDisabled }
        _uiState.update { it.copy(apiKeys = updated, cycleIdx = nextCycle, hasAiStudioKey = hasAiStudioKey) }
        syncTtsRuntimeConfig()
        showToast("API key removed")
    }

    fun enableApiKey(index: Int) {
        val st = _uiState.value
        if (index !in st.apiKeys.indices) return
        val updated = st.apiKeys.toMutableList().apply {
            this[index] = this[index].copy(disabledReason = null)
        }
        prefs.saveApiKeys(st.apiProvider, updated)
        val hasAiStudioKey = prefs.getApiKeys(ProviderMode.AI_STUDIO).any { !it.isDisabled }
        _uiState.update { it.copy(apiKeys = updated, hasAiStudioKey = hasAiStudioKey) }
        syncTtsRuntimeConfig()
        appendLog("Re-enabled API key #${index + 1} (${updated[index].masked()}).")
        showToast("API key #${index + 1} re-enabled")
    }

    fun fetchLiveModels() {
        val st = _uiState.value
        if (st.apiKeys.isEmpty()) {
            showToast("Add an API key first.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isFetchingModels = true) }
            try {
                val fetched = geminiClient.runWithApiCycle(
                    provider = st.apiProvider,
                    getKeys = { _uiState.value.apiKeys to _uiState.value.cycleIdx },
                    updateKeys = { k, c ->
                        prefs.saveApiKeys(_uiState.value.apiProvider, k)
                        prefs.saveCycleIndex(_uiState.value.apiProvider, c)
                        _uiState.update { cur -> cur.copy(apiKeys = k, cycleIdx = c) }
                    },
                    onStatus = { },
                    onLog = { appendLog(it) }
                ) { apiKey, _ ->
                    geminiClient.fetchLiveModels(st.apiProvider, apiKey) { appendLog(it) }
                }

                if (st.apiProvider == ProviderMode.AI_STUDIO) {
                    val (standardModels, segregatedTts) = geminiClient.segregateModels(fetched)
                    val curSelected = _uiState.value.selectedModel
                    val resolvedSelected = if (standardModels.any { it.name == curSelected }) {
                        curSelected
                    } else {
                        standardModels.firstOrNull()?.name.orEmpty()
                    }
                    val nextTtsModels = if (segregatedTts.isNotEmpty()) {
                        segregatedTts
                    } else {
                        _uiState.value.ttsModels.ifEmpty { TtsCatalog.DEFAULT_MODELS }
                    }
                    val curTts = _uiState.value.selectedTtsModel.removePrefix("models/")
                    val resolvedTts = if (nextTtsModels.any { it.name.removePrefix("models/") == curTts }) {
                        curTts
                    } else {
                        nextTtsModels.firstOrNull()?.name?.removePrefix("models/").orEmpty()
                            .ifBlank { TtsCatalog.DEFAULT_TTS_MODEL }
                    }
                    prefs.saveModels(ProviderMode.AI_STUDIO, standardModels)
                    prefs.saveSelectedModel(ProviderMode.AI_STUDIO, resolvedSelected)
                    prefs.saveTtsModels(nextTtsModels)
                    prefs.saveSelectedTtsModel(resolvedTts)
                    _uiState.update {
                        it.copy(
                            models = standardModels,
                            selectedModel = resolvedSelected,
                            ttsModels = nextTtsModels,
                            selectedTtsModel = resolvedTts,
                            isFetchingModels = false
                        )
                    }
                    syncTtsRuntimeConfig()
                    appendLog("Fetched ${fetched.size} live models → ${standardModels.size} standard, ${segregatedTts.size} TTS. Active: $resolvedSelected | TTS: $resolvedTts")
                    showToast("Loaded ${standardModels.size} live models & ${segregatedTts.size} TTS models!")
                } else {
                    val curSelected = _uiState.value.selectedModel
                    val resolvedSelected = if (fetched.any { it.name == curSelected }) {
                        curSelected
                    } else {
                        fetched.firstOrNull()?.name.orEmpty()
                    }
                    prefs.saveModels(_uiState.value.apiProvider, fetched)
                    prefs.saveSelectedModel(_uiState.value.apiProvider, resolvedSelected)
                    _uiState.update {
                        it.copy(models = fetched, selectedModel = resolvedSelected, isFetchingModels = false)
                    }
                    appendLog("Fetched ${fetched.size} live models. Active model: $resolvedSelected")
                    showToast("Loaded ${fetched.size} live models!")
                }
            } catch (err: Throwable) {
                _uiState.update { it.copy(isFetchingModels = false) }
                appendLog("Model fetch failed: ${err.message}")
                showToast("Fetch failed: ${err.message}")
            }
        }
    }

    fun selectModel(modelName: String) {
        val mode = _uiState.value.apiProvider
        prefs.saveSelectedModel(mode, modelName)
        _uiState.update { it.copy(selectedModel = modelName) }
        appendLog("Selected model: $modelName")
    }

    fun setThinkingLevel(level: ThinkingLevel) {
        prefs.setThinkingLevel(level)
        _uiState.update { it.copy(thinkingLevel = level) }
        appendLog("Thinking level updated → ${level.label}")
    }

    fun setExportFps(fps: Int) {
        val safe = if (fps == 24) 24 else 30
        prefs.setExportFps(safe)
        _uiState.update { it.copy(exportFps = safe) }
    }

    fun setMaxCanvasEdge(edge: Int) {
        val safe = if (edge == 720) 720 else 1080
        prefs.setMaxCanvasEdge(safe)
        services.quickJsRunner.setDecodeMaxEdge(safe)
        _uiState.update { it.copy(maxCanvasEdge = safe) }
    }

    // ---- Gemini Dedicated TTS Settings, Voices & Runtime Synthesis (AI Studio v1beta API Cycle) ----

    private fun buildTtsRuntimeConfig(): TtsRuntimeConfig {
        val st = _uiState.value
        val hasKey = prefs.getApiKeys(ProviderMode.AI_STUDIO).any { !it.isDisabled }
        val voiceId = st.selectedDefaultTtsVoiceId.ifBlank { TtsCatalog.DEFAULT_VOICE_ID }
        return TtsRuntimeConfig(
            available = hasKey,
            defaultModel = st.selectedTtsModel.removePrefix("models/").ifBlank { TtsCatalog.DEFAULT_TTS_MODEL },
            defaultVoiceId = voiceId,
            defaultVoiceName = TtsCatalog.formatVoiceName(voiceId, st.ttsVoices),
            defaultStyle = st.defaultTtsStyle.trim(),
            languageCode = st.ttsLanguageCode.trim(),
            encoding = st.ttsAudioEncoding.ifBlank { "LINEAR16" },
            temperature = st.ttsTemperature,
            sendTemperature = st.ttsSendTemperature,
            availableVoices = st.ttsVoices
        )
    }

    private fun syncTtsRuntimeConfig() {
        services.quickJsRunner.setTtsRuntimeConfig(buildTtsRuntimeConfig())
    }

    private fun mergeAndSortTtsVoices(remoteVoices: List<TtsVoice>): List<TtsVoice> {
        val merged = linkedMapOf<String, TtsVoice>()
        for (voice in remoteVoices) {
            merged[voice.id] = voice
        }
        for (fallback in TtsCatalog.FALLBACK_VOICES) {
            if (!merged.containsKey(fallback.id)) {
                merged[fallback.id] = fallback
            }
        }
        return merged.values.sortedWith(
            compareBy<TtsVoice> { if (it.type == VoiceType.CUSTOM) 0 else 1 }
                .thenBy { it.name.lowercase(Locale.US) }
        )
    }

    private suspend fun <T> runWithAiStudioKeyCycle(
        onStatus: (String) -> Unit = {},
        block: suspend (apiKey: String, keyIdx: Int) -> T
    ): T {
        val activePool = prefs.getApiKeys(ProviderMode.AI_STUDIO)
        if (activePool.isEmpty()) {
            throw IllegalStateException("Add an AI Studio (v1beta) API key in Settings → 1. Keys to use Gemini TTS.")
        }
        return geminiClient.runWithApiCycle(
            provider = ProviderMode.AI_STUDIO,
            getKeys = {
                val keys = prefs.getApiKeys(ProviderMode.AI_STUDIO)
                val cycle = prefs.getCycleIndex(ProviderMode.AI_STUDIO)
                keys to cycle
            },
            updateKeys = { k, c ->
                prefs.saveApiKeys(ProviderMode.AI_STUDIO, k)
                prefs.saveCycleIndex(ProviderMode.AI_STUDIO, c)
                val hasKey = k.any { !it.isDisabled }
                _uiState.update { cur ->
                    if (cur.apiProvider == ProviderMode.AI_STUDIO) {
                        cur.copy(apiKeys = k, cycleIdx = c, hasAiStudioKey = hasKey)
                    } else {
                        cur.copy(hasAiStudioKey = hasKey)
                    }
                }
            },
            onStatus = onStatus,
            onLog = { appendLog(it) },
            block = block
        )
    }

    fun selectTtsModel(modelId: String) {
        val clean = modelId.trim().removePrefix("models/").ifBlank { TtsCatalog.DEFAULT_TTS_MODEL }
        prefs.saveSelectedTtsModel(clean)
        _uiState.update { it.copy(selectedTtsModel = clean) }
        syncTtsRuntimeConfig()
        appendLog("Selected TTS model: $clean")
    }

    fun selectDefaultTtsVoice(voiceId: String) {
        val clean = voiceId.trim().ifBlank { TtsCatalog.DEFAULT_VOICE_ID }
        prefs.saveDefaultTtsVoiceId(clean)
        _uiState.update { it.copy(selectedDefaultTtsVoiceId = clean) }
        syncTtsRuntimeConfig()
        val label = TtsCatalog.formatVoiceName(clean, _uiState.value.ttsVoices)
        appendLog("Default TTS voice set → $label ($clean)")
        showToast("Default TTS voice: $label")
    }

    fun updateDefaultTtsStyle(style: String) {
        prefs.saveDefaultTtsStyle(style)
        _uiState.update { it.copy(defaultTtsStyle = style) }
        syncTtsRuntimeConfig()
    }

    fun insertTtsExpressionTag(tag: String) {
        val current = _uiState.value.defaultTtsStyle
        val trimmedEnd = current.trimEnd()
        val updated = if (trimmedEnd.isEmpty()) tag else "$trimmedEnd $tag"
        updateDefaultTtsStyle(updated)
    }

    fun selectTtsLanguage(code: String) {
        prefs.saveTtsLanguageCode(code)
        _uiState.update { it.copy(ttsLanguageCode = code) }
        syncTtsRuntimeConfig()
    }

    fun selectTtsEncoding(encodingId: String) {
        val safe = encodingId.trim().ifBlank { "LINEAR16" }
        prefs.saveTtsAudioEncoding(safe)
        _uiState.update { it.copy(ttsAudioEncoding = safe) }
        syncTtsRuntimeConfig()
    }

    fun updateTtsTemperature(temperature: Float) {
        val rounded = (Math.round(temperature.coerceIn(0f, 2f) * 10.0) / 10.0).toFloat()
        prefs.saveTtsTemperature(rounded)
        _uiState.update { it.copy(ttsTemperature = rounded) }
        syncTtsRuntimeConfig()
    }

    fun toggleSendTtsTemperature(enabled: Boolean) {
        prefs.saveTtsSendTemperature(enabled)
        _uiState.update { it.copy(ttsSendTemperature = enabled) }
        syncTtsRuntimeConfig()
    }

    fun setTtsVoicesExpanded(expanded: Boolean) {
        prefs.setTtsVoicesExpanded(expanded)
        _uiState.update { it.copy(isTtsVoicesExpanded = expanded) }
    }

    fun toggleTtsVoicesExpanded() {
        setTtsVoicesExpanded(!_uiState.value.isTtsVoicesExpanded)
    }

    fun setTtsConfigExpanded(expanded: Boolean) {
        prefs.setTtsConfigExpanded(expanded)
        _uiState.update { it.copy(isTtsConfigExpanded = expanded) }
    }

    fun toggleTtsConfigExpanded() {
        setTtsConfigExpanded(!_uiState.value.isTtsConfigExpanded)
    }

    fun setTtsPromptOptionsExpanded(expanded: Boolean) {
        prefs.setTtsPromptOptionsExpanded(expanded)
        _uiState.update { it.copy(isTtsPromptOptionsExpanded = expanded) }
    }

    fun toggleTtsPromptOptionsExpanded() {
        setTtsPromptOptionsExpanded(!_uiState.value.isTtsPromptOptionsExpanded)
    }

    fun updateTtsVoiceSearchQuery(query: String) {
        _uiState.update { it.copy(ttsVoiceSearchQuery = query) }
    }

    fun selectTtsVoiceTypeFilter(filter: VoiceTypeFilter) {
        _uiState.update { it.copy(ttsVoiceTypeFilter = filter) }
    }

    fun fetchLiveTtsVoices(silent: Boolean = false) {
        if (_uiState.value.isFetchingTtsVoices) return
        viewModelScope.launch {
            _uiState.update { it.copy(isFetchingTtsVoices = true, ttsStatusMessage = "Syncing live voices...") }
            try {
                val remoteVoices = runWithAiStudioKeyCycle { apiKey, _ ->
                    ttsService.fetchLiveVoices(apiKey)
                }
                val merged = mergeAndSortTtsVoices(remoteVoices)
                prefs.saveTtsVoices(remoteVoices)
                _uiState.update {
                    it.copy(
                        ttsVoices = merged,
                        isFetchingTtsVoices = false,
                        ttsStatusMessage = "Synced ${remoteVoices.size} live voices (${merged.size} total)"
                    )
                }
                syncTtsRuntimeConfig()
                appendLog("Synced ${remoteVoices.size} live TTS voices (${merged.size} total with fallbacks).")
                if (!silent) {
                    showToast("Synced ${remoteVoices.size} live voices")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                val msg = err.message ?: "Failed to sync voices"
                _uiState.update {
                    it.copy(
                        isFetchingTtsVoices = false,
                        ttsStatusMessage = "Voice sync failed: $msg"
                    )
                }
                appendLog("TTS voice sync error: $msg")
                if (!silent) {
                    showToast("Voice sync failed: $msg")
                }
            }
        }
    }

    fun previewTtsVoice(voice: TtsVoice) {
        val currentPreviewId = _uiState.value.previewingVoiceId
        if (currentPreviewId == voice.id) {
            stopTtsVoicePreview()
            return
        }
        stopTtsVoicePreview()
        if (_uiState.value.isPlaying) {
            stopPlayback()
        }

        viewModelScope.launch {
            _uiState.update { it.copy(previewingVoiceId = voice.id, ttsStatusMessage = null) }
            try {
                val modelId = _uiState.value.selectedTtsModel.removePrefix("models/")
                    .ifBlank { TtsCatalog.DEFAULT_TTS_MODEL }
                val payload = ttsService.buildPreviewPayload(voice.id, voice.name, modelId)
                val speechRes = runWithAiStudioKeyCycle { apiKey, _ ->
                    ttsService.generateSpeech(apiKey, modelId, payload.toString())
                }
                speechRes.usage?.let { recordTtsTokenUsage(modelId, it, isPartialFailure = false) }

                if (_uiState.value.previewingVoiceId != voice.id) return@launch

                val wavBytes = withContext(Dispatchers.Default) {
                    TtsAudioDecoder.base64ToPlayableWavBytes(speechRes.base64Data, speechRes.mimeType)
                }
                val tempFile = withContext(Dispatchers.IO) {
                    TtsAudioDecoder.writeTempWavFile(app.cacheDir, wavBytes, prefix = "tts_preview")
                }
                if (_uiState.value.previewingVoiceId != voice.id) {
                    runCatching { tempFile.delete() }
                    return@launch
                }

                ttsPreviewTempFile?.let { runCatching { it.delete() } }
                ttsPreviewTempFile = tempFile
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .build()
                    )
                    setDataSource(tempFile.absolutePath)
                    setOnCompletionListener {
                        if (_uiState.value.previewingVoiceId == voice.id) {
                            stopTtsVoicePreview()
                        }
                    }
                    setOnErrorListener { _, _, _ ->
                        stopTtsVoicePreview()
                        true
                    }
                    prepare()
                    start()
                }
                ttsPreviewPlayer = player
            } catch (ce: CancellationException) {
                if (_uiState.value.previewingVoiceId == voice.id) {
                    stopTtsVoicePreview()
                }
                throw ce
            } catch (err: Throwable) {
                val msg = err.message ?: "Preview failed"
                if (_uiState.value.previewingVoiceId == voice.id) {
                    stopTtsVoicePreview()
                }
                _uiState.update { it.copy(ttsStatusMessage = "Preview error: $msg") }
                appendLog("TTS voice preview error (${voice.name}): $msg")
                showToast("Preview failed: $msg")
            }
        }
    }

    fun stopTtsVoicePreview() {
        runCatching {
            ttsPreviewPlayer?.stop()
        }
        runCatching {
            ttsPreviewPlayer?.release()
        }
        ttsPreviewPlayer = null
        ttsPreviewTempFile?.let { runCatching { it.delete() } }
        ttsPreviewTempFile = null
        _uiState.update { it.copy(previewingVoiceId = null) }
    }

    fun requestDeleteTtsVoice(voice: TtsVoice) {
        if (voice.type != VoiceType.CUSTOM || !voice.id.startsWith("voice_")) return
        _uiState.update { it.copy(ttsVoicePendingDelete = voice) }
    }

    fun dismissDeleteTtsVoice() {
        _uiState.update { it.copy(ttsVoicePendingDelete = null) }
    }

    fun confirmDeleteTtsVoice() {
        val target = _uiState.value.ttsVoicePendingDelete ?: return
        _uiState.update { it.copy(ttsVoicePendingDelete = null) }
        viewModelScope.launch {
            try {
                runWithAiStudioKeyCycle { apiKey, _ ->
                    ttsService.deleteCustomVoice(apiKey, target.id)
                }
                val remaining = _uiState.value.ttsVoices.filterNot { it.id == target.id }
                val nextDefault = if (_uiState.value.selectedDefaultTtsVoiceId == target.id) {
                    TtsCatalog.DEFAULT_VOICE_ID
                } else {
                    _uiState.value.selectedDefaultTtsVoiceId
                }
                prefs.saveTtsVoices(remaining.filterNot { f ->
                    f.type == VoiceType.PREBUILT && TtsCatalog.FALLBACK_VOICES.any { it.id == f.id && it.description == f.description }
                })
                prefs.saveDefaultTtsVoiceId(nextDefault)
                _uiState.update {
                    it.copy(
                        ttsVoices = remaining,
                        selectedDefaultTtsVoiceId = nextDefault,
                        ttsStatusMessage = "Deleted voice '${target.name}'"
                    )
                }
                syncTtsRuntimeConfig()
                appendLog("Deleted custom TTS voice: ${target.name} (${target.id})")
                showToast("Deleted voice '${target.name}'")
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                val msg = err.message ?: "Delete failed"
                _uiState.update { it.copy(ttsStatusMessage = "Delete failed: $msg") }
                appendLog("Custom TTS voice delete error (${target.id}): $msg")
                showToast("Delete failed: $msg")
            }
        }
    }

    private suspend fun synthesizeTtsForRuntime(request: TtsRequest): Pair<String, PcmAudioBuffer> {
        val st = _uiState.value
        val modelId = request.model.trim().removePrefix("models/")
            .ifBlank { st.selectedTtsModel.trim().removePrefix("models/").ifBlank { TtsCatalog.DEFAULT_TTS_MODEL } }
        val defaultVoice = request.voice.trim()
            .ifBlank { st.selectedDefaultTtsVoiceId.trim().ifBlank { TtsCatalog.DEFAULT_VOICE_ID } }
        val defaultStyle = request.style.trim()
            .ifBlank { st.defaultTtsStyle.trim() }
        val language = request.language.trim()
            .ifBlank { st.ttsLanguageCode.trim() }
        val encoding = request.encoding.trim()
            .ifBlank { st.ttsAudioEncoding.trim().ifBlank { "LINEAR16" } }
        val temperature = request.temperature?.coerceIn(0f, 2f) ?: st.ttsTemperature
        val sendTemperature = request.sendTemperature ?: st.ttsSendTemperature

        val cacheKey = TtsAudioDecoder.buildCacheKey(
            modelId = modelId,
            request = request,
            resolvedVoiceId = defaultVoice,
            resolvedStyle = defaultStyle,
            resolvedLanguage = language,
            resolvedEncoding = encoding,
            resolvedTemperature = temperature,
            resolvedSendTemp = sendTemperature
        )

        ttsMemoryCache[cacheKey]?.let { hit ->
            return cacheKey to hit
        }

        val diskHit = withContext(Dispatchers.IO) {
            TtsAudioDecoder.readCachedPcm(app.cacheDir, cacheKey)
        }
        if (diskHit != null) {
            ttsMemoryCache[cacheKey] = diskHit
            appendLog("TTS cache hit (disk): key=${cacheKey.take(8)} (${"%.2f".format(diskHit.durationSec)}s)")
            return cacheKey to diskHit
        }

        val payload = ttsService.buildTtsPayload(
            request = request,
            resolvedModel = modelId,
            defaultVoiceId = defaultVoice,
            defaultStyle = defaultStyle,
            defaultLanguage = language,
            defaultEncoding = encoding,
            defaultTemperature = temperature,
            defaultSendTemperature = sendTemperature,
            availableVoices = st.ttsVoices
        )

        appendLog("Synthesizing TTS via $modelId (voice=$defaultVoice, lang=${language.ifBlank { "auto" }}, enc=$encoding)...")
        val speechRes = runWithAiStudioKeyCycle { apiKey, _ ->
            ttsService.generateSpeech(apiKey, modelId, payload.toString())
        }
        speechRes.usage?.let { recordTtsTokenUsage(modelId, it, isPartialFailure = false) }

        val wavBytes = withContext(Dispatchers.Default) {
            TtsAudioDecoder.base64ToPlayableWavBytes(speechRes.base64Data, speechRes.mimeType)
        }
        withContext(Dispatchers.IO) {
            TtsAudioDecoder.writeCachedWav(app.cacheDir, cacheKey, wavBytes)
        }
        val pcmBuffer = withContext(Dispatchers.Default) {
            TtsAudioDecoder.wavBytesToPcmAudioBuffer(wavBytes)
        }
        ttsMemoryCache[cacheKey] = pcmBuffer
        appendLog("TTS ready (${"%.2f".format(pcmBuffer.durationSec)}s, ${pcmBuffer.sampleRate}Hz, key=${cacheKey.take(8)})")
        return cacheKey to pcmBuffer
    }

    private fun recordTtsTokenUsage(
        modelId: String,
        usage: TokenUsageSnapshot,
        isPartialFailure: Boolean = false
    ) {
        if (!usage.hasData) return
        val st = _uiState.value
        val normModel = ModelPricingCatalog.normalizeModelId(modelId.ifBlank { TtsCatalog.DEFAULT_TTS_MODEL })
        val calc = ModelPricingCatalog.calculateCost(
            modelName = normModel,
            usage = usage,
            customOverrides = st.customPricingOverrides,
            estimateCost = st.estimateCostInFreeTier
        )
        val rec = SectionUsageRecord(
            id = UUID.randomUUID().toString(),
            stage = UsageStage.TTS_GENERATION,
            modelName = normModel,
            providerLabel = "AI Studio",
            promptTokens = usage.promptTokens,
            candidatesTokens = usage.candidatesTokens,
            thoughtsTokens = usage.thoughtsTokens,
            cachedTokens = usage.cachedTokens,
            totalTokens = usage.effectiveTotalTokens,
            inputCostUsd = calc.inputCostUsd,
            outputCostUsd = calc.outputCostUsd,
            totalCostUsd = calc.totalCostUsd,
            isPartialFailure = isPartialFailure
        )
        _uiState.update { cur ->
            val nextRecords = cur.usageRecords + rec
            val nextLifetimeTokens = cur.lifetimeTotalTokens + rec.totalTokens
            val nextLifetimeCost = cur.lifetimeTotalCostUsd + rec.totalCostUsd
            prefs.saveLastEditUsageRecords(nextRecords)
            prefs.saveLifetimeTotals(nextLifetimeTokens, nextLifetimeCost)
            cur.copy(
                usageRecords = nextRecords,
                lifetimeTotalTokens = nextLifetimeTokens,
                lifetimeTotalCostUsd = nextLifetimeCost
            )
        }
        appendLog(
            "Cost [${UsageStage.TTS_GENERATION.label}${if (isPartialFailure) " partial" else ""}] → " +
                "${ModelPricingCatalog.formatTokens(rec.totalTokens)} tok " +
                "(in=${rec.promptTokens}, out=${rec.candidatesTokens}, think=${rec.thoughtsTokens}) • " +
                ModelPricingCatalog.formatUsd(rec.totalCostUsd)
        )
    }

    // ---- Custom Vision Models (Universal Slot 1 & Video Slot 2) ----

    fun importCustomModel(uri: Uri, type: CustomVisionModelType) {
        val cur = _uiState.value
        if (cur.isImportingCustomModel) {
            showToast("A custom model import is already in progress.")
            return
        }
        if (cur.isExporting || cur.isBuildingPreviewProxy || cur.isTestingCustomModel) {
            showToast("Wait for current render/test/export to finish before importing a model.")
            return
        }

        val slotLabel = customSlotLabel(type)
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isImportingCustomModel = true,
                    customModelStatusText = "Reading $slotLabel file..."
                )
            }
            val modelsRoot = File(app.filesDir, "custom_models")
            val stagingDir = File(modelsRoot, "${customSlotDirName(type)}_staging")
            try {
                val staged = withContext(Dispatchers.IO) {
                    modelsRoot.mkdirs()
                    if (stagingDir.exists()) stagingDir.deleteRecursively()
                    stagingDir.mkdirs()

                    val displayName = queryDisplayFileName(uri)
                    val lowerName = displayName.lowercase(Locale.US)
                    val isZip = lowerName.endsWith(".zip")
                    val isOnnx = lowerName.endsWith(".onnx")
                    if (!isZip && !isOnnx) {
                        throw IllegalArgumentException("Please select a valid .onnx or .zip model file.")
                    }

                    val onnxFiles = mutableListOf<File>()
                    if (isZip) {
                        app.contentResolver.openInputStream(uri)?.use { rawStream ->
                            ZipInputStream(BufferedInputStream(rawStream)).use { zis ->
                                val buffer = ByteArray(64 * 1024)
                                var entry = zis.nextEntry
                                while (entry != null) {
                                    ensureActive()
                                    val entryName = entry.name
                                    if (!entry.isDirectory &&
                                        !entryName.startsWith("__MACOSX") &&
                                        !entryName.contains("/._")
                                    ) {
                                        val baseName = File(entryName).name
                                        val baseLower = baseName.lowercase(Locale.US)
                                        if (baseName.isNotBlank() &&
                                            !baseName.startsWith(".") &&
                                            (baseLower.endsWith(".onnx") ||
                                                baseLower.endsWith(".onnx_data") ||
                                                baseLower.endsWith(".onnx.data") ||
                                                baseLower.endsWith(".data"))
                                        ) {
                                            val outFile = File(stagingDir, baseName)
                                            outFile.outputStream().use { output ->
                                                while (true) {
                                                    ensureActive()
                                                    val read = zis.read(buffer)
                                                    if (read <= 0) break
                                                    output.write(buffer, 0, read)
                                                }
                                                output.flush()
                                            }
                                            if (baseLower.endsWith(".onnx") && outFile.length() > 1024L) {
                                                onnxFiles.add(outFile)
                                            }
                                        }
                                    }
                                    zis.closeEntry()
                                    entry = zis.nextEntry
                                }
                            }
                        } ?: throw IllegalStateException("Unable to read the selected ZIP file.")

                        if (onnxFiles.isEmpty()) {
                            throw IllegalStateException("ZIP archive contains no .onnx model files.")
                        }
                        if (onnxFiles.size > 2) {
                            throw IllegalStateException(
                                "ZIP contains ${onnxFiles.size} ONNX files; expected 1 unified .onnx or 1 encoder + 1 decoder pair."
                            )
                        }
                    } else {
                        val singleOut = File(stagingDir, customSlotFileName(type))
                        app.contentResolver.openInputStream(uri)?.use { input ->
                            singleOut.outputStream().use { output ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    ensureActive()
                                    val bytesRead = input.read(buffer)
                                    if (bytesRead <= 0) break
                                    output.write(buffer, 0, bytesRead)
                                }
                                output.flush()
                            }
                        } ?: throw IllegalStateException("Unable to read the selected ONNX file.")

                        if (!singleOut.exists() || singleOut.length() <= 1024L) {
                            throw IllegalStateException("Selected ONNX file is empty or unreadable.")
                        }
                        onnxFiles.add(singleOut)
                    }

                    displayName to onnxFiles
                }

                val displayName = staged.first
                val stagedOnnxFiles = staged.second

                _uiState.update {
                    it.copy(
                        customModelStatusText = if (stagedOnnxFiles.size == 2) {
                            "Validating $slotLabel encoder + decoder ONNX pair..."
                        } else {
                            "Fingerprinting & validating $slotLabel ONNX graph..."
                        }
                    )
                }

                val validation = services.smartSegmenter.validateCustomModelPair(
                    primaryPath = stagedOnnxFiles[0].absolutePath,
                    secondaryPath = stagedOnnxFiles.getOrNull(1)?.absolutePath,
                    type = type,
                    originalFileName = displayName
                )
                if (!validation.isValid) {
                    throw IllegalStateException(validation.errorMsg ?: "ONNX graph validation failed.")
                }

                // Unload active session cleanly before replacing files on disk
                services.smartSegmenter.setCustomModelPath(type, null, null)
                services.quickJsRunner.clearVisionCaches()

                val promoted = withContext(Dispatchers.IO) {
                    val finalDir = File(modelsRoot, customSlotDirName(type))
                    val legacyFlat = File(modelsRoot, customSlotFileName(type))
                    if (legacyFlat.exists() && legacyFlat.isFile) {
                        runCatching { legacyFlat.delete() }
                    }
                    promoteDirectory(stagingDir, finalDir)

                    val encName = File(validation.resolvedEncoderPath ?: stagedOnnxFiles[0].name).name
                    val decName = validation.resolvedDecoderPath?.let { File(it).name }
                    val finalEncoder = File(finalDir, encName)
                    val finalDecoder = decName?.let { File(finalDir, it) }
                    val totalBytes = finalDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                    Triple(finalEncoder, finalDecoder, totalBytes)
                }

                val finalEncoder = promoted.first
                val finalDecoder = promoted.second
                val sizeMb = promoted.third / (1024f * 1024f)
                val detectedProfile = validation.detectedProfile

                prefs.saveCustomModel(type, finalEncoder.absolutePath, displayName, finalDecoder?.absolutePath)
                prefs.saveCustomSlotProfile(type, detectedProfile)
                services.smartSegmenter.setCustomModelPath(
                    type = type,
                    filePath = finalEncoder.absolutePath,
                    decoderFilePath = finalDecoder?.absolutePath,
                    profile = detectedProfile
                )
                services.quickJsRunner.clearVisionCaches()

                val info = CustomVisionModelInfo(
                    type = type,
                    fileName = displayName,
                    filePath = finalEncoder.absolutePath,
                    decoderFilePath = finalDecoder?.absolutePath,
                    fileSizeMb = sizeMb,
                    isLoaded = false,
                    errorMsg = null,
                    profile = detectedProfile
                )
                val partDesc = if (finalDecoder != null) "2-part pair" else "single ONNX"
                val availRamMb = queryAvailableRamMb()
                val ramAdvisory = if (sizeMb > 180f || (availRamMb in 1L..2500L && sizeMb > 120f)) {
                    " (Large model — INT8/FP16 recommended for ${availRamMb}MB free RAM)"
                } else {
                    ""
                }

                _uiState.update { st ->
                    when (type) {
                        CustomVisionModelType.PHOTO_DETAIL -> st.copy(
                            customPhotoModelInfo = info,
                            isImportingCustomModel = false,
                            customModelStatusText = "$slotLabel ready ($partDesc, ${"%.1f".format(sizeMb)} MB, dormant 0 MB RAM).$ramAdvisory",
                            customTestPreviewBitmap = null,
                            customTestResultText = ""
                        )
                        CustomVisionModelType.VIDEO_TRACKING -> st.copy(
                            customVideoModelInfo = info,
                            isImportingCustomModel = false,
                            customModelStatusText = "$slotLabel ready ($partDesc, ${"%.1f".format(sizeMb)} MB, dormant 0 MB RAM).$ramAdvisory"
                        )
                    }
                }
                appendLog("Imported $slotLabel ($partDesc): $displayName (${"%.1f".format(sizeMb)} MB). ${validation.summary}$ramAdvisory")
                showToast("$slotLabel imported! Ready on demand.")
            } catch (ce: CancellationException) {
                runCatching { if (stagingDir.exists()) stagingDir.deleteRecursively() }
                _uiState.update {
                    it.copy(
                        isImportingCustomModel = false,
                        customModelStatusText = "$slotLabel import cancelled."
                    )
                }
                throw ce
            } catch (err: Throwable) {
                runCatching { if (stagingDir.exists()) stagingDir.deleteRecursively() }
                val errMsg = err.message ?: "Failed to import model."
                _uiState.update { st ->
                    val existing = when (type) {
                        CustomVisionModelType.PHOTO_DETAIL -> st.customPhotoModelInfo
                        CustomVisionModelType.VIDEO_TRACKING -> st.customVideoModelInfo
                    }
                    val updatedSlot = if (existing != null && File(existing.filePath).exists()) {
                        existing.copy(errorMsg = errMsg)
                    } else {
                        CustomVisionModelInfo(
                            type = type,
                            fileName = "",
                            filePath = "",
                            decoderFilePath = null,
                            fileSizeMb = 0f,
                            isLoaded = false,
                            errorMsg = errMsg
                        )
                    }
                    when (type) {
                        CustomVisionModelType.PHOTO_DETAIL -> st.copy(
                            customPhotoModelInfo = updatedSlot,
                            isImportingCustomModel = false,
                            customModelStatusText = "$slotLabel error: $errMsg"
                        )
                        CustomVisionModelType.VIDEO_TRACKING -> st.copy(
                            customVideoModelInfo = updatedSlot,
                            isImportingCustomModel = false,
                            customModelStatusText = "$slotLabel error: $errMsg"
                        )
                    }
                }
                appendLog("$slotLabel import error: $errMsg")
                showToast("Model import failed: $errMsg")
            }
        }
    }

    fun updateCustomSlotProfile(type: CustomVisionModelType, profile: CustomVisionSlotProfile) {
        val cur = _uiState.value
        if (cur.isImportingCustomModel || cur.isExporting || cur.isBuildingPreviewProxy) {
            showToast("Wait for active import or render to finish first.")
            return
        }
        val currentInfo = when (type) {
            CustomVisionModelType.PHOTO_DETAIL -> cur.customPhotoModelInfo
            CustomVisionModelType.VIDEO_TRACKING -> cur.customVideoModelInfo
        } ?: return

        viewModelScope.launch {
            prefs.saveCustomSlotProfile(type, profile)
            services.smartSegmenter.setCustomSlotProfile(type, profile)
            services.quickJsRunner.clearVisionCaches()

            val updatedInfo = currentInfo.copy(profile = profile)
            _uiState.update { st ->
                when (type) {
                    CustomVisionModelType.PHOTO_DETAIL -> st.copy(
                        customPhotoModelInfo = updatedInfo,
                        customModelStatusText = "Updated Slot 1 calibration: norm=${profile.normPreset.label}, size=${profile.inputSizeCap.label}, head=${profile.outputHeadMode.label}, act=${profile.activationMode.label}, invert=${profile.invertMask}"
                    )
                    CustomVisionModelType.VIDEO_TRACKING -> st.copy(
                        customVideoModelInfo = updatedInfo,
                        customModelStatusText = "Updated Slot 2 calibration."
                    )
                }
            }
            appendLog("Updated ${customSlotLabel(type)} profile → norm=${profile.normPreset.name}, size=${profile.inputSizeCap.name}, head=${profile.outputHeadMode.name}, act=${profile.activationMode.name}, invert=${profile.invertMask}")
        }
    }

    fun testCustomModel(type: CustomVisionModelType = CustomVisionModelType.PHOTO_DETAIL) {
        val cur = _uiState.value
        if (cur.isTestingCustomModel || cur.isImportingCustomModel || cur.isExporting || cur.isBuildingPreviewProxy) {
            showToast("Wait for current operation to finish before testing.")
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isTestingCustomModel = true,
                    customTestResultText = "Running cutout test..."
                )
            }
            var sampleBmp: Bitmap? = null
            try {
                val clips = _uiState.value.userClips
                val firstImgClip = clips.firstOrNull { it.isImage } ?: clips.firstOrNull()
                val loadedBmp = withContext(Dispatchers.IO) {
                    if (firstImgClip != null && firstImgClip.localFile.exists()) {
                        if (firstImgClip.isImage) {
                            FrameExtractor.decodeImageBitmap(firstImgClip.localFile, 720)
                        } else {
                            val retriever = MediaMetadataRetriever()
                            try {
                                retriever.setDataSource(firstImgClip.localFile.absolutePath)
                                FrameExtractor.extractVideoFrame(
                                    retriever = retriever,
                                    durationSec = firstImgClip.durationSec,
                                    timeSec = 0f,
                                    maxEdge = 720,
                                    exact = true
                                )
                            } finally {
                                runCatching { retriever.release() }
                            }
                        }
                    } else {
                        null
                    }
                } ?: buildSampleTestBitmap()
                sampleBmp = loadedBmp

                val testRes = services.smartSegmenter.testCustomModelOnBitmap(loadedBmp, type)
                if (!testRes.success || testRes.cutoutBitmap == null) {
                    val errText = testRes.errorMsg ?: "Cutout test failed."
                    _uiState.update {
                        it.copy(
                            isTestingCustomModel = false,
                            customTestResultText = "Test failed: $errText"
                        )
                    }
                    appendLog("Slot test error: $errText")
                    showToast("Test failed: $errText")
                } else {
                    val resultSummary = "${testRes.elapsedMs}ms • ${testRes.summary}"
                    _uiState.update {
                        it.copy(
                            isTestingCustomModel = false,
                            customTestPreviewBitmap = testRes.cutoutBitmap,
                            customTestResultText = resultSummary
                        )
                    }
                    appendLog("${customSlotLabel(type)} quick test → $resultSummary")
                    showToast("Cutout test complete (${testRes.elapsedMs}ms)!")
                }
            } catch (ce: CancellationException) {
                _uiState.update {
                    it.copy(
                        isTestingCustomModel = false,
                        customTestResultText = "Test cancelled."
                    )
                }
                throw ce
            } catch (err: Throwable) {
                val msg = err.message ?: "Test error"
                _uiState.update {
                    it.copy(
                        isTestingCustomModel = false,
                        customTestResultText = "Test error: $msg"
                    )
                }
                appendLog("Slot test error: $msg")
                showToast("Test failed: $msg")
            } finally {
                if (sampleBmp != null && !sampleBmp.isRecycled) {
                    sampleBmp.recycle()
                }
            }
        }
    }

    private fun buildSampleTestBitmap(): Bitmap {
        val w = 384
        val h = 384
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(Color.rgb(24, 34, 62), Color.rgb(66, 86, 128)),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        // Simple person silhouette figure for offline testing when no clip is loaded
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(214, 54, 58) }
        val skinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(232, 184, 152) }
        val hairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(28, 22, 24) }
        canvas.drawOval(w * 0.22f, h * 0.56f, w * 0.78f, h * 1.15f, bodyPaint)
        canvas.drawCircle(w * 0.50f, h * 0.34f, w * 0.16f, skinPaint)
        canvas.drawArc(w * 0.33f, h * 0.16f, w * 0.67f, h * 0.44f, 180f, 180f, true, hairPaint)
        return bmp
    }

    private fun queryAvailableRamMb(): Long {
        return runCatching {
            val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return@runCatching -1L
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            mi.availMem / (1024L * 1024L)
        }.getOrDefault(-1L)
    }

    fun removeCustomModel(type: CustomVisionModelType) {
        val cur = _uiState.value
        if (cur.isImportingCustomModel || cur.isTestingCustomModel) return
        if (cur.isExporting || cur.isBuildingPreviewProxy) {
            showToast("Wait for current render/export to finish before removing a model.")
            return
        }

        val slotLabel = customSlotLabel(type)
        viewModelScope.launch {
            val existingInfo = when (type) {
                CustomVisionModelType.PHOTO_DETAIL -> _uiState.value.customPhotoModelInfo
                CustomVisionModelType.VIDEO_TRACKING -> _uiState.value.customVideoModelInfo
            }

            services.smartSegmenter.setCustomModelPath(type, null, null)
            services.quickJsRunner.clearVisionCaches()

            withContext(Dispatchers.IO) {
                val modelsRoot = File(app.filesDir, "custom_models")
                val slotDir = File(modelsRoot, customSlotDirName(type))
                if (slotDir.exists()) runCatching { slotDir.deleteRecursively() }
                val legacyFlat = File(modelsRoot, customSlotFileName(type))
                if (legacyFlat.exists()) runCatching { legacyFlat.delete() }
                existingInfo?.filePath?.takeIf { it.isNotBlank() }?.let { runCatching { File(it).delete() } }
                existingInfo?.decoderFilePath?.takeIf { it.isNotBlank() }?.let { runCatching { File(it).delete() } }
            }
            prefs.clearCustomModel(type)

            _uiState.update { st ->
                when (type) {
                    CustomVisionModelType.PHOTO_DETAIL -> st.copy(
                        customPhotoModelInfo = null,
                        customModelStatusText = "$slotLabel removed — built-in EdgeSAM fallback active.",
                        customTestPreviewBitmap = null,
                        customTestResultText = ""
                    )
                    CustomVisionModelType.VIDEO_TRACKING -> st.copy(
                        customVideoModelInfo = null,
                        customModelStatusText = "$slotLabel removed — built-in EdgeSAM fallback active."
                    )
                }
            }
            appendLog("Removed $slotLabel model — falling back to built-in EdgeSAM → MediaPipe.")
            showToast("$slotLabel removed")
        }
    }

    private fun syncCustomModelsToSegmenter() {
        val st = _uiState.value
        services.smartSegmenter.configureCustomModels(
            photoPath = st.customPhotoModelInfo?.filePath?.takeIf { it.isNotBlank() },
            videoPath = st.customVideoModelInfo?.filePath?.takeIf { it.isNotBlank() },
            photoDecoderPath = st.customPhotoModelInfo?.decoderFilePath?.takeIf { it.isNotBlank() },
            videoDecoderPath = st.customVideoModelInfo?.decoderFilePath?.takeIf { it.isNotBlank() },
            photoProfile = st.customPhotoModelInfo?.profile ?: CustomVisionSlotProfile(),
            videoProfile = st.customVideoModelInfo?.profile ?: CustomVisionSlotProfile()
        )
    }

    private fun resolveSavedCustomModelInfo(type: CustomVisionModelType): CustomVisionModelInfo? {
        val path = prefs.getCustomModelPath(type)
        if (path.isBlank()) return null
        val file = File(path)
        if (!file.exists() || file.length() <= 1024L) {
            prefs.clearCustomModel(type)
            return null
        }
        val decPath = prefs.getCustomModelDecoderPath(type)
        val decoderFile = if (decPath.isNotBlank()) {
            val df = File(decPath)
            if (!df.exists() || df.length() <= 1024L) {
                prefs.clearCustomModel(type)
                return null
            }
            df
        } else {
            null
        }
        val savedName = prefs.getCustomModelName(type).ifBlank { file.name }
        val savedProfile = prefs.getCustomSlotProfile(type)
        val slotDir = File(File(app.filesDir, "custom_models"), customSlotDirName(type))
        val totalBytes = if (slotDir.exists() && slotDir.isDirectory) {
            slotDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        } else {
            file.length() + (decoderFile?.length() ?: 0L)
        }
        return CustomVisionModelInfo(
            type = type,
            fileName = savedName,
            filePath = file.absolutePath,
            decoderFilePath = decoderFile?.absolutePath,
            fileSizeMb = totalBytes / (1024f * 1024f),
            isLoaded = false,
            errorMsg = null,
            profile = savedProfile
        )
    }

    private fun promoteDirectory(stagingDir: File, finalDir: File) {
        if (finalDir.exists()) {
            finalDir.deleteRecursively()
        }
        if (!stagingDir.renameTo(finalDir)) {
            finalDir.mkdirs()
            stagingDir.copyRecursively(finalDir, overwrite = true)
            stagingDir.deleteRecursively()
        }
    }

    private fun queryDisplayFileName(uri: Uri): String {
        val queried = runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull()
        return queried?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "custom_model.onnx"
    }

    private fun customSlotDirName(type: CustomVisionModelType): String = when (type) {
        CustomVisionModelType.PHOTO_DETAIL -> "photo_detail"
        CustomVisionModelType.VIDEO_TRACKING -> "video_tracking"
    }

    private fun customSlotFileName(type: CustomVisionModelType): String = when (type) {
        CustomVisionModelType.PHOTO_DETAIL -> "custom_photo_detail.onnx"
        CustomVisionModelType.VIDEO_TRACKING -> "custom_video_tracking.onnx"
    }

    private fun customSlotLabel(type: CustomVisionModelType): String = when (type) {
        CustomVisionModelType.PHOTO_DETAIL -> "Photo Detail Model"
        CustomVisionModelType.VIDEO_TRACKING -> "Video Tracking Model"
    }

    // ---- Token Usage & Pricing Management ----

    fun setEstimateCostInFreeTier(enabled: Boolean) {
        prefs.setEstimateCostInFreeTier(enabled)
        _uiState.update { cur ->
            val recalculated = recalculateRecordsCost(cur.usageRecords, cur.customPricingOverrides, enabled)
            prefs.saveLastEditUsageRecords(recalculated)
            cur.copy(estimateCostInFreeTier = enabled, usageRecords = recalculated)
        }
        showToast(if (enabled) "Showing estimated USD cost" else "Free-tier mode: USD cost set to $0")
    }

    fun saveModelPricingOverride(
        modelId: String,
        inputPer1M: Double,
        outputPer1M: Double,
        inputOver200kPer1M: Double? = null,
        outputOver200kPer1M: Double? = null
    ) {
        val norm = ModelPricingCatalog.normalizeModelId(modelId)
        if (norm.isBlank()) return
        val (baseRule, _) = ModelPricingCatalog.resolveRule(norm)
        val updatedRule = baseRule.copy(
            modelId = norm,
            inputPer1M = inputPer1M.coerceAtLeast(0.0),
            outputPer1M = outputPer1M.coerceAtLeast(0.0),
            inputOver200kPer1M = inputOver200kPer1M?.coerceAtLeast(0.0),
            outputOver200kPer1M = outputOver200kPer1M?.coerceAtLeast(0.0),
            isCustomOverride = true
        )
        _uiState.update { cur ->
            val nextOverrides = cur.customPricingOverrides.toMutableMap().apply { put(norm, updatedRule) }
            prefs.saveCustomPricingOverrides(nextOverrides)
            val recalculated = recalculateRecordsCost(cur.usageRecords, nextOverrides, cur.estimateCostInFreeTier)
            prefs.saveLastEditUsageRecords(recalculated)
            cur.copy(customPricingOverrides = nextOverrides, usageRecords = recalculated)
        }
        appendLog("Saved custom pricing for $norm → in=${ModelPricingCatalog.formatUsd(updatedRule.inputPer1M)}/1M, out=${ModelPricingCatalog.formatUsd(updatedRule.outputPer1M)}/1M")
        showToast("Updated pricing for $norm")
    }

    fun resetModelPricingOverride(modelId: String) {
        val norm = ModelPricingCatalog.normalizeModelId(modelId)
        if (norm.isBlank()) return
        _uiState.update { cur ->
            val nextOverrides = cur.customPricingOverrides.toMutableMap().apply { remove(norm) }
            prefs.saveCustomPricingOverrides(nextOverrides)
            val recalculated = recalculateRecordsCost(cur.usageRecords, nextOverrides, cur.estimateCostInFreeTier)
            prefs.saveLastEditUsageRecords(recalculated)
            cur.copy(customPricingOverrides = nextOverrides, usageRecords = recalculated)
        }
        showToast("Reset pricing for $norm to default")
    }

    fun clearCurrentEditUsage() {
        prefs.saveLastEditUsageRecords(emptyList())
        _uiState.update { it.copy(usageRecords = emptyList()) }
        showToast("Current edit token ledger cleared")
    }

    fun resetLifetimeUsage() {
        prefs.saveLifetimeTotals(0L, 0.0)
        _uiState.update { it.copy(lifetimeTotalTokens = 0L, lifetimeTotalCostUsd = 0.0) }
        showToast("Lifetime usage totals reset")
    }

    private fun recalculateRecordsCost(
        records: List<SectionUsageRecord>,
        overrides: Map<String, ModelPricingRule>,
        estimateCost: Boolean
    ): List<SectionUsageRecord> {
        return records.map { rec ->
            val snap = TokenUsageSnapshot(
                promptTokens = rec.promptTokens,
                candidatesTokens = rec.candidatesTokens,
                thoughtsTokens = rec.thoughtsTokens,
                cachedTokens = rec.cachedTokens,
                totalTokens = rec.totalTokens
            )
            val calc = ModelPricingCatalog.calculateCost(rec.modelName, snap, overrides, estimateCost)
            rec.copy(
                inputCostUsd = calc.inputCostUsd,
                outputCostUsd = calc.outputCostUsd,
                totalCostUsd = calc.totalCostUsd
            )
        }
    }

    private fun recordTokenUsage(
        stage: UsageStage,
        usage: TokenUsageSnapshot,
        isPartialFailure: Boolean = false
    ) {
        if (!usage.hasData) return
        val st = _uiState.value
        val modelName = st.selectedModel.ifBlank { "unknown" }
        val calc = ModelPricingCatalog.calculateCost(
            modelName = modelName,
            usage = usage,
            customOverrides = st.customPricingOverrides,
            estimateCost = st.estimateCostInFreeTier
        )
        val rec = SectionUsageRecord(
            id = UUID.randomUUID().toString(),
            stage = stage,
            modelName = ModelPricingCatalog.normalizeModelId(modelName),
            providerLabel = st.apiProvider.shortLabel,
            promptTokens = usage.promptTokens,
            candidatesTokens = usage.candidatesTokens,
            thoughtsTokens = usage.thoughtsTokens,
            cachedTokens = usage.cachedTokens,
            totalTokens = usage.effectiveTotalTokens,
            inputCostUsd = calc.inputCostUsd,
            outputCostUsd = calc.outputCostUsd,
            totalCostUsd = calc.totalCostUsd,
            isPartialFailure = isPartialFailure
        )
        _uiState.update { cur ->
            val nextRecords = cur.usageRecords + rec
            val nextLifetimeTokens = cur.lifetimeTotalTokens + rec.totalTokens
            val nextLifetimeCost = cur.lifetimeTotalCostUsd + rec.totalCostUsd
            prefs.saveLastEditUsageRecords(nextRecords)
            prefs.saveLifetimeTotals(nextLifetimeTokens, nextLifetimeCost)
            cur.copy(
                usageRecords = nextRecords,
                lifetimeTotalTokens = nextLifetimeTokens,
                lifetimeTotalCostUsd = nextLifetimeCost
            )
        }
        appendLog(
            "Cost [${stage.label}${if (isPartialFailure) " partial" else ""}] → " +
                "${ModelPricingCatalog.formatTokens(rec.totalTokens)} tok " +
                "(in=${rec.promptTokens}, out=${rec.candidatesTokens}, think=${rec.thoughtsTokens}) • " +
                ModelPricingCatalog.formatUsd(rec.totalCostUsd)
        )
    }

    // ---- Step 1: Reference Input & Analysis ----

    fun loadReferenceVideo(uri: Uri) {
        refLoadJob?.cancel()
        refLoadJob = viewModelScope.launch {
            resetReferenceState(silent = true)
            try {
                val (file, nameMime) = FrameExtractor.copyUriToCache(app, uri, "ref")
                val meta = FrameExtractor.probeVideoMetadata(file)
                _uiState.update {
                    it.copy(
                        refSourceType = ReferenceSourceType.FILE,
                        refFile = file,
                        refUri = Uri.fromFile(file),
                        refName = nameMime.first,
                        refDurationSec = meta.durationSec,
                        refWidth = meta.width,
                        refHeight = meta.height
                    )
                }
                appendLog("Loaded reference video: ${nameMime.first} (${"%.2f".format(meta.durationSec)}s, ${meta.width}x${meta.height})")

                val pcm = BeatDetector.decodeAudioFromFile(file, maxDurationSec = Float.POSITIVE_INFINITY)
                services.quickJsRunner.setReferenceAudioSource(file, pcm)
                if (pcm != null) {
                    refAudioBuffer = pcm
                    val beats = BeatDetector.detectAudioBeats(pcm)
                    _uiState.update { it.copy(refBeats = beats) }
                    services.quickJsRunner.setReferenceTelemetry(
                        durationSec = meta.durationSec,
                        width = meta.width,
                        height = meta.height,
                        beatsSec = beats,
                        sceneCutsSec = _uiState.value.refSceneCuts
                    )
                    appendLog("Decoded audio (${"%.2f".format(pcm.durationSec)}s, ${pcm.sampleRate}Hz). Detected ${beats.size} audio beat peaks.")
                } else {
                    services.quickJsRunner.setReferenceTelemetry(
                        durationSec = meta.durationSec,
                        width = meta.width,
                        height = meta.height,
                        beatsSec = emptyList(),
                        sceneCutsSec = _uiState.value.refSceneCuts
                    )
                    appendLog("Reference audio decode skipped or silent track.")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                appendLog("Reference load error: ${err.message}")
                showToast("Failed to load reference: ${err.message}")
            }
        }
    }

    fun loadYoutubeReference(rawUrl: String) {
        val parsed = parseYoutubeUrl(rawUrl)
        if (parsed == null) {
            showToast("Enter a valid YouTube or Shorts URL.")
            return
        }
        clearReference(silent = true)
        _uiState.update {
            it.copy(
                refSourceType = ReferenceSourceType.YOUTUBE,
                refYoutubeUrl = parsed.watchUrl,
                refYoutubeId = parsed.id,
                refName = parsed.watchUrl
            )
        }
        appendLog("Loaded YouTube Reference URL: ${parsed.watchUrl} (ready for native Gemini video+audio analysis).")
        showToast("YouTube reference loaded! Tap Analyze Reference.")
    }

    fun clearReference(silent: Boolean = false) {
        refLoadJob?.cancel()
        refLoadJob = null
        resetReferenceState(silent)
    }

    private fun resetReferenceState(silent: Boolean) {
        if (_uiState.value.isAnalyzingTracking && _uiState.value.trackingTargetLabel == "reference") {
            cancelTrackingAnalysis()
        }
        refAudioBuffer = null
        services.quickJsRunner.setReferenceAudioSource(null, null)
        services.quickJsRunner.setReferenceTelemetry(0f, 0, 0, emptyList(), emptyList())
        _uiState.update {
            it.copy(
                refSourceType = ReferenceSourceType.NONE,
                refFile = null,
                refUri = null,
                refName = "",
                refYoutubeUrl = "",
                refYoutubeId = "",
                refDurationSec = 0f,
                refWidth = 0,
                refHeight = 0,
                refBeats = emptyList(),
                refSceneCuts = emptyList(),
                refCutSheetB64 = null,
                refStoryboardB64 = null,
                refAnalysis = null,
                refTrackingReport = null,
                toolsCode = "",
                step1Done = false,
                stage1Monitor = ProcessMonitorState(),
                blueprintJsonText = "No reference or prompt plan generated yet.",
                toolsCodeText = "AI will synthesize custom JS tools here after analyzing a reference video (optional in prompt-only mode)."
            )
        }
        if (!silent) {
            appendLog("Reference cleared → Ready for new reference or Prompt/Media mode.")
            showToast("Reference cleared")
        }
    }

    fun analyzeReference() {
        val st = _uiState.value
        if (st.refSourceType == ReferenceSourceType.NONE) {
            showToast("Upload a reference video or load a YouTube URL first.")
            return
        }
        if (st.apiKeys.isEmpty() || st.selectedModel.isBlank()) {
            showToast("Add API key and fetch live model in Settings.")
            return
        }

        prefs.saveLastEditUsageRecords(emptyList())
        _uiState.update { it.copy(usageRecords = emptyList()) }

        activeStageJob?.cancel()
        val tracker = TelemetryStreamTracker(
            onMonitorUpdate = { m -> _uiState.update { it.copy(stage1Monitor = m) } },
            onLiveStreamUpdate = { txt, status -> _uiState.update { it.copy(liveStreamText = txt, streamMonitorStatus = status) } },
            onLog = { appendLog(it) }
        )

        activeStageJob = viewModelScope.launch {
            tracker.start(this, "Preparing reference analysis...")
            syncCrashCheckpoint("Stage 1: Reference Analysis", inProgress = true, forceFlush = true)
            try {
                if (_uiState.value.refSourceType == ReferenceSourceType.FILE && refAudioBuffer == null) {
                    refLoadJob?.join()
                }
                val cur = _uiState.value
                val isYt = cur.refSourceType == ReferenceSourceType.YOUTUBE
                var storyboard = cur.refStoryboardB64
                var cutSheet = cur.refCutSheetB64
                var cuts = cur.refSceneCuts

                if (!isYt && (storyboard == null || cutSheet == null) && cur.refFile != null) {
                    val insp = InspectionSheetBuilder.extractReferenceInspectionData(
                        videoFile = cur.refFile,
                        durationSec = cur.refDurationSec,
                        width = cur.refWidth,
                        height = cur.refHeight,
                        beatsSec = cur.refBeats,
                        onProgress = { msg, p, feed ->
                            tracker.setStatus(msg, p)
                            tracker.setFeedMessage(feed)
                        }
                    )
                    storyboard = insp.storyboardB64
                    cutSheet = insp.cutSheetB64
                    cuts = insp.sceneCuts
                    _uiState.update {
                        it.copy(refStoryboardB64 = storyboard, refCutSheetB64 = cutSheet, refSceneCuts = cuts)
                    }
                    appendLog("Detected ${cuts.size} visual scene cuts: $cuts")
                    appendLog("Extracted Cut/Beat Keyframe Sheet (4-col) + 25-frame helper storyboard (5x5).")
                }

                val promptText = StagePromptFactory.buildStage1Prompt(
                    isYoutube = isYt,
                    youtubeUrl = cur.refYoutubeUrl,
                    refDurationSec = cur.refDurationSec,
                    sceneCuts = cuts,
                    beatsSec = cur.refBeats
                )

                val resultText = geminiClient.runWithApiCycle(
                    provider = cur.apiProvider,
                    getKeys = { _uiState.value.apiKeys to _uiState.value.cycleIdx },
                    updateKeys = { k, c ->
                        prefs.saveApiKeys(_uiState.value.apiProvider, k)
                        prefs.saveCycleIndex(_uiState.value.apiProvider, c)
                        _uiState.update { s -> s.copy(apiKeys = k, cycleIdx = c) }
                    },
                    onStatus = { msg -> tracker.setStatus(msg, null) },
                    onLog = { appendLog(it) },
                    onRetryReset = { tracker.resetStreamPhase() }
                ) { apiKey, _ ->
                    val parts = mutableListOf<GeminiPart>()
                    parts.add(GeminiPart.Text("PRIMARY REFERENCE VIDEO (the actual edit to reverse-engineer):"))
                    if (isYt) {
                        parts.add(GeminiPart.FileData(fileUri = cur.refYoutubeUrl))
                    } else if (cur.refFile != null) {
                        parts.add(
                            geminiClient.buildFileMediaPart(
                                file = cur.refFile,
                                mimeType = "video/mp4",
                                provider = cur.apiProvider,
                                apiKey = apiKey,
                                onStatus = { s, p -> tracker.setStatus(s, p) },
                                onFeed = { f -> tracker.setFeedMessage(f) },
                                onLog = { appendLog(it) }
                            )
                        )
                    }
                    if (!isYt && cutSheet != null) {
                        parts.add(GeminiPart.Text("EXACT CUT & BEAT KEYFRAME SHEET (frames captured directly at detected scene cuts & beats — use this to verify every sub-second cut and transition!):"))
                        parts.add(GeminiPart.InlineData("image/jpeg", cutSheet))
                    }
                    if (!isYt && storyboard != null) {
                        parts.add(GeminiPart.Text("HELPER DIAGNOSTIC 5x5 TIMESTAMP STORYBOARD ONLY (NOT part of the video — 25 evenly-spaced frame thumbnails of the same video above; NEVER include this 5x5 grid in timelineBlueprint or tools!):"))
                        parts.add(GeminiPart.InlineData("image/jpeg", storyboard))
                    }
                    parts.add(GeminiPart.Text(promptText))

                    var attemptUsage: TokenUsageSnapshot? = null
                    try {
                        val out = geminiClient.streamGenerateContent(
                            provider = cur.apiProvider,
                            modelName = cur.selectedModel,
                            parts = parts,
                            apiKey = apiKey,
                            thinkingLevel = cur.thinkingLevel,
                            onStatus = { s, p -> tracker.setStatus(s, p) },
                            onLog = { appendLog(it) },
                            onToken = { txt, isThought -> tracker.appendToken(txt, isThought) },
                            onUsage = { u -> attemptUsage = u }
                        )
                        attemptUsage?.let { recordTokenUsage(UsageStage.REFERENCE_ANALYSIS, it, isPartialFailure = false) }
                        out
                    } catch (e: Throwable) {
                        attemptUsage?.let { recordTokenUsage(UsageStage.REFERENCE_ANALYSIS, it, isPartialFailure = true) }
                        throw e
                    }
                }

                tracker.setStatus("Parsing blueprint & compiling AI tools...", 0.95f)
                syncCrashCheckpoint("Stage 1: Compiling AI Tools", inProgress = true, forceFlush = true)
                val parsed = geminiClient.parseJsonAndCodeResult(resultText, "toolsCode")
                val blueprint = geminiClient.decodeJson(parsed.rawJson, ReferenceBlueprint())
                val toolsJs = parsed.code.ifBlank { "const tools = {};" }
                val toolNames = services.quickJsRunner.compileTools(toolsJs)

                _uiState.update { stateNow ->
                    stateNow.copy(
                        refAnalysis = blueprint,
                        toolsCode = toolsJs,
                        toolsCodeText = toolsJs,
                        blueprintJsonText = prettyJson.encodeToString(blueprint),
                        refDurationSec = if (isYt && blueprint.meta.durationSec > 0) blueprint.meta.durationSec.toFloat() else stateNow.refDurationSec,
                        refBeats = if (isYt && blueprint.meta.beatsSec.isNotEmpty()) blueprint.meta.beatsSec else stateNow.refBeats,
                        refSceneCuts = if (isYt && blueprint.meta.sceneCutsSec.isNotEmpty()) blueprint.meta.sceneCutsSec else stateNow.refSceneCuts,
                        step1Done = true
                    )
                }
                tracker.finish(
                    "Done! ${blueprint.timelineBlueprint.size} segments & ${toolNames.size} tools synthesized.",
                    success = true
                )
                appendLog("Stage 1 complete → ${blueprint.timelineBlueprint.size} segments parsed. Compiled tools: $toolNames")
                showToast("Reference analyzed! Tap Next to upload media or prompt.")
            } catch (e: CancellationException) {
                tracker.finish("Cancelled by user.", success = false)
                appendLog("Stage 1 cancelled by user.")
            } catch (err: Throwable) {
                val msg = err.message ?: "Stage 1 failed"
                val isModelIssue = Regex("503|high demand|overloaded|unavailable|400|404|did not respond", RegexOption.IGNORE_CASE).containsMatchIn(msg)
                tracker.finish(msg, success = false, showSwitchModel = isModelIssue)
                appendLog("Stage 1 error: $msg")
                showToast("Analysis failed: $msg")
            } finally {
                syncCrashCheckpoint("Idle", inProgress = false, forceFlush = true)
            }
        }
    }

    fun cancelActiveProcess() {
        activeStageJob?.cancel()
        activeStageJob = null
        syncCrashCheckpoint("Idle", inProgress = false, forceFlush = true)
    }

    // ---- Zero-Click Auto Object & Motion Tracking (No API) ----

    fun setIncludeTrackingInPrompts(enabled: Boolean) {
        _uiState.update { it.copy(includeTrackingInPrompts = enabled) }
    }

    fun cancelTrackingAnalysis() {
        trackingJob?.cancel()
        trackingJob = null
        _uiState.update {
            it.copy(
                isAnalyzingTracking = false,
                trackingTargetLabel = "",
                trackingStatusText = "Object tracking cancelled.",
                trackingProgress = 0f
            )
        }
    }

    fun analyzeReferenceTracking() {
        val st = _uiState.value
        val file = st.refFile
        if (st.refSourceType != ReferenceSourceType.FILE || file == null || !file.exists()) {
            showToast("Upload a local reference video first.")
            return
        }
        if (st.isAnalyzingTracking) {
            showToast("Object tracking is already running.")
            return
        }

        trackingJob?.cancel()
        trackingJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzingTracking = true,
                    trackingTargetLabel = "reference",
                    trackingProgress = 0.03f,
                    trackingStatusText = "Scanning reference video objects (No API)..."
                )
            }
            try {
                val cur = _uiState.value
                val report = services.subjectTrackerAnalyzer.analyzeVideoFile(
                    videoFile = file,
                    clipIndex = -1,
                    sourceRole = "reference",
                    clipName = cur.refName.ifBlank { file.name },
                    durationSec = cur.refDurationSec,
                    width = cur.refWidth,
                    height = cur.refHeight,
                    existingSceneCutsSec = cur.refSceneCuts,
                    targetAspectW = cur.refWidth.takeIf { it > 0 } ?: 9,
                    targetAspectH = cur.refHeight.takeIf { it > 0 } ?: 16,
                    onProgress = { prog, msg ->
                        _uiState.update {
                            it.copy(trackingProgress = prog.coerceIn(0f, 1f), trackingStatusText = msg)
                        }
                    }
                )
                _uiState.update {
                    it.copy(
                        refTrackingReport = report,
                        isAnalyzingTracking = false,
                        trackingTargetLabel = "",
                        trackingProgress = 1f,
                        trackingStatusText = "Reference tracked: ${report.summaryLine}"
                    )
                }
                appendLog("Zero-click reference tracking complete → ${report.summaryLine}")
                showToast("Reference tracking ready! Copy or download below.")
            } catch (ce: CancellationException) {
                _uiState.update {
                    it.copy(
                        isAnalyzingTracking = false,
                        trackingTargetLabel = "",
                        trackingProgress = 0f,
                        trackingStatusText = "Reference tracking cancelled."
                    )
                }
                appendLog("Reference object tracking cancelled by user.")
            } catch (err: Throwable) {
                _uiState.update {
                    it.copy(
                        isAnalyzingTracking = false,
                        trackingTargetLabel = "",
                        trackingProgress = 0f,
                        trackingStatusText = "Tracking error: ${err.message}"
                    )
                }
                appendLog("Reference tracking error: ${err.message}")
                showToast("Tracking failed: ${err.message}")
            }
        }
    }

    fun analyzeUserClipsTracking() {
        val st = _uiState.value
        if (st.userClips.isEmpty()) {
            showToast("Upload at least one image or video clip first.")
            return
        }
        if (st.isAnalyzingTracking) {
            showToast("Object tracking is already running.")
            return
        }

        trackingJob?.cancel()
        trackingJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzingTracking = true,
                    trackingTargetLabel = "clips",
                    trackingProgress = 0.03f,
                    trackingStatusText = "Starting zero-click tracking for ${st.userClips.size} clip(s)..."
                )
            }
            try {
                val cur = _uiState.value
                val results = cur.userClipTrackingReports.toMutableMap()
                val totalClips = cur.userClips.size.coerceAtLeast(1)

                for ((idx, clip) in cur.userClips.withIndex()) {
                    val clipTargetW = clip.width.takeIf { it > 0 }
                        ?: cur.refAnalysis?.meta?.aspectWidth?.takeIf { it > 0 }
                        ?: cur.refWidth.takeIf { it > 0 }
                        ?: 9
                    val clipTargetH = clip.height.takeIf { it > 0 }
                        ?: cur.refAnalysis?.meta?.aspectHeight?.takeIf { it > 0 }
                        ?: cur.refHeight.takeIf { it > 0 }
                        ?: 16
                    val baseProg = idx.toFloat() / totalClips.toFloat()
                    val report = services.subjectTrackerAnalyzer.analyzeClipAsset(
                        clip = clip,
                        clipIndex = idx,
                        targetAspectW = clipTargetW,
                        targetAspectH = clipTargetH,
                        onProgress = { subProg, msg ->
                            val overall = (baseProg + (subProg / totalClips.toFloat())).coerceIn(0f, 1f)
                            _uiState.update {
                                it.copy(
                                    trackingProgress = overall,
                                    trackingStatusText = "Clip #$idx/${totalClips}: $msg"
                                )
                            }
                        }
                    )
                    results[clip.id] = report
                    _uiState.update { it.copy(userClipTrackingReports = results.toMap()) }
                    appendLog("Zero-click tracking clip #$idx (${clip.name}) → ${report.summaryLine}")
                }

                _uiState.update {
                    it.copy(
                        isAnalyzingTracking = false,
                        trackingTargetLabel = "",
                        trackingProgress = 1f,
                        trackingStatusText = "Tracked ${cur.userClips.size} clip(s) — ready to Copy / Download or use in AI Studio!"
                    )
                }
                showToast("Object tracking complete for ${cur.userClips.size} clip(s)!")
            } catch (ce: CancellationException) {
                _uiState.update {
                    it.copy(
                        isAnalyzingTracking = false,
                        trackingTargetLabel = "",
                        trackingProgress = 0f,
                        trackingStatusText = "Clip tracking cancelled."
                    )
                }
                appendLog("Clip object tracking cancelled by user.")
            } catch (err: Throwable) {
                _uiState.update {
                    it.copy(
                        isAnalyzingTracking = false,
                        trackingTargetLabel = "",
                        trackingProgress = 0f,
                        trackingStatusText = "Tracking error: ${err.message}"
                    )
                }
                appendLog("Clip tracking error: ${err.message}")
                showToast("Tracking failed: ${err.message}")
            }
        }
    }

    fun buildTrackingExportText(
        includeRef: Boolean = true,
        includeUserClips: Boolean = true
    ): String {
        val cur = _uiState.value
        val refReport = if (includeRef) cur.refTrackingReport else null
        val clipReports = if (includeUserClips) {
            cur.userClips.mapIndexedNotNull { idx, clip ->
                cur.userClipTrackingReports[clip.id]?.copy(clipIndex = idx)
            }
        } else {
            emptyList()
        }
        return TrackingExportFormatter.formatTrackingBundle(refReport, clipReports)
    }

    fun writeTrackingFileAndGetUri(
        includeRef: Boolean = true,
        includeUserClips: Boolean = true
    ): Uri {
        val dir = File(app.cacheDir, "tracking").apply { mkdirs() }
        val file = File(dir, "editora-tracking-${System.currentTimeMillis()}.txt")
        file.writeText(buildTrackingExportText(includeRef, includeUserClips))
        return FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
    }

    // ---- Step 2: User Media, Audio & Prompts ----

    fun setOutputMode(mode: OutputMode) {
        _uiState.update { st ->
            st.copy(
                outputMode = mode,
                targetImageFormat = resolveTargetImageFormat(st.userClips)
            )
        }
        appendLog("Output mode switched → ${mode.label}")
        showToast("Output mode: ${mode.label}")
    }

    private fun resolveTargetImageFormat(clips: List<ClipAsset>): ImageExportFormat {
        val primaryImage = clips.firstOrNull { it.isImage }
        return ImageExportFormat.fromClip(primaryImage)
    }

    fun addUserClips(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            showToast("Loading ${uris.size} file(s)...")
            val newClips = mutableListOf<ClipAsset>()
            for (uri in uris) {
                try {
                    val (file, nameMime) = FrameExtractor.copyUriToCache(app, uri, "clip")
                    val isImg = FrameExtractor.isImageAsset(nameMime.first, nameMime.second)
                    if (isImg) {
                        val bmp = FrameExtractor.decodeImageBitmap(file, 1080)
                        val sheetBmp = Bitmap.createScaledBitmap(bmp, 512, max(120, ((512f * bmp.height) / bmp.width).roundToInt()), true)
                        val b64 = FrameExtractor.bitmapToJpegBase64(sheetBmp, 84)
                        val thumb = Bitmap.createScaledBitmap(bmp, 220, max(100, ((220f * bmp.height) / bmp.width).roundToInt()), true)
                        val w = bmp.width
                        val h = bmp.height
                        if (sheetBmp !== bmp) sheetBmp.recycle()
                        bmp.recycle()
                        val dur = _uiState.value.refDurationSec.takeIf { it > 0.2f } ?: 10f
                        newClips.add(
                            ClipAsset(
                                id = UUID.randomUUID().toString(),
                                uri = uri,
                                localFile = file,
                                name = nameMime.first,
                                mimeType = nameMime.second,
                                isImage = true,
                                durationSec = dur,
                                width = w,
                                height = h,
                                hasAudio = false,
                                audioBuffer = null,
                                audioDurationSec = 0f,
                                thumbnail = thumb,
                                contactSheetBase64 = b64
                            )
                        )
                        appendLog("Inspected user image: ${nameMime.first} (${w}x${h}) → Ready for AI edit.")
                    } else {
                        val meta = FrameExtractor.probeVideoMetadata(file)
                        val audioBuf = if (meta.hasAudio) {
                            BeatDetector.decodeAudioFromFile(file, maxDurationSec = Float.POSITIVE_INFINITY)
                        } else {
                            null
                        }
                        val audioDur = if (meta.hasAudio) {
                            audioBuf?.durationSec ?: BeatDetector.probeAudioDurationSec(file)
                        } else {
                            0f
                        }
                        val (thumb, sheetB64) = InspectionSheetBuilder.buildVideoContactSheet(file, meta.durationSec, meta.width, meta.height)
                        newClips.add(
                            ClipAsset(
                                id = UUID.randomUUID().toString(),
                                uri = uri,
                                localFile = file,
                                name = nameMime.first,
                                mimeType = nameMime.second,
                                isImage = false,
                                durationSec = meta.durationSec,
                                width = meta.width,
                                height = meta.height,
                                hasAudio = meta.hasAudio || audioBuf != null,
                                audioBuffer = audioBuf,
                                audioDurationSec = audioDur,
                                thumbnail = thumb,
                                contactSheetBase64 = sheetB64
                            )
                        )
                        appendLog("Inspected user video: ${nameMime.first} (${"%.2f".format(meta.durationSec)}s, ${meta.width}x${meta.height}, audio=${if (audioDur > 0f) "%.2f".format(audioDur) + "s" else "none"})")
                    }
                } catch (err: Throwable) {
                    appendLog("Media load error: ${err.message}")
                    showToast("Media error: ${err.message}")
                }
            }
            if (newClips.isNotEmpty()) {
                services.quickJsRunner.clearVisionCaches()
                _uiState.update { st ->
                    val nextClips = st.userClips + newClips
                    st.copy(
                        userClips = nextClips,
                        targetImageFormat = resolveTargetImageFormat(nextClips)
                    )
                }
            }
        }
    }

    fun removeUserClip(index: Int) {
        services.quickJsRunner.clearVisionCaches()
        _uiState.update { st ->
            if (index !in st.userClips.indices) st
            else {
                val removedId = st.userClips[index].id
                val updatedList = st.userClips.toMutableList().apply { removeAt(index) }
                st.copy(
                    userClips = updatedList,
                    userClipTrackingReports = st.userClipTrackingReports - removedId,
                    targetImageFormat = resolveTargetImageFormat(updatedList)
                )
            }
        }
    }

    fun sortUserClipsByName() {
        _uiState.update { st ->
            if (st.userClips.size <= 1) st
            else {
                val sorted = st.userClips.sortedBy { it.name.lowercase(Locale.US) }
                st.copy(
                    userClips = sorted,
                    targetImageFormat = resolveTargetImageFormat(sorted)
                )
            }
        }
        appendLog("Sorted user clips A→Z by filename.")
        showToast("Clips sorted by name")
    }

    fun moveUserClip(fromIndex: Int, toIndex: Int) {
        _uiState.update { st ->
            if (fromIndex !in st.userClips.indices || toIndex !in st.userClips.indices || fromIndex == toIndex) {
                st
            } else {
                val mutable = st.userClips.toMutableList()
                val item = mutable.removeAt(fromIndex)
                mutable.add(toIndex, item)
                st.copy(
                    userClips = mutable,
                    targetImageFormat = resolveTargetImageFormat(mutable)
                )
            }
        }
    }

    fun loadCustomAudio(uri: Uri) {
        viewModelScope.launch {
            try {
                val (file, nameMime) = FrameExtractor.copyUriToCache(app, uri, "audio")
                val pcm = BeatDetector.decodeAudioFromFile(file, maxDurationSec = Float.POSITIVE_INFINITY)
                    ?: throw IllegalStateException("No playable audio track found.")
                val beats = BeatDetector.detectAudioBeats(pcm)
                customAudioFile = file
                customAudioBuffer = pcm
                services.quickJsRunner.setCustomAudioSource(file, pcm)
                services.quickJsRunner.setCustomAudioTelemetry(
                    name = nameMime.first,
                    durationSec = pcm.durationSec,
                    beatsSec = beats
                )
                _uiState.update {
                    it.copy(
                        customAudioName = nameMime.first,
                        customAudioDurationSec = pcm.durationSec,
                        customAudioBeats = beats
                    )
                }
                appendLog("Loaded custom audio track: ${nameMime.first} (${"%.2f".format(pcm.durationSec)}s, ${beats.size} beat peaks detected).")
                showToast("Custom audio loaded!")
            } catch (err: Throwable) {
                appendLog("Custom audio decode error: ${err.message}")
                showToast("Cannot decode audio: ${err.message}")
            }
        }
    }

    fun clearCustomAudio() {
        customAudioFile = null
        customAudioBuffer = null
        services.quickJsRunner.setCustomAudioSource(null, null)
        services.quickJsRunner.setCustomAudioTelemetry("", 0f, emptyList())
        _uiState.update {
            it.copy(customAudioName = "", customAudioDurationSec = 0f, customAudioBeats = emptyList())
        }
        appendLog("Custom audio cleared.")
    }

    fun setIncludeAudioTrack(enabled: Boolean) {
        _uiState.update { it.copy(includeAudioTrack = enabled) }
    }

    fun setAutoVisualQa(enabled: Boolean) {
        _uiState.update { it.copy(autoVisualQa = enabled) }
    }

    fun setExtraNotes(notes: String) {
        _uiState.update { it.copy(extraNotes = notes) }
    }

    fun setExternalScriptInput(script: String) {
        _uiState.update { it.copy(externalScriptInput = script) }
    }

    // ---- Standalone User Video Trimmer (Read-Only Secondary Export) ----

    fun openClipTrimmer(clipIndex: Int) {
        val st = _uiState.value
        val clip = st.userClips.getOrNull(clipIndex) ?: return
        if (clip.isImage) return
        if (!clip.localFile.exists()) {
            showToast("Video file is unavailable.")
            return
        }

        val currentTrim = st.clipTrimmer
        if (currentTrim.isExporting) {
            if (currentTrim.clipId == clip.id) {
                _uiState.update { it.copy(clipTrimmer = it.clipTrimmer.copy(isOpen = true)) }
            } else {
                _uiState.update { it.copy(clipTrimmer = it.clipTrimmer.copy(isOpen = true)) }
                showToast("A trim export is running in background.")
            }
            return
        }

        trimThumbJob?.cancel()
        val oldThumbs = trimThumbnailCache
        trimThumbnailCache = emptyList()
        val safeDur = clip.durationSec.coerceAtLeast(0.1f)
        val initialSeg = TrimSegment(
            id = UUID.randomUUID().toString(),
            startSec = 0f,
            endSec = safeDur,
            isRemoved = false
        )
        val defaultBitrate = estimateDefaultTrimBitrateMbps(clip.width, clip.height)
        _uiState.update {
            it.copy(
                clipTrimmer = ClipTrimmerState(
                    isOpen = true,
                    clipId = clip.id,
                    clipName = clip.name,
                    sourceFile = clip.localFile,
                    sourceUri = Uri.fromFile(clip.localFile),
                    sourceWidth = clip.width,
                    sourceHeight = clip.height,
                    sourceDurationSec = safeDur,
                    sourceHasAudio = clip.hasAudio,
                    sourceFps = 30,
                    segments = listOf(initialSeg),
                    selectedSegmentId = initialSeg.id,
                    undoStack = emptyList(),
                    thumbnails = emptyList(),
                    isLoadingThumbnails = true,
                    exportOptions = TrimExportOptions(
                        resolution = TrimResolutionPreset.SOURCE,
                        fps = 30,
                        bitrateMbps = defaultBitrate,
                        includeAudio = clip.hasAudio
                    )
                )
            )
        }

        if (oldThumbs.isNotEmpty()) {
            viewModelScope.launch {
                delay(150L)
                TimelineThumbnailExtractor.recycleAll(oldThumbs)
            }
        }

        trimThumbJob = viewModelScope.launch {
            val detectedFps = withContext(Dispatchers.IO) { probeSourceVideoFps(clip.localFile) }
            val normalizedFps = normalizeTrimFps(detectedFps)
            _uiState.update { cur ->
                if (cur.clipTrimmer.clipId == clip.id && !cur.clipTrimmer.isExporting) {
                    cur.copy(
                        clipTrimmer = cur.clipTrimmer.copy(
                            sourceFps = detectedFps,
                            exportOptions = cur.clipTrimmer.exportOptions.copy(fps = normalizedFps)
                        )
                    )
                } else cur
            }

            try {
                val extracted = TimelineThumbnailExtractor.extractThumbnails(
                    file = clip.localFile,
                    durationSec = safeDur,
                    maxCount = 48,
                    thumbHeightPx = 96,
                    onBatch = { partialList ->
                        if (_uiState.value.clipTrimmer.clipId == clip.id) {
                            trimThumbnailCache = partialList
                            _uiState.update { cur ->
                                cur.copy(
                                    clipTrimmer = cur.clipTrimmer.copy(
                                        thumbnails = partialList,
                                        isLoadingThumbnails = true
                                    )
                                )
                            }
                        }
                    }
                )
                if (_uiState.value.clipTrimmer.clipId == clip.id) {
                    trimThumbnailCache = extracted
                    _uiState.update { cur ->
                        cur.copy(
                            clipTrimmer = cur.clipTrimmer.copy(
                                thumbnails = extracted,
                                isLoadingThumbnails = false
                            )
                        )
                    }
                } else {
                    TimelineThumbnailExtractor.recycleAll(extracted)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                appendLog("Trimmer thumbnail extraction error: ${err.message}")
                _uiState.update { cur ->
                    if (cur.clipTrimmer.clipId == clip.id) {
                        cur.copy(
                            clipTrimmer = cur.clipTrimmer.copy(isLoadingThumbnails = false)
                        )
                    } else cur
                }
            }
        }
    }

    fun closeClipTrimmer() {
        val currentTrim = _uiState.value.clipTrimmer
        if (currentTrim.isExporting) {
            _uiState.update {
                it.copy(
                    clipTrimmer = it.clipTrimmer.copy(
                        isOpen = false,
                        isExportSheetOpen = false
                    )
                )
            }
            showToast("Trim export continues in background.")
            return
        }
        trimThumbJob?.cancel()
        trimThumbJob = null
        val oldThumbs = trimThumbnailCache
        trimThumbnailCache = emptyList()
        _uiState.update {
            it.copy(clipTrimmer = ClipTrimmerState())
        }
        if (oldThumbs.isNotEmpty()) {
            viewModelScope.launch {
                delay(150L)
                TimelineThumbnailExtractor.recycleAll(oldThumbs)
            }
        }
    }

    fun selectTrimmerSegment(segmentId: String?) {
        _uiState.update { cur ->
            cur.copy(clipTrimmer = cur.clipTrimmer.copy(selectedSegmentId = segmentId))
        }
    }

    fun splitTrimmerAtTime(timeSec: Float) {
        val trim = _uiState.value.clipTrimmer
        if (trim.isExporting || trim.segments.isEmpty()) return
        val minMargin = 0.20f
        val targetIdx = trim.segments.indexOfFirst { seg ->
            timeSec > (seg.startSec + minMargin) && timeSec < (seg.endSec - minMargin)
        }
        if (targetIdx < 0) {
            showToast("Move playhead inside a segment away from cut edges to split.")
            return
        }
        val seg = trim.segments[targetIdx]
        val left = seg.copy(endSec = timeSec)
        val right = TrimSegment(
            id = UUID.randomUUID().toString(),
            startSec = timeSec,
            endSec = seg.endSec,
            isRemoved = seg.isRemoved
        )
        val nextSegments = trim.segments.toMutableList().apply {
            set(targetIdx, left)
            add(targetIdx + 1, right)
        }
        val nextUndo = (trim.undoStack + listOf(trim.segments)).takeLast(40)
        _uiState.update { cur ->
            cur.copy(
                clipTrimmer = cur.clipTrimmer.copy(
                    segments = nextSegments,
                    selectedSegmentId = right.id,
                    undoStack = nextUndo,
                    exportedFile = null,
                    exportedUri = null,
                    errorMessage = null
                )
            )
        }
    }

    fun deleteSelectedTrimmerSegment() {
        val trim = _uiState.value.clipTrimmer
        val selId = trim.selectedSegmentId ?: return
        toggleRemoveTrimmerSegment(selId)
    }

    fun toggleRemoveTrimmerSegment(segmentId: String) {
        val trim = _uiState.value.clipTrimmer
        if (trim.isExporting) return
        val idx = trim.segments.indexOfFirst { it.id == segmentId }
        if (idx < 0) return
        val target = trim.segments[idx]
        if (!target.isRemoved) {
            val remainingKept = trim.segments.count { !it.isRemoved && it.id != segmentId }
            if (remainingKept == 0) {
                showToast("At least 1 segment must stay kept.")
                return
            }
        }
        val nextSegments = trim.segments.toMutableList().apply {
            set(idx, target.copy(isRemoved = !target.isRemoved))
        }
        val nextUndo = (trim.undoStack + listOf(trim.segments)).takeLast(40)
        _uiState.update { cur ->
            cur.copy(
                clipTrimmer = cur.clipTrimmer.copy(
                    segments = nextSegments,
                    undoStack = nextUndo,
                    exportedFile = null,
                    exportedUri = null,
                    errorMessage = null
                )
            )
        }
    }

    fun undoTrimmerAction() {
        val trim = _uiState.value.clipTrimmer
        if (trim.isExporting || trim.undoStack.isEmpty()) return
        val restored = trim.undoStack.last()
        val nextUndo = trim.undoStack.dropLast(1)
        val validSel = trim.selectedSegmentId?.takeIf { id -> restored.any { it.id == id } }
            ?: restored.firstOrNull()?.id
        _uiState.update { cur ->
            cur.copy(
                clipTrimmer = cur.clipTrimmer.copy(
                    segments = restored,
                    selectedSegmentId = validSel,
                    undoStack = nextUndo,
                    exportedFile = null,
                    exportedUri = null,
                    errorMessage = null
                )
            )
        }
    }

    fun resetTrimmerSegments() {
        val trim = _uiState.value.clipTrimmer
        if (trim.isExporting || trim.sourceDurationSec <= 0f) return
        val full = TrimSegment(
            id = UUID.randomUUID().toString(),
            startSec = 0f,
            endSec = trim.sourceDurationSec,
            isRemoved = false
        )
        val nextUndo = (trim.undoStack + listOf(trim.segments)).takeLast(40)
        _uiState.update { cur ->
            cur.copy(
                clipTrimmer = cur.clipTrimmer.copy(
                    segments = listOf(full),
                    selectedSegmentId = full.id,
                    undoStack = nextUndo,
                    exportedFile = null,
                    exportedUri = null,
                    errorMessage = null
                )
            )
        }
        showToast("Trim cuts cleared.")
    }

    fun setTrimmerExportSheetOpen(open: Boolean) {
        _uiState.update { cur ->
            cur.copy(clipTrimmer = cur.clipTrimmer.copy(isExportSheetOpen = open))
        }
    }

    fun updateTrimmerExportOptions(options: TrimExportOptions) {
        _uiState.update { cur ->
            cur.copy(clipTrimmer = cur.clipTrimmer.copy(exportOptions = options))
        }
    }

    fun startStandaloneTrimExport() {
        val trim = _uiState.value.clipTrimmer
        val srcFile = trim.sourceFile
        if (srcFile == null || !srcFile.exists()) {
            showToast("Source video file is unavailable.")
            return
        }
        if (trim.isExporting) {
            showToast("Trim export is already running.")
            return
        }
        val kept = trim.keptSegments
        if (kept.isEmpty()) {
            showToast("Select at least one kept segment to export.")
            return
        }

        val optionsSnapshot = trim.exportOptions
        val srcW = trim.sourceWidth
        val srcH = trim.sourceHeight
        val srcHasAudio = trim.sourceHasAudio
        val clipName = trim.clipName
        val keptDur = trim.keptDurationSec
        val expectedFrames = ceil(keptDur * optionsSnapshot.fps.coerceIn(15, 60)).toInt().coerceAtLeast(1)
        val (targetW, targetH) = clipTrimmerExporter.resolveOutputDimensions(srcW, srcH, optionsSnapshot.resolution)
        val initialFrameTxt = "Frame 0 / $expectedFrames"
        val initialEtaTxt = "Calculating..."
        val lastStatusEmitMs = AtomicLong(0L)
        val lastFrameEmitMs = AtomicLong(0L)
        val lastStatusMsg = AtomicReference("Preparing HD trim export...")

        trimExportJob?.cancel()
        trimExportJob = exportCoordinator.launchTask(
            kind = BackgroundTaskKind.CLIP_TRIM_EXPORT,
            title = "Trimming HD (${targetW}x${targetH})",
            initialStatus = "Preparing HD trim export...",
            initialProgress = 0.02f,
            initialFrameText = initialFrameTxt,
            initialEtaText = initialEtaTxt
        ) {
            _uiState.update { cur ->
                cur.copy(
                    clipTrimmer = cur.clipTrimmer.copy(
                        isExportSheetOpen = false,
                        isExporting = true,
                        exportProgress = 0.02f,
                        exportStatusText = "Preparing HD trim export...",
                        exportFrameText = initialFrameTxt,
                        exportEtaText = initialEtaTxt,
                        exportedFile = null,
                        exportedUri = null,
                        errorMessage = null
                    ),
                    isIgnoringBatteryOptimizations = BackgroundOptimizationHelper.isIgnoringBatteryOptimizations(app)
                )
            }
            try {
                appendLog(
                    "Starting standalone background trim export for $clipName " +
                        "(${targetW}x${targetH} @ ${optionsSnapshot.fps}fps, ${optionsSnapshot.bitrateMbps}Mbps, ${kept.size} kept segment(s), ${"%.2f".format(keptDur)}s). Source clip untouched."
                )
                val res = clipTrimmerExporter.exportTrimmedVideo(
                    sourceFile = srcFile,
                    sourceWidth = srcW,
                    sourceHeight = srcH,
                    sourceHasAudio = srcHasAudio,
                    keptSegments = kept,
                    options = optionsSnapshot,
                    onProgress = { prog, msg ->
                        val now = SystemClock.elapsedRealtime()
                        val msgChanged = msg != lastStatusMsg.get()
                        if (msgChanged || prog >= 0.99f || (now - lastStatusEmitMs.get()) >= 250L) {
                            lastStatusMsg.set(msg)
                            lastStatusEmitMs.set(now)
                            _uiState.update { cur ->
                                cur.copy(
                                    clipTrimmer = cur.clipTrimmer.copy(
                                        exportProgress = prog,
                                        exportStatusText = msg
                                    )
                                )
                            }
                            exportCoordinator.reportProgress(progress = prog, statusText = msg)
                        }
                    },
                    onFrameProgress = { done, total, etaSec ->
                        val now = SystemClock.elapsedRealtime()
                        if (done <= 1 || done >= total || (now - lastFrameEmitMs.get()) >= 250L) {
                            lastFrameEmitMs.set(now)
                            val frameTxt = "Frame $done / $total"
                            val etaTxt = formatEtaText(etaSec)
                            _uiState.update { cur ->
                                cur.copy(
                                    clipTrimmer = cur.clipTrimmer.copy(
                                        exportFrameText = frameTxt,
                                        exportEtaText = etaTxt
                                    )
                                )
                            }
                            exportCoordinator.reportProgress(
                                progress = _uiState.value.clipTrimmer.exportProgress,
                                frameText = frameTxt,
                                etaText = etaTxt
                            )
                        }
                    }
                )
                _uiState.update { cur ->
                    cur.copy(
                        clipTrimmer = cur.clipTrimmer.copy(
                            isExporting = false,
                            exportProgress = 1f,
                            exportStatusText = "Trimmed HD video exported!",
                            exportFrameText = "Complete",
                            exportEtaText = "0s left",
                            exportedFile = res.file,
                            exportedUri = res.shareUri,
                            exportedWidth = res.width,
                            exportedHeight = res.height,
                            exportedDurationSec = res.durationSec,
                            exportedSizeBytes = res.sizeBytes,
                            errorMessage = null
                        )
                    )
                }
                exportCoordinator.completeTask("Trimmed HD MP4 exported!")
                appendLog(
                    "Standalone trim export finished: ${res.width}x${res.height}, " +
                        "${"%.2f".format(res.durationSec)}s, ${"%.2f".format(res.sizeBytes / (1024.0 * 1024.0))} MB"
                )
                showToast("Trimmed HD video ready! Save or share inside trimmer.")
            } catch (ce: CancellationException) {
                _uiState.update { cur ->
                    cur.copy(
                        clipTrimmer = cur.clipTrimmer.copy(
                            isExporting = false,
                            exportProgress = 0f,
                            exportStatusText = "Trim export cancelled.",
                            exportFrameText = "",
                            exportEtaText = ""
                        )
                    )
                }
                appendLog("Standalone trim export cancelled by user.")
                throw ce
            } catch (err: Throwable) {
                val msg = err.message ?: "Trim export failed"
                _uiState.update { cur ->
                    cur.copy(
                        clipTrimmer = cur.clipTrimmer.copy(
                            isExporting = false,
                            exportStatusText = "Trim export error: $msg",
                            exportFrameText = "",
                            exportEtaText = "",
                            errorMessage = msg
                        )
                    )
                }
                exportCoordinator.failTask("Trim export failed: $msg")
                appendLog("Standalone trim export error: $msg")
                showToast("Trim export failed: $msg")
            }
        }
    }

    fun cancelStandaloneTrimExport() {
        exportCoordinator.cancelKind(BackgroundTaskKind.CLIP_TRIM_EXPORT)
        trimExportJob?.cancel()
        trimExportJob = null
    }

    fun saveTrimmedClipToGallery() {
        val trim = _uiState.value.clipTrimmer
        val file = trim.exportedFile
        if (file == null || !file.exists()) {
            showToast("Export the trimmed video first before saving.")
            return
        }
        if (trim.isSavingToGallery) return
        viewModelScope.launch {
            _uiState.update { cur ->
                cur.copy(clipTrimmer = cur.clipTrimmer.copy(isSavingToGallery = true))
            }
            try {
                val savedUri = clipTrimmerExporter.saveToMoviesGallery(
                    file,
                    "editoraPRO_Trim_${System.currentTimeMillis()}.mp4"
                )
                if (savedUri != null) {
                    showToast("Trimmed video saved to Movies/editoraPRO!")
                    appendLog("Trimmed video saved to MediaStore: $savedUri")
                } else {
                    showToast("Could not save trimmed video to Gallery.")
                }
            } finally {
                _uiState.update { cur ->
                    cur.copy(clipTrimmer = cur.clipTrimmer.copy(isSavingToGallery = false))
                }
            }
        }
    }

    fun onNotificationReturnedForTrimExport() {
        _uiState.update { st ->
            st.copy(
                activeTab = MainTab.STUDIO,
                wizardStep = 2,
                step2SubStep = 1,
                clipTrimmer = if (st.clipTrimmer.sourceFile != null) {
                    st.clipTrimmer.copy(isOpen = true)
                } else {
                    st.clipTrimmer
                }
            )
        }
    }

    private fun probeSourceVideoFps(file: File): Int {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        val fps = runCatching { fmt.getInteger(MediaFormat.KEY_FRAME_RATE) }
                            .getOrElse { fmt.getFloat(MediaFormat.KEY_FRAME_RATE).roundToInt() }
                        if (fps in 10..120) return fps
                    }
                    break
                }
            }
            30
        } catch (_: Throwable) {
            30
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun normalizeTrimFps(rawFps: Int): Int {
        val supported = listOf(24, 25, 30, 50, 60)
        return supported.minByOrNull { abs(it - rawFps) } ?: 30
    }

    private fun estimateDefaultTrimBitrateMbps(w: Int, h: Int): Int {
        val shortEdge = min(w.coerceAtLeast(1), h.coerceAtLeast(1))
        return when {
            shortEdge >= 2160 -> 35
            shortEdge >= 1440 -> 20
            shortEdge >= 1080 -> 12
            shortEdge >= 720 -> 8
            else -> 5
        }
    }

    // ---- QR Script + Instruction Sharing Actions ----

    fun toggleQrGenerationEnabled() {
        val next = !_uiState.value.isQrGenerationEnabled
        prefs.setQrGenerationEnabled(next)
        _uiState.update { it.copy(isQrGenerationEnabled = next) }
        appendLog("QR code auto-generation ${if (next) "enabled" else "disabled"}.")
        showToast(if (next) "QR generation enabled" else "QR generation disabled")
    }

    fun setQrGalleryOpen(open: Boolean) {
        _uiState.update {
            it.copy(
                isQrGalleryOpen = open,
                selectedQrEntry = if (!open) null else it.selectedQrEntry
            )
        }
    }

    fun selectQrEntry(entry: SavedQrScriptEntry?) {
        _uiState.update { it.copy(selectedQrEntry = entry) }
    }

    fun deleteQrEntry(id: String) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) { qrRepo.deleteById(id) }
            _uiState.update { st ->
                st.copy(
                    savedQrEntries = updated,
                    selectedQrEntry = if (st.selectedQrEntry?.id == id) null else st.selectedQrEntry
                )
            }
            showToast("QR script deleted")
        }
    }

    fun downloadQrEntryToGallery(entry: SavedQrScriptEntry, partIndex: Int? = null) {
        viewModelScope.launch {
            try {
                val parts = QrScriptCodec.splitStoredPayloads(entry.qrPayload)
                if (parts.isEmpty()) {
                    showToast("QR payload is empty.")
                    return@launch
                }
                val ts = System.currentTimeMillis()
                val indices = if (partIndex != null && partIndex in parts.indices) {
                    listOf(partIndex)
                } else {
                    parts.indices.toList()
                }
                var savedCount = 0
                for (idx in indices) {
                    val badge = if (parts.size > 1) "Part ${idx + 1} / ${parts.size}" else null
                    var bmp: Bitmap? = null
                    try {
                        bmp = withContext(Dispatchers.Default) {
                            QrBitmapCodec.generateQrCardBitmap(
                                payload = parts[idx],
                                title = entry.title,
                                subtitle = entry.sourceLabel,
                                partBadge = badge
                            )
                        }
                        val fileName = if (parts.size > 1) {
                            "editoraPRO_QR_${ts}_p${idx + 1}of${parts.size}.png"
                        } else {
                            "editoraPRO_QR_${ts}.png"
                        }
                        val uri = services.imageExporter.saveBitmapToPicturesGallery(
                            bitmap = bmp,
                            format = ImageExportFormat.PNG,
                            displayName = fileName
                        )
                        if (uri != null) {
                            savedCount++
                            appendLog("QR image saved to gallery: $uri")
                        }
                    } finally {
                        bmp?.let { if (!it.isRecycled) it.recycle() }
                    }
                }
                if (savedCount > 0) {
                    showToast(
                        if (savedCount > 1) "Saved $savedCount QR cards to Pictures/editoraPRO!"
                        else "QR saved to Pictures/editoraPRO!"
                    )
                } else {
                    showToast("Failed to save QR image.")
                }
            } catch (err: Throwable) {
                appendLog("QR download error: ${err.message}")
                showToast("QR download error: ${err.message}")
            }
        }
    }

    fun writeQrShareFileAndGetUri(entry: SavedQrScriptEntry, partIndex: Int = 0): Uri? {
        val parts = QrScriptCodec.splitStoredPayloads(entry.qrPayload)
        if (parts.isEmpty()) return null
        val safeIdx = partIndex.coerceIn(0, parts.lastIndex)
        val badge = if (parts.size > 1) "Part ${safeIdx + 1} / ${parts.size}" else null
        var bmp: Bitmap? = null
        return try {
            bmp = QrBitmapCodec.generateQrCardBitmap(
                payload = parts[safeIdx],
                title = entry.title,
                subtitle = entry.sourceLabel,
                partBadge = badge
            )
            val dir = File(app.cacheDir, "images").apply { mkdirs() }
            val outFile = File(
                dir,
                if (parts.size > 1) "share_qr_${entry.id.take(8)}_p${safeIdx + 1}.png"
                else "share_qr_${entry.id.take(8)}.png"
            )
            outFile.outputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
            }
            FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", outFile)
        } catch (err: Throwable) {
            appendLog("QR share prepare error: ${err.message}")
            null
        } finally {
            bmp?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    fun writeQrShareFilesAndGetUris(entry: SavedQrScriptEntry): ArrayList<Uri> {
        val parts = QrScriptCodec.splitStoredPayloads(entry.qrPayload)
        val out = ArrayList<Uri>(parts.size)
        for (i in parts.indices) {
            writeQrShareFileAndGetUri(entry, i)?.let { out.add(it) }
        }
        return out
    }

    fun setQrScannerOpen(open: Boolean) {
        _uiState.update {
            if (!open) {
                it.copy(
                    isQrScannerOpen = false,
                    qrScanPendingGroupId = null,
                    qrScanCollectedParts = emptyMap(),
                    qrScanExpectedTotal = 0
                )
            } else {
                it.copy(isQrScannerOpen = true)
            }
        }
    }

    fun clearPendingQrScanParts() {
        _uiState.update {
            it.copy(
                qrScanPendingGroupId = null,
                qrScanCollectedParts = emptyMap(),
                qrScanExpectedTotal = 0
            )
        }
    }

    fun dismissQrInstructionPopup() {
        _uiState.update { it.copy(pendingQrInstruction = null) }
    }

    fun onQrRawPayloadScanned(rawPayload: String) {
        val header = QrScriptCodec.parsePartHeader(rawPayload)
        if (header != null) {
            val st = _uiState.value
            val baseMap = if (st.qrScanPendingGroupId == header.groupId && st.qrScanExpectedTotal == header.total) {
                st.qrScanCollectedParts
            } else {
                emptyMap()
            }
            val updatedMap = baseMap.toMutableMap().apply {
                put(header.index, rawPayload)
            }
            if (updatedMap.size < header.total) {
                _uiState.update {
                    it.copy(
                        qrScanPendingGroupId = header.groupId,
                        qrScanCollectedParts = updatedMap,
                        qrScanExpectedTotal = header.total
                    )
                }
                showToast("Scanned QR Part ${header.index}/${header.total} (${updatedMap.size}/${header.total} collected). Scan remaining part(s).")
                appendLog("Multi-QR scan progress: group=${header.groupId}, part ${header.index}/${header.total} (${updatedMap.size}/${header.total}).")
                return
            }

            val orderedParts = (1..header.total).mapNotNull { updatedMap[it] }
            val decodedMulti = QrScriptCodec.decodePackageParts(orderedParts)
            if (decodedMulti == null) {
                clearPendingQrScanParts()
                showToast("Could not reassemble multi-part QR script.")
                appendLog("Multi-QR reassembly failed for group=${header.groupId}.")
                return
            }
            _uiState.update {
                it.copy(
                    externalScriptInput = decodedMulti.scriptText,
                    isQrScannerOpen = false,
                    qrScanPendingGroupId = null,
                    qrScanCollectedParts = emptyMap(),
                    qrScanExpectedTotal = 0,
                    pendingQrInstruction = QrInstructionInfo(
                        title = decodedMulti.title,
                        instruction = decodedMulti.instruction,
                        sourceLabel = decodedMulti.sourceLabel
                    )
                )
            }
            appendLog("Loaded script & instructions from ${header.total}-part QR (${decodedMulti.title}).")
            showToast("All ${header.total} QR parts loaded! Read instructions & tap Run.")
            return
        }

        val decoded = QrScriptCodec.decodePackage(rawPayload)
        if (decoded == null) {
            showToast("Unsupported or unreadable QR code.")
            return
        }
        _uiState.update {
            it.copy(
                externalScriptInput = decoded.scriptText,
                isQrScannerOpen = false,
                qrScanPendingGroupId = null,
                qrScanCollectedParts = emptyMap(),
                qrScanExpectedTotal = 0,
                pendingQrInstruction = QrInstructionInfo(
                    title = decoded.title,
                    instruction = decoded.instruction,
                    sourceLabel = decoded.sourceLabel
                )
            )
        }
        appendLog("Loaded script & instructions from QR (${decoded.title}).")
        showToast("QR loaded! Read instructions & tap Run.")
    }

    fun onQrRawPayloadsScanned(rawPayloads: List<String>) {
        val uniquePayloads = rawPayloads.filter { it.isNotBlank() }.distinct()
        if (uniquePayloads.isEmpty()) return
        if (uniquePayloads.size == 1) {
            onQrRawPayloadScanned(uniquePayloads.first())
            return
        }
        handleBatchQrPayloads(
            rawPayloads = uniquePayloads,
            sourceLabel = "camera frame",
            fromCamera = true
        )
    }

    private fun handleBatchQrPayloads(
        rawPayloads: List<String>,
        sourceLabel: String,
        fromCamera: Boolean
    ): Boolean {
        val uniquePayloads = rawPayloads.filter { it.isNotBlank() }.distinct()
        if (uniquePayloads.isEmpty()) return false
        if (uniquePayloads.size == 1) {
            onQrRawPayloadScanned(uniquePayloads.first())
            return _uiState.value.pendingQrInstruction != null
        }

        val st = _uiState.value
        val pendingKey = if (st.qrScanPendingGroupId != null && st.qrScanExpectedTotal > 0) {
            "${st.qrScanPendingGroupId}:${st.qrScanExpectedTotal}"
        } else {
            null
        }

        val multiParts = uniquePayloads.mapNotNull { raw ->
            QrScriptCodec.parsePartHeader(raw)?.let { it to raw }
        }
        var failedGroupPayloads: Set<String> = emptySet()

        if (multiParts.isNotEmpty()) {
            val grouped = multiParts
                .groupBy { "${it.first.groupId}:${it.first.total}" }
                .mapValues { (groupKey, entries) ->
                    val expectedTotal = entries.first().first.total
                    val merged = mutableMapOf<Int, String>()
                    if (groupKey == pendingKey) {
                        merged.putAll(st.qrScanCollectedParts)
                    }
                    entries.forEach { (header, raw) ->
                        merged[header.index] = raw
                    }
                    Triple(entries.first().first.groupId, expectedTotal, merged)
                }

            val completeGroup = grouped.values.firstOrNull { (_, expectedTotal, merged) ->
                merged.size >= expectedTotal
            }
            if (completeGroup != null) {
                val (groupId, expectedTotal, byIndex) = completeGroup
                val orderedParts = (1..expectedTotal).mapNotNull { byIndex[it] }
                val decodedMulti = QrScriptCodec.decodePackageParts(orderedParts)
                if (decodedMulti != null) {
                    _uiState.update {
                        it.copy(
                            externalScriptInput = decodedMulti.scriptText,
                            isQrScannerOpen = false,
                            qrScanPendingGroupId = null,
                            qrScanCollectedParts = emptyMap(),
                            qrScanExpectedTotal = 0,
                            pendingQrInstruction = QrInstructionInfo(
                                title = decodedMulti.title,
                                instruction = decodedMulti.instruction,
                                sourceLabel = decodedMulti.sourceLabel
                            )
                        )
                    }
                    appendLog("Loaded script & instructions from $expectedTotal-part QR $sourceLabel (${decodedMulti.title}).")
                    showToast("All $expectedTotal QR parts loaded! Read instructions & tap Run.")
                    return true
                } else {
                    failedGroupPayloads = byIndex.values.toSet()
                    clearPendingQrScanParts()
                    showToast("Could not reassemble multi-part QR script.")
                    appendLog("Multi-QR reassembly failed for group=$groupId ($sourceLabel).")
                }
            } else {
                val bestEntry = grouped[pendingKey]
                    ?: grouped.values.maxByOrNull { it.third.size }
                if (bestEntry != null) {
                    val (groupId, expectedTotal, merged) = bestEntry
                    val isSamePendingGroup = (st.qrScanPendingGroupId == groupId && st.qrScanExpectedTotal == expectedTotal)
                    val previousCount = if (isSamePendingGroup) st.qrScanCollectedParts.size else 0
                    val addedNewPart = !isSamePendingGroup || merged.size > previousCount
                    if (addedNewPart) {
                        _uiState.update {
                            it.copy(
                                qrScanPendingGroupId = groupId,
                                qrScanCollectedParts = merged.toMap(),
                                qrScanExpectedTotal = expectedTotal
                            )
                        }
                        val foundLabels = merged.keys.sorted().joinToString(",")
                        showToast("Scanned QR Part(s) $foundLabels/$expectedTotal (${merged.size}/$expectedTotal collected). Scan remaining part(s).")
                        appendLog("Multi-QR progress ($sourceLabel): group=$groupId, parts=[$foundLabels]/$expectedTotal (${merged.size}/$expectedTotal).")
                    }
                    return false
                }
            }
        }

        val remainingPayloads = if (failedGroupPayloads.isEmpty()) {
            uniquePayloads
        } else {
            uniquePayloads.filter { it !in failedGroupPayloads }
        }
        if (remainingPayloads.isEmpty()) return false

        var anyLoaded = false
        for (rawText in remainingPayloads) {
            onQrRawPayloadScanned(rawText)
            if (_uiState.value.pendingQrInstruction != null) {
                anyLoaded = true
                break
            }
            if (fromCamera && _uiState.value.qrScanExpectedTotal > 0) {
                break
            }
        }
        return anyLoaded
    }

    fun importQrCodeFromImage(uri: Uri) {
        viewModelScope.launch {
            try {
                val decodedPayloads = withContext(Dispatchers.IO) {
                    QrBitmapCodec.decodeQrsFromUri(app, uri)
                }
                if (decodedPayloads.isEmpty()) {
                    showToast("No readable QR code found in the selected image.")
                    return@launch
                }
                if (decodedPayloads.size == 1) {
                    onQrRawPayloadScanned(decodedPayloads.first())
                } else {
                    appendLog("Decoded ${decodedPayloads.size} QR code(s) from selected image.")
                    handleBatchQrPayloads(
                        rawPayloads = decodedPayloads,
                        sourceLabel = "image",
                        fromCamera = false
                    )
                }
            } catch (err: Throwable) {
                appendLog("QR image import error: ${err.message}")
                showToast("QR image error: ${err.message}")
            }
        }
    }

    fun importQrCodesFromImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (uris.size == 1) {
            importQrCodeFromImage(uris.first())
            return
        }
        viewModelScope.launch {
            try {
                val decodedPayloads = mutableListOf<String>()
                var failedCount = 0
                withContext(Dispatchers.IO) {
                    for (uri in uris) {
                        val found = runCatching { QrBitmapCodec.decodeQrsFromUri(app, uri) }.getOrDefault(emptyList())
                        if (found.isEmpty()) {
                            failedCount++
                        } else {
                            decodedPayloads.addAll(found)
                        }
                    }
                }
                val uniquePayloads = decodedPayloads.filter { it.isNotBlank() }.distinct()
                if (uniquePayloads.isEmpty()) {
                    showToast("No readable QR code found in the selected images.")
                    return@launch
                }

                val readableImages = uris.size - failedCount
                appendLog("Decoded ${uniquePayloads.size} unique QR code(s) from $readableImages/${uris.size} selected image(s).")

                val loaded = handleBatchQrPayloads(
                    rawPayloads = uniquePayloads,
                    sourceLabel = "batch",
                    fromCamera = false
                )
                if (loaded) return@launch

                if (failedCount > 0) {
                    showToast("Read ${uniquePayloads.size} QR code(s) from $readableImages/${uris.size} image(s); $failedCount image(s) unreadable.")
                }
            } catch (err: Throwable) {
                appendLog("Multi-QR image import error: ${err.message}")
                showToast("QR image error: ${err.message}")
            }
        }
    }

    private fun saveQrPackageIfEnabled(
        rawInstruction: String,
        canonicalJson: String,
        codeText: String,
        sourceLabel: String
    ) {
        val cur = _uiState.value
        if (!cur.isQrGenerationEnabled) return
        viewModelScope.launch {
            try {
                val canonicalScript = buildString {
                    append("===JSON_RESULT===\n")
                    append(canonicalJson.trim())
                    append("\n===CODE_RESULT===\n")
                    append(codeText.trim())
                }
                val finalInstruction = rawInstruction.trim().ifBlank {
                    QrScriptCodec.buildDefaultInstruction(
                        prompt = cur.extraNotes.trim(),
                        clips = cur.userClips,
                        hasRefVideo = cur.refSourceType != ReferenceSourceType.NONE,
                        hasCustomAudio = cur.customAudioName.isNotBlank(),
                        outputMode = cur.outputMode
                    )
                }
                val title = cur.extraNotes.trim()
                    .lineSequence()
                    .firstOrNull { it.isNotBlank() }
                    ?.take(42)
                    ?: "${cur.outputMode.label} Edit (${cur.userClips.size} clip(s))"

                val encodeResult = withContext(Dispatchers.Default) {
                    QrScriptCodec.encodePackageResult(
                        title = title,
                        instruction = finalInstruction,
                        scriptText = canonicalScript,
                        sourceLabel = sourceLabel
                    )
                }
                when (encodeResult) {
                    is QrEncodeResult.Failure -> {
                        _uiState.update { it.copy(lastQrStatusMessage = encodeResult.reason) }
                        appendLog("QR warning: ${encodeResult.reason}")
                        showToast("QR not generated: ${encodeResult.reason}")
                    }
                    is QrEncodeResult.Success -> {
                        val storedPayload = encodeResult.parts.joinToString(QrScriptCodec.PART_SEPARATOR)
                        val entry = SavedQrScriptEntry(
                            id = UUID.randomUUID().toString(),
                            title = title,
                            instruction = finalInstruction,
                            scriptText = canonicalScript,
                            qrPayload = storedPayload,
                            sourceLabel = sourceLabel,
                            createdAtMs = System.currentTimeMillis(),
                            payloadHash = QrScriptCodec.sha256Short(canonicalScript)
                        )
                        val updated = withContext(Dispatchers.IO) { qrRepo.saveOrGetExisting(entry) }
                        _uiState.update {
                            it.copy(
                                savedQrEntries = updated,
                                lastQrStatusMessage = null
                            )
                        }
                        if (encodeResult.parts.size > 1) {
                            appendLog("Saved ${encodeResult.parts.size}-part QR script card: \"$title\" (${encodeResult.totalChars} chars compressed).")
                            showToast("Saved ${encodeResult.parts.size}-part QR script card!")
                        } else {
                            appendLog("Saved QR script card: \"$title\" (${encodeResult.totalChars} chars compressed).")
                        }
                    }
                }
            } catch (err: Throwable) {
                val reason = err.message ?: "QR packaging error"
                _uiState.update { it.copy(lastQrStatusMessage = reason) }
                appendLog("QR packaging skipped: $reason")
                showToast("QR error: $reason")
            }
        }
    }

    fun buildExternalAiStudioPrompt(): String {
        val cur = _uiState.value
        val imgFormat = resolveTargetImageFormat(cur.userClips)
        val refTrack = if (cur.includeTrackingInPrompts) cur.refTrackingReport else null
        val clipTrackings = if (cur.includeTrackingInPrompts) {
            cur.userClips.mapIndexedNotNull { idx, clip ->
                cur.userClipTrackingReports[clip.id]?.copy(clipIndex = idx)
            }
        } else {
            emptyList()
        }
        val ttsCfg = buildTtsRuntimeConfig()
        val pack = ExternalStudioScriptHelper.buildAiStudioWebPack(
            userPrompt = cur.extraNotes.trim(),
            clips = cur.userClips,
            refLoadedInApp = cur.refFile != null,
            refHasAudio = refAudioBuffer != null,
            refName = cur.refName,
            refDurationSec = cur.refDurationSec,
            refWidth = cur.refWidth,
            refHeight = cur.refHeight,
            refBeats = cur.refBeats,
            refSceneCuts = cur.refSceneCuts,
            customAudioName = cur.customAudioName,
            customAudioDurationSec = cur.customAudioDurationSec,
            customAudioBeats = cur.customAudioBeats,
            refTracking = refTrack,
            userClipTracking = clipTrackings,
            outputMode = cur.outputMode,
            imageFormat = imgFormat,
            includeQrInstructions = cur.isQrGenerationEnabled,
            ttsConfig = ttsCfg
        )
        appendLog("Built AI Studio Web Prompt Pack (mode=${cur.outputMode.label}, ${cur.userClips.size} aligned clip(s), refAudio=${refAudioBuffer != null}, customAudio=${customAudioBuffer != null}, refTracked=${refTrack != null}, clipTracked=${clipTrackings.size}, qrInstr=${cur.isQrGenerationEnabled}, ttsVoice=${ttsCfg.defaultVoiceId}).")
        return pack
    }

    fun runImportedScript(rawScript: String) {
        val trimmed = rawScript.trim()
        if (trimmed.isEmpty()) {
            showToast("Paste or upload an edit script first.")
            return
        }

        stopPlayback()
        cancelPreviewProxyBuild()
        cancelExport()
        activeStageJob?.cancel()
        val tracker = TelemetryStreamTracker(
            onMonitorUpdate = { m -> _uiState.update { it.copy(stage2Monitor = m) } },
            onLiveStreamUpdate = { txt, status -> _uiState.update { it.copy(liveStreamText = txt, streamMonitorStatus = status) } },
            onLog = { appendLog(it) }
        )

        activeStageJob = viewModelScope.launch {
            tracker.start(this, "Compiling imported script offline (No API)...")
            syncCrashCheckpoint("Stage 2: Offline Script Import", inProgress = true, forceFlush = true)
            try {
                if (_uiState.value.refSourceType == ReferenceSourceType.FILE && refAudioBuffer == null) {
                    refLoadJob?.join()
                }
                val cur = _uiState.value
                val isImageMode = cur.outputMode == OutputMode.IMAGE
                val imgFormat = resolveTargetImageFormat(cur.userClips)
                val parsed = ExternalStudioScriptHelper.parseExternalScript(trimmed, geminiClient)
                val planJson = parsed.plan
                val firstClip = cur.userClips.firstOrNull()

                val fallbackW = cur.refAnalysis?.meta?.aspectWidth?.takeIf { it > 0 }
                    ?: cur.refWidth.takeIf { it > 0 }
                    ?: firstClip?.width?.takeIf { it > 0 }
                    ?: 9
                val fallbackH = cur.refAnalysis?.meta?.aspectHeight?.takeIf { it > 0 }
                    ?: cur.refHeight.takeIf { it > 0 }
                    ?: firstClip?.height?.takeIf { it > 0 }
                    ?: 16
                val aw = if (planJson.aspectWidth > 0) planJson.aspectWidth else fallbackW
                val ah = if (planJson.aspectHeight > 0) planJson.aspectHeight else fallbackH
                val (canvasW, canvasH) = computeCanvasSize(aw, ah, cur.maxCanvasEdge)

                var durationSec = if (isImageMode) {
                    1f
                } else {
                    max(
                        1f,
                        when {
                            planJson.totalDurationSec > 0.2 -> planJson.totalDurationSec.toFloat()
                            cur.refDurationSec > 0.2f -> cur.refDurationSec
                            cur.customAudioDurationSec > 0.2f -> cur.customAudioDurationSec
                            firstClip != null && !firstClip.isImage && firstClip.durationSec > 0.2f -> firstClip.durationSec
                            else -> 10f
                        }
                    )
                }

                val encodedPlanJson = prettyJson.encodeToString(planJson)
                val compactPlanJson = compactJson.encodeToString(planJson)
                _uiState.update {
                    it.copy(
                        canvasWidth = canvasW,
                        canvasHeight = canvasH,
                        totalDurationSec = durationSec,
                        targetImageFormat = imgFormat,
                        editPlan = planJson.editPlan,
                        blueprintJsonText = encodedPlanJson,
                        pipelineCodeText = parsed.code,
                        liveStreamText = trimmed
                    )
                }
                syncCrashCheckpoint("Stage 2: Offline Validate (${canvasW}x${canvasH})", inProgress = true, forceFlush = true)
                tracker.setStatus("Initializing QuickJS & validating ${if (isImageMode) "image" else "frames"}...", 0.5f)

                syncTtsRuntimeConfig()
                services.quickJsRunner.setReferenceAudioSource(cur.refFile, refAudioBuffer)
                services.quickJsRunner.setReferenceTelemetry(
                    durationSec = cur.refDurationSec,
                    width = cur.refWidth,
                    height = cur.refHeight,
                    beatsSec = cur.refBeats,
                    sceneCutsSec = cur.refSceneCuts
                )
                services.quickJsRunner.setCustomAudioSource(customAudioFile, customAudioBuffer)
                services.quickJsRunner.setCustomAudioTelemetry(
                    name = cur.customAudioName,
                    durationSec = cur.customAudioDurationSec,
                    beatsSec = cur.customAudioBeats
                )
                services.quickJsRunner.setActiveMaskPins(emptyList())
                services.quickJsRunner.compileAndInitPipeline(
                    pipelineCode = parsed.code,
                    toolsCode = cur.toolsCode,
                    clips = cur.userClips,
                    editPlan = planJson.editPlan
                )

                if (!isImageMode) {
                    services.quickJsRunner.dynamicDurationOverrideSec
                        ?.takeIf { it.isFinite() && it > 0.2f }
                        ?.let { dynDur ->
                            if (abs(dynDur - durationSec) > 0.02f) {
                                durationSec = dynDur
                                _uiState.update { it.copy(totalDurationSec = dynDur) }
                                appendLog("Dynamic runtime duration applied by script: ${"%.2f".format(dynDur)}s")
                            }
                        }
                }

                val probeTimes = if (isImageMode) {
                    listOf(0f)
                } else {
                    services.quickJsRunner.buildValidationProbeTimes(durationSec, planJson.editPlan)
                }
                var visibleFrames = 0
                var flatDetail = ""
                for ((idx, tt) in probeTimes.withIndex()) {
                    ensureActive()
                    val bmp = services.quickJsRunner.renderFrame(canvasW, canvasH, tt, durationSec)
                    val stats: FramePixelStats = FrameExtractor.measureFrameStats(bmp, alphaAware = isImageMode)
                    val hasPixels = stats.nonBlackPct >= 1 && stats.flatPct < 96
                    if (hasPixels) visibleFrames++
                    else if (stats.flatPct >= 96) {
                        flatDetail = "flat single-color screen (${stats.flatPct}% uniform RGB ~ [${stats.avgR},${stats.avgG},${stats.avgB}]) at t=${"%.2f".format(tt)}s"
                    }
                    tracker.setStatus("Validated ${idx + 1}/${probeTimes.size} frames...", 0.55f + 0.35f * ((idx + 1f) / probeTimes.size))
                    appendLog("Offline validation t=${"%.2f".format(tt)}s (visibleContent=$hasPixels, nonBlack=${stats.nonBlackPct}%, flat=${stats.flatPct}%)")
                }

                val minVisibleFrames = if (isImageMode) 1 else max(2, ceil(probeTimes.size * 0.5).toInt())
                if (visibleFrames < minVisibleFrames) {
                    throw IllegalStateException(
                        if (flatDetail.isNotEmpty()) {
                            "Offline validation: rendered output was a $flatDetail across test timestamps."
                        } else {
                            "Offline validation: rendered output was black/blank across test timestamps."
                        }
                    )
                }

                invalidateRenderedVideoCaches()
                bakedPinIds = emptyList()
                val previewStart = if (isImageMode) 0f else min(durationSec * 0.5f, 2.0f)
                _uiState.update {
                    it.copy(
                        isRenderReady = true,
                        totalDurationSec = durationSec,
                        currentTimeSec = previewStart,
                        targetImageFormat = imgFormat,
                        step2Done = true,
                        isMaskEditActive = false,
                        maskCorrectionPins = emptyList(),
                        hasUnbakedMaskEdits = false
                    )
                }
                saveQrPackageIfEnabled(
                    rawInstruction = parsed.instruction,
                    canonicalJson = compactPlanJson,
                    codeText = parsed.code,
                    sourceLabel = "Offline Script (No API)"
                )
                drawFrameAtTime(previewStart)
                if (isImageMode) {
                    tracker.finish("Offline image edit ready! Tap Next: Render → to preview & export ${imgFormat.label}.", true)
                    appendLog("Offline image edit ready (${canvasW}x${canvasH}, format=${imgFormat.label}).")
                    showToast("Offline image ready (No API)!")
                } else {
                    val (_, activeSourceLabel) = resolveActiveAudioSelection()
                    tracker.finish("Offline script ready! Tap Next: Render → to preview & export.", true)
                    appendLog("Offline script ready (${canvasW}x${canvasH}, ${"%.2f".format(durationSec)}s, refAudio=${refAudioBuffer != null}, customAudio=${customAudioBuffer != null}, scriptAudio=${services.quickJsRunner.aiGeneratedAudioBuffer != null}, activeAudio=$activeSourceLabel).")
                    showToast("Offline script ready (No API)!")
                }
            } catch (e: CancellationException) {
                tracker.finish("Cancelled by user.", success = false)
                appendLog("Offline script execution cancelled.")
            } catch (err: Throwable) {
                val msg = err.message ?: "Offline script error"
                tracker.finish(msg, success = false)
                appendLog("Offline script error: $msg")
                showToast("Script error: $msg")
            } finally {
                syncCrashCheckpoint("Idle", inProgress = false, forceFlush = true)
            }
        }
    }

    fun buildEdit() {
        val st = _uiState.value
        val extraNotes = st.extraNotes.trim()
        if (st.userClips.isEmpty() && extraNotes.isEmpty()) return
        if (st.apiKeys.isEmpty() || st.selectedModel.isBlank()) {
            showToast("Add API key and fetch live model in Settings.")
            return
        }

        if (st.refAnalysis == null) {
            prefs.saveLastEditUsageRecords(emptyList())
            _uiState.update { it.copy(usageRecords = emptyList()) }
        }

        stopPlayback()
        cancelPreviewProxyBuild()
        cancelExport()
        activeStageJob?.cancel()
        val tracker = TelemetryStreamTracker(
            onMonitorUpdate = { m -> _uiState.update { it.copy(stage2Monitor = m) } },
            onLiveStreamUpdate = { txt, status -> _uiState.update { it.copy(liveStreamText = txt, streamMonitorStatus = status) } },
            onLog = { appendLog(it) }
        )

        activeStageJob = viewModelScope.launch {
            val startModeLabel = if (st.outputMode == OutputMode.IMAGE) "AI image edit" else "AI director edit"
            tracker.start(this, "Preparing $startModeLabel...")
            syncCrashCheckpoint("Stage 2: Edit Generation (${st.outputMode.label})", inProgress = true, forceFlush = true)
            try {
                if (_uiState.value.refSourceType == ReferenceSourceType.FILE && refAudioBuffer == null) {
                    refLoadJob?.join()
                }
                val cur = _uiState.value
                val isImageMode = cur.outputMode == OutputMode.IMAGE
                val imgFormat = resolveTargetImageFormat(cur.userClips)
                val hasRef = cur.refAnalysis != null
                val refTrack = if (cur.includeTrackingInPrompts) cur.refTrackingReport else null
                val clipTrackings = if (cur.includeTrackingInPrompts) {
                    cur.userClips.mapIndexedNotNull { idx, clip ->
                        cur.userClipTrackingReports[clip.id]?.copy(clipIndex = idx)
                    }
                } else {
                    emptyList()
                }
                val ttsCfg = buildTtsRuntimeConfig()
                val stage2Prompt = if (hasRef && cur.refAnalysis != null) {
                    StagePromptFactory.buildStage2WithRefPrompt(
                        extraNotes = extraNotes,
                        refAnalysis = cur.refAnalysis,
                        sceneCuts = cur.refSceneCuts,
                        beats = cur.refBeats,
                        toolsCode = cur.toolsCode,
                        clips = cur.userClips,
                        customAudioBeats = cur.customAudioBeats,
                        refTracking = refTrack,
                        userClipTracking = clipTrackings,
                        outputMode = cur.outputMode,
                        imageFormat = imgFormat,
                        includeQrInstructions = cur.isQrGenerationEnabled,
                        refHasAudio = (refAudioBuffer != null),
                        customAudioName = cur.customAudioName,
                        customAudioDurationSec = cur.customAudioDurationSec,
                        ttsConfig = ttsCfg
                    )
                } else {
                    StagePromptFactory.buildStage2NoRefPrompt(
                        extraNotes = extraNotes,
                        clips = cur.userClips,
                        customAudioName = cur.customAudioName,
                        customAudioDurationSec = cur.customAudioDurationSec,
                        customAudioBeats = cur.customAudioBeats,
                        userClipTracking = clipTrackings,
                        outputMode = cur.outputMode,
                        imageFormat = imgFormat,
                        includeQrInstructions = cur.isQrGenerationEnabled,
                        ttsConfig = ttsCfg
                    )
                }

                val assetParts = InspectionSheetBuilder.buildUserAssetParts(cur.userClips)
                appendLog("Sending Stage 2 request (${cur.outputMode.label} • ${if (hasRef) "With Ref" else "Prompt/Media Mode"} + ${cur.userClips.size} asset(s)) to Gemini (${cur.selectedModel})...")

                var rawResp = geminiClient.runWithApiCycle(
                    provider = cur.apiProvider,
                    getKeys = { _uiState.value.apiKeys to _uiState.value.cycleIdx },
                    updateKeys = { k, c ->
                        prefs.saveApiKeys(_uiState.value.apiProvider, k)
                        prefs.saveCycleIndex(_uiState.value.apiProvider, c)
                        _uiState.update { s -> s.copy(apiKeys = k, cycleIdx = c) }
                    },
                    onStatus = { msg -> tracker.setStatus(msg, null) },
                    onLog = { appendLog(it) },
                    onRetryReset = { tracker.resetStreamPhase() }
                ) { apiKey, _ ->
                    val parts = mutableListOf<GeminiPart>(GeminiPart.Text(stage2Prompt))
                    if (hasRef) {
                        if (cur.refSourceType == ReferenceSourceType.YOUTUBE && cur.refYoutubeUrl.isNotBlank()) {
                            parts.add(GeminiPart.Text("YouTube Reference Video (verify 1:1 editing mechanics directly against this video):"))
                            parts.add(GeminiPart.FileData(cur.refYoutubeUrl))
                        } else {
                            if (cur.refFile != null) {
                                parts.add(GeminiPart.Text("PRIMARY REFERENCE VIDEO (verify EVERY cut, framing, blur, light trail, and timing 1:1):"))
                                parts.add(
                                    geminiClient.buildFileMediaPart(
                                        file = cur.refFile,
                                        mimeType = "video/mp4",
                                        provider = cur.apiProvider,
                                        apiKey = apiKey,
                                        onStatus = { s, p -> tracker.setStatus(s, p) },
                                        onFeed = { f -> tracker.setFeedMessage(f) },
                                        onLog = { appendLog(it) }
                                    )
                                )
                            }
                            cur.refCutSheetB64?.let {
                                parts.add(GeminiPart.Text("EXACT CUT & BEAT KEYFRAME SHEET OF REFERENCE VIDEO:"))
                                parts.add(GeminiPart.InlineData("image/jpeg", it))
                            }
                            cur.refStoryboardB64?.let {
                                parts.add(GeminiPart.Text("HELPER DIAGNOSTIC 5x5 STORYBOARD OF REFERENCE VIDEO ONLY (NOT part of user edit):"))
                                parts.add(GeminiPart.InlineData("image/jpeg", it))
                            }
                        }
                    }
                    parts.addAll(assetParts)
                    var attemptUsage: TokenUsageSnapshot? = null
                    try {
                        val out = geminiClient.streamGenerateContent(
                            provider = cur.apiProvider,
                            modelName = cur.selectedModel,
                            parts = parts,
                            apiKey = apiKey,
                            thinkingLevel = cur.thinkingLevel,
                            onStatus = { s, p -> tracker.setStatus(s, p) },
                            onLog = { appendLog(it) },
                            onToken = { txt, isThought -> tracker.appendToken(txt, isThought) },
                            onUsage = { u -> attemptUsage = u }
                        )
                        attemptUsage?.let { recordTokenUsage(UsageStage.EDIT_GENERATION, it, isPartialFailure = false) }
                        out
                    } catch (e: Throwable) {
                        attemptUsage?.let { recordTokenUsage(UsageStage.EDIT_GENERATION, it, isPartialFailure = true) }
                        throw e
                    }
                }

                tracker.setStatus("Compiling & validating ${if (isImageMode) "rendered image" else "rendered frames"}...", 0.78f)
                var parsedRes = geminiClient.parseJsonAndCodeResult(rawResp, "renderPipelineCode")
                var planJson = geminiClient.decodeJson(parsedRes.rawJson, Stage2PlanResult())
                val capturedInstruction = parsedRes.instruction

                if (parsedRes.code.isBlank()) {
                    tracker.resetStreamPhase()
                    val fbW = if (planJson.aspectWidth > 0) planJson.aspectWidth else cur.userClips.firstOrNull()?.width ?: 9
                    val fbH = if (planJson.aspectHeight > 0) planJson.aspectHeight else cur.userClips.firstOrNull()?.height ?: 16
                    val fbDur = if (isImageMode) {
                        1.0
                    } else {
                        if (planJson.totalDurationSec > 0) planJson.totalDurationSec else cur.userClips.firstOrNull()?.durationSec?.toDouble() ?: 10.0
                    }
                    rawResp = geminiClient.runWithApiCycle(
                        provider = cur.apiProvider,
                        getKeys = { _uiState.value.apiKeys to _uiState.value.cycleIdx },
                        updateKeys = { k, c ->
                            prefs.saveApiKeys(_uiState.value.apiProvider, k)
                            prefs.saveCycleIndex(_uiState.value.apiProvider, c)
                            _uiState.update { s -> s.copy(apiKeys = k, cycleIdx = c) }
                        },
                        onStatus = { msg -> tracker.setStatus(msg, null) },
                        onLog = { appendLog(it) },
                        onRetryReset = { tracker.resetStreamPhase() }
                    ) { apiKey, _ ->
                        var attemptUsage: TokenUsageSnapshot? = null
                        try {
                            val out = geminiClient.streamGenerateContent(
                                provider = cur.apiProvider,
                                modelName = cur.selectedModel,
                                parts = listOf(
                                    GeminiPart.Text(
                                        "Re-output cleanly using:\n===JSON_RESULT===\n{\"aspectWidth\":$fbW,\"aspectHeight\":$fbH,\"totalDurationSec\":$fbDur,\"editPlan\":[]}\n===CODE_RESULT===\nasync function init(clips){}\nasync function renderFrame(ctx, width, height, t, duration, clips){...}\n\nPrevious response:\n${rawResp.take(6000)}"
                                    )
                                ),
                                apiKey = apiKey,
                                thinkingLevel = cur.thinkingLevel,
                                onStatus = { s, p -> tracker.setStatus(s, p) },
                                onLog = { appendLog(it) },
                                onToken = { txt, isThought -> tracker.appendToken(txt, isThought) },
                                onUsage = { u -> attemptUsage = u }
                            )
                            attemptUsage?.let { recordTokenUsage(UsageStage.EDIT_GENERATION, it, isPartialFailure = false) }
                            out
                        } catch (e: Throwable) {
                            attemptUsage?.let { recordTokenUsage(UsageStage.EDIT_GENERATION, it, isPartialFailure = true) }
                            throw e
                        }
                    }
                    parsedRes = geminiClient.parseJsonAndCodeResult(rawResp, "renderPipelineCode")
                    planJson = geminiClient.decodeJson(parsedRes.rawJson, Stage2PlanResult())
                }

                val fallbackW = if (hasRef) (cur.refAnalysis?.meta?.aspectWidth ?: cur.userClips.firstOrNull()?.width ?: 9) else (cur.userClips.firstOrNull()?.width ?: 9)
                val fallbackH = if (hasRef) (cur.refAnalysis?.meta?.aspectHeight ?: cur.userClips.firstOrNull()?.height ?: 16) else (cur.userClips.firstOrNull()?.height ?: 16)
                val aw = if (planJson.aspectWidth > 0) planJson.aspectWidth else fallbackW
                val ah = if (planJson.aspectHeight > 0) planJson.aspectHeight else fallbackH
                var (canvasW, canvasH) = computeCanvasSize(aw, ah, cur.maxCanvasEdge)

                var durationSec = if (isImageMode) {
                    1f
                } else {
                    max(
                        1f,
                        when {
                            planJson.totalDurationSec > 0.2 -> planJson.totalDurationSec.toFloat()
                            hasRef && (cur.refAnalysis?.meta?.durationSec ?: 0.0) > 0.2 -> cur.refAnalysis!!.meta.durationSec.toFloat()
                            cur.refDurationSec > 0.2f -> cur.refDurationSec
                            cur.customAudioDurationSec > 0.2f -> cur.customAudioDurationSec
                            else -> 10f
                        }
                    )
                }

                val encodedPlanJson = prettyJson.encodeToString(planJson)
                val blueprintUpdate = if (!hasRef) encodedPlanJson else cur.blueprintJsonText
                _uiState.update {
                    it.copy(
                        canvasWidth = canvasW,
                        canvasHeight = canvasH,
                        totalDurationSec = durationSec,
                        targetImageFormat = imgFormat,
                        editPlan = planJson.editPlan,
                        blueprintJsonText = blueprintUpdate,
                        pipelineCodeText = parsedRes.code.ifBlank { it.pipelineCodeText }
                    )
                }
                syncCrashCheckpoint("Stage 2: Compile & Validate (${canvasW}x${canvasH})", inProgress = true, forceFlush = true)
                syncTtsRuntimeConfig()
                services.quickJsRunner.setReferenceAudioSource(cur.refFile, refAudioBuffer)
                services.quickJsRunner.setReferenceTelemetry(
                    durationSec = cur.refDurationSec,
                    width = cur.refWidth,
                    height = cur.refHeight,
                    beatsSec = cur.refBeats,
                    sceneCutsSec = cur.refSceneCuts
                )
                services.quickJsRunner.setCustomAudioSource(customAudioFile, customAudioBuffer)
                services.quickJsRunner.setCustomAudioTelemetry(
                    name = cur.customAudioName,
                    durationSec = cur.customAudioDurationSec,
                    beatsSec = cur.customAudioBeats
                )
                services.quickJsRunner.setActiveMaskPins(emptyList())

                val validated = services.quickJsRunner.compileAndValidateTechnical(
                    initialCode = parsedRes.code,
                    toolsCode = cur.toolsCode,
                    clips = cur.userClips,
                    editPlan = planJson.editPlan,
                    canvasW = canvasW,
                    canvasH = canvasH,
                    durationSec = durationSec,
                    singleFrameOnly = isImageMode,
                    onStatus = { s, p -> tracker.setStatus(s, p) },
                    onRequestFix = { attempt, failingCode, errMsg ->
                        services.visualQaManager.requestTechnicalFix(
                            provider = cur.apiProvider,
                            modelName = cur.selectedModel,
                            thinkingLevel = cur.thinkingLevel,
                            getKeys = { _uiState.value.apiKeys to _uiState.value.cycleIdx },
                            updateKeys = { k, c ->
                                prefs.saveApiKeys(_uiState.value.apiProvider, k)
                                prefs.saveCycleIndex(_uiState.value.apiProvider, c)
                                _uiState.update { s -> s.copy(apiKeys = k, cycleIdx = c) }
                            },
                            failingCode = failingCode,
                            errorMsg = errMsg,
                            clipCount = cur.userClips.size,
                            attempt = attempt,
                            isImageMode = isImageMode,
                            onStatus = { s, p -> tracker.setStatus(s, p) },
                            onLog = { appendLog(it) },
                            onToken = { txt, isThought -> tracker.appendToken(txt, isThought) },
                            onResetStreamPhase = { tracker.resetStreamPhase() },
                            onUsage = { stage, u, partial -> recordTokenUsage(stage, u, partial) }
                        )
                    }
                )

                var activeCode = validated.code
                if (!isImageMode) {
                    services.quickJsRunner.dynamicDurationOverrideSec
                        ?.takeIf { it.isFinite() && it > 0.2f }
                        ?.let { dynDur ->
                            if (abs(dynDur - durationSec) > 0.02f) {
                                durationSec = dynDur
                                _uiState.update { it.copy(totalDurationSec = dynDur) }
                                appendLog("Dynamic runtime duration applied by script: ${"%.2f".format(dynDur)}s")
                            }
                        }
                }
                _uiState.update { it.copy(pipelineCodeText = activeCode) }
                syncCrashCheckpoint("Stage 2: Post-Validation", inProgress = true, forceFlush = true)

                var qaSkippedWarning = ""
                if (cur.autoVisualQa) {
                    val maxQaPasses = if (cur.apiProvider == ProviderMode.AI_STUDIO) 2 else 1
                    syncCrashCheckpoint("Stage 2: Auto Visual QA", inProgress = true, forceFlush = true)
                    try {
                        val qaOutcome = services.visualQaManager.runVisualQaSelfFix(
                            provider = cur.apiProvider,
                            modelName = cur.selectedModel,
                            thinkingLevel = cur.thinkingLevel,
                            getKeys = { _uiState.value.apiKeys to _uiState.value.cycleIdx },
                            updateKeys = { k, c ->
                                prefs.saveApiKeys(_uiState.value.apiProvider, k)
                                prefs.saveCycleIndex(_uiState.value.apiProvider, c)
                                _uiState.update { s -> s.copy(apiKeys = k, cycleIdx = c) }
                            },
                            canvasW = canvasW,
                            canvasH = canvasH,
                            durationSec = durationSec,
                            maxPasses = maxQaPasses,
                            userFeedbackInput = "",
                            extraNotes = extraNotes,
                            refSourceType = cur.refSourceType,
                            refFile = cur.refFile,
                            refWidth = cur.refWidth,
                            refHeight = cur.refHeight,
                            refDurationSec = cur.refDurationSec,
                            refYoutubeUrl = cur.refYoutubeUrl,
                            refCutSheetB64 = cur.refCutSheetB64,
                            refStoryboardB64 = cur.refStoryboardB64,
                            refSceneCuts = cur.refSceneCuts,
                            refBeats = cur.refBeats,
                            refAnalysis = cur.refAnalysis,
                            toolsCode = cur.toolsCode,
                            initialPipelineCode = activeCode,
                            clips = cur.userClips,
                            editPlan = planJson.editPlan,
                            outputMode = cur.outputMode,
                            imageFormat = imgFormat,
                            onCanvasSizeUpdate = { newAw, newAh, newDur ->
                                val (nw, nh) = if (newAw > 0 && newAh > 0) computeCanvasSize(newAw, newAh, _uiState.value.maxCanvasEdge) else (canvasW to canvasH)
                                canvasW = nw
                                canvasH = nh
                                durationSec = if (isImageMode) 1f else newDur
                                _uiState.update { it.copy(canvasWidth = nw, canvasHeight = nh, totalDurationSec = durationSec) }
                                nw to nh
                            },
                            onPipelineUpdated = { nc, nd ->
                                activeCode = nc
                                durationSec = if (isImageMode) 1f else nd
                                _uiState.update { it.copy(pipelineCodeText = nc, totalDurationSec = durationSec) }
                                syncCrashCheckpoint("Stage 2: Auto Visual QA (updated)", inProgress = true, forceFlush = true)
                            },
                            onStatus = { s, p -> tracker.setStatus(s, p) },
                            onFeed = { f -> tracker.setFeedMessage(f) },
                            onLog = { appendLog(it) },
                            onToken = { txt, isThought -> tracker.appendToken(txt, isThought) },
                            onResetStreamPhase = { tracker.resetStreamPhase() },
                            onUsage = { stage, u, partial -> recordTokenUsage(stage, u, partial) }
                        )
                        activeCode = qaOutcome.finalCode
                        durationSec = if (isImageMode) 1f else qaOutcome.finalDurationSec
                    } catch (e: CancellationException) {
                        throw e
                    } catch (qaErr: Throwable) {
                        if (cur.apiProvider == ProviderMode.AI_STUDIO) throw qaErr
                        qaSkippedWarning = qaErr.message ?: qaErr.toString()
                        appendLog("Warning: Auto Visual QA stopped ($qaSkippedWarning). Keeping validated edit pipeline for preview & export.")
                        showToast("Visual QA skipped ($qaSkippedWarning) — your generated edit is ready!")
                    }
                }

                invalidateRenderedVideoCaches()
                bakedPinIds = emptyList()
                val previewStart = if (isImageMode) 0f else min(durationSec * 0.5f, 2.0f)
                _uiState.update {
                    it.copy(
                        isRenderReady = true,
                        pipelineCodeText = activeCode,
                        totalDurationSec = durationSec,
                        currentTimeSec = previewStart,
                        targetImageFormat = imgFormat,
                        step2Done = true,
                        isMaskEditActive = false,
                        maskCorrectionPins = emptyList(),
                        hasUnbakedMaskEdits = false
                    )
                }
                val finalPlanJson = compactJson.encodeToString(
                    planJson.copy(
                        aspectWidth = aw,
                        aspectHeight = ah,
                        totalDurationSec = durationSec.toDouble()
                    )
                )
                saveQrPackageIfEnabled(
                    rawInstruction = capturedInstruction.ifBlank { parsedRes.instruction },
                    canonicalJson = finalPlanJson,
                    codeText = activeCode,
                    sourceLabel = "${cur.apiProvider.shortLabel} Live Edit"
                )

                syncCrashCheckpoint("Stage 2: Initial Preview Render", inProgress = true, forceFlush = true)
                drawFrameAtTime(previewStart)

                if (qaSkippedWarning.isNotEmpty()) {
                    tracker.finish("Edit ready! (Visual QA skipped due to API/network limit — preview & export enabled.)", true)
                } else if (isImageMode) {
                    tracker.finish("Image edit ready & verified! Tap Next → to preview & export ${imgFormat.label}.", true)
                    showToast("AI image edit generated!")
                } else {
                    tracker.finish("Edit ready & visually verified! Tap Next → to preview & export.", true)
                    showToast("AI edit generated & visually verified!")
                }
            } catch (e: CancellationException) {
                tracker.finish("Cancelled by user.", success = false)
                appendLog("Stage 2 cancelled by user.")
            } catch (err: Throwable) {
                val msg = err.message ?: "Build failed"
                val isModelIssue = Regex("503|high demand|overloaded|unavailable|400|404|did not respond", RegexOption.IGNORE_CASE).containsMatchIn(msg)
                tracker.finish(msg, success = false, showSwitchModel = isModelIssue)
                appendLog("Stage 2 error: $msg")
                showToast("Build failed: $msg")
            } finally {
                syncCrashCheckpoint("Idle", inProgress = false, forceFlush = true)
            }
        }
    }

    // ---- Step 3: Playback, Proxy Cache, Scrubbing, Manual Auto-Fix & Hardware Export ----

    private fun invalidateRenderedVideoCaches() {
        previewProxyRenderer.clearProxyFiles()
        services.imageExporter.clearCachedImages()
        _uiState.update {
            it.copy(
                previewProxyFile = null,
                isBuildingPreviewProxy = false,
                previewProxyProgress = 0f,
                previewProxyStatusText = "",
                exportedVideoFile = null,
                exportedVideoUri = null,
                exportedImageFile = null,
                exportedImageUri = null,
                cachedRenderedMp4File = null,
                exportFrameText = "",
                exportEtaText = "",
                isFastDownloadSaving = false
            )
        }
    }

    private fun activePlayableVideoFile(st: AppState): File? {
        if (!st.useVideoProxyPlayer) return null
        val full = st.exportedVideoFile ?: st.cachedRenderedMp4File
        if (full != null && full.exists() && full.length() > 1024L) return full
        val proxy = st.previewProxyFile
        if (proxy != null && proxy.exists() && proxy.length() > 1024L) return proxy
        return null
    }

    fun setUseVideoProxyPlayer(enabled: Boolean) {
        if (_uiState.value.isPlaying) stopPlayback()
        _uiState.update { it.copy(useVideoProxyPlayer = enabled) }
    }

    fun onExoPositionChanged(posSec: Float) {
        val dur = _uiState.value.totalDurationSec
        val clamped = posSec.coerceIn(0f, dur)
        _uiState.update { st ->
            if (st.isPlaying) st.copy(currentTimeSec = clamped) else st
        }
    }

    fun onExoPlayingChanged(playing: Boolean) {
        _uiState.update { st ->
            if (st.isPlaying != playing) st.copy(isPlaying = playing) else st
        }
    }

    fun setQaFeedbackInput(text: String) {
        _uiState.update { it.copy(qaFeedbackInput = text) }
    }

    fun seekTo(timeSec: Float) {
        val st = _uiState.value
        if (!st.isRenderReady) return
        val clamped = timeSec.coerceIn(0f, st.totalDurationSec)
        val playableMp4 = activePlayableVideoFile(st)

        // Use instant ExoPlayer seek when Smooth MP4 is active and NOT inside Mask Touch-Up mode
        if (playableMp4 != null && !st.isMaskEditActive) {
            if (st.isPlaying) _uiState.update { it.copy(isPlaying = false) }
            _uiState.update { it.copy(currentTimeSec = clamped) }
            return
        }

        if (st.isExporting || st.isBuildingPreviewProxy) {
            showToast("Wait for current render/export to finish or tap Cancel.")
            return
        }
        if (st.isPlaying) stopPlayback()
        _uiState.update { it.copy(currentTimeSec = clamped) }

        // Debounce & cancel prior queued seekTo renders so pausing/scrubbing never piles up slow frames
        seekJob?.cancel()
        seekJob = viewModelScope.launch {
            delay(75L)
            drawFrameAtTime(clamped)
        }
    }

    fun togglePlayPause() {
        val st = _uiState.value
        if (!st.isRenderReady) return

        val playableMp4 = activePlayableVideoFile(st)
        if (playableMp4 != null && !st.isMaskEditActive) {
            stopTtsVoicePreview()
            if (st.isPlaying) {
                _uiState.update { it.copy(isPlaying = false) }
            } else {
                val startT = if (st.currentTimeSec >= st.totalDurationSec - 0.08f) 0f else st.currentTimeSec
                _uiState.update { it.copy(isPlaying = true, currentTimeSec = startT) }
            }
            return
        }

        if (st.isExporting || st.isBuildingPreviewProxy) {
            showToast("Render/Export is running — wait for completion or cancel first.")
            return
        }

        if (st.isPlaying) {
            stopPlayback()
            return
        }

        stopTtsVoicePreview()
        seekJob?.cancel()
        seekJob = null
        val startT = if (st.currentTimeSec >= st.totalDurationSec - 0.05f) 0f else st.currentTimeSec
        _uiState.update { it.copy(isPlaying = true, currentTimeSec = startT) }
        val activeBuf = getActiveAudioBuffer()
        audioPlayer.start(viewModelScope, activeBuf, startT, st.totalDurationSec)

        playbackJob = viewModelScope.launch {
            var lastElapsedMs = SystemClock.elapsedRealtime()
            var t = startT
            val fpsDelay = (1000L / _uiState.value.exportFps.coerceIn(15, 30))
            while (isActive && _uiState.value.isPlaying) {
                val now = SystemClock.elapsedRealtime()
                val dt = (now - lastElapsedMs) / 1000f
                lastElapsedMs = now
                t += dt
                val totalDur = _uiState.value.totalDurationSec
                if (t >= totalDur) {
                    stopPlayback()
                    val restT = min(totalDur * 0.5f, 2.0f)
                    _uiState.update { it.copy(currentTimeSec = 0f) }
                    drawFrameAtTime(restT)
                    break
                }
                _uiState.update { it.copy(currentTimeSec = t) }
                drawFrameAtTime(t)
                delay(fpsDelay)
            }
        }
    }

    private fun stopPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        seekJob?.cancel()
        seekJob = null
        audioPlayer.stop()
        _uiState.update { it.copy(isPlaying = false) }
    }

    private suspend fun drawFrameAtTime(t: Float) {
        val st = _uiState.value
        if (!st.isRenderReady || st.isExporting || st.isBuildingPreviewProxy) return
        drawMutex.withLock {
            runCatching {
                services.quickJsRunner.setCaptureRawMaskSnapshot(true)
                val raw = services.quickJsRunner.renderFrame(st.canvasWidth, st.canvasHeight, t, st.totalDurationSec)
                val copy = raw.copy(Bitmap.Config.ARGB_8888, false)
                _uiState.update { cur ->
                    cur.copy(previewFrame = copy)
                }
            }.onFailure { err ->
                if (err !is CancellationException) {
                    appendLog("Render tick error at t=${"%.2f".format(t)}s: ${err.message}")
                }
            }
        }
    }

    fun buildPreviewProxy() {
        val st = _uiState.value
        if (!st.isRenderReady || st.isBuildingPreviewProxy) return
        if (st.isExporting) {
            showToast("Export is already running — smooth playback will be ready right after.")
            return
        }
        stopPlayback()
        previewProxyJob?.cancel()

        val pinsSnapshot = st.maskCorrectionPins
        val initialStatus = "Preparing fast playable preview proxy..."
        val lastStatusEmitMs = AtomicLong(0L)
        val lastFrameEmitMs = AtomicLong(0L)
        val lastStatusMsg = AtomicReference(initialStatus)

        previewProxyJob = exportCoordinator.launchTask(
            kind = BackgroundTaskKind.PREVIEW_PROXY,
            title = "Building Smooth Preview Proxy",
            initialStatus = initialStatus,
            initialProgress = 0.02f,
            initialFrameText = "",
            initialEtaText = "Calculating..."
        ) {
            _uiState.update {
                it.copy(
                    isBuildingPreviewProxy = true,
                    previewProxyProgress = 0.02f,
                    previewProxyStatusText = initialStatus,
                    exportFrameText = "",
                    exportEtaText = "Calculating..."
                )
            }
            syncCrashCheckpoint("Stage 3: Fast Preview Proxy", inProgress = true, forceFlush = true)
            try {
                val (activeAudio, audioSource) = resolveActiveAudioSelection()
                appendLog("Building fast playable preview proxy (480px @ 15fps, audio=${activeAudio != null} [$audioSource], pins=${pinsSnapshot.size})...")
                val proxyMaxEdge = max(st.canvasWidth, st.canvasHeight).coerceAtMost(480).coerceAtLeast(320)
                services.quickJsRunner.setDecodeMaxEdge(proxyMaxEdge)
                services.quickJsRunner.setActiveMaskPins(pinsSnapshot)
                services.quickJsRunner.setCaptureRawMaskSnapshot(false)
                services.quickJsRunner.setExportMode(true)
                val proxyFile = previewProxyRenderer.buildPreviewProxy(
                    quickJsRunner = services.quickJsRunner,
                    canvasWidth = st.canvasWidth,
                    canvasHeight = st.canvasHeight,
                    durationSec = st.totalDurationSec,
                    audioBuffer = activeAudio,
                    onProgress = { prog, msg ->
                        val now = SystemClock.elapsedRealtime()
                        val msgChanged = msg != lastStatusMsg.get()
                        if (msgChanged || prog >= 0.99f || (now - lastStatusEmitMs.get()) >= 250L) {
                            lastStatusMsg.set(msg)
                            lastStatusEmitMs.set(now)
                            _uiState.update { it.copy(previewProxyProgress = prog, previewProxyStatusText = msg) }
                            exportCoordinator.reportProgress(progress = prog, statusText = msg)
                        }
                    },
                    onFrameProgress = { done, total, etaSec ->
                        val now = SystemClock.elapsedRealtime()
                        if (done <= 1 || done >= total || (now - lastFrameEmitMs.get()) >= 250L) {
                            lastFrameEmitMs.set(now)
                            val frameTxt = "Proxy Frame $done / $total"
                            val etaTxt = formatEtaText(etaSec)
                            _uiState.update {
                                it.copy(
                                    exportFrameText = frameTxt,
                                    exportEtaText = etaTxt
                                )
                            }
                            exportCoordinator.reportProgress(
                                progress = _uiState.value.previewProxyProgress,
                                frameText = frameTxt,
                                etaText = etaTxt
                            )
                        }
                    }
                )
                bakedPinIds = pinsSnapshot.map { it.id }
                _uiState.update {
                    it.copy(
                        isBuildingPreviewProxy = false,
                        previewProxyProgress = 1f,
                        previewProxyStatusText = "Smooth preview proxy ready!",
                        previewProxyFile = proxyFile,
                        useVideoProxyPlayer = true,
                        hasUnbakedMaskEdits = false,
                        currentTimeSec = 0f,
                        exportFrameText = "",
                        exportEtaText = ""
                    )
                }
                exportCoordinator.completeTask("Smooth preview proxy ready!")
                appendLog("Smooth preview proxy ready (${"%.2f".format(proxyFile.length() / (1024.0 * 1024.0))} MB).")
                showToast("Smooth preview ready! Tap Play Preview.")
            } catch (ce: CancellationException) {
                _uiState.update {
                    it.copy(
                        isBuildingPreviewProxy = false,
                        previewProxyProgress = 0f,
                        previewProxyStatusText = "Preview build cancelled.",
                        exportFrameText = "",
                        exportEtaText = ""
                    )
                }
                appendLog("Preview proxy build cancelled by user.")
                throw ce
            } catch (err: Throwable) {
                _uiState.update {
                    it.copy(
                        isBuildingPreviewProxy = false,
                        previewProxyStatusText = "Preview proxy error: ${err.message}",
                        exportFrameText = "",
                        exportEtaText = ""
                    )
                }
                exportCoordinator.failTask("Preview proxy failed: ${err.message}")
                appendLog("Preview proxy error: ${err.message}")
                showToast("Preview cache failed: ${err.message}")
            } finally {
                services.quickJsRunner.setExportMode(false)
                services.quickJsRunner.setDecodeMaxEdge(_uiState.value.maxCanvasEdge)
                services.quickJsRunner.setCaptureRawMaskSnapshot(true)
                syncCrashCheckpoint("Idle", inProgress = false, forceFlush = true)
            }
        }
    }

    fun cancelPreviewProxyBuild() {
        exportCoordinator.cancelKind(BackgroundTaskKind.PREVIEW_PROXY)
        previewProxyJob?.cancel()
        previewProxyJob = null
    }

    // ---- Step 3: Interactive One-Tap Circle Mask Touch-Up ----

    fun toggleMaskEditMode() {
        val st = _uiState.value
        if (!st.isRenderReady) {
            showToast("Generate an edit first before fixing masks.")
            return
        }
        if (st.isExporting || st.isBuildingPreviewProxy) {
            showToast("Cannot edit mask while render/export is running.")
            return
        }
        val targetActive = !st.isMaskEditActive
        if (targetActive && st.isPlaying) {
            stopPlayback()
        }
        // Note: Do NOT overwrite useVideoProxyPlayer here — Step3ExportPane hides ExoVideoPreview
        // automatically while isMaskEditActive == true, and restores Smooth MP4 right back on Done!
        _uiState.update { it.copy(isMaskEditActive = targetActive) }

        if (targetActive) {
            showToast("Pinch to zoom in, then tap once to place circle.")
            viewModelScope.launch { drawFrameAtTime(_uiState.value.currentTimeSec) }
        }
    }

    fun setMaskPinMode(mode: MaskPinMode) {
        _uiState.update { it.copy(maskPinMode = mode) }
    }

    fun setMaskBrushRadiusNorm(radius: Float) {
        _uiState.update { it.copy(maskBrushRadiusNorm = radius.coerceIn(0.015f, 0.20f)) }
    }

    fun setMaskTrackingSpanFrames(span: Int) {
        _uiState.update { it.copy(maskTrackingSpanFrames = span) }
    }

    fun addMaskCorrectionPin(normX: Float, normY: Float) {
        val st = _uiState.value
        if (!st.isRenderReady || st.isExporting || st.isBuildingPreviewProxy || st.isProcessingMaskPin) return

        viewModelScope.launch {
            _uiState.update { it.copy(isProcessingMaskPin = true) }
            var rawSnapBitmapToRecycle: Bitmap? = null
            try {
                // 1. Fetch exact raw un-silhouetted segmentation input frame & person box for currentTimeSec
                var snap = services.quickJsRunner.getRawMaskSourceAt(st.currentTimeSec)
                if (snap == null) {
                    drawFrameAtTime(st.currentTimeSec)
                    snap = services.quickJsRunner.getRawMaskSourceAt(st.currentTimeSec)
                }

                val sampleBmp = snap?.bitmap?.also { rawSnapBitmapToRecycle = it }
                    ?: _uiState.value.previewFrame
                if (sampleBmp == null || sampleBmp.isRecycled) {
                    _uiState.update { it.copy(isProcessingMaskPin = false) }
                    return@launch
                }

                val personBox = snap?.personBox ?: run {
                    services.quickJsRunner.detectBoxes(0, st.currentTimeSec).firstOrNull { it.label == "person" }
                }

                // 2. Build pin with true raw RGB color sample & resolution-independent 24x24 patch
                val newPin = MaskPatchTracker.createPinFromFrame(
                    sourceBmp = sampleBmp,
                    normX = normX,
                    normY = normY,
                    radiusNorm = st.maskBrushRadiusNorm,
                    mode = st.maskPinMode,
                    timestampSec = st.currentTimeSec,
                    spanFrames = st.maskTrackingSpanFrames,
                    personBox = personBox
                )

                val updatedPins = _uiState.value.maskCorrectionPins + newPin
                services.quickJsRunner.setActiveMaskPins(updatedPins)
                // Clear 2D mask cache only (preserves heavy 1024x1024 ONNX embeddings!)
                // Keep existing previewProxyFile / exportedVideoFile intact until final Build/Export bake!
                services.quickJsRunner.clearMasksOnly()

                _uiState.update {
                    it.copy(
                        maskCorrectionPins = updatedPins,
                        isProcessingMaskPin = false,
                        hasUnbakedMaskEdits = updatedPins.map { p -> p.id } != bakedPinIds,
                        exportedImageFile = null,
                        exportedImageUri = null
                    )
                }

                // 3. Instant re-render of ONLY current paused frame (~40ms!)
                drawFrameAtTime(st.currentTimeSec)
                val label = if (newPin.isInclude) "Added (+Include)" else "Erased (-Exclude)"
                showToast("Circle $label! Scrub to mark more, or Bake/Export at the end.")
                appendLog("Mask Pin #${updatedPins.size} created at ${"%.2f".format(st.currentTimeSec)}s ($label, r=${"%.3f".format(newPin.radiusNorm)}).")
            } catch (err: Throwable) {
                _uiState.update { it.copy(isProcessingMaskPin = false) }
                appendLog("Error adding mask pin: ${err.message}")
                showToast("Could not place mask circle: ${err.message}")
            } finally {
                rawSnapBitmapToRecycle?.let { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    fun undoLastMaskCorrectionPin() {
        val st = _uiState.value
        if (st.maskCorrectionPins.isEmpty()) return
        val updatedPins = st.maskCorrectionPins.dropLast(1)
        services.quickJsRunner.setActiveMaskPins(updatedPins)
        services.quickJsRunner.clearMasksOnly()
        _uiState.update {
            it.copy(
                maskCorrectionPins = updatedPins,
                hasUnbakedMaskEdits = updatedPins.map { p -> p.id } != bakedPinIds,
                exportedImageFile = null,
                exportedImageUri = null
            )
        }
        viewModelScope.launch {
            drawFrameAtTime(st.currentTimeSec)
        }
        showToast("Last circle undone (${updatedPins.size} left).")
    }

    fun clearAllMaskCorrectionPins() {
        val st = _uiState.value
        if (st.maskCorrectionPins.isEmpty()) return
        services.quickJsRunner.setActiveMaskPins(emptyList())
        services.quickJsRunner.clearMasksOnly()
        _uiState.update {
            it.copy(
                maskCorrectionPins = emptyList(),
                hasUnbakedMaskEdits = bakedPinIds.isNotEmpty(),
                exportedImageFile = null,
                exportedImageUri = null
            )
        }
        viewModelScope.launch {
            drawFrameAtTime(st.currentTimeSec)
        }
        showToast("All mask circles cleared.")
    }

    fun runManualAutoFix() {
        val st = _uiState.value
        if (!st.isRenderReady) {
            showToast("Generate an edit first.")
            return
        }
        stopPlayback()
        cancelPreviewProxyBuild()
        cancelExport()

        activeStageJob?.cancel()
        val tracker = TelemetryStreamTracker(
            onMonitorUpdate = { m -> _uiState.update { it.copy(stage3Monitor = m) } },
            onLiveStreamUpdate = { txt, status -> _uiState.update { it.copy(liveStreamText = txt, streamMonitorStatus = status) } },
            onLog = { appendLog(it) }
        )

        activeStageJob = viewModelScope.launch {
            tracker.start(this, "Inspecting render...")
            syncCrashCheckpoint("Stage 3: Manual AI Auto-Fix", inProgress = true, forceFlush = true)
            try {
                if (_uiState.value.refSourceType == ReferenceSourceType.FILE && refAudioBuffer == null) {
                    refLoadJob?.join()
                }
                val cur = _uiState.value
                services.quickJsRunner.setReferenceAudioSource(cur.refFile, refAudioBuffer)
                services.quickJsRunner.setReferenceTelemetry(
                    durationSec = cur.refDurationSec,
                    width = cur.refWidth,
                    height = cur.refHeight,
                    beatsSec = cur.refBeats,
                    sceneCutsSec = cur.refSceneCuts
                )
                services.quickJsRunner.setCustomAudioSource(customAudioFile, customAudioBuffer)
                services.quickJsRunner.setCustomAudioTelemetry(
                    name = cur.customAudioName,
                    durationSec = cur.customAudioDurationSec,
                    beatsSec = cur.customAudioBeats
                )
                val isImageMode = cur.outputMode == OutputMode.IMAGE
                val hasRef = cur.refAnalysis != null
                val rawFeedback = cur.qaFeedbackInput.trim()
                val feedback = rawFeedback.ifBlank {
                    when {
                        isImageMode ->
                            "Compare the user prompt and uploaded image(s) against the generated output image, and improve cutout precision, background compositing, lighting, framing, and prompt accuracy."
                        hasRef ->
                            "Compare reference video/storyboard and uploaded user assets against output video/storyboard, and fix any layout, tile alignment, photo resizing inside tiles, grid cols/rows, timing, cutout, or text differences."
                        else ->
                            "Compare the user prompt and uploaded user assets against the generated output video/storyboard, and improve visual quality, tile/asset sizing & alignment, animation smoothness, and prompt accuracy."
                    }
                }
                appendLog("Manual AI Auto-Fix requested (${cur.outputMode.label} • ${if (hasRef) "With Reference" else "Prompt/Media Mode"}) → \"$feedback\"")

                val outcome = services.visualQaManager.runVisualQaSelfFix(
                    provider = cur.apiProvider,
                    modelName = cur.selectedModel,
                    thinkingLevel = cur.thinkingLevel,
                    getKeys = { _uiState.value.apiKeys to _uiState.value.cycleIdx },
                    updateKeys = { k, c ->
                        prefs.saveApiKeys(_uiState.value.apiProvider, k)
                        prefs.saveCycleIndex(_uiState.value.apiProvider, c)
                        _uiState.update { s -> s.copy(apiKeys = k, cycleIdx = c) }
                    },
                    canvasW = cur.canvasWidth,
                    canvasH = cur.canvasHeight,
                    durationSec = cur.totalDurationSec,
                    maxPasses = 1,
                    userFeedbackInput = feedback,
                    extraNotes = cur.extraNotes.trim(),
                    refSourceType = cur.refSourceType,
                    refFile = cur.refFile,
                    refWidth = cur.refWidth,
                    refHeight = cur.refHeight,
                    refDurationSec = cur.refDurationSec,
                    refYoutubeUrl = cur.refYoutubeUrl,
                    refCutSheetB64 = cur.refCutSheetB64,
                    refStoryboardB64 = cur.refStoryboardB64,
                    refSceneCuts = cur.refSceneCuts,
                    refBeats = cur.refBeats,
                    refAnalysis = cur.refAnalysis,
                    toolsCode = cur.toolsCode,
                    initialPipelineCode = cur.pipelineCodeText,
                    clips = cur.userClips,
                    editPlan = cur.editPlan,
                    outputMode = cur.outputMode,
                    imageFormat = cur.targetImageFormat,
                    onCanvasSizeUpdate = { newAw, newAh, newDur ->
                        val (nw, nh) = if (newAw > 0 && newAh > 0) computeCanvasSize(newAw, newAh, _uiState.value.maxCanvasEdge) else (_uiState.value.canvasWidth to _uiState.value.canvasHeight)
                        val safeDur = if (isImageMode) 1f else newDur
                        _uiState.update { it.copy(canvasWidth = nw, canvasHeight = nh, totalDurationSec = safeDur) }
                        nw to nh
                    },
                    onPipelineUpdated = { nc, nd ->
                        val safeDur = if (isImageMode) 1f else nd
                        _uiState.update { it.copy(pipelineCodeText = nc, totalDurationSec = safeDur) }
                        syncCrashCheckpoint("Stage 3: Manual AI Auto-Fix (updated)", inProgress = true, forceFlush = true)
                    },
                    onStatus = { s, p -> tracker.setStatus(s, p) },
                    onFeed = { f -> tracker.setFeedMessage(f) },
                    onLog = { appendLog(it) },
                    onToken = { txt, isThought -> tracker.appendToken(txt, isThought) },
                    onResetStreamPhase = { tracker.resetStreamPhase() },
                    onUsage = { stage, u, partial -> recordTokenUsage(stage, u, partial) }
                )

                if (outcome.changed) {
                    invalidateRenderedVideoCaches()
                    bakedPinIds = emptyList()
                    services.quickJsRunner.setActiveMaskPins(emptyList())
                    _uiState.update {
                        it.copy(
                            qaFeedbackInput = "",
                            maskCorrectionPins = emptyList(),
                            hasUnbakedMaskEdits = false
                        )
                    }
                }
                val safeT = if (isImageMode) 0f else min(max(0.05f, outcome.finalDurationSec - 0.05f), max(0.5f, cur.currentTimeSec))
                drawFrameAtTime(safeT)

                if (outcome.changed) {
                    tracker.finish("Auto-Fix updated code & preview!", true)
                    showToast("AI Auto-Fix updated code & preview!")
                } else {
                    tracker.finish("AI returned no code changes — try a clearer note or different model.", false, showSwitchModel = true)
                    showToast("AI returned no code changes.")
                }
            } catch (e: CancellationException) {
                tracker.finish("Auto-Fix cancelled by user.", false)
            } catch (err: Throwable) {
                val msg = err.message ?: "Auto-Fix failed"
                val isModelIssue = Regex("503|high demand|overloaded|unavailable|400|404|did not respond", RegexOption.IGNORE_CASE).containsMatchIn(msg)
                tracker.finish(msg, false, showSwitchModel = isModelIssue)
                appendLog("Stage 3 Auto-Fix error: $msg")
                showToast("Auto-Fix failed: $msg")
            } finally {
                syncCrashCheckpoint("Idle", inProgress = false, forceFlush = true)
            }
        }
    }

    fun exportImage() {
        val hasCredits = _uiState.value.cleanExportCredits > 0
        startImageExport(withWatermark = !hasCredits)
    }

    fun startImageExport(withWatermark: Boolean) {
        val st = _uiState.value
        if (!st.isRenderReady || st.isExporting) return
        if (!withWatermark && st.cleanExportCredits <= 0) {
            showToast("Watch an ad first to unlock watermark-free exports.")
            return
        }

        stopPlayback()
        cancelPreviewProxyBuild()
        exportJob?.cancel()

        val pinsSnapshot = st.maskCorrectionPins
        val format = resolveTargetImageFormat(st.userClips)
        val initialStatus = "Rendering ${format.label} image..."
        exportJob = exportCoordinator.launchTask(
            kind = BackgroundTaskKind.IMAGE_EXPORT,
            title = "Exporting ${format.label} Image",
            initialStatus = initialStatus,
            initialProgress = 0.15f,
            initialFrameText = "",
            initialEtaText = ""
        ) {
            _uiState.update {
                it.copy(
                    isExporting = true,
                    exportProgress = 0.15f,
                    exportStatusText = initialStatus,
                    exportFrameText = "",
                    exportEtaText = "",
                    targetImageFormat = format,
                    exportedImageFile = null,
                    exportedImageUri = null
                )
            }
            syncCrashCheckpoint("Stage 3: Image Export (${format.label})", inProgress = true, forceFlush = true)
            var renderCopy: Bitmap? = null
            try {
                appendLog("Starting ${format.label} image export (${st.canvasWidth}x${st.canvasHeight}, pins=${pinsSnapshot.size}, watermark=$withWatermark)...")
                services.quickJsRunner.setActiveMaskPins(pinsSnapshot)
                services.quickJsRunner.setCaptureRawMaskSnapshot(false)

                val previewCopy: Bitmap
                drawMutex.withLock {
                    val raw = services.quickJsRunner.renderFrame(st.canvasWidth, st.canvasHeight, 0f, st.totalDurationSec)
                    renderCopy = raw.copy(Bitmap.Config.ARGB_8888, false)
                    previewCopy = raw.copy(Bitmap.Config.ARGB_8888, withWatermark)
                }

                val encStatus = "Encoding ${format.label} (${st.canvasWidth}x${st.canvasHeight})..."
                _uiState.update {
                    it.copy(
                        exportProgress = 0.65f,
                        exportStatusText = encStatus
                    )
                }
                exportCoordinator.reportProgress(progress = 0.65f, statusText = encStatus)

                val bmpToSave = renderCopy ?: throw IllegalStateException("Rendered image bitmap unavailable.")
                val res = services.imageExporter.exportImage(
                    bitmap = bmpToSave,
                    format = format,
                    includeWatermark = withWatermark
                )

                if (withWatermark) {
                    WatermarkOverlayHelper.drawWatermarkOnBitmap(previewCopy, app)
                }

                val remainingCredits = if (!withWatermark) {
                    val next = (_uiState.value.cleanExportCredits - 1).coerceAtLeast(0)
                    prefs.setCleanExportCredits(next)
                    next
                } else {
                    _uiState.value.cleanExportCredits
                }

                bakedPinIds = pinsSnapshot.map { it.id }
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 1f,
                        exportStatusText = "${format.label} exported!",
                        exportedImageFile = res.file,
                        exportedImageUri = res.shareUri,
                        targetImageFormat = format,
                        previewFrame = previewCopy,
                        hasUnbakedMaskEdits = false,
                        currentTimeSec = 0f,
                        step3Done = true,
                        cleanExportCredits = remainingCredits,
                        isLastExportWatermarked = withWatermark
                    )
                }
                exportCoordinator.completeTask("${format.label} image exported!")
                appendLog("Image export finished (${format.label}): ${res.width}x${res.height}, ${"%.1f".format(res.sizeBytes / 1024.0)} KB, watermark=$withWatermark, cleanCreditsLeft=$remainingCredits")
                if (!withWatermark) {
                    showToast("Clean ${format.label} exported! ($remainingCredits clean export${if (remainingCredits == 1) "" else "s"} left)")
                } else {
                    showToast("${format.label} exported with watermark! Watch an ad to remove watermark.")
                }
            } catch (ce: CancellationException) {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStatusText = "Image export cancelled by user."
                    )
                }
                appendLog("Image export cancelled by user.")
                throw ce
            } catch (err: Throwable) {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportStatusText = "Image export error: ${err.message}"
                    )
                }
                exportCoordinator.failTask("Image export failed: ${err.message}")
                appendLog("Image export error: ${err.message}")
                showToast("Image export failed: ${err.message}")
            } finally {
                renderCopy?.let { if (!it.isRecycled) it.recycle() }
                services.quickJsRunner.setCaptureRawMaskSnapshot(true)
                syncCrashCheckpoint("Idle", inProgress = false, forceFlush = true)
            }
        }
    }

    fun saveExportedImageToGallery() {
        val st = _uiState.value
        val file = st.exportedImageFile
        val format = st.targetImageFormat
        if (file == null || !file.exists()) {
            showToast("Export the ${format.label} image first before saving to Gallery.")
            return
        }
        if (st.isFastDownloadSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isFastDownloadSaving = true) }
            try {
                val displayName = "editoraPRO_${System.currentTimeMillis()}.${format.extension}"
                val savedUri = services.imageExporter.saveToPicturesGallery(file, format, displayName)
                if (savedUri != null) {
                    showToast("Saved ${format.label} to Pictures/editoraPRO!")
                    appendLog("Exported image saved to MediaStore: $savedUri")
                } else {
                    showToast("Could not save image to gallery.")
                }
            } finally {
                _uiState.update { it.copy(isFastDownloadSaving = false) }
            }
        }
    }

    fun exportVideo() {
        val hasCredits = _uiState.value.cleanExportCredits > 0
        startVideoExport(withWatermark = !hasCredits)
    }

    fun startVideoExport(withWatermark: Boolean) {
        val st = _uiState.value
        if (!st.isRenderReady || st.isExporting) return
        if (!withWatermark && st.cleanExportCredits <= 0) {
            showToast("Watch an ad first to unlock watermark-free exports.")
            return
        }

        stopPlayback()
        cancelPreviewProxyBuild()
        exportJob?.cancel()

        val pinsSnapshot = st.maskCorrectionPins
        val expectedTotalFrames = ceil(st.totalDurationSec * st.exportFps.coerceIn(10, 60)).toInt().coerceAtLeast(1)
        val initialFrameTxt = "Frame 0 / $expectedTotalFrames"
        val initialEtaTxt = "Calculating..."
        val lastStatusEmitMs = AtomicLong(0L)
        val lastFrameEmitMs = AtomicLong(0L)
        val lastStatusMsg = AtomicReference("Preparing hardware encoder...")

        exportJob = exportCoordinator.launchTask(
            kind = BackgroundTaskKind.VIDEO_EXPORT,
            title = "Exporting MP4 (${st.canvasWidth}x${st.canvasHeight})",
            initialStatus = "Preparing hardware encoder...",
            initialProgress = 0.02f,
            initialFrameText = initialFrameTxt,
            initialEtaText = initialEtaTxt
        ) {
            _uiState.update {
                it.copy(
                    isExporting = true,
                    exportProgress = 0.02f,
                    exportStatusText = "Preparing hardware encoder...",
                    exportFrameText = initialFrameTxt,
                    exportEtaText = initialEtaTxt,
                    exportedVideoFile = null,
                    exportedVideoUri = null,
                    isIgnoringBatteryOptimizations = BackgroundOptimizationHelper.isIgnoringBatteryOptimizations(app)
                )
            }
            syncCrashCheckpoint("Stage 3: Hardware MP4 Export", inProgress = true, forceFlush = true)
            try {
                val (activeAudio, audioSource) = resolveActiveAudioSelection()
                appendLog("Starting deterministic hardware MP4 export (${st.canvasWidth}x${st.canvasHeight} @ ${st.exportFps}fps, audio=${activeAudio != null} [$audioSource], pins=${pinsSnapshot.size}, watermark=$withWatermark)...")
                val exportMaxEdge = max(st.canvasWidth, st.canvasHeight).coerceIn(320, 1920)
                services.quickJsRunner.setDecodeMaxEdge(exportMaxEdge)
                services.quickJsRunner.setActiveMaskPins(pinsSnapshot)
                services.quickJsRunner.setCaptureRawMaskSnapshot(false)
                services.quickJsRunner.setExportMode(true)
                val res = services.videoExporter.exportVideo(
                    width = st.canvasWidth,
                    height = st.canvasHeight,
                    fps = st.exportFps,
                    durationSec = st.totalDurationSec,
                    audioBuffer = activeAudio,
                    includeWatermark = withWatermark,
                    renderFrameAt = { t ->
                        drawMutex.withLock {
                            services.quickJsRunner.renderFrame(st.canvasWidth, st.canvasHeight, t, st.totalDurationSec)
                        }
                    },
                    onProgress = { prog, msg ->
                        val now = SystemClock.elapsedRealtime()
                        val msgChanged = msg != lastStatusMsg.get()
                        if (msgChanged || prog >= 0.99f || (now - lastStatusEmitMs.get()) >= 250L) {
                            lastStatusMsg.set(msg)
                            lastStatusEmitMs.set(now)
                            _uiState.update { it.copy(exportProgress = prog, exportStatusText = msg) }
                            exportCoordinator.reportProgress(progress = prog, statusText = msg)
                        }
                    },
                    onFrameProgress = { done, total, etaSec ->
                        val now = SystemClock.elapsedRealtime()
                        if (done <= 1 || done >= total || (now - lastFrameEmitMs.get()) >= 250L) {
                            lastFrameEmitMs.set(now)
                            val frameTxt = "Frame $done / $total"
                            val etaTxt = formatEtaText(etaSec)
                            _uiState.update {
                                it.copy(
                                    exportFrameText = frameTxt,
                                    exportEtaText = etaTxt
                                )
                            }
                            exportCoordinator.reportProgress(
                                progress = _uiState.value.exportProgress,
                                frameText = frameTxt,
                                etaText = etaTxt
                            )
                        }
                    }
                )

                val remainingCredits = if (!withWatermark) {
                    val next = (_uiState.value.cleanExportCredits - 1).coerceAtLeast(0)
                    prefs.setCleanExportCredits(next)
                    next
                } else {
                    _uiState.value.cleanExportCredits
                }

                bakedPinIds = pinsSnapshot.map { it.id }
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 1f,
                        exportedVideoFile = res.file,
                        exportedVideoUri = res.shareUri,
                        cachedRenderedMp4File = res.file,
                        useVideoProxyPlayer = true,
                        hasUnbakedMaskEdits = false,
                        currentTimeSec = 0f,
                        exportFrameText = "Complete ($expectedTotalFrames / $expectedTotalFrames)",
                        exportEtaText = "0s left",
                        step3Done = true,
                        cleanExportCredits = remainingCredits,
                        isLastExportWatermarked = withWatermark
                    )
                }
                exportCoordinator.completeTask("MP4 video exported!")
                appendLog("Hardware MP4 export finished: ${"%.1f".format(res.durationSec)}s, ${"%.2f".format(res.sizeBytes / (1024.0 * 1024.0))} MB, watermark=$withWatermark, cleanCreditsLeft=$remainingCredits")
                if (!withWatermark) {
                    showToast("Clean MP4 exported! ($remainingCredits clean export${if (remainingCredits == 1) "" else "s"} left)")
                } else {
                    showToast("Video exported with watermark! Watch an ad to remove watermark.")
                }
            } catch (ce: CancellationException) {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStatusText = "Export cancelled by user.",
                        exportFrameText = "",
                        exportEtaText = ""
                    )
                }
                appendLog("Hardware MP4 export cancelled by user.")
                throw ce
            } catch (err: Throwable) {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportStatusText = "Export error: ${err.message}",
                        exportFrameText = "",
                        exportEtaText = ""
                    )
                }
                exportCoordinator.failTask("Export failed: ${err.message}")
                appendLog("Export error: ${err.message}")
                showToast("Export failed: ${err.message}")
            } finally {
                services.quickJsRunner.setExportMode(false)
                services.quickJsRunner.setDecodeMaxEdge(_uiState.value.maxCanvasEdge)
                services.quickJsRunner.setCaptureRawMaskSnapshot(true)
                syncCrashCheckpoint("Idle", inProgress = false, forceFlush = true)
            }
        }
    }

    fun cancelExport() {
        exportCoordinator.cancelKind(BackgroundTaskKind.VIDEO_EXPORT)
        exportCoordinator.cancelKind(BackgroundTaskKind.IMAGE_EXPORT)
        exportJob?.cancel()
        exportJob = null
    }

    fun saveExportedToGallery() {
        val st = _uiState.value
        val file = st.exportedVideoFile ?: st.cachedRenderedMp4File
        if (file == null || !file.exists()) {
            showToast("Export the full MP4 first before saving to Gallery.")
            return
        }
        if (st.isFastDownloadSaving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isFastDownloadSaving = true) }
            try {
                val savedUri = services.videoExporter.saveToMoviesGallery(file, "editoraPRO_${System.currentTimeMillis()}.mp4")
                if (savedUri != null) {
                    showToast("Downloaded to Movies/editoraPRO!")
                    appendLog("Exported video saved to MediaStore: $savedUri")
                } else {
                    showToast("Could not save to gallery.")
                }
            } finally {
                _uiState.update { it.copy(isFastDownloadSaving = false) }
            }
        }
    }

    private fun formatEtaText(etaSec: Long): String {
        if (etaSec < 0L) return "Calculating..."
        if (etaSec == 0L) return "Finishing..."
        val mins = etaSec / 60L
        val secs = etaSec % 60L
        return if (mins > 0L) "~${mins}m ${secs}s left" else "~${secs}s left"
    }

    // ---- Diagnostic Report ----

    fun buildFullReportText(): String {
        val st = _uiState.value
        val costSummary = st.editCostSummary
        val refDesc = when {
            st.refSourceType == ReferenceSourceType.YOUTUBE -> "YouTube URL (${st.refYoutubeUrl}, ${"%.2f".format(st.refDurationSec)}s)"
            st.refSourceType == ReferenceSourceType.FILE && st.refFile != null ->
                "${st.refName} (${"%.2f".format(st.refDurationSec)}s${if (st.refSceneCuts.isNotEmpty()) ", cuts:${st.refSceneCuts}" else ""})"
            else -> "None (Prompt / Media Mode)"
        }
        val mediaSummary = st.userClips.mapIndexed { i, c ->
            "#$i [${if (c.isImage) "IMG" else "VID"}] ${c.name} (${"%.1f".format(c.durationSec)}s, ${c.width}x${c.height}${if (c.hasAudio) ", audio:${"%.1f".format(c.audioDurationSec)}s" else ""})"
        }.joinToString(" | ").ifBlank { "None (Pure Procedural)" }

        val slot1Summary = st.customPhotoModelInfo?.let { info ->
            val prof = info.profile
            "${info.fileName} (${"%.1f".format(info.fileSizeMb)}MB, ${prof.detectedSummary.ifBlank { prof.family.label }}, norm=${prof.normPreset.label}, size=${prof.inputSizeCap.label}, invert=${prof.invertMask})"
        } ?: "Built-in EdgeSAM -> MediaPipe"

        val slot2Summary = st.customVideoModelInfo?.let { info ->
            "${info.fileName} (${"%.1f".format(info.fileSizeMb)}MB, ${info.profile.detectedSummary.ifBlank { info.profile.family.label }})"
        } ?: "Built-in EdgeSAM -> MediaPipe"

        val usageLines = if (costSummary.byStage.isNotEmpty()) {
            buildList {
                add("")
                add("--- TOKEN USAGE & PRICING SUMMARY ---")
                costSummary.byStage.forEach { sec ->
                    add(
                        "${sec.stage.label} (${sec.callCount} call(s)): " +
                            "in=${sec.promptTokens}, out=${sec.candidatesTokens}, think=${sec.thoughtsTokens}, " +
                            "total=${sec.totalTokens} | ${ModelPricingCatalog.formatUsd(sec.totalCostUsd)}"
                    )
                }
                add(
                    "Edit Total (${costSummary.totalCalls} call(s)): " +
                        "in=${costSummary.totalPromptTokens}, out=${costSummary.totalCandidatesTokens}, " +
                        "think=${costSummary.totalThoughtsTokens}, total=${costSummary.totalTokens} | " +
                        ModelPricingCatalog.formatUsd(costSummary.totalCostUsd)
                )
                add(
                    "Lifetime Total: ${st.lifetimeTotalTokens} tokens | " +
                        ModelPricingCatalog.formatUsd(st.lifetimeTotalCostUsd)
                )
            }
        } else {
            emptyList()
        }

        val crashLines = st.persistedCrashReport?.let { crash ->
            listOf("", crash.toFormattedText())
        } ?: emptyList()

        return (listOfNotNull(
            "=== AI VIDEO DIRECTOR DIAGNOSTIC REPORT ===",
            "Generated: ${SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).format(Date())}",
            "Output Mode: ${st.outputMode.label}${if (st.outputMode == OutputMode.IMAGE) " (${st.targetImageFormat.label})" else ""}",
            "API Provider: ${if (st.apiProvider == ProviderMode.AI_STUDIO) "AI Studio (v1beta)" else "Vertex AI (Gemini Platform)"}",
            "Selected Model: ${st.selectedModel.ifBlank { "None" }}",
            if (st.apiProvider == ProviderMode.AI_STUDIO) "Thinking Level: ${st.thinkingLevel.wireValue}" else null,
            "API Keys Count: ${st.apiKeys.size}",
            "TTS Model: ${st.selectedTtsModel.ifBlank { "None" }}",
            "TTS Default Voice: ${st.selectedDefaultTtsVoiceName} (${st.selectedDefaultTtsVoiceId})",
            "TTS Style / Emotion: ${st.defaultTtsStyle.ifBlank { "None" }}",
            "TTS Language / Encoding: ${st.ttsLanguageCode.ifBlank { "Auto" }} / ${st.ttsAudioEncoding}",
            "Slot 1 Photo Vision: $slot1Summary",
            "Slot 2 Video Vision: $slot2Summary",
            "Reference Source: $refDesc",
            "Custom Audio: ${st.customAudioName.ifBlank { "None" }}",
            "Prompt / Notes: ${st.extraNotes.trim().ifBlank { "None" }}",
            "User Media: $mediaSummary"
        ) + crashLines + usageLines + listOf(
            "",
            "--- DEEP EXECUTION LOG ---",
            st.executionLogs.joinToString("\n"),
            "",
            "--- LIVE AI STREAM & THOUGHT MONITOR ---",
            st.liveStreamText,
            "",
            "--- 1. AI REFERENCE / CREATIVE BLUEPRINT (JSON) ---",
            st.blueprintJsonText,
            "",
            "--- 2. AI-GENERATED INTERNAL TOOLS (JS) ---",
            st.toolsCodeText,
            "",
            "--- 3. AI-GENERATED EDIT PIPELINE (JS) ---",
            st.pipelineCodeText
        )).joinToString("\n")
    }

    fun writeReportFileAndGetUri(): Uri {
        val dir = File(app.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, "ai-director-report-${System.currentTimeMillis()}.txt")
        file.writeText(buildFullReportText())
        return FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
    }

    private fun getActiveAudioBuffer(): PcmAudioBuffer? {
        return resolveActiveAudioSelection().first
    }

    private fun resolveActiveAudioSelection(): Pair<PcmAudioBuffer?, String> {
        val st = _uiState.value
        if (!st.includeAudioTrack) return null to "disabled"

        val audioOrigin = services.quickJsRunner.scriptAudioOrigin
        if (audioOrigin == ScriptAudioOrigin.MUTED) {
            return null to "script/muted"
        }

        val scriptBuf = services.quickJsRunner.aiGeneratedAudioBuffer
            ?.takeIf { it.samples.isNotEmpty() && it.durationSec > 0.05f }
        val customBuf = customAudioBuffer
            ?.takeIf { it.samples.isNotEmpty() && it.durationSec > 0.05f }
        val refBuf = refAudioBuffer
            ?.takeIf { it.samples.isNotEmpty() && it.durationSec > 0.05f }

        if (customBuf != null) {
            val allowScript = scriptBuf != null && (
                audioOrigin == ScriptAudioOrigin.TTS ||
                    audioOrigin == ScriptAudioOrigin.TIMELINE_MIX ||
                    audioOrigin == ScriptAudioOrigin.TRIMMED_CUSTOM ||
                    shouldUseScriptAudioWithCustom(st.extraNotes, st.pipelineCodeText)
                )
            return if (allowScript) {
                val label = when {
                    audioOrigin == ScriptAudioOrigin.TTS -> "script/tts"
                    audioOrigin == ScriptAudioOrigin.TIMELINE_MIX -> "script/timeline-mix"
                    audioOrigin == ScriptAudioOrigin.TRIMMED_CUSTOM || isCustomAudioTrimmedInCode(st.pipelineCodeText) -> "script/trimmed-custom"
                    else -> "script/user-override"
                }
                scriptBuf to label
            } else {
                customBuf to "custom"
            }
        }

        if (refBuf != null) {
            val allowScript = scriptBuf != null && (
                audioOrigin == ScriptAudioOrigin.TTS ||
                    audioOrigin == ScriptAudioOrigin.TIMELINE_MIX ||
                    audioOrigin == ScriptAudioOrigin.TRIMMED_REF ||
                    shouldUseScriptAudioWithReference(st.extraNotes, st.pipelineCodeText)
                )
            return if (allowScript) {
                val label = when {
                    audioOrigin == ScriptAudioOrigin.TTS -> "script/tts"
                    audioOrigin == ScriptAudioOrigin.TIMELINE_MIX -> "script/timeline-mix"
                    audioOrigin == ScriptAudioOrigin.TRIMMED_REF || isReferenceAudioTrimmedInCode(st.pipelineCodeText) -> "script/trimmed-reference"
                    else -> "script/user-override"
                }
                scriptBuf to label
            } else {
                refBuf to "reference"
            }
        }

        return if (scriptBuf != null) {
            val label = when (audioOrigin) {
                ScriptAudioOrigin.TTS -> "script/tts"
                ScriptAudioOrigin.TIMELINE_MIX -> "script/timeline-mix"
                ScriptAudioOrigin.TRIMMED_REF -> "script/trimmed-reference"
                ScriptAudioOrigin.TRIMMED_CUSTOM -> "script/trimmed-custom"
                else -> "script/clip-or-synth"
            }
            scriptBuf to label
        } else {
            null to "none"
        }
    }

    private fun isReferenceAudioTrimmedInCode(pipelineCode: String): Boolean {
        if (pipelineCode.isBlank()) return false
        return Regex("""\bextractReferenceAudio(?:Range)?\s*\(""").containsMatchIn(pipelineCode) ||
            Regex("""\bsetAudioFromSourceSlice\s*\(\s*['"](?:ref|reference)['"]""", RegexOption.IGNORE_CASE)
                .containsMatchIn(pipelineCode)
    }

    private fun isCustomAudioTrimmedInCode(pipelineCode: String): Boolean {
        if (pipelineCode.isBlank()) return false
        return Regex("""\bextractCustomAudio(?:Range)?\s*\(""").containsMatchIn(pipelineCode) ||
            Regex("""\bsetAudioFromSourceSlice\s*\(\s*['"]custom['"]""", RegexOption.IGNORE_CASE)
                .containsMatchIn(pipelineCode)
    }

    private fun shouldUseScriptAudioWithReference(prompt: String, pipelineCode: String): Boolean {
        if (isReferenceAudioTrimmedInCode(pipelineCode)) return true
        if (prompt.isBlank()) return false
        return Regex(
            """\b(mute|disable|remove|no|without|replace|override|ignore|skip|drop)\s+(the\s+)?(ref|reference)(\s+video)?\s+(audio|sound|music|track)\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(prompt) ||
            Regex(
                """\b(use|keep|include|preserve|extract|with|retain|prefer)\s+(the\s+)?((my|user|uploaded)\s+(video'?s?\s+|clip'?s?\s+)?|clip(\s*#?\d+)?'?s?\s+|its\s+(own\s+)?)(audio|sound|voice|dialogue|speech|mic)\b""",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(prompt) ||
            Regex(
                """\b(audio|sound|voice|dialogue)\s+(from|of)\s+(the\s+)?(my|user|uploaded|clip|clips|input)\b""",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(prompt) ||
            Regex(
                """\b(synthesize|generate)\s+(custom\s+|new\s+|bg\s+|background\s+)?(audio|music|beat|beats|sound)\b""",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(prompt)
    }

    private fun shouldUseScriptAudioWithCustom(prompt: String, pipelineCode: String): Boolean {
        if (isCustomAudioTrimmedInCode(pipelineCode)) return true
        if (prompt.isBlank()) return false
        return Regex(
            """\b(mute|disable|remove|no|without|replace|override|ignore|skip|drop)\s+(the\s+)?(custom|imported)(\s+audio|\s+music|\s+track)?\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(prompt) ||
            Regex(
                """\b(use|keep|include|preserve|extract|with|retain|prefer)\s+(the\s+)?((my|user|uploaded)\s+(video'?s?\s+|clip'?s?\s+)?|clip(\s*#?\d+)?'?s?\s+|its\s+(own\s+)?)(audio|sound|voice|dialogue|speech|mic)\b""",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(prompt)
    }

    private fun computeCanvasSize(aw: Int, ah: Int, maxEdge: Int): Pair<Int, Int> {
        val wRatio = max(1, aw)
        val hRatio = max(1, ah)
        return if (hRatio >= wRatio) {
            val ch = maxEdge and 1.inv()
            val cw = max(2, ((maxEdge * wRatio.toFloat()) / hRatio.toFloat()).roundToInt() and 1.inv())
            cw to ch
        } else {
            val cw = maxEdge and 1.inv()
            val ch = max(2, ((maxEdge * hRatio.toFloat()) / wRatio.toFloat()).roundToInt() and 1.inv())
            cw to ch
        }
    }

    fun parseYoutubeUrl(input: String): ParsedYoutubeRef? {
        val raw = input.trim()
        if (raw.isEmpty()) return null
        val normalized = if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) raw else "https://$raw"
        val uri = runCatching { Uri.parse(normalized) }.getOrNull() ?: return null
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return null
        val pathSegs = uri.pathSegments.orEmpty().filter { it.isNotBlank() }

        val rawId = when {
            host == "youtu.be" -> pathSegs.firstOrNull().orEmpty()
            host.endsWith("youtube.com") || host.endsWith("youtube-nocookie.com") -> {
                if (uri.path == "/watch") uri.getQueryParameter("v").orEmpty()
                else if (pathSegs.firstOrNull() in listOf("shorts", "embed", "live", "v")) pathSegs.getOrNull(1).orEmpty()
                else ""
            }
            else -> ""
        }
        val cleanId = Regex("^([a-zA-Z0-9_-]{11})").find(rawId)?.groupValues?.get(1) ?: return null
        return ParsedYoutubeRef(id = cleanId, watchUrl = "https://www.youtube.com/watch?v=$cleanId")
    }

    // ---- Contact Us (Formspree) ----

    fun resetContactState() {
        _uiState.update {
            it.copy(
                isSendingContact = false,
                contactSubmitSuccess = false,
                contactErrorMessage = null
            )
        }
    }

    fun sendContactMessage(name: String, email: String, message: String) {
        if (_uiState.value.isSendingContact) return
        val cleanName = name.trim()
        val cleanEmail = email.trim()
        val cleanMessage = message.trim()

        if (cleanName.isBlank()) {
            _uiState.update { it.copy(contactErrorMessage = "Please enter your name.") }
            return
        }
        if (cleanEmail.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            _uiState.update { it.copy(contactErrorMessage = "Please enter a valid email address.") }
            return
        }
        if (cleanMessage.isBlank()) {
            _uiState.update { it.copy(contactErrorMessage = "Please enter your message.") }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSendingContact = true,
                    contactErrorMessage = null,
                    contactSubmitSuccess = false
                )
            }
            try {
                val result = withContext(Dispatchers.IO) {
                    val endpoint = NativeBridge.getContactEndpoint()
                    if (endpoint.isBlank()) {
                        throw IllegalStateException("Contact service endpoint is unavailable.")
                    }
                    val json = JSONObject().apply {
                        put("name", cleanName)
                        put("email", cleanEmail)
                        put("message", cleanMessage)
                        put("_subject", "editoraPRO Contact Us from $cleanName")
                    }
                    val body = json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                    val request = Request.Builder()
                        .url(endpoint)
                        .addHeader("Accept", "application/json")
                        .post(body)
                        .build()

                    contactClient.newCall(request).execute().use { response ->
                        Triple(response.isSuccessful, response.code, response.body?.string().orEmpty())
                    }
                }

                val (isSuccessful, code, respBody) = result
                if (isSuccessful) {
                    appendLog("Contact Us message sent via Formspree.")
                    _uiState.update {
                        it.copy(
                            contactSubmitSuccess = true,
                            contactErrorMessage = null
                        )
                    }
                    showToast("Message sent successfully! Thank you for reaching out.")
                } else {
                    val parsedError = runCatching {
                        val errJson = JSONObject(respBody)
                        errJson.optString("error").takeIf { it.isNotBlank() }
                            ?: errJson.optJSONArray("errors")?.optJSONObject(0)?.optString("message")
                                ?.takeIf { it.isNotBlank() }
                    }.getOrNull() ?: "HTTP $code"
                    appendLog("Contact Us failed: $parsedError")
                    _uiState.update {
                        it.copy(contactErrorMessage = "Failed to send message: $parsedError")
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                appendLog("Contact Us network error: ${e.message}")
                _uiState.update {
                    it.copy(
                        contactErrorMessage = "Network error: ${e.message ?: "Unable to send message"}"
                    )
                }
            } finally {
                _uiState.update { it.copy(isSendingContact = false) }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        refLoadJob?.cancel()
        activeStageJob?.cancel()
        trackingJob?.cancel()
        seekJob?.cancel()
        trimThumbJob?.cancel()
        stopTtsVoicePreview()
        audioPlayer.stop()
        playbackJob?.cancel()
        if (!exportCoordinator.isTaskActive()) {
            previewProxyJob?.cancel()
            exportJob?.cancel()
            trimExportJob?.cancel()
            TimelineThumbnailExtractor.recycleAll(trimThumbnailCache)
            trimThumbnailCache = emptyList()
            previewProxyRenderer.clearProxyFiles()
            services.release()
        }
    }
}

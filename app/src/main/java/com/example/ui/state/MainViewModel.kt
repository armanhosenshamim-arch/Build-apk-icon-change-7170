package com.example.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.icon.ImageIconManagerImpl
import com.example.di.AppContainer
import com.example.domain.analyzer.ApkAnalysisOutcome
import com.example.domain.analyzer.ApkAnalyzer
import com.example.domain.apk.ApkManager
import com.example.domain.builder.ApkBuilder
import com.example.domain.builder.BuildProgress
import com.example.domain.icon.ImageIconManager
import com.example.domain.model.AiIconPreviewResult
import com.example.domain.model.ApkMetadata
import com.example.domain.model.ApkProject
import com.example.domain.model.ApkValidationStatus
import com.example.domain.model.AppThemePreference
import com.example.domain.model.BuildFailureReason
import com.example.domain.model.BuildHistoryItem
import com.example.domain.model.BuildResultInfo
import com.example.domain.model.BuildStage
import com.example.domain.model.GeneratedApkItem
import com.example.domain.model.IconBackgroundOption
import com.example.domain.model.IconCreationMode
import com.example.domain.model.IconShapeOption
import com.example.domain.model.PhotoEditOptions
import com.example.domain.model.ProjectItem
import com.example.domain.model.RebuiltApkSummary
import com.example.domain.model.SelectedIconInfo
import com.example.domain.model.SignedApkSummary
import com.example.domain.model.SigningFailureReason
import com.example.domain.model.SigningStage
import com.example.domain.model.WorkflowStep
import com.example.domain.permission.PermissionManager
import com.example.domain.safety.SafetyUsageManager
import com.example.domain.signer.ApkSigner
import com.example.domain.signer.SigningProgress
import com.example.domain.storage.StorageManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class MainUiState(
    val activeProject: ApkProject? = null,
    val validationStatus: ApkValidationStatus = ApkValidationStatus.IDLE,
    val validationErrorReason: String? = null,
    val isAnalyzingApk: Boolean = false,
    val hasConfirmedPermission: Boolean = false,
    val isContinueEnabled: Boolean = false,
    val isBuildEnabled: Boolean = false,
    val isPreparingEditor: Boolean = false,
    val isRunningAiOptimization: Boolean = false,
    val isSavingIcon: Boolean = false,
    val editorDraftIcon: SelectedIconInfo? = null,
    val editorDraftOptions: PhotoEditOptions = PhotoEditOptions(),
    val aiPreviewResult: AiIconPreviewResult? = null,
    val aiVariantIndex: Int = 0,
    val editorErrorMessage: String? = null,
    val buildStage: BuildStage = BuildStage.IDLE,
    val buildStageStatusText: String = "",
    val buildFailureReason: BuildFailureReason? = null,
    val buildFailureUserMessage: String? = null,
    val buildTechnicalDetails: String? = null,
    val rebuiltApkSummary: RebuiltApkSummary? = null,
    val signingStage: SigningStage = SigningStage.IDLE,
    val signingStageStatusText: String = "",
    val signingFailureReason: SigningFailureReason? = null,
    val signingFailureUserMessage: String? = null,
    val signingTechnicalDetails: String? = null,
    val isCreatingSigningKey: Boolean = false,
    val signingKeyFingerprintShort: String? = null,
    val signedApkSummary: SignedApkSummary? = null,
    val currentStep: WorkflowStep = WorkflowStep.APK,
    val statusMessage: String? = null,
    val projects: List<ProjectItem> = emptyList(),
    val latestResultPreview: BuildResultInfo? = null
) {
    val selectedApk: ApkMetadata?
        get() = activeProject?.apk

    val selectedIcon: SelectedIconInfo?
        get() = activeProject?.selectedIcon
}

class MainViewModel(
    private val apkManager: ApkManager,
    private val apkAnalyzer: ApkAnalyzer,
    private val imageIconManager: ImageIconManager,
    private val apkBuilder: ApkBuilder,
    private val apkSigner: ApkSigner,
    private val storageManager: StorageManager,
    private val permissionManager: PermissionManager,
    private val safetyUsageManager: SafetyUsageManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var analyzeJob: Job? = null
    private var imageJob: Job? = null
    private var aiJob: Job? = null
    private var buildJob: Job? = null
    private var signingJob: Job? = null
    private var currentBuildHistoryId: String? = null
    private var manualAiVariantCounter: Int = 0

    init {
        refreshSigningKeyStatus()
    }

    fun refreshSigningKeyStatus() {
        viewModelScope.launch {
            val fingerprint = apkSigner.getSigningKeyFingerprintShort()
            _uiState.update { it.copy(signingKeyFingerprintShort = fingerprint) }
        }
    }

    val themePreference: StateFlow<AppThemePreference> = storageManager.themePreference
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppThemePreference.LIGHT
        )

    val outputFolderPath: StateFlow<String> = storageManager.outputFolderPath
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = "Documents/APKIconChanger"
        )

    val hasAcknowledgedKeyWarning: StateFlow<Boolean> = storageManager.hasAcknowledgedKeyWarning
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = false
        )

    val buildHistory: StateFlow<List<BuildHistoryItem>> = storageManager.buildHistory
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val generatedApks: StateFlow<List<GeneratedApkItem>> = storageManager.generatedApks
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    fun onApkUriSelected(uriString: String?) {
        if (uriString.isNullOrBlank()) return

        analyzeJob?.cancel()
        analyzeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzingApk = true,
                    validationStatus = ApkValidationStatus.ANALYZING,
                    validationErrorReason = null,
                    hasConfirmedPermission = false,
                    isContinueEnabled = false,
                    isBuildEnabled = false,
                    editorDraftIcon = null,
                    editorDraftOptions = PhotoEditOptions(),
                    buildStage = BuildStage.IDLE,
                    rebuiltApkSummary = null,
                    signingStage = SigningStage.IDLE,
                    signedApkSummary = null,
                    currentStep = WorkflowStep.APK,
                    statusMessage = null
                )
            }

            when (val outcome = apkAnalyzer.analyzeApk(uriString)) {
                is ApkAnalysisOutcome.Success -> {
                    val project = ApkProject(
                        apk = outcome.metadata,
                        selectedIcon = null,
                        validationStatus = ApkValidationStatus.VALID,
                        isPermissionConfirmed = false,
                        isReadyForBuild = false
                    )
                    _uiState.update {
                        it.copy(
                            activeProject = project,
                            validationStatus = ApkValidationStatus.VALID,
                            validationErrorReason = null,
                            isAnalyzingApk = false,
                            hasConfirmedPermission = false,
                            isContinueEnabled = false,
                            isBuildEnabled = false,
                            currentStep = WorkflowStep.APK
                        )
                    }
                }

                is ApkAnalysisOutcome.Failure -> {
                    _uiState.update {
                        it.copy(
                            activeProject = null,
                            validationStatus = outcome.status,
                            validationErrorReason = outcome.reasonMessage,
                            isAnalyzingApk = false,
                            hasConfirmedPermission = false,
                            isContinueEnabled = false,
                            isBuildEnabled = false,
                            currentStep = WorkflowStep.APK
                        )
                    }
                }
            }
        }
    }

    fun onPermissionConfirmationChanged(checked: Boolean) {
        _uiState.update { state ->
            val updatedProject = state.activeProject?.copy(
                isPermissionConfirmed = checked
            )
            val canContinue = safetyUsageManager.canContinueFromApkAnalysis(
                selectedApk = updatedProject?.apk,
                validationStatus = state.validationStatus,
                hasUserConfirmedPermission = checked
            )
            val canBuild = safetyUsageManager.canBuildModifiedApk(
                selectedApk = updatedProject?.apk,
                selectedIcon = updatedProject?.selectedIcon,
                hasUserConfirmedPermission = checked
            )
            state.copy(
                activeProject = updatedProject,
                hasConfirmedPermission = checked,
                isContinueEnabled = canContinue,
                isBuildEnabled = canBuild
            )
        }
    }

    fun onPhotoUriSelected(
        uriString: String?,
        onEditorReady: () -> Unit
    ) {
        if (uriString.isNullOrBlank()) {
            _uiState.update { it.copy(editorErrorMessage = null) }
            return
        }

        imageJob?.cancel()
        imageJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isPreparingEditor = true,
                    editorErrorMessage = null
                )
            }

                    imageIconManager.inspectSelectedImage(uriString)
                .onSuccess { iconInfo ->
                    _uiState.update { state ->
                        state.copy(
                            isPreparingEditor = false,
                            editorDraftIcon = iconInfo,
                            editorDraftOptions = PhotoEditOptions(),
                            aiPreviewResult = null,
                            aiVariantIndex = 0,
                            isRunningAiOptimization = false,
                            editorErrorMessage = null,
                            currentStep = WorkflowStep.ICON
                        )
                    }
                    onEditorReady()
                }
                .onFailure { throwable ->
                    _uiState.update {
                        it.copy(
                            isPreparingEditor = false,
                            editorErrorMessage = throwable.message
                                ?: ImageIconManagerImpl.USER_ERROR_UNABLE_TO_OPEN_IMAGE
                        )
                    }
                }
        }
    }

    fun openSavedIconInEditor(onEditorReady: () -> Unit) {
        val existingIcon = _uiState.value.activeProject?.selectedIcon ?: return
        _uiState.update {
            it.copy(
                editorDraftIcon = existingIcon,
                editorDraftOptions = existingIcon.editOptions,
                editorErrorMessage = null,
                currentStep = WorkflowStep.ICON
            )
        }
        onEditorReady()
    }

    fun chooseAutomaticAiMode(onPreviewReady: () -> Unit) {
        val state = _uiState.value
        val draftIcon = state.editorDraftIcon ?: return
        val apkMetadata = state.activeProject?.apk

        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRunningAiOptimization = true,
                    editorErrorMessage = null,
                    aiVariantIndex = 0
                )
            }
            imageIconManager.generateAutoAiIcon(
                selectedIcon = draftIcon,
                apkMetadata = apkMetadata,
                variantIndex = 0
            ).onSuccess { result ->
                _uiState.update {
                    it.copy(
                        isRunningAiOptimization = false,
                        aiPreviewResult = result,
                        aiVariantIndex = 0,
                        editorDraftOptions = result.appliedOptions,
                        currentStep = WorkflowStep.PREVIEW
                    )
                }
                onPreviewReady()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isRunningAiOptimization = false,
                        editorErrorMessage = err.message ?: "Automatic AI optimization failed."
                    )
                }
            }
        }
    }

    fun retryAutomaticAiComposition() {
        val state = _uiState.value
        val draftIcon = state.editorDraftIcon ?: return
        val apkMetadata = state.activeProject?.apk
        val nextVariant = state.aiVariantIndex + 1

        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRunningAiOptimization = true,
                    editorErrorMessage = null
                )
            }
            imageIconManager.generateAutoAiIcon(
                selectedIcon = draftIcon,
                apkMetadata = apkMetadata,
                variantIndex = nextVariant
            ).onSuccess { result ->
                _uiState.update {
                    it.copy(
                        isRunningAiOptimization = false,
                        aiPreviewResult = result,
                        aiVariantIndex = nextVariant,
                        editorDraftOptions = result.appliedOptions,
                        currentStep = WorkflowStep.PREVIEW
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isRunningAiOptimization = false,
                        editorErrorMessage = err.message ?: "Unable to generate another composition."
                    )
                }
            }
        }
    }

    fun editAiResultManually(onOpenManualEditor: () -> Unit) {
        val aiOptions = _uiState.value.aiPreviewResult?.appliedOptions ?: PhotoEditOptions()
        _uiState.update {
            it.copy(
                editorDraftOptions = aiOptions.copy(creationMode = IconCreationMode.MANUAL),
                editorErrorMessage = null,
                currentStep = WorkflowStep.ICON
            )
        }
        onOpenManualEditor()
    }

    fun useAiGeneratedIcon(onCompleted: () -> Unit) {
        val aiOptions = _uiState.value.aiPreviewResult?.appliedOptions ?: return
        _uiState.update {
            it.copy(editorDraftOptions = aiOptions.copy(creationMode = IconCreationMode.AUTOMATIC_AI))
        }
        onUseThisIconClicked(onCompleted)
    }

    fun applyAiOptimizeInManual() {
        val state = _uiState.value
        val draftIcon = state.editorDraftIcon ?: return
        val apkMetadata = state.activeProject?.apk
        val variant = manualAiVariantCounter++

        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            _uiState.update { it.copy(isRunningAiOptimization = true, editorErrorMessage = null) }
            imageIconManager.computeAiOptimizedOptions(
                selectedIcon = draftIcon,
                apkMetadata = apkMetadata,
                variantIndex = variant
            ).onSuccess { aiOptions ->
                _uiState.update {
                    it.copy(
                        isRunningAiOptimization = false,
                        editorDraftOptions = aiOptions.copy(creationMode = IconCreationMode.MANUAL),
                        statusMessage = aiOptions.aiStrategySummary ?: "AI optimization applied."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isRunningAiOptimization = false,
                        editorErrorMessage = err.message ?: "AI optimization unavailable for this image."
                    )
                }
            }
        }
    }

    fun onEditorZoomChanged(zoom: Float) {
        updateDraftOptions {
            it.copy(zoomFactor = ImageIconManagerImpl.clampZoom(zoom))
        }
    }

    fun onEditorPositionChanged(offsetXFraction: Float, offsetYFraction: Float) {
        updateDraftOptions {
            it.copy(
                offsetXFraction = ImageIconManagerImpl.clampNormalizedOffset(offsetXFraction),
                offsetYFraction = ImageIconManagerImpl.clampNormalizedOffset(offsetYFraction)
            )
        }
    }

    fun onEditorGestureTransform(zoomDelta: Float, dxFraction: Float, dyFraction: Float) {
        updateDraftOptions { current ->
            val nextZoom = ImageIconManagerImpl.clampZoom(current.zoomFactor * zoomDelta)
            val nextX = ImageIconManagerImpl.clampNormalizedOffset(current.offsetXFraction + dxFraction)
            val nextY = ImageIconManagerImpl.clampNormalizedOffset(current.offsetYFraction + dyFraction)
            current.copy(
                zoomFactor = nextZoom,
                offsetXFraction = nextX,
                offsetYFraction = nextY
            )
        }
    }

    fun onEditorRotateLeft() {
        updateDraftOptions { current ->
            current.copy(
                rotationDegrees = ImageIconManagerImpl.normalizeRotation(current.rotationDegrees - 90)
            )
        }
    }

    fun onEditorRotateRight() {
        updateDraftOptions { current ->
            current.copy(
                rotationDegrees = ImageIconManagerImpl.normalizeRotation(current.rotationDegrees + 90)
            )
        }
    }

    fun onEditorResetRotation() {
        updateDraftOptions { it.copy(rotationDegrees = 0) }
    }

    fun onEditorBackgroundSelected(option: IconBackgroundOption) {
        updateDraftOptions { it.copy(backgroundOption = option) }
    }

    fun onEditorCustomBackgroundHexSelected(hex: String) {
        updateDraftOptions {
            it.copy(
                backgroundOption = IconBackgroundOption.CUSTOM,
                customBackgroundHex = hex
            )
        }
    }

    fun onEditorGradientColorsChanged(startHex: String, endHex: String) {
        updateDraftOptions {
            it.copy(
                backgroundOption = IconBackgroundOption.GRADIENT,
                gradientStartHex = startHex,
                gradientEndHex = endHex
            )
        }
    }

    fun onEditorBlurIntensityChanged(intensity: Float) {
        updateDraftOptions {
            it.copy(blurIntensity = intensity.coerceIn(0f, 1f))
        }
    }

    fun onEditorAdjustmentsChanged(
        brightness: Float? = null,
        contrast: Float? = null,
        saturation: Float? = null,
        sharpness: Float? = null
    ) {
        updateDraftOptions { current ->
            current.copy(
                brightness = (brightness ?: current.brightness).coerceIn(-0.5f, 0.5f),
                contrast = (contrast ?: current.contrast).coerceIn(0.5f, 1.8f),
                saturation = (saturation ?: current.saturation).coerceIn(0f, 2.0f),
                sharpness = (sharpness ?: current.sharpness).coerceIn(0f, 1.0f)
            )
        }
    }

    fun onEditorShapeSelected(option: IconShapeOption) {
        updateDraftOptions { it.copy(shapeOption = option) }
    }

    fun onEditorResetAll() {
        _uiState.update {
            it.copy(
                editorDraftOptions = PhotoEditOptions(),
                editorErrorMessage = null
            )
        }
    }

    fun onUseThisIconClicked(onCompleted: () -> Unit) {
        val state = _uiState.value
        val draftIcon = state.editorDraftIcon ?: return
        val draftOptions = state.editorDraftOptions

        imageJob?.cancel()
        imageJob = viewModelScope.launch {
            _uiState.update {
                it.copy(isSavingIcon = true, editorErrorMessage = null)
            }

            imageIconManager.renderAndSaveFinalIcon(draftIcon, draftOptions)
                .onSuccess { processed ->
                    _uiState.update { current ->
                        val updatedIcon = draftIcon.copy(
                            processedIconPath = processed.processedIconPath,
                            processedSizePx = processed.sizePx,
                            editOptions = processed.appliedOptions
                        )
                        val updatedProject = current.activeProject?.copy(
                            selectedIcon = updatedIcon
                        )
                        val canBuild = safetyUsageManager.canBuildModifiedApk(
                            selectedApk = updatedProject?.apk,
                            selectedIcon = updatedIcon,
                            hasUserConfirmedPermission = current.hasConfirmedPermission
                        )
                        current.copy(
                            activeProject = updatedProject?.copy(isReadyForBuild = canBuild),
                            isSavingIcon = false,
                            isBuildEnabled = canBuild,
                            currentStep = if (canBuild) WorkflowStep.BUILD else WorkflowStep.PREVIEW,
                            statusMessage = "Custom app icon saved (${processed.sizePx}×${processed.sizePx}px)."
                        )
                    }
                    onCompleted()
                }
                .onFailure { throwable ->
                    _uiState.update {
                        it.copy(
                            isSavingIcon = false,
                            editorErrorMessage = throwable.message ?: "Failed to generate icon."
                        )
                    }
                }
        }
    }

    fun startApkRebuild(onNavigateToBuildScreen: () -> Unit) {
        val state = _uiState.value
        val project = state.activeProject ?: return
        val icon = project.selectedIcon ?: return
        val canBuild = safetyUsageManager.canBuildModifiedApk(
            selectedApk = project.apk,
            selectedIcon = icon,
            hasUserConfirmedPermission = state.hasConfirmedPermission
        )
        if (!canBuild) return

        onNavigateToBuildScreen()
        runBuildPipeline(project.apk, icon)
    }

    fun retryApkRebuild() {
        val state = _uiState.value
        val project = state.activeProject ?: return
        val icon = project.selectedIcon ?: return
        if (!state.hasConfirmedPermission) return
        runBuildPipeline(project.apk, icon)
    }

    private fun runBuildPipeline(apk: ApkMetadata, icon: SelectedIconInfo) {
        buildJob?.cancel()
        currentBuildHistoryId = UUID.randomUUID().toString()
        buildJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    buildStage = BuildStage.PREPARING_APK,
                    buildStageStatusText = "Preparing APK…",
                    buildFailureReason = null,
                    buildFailureUserMessage = null,
                    buildTechnicalDetails = null,
                    rebuiltApkSummary = null,
                    signingStage = SigningStage.IDLE,
                    signedApkSummary = null,
                    currentStep = WorkflowStep.BUILD
                )
            }

            apkBuilder.buildModifiedApk(apk, icon).collect { progress ->
                when (progress) {
                    is BuildProgress.StageUpdate -> {
                        _uiState.update {
                            it.copy(
                                buildStage = progress.stage,
                                buildStageStatusText = progress.statusText
                            )
                        }
                    }

                    is BuildProgress.Completed -> {
                        val summary = progress.summary
                        val resultInfo = BuildResultInfo(
                            appName = summary.appName,
                            packageName = summary.packageName,
                            versionName = summary.versionName,
                            originalIconPath = summary.originalIconPath ?: apk.extractedIconPath,
                            iconUriString = summary.processedIconPath ?: icon.uriString,
                            shapeOption = icon.editOptions.shapeOption,
                            backgroundOption = icon.editOptions.backgroundOption,
                            apkSizeFormatted = summary.outputSizeFormatted,
                            outputLocation = summary.outputApkPath,
                            outputFileName = summary.outputFileName,
                            iconConsistencyWarning = summary.iconConsistencyWarning,
                            isSigned = false,
                            isVerified = false
                        )

                        _uiState.update {
                            it.copy(
                                buildStage = BuildStage.COMPLETED,
                                buildStageStatusText = "APK Ready for Signing",
                                rebuiltApkSummary = summary,
                                latestResultPreview = resultInfo,
                                currentStep = WorkflowStep.BUILD
                            )
                        }
                    }

                    is BuildProgress.Failed -> {
                        _uiState.update {
                            it.copy(
                                buildStage = BuildStage.FAILED,
                                buildFailureReason = progress.reason,
                                buildFailureUserMessage = progress.userMessage,
                                buildTechnicalDetails = progress.technicalDetails
                            )
                        }

                        storageManager.saveBuildHistoryRecord(
                            BuildHistoryItem(
                                id = currentBuildHistoryId ?: UUID.randomUUID().toString(),
                                appName = apk.appName ?: apk.fileName,
                                packageName = apk.packageName.orEmpty(),
                                originalIconPath = apk.extractedIconPath,
                                newIconPath = icon.processedIconPath,
                                outputApkName = "",
                                apkSizeFormatted = apk.formattedSize,
                                timestampFormatted = formatTimestampNow(),
                                outputLocation = "",
                                buildStatus = "Failed",
                                technicalDetails = progress.technicalDetails ?: progress.userMessage
                            )
                        )
                    }
                }
            }
        }
    }

    fun prepareAndStartSigning(onNavigateToSigningScreen: () -> Unit) {
        val rebuilt = _uiState.value.rebuiltApkSummary ?: return
        onNavigateToSigningScreen()

        viewModelScope.launch {
            val hasKey = apkSigner.hasSigningKey()
            val warningAcked = storageManager.hasAcknowledgedKeyWarning.first()

            when {
                !hasKey -> {
                    _uiState.update {
                        it.copy(
                            signingStage = SigningStage.NEEDS_KEY_CREATION,
                            signingStageStatusText = "Create Signing Key",
                            signingFailureReason = null,
                            signingFailureUserMessage = null,
                            signingTechnicalDetails = null,
                            signedApkSummary = null
                        )
                    }
                }
                !warningAcked -> {
                    _uiState.update {
                        it.copy(
                            signingStage = SigningStage.NEEDS_KEY_WARNING,
                            signingStageStatusText = "Important Key Notice",
                            signingFailureReason = null,
                            signingFailureUserMessage = null,
                            signingTechnicalDetails = null,
                            signedApkSummary = null
                        )
                    }
                }
                else -> {
                    runSigningPipeline(rebuilt)
                }
            }
        }
    }

    fun onCreateSigningKeyConfirmed() {
        val rebuilt = _uiState.value.rebuiltApkSummary ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isCreatingSigningKey = true,
                    signingFailureReason = null,
                    signingFailureUserMessage = null,
                    signingTechnicalDetails = null
                )
            }

            apkSigner.createSigningKey()
                .onSuccess {
                    val warningAcked = storageManager.hasAcknowledgedKeyWarning.first()
                    val fingerprint = apkSigner.getSigningKeyFingerprintShort()
                    _uiState.update {
                        it.copy(
                            isCreatingSigningKey = false,
                            signingKeyFingerprintShort = fingerprint
                        )
                    }
                    if (!warningAcked) {
                        _uiState.update {
                            it.copy(
                                signingStage = SigningStage.NEEDS_KEY_WARNING,
                                signingStageStatusText = "Important Key Notice"
                            )
                        }
                    } else {
                        runSigningPipeline(rebuilt)
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isCreatingSigningKey = false,
                            signingStage = SigningStage.FAILED,
                            signingFailureReason = SigningFailureReason.KEY_CREATION_FAILED,
                            signingFailureUserMessage = "Unable to create local signing key.",
                            signingTechnicalDetails = "${err::class.java.simpleName}: ${err.message}"
                        )
                    }
                }
        }
    }

    fun onSigningKeyWarningAccepted() {
        val rebuilt = _uiState.value.rebuiltApkSummary ?: return
        viewModelScope.launch {
            storageManager.setKeyWarningAcknowledged(true)
            runSigningPipeline(rebuilt)
        }
    }

    fun retrySigning() {
        val rebuilt = _uiState.value.rebuiltApkSummary ?: return
        viewModelScope.launch {
            if (!apkSigner.hasSigningKey()) {
                _uiState.update { it.copy(signingStage = SigningStage.NEEDS_KEY_CREATION) }
                return@launch
            }
            if (!storageManager.hasAcknowledgedKeyWarning.first()) {
                _uiState.update { it.copy(signingStage = SigningStage.NEEDS_KEY_WARNING) }
                return@launch
            }
            runSigningPipeline(rebuilt)
        }
    }

    private fun runSigningPipeline(rebuilt: RebuiltApkSummary) {
        signingJob?.cancel()
        val projectApk = _uiState.value.activeProject?.apk
        val projectIcon = _uiState.value.activeProject?.selectedIcon
        val shapeOption = projectIcon?.editOptions?.shapeOption ?: IconShapeOption.ROUNDED_SQUARE
        val backgroundOption = projectIcon?.editOptions?.backgroundOption ?: IconBackgroundOption.ORIGINAL

        signingJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    signingStage = SigningStage.SIGNING,
                    signingStageStatusText = "Signing APK…",
                    signingFailureReason = null,
                    signingFailureUserMessage = null,
                    signingTechnicalDetails = null,
                    signedApkSummary = null,
                    currentStep = WorkflowStep.BUILD
                )
            }

            apkSigner.signAndVerifyApk(rebuilt).collect { progress ->
                when (progress) {
                    is SigningProgress.StageUpdate -> {
                        _uiState.update {
                            it.copy(
                                signingStage = progress.stage,
                                signingStageStatusText = progress.statusText
                            )
                        }
                    }

                    is SigningProgress.Completed -> {
                        val summary = progress.summary
                        val resultInfo = BuildResultInfo(
                            appName = summary.appName,
                            packageName = summary.packageName,
                            versionName = summary.versionName,
                            originalIconPath = summary.originalIconPath ?: projectApk?.extractedIconPath,
                            iconUriString = summary.processedIconPath,
                            shapeOption = shapeOption,
                            backgroundOption = backgroundOption,
                            apkSizeFormatted = summary.outputSizeFormatted,
                            outputLocation = summary.outputApkPath,
                            outputFileName = summary.outputFileName,
                            iconConsistencyWarning = summary.iconConsistencyWarning,
                            isSigned = true,
                            isVerified = true
                        )

                        _uiState.update {
                            it.copy(
                                signingStage = SigningStage.COMPLETED,
                                signingStageStatusText = "APK Ready",
                                signingKeyFingerprintShort = summary.certificateFingerprintShort,
                                signedApkSummary = summary,
                                latestResultPreview = resultInfo,
                                currentStep = WorkflowStep.EXPORT
                            )
                        }

                        val timestamp = formatTimestampNow()
                        val historyId = currentBuildHistoryId ?: UUID.randomUUID().toString()
                        storageManager.saveBuildHistoryRecord(
                            BuildHistoryItem(
                                id = historyId,
                                appName = summary.appName,
                                packageName = summary.packageName,
                                originalIconPath = summary.originalIconPath ?: projectApk?.extractedIconPath,
                                newIconPath = summary.processedIconPath,
                                outputApkName = summary.outputFileName,
                                apkSizeFormatted = summary.outputSizeFormatted,
                                timestampFormatted = timestamp,
                                outputLocation = summary.outputApkPath,
                                buildStatus = "Completed",
                                technicalDetails = summary.iconConsistencyWarning
                            )
                        )

                        storageManager.saveGeneratedApkRecord(
                            GeneratedApkItem(
                                id = UUID.randomUUID().toString(),
                                appName = summary.appName,
                                packageName = summary.packageName,
                                versionName = summary.versionName,
                                iconPath = summary.processedIconPath,
                                originalIconPath = summary.originalIconPath ?: projectApk?.extractedIconPath,
                                outputApkPath = summary.outputApkPath,
                                outputFileName = summary.outputFileName,
                                apkSizeBytes = summary.outputSizeBytes,
                                apkSizeFormatted = summary.outputSizeFormatted,
                                createdAtFormatted = timestamp,
                                statusLabel = "Signed • Verified",
                                isSigned = true,
                                isVerified = true
                            )
                        )
                    }

                    is SigningProgress.Failed -> {
                        _uiState.update {
                            it.copy(
                                signingStage = SigningStage.FAILED,
                                signingFailureReason = progress.reason,
                                signingFailureUserMessage = progress.userMessage,
                                signingTechnicalDetails = progress.technicalDetails
                            )
                        }

                        val historyId = currentBuildHistoryId ?: UUID.randomUUID().toString()
                        storageManager.saveBuildHistoryRecord(
                            BuildHistoryItem(
                                id = historyId,
                                appName = rebuilt.appName,
                                packageName = rebuilt.packageName,
                                originalIconPath = projectApk?.extractedIconPath,
                                newIconPath = rebuilt.processedIconPath,
                                outputApkName = rebuilt.outputFileName,
                                apkSizeFormatted = rebuilt.outputSizeFormatted,
                                timestampFormatted = formatTimestampNow(),
                                outputLocation = rebuilt.outputApkPath,
                                buildStatus = "Failed",
                                technicalDetails = progress.technicalDetails ?: progress.userMessage
                            )
                        )
                    }
                }
            }
        }
    }

    fun onExportApkToUri(sourceApkPath: String, destinationUriString: String) {
        viewModelScope.launch {
            storageManager.exportApkToDocumentUri(sourceApkPath, destinationUriString)
                .onSuccess {
                    _uiState.update {
                        it.copy(statusMessage = "APK saved successfully.")
                    }
                }
                .onFailure {
                    _uiState.update {
                        it.copy(statusMessage = "Unable to save APK")
                    }
                }
        }
    }

    fun verifyApkBeforeInstall(apkPath: String, onVerified: () -> Unit) {
        viewModelScope.launch {
            apkSigner.verifyApkReadyForInstallation(apkPath)
                .onSuccess { onVerified() }
                .onFailure {
                    _uiState.update {
                        it.copy(statusMessage = "APK is not ready for installation.")
                    }
                }
        }
    }

    fun openGeneratedApkResult(item: GeneratedApkItem, onNavigateToResult: () -> Unit) {
        val resultInfo = BuildResultInfo(
            appName = item.appName,
            packageName = item.packageName,
            versionName = item.versionName,
            originalIconPath = item.originalIconPath,
            iconUriString = item.iconPath,
            shapeOption = IconShapeOption.ROUNDED_SQUARE,
            backgroundOption = IconBackgroundOption.ORIGINAL,
            apkSizeFormatted = item.apkSizeFormatted,
            outputLocation = item.outputApkPath,
            outputFileName = item.outputFileName,
            isSigned = item.isSigned,
            isVerified = item.isVerified
        )
        _uiState.update { it.copy(latestResultPreview = resultInfo) }
        onNavigateToResult()
    }

    fun deleteGeneratedApk(id: String) {
        viewModelScope.launch {
            storageManager.deleteGeneratedApk(id)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Generated APK deleted.") }
                }
                .onFailure {
                    _uiState.update { it.copy(statusMessage = "Unable to delete generated APK.") }
                }
        }
    }

    fun showStatusMessage(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    fun resetErrorState() {
        _uiState.update {
            it.copy(
                validationStatus = if (it.activeProject != null) {
                    ApkValidationStatus.VALID
                } else {
                    ApkValidationStatus.IDLE
                },
                validationErrorReason = null,
                isAnalyzingApk = false,
                editorErrorMessage = null
            )
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null, editorErrorMessage = null) }
    }

    fun setThemePreference(preference: AppThemePreference) {
        viewModelScope.launch {
            storageManager.setThemePreference(preference)
        }
    }

    fun setOutputFolderPath(path: String) {
        viewModelScope.launch {
            storageManager.setOutputFolderPath(path)
        }
    }

    fun onClearTemporaryFilesClicked() {
        viewModelScope.launch {
            storageManager.clearTemporaryFiles()
            _uiState.update {
                it.copy(statusMessage = "Temporary files cleared.")
            }
        }
    }

    fun onClearHistoryClicked() {
        viewModelScope.launch {
            storageManager.clearBuildHistory()
            _uiState.update {
                it.copy(statusMessage = "Build history cleared.")
            }
        }
    }

    private fun updateDraftOptions(transform: (PhotoEditOptions) -> PhotoEditOptions) {
        _uiState.update { state ->
            state.copy(editorDraftOptions = transform(state.editorDraftOptions))
        }
    }

    private fun formatTimestampNow(): String {
        return SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.getDefault()).format(Date())
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(
                apkManager = container.apkManager,
                apkAnalyzer = container.apkAnalyzer,
                imageIconManager = container.imageIconManager,
                apkBuilder = container.apkBuilder,
                apkSigner = container.apkSigner,
                storageManager = container.storageManager,
                permissionManager = container.permissionManager,
                safetyUsageManager = container.safetyUsageManager
            ) as T
        }
    }
}

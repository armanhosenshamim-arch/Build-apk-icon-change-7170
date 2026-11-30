package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.BuildFailureReason
import com.example.domain.model.BuildStage
import com.example.ui.state.MainUiState
import com.example.ui.theme.MonoCodeStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuildApkScreen(
    uiState: MainUiState,
    onRetryClick: () -> Unit,
    onContinueToSigningSummaryClick: () -> Unit,
    onBackToProjectClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isBuilding = uiState.buildStage in setOf(
        BuildStage.PREPARING_APK,
        BuildStage.REPLACING_ICON,
        BuildStage.REBUILDING_APK,
        BuildStage.VERIFYING_APK
    )

    BackHandler(enabled = !isBuilding, onBack = onBackToProjectClick)

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.build_screen_title),
                    style = MaterialTheme.typography.titleMedium
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = { if (!isBuilding) onBackToProjectClick() },
                    enabled = !isBuilding,
                    modifier = Modifier.testTag("build_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.error_back)
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            )
        )

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (uiState.buildStage == BuildStage.FAILED) {
                    BuildFailureCard(
                        reason = uiState.buildFailureReason,
                        userMessage = uiState.buildFailureUserMessage,
                        technicalDetails = uiState.buildTechnicalDetails,
                        onTryAgain = onRetryClick,
                        onBackToProject = onBackToProjectClick
                    )
                } else {
                    BuildProgressCard(
                        stage = uiState.buildStage,
                        statusText = uiState.buildStageStatusText
                    )

                    if (uiState.buildStage == BuildStage.COMPLETED && uiState.rebuiltApkSummary != null) {
                        val summary = uiState.rebuiltApkSummary
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("build_ready_for_signing_card"),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                            ),
                            shadowElevation = 2.dp
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.tertiaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.build_ready_for_signing),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                BuildSummaryRow("Output File", summary.outputFileName, mono = true)
                                BuildSummaryRow("Package", summary.packageName, mono = true)
                                BuildSummaryRow("APK Size", summary.outputSizeFormatted, mono = true)
                                BuildSummaryRow(
                                    "Icon Entries Updated",
                                    "${summary.replacedEntryCount} (${if (summary.adaptiveIconPreserved) "Adaptive + Fallback" else "Launcher"})",
                                    mono = false
                                )

                                Text(
                                    text = stringResource(R.string.build_signing_notice),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Button(
                                    onClick = onContinueToSigningSummaryClick,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("build_continue_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.build_continue_button),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BuildProgressCard(
    stage: BuildStage,
    statusText: String
) {
    val activeStepIndex = when (stage) {
        BuildStage.IDLE, BuildStage.PREPARING_APK -> 2
        BuildStage.REPLACING_ICON -> 2
        BuildStage.REBUILDING_APK -> 3
        BuildStage.VERIFYING_APK -> 4
        BuildStage.COMPLETED -> 5
        BuildStage.FAILED -> 2
    }

    val progressFraction = when (stage) {
        BuildStage.IDLE -> 0.25f
        BuildStage.PREPARING_APK -> 0.35f
        BuildStage.REPLACING_ICON -> 0.55f
        BuildStage.REBUILDING_APK -> 0.78f
        BuildStage.VERIFYING_APK -> 0.92f
        BuildStage.COMPLETED -> 1.0f
        BuildStage.FAILED -> 0f
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("build_progress_card"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.build_screen_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (statusText.isNotBlank()) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (stage == BuildStage.COMPLETED) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                }
            }

            LinearProgressIndicator(
                progress = { progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            val stages = listOf(
                stringResource(R.string.build_stage_apk_analyzed),
                stringResource(R.string.build_stage_icon_prepared),
                stringResource(R.string.build_stage_replacing_icon),
                stringResource(R.string.build_stage_rebuilding_apk),
                stringResource(R.string.build_stage_verifying_output)
            )

            stages.forEachIndexed { index, label ->
                val state = when {
                    index < activeStepIndex -> StageRowState.DONE
                    index == activeStepIndex && stage != BuildStage.COMPLETED -> StageRowState.ACTIVE
                    else -> StageRowState.PENDING
                }
                BuildStageRow(label = label, state = state)
            }
        }
    }
}

private enum class StageRowState { DONE, ACTIVE, PENDING }

@Composable
private fun BuildStageRow(
    label: String,
    state: StageRowState
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when (state) {
            StageRowState.DONE -> {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = "$label completed",
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(20.dp)
                )
            }
            StageRowState.ACTIVE -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.5.dp
                )
            }
            StageRowState.PENDING -> {
                Icon(
                    imageVector = Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = "$label pending",
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = when (state) {
                StageRowState.DONE -> MaterialTheme.colorScheme.onSurface
                StageRowState.ACTIVE -> MaterialTheme.colorScheme.primary
                StageRowState.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}

@Composable
private fun BuildFailureCard(
    reason: BuildFailureReason?,
    userMessage: String?,
    technicalDetails: String?,
    onTryAgain: () -> Unit,
    onBackToProject: () -> Unit
) {
    var showDetails by remember { mutableStateOf(false) }

    val isUnsupportedIcon = reason == BuildFailureReason.UNSUPPORTED_ICON_STRUCTURE
    val title = if (isUnsupportedIcon) {
        stringResource(R.string.unsupported_icon_structure_title)
    } else {
        stringResource(R.string.build_failed_title)
    }
    val message = userMessage ?: if (isUnsupportedIcon) {
        stringResource(R.string.unsupported_icon_structure_message)
    } else {
        "APK could not be rebuilt cleanly."
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("build_failure_card"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.errorContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(30.dp)
                )
            }

            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            if (!technicalDetails.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showDetails = !showDetails }
                        .testTag("build_technical_details_toggle"),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.build_technical_details),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Icon(
                                imageVector = if (showDetails) {
                                    Icons.Filled.ExpandLess
                                } else {
                                    Icons.Filled.ExpandMore
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        AnimatedVisibility(visible = showDetails) {
                            Text(
                                text = technicalDetails,
                                style = MonoCodeStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Button(
                onClick = onTryAgain,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("build_try_again_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.error_try_again))
            }

            OutlinedButton(
                onClick = onBackToProject,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("build_back_to_project_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.build_back_to_project))
            }
        }
    }
}

@Composable
private fun BuildSummaryRow(label: String, value: String, mono: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = if (mono) MonoCodeStyle else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

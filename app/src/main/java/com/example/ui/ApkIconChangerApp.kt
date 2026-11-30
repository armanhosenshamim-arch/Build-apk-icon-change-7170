package com.example.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.navigation.AppRoutes
import com.example.ui.navigation.BottomNavDestination
import com.example.ui.screens.AiIconPreviewScreen
import com.example.ui.screens.ApkAnalysisScreen
import com.example.ui.screens.BuildApkScreen
import com.example.ui.screens.ChooseIconModeScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.IconEditorScreen
import com.example.ui.screens.ProjectsScreen
import com.example.ui.screens.ResultScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SigningScreen
import com.example.ui.state.MainViewModel

@Composable
fun ApkIconChangerApp(
    viewModel: MainViewModel
) {
    val navController = rememberNavController()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val outputFolderPath by viewModel.outputFolderPath.collectAsStateWithLifecycle()
    val themePreference by viewModel.themePreference.collectAsStateWithLifecycle()
    val buildHistory by viewModel.buildHistory.collectAsStateWithLifecycle()
    val generatedApks by viewModel.generatedApks.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: AppRoutes.HOME
    val showNavigationChrome = currentRoute !in setOf(
        AppRoutes.RESULT,
        AppRoutes.APK_ANALYSIS,
        AppRoutes.CHOOSE_ICON_MODE,
        AppRoutes.AI_ICON_PREVIEW,
        AppRoutes.ICON_EDITOR,
        AppRoutes.BUILD_APK,
        AppRoutes.SIGNING
    )

    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage
        if (message != null) {
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short
            )
            viewModel.clearStatusMessage()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (showNavigationChrome && !useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        BottomNavDestination.entries.forEach { destination ->
                            val selected = currentRoute == destination.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(destination.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                                        contentDescription = destination.label
                                    )
                                },
                                label = { Text(destination.label) },
                                modifier = Modifier.testTag("nav_${destination.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showNavigationChrome && useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        BottomNavDestination.entries.forEach { destination ->
                            val selected = currentRoute == destination.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(destination.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                                        contentDescription = destination.label
                                    )
                                },
                                label = { Text(destination.label) },
                                modifier = Modifier.testTag("rail_${destination.route}")
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = AppRoutes.HOME,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(AppRoutes.HOME) {
                        HomeScreen(
                            uiState = uiState,
                            onApkSelected = viewModel::onApkUriSelected,
                            onPhotoSelected = { uri ->
                                viewModel.onPhotoUriSelected(uri) {
                                    navController.navigate(AppRoutes.CHOOSE_ICON_MODE) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onEditExistingIcon = {
                                viewModel.openSavedIconInEditor {
                                    navController.navigate(AppRoutes.ICON_EDITOR) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onOpenAnalyzedApk = {
                                navController.navigate(AppRoutes.APK_ANALYSIS) {
                                    launchSingleTop = true
                                }
                            },
                            onBuildNewApkClicked = {
                                viewModel.startApkRebuild {
                                    navController.navigate(AppRoutes.BUILD_APK) {
                                        launchSingleTop = true
                                    }
                                }
                            }
                        )
                    }

                    composable(AppRoutes.APK_ANALYSIS) {
                        ApkAnalysisScreen(
                            uiState = uiState,
                            onApkSelected = viewModel::onApkUriSelected,
                            onPhotoSelected = { uri ->
                                viewModel.onPhotoUriSelected(uri) {
                                    navController.navigate(AppRoutes.CHOOSE_ICON_MODE) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onEditExistingIcon = {
                                viewModel.openSavedIconInEditor {
                                    navController.navigate(AppRoutes.ICON_EDITOR) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onPermissionConfirmationChanged = viewModel::onPermissionConfirmationChanged,
                            onBuildNewApkClicked = {
                                viewModel.startApkRebuild {
                                    navController.navigate(AppRoutes.BUILD_APK) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onBackClick = {
                                viewModel.resetErrorState()
                                navController.popBackStack(AppRoutes.HOME, inclusive = false)
                            }
                        )
                    }

                    composable(AppRoutes.CHOOSE_ICON_MODE) {
                        ChooseIconModeScreen(
                            apk = uiState.selectedApk,
                            draftIcon = uiState.editorDraftIcon,
                            isRunningAiOptimization = uiState.isRunningAiOptimization,
                            errorMessage = uiState.editorErrorMessage,
                            onAutomaticAiClick = {
                                viewModel.chooseAutomaticAiMode {
                                    navController.navigate(AppRoutes.AI_ICON_PREVIEW) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onManualClick = {
                                navController.navigate(AppRoutes.ICON_EDITOR) {
                                    launchSingleTop = true
                                }
                            },
                            onBackClick = {
                                navController.popBackStack()
                            }
                        )
                    }

                    composable(AppRoutes.AI_ICON_PREVIEW) {
                        AiIconPreviewScreen(
                            apk = uiState.selectedApk,
                            aiPreviewResult = uiState.aiPreviewResult,
                            isRunningAiOptimization = uiState.isRunningAiOptimization,
                            isSavingIcon = uiState.isSavingIcon,
                            errorMessage = uiState.editorErrorMessage,
                            onUseThisIconClick = {
                                viewModel.useAiGeneratedIcon {
                                    val poppedToAnalysis = navController.popBackStack(
                                        AppRoutes.APK_ANALYSIS,
                                        inclusive = false
                                    )
                                    if (!poppedToAnalysis) {
                                        navController.navigate(AppRoutes.APK_ANALYSIS) {
                                            launchSingleTop = true
                                        }
                                    }
                                }
                            },
                            onTryAgainClick = viewModel::retryAutomaticAiComposition,
                            onEditManuallyClick = {
                                viewModel.editAiResultManually {
                                    navController.navigate(AppRoutes.ICON_EDITOR) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onBackClick = {
                                navController.popBackStack()
                            }
                        )
                    }

                    composable(AppRoutes.BUILD_APK) {
                        BuildApkScreen(
                            uiState = uiState,
                            onRetryClick = viewModel::retryApkRebuild,
                            onContinueToSigningSummaryClick = {
                                viewModel.prepareAndStartSigning {
                                    navController.navigate(AppRoutes.SIGNING) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onBackToProjectClick = {
                                navController.popBackStack()
                            }
                        )
                    }

                    composable(AppRoutes.SIGNING) {
                        SigningScreen(
                            uiState = uiState,
                            onCreateKeyClick = viewModel::onCreateSigningKeyConfirmed,
                            onWarningUnderstoodClick = viewModel::onSigningKeyWarningAccepted,
                            onRetrySigningClick = viewModel::retrySigning,
                            onSigningCompletedNavigateToResult = {
                                navController.navigate(AppRoutes.RESULT) {
                                    popUpTo(AppRoutes.BUILD_APK) {
                                        inclusive = true
                                    }
                                    launchSingleTop = true
                                }
                            },
                            onCancelOrBackClick = {
                                navController.popBackStack()
                            }
                        )
                    }

                    composable(AppRoutes.ICON_EDITOR) {
                        IconEditorScreen(
                            apk = uiState.selectedApk,
                            draftIcon = uiState.editorDraftIcon,
                            editOptions = uiState.editorDraftOptions,
                            isRunningAiOptimization = uiState.isRunningAiOptimization,
                            isSavingIcon = uiState.isSavingIcon,
                            errorMessage = uiState.editorErrorMessage,
                            onAiOptimizeClick = viewModel::applyAiOptimizeInManual,
                            onGestureTransform = viewModel::onEditorGestureTransform,
                            onZoomChanged = viewModel::onEditorZoomChanged,
                            onPositionChanged = viewModel::onEditorPositionChanged,
                            onRotateLeft = viewModel::onEditorRotateLeft,
                            onRotateRight = viewModel::onEditorRotateRight,
                            onResetRotation = viewModel::onEditorResetRotation,
                            onBackgroundSelected = viewModel::onEditorBackgroundSelected,
                            onCustomColorSelected = viewModel::onEditorCustomBackgroundHexSelected,
                            onGradientColorsChanged = viewModel::onEditorGradientColorsChanged,
                            onBlurIntensityChanged = viewModel::onEditorBlurIntensityChanged,
                            onShapeSelected = viewModel::onEditorShapeSelected,
                            onAdjustmentsChanged = viewModel::onEditorAdjustmentsChanged,
                            onResetAll = viewModel::onEditorResetAll,
                            onUseThisIconClick = {
                                viewModel.onUseThisIconClicked {
                                    val poppedToAnalysis = navController.popBackStack(
                                        AppRoutes.APK_ANALYSIS,
                                        inclusive = false
                                    )
                                    if (!poppedToAnalysis) {
                                        navController.navigate(AppRoutes.APK_ANALYSIS) {
                                            launchSingleTop = true
                                        }
                                    }
                                }
                            },
                            onBackClick = {
                                navController.popBackStack()
                            }
                        )
                    }

                    composable(AppRoutes.PROJECTS) {
                        ProjectsScreen(
                            generatedApks = generatedApks,
                            onOpenApkResult = { item ->
                                viewModel.openGeneratedApkResult(item) {
                                    navController.navigate(AppRoutes.RESULT) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onVerifyBeforeInstall = viewModel::verifyApkBeforeInstall,
                            onExportApkToUri = viewModel::onExportApkToUri,
                            onDeleteApk = viewModel::deleteGeneratedApk,
                            onShowStatusMessage = viewModel::showStatusMessage
                        )
                    }

                    composable(AppRoutes.HISTORY) {
                        HistoryScreen(buildHistory = buildHistory)
                    }

                    composable(AppRoutes.SETTINGS) {
                        SettingsScreen(
                            outputFolderPath = outputFolderPath,
                            themePreference = themePreference,
                            signingKeyFingerprintShort = uiState.signingKeyFingerprintShort,
                            onOutputFolderChanged = viewModel::setOutputFolderPath,
                            onThemeChanged = viewModel::setThemePreference,
                            onClearTemporaryFilesClicked = viewModel::onClearTemporaryFilesClicked,
                            onClearHistoryClicked = viewModel::onClearHistoryClicked
                        )
                    }

                    composable(AppRoutes.RESULT) {
                        ResultScreen(
                            resultInfo = uiState.latestResultPreview,
                            onVerifyBeforeInstall = viewModel::verifyApkBeforeInstall,
                            onExportApkToUri = viewModel::onExportApkToUri,
                            onShowStatusMessage = viewModel::showStatusMessage,
                            onDoneClick = {
                                navController.popBackStack(AppRoutes.HOME, inclusive = false)
                            }
                        )
                    }
                }
            }
        }
    }
}

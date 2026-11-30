package com.example.di

import android.content.Context
import com.example.data.analyzer.ApkAnalyzerImpl
import com.example.data.apk.ApkManagerImpl
import com.example.data.builder.ApkBuilderImpl
import com.example.data.icon.ImageIconManagerImpl
import com.example.data.permission.PermissionManagerImpl
import com.example.data.safety.SafetyUsageManagerImpl
import com.example.data.signer.AndroidKeyStoreSigningKeyManager
import com.example.data.signer.ApkSignerImpl
import com.example.data.signer.SigningKeyProvider
import com.example.data.storage.StorageManagerImpl
import com.example.domain.analyzer.ApkAnalyzer
import com.example.domain.apk.ApkManager
import com.example.domain.builder.ApkBuilder
import com.example.domain.icon.ImageIconManager
import com.example.domain.permission.PermissionManager
import com.example.domain.safety.SafetyUsageManager
import com.example.domain.signer.ApkSigner
import com.example.domain.storage.StorageManager
import com.example.worker.ApkProcessingTaskRunner
import com.example.worker.DefaultApkProcessingTaskRunner

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val taskRunner: ApkProcessingTaskRunner = DefaultApkProcessingTaskRunner()
    val storageManager: StorageManager = StorageManagerImpl(appContext, taskRunner)
    val apkManager: ApkManager = ApkManagerImpl(storageManager)
    val apkAnalyzer: ApkAnalyzer = ApkAnalyzerImpl(appContext, storageManager, taskRunner)
    val imageIconManager: ImageIconManager = ImageIconManagerImpl(appContext, storageManager, taskRunner)
    val apkBuilder: ApkBuilder = ApkBuilderImpl(appContext, storageManager, taskRunner)
    val signingKeyProvider: SigningKeyProvider = AndroidKeyStoreSigningKeyManager()
    val apkSigner: ApkSigner = ApkSignerImpl(appContext, storageManager, signingKeyProvider, taskRunner)
    val permissionManager: PermissionManager = PermissionManagerImpl()
    val safetyUsageManager: SafetyUsageManager = SafetyUsageManagerImpl()
}

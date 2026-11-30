package com.example.worker

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * Future background worker/task execution contract for heavy APK & image processing
 * (Pages 2–5). Ensures UI thread is never blocked and low/mid-range devices remain responsive.
 */
interface ApkProcessingTaskRunner {
    val ioDispatcher: CoroutineDispatcher
    val cpuDispatcher: CoroutineDispatcher

    suspend fun <T> runIoTask(block: suspend () -> T): T
    suspend fun <T> runCpuTask(block: suspend () -> T): T
}

class DefaultApkProcessingTaskRunner(
    override val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    override val cpuDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ApkProcessingTaskRunner {

    override suspend fun <T> runIoTask(block: suspend () -> T): T {
        return kotlinx.coroutines.withContext(ioDispatcher) { block() }
    }

    override suspend fun <T> runCpuTask(block: suspend () -> T): T {
        return kotlinx.coroutines.withContext(cpuDispatcher) { block() }
    }
}

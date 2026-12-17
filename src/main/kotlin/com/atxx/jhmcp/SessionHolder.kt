package com.atxx.jhmcp

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SessionHolder(
    internal val defaults: SessionConfig = SessionConfig(),
) {
    private val mutex = Mutex()

    private data class Active(val session: JadxSession, val result: LoadResult, val loadedAt: Long)

    @Volatile
    private var active: Active? = null

    fun current(): JadxSession? = active?.session

    suspend fun load(apkPath: String, options: SessionConfig = defaults): LoadResult = mutex.withLock {
        // Reject bad paths before evicting the current APK. Still load only one APK at a time.
        JadxSession.validateInput(apkPath)
        clearActive()
        val started = System.currentTimeMillis()
        val s = JadxSession.open(apkPath, options)
        val result = try {
            LoadResult(
                apkPath = s.apkPath,
                classCount = s.classes.size,
                rawClassCount = s.rawClassCount,
                resourceCount = s.resources.size,
                loadDurationMs = System.currentTimeMillis() - started,
                decompileTimeoutMs = s.decompileTimeoutMs,
                threads = s.threads,
                codeCacheSize = s.codeCacheSize,
                resourceMode = s.resourceMode.name.lowercase(),
                includePackages = s.packageFilter.include,
                excludePackages = s.packageFilter.exclude,
            )
        } catch (failure: Throwable) {
            s.close()
            throw failure
        }
        active = Active(s, result, System.currentTimeMillis())
        result
    }

    suspend fun unload(): Boolean = mutex.withLock { clearActive() }

    private fun clearActive(): Boolean {
        val previous = active ?: return false
        active = null
        previous.session.close()
        return true
    }

    fun snapshot(): Snapshot {
        val current = active ?: return Snapshot(state = "EMPTY")
        val result = current.result
        return Snapshot(
            state = "LOADED",
            apkPath = result.apkPath,
            classCount = result.classCount,
            rawClassCount = result.rawClassCount,
            resourceCount = result.resourceCount,
            loadDurationMs = result.loadDurationMs,
            loadedAtEpochMs = current.loadedAt,
            decompileTimeoutMs = result.decompileTimeoutMs,
            threads = result.threads,
            codeCacheSize = result.codeCacheSize,
            resourceMode = result.resourceMode,
            includePackages = result.includePackages,
            excludePackages = result.excludePackages,
        )
    }

    data class LoadResult(
        val apkPath: String,
        val classCount: Int,
        val rawClassCount: Int,
        val resourceCount: Int,
        val loadDurationMs: Long,
        val decompileTimeoutMs: Long = JadxSession.DEFAULT_DECOMPILE_TIMEOUT_MS,
        val threads: Int = 0,
        val codeCacheSize: Int = SessionConfig.DEFAULT_CODE_CACHE_SIZE,
        val resourceMode: String = ResourceMode.FULL.name.lowercase(),
        val includePackages: List<String> = emptyList(),
        val excludePackages: List<String> = emptyList(),
    )

    data class Snapshot(
        val state: String,
        val apkPath: String? = null,
        val classCount: Int? = null,
        val rawClassCount: Int? = null,
        val resourceCount: Int? = null,
        val loadDurationMs: Long? = null,
        val loadedAtEpochMs: Long? = null,
        val decompileTimeoutMs: Long? = null,
        val threads: Int? = null,
        val codeCacheSize: Int? = null,
        val resourceMode: String? = null,
        val includePackages: List<String>? = null,
        val excludePackages: List<String>? = null,
    )
}

package com.mazan.app.ai

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Reads one file with Gemini the quota-safe way: cached answers first, free retries on busy/rate-limit answers,
 * the backup model when the main one is out, no automatic retry after a dropped connection. Shared by the importer
 * and the payslip rescan. One runner per run, so a daily limit hit on one file sends later files to the backup model.
 */
class AiRunner(
    private val gemini: GeminiClient,
    private val cache: AiCache,
    private val apiKey: String,
    private val model: String,
    private val online: () -> Boolean,
    /** Appended to the summary when the answer came from the backup model. */
    private val backupNote: String,
) {
    var mainOutForToday = false
        private set

    /** The cached answer for a file with these original bytes, if it was read before. */
    suspend fun cached(raw: ByteArray): ImportResult? = withContext(Dispatchers.IO) { cache.get(AiCache.key(raw)) }

    /**
     * [raw]: the file's original bytes (the cache key). [backupText]: text of a backup file to send instead of an
     * attachment. [fresh]: ask Gemini again even when the file was read before (a rescan); the new answer still
     * replaces the cached one. [load]: prepares the attachment, called at most once.
     */
    suspend fun run(raw: ByteArray, ctx: ImportContext, backupText: String? = null, fresh: Boolean = false, load: suspend () -> Attachment): Result<ImportResult> {
        val cacheKey = AiCache.key(raw)
        if (!fresh) cached(raw)?.let { return Result.success(it) }
        var usingBackup = mainOutForToday && model != AiPolicy.BACKUP_MODEL
        var retries = 0
        var original: AiException? = null
        var att: Attachment? = null
        while (true) {
            if (!online()) return Result.failure(AiException(AiException.Kind.NETWORK, "offline"))
            val m = if (usingBackup) AiPolicy.BACKUP_MODEL else model
            val t0 = SystemClock.elapsedRealtime()
            val res = runCatching {
                if (backupText != null) gemini.analyze(apiKey, m, emptyList(), ctx, backupText)
                else {
                    val a = att ?: withContext(Dispatchers.IO) { load() }.also { att = it }
                    gemini.analyze(apiKey, m, listOf(a), ctx)
                }
            }
            val elapsed = SystemClock.elapsedRealtime() - t0
            val err = res.exceptionOrNull()
            if (err == null) {
                val r = res.getOrThrow()
                withContext(Dispatchers.IO) { cache.put(cacheKey, r) }
                return Result.success(if (usingBackup) r.copy(summary = (r.summary + " " + backupNote).trim()) else r)
            }
            if (err !is AiException) return Result.failure(err)
            // The backup model doesn't exist (anymore): report what went wrong with the main one.
            if (usingBackup && err.code == 404 && original != null) return Result.failure(original)
            when (val step = AiPolicy.nextStep(err.kind, retries, usingBackup, elapsed, err.retryDelayMs, mainOutForToday, model != AiPolicy.BACKUP_MODEL)) {
                is AiPolicy.Step.Retry -> { retries++; delay(step.delayMs) }
                AiPolicy.Step.SwitchToBackup -> {
                    if (err.kind == AiException.Kind.QUOTA_DAY) mainOutForToday = true
                    original = err; usingBackup = true; retries = 0
                }
                is AiPolicy.Step.Fail ->
                    return Result.failure(if (step.kind == err.kind) err else AiException(step.kind, err.message ?: "", err.code))
            }
        }
    }
}

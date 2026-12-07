package com.mazan.app.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * How to react to a failed Gemini request without wasting the free quota. Same rules as the web app (ai.ts).
 * "Busy" and rate-limit answers are rejected before Google does any work, so retrying them is free; a connection
 * that drops mid-request may already have been charged, so that is not retried automatically.
 */
object AiPolicy {
    const val BACKUP_MODEL = "gemini-flash-lite-latest"

    sealed interface Step {
        data class Retry(val delayMs: Long) : Step
        data object SwitchToBackup : Step
        data class Fail(val kind: AiException.Kind) : Step
    }

    /**
     * [retriesOnModel]: retries already made on the current model for this file. [elapsedMs]: how long the failed
     * attempt took. [mainOutForToday]: the main model's daily quota ran out earlier in this run.
     */
    fun nextStep(
        kind: AiException.Kind, retriesOnModel: Int, usingBackup: Boolean, elapsedMs: Long,
        retryDelayMs: Long? = null, mainOutForToday: Boolean = false, backupAvailable: Boolean = true,
    ): Step {
        val canSwitch = !usingBackup && backupAvailable
        return when (kind) {
            AiException.Kind.BUSY -> when {
                usingBackup -> Step.Fail(kind)
                retriesOnModel == 0 -> Step.Retry(5_000)
                retriesOnModel == 1 -> Step.Retry(15_000)
                canSwitch -> Step.SwitchToBackup
                else -> Step.Fail(kind)
            }
            AiException.Kind.QUOTA -> when {
                usingBackup -> Step.Fail(if (mainOutForToday) AiException.Kind.QUOTA_DAY else kind)
                retriesOnModel < 2 -> Step.Retry((retryDelayMs ?: 20_000L).coerceIn(1_000L, 60_000L))
                canSwitch -> Step.SwitchToBackup
                else -> Step.Fail(kind)
            }
            AiException.Kind.QUOTA_DAY -> if (canSwitch) Step.SwitchToBackup else Step.Fail(AiException.Kind.QUOTA_DAY)
            AiException.Kind.NETWORK -> if (elapsedMs < 3_000 && retriesOnModel == 0) Step.Retry(3_000) else Step.Fail(AiException.Kind.DROPPED)
            else -> Step.Fail(kind)
        }
    }

    private val retryDelay = Regex("\"retryDelay\"\\s*:\\s*\"(\\d+(?:\\.\\d+)?)s\"")

    /** Error kind of a non-2xx answer, and the retry delay Google asks for (ms), if any. */
    fun classify(code: Int, body: String): Pair<AiException.Kind, Long?> {
        val delay = retryDelay.find(body)?.groupValues?.get(1)?.toDoubleOrNull()?.let { (it * 1000).toLong() }
        val kind = when {
            code == 429 -> if ("PerDay" in body) AiException.Kind.QUOTA_DAY else AiException.Kind.QUOTA
            code in setOf(500, 502, 503, 504) || "overloaded" in body.lowercase() || "\"UNAVAILABLE\"" in body -> AiException.Kind.BUSY
            code == 400 -> if ("API_KEY" in body || "API key" in body) AiException.Kind.BAD_KEY else AiException.Kind.OTHER
            code == 401 || code == 403 -> AiException.Kind.BAD_KEY
            code == 413 -> AiException.Kind.TOO_LARGE
            else -> AiException.Kind.OTHER
        }
        return kind to delay
    }
}

/** Results of files already read, by content hash: the same file is never sent (and paid for) twice. */
class AiCache(private val file: File, private val max: Int = 40) {
    @Serializable
    private data class Entry(val key: String, val time: Long, val result: ImportResult)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun load(): List<Entry> = runCatching { json.decodeFromString<List<Entry>>(file.readText()) }.getOrDefault(emptyList())

    @Synchronized fun get(key: String): ImportResult? = load().firstOrNull { it.key == key }?.result

    @Synchronized fun put(key: String, result: ImportResult, now: Long = System.currentTimeMillis()) {
        val list = (listOf(Entry(key, now, result)) + load().filter { it.key != key }).sortedByDescending { it.time }.take(max)
        runCatching { file.writeText(json.encodeToString(list)) }
    }

    companion object {
        /**
         * Prompt version: bump whenever the extraction prompt (or the fields it asks for) changes, so answers read
         * with the old prompt aren't reused. Keep in step with CACHE_VERSION in web/src/aiPolicy.ts.
         */
        const val VERSION = "v3"

        fun key(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } + "|" + VERSION
    }
}

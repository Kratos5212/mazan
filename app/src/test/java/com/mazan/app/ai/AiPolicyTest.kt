package com.mazan.app.ai

import com.mazan.app.ai.AiException.Kind
import com.mazan.app.ai.AiPolicy.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class AiPolicyTest {
    private fun step(kind: Kind, retries: Int, backup: Boolean = false, elapsed: Long = 10_000, delay: Long? = null, out: Boolean = false) =
        AiPolicy.nextStep(kind, retries, backup, elapsed, delay, out)

    @Test fun busyRetriesTwiceThenBackupThenFails() {
        assertEquals(Step.Retry(5_000), step(Kind.BUSY, 0))
        assertEquals(Step.Retry(15_000), step(Kind.BUSY, 1))
        assertEquals(Step.SwitchToBackup, step(Kind.BUSY, 2))
        assertEquals(Step.Fail(Kind.BUSY), step(Kind.BUSY, 0, backup = true))
    }

    @Test fun rateLimitWaitsWhatGoogleAsksThenBackup() {
        assertEquals(Step.Retry(33_000), step(Kind.QUOTA, 0, delay = 33_000))
        assertEquals(Step.Retry(20_000), step(Kind.QUOTA, 1))
        assertEquals(Step.Retry(60_000), step(Kind.QUOTA, 0, delay = 300_000))
        assertEquals(Step.SwitchToBackup, step(Kind.QUOTA, 2))
        assertEquals(Step.Fail(Kind.QUOTA), step(Kind.QUOTA, 0, backup = true))
    }

    @Test fun dailyQuotaGoesStraightToBackupThenStops() {
        assertEquals(Step.SwitchToBackup, step(Kind.QUOTA_DAY, 0))
        assertEquals(Step.Fail(Kind.QUOTA_DAY), step(Kind.QUOTA_DAY, 0, backup = true))
        assertEquals(Step.Fail(Kind.QUOTA_DAY), step(Kind.QUOTA, 0, backup = true, out = true))
        // The user already picked the backup model: nothing to switch to.
        assertEquals(Step.Fail(Kind.QUOTA_DAY), AiPolicy.nextStep(Kind.QUOTA_DAY, 0, false, 100, null, false, backupAvailable = false))
    }

    @Test fun droppedConnectionsAreNotRetriedUnlessTheyNeverReachedGoogle() {
        assertEquals(Step.Retry(3_000), step(Kind.NETWORK, 0, elapsed = 800))
        assertEquals(Step.Fail(Kind.DROPPED), step(Kind.NETWORK, 1, elapsed = 800))
        assertEquals(Step.Fail(Kind.DROPPED), step(Kind.NETWORK, 0, elapsed = 25_000))
        assertEquals(Step.Fail(Kind.PARSE), step(Kind.PARSE, 0))
    }

    @Test fun classifiesGoogleErrors() {
        assertEquals(Kind.BUSY to null, AiPolicy.classify(503, """{"error":{"code":503,"message":"The model is overloaded. Please try again later.","status":"UNAVAILABLE"}}"""))
        val day = """{"error":{"code":429,"message":"You exceeded your current quota","status":"RESOURCE_EXHAUSTED","details":[
            {"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[{"quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier"}]},
            {"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"33s"}]}}"""
        assertEquals(Kind.QUOTA_DAY to 33_000L, AiPolicy.classify(429, day))
        assertEquals(Kind.QUOTA to 7_500L, AiPolicy.classify(429, """{"details":[{"retryDelay": "7.5s"}],"quotaId":"GenerateRequestsPerMinutePerProjectPerModel-FreeTier"}"""))
        assertEquals(Kind.BAD_KEY, AiPolicy.classify(400, """{"error":{"message":"API key not valid"}}""").first)
        assertEquals(Kind.OTHER, AiPolicy.classify(400, """{"error":{"message":"thinking is not supported"}}""").first)
    }

    @Test fun cacheKeepsTheNewest40ByContent() {
        val f = File.createTempFile("aicache", ".json").apply { deleteOnExit() }
        val cache = AiCache(f)
        val k1 = AiCache.key("payslip one".toByteArray())
        assertEquals(k1, AiCache.key("payslip one".toByteArray()))
        assertNotEquals(k1, AiCache.key("payslip two".toByteArray()))
        assertNull(cache.get(k1))
        cache.put(k1, ImportResult("payslip", "first"), now = 1)
        assertEquals("first", AiCache(f).get(k1)?.summary)
        for (n in 0 until 40) cache.put(AiCache.key(byteArrayOf(n.toByte())), ImportResult(summary = "n$n"), now = 10L + n)
        assertNull(cache.get(k1))
        assertEquals("n39", cache.get(AiCache.key(byteArrayOf(39)))?.summary)
    }
}

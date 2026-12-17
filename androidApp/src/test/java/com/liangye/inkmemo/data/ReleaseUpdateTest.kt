package com.liangye.inkmemo.data

import org.junit.Assert.*
import org.junit.Test

class ReleaseUpdateTest {
    private val hash = "a".repeat(64)
    @Test fun forceBoundary() {
        val policy = ReleaseUpdate.parse("""{"versionCode":4,"minVersionCode":3,"tag":"v1.2.0","sha256":"$hash","notes":"优化同步","extra":true}""")
        assertTrue(policy.required(2))
        assertFalse(policy.required(3))
        assertEquals("优化同步", policy.notes)
    }

    @Test fun rejectsInvalidPolicy() {
        val bad = listOf(
            """{"versionCode":4,"minVersionCode":5,"tag":"v1.2.0","sha256":"$hash"}""",
            """{"versionCode":4,"minVersionCode":2,"tag":"../test","sha256":"$hash"}""",
            """{"versionCode":4,"minVersionCode":2,"tag":"v1.2.0","sha256":"broken"}""",
            "not json"
        )
        for (item in bad) {
            assertThrows(IllegalArgumentException::class.java) { ReleaseUpdate.parse(item) }
        }
    }

    @Test fun promptPolicyRespectsDismissedExceptForced() {
        val policy = ReleaseUpdate.parse("""{"versionCode":5,"minVersionCode":3,"tag":"v1.2.1","sha256":"$hash"}""")
        // Already up to date
        assertFalse(policy.shouldShow(manual = false, currentCode = 5, dismissedCode = 0))
        assertFalse(policy.shouldShow(manual = true, currentCode = 5, dismissedCode = 0))
        // Non-forced update: auto shows once, suppresses after dismiss, manual still shows
        assertTrue(policy.shouldShow(manual = false, currentCode = 3, dismissedCode = 0))
        assertFalse(policy.shouldShow(manual = false, currentCode = 3, dismissedCode = 5))
        assertTrue(policy.shouldShow(manual = false, currentCode = 3, dismissedCode = 4))
        assertTrue(policy.shouldShow(manual = true, currentCode = 3, dismissedCode = 5))
        // Forced update: always shows even if dismissed
        assertTrue(policy.shouldShow(manual = false, currentCode = 2, dismissedCode = 5))
    }
}

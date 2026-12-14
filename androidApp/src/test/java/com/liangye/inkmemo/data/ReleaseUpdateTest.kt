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
}

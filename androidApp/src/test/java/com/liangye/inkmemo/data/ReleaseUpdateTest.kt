package com.liangye.inkmemo.data

import org.junit.Assert.*
import org.junit.Test

class ReleaseUpdateTest {
    private val hash = "a".repeat(64)
    @Test fun forceBoundary() {
        val policy = ReleaseUpdate.parse("4 3 v1.2.0 $hash")
        assertTrue(policy.required(2))
        assertFalse(policy.required(3))
    }

    @Test fun rejectsInvalidPolicy() {
        for (bad in listOf("4 5 v1.2.0 $hash", "4 2 ../test $hash", "4 2 v1.2.0 broken")) {
            assertThrows(IllegalArgumentException::class.java) { ReleaseUpdate.parse(bad) }
        }
    }
}

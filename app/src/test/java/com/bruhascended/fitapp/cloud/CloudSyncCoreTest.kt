package com.bruhascended.fitapp.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/** The pure pieces of the sync engine: key safety, change detection and day keys. */
class CloudSyncCoreTest {

    // ---- keys ----

    @Test
    fun `every character Firebase forbids is encoded`() {
        val raw = "com.garmin.android.apps.connectmobile/#\$[x]"
        val key = CloudKeys.safe(raw)
        for (c in listOf('.', '#', '$', '[', ']', '/')) assertFalse("'$c' in $key", c in key)
    }

    @Test
    fun `safe keys round trip exactly`() {
        for (raw in listOf("com.hevy", "Leg Day after 3 weeks", "100%", "a.b%2Ec", "", "ok_key-1", "é ü 中文")) {
            assertEquals(raw, CloudKeys.unsafe(CloudKeys.safe(raw)))
        }
    }

    @Test
    fun `distinct inputs never collide`() {
        // "%2E" literally must not become the same key as "."
        assertNotEquals(CloudKeys.safe("."), CloudKeys.safe("%2E"))
    }

    @Test
    fun `day keys are local dates, not UTC`() {
        val ist = TimeZone.getTimeZone("Asia/Kolkata")
        // 2026-09-26 23:30 IST is 18:00 UTC the same day, but 00:30 IST the next day is still the 26th in UTC.
        val justAfterMidnightIst = 1790447400000L // 2026-09-27T00:30+05:30
        assertEquals("2026-09-27", CloudKeys.day(justAfterMidnightIst, ist))
        assertEquals("2026-09-26", CloudKeys.day(justAfterMidnightIst, TimeZone.getTimeZone("UTC")))
    }

    @Test
    fun `day keys parse back to local midnight`() {
        val ist = TimeZone.getTimeZone("Asia/Kolkata")
        val start = CloudKeys.dayStart("2026-09-26", ist)!!
        assertEquals("2026-09-26", CloudKeys.day(start, ist))
        assertEquals("2026-09-25", CloudKeys.day(start - 1, ist))
        assertNull(CloudKeys.dayStart("2026-13-40", ist))
    }

    @Test
    fun `non-finite numbers are dropped`() {
        assertNull(CloudKeys.num(Double.NaN))
        assertNull(CloudKeys.num(Double.POSITIVE_INFINITY))
        assertEquals(1.5, CloudKeys.num(1.5)!!, 0.0)
    }

    // ---- change detection ----

    @Test
    fun `hash ignores map insertion order`() {
        val a = linkedMapOf("steps" to 10L, "kcal" to 2.5)
        val b = linkedMapOf("kcal" to 2.5, "steps" to 10L)
        assertEquals(CloudSyncState.hashOf(a), CloudSyncState.hashOf(b))
    }

    @Test
    fun `hash treats Int and Long alike, as Firebase does`() {
        // Firebase returns every integer as Long, so a payload that round-trips must not look changed.
        assertEquals(CloudSyncState.hashOf(mapOf("n" to 5)), CloudSyncState.hashOf(mapOf("n" to 5L)))
    }

    @Test
    fun `hash notices a real change`() {
        val a = mapOf("sessions" to mapOf("x" to mapOf("durationMin" to 50.5)))
        val b = mapOf("sessions" to mapOf("x" to mapOf("durationMin" to 50.6)))
        assertNotEquals(CloudSyncState.hashOf(a), CloudSyncState.hashOf(b))
    }

    @Test
    fun `list order is data`() {
        assertNotEquals(CloudSyncState.hashOf(listOf(1L, 2L)), CloudSyncState.hashOf(listOf(2L, 1L)))
    }

    @Test
    fun `string boundaries cannot be forged`() {
        // Length-prefixing stops "ab"+"c" from hashing like "a"+"bc".
        assertNotEquals(
            CloudSyncState.hashOf(listOf("ab", "c")),
            CloudSyncState.hashOf(listOf("a", "bc")),
        )
    }

    @Test
    fun `batches delete missing days by default and can opt out`() {
        assertTrue(DayBatch(emptyMap()).deleteMissing)
        assertFalse(DayBatch(emptyMap(), deleteMissing = false).deleteMissing)
    }
}

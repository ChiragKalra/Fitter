package com.bruhascended.fitapp.cloud

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Key and value helpers shared by every [CloudSection]. */
object CloudKeys {

    /**
     * LOCAL calendar date "yyyy-MM-dd" for an epoch-ms instant — the key every day section uses.
     * Local, not UTC, so a 23:30 workout lands on the day the user lived it.
     */
    fun day(epochMillis: Long, zone: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zone }.format(Date(epochMillis))

    /** Parses a [day] key back to that local day's midnight (epoch ms), or null if malformed. */
    fun dayStart(key: String, zone: TimeZone = TimeZone.getDefault()): Long? = runCatching {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = zone
            isLenient = false
        }.parse(key)?.time
    }.getOrNull()

    /** ISO-8601 with offset, e.g. "2026-09-26T12:32:10+05:30", for human- and machine-readable times. */
    fun iso(epochMillis: Long, zone: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).apply { timeZone = zone }
            .format(Date(epochMillis))

    /**
     * Makes an arbitrary string safe as a Realtime Database key. Firebase forbids `. # $ [ ] /`
     * (and ASCII control characters) in keys; this percent-encodes those and `%` itself, so the
     * mapping is reversible with [unsafe] and two different inputs never collide.
     */
    fun safe(raw: String): String = buildString(raw.length) {
        for (c in raw) {
            if (c in FORBIDDEN || c == '%' || c.code < 0x20 || c.code == 0x7F) {
                append('%').append("%02X".format(c.code))
            } else {
                append(c)
            }
        }
    }.ifEmpty { "%00" }

    fun unsafe(key: String): String =
        if (key == "%00") "" else Regex("%([0-9A-F]{2})").replace(key) {
            it.groupValues[1].toInt(16).toChar().toString()
        }

    /** Drops values Firebase cannot store (NaN/Infinity), so one bad number can't fail a whole batch. */
    fun num(value: Double?): Double? = value?.takeIf { it.isFinite() }

    private val FORBIDDEN = setOf('.', '#', '$', '[', ']', '/')
}

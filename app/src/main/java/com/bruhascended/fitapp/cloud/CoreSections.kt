package com.bruhascended.fitapp.cloud

import com.bruhascended.fitapp.cloud.sections.CoachRootSection
import com.bruhascended.fitapp.cloud.sections.HealthConnectArchiveSection
import com.bruhascended.fitapp.cloud.sections.LegacyCoachDaySection
import com.bruhascended.fitapp.cloud.sections.SettingsSection

/** The engine's own sections. Journal sections live in [com.bruhascended.fitapp.cloud.journal.JournalSections]. */
internal object CoreSections {
    /** Restored first, so the coach's targets and max HR are in place before anything is read. */
    fun settings(): List<CloudSection> = listOf(SettingsSection)

    /** Restored last. */
    fun derived(): List<CloudSection> = listOf(LegacyCoachDaySection, CoachRootSection, HealthConnectArchiveSection)
}

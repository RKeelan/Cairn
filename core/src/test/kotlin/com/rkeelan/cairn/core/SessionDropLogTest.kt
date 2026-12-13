package com.rkeelan.cairn.core

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.time.Instant

class SessionDropLogTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val time = Instant.parse("2026-12-07T19:40:00Z")

    @Test
    fun aDropIsKeptWithItsTimeOnOneLine() {
        val log = SessionDropLog(folder.root.resolve("logs/drops.txt"))

        log.record(time, "Refused\n  with 400")

        assertEquals(listOf("2026-12-07T19:40:00Z Refused with 400"), log.read())
    }

    @Test
    fun onlyTheLatestAreKept() {
        val log = SessionDropLog(folder.root.resolve("drops.txt"), keep = 2)

        listOf("first", "second", "third").forEach { log.record(time, it) }

        assertEquals(listOf("2026-12-07T19:40:00Z second", "2026-12-07T19:40:00Z third"), log.read())
    }

    @Test
    fun aLogNeverWrittenIsEmpty() {
        assertEquals(emptyList<String>(), SessionDropLog(folder.root.resolve("drops.txt")).read())
    }
}

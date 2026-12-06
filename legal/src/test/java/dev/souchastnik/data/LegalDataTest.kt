package dev.souchastnik.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LegalDataTest {

    private fun asset(name: String) = File("src/main/assets/$name").readText()

    @Before
    fun setUp() {
        Articles.parse(asset("articles.json"))
        Triggers.parse(asset("triggers.json"))
    }

    @Test
    fun articlesLoadWithSourceAndDate() {
        assertTrue(Articles.size() >= 20)
        assertTrue(Articles.actualAsOf.isNotBlank())
        for (a in Articles.all()) {
            assertTrue("${a.code} source", a.source.isNotBlank())
            assertTrue("${a.code} penalty", a.penalty.isNotBlank())
        }
    }

    @Test
    fun codesAreAsciiSafe() {
        for (a in Articles.all()) assertTrue(a.code, Regex("[0-9.\\-]+").matches(a.code))
        assertEquals("20.1 ч. 3", Articles["20.1-3"]!!.label)
    }

    @Test
    fun everyTriggerCodeExists() {
        val m = Triggers.match("сука дурак убью бомба закладки фейк армия президент церковь")
        for (c in m.codes) assertTrue("unknown $c", Articles[c] != null)
    }

    @Test
    fun cleanTextRunsNoModel() {
        assertTrue(Triggers.match("Привет! Давай встретимся в 18:00 у кинотеатра").codes.isEmpty())
        assertTrue(Triggers.match("").codes.isEmpty())
    }

    @Test
    fun prefixMatchDoesNotHitInsideWords() {
        // «дура» не должна срабатывать на «процедура», «лох» — на «плохо»
        assertTrue(Triggers.match("процедура прошла нормально").codes.isEmpty())
        assertTrue(Triggers.match("мне плохо").codes.isEmpty())
        assertFalse(Triggers.match("ты дурак").codes.isEmpty())
    }

    @Test
    fun strongOnlyForExplicitMarkers() {
        assertTrue(Triggers.match("убью тебя").strongCodes.contains("119"))
        assertTrue(Triggers.match("президент выступил с обращением").strongCodes.isEmpty())
    }

    @Test
    fun normalizeHandlesCaseYoAndPunctuation() {
        assertEquals("козел", Triggers.normalize("КОЗЁЛ!!!"))
        assertTrue(Triggers.match("КОЗЁЛ").codes.contains("5.61"))
    }
}

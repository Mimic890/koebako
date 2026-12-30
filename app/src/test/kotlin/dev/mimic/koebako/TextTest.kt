package dev.mimic.koebako

import org.junit.Assert.assertEquals
import org.junit.Test

class TextTest {
    @Test
    fun languageFromTag() {
        assertEquals("ru", langOf("ru-RU"))
        assertEquals("en", langOf("EN-us"))
        assertEquals("uk", langOf("uk"))
        assertEquals("ru", langOf("de-DE"))
        assertEquals("ru", langOf(null))
        assertEquals("ru", langOf(""))
    }

    @Test
    fun spaceOnlyBetweenWords() {
        assertEquals(" Привет", spacedAfter("слово", "Привет"))
        assertEquals("Привет", spacedAfter("", "Привет"))
        assertEquals("Привет", spacedAfter(" ", "Привет"))
        assertEquals("Привет", spacedAfter("слово.", "Привет"))
        assertEquals("", spacedAfter("слово", ""))
        assertEquals(" 5", spacedAfter("x", "5"))
    }

    @Test
    fun fullTextJoinsPartial() {
        assertEquals("Привет мир", fullText("Привет", "мир"))
        assertEquals("Привет", fullText("Привет", ""))
        assertEquals("Привет", fullText("", "Привет"))
        assertEquals("", fullText("", ""))
    }
}

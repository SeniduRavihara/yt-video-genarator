package com.senidu.cinematicscroll

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RichTest {
    private fun bold(start: Int, end: Int) = Span(start, end, Style.Bold)
    private fun heading(start: Int, end: Int) = Span(start, end, Style.Heading)
    private val word = Rich("one two three", listOf(bold(4, 7)))

    @Test fun `bold continues while typing at its end but not at its start`() {
        assertEquals(listOf(bold(4, 8)), word.edited("one twoo three", 8).spans)
        assertEquals(listOf(bold(5, 8)), word.edited("one  two three", 4).spans)
    }

    @Test fun `text before bold moves it and deleting shrinks it`() {
        assertEquals(listOf(bold(5, 8)), word.edited("oone two three", 1).spans)
        assertEquals(listOf(bold(4, 6)), word.edited("one tw three", 6).spans)
        assertEquals(emptyList<Span>(), word.edited("one  three", 4).spans)
        assertEquals(emptyList<Span>(), word.edited("", 0).spans)
    }

    @Test fun `keyboard corrections keep the style of the word`() {
        assertEquals(listOf(bold(4, 9)), word.edited("one seven three", 9).spans)
    }

    @Test fun `chosen styles win over the styles nearby`() {
        assertEquals(listOf(bold(4, 7)), word.edited("one twox three", 8, emptySet()).spans)
        assertEquals(listOf(Span(0, 1, Style.Italic)), Rich("").edited("a", 1, setOf(Style.Italic)).spans)
    }

    @Test fun `bold can be added and removed in the middle`() {
        val all = word.toggled(Style.Bold, 0, 13)
        assertEquals(listOf(bold(0, 13)), all.spans)
        assertEquals(listOf(bold(0, 4), bold(7, 13)), all.toggled(Style.Bold, 4, 7).spans)
    }

    @Test fun `heading covers its line and ends with it`() {
        val text = Rich("Title\nbody").toggled(Style.Heading, 2, 2)
        assertEquals(listOf(heading(0, 5)), text.spans)
        assertTrue(text.has(Style.Heading, 0, 0))
        assertFalse(text.has(Style.Heading, 7, 7))
        val newLine = Rich("Title", listOf(heading(0, 5))).edited("Title\n", 6)
        assertEquals(listOf(heading(0, 5)), newLine.edited("Title\na", 7).spans)
        assertEquals(emptyList<Span>(), text.toggled(Style.Heading, 5, 5).spans)
        assertEquals(listOf(heading(0, 5), heading(6, 10)), text.toggled(Style.Heading, 0, 10).spans)
    }

    @Test fun `paragraphs keep their own styles`() {
        val parts = Rich("ab\n cd ", listOf(bold(1, 5))).paragraphs().map { it.trimmed() }
        assertEquals(listOf(Rich("ab", listOf(bold(1, 2))), Rich("cd", listOf(bold(0, 1)))), parts)
    }

    @Test fun `styles and pictures never split a Sinhala letter`() {
        val word = "පුරා ත්\u200Dරි" // Two letters, a space, and one joined letter.
        assertEquals(listOf(0, 2, 2, 4, 4, 5, 10, 10, 10, 10, 10), (0..10).map { letterEdge(word, it) })
        assertEquals(listOf(bold(0, 2)), Rich(word).toggled(Style.Bold, 0, 1).spans)
        // Bold is switched off between a consonant and its vowel sign.
        assertEquals(listOf(bold(0, 2)), Rich("ප", listOf(bold(0, 1))).edited("පු", 2, emptySet()).spans)
        val split = listOf(Block.Text(0, Rich(word))).withPicture(0, 1, "p", 1, 1)
        assertEquals("පු", (split[0] as Block.Text).rich.text)
    }

    @Test fun `random edits never lose text or break spans`() {
        val random = kotlin.random.Random(7)
        var rich = Rich("අහස පුරා\nතරු", listOf(bold(0, 3)))
        repeat(5_000) {
            val start = random.nextInt(rich.text.length + 1)
            val end = minOf(rich.text.length, start + random.nextInt(4))
            val added = listOf("", "a", "\n", "තරු", "aa")[random.nextInt(if (rich.text.length > 60) 1 else 5)]
            val text = rich.text.replaceRange(start, end, added)
            rich = rich.edited(text, start + added.length)
            if (random.nextInt(3) == 0) rich = rich.toggled(Style.entries[random.nextInt(3)], minOf(start, text.length), text.length)
            assertEquals(text, rich.text)
            assertEquals(rich, Rich.tidy(rich.text, rich.spans))
            assertTrue(rich.spans.all { it.start in 0 until it.end && it.end <= text.length })
        }
    }

    @Test fun `a picture splits the text and removing it joins the text again`() {
        val start = listOf(Block.Text(0, Rich("one\ntwo", listOf(bold(4, 7)))))
        val added = start.withPicture(0, 4, "p", 4, 3)
        assertEquals(
            listOf(Block.Text(1, Rich("one")), Block.Picture(2, "p", 4, 3), Block.Text(3, Rich("two", listOf(bold(0, 3))))), added,
        )
        assertEquals(listOf(Block.Text(4, start[0].rich)), added.withoutPicture(2))
        // An unknown place means the end, and two pictures in a row have an empty text between them.
        val two = added.withPicture(99, 0, "q", 1, 1)
        assertEquals(5, two.size)
        assertTrue(two.first() is Block.Text && two.last() is Block.Text)
        assertEquals(two, two.withoutPicture(1234))
    }
}

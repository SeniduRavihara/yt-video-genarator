package com.senidu.cinematicscroll

enum class Style { Bold, Italic, Heading }

data class Span(val start: Int, val end: Int, val style: Style)

/**
 * The first place at or after [index] that is not inside a letter. A Sinhala letter can be
 * several characters, such as a consonant with a vowel sign, and falls apart when it is split.
 */
fun letterEdge(text: String, index: Int): Int {
    var at = index.coerceIn(0, text.length)
    while (at in 1 until text.length && text[at - 1] != '\n' && (isJoined(text[at]) || text[at - 1] == ZERO_WIDTH_JOINER)) at++
    return at
}

private const val ZERO_WIDTH_JOINER = '\u200D'

private fun isJoined(char: Char) = char == ZERO_WIDTH_JOINER || char.isLowSurrogate() || when (char.category) {
    CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK -> true
    else -> false
}

/** Text with styles. Spans are always tidy: sorted, not overlapping, and headings cover whole lines. */
data class Rich(val text: String, val spans: List<Span> = emptyList()) {

    /**
     * The result of typing, deleting or pasting. [cursor] is where the cursor is afterwards.
     * New text takes [typed] styles, or continues the styles just before it.
     */
    fun edited(newText: String, cursor: Int, typed: Set<Style>? = null): Rich {
        // Find the changed part. The cursor settles cases such as typing a letter next to the same letter.
        val maxTail = minOf(text.length, newText.length, newText.length - cursor.coerceIn(0, newText.length))
        var tail = 0
        while (tail < maxTail && text[text.length - 1 - tail] == newText[newText.length - 1 - tail]) tail++
        val maxHead = minOf(text.length, newText.length) - tail
        var start = 0
        while (start < maxHead && text[start] == newText[start]) start++
        val oldEnd = text.length - tail
        val newEnd = newText.length - tail
        val shift = newEnd - oldEnd

        val moved = mutableListOf<Span>()
        for (span in spans) {
            val continues = typed == null &&
                (span.start < start && span.end >= start || oldEnd > start && span.start <= start && span.end >= oldEnd)
            // What is left of the span before and after the changed part.
            if (span.start < start) moved += span.copy(end = minOf(span.end, start))
            if (span.end > oldEnd) moved += span.copy(start = maxOf(span.start, oldEnd) + shift, end = span.end + shift)
            if (continues) moved += span.copy(start = start, end = newEnd)
        }
        typed?.forEach { moved += Span(start, newEnd, it) }
        return tidy(newText, moved)
    }

    /** Adds the style to the range, or removes it when all of the range already has it. */
    fun toggled(style: Style, start: Int, end: Int): Rich {
        val (from, to) = if (style == Style.Heading) lines(start, end) else start to end
        if (!has(style, start, end)) return tidy(text, spans + Span(from, to, style))
        return tidy(text, spans.flatMap {
            if (it.style != style || it.end <= from || it.start >= to) listOf(it)
            else listOf(it.copy(end = from), it.copy(start = to)).filter { part -> part.start < part.end }
        })
    }

    fun has(style: Style, start: Int, end: Int): Boolean {
        val (from, to) = if (style == Style.Heading) lines(start, end) else start to end
        // Line breaks between two heading lines carry no style.
        return from < to && (from until to).all { index ->
            text[index] == '\n' || spans.any { it.style == style && index in it.start until it.end }
        } && spans.any { it.style == style && it.start < to && it.end > from }
    }

    /** The styles that text typed at the cursor would get. */
    fun stylesAt(cursor: Int): Set<Style> =
        spans.filter { it.start < cursor && it.end >= cursor }.map { it.style }.toSet()

    fun isEmptyLine(cursor: Int) = lines(cursor, cursor).let { it.first == it.second }

    fun slice(start: Int, end: Int): Rich =
        tidy(text.substring(start, end), spans.map { it.copy(start = it.start - start, end = it.end - start) })

    operator fun plus(other: Rich): Rich = tidy(
        text + other.text,
        spans + other.spans.map { it.copy(start = it.start + text.length, end = it.end + text.length) },
    )

    fun trimmed(): Rich {
        val start = text.indexOfFirst { !it.isWhitespace() }
        return if (start < 0) Rich("") else slice(start, text.indexOfLast { !it.isWhitespace() } + 1)
    }

    fun paragraphs(): List<Rich> {
        var start = 0
        return text.split('\n').map { line -> slice(start, start + line.length).also { start += line.length + 1 } }
    }

    private fun lines(start: Int, end: Int): Pair<Int, Int> {
        val from = if (start == 0) 0 else text.lastIndexOf('\n', start - 1) + 1
        val to = text.indexOf('\n', end).let { if (it < 0) text.length else it }
        return from to to
    }

    companion object {
        fun tidy(text: String, spans: List<Span>): Rich {
            val result = mutableListOf<Span>()
            for (style in Style.entries) {
                val ranges = spans.filter { it.style == style }
                    .map { letterEdge(text, it.start) to letterEdge(text, it.end) }
                    .filter { it.first < it.second }.sortedBy { it.first }
                if (ranges.isEmpty()) continue
                if (style == Style.Heading) {
                    var start = 0
                    for (line in text.split('\n')) {
                        val end = start + line.length
                        if (line.isNotEmpty() && ranges.any { it.first < end && it.second > start }) result += Span(start, end, style)
                        start = end + 1
                    }
                    continue
                }
                var (from, to) = ranges.first()
                for ((start, end) in ranges.drop(1)) {
                    if (start <= to) to = maxOf(to, end)
                    else {
                        result += Span(from, to, style)
                        from = start
                        to = end
                    }
                }
                result += Span(from, to, style)
            }
            return Rich(text, result)
        }
    }
}

/** A story is text and pictures in turn. It always starts and ends with text, which may be empty. */
sealed interface Block {
    /** Changes whenever the app, not the keyboard, changes a text, so its field starts fresh. */
    val id: Int

    data class Text(override val id: Int, val rich: Rich) : Block
    data class Picture(override val id: Int, val file: String, val width: Int, val height: Int) : Block
}

fun textBlocks(text: String): List<Block> = listOf(Block.Text(0, Rich(text)))

private fun List<Block>.nextId() = (maxOfOrNull { it.id } ?: -1) + 1

/** Splits the text at the cursor and puts the picture between the halves. */
fun List<Block>.withPicture(textId: Int?, cursor: Int, file: String, width: Int, height: Int): List<Block> {
    var index = indexOfFirst { it.id == textId && it is Block.Text }
    val found = index >= 0
    if (!found) index = lastIndex
    val rich = (this[index] as Block.Text).rich
    val at = if (found) letterEdge(rich.text, cursor) else rich.text.length
    // The picture itself breaks the line, so line breaks around it are not needed.
    val before = if (at > 0 && rich.text[at - 1] == '\n') at - 1 else at
    val after = if (at < rich.text.length && rich.text[at] == '\n') at + 1 else at
    val id = nextId()
    return take(index) + Block.Text(id, rich.slice(0, before)) + Block.Picture(id + 1, file, width, height) +
        Block.Text(id + 2, rich.slice(after, rich.text.length)) + drop(index + 1)
}

/** Removes a picture and joins the texts around it. */
fun List<Block>.withoutPicture(id: Int): List<Block> {
    val index = indexOfFirst { it.id == id && it is Block.Picture }
    if (index < 0) return this
    val before = (this[index - 1] as Block.Text).rich
    val after = (this[index + 1] as Block.Text).rich
    val joined = if (before.text.isEmpty()) after else if (after.text.isEmpty()) before else before + Rich("\n") + after
    return take(index - 1) + Block.Text(nextId(), joined) + drop(index + 2)
}

fun List<Block>.withText(id: Int, rich: Rich): List<Block> =
    map { if (it is Block.Text && it.id == id) it.copy(rich = rich) else it }

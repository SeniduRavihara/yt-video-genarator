package com.senidu.cinematicscroll.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.senidu.cinematicscroll.Block
import com.senidu.cinematicscroll.R
import com.senidu.cinematicscroll.Rich
import com.senidu.cinematicscroll.Style
import com.senidu.cinematicscroll.render.Pictures
import com.senidu.cinematicscroll.withText
import com.senidu.cinematicscroll.withoutPicture
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One text field of the story. It owns what is typed, because sending text through the
 * app's state and back is too slow for a keyboard and can lose letters.
 */
class TextState(val id: Int, start: Rich, private val onChange: (Int, Rich) -> Unit) {
    var rich by mutableStateOf(start)
        private set
    var value by mutableStateOf(TextFieldValue(start.text))
        private set

    /** Styles chosen for the next letters. Null means: continue as before the cursor. */
    private var chosen by mutableStateOf<Set<Style>?>(null)

    fun edit(new: TextFieldValue) {
        if (new.text != rich.text) {
            rich = rich.edited(new.text, new.selection.end, chosen)
            chosen = null
            onChange(id, rich)
        } else if (new.selection != value.selection) chosen = null
        value = new
    }

    fun isOn(style: Style): Boolean {
        val selection = value.selection
        return when {
            chosen != null -> style in chosen!!
            !selection.collapsed || style == Style.Heading -> rich.has(style, selection.min, selection.max)
            else -> style in rich.stylesAt(selection.start)
        }
    }

    fun toggle(style: Style) {
        val selection = value.selection
        val wholeLine = style == Style.Heading && !rich.isEmptyLine(selection.start)
        if (selection.collapsed && !wholeLine) {
            val now = Style.entries.filter { isOn(it) }.toSet()
            chosen = if (style in now) now - style else now + style
        } else {
            chosen = null
            rich = rich.toggled(style, selection.min, selection.max)
            onChange(id, rich)
        }
    }
}

@Composable
fun StoryEditor(
    blocks: List<Block>, folder: File, enabled: Boolean,
    onChange: ((List<Block>) -> List<Block>) -> Unit, onFocus: (TextState, Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        blocks.forEach { block ->
            key(block.id) {
                when (block) {
                    is Block.Text -> StoryText(
                        remember { TextState(block.id, block.rich) { id, rich -> onChange { it.withText(id, rich) } } },
                        label = if (blocks.size == 1) "Your story" else "Text",
                        minLines = if (blocks.size == 1) 4 else 1,
                        enabled = enabled, onFocus = onFocus,
                    )
                    is Block.Picture -> PictureCard(block, folder, enabled) { onChange { it.withoutPicture(block.id) } }
                }
            }
        }
    }
}

@Composable
private fun StoryText(state: TextState, label: String, minLines: Int, enabled: Boolean, onFocus: (TextState, Boolean) -> Unit) {
    val rich = state.rich
    val styled = remember(rich) {
        VisualTransformation { TransformedText(styledText(it.text, rich), OffsetMapping.Identity) }
    }
    OutlinedTextField(
        value = state.value,
        onValueChange = state::edit,
        label = { Text(label) },
        enabled = enabled,
        minLines = minLines,
        maxLines = 10,
        visualTransformation = styled,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().onFocusChanged { onFocus(state, it.isFocused) },
    )
}

private fun styledText(text: String, rich: Rich) = AnnotatedString(
    text,
    rich.spans.filter { it.end <= text.length }.map {
        val style = when (it.style) {
            Style.Bold -> SpanStyle(fontWeight = FontWeight.Bold)
            Style.Italic -> SpanStyle(fontStyle = FontStyle.Italic)
            Style.Heading -> SpanStyle(fontWeight = FontWeight.Bold, fontSize = 1.35.em)
        }
        AnnotatedString.Range(style, it.start, it.end)
    },
)

@Composable
private fun PictureCard(picture: Block.Picture, folder: File, enabled: Boolean, onRemove: () -> Unit) {
    val image by produceState<ImageBitmap?>(null, picture.file) {
        value = withContext(Dispatchers.IO) { Pictures.load(File(folder, picture.file))?.asImageBitmap() }
    }
    Box(
        Modifier.fillMaxWidth().heightIn(max = 220.dp)
            // Very tall pictures are cut on this card only, not in the video.
            .aspectRatio((picture.width / picture.height.toFloat()).coerceIn(1.3f, 3f))
            .clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        image?.let { Image(it, "Picture in your story", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        FilledIconButton(
            onClick = onRemove,
            enabled = enabled,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xB3000000), contentColor = Color.White),
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
        ) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove picture") }
    }
}

/** Sits above the keyboard while the story is being written. */
@Composable
fun FormatBar(text: TextState, addingPicture: Boolean, onPicture: () -> Unit, onDone: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            if (addingPicture) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StyleButton(text, Style.Bold, R.drawable.ic_bold)
                StyleButton(text, Style.Italic, R.drawable.ic_italic)
                StyleButton(text, Style.Heading, R.drawable.ic_heading)
                IconButton(onClick = onPicture, enabled = !addingPicture) {
                    Icon(painterResource(R.drawable.ic_picture), contentDescription = "Add a picture here")
                }
                Box(Modifier.weight(1f))
                TextButton(onClick = onDone) { Text("Done") }
            }
        }
    }
}

@Composable
private fun StyleButton(text: TextState, style: Style, icon: Int) = IconToggleButton(
    checked = text.isOn(style),
    onCheckedChange = { text.toggle(style) },
    colors = IconButtonDefaults.iconToggleButtonColors(
        checkedContainerColor = MaterialTheme.colorScheme.primary,
        checkedContentColor = MaterialTheme.colorScheme.onPrimary,
    ),
) { Icon(painterResource(icon), contentDescription = style.name) }

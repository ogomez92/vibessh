package com.ogomez92.vibessh.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.terminal.TerminalController
import com.ogomez92.vibessh.terminal.TerminalPalette
import kotlinx.coroutines.flow.Flow

enum class ScrollCommand { PageUp, PageDown, Bottom }

/**
 * Draws the terminal as a list of lines: scrollback first, then the live screen. Each non-blank
 * line is a separate screen reader stop, so TalkBack and braille users can move line by line.
 * The visible area decides the terminal size, so larger text simply means fewer columns.
 */
@Composable
fun TerminalOutputView(
    terminal: TerminalController,
    palette: TerminalPalette,
    fontSize: Float,
    ignoreColors: Boolean,
    scrollCommands: Flow<ScrollCommand>,
    onGridSize: (columns: Int, rows: Int, cellWidthPx: Int, cellHeightPx: Int) -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val version by terminal.version.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val textStyle = remember(fontSize) {
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = fontSize.sp,
            lineHeight = (fontSize * LINE_HEIGHT_FACTOR).sp,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        )
    }
    val cell = remember(textStyle, density) { measurer.measure("W", textStyle, density = density).size }
    val cellHeight = with(density) { cell.height.toDp() }

    BoxWithConstraints(
        modifier = modifier
            .background(palette.background)
            // Touch-only shortcut to the keyboard; screen reader users have a dedicated input control.
            .pointerInput(Unit) { detectTapGestures { onTap() } },
    ) {
        val columns = (constraints.maxWidth / cell.width.coerceAtLeast(1)).coerceAtLeast(MIN_COLUMNS)
        val rows = (constraints.maxHeight / cell.height.coerceAtLeast(1)).coerceAtLeast(MIN_ROWS)
        LaunchedEffect(columns, rows, cell) { onGridSize(columns, rows, cell.width, cell.height) }

        val transcriptRows = terminal.transcriptRows
        val total = transcriptRows + terminal.rows
        val listState = rememberLazyListState()
        var followOutput by remember { mutableStateOf(true) }

        LaunchedEffect(listState) {
            snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
                if (!scrolling) followOutput = !listState.canScrollForward
            }
        }
        LaunchedEffect(version, total, followOutput) {
            if (followOutput && total > 0) listState.scrollToItem(total - 1)
        }
        LaunchedEffect(scrollCommands) {
            scrollCommands.collect { command ->
                val page = listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
                when (command) {
                    ScrollCommand.PageUp -> {
                        followOutput = false
                        listState.scrollToItem((listState.firstVisibleItemIndex - page).coerceAtLeast(0))
                    }
                    ScrollCommand.PageDown -> listState.scrollToItem(listState.firstVisibleItemIndex + page)
                    ScrollCommand.Bottom -> followOutput = true
                }
            }
        }

        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(count = total) { index ->
                val row = index - transcriptRows
                val line = remember(version, row, palette, ignoreColors) {
                    TerminalLineRenderer.render(terminal, row, palette, ignoreColors)
                }
                TerminalLine(line, textStyle, palette.foreground, cellHeight)
            }
        }
    }
}

@Composable
private fun TerminalLine(text: AnnotatedString, style: TextStyle, color: Color, height: Dp) {
    val semantics = if (text.isBlank()) Modifier.clearAndSetSemantics { } else Modifier
    Text(
        text = text,
        style = style,
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .then(semantics),
    )
}

private const val LINE_HEIGHT_FACTOR = 1.25f
private const val MIN_COLUMNS = 20
private const val MIN_ROWS = 4

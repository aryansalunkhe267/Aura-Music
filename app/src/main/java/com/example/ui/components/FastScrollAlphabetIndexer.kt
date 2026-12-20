package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SongEntity
import com.example.utils.Haptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Samsung Music inspired colours
private val PillColor = Color(0xFF26262A).copy(alpha = 0.92f)
private val LetterColor = Color(0xFFB9B9BF)
private val RangeHighlight = Color(0xFFC08A3E).copy(alpha = 0.50f)
private val ThumbColor = Color(0xFFD9D9DE)
private val BubbleColor = Color(0xFFBA7F34)

private val PillWidth = 24.dp
private val PillPadding = 6.dp
private val BubbleSize = 58.dp

private fun letterOfTitle(title: String?): Char? {
    val first = title?.trim()?.firstOrNull()?.uppercaseChar() ?: return null
    return if (first in 'A'..'Z') first else '#'
}

/**
 * Samsung Music style fast scroller.
 *
 * - A slim dark pill with # and A-Z sits at the right edge of the list.
 * - While the list moves, a gold capsule marks the letters currently on screen and a small
 *   round thumb marks the position.
 * - While dragging on the pill, a big round bubble with the letter follows the finger.
 * - A haptic tick plays each time the letter changes (dragging or scrolling the list).
 *
 * Uses the same LazyListState as the parent LazyColumn (list item index == song index).
 */
@Composable
fun FastScrollAlphabetIndexer(
    tracks: List<SongEntity>,
    listState: LazyListState,
    modifier: Modifier = Modifier
) {
    AlphabetFastScroller(
        songs = tracks,
        listState = listState,
        modifier = modifier
    )
}

@Composable
fun AlphabetFastScroller(
    songs: List<SongEntity>,
    listState: LazyListState,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val alphabet: List<Char> = remember { listOf('#') + ('A'..'Z').toList() }

    // First list index of every letter
    val letterIndexMap: Map<Char, Int> = remember(songs) {
        val map = mutableMapOf<Char, Int>()
        songs.forEachIndexed { index, song ->
            val key = letterOfTitle(song.title) ?: '#'
            if (!map.containsKey(key)) map[key] = index
        }
        map
    }

    var isTouching by remember { mutableStateOf(false) }
    var selectedLetter by remember { mutableStateOf<Char?>(null) }
    var touchYPx by remember { mutableFloatStateOf(0f) }
    var columnHeightPx by remember { mutableFloatStateOf(1f) }

    // Letters of the first and last song currently visible on screen
    val firstLetter: Char? by remember(songs) {
        derivedStateOf { letterOfTitle(songs.getOrNull(listState.firstVisibleItemIndex)?.title) }
    }
    val lastLetter: Char? by remember(songs) {
        derivedStateOf {
            val lastIndex = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
            letterOfTitle(lastIndex?.let { songs.getOrNull(it) }?.title)
        }
    }
    val isListScrolling = listState.isScrollInProgress

    // Indicator (capsule + thumb) shows while moving and fades shortly after stopping
    var showIndicator by remember { mutableStateOf(false) }
    LaunchedEffect(isListScrolling, isTouching) {
        if (isListScrolling || isTouching) {
            showIndicator = true
        } else {
            delay(1200)
            showIndicator = false
        }
    }
    val indicatorAlpha by animateFloatAsState(
        targetValue = if (showIndicator) 1f else 0f,
        animationSpec = tween(220),
        label = "scroller_indicator_alpha"
    )

    // Haptic tick when the list scrolls into a new letter by itself (finger on the list)
    LaunchedEffect(firstLetter) {
        if (isListScrolling && !isTouching && firstLetter != null) {
            Haptics.tick(context)
        }
    }

    fun jumpToLetter(char: Char, force: Boolean = false) {
        if (force || selectedLetter != char) {
            if (selectedLetter != char) Haptics.tick(context)
            selectedLetter = char

            var targetIndex = letterIndexMap[char]
            if (targetIndex == null) {
                if (char == '#') {
                    targetIndex = 0
                } else {
                    val charIndex = alphabet.indexOf(char)
                    if (charIndex >= 0) {
                        for (i in charIndex + 1 until alphabet.size) {
                            val next = letterIndexMap[alphabet[i]]
                            if (next != null) {
                                targetIndex = next
                                break
                            }
                        }
                        if (targetIndex == null) {
                            for (i in charIndex - 1 downTo 0) {
                                val prev = letterIndexMap[alphabet[i]]
                                if (prev != null) {
                                    targetIndex = prev
                                    break
                                }
                            }
                        }
                    }
                }
            }

            if (targetIndex != null && targetIndex in songs.indices) {
                coroutineScope.launch { listState.scrollToItem(targetIndex) }
            }
        }
    }

    fun resolveCharFromY(y: Float): Char {
        val clamped = y.coerceIn(0f, columnHeightPx)
        touchYPx = clamped
        val idx = ((clamped / columnHeightPx) * alphabet.size).toInt().coerceIn(0, alphabet.size - 1)
        return alphabet[idx]
    }

    val slotPx = columnHeightPx / alphabet.size
    val firstIdx = (firstLetter?.let { alphabet.indexOf(it) } ?: 0).coerceAtLeast(0)
    val lastIdx = (lastLetter?.let { alphabet.indexOf(it) } ?: firstIdx).coerceAtLeast(firstIdx)
    val paddingPx = with(density) { PillPadding.toPx() }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(PillWidth + 8.dp)
            .padding(vertical = 8.dp)
            .testTag("alphabet_fast_scroller")
    ) {
        // The slim dark pill with the letters and the gestures
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 4.dp)
                .width(PillWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(PillColor)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = PillPadding)
                    .onGloballyPositioned { coordinates ->
                        columnHeightPx = coordinates.size.height.toFloat().coerceAtLeast(1f)
                    }
                    .pointerInput(songs, alphabet, letterIndexMap) {
                        detectTapGestures(
                            onPress = { offset ->
                                isTouching = true
                                jumpToLetter(resolveCharFromY(offset.y), force = true)
                                tryAwaitRelease()
                                isTouching = false
                            }
                        )
                    }
                    .pointerInput(songs, alphabet, letterIndexMap) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                isTouching = true
                                jumpToLetter(resolveCharFromY(offset.y), force = true)
                            },
                            onDragEnd = { isTouching = false },
                            onDragCancel = { isTouching = false },
                            onDrag = { change, _ ->
                                change.consume()
                                jumpToLetter(resolveCharFromY(change.position.y))
                            }
                        )
                    }
            ) {
                // Gold capsule marking the letters that are currently on screen
                Box(
                    modifier = Modifier
                        .offset { IntOffset(0, (firstIdx * slotPx).toInt()) }
                        .fillMaxWidth()
                        .height(with(density) { ((lastIdx - firstIdx + 1) * slotPx).toDp() })
                        .alpha(indicatorAlpha)
                        .clip(RoundedCornerShape(11.dp))
                        .background(RangeHighlight)
                )

                Column(modifier = Modifier.fillMaxSize()) {
                    alphabet.forEach { char ->
                        val hasSongs = letterIndexMap.containsKey(char)
                        val inRange = char in alphabet.subList(firstIdx, lastIdx + 1)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = char.toString(),
                                fontSize = 10.sp,
                                fontWeight = if (inRange && indicatorAlpha > 0.5f) FontWeight.Bold else FontWeight.Medium,
                                color = when {
                                    inRange && indicatorAlpha > 0.5f -> Color.White
                                    hasSongs -> LetterColor
                                    else -> LetterColor.copy(alpha = 0.40f)
                                }
                            )
                        }
                    }
                }
            }
        }

        // Round thumb on the edge of the pill, follows the finger or the list position
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset {
                    val centerY = if (isTouching) touchYPx else (firstIdx + 0.5f) * slotPx
                    val radius = 7.dp.toPx()
                    IntOffset(x = 1.dp.roundToPx(), y = (paddingPx + centerY - radius).toInt())
                }
                .size(14.dp)
                .alpha(indicatorAlpha)
                .clip(CircleShape)
                .background(ThumbColor)
        )

        // Big round bubble with the letter, only while dragging on the pill
        if (isTouching && selectedLetter != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset {
                        val x = -(BubbleSize + 34.dp).roundToPx()
                        val y = (paddingPx + touchYPx - BubbleSize.toPx() / 2f).toInt()
                        IntOffset(x, y)
                    }
                    .size(BubbleSize)
                    .clip(CircleShape)
                    .background(BubbleColor),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = selectedLetter.toString(),
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White
                )
            }
        }
    }
}

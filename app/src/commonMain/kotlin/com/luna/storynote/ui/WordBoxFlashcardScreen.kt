package com.luna.storynote.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.storynote.BookStudioController
import com.luna.storynote.model.CollectedWordCard
import com.luna.storynote.model.StudioUiState
import com.luna.storynote.ui.icons.IconChevronBack
import com.luna.storynote.ui.icons.IconWordBoxDeck
import com.luna.storynote.ui.motion.springPressScale

/**
 * `字词盒` Flashcard Deck:
 * - Front side hides Pinyin so the 7-year-old tests pure character recognition.
 * - Tapping flips the card in 3D (`rotationY`) to reveal Pinyin AND plays the child's own recorded sentence.
 */
@Composable
internal fun WordBoxFlashcardScreen(
    uiState: StudioUiState,
    controller: BookStudioController,
    bookFont: FontFamily,
    initialFlippedWords: Set<String> = emptySet(),
) {
    val flippedMap = remember(initialFlippedWords) {
        mutableStateMapOf<String, Boolean>().apply {
            initialFlippedWords.forEach { put(it, true) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularChromeIconButton(
                onClick = { controller.returnToShelf() },
                modifier = Modifier
                    .testTag("back_button")
                    .semantics { contentDescription = "返回" },
            ) {
                IconChevronBack(color = InkPrimary, size = 18.dp)
            }
            Text(
                text = "字词盒",
                fontFamily = bookFont,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = InkPrimary,
            )
            Spacer(Modifier.size(40.dp))
        }

        Spacer(Modifier.height(22.dp))

        if (uiState.collectedWords.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = BookPaper,
                    border = BorderStroke(1.dp, BookOutline),
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 340.dp)
                            .padding(horizontal = 28.dp, vertical = 28.dp)
                            .semantics { contentDescription = "点故事里的字，收进字词盒" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        IconWordBoxDeck(filled = false, color = InkSubtle, size = 36.dp)
                        RubyCoverPlateTitle(
                            title = "点故事里的字，收进字词盒",
                            bookFont = bookFont,
                        )
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 210.dp),
                contentPadding = PaddingValues(bottom = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(uiState.collectedWords, key = { it.word }) { card ->
                    val isFlipped = flippedMap[card.word] == true
                    FlippableWordCard(
                        card = card,
                        isFlipped = isFlipped,
                        initialFlipped = card.word in initialFlippedWords,
                        bookFont = bookFont,
                        onFlip = {
                            val next = !isFlipped
                            flippedMap[card.word] = next
                            if (next) {
                                controller.playCollectedWordExample(card)
                            } else {
                                controller.stopAudioPlayback()
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FlippableWordCard(
    card: CollectedWordCard,
    isFlipped: Boolean,
    initialFlipped: Boolean = false,
    bookFont: FontFamily,
    onFlip: () -> Unit,
) {
    val isInstantFlipped = isFlipped && initialFlipped
    val pinyinFont = rememberPlatformPinyinFontFamily()
    val rotY by animateFloatAsState(
        targetValue = if (isFlipped) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.76f, stiffness = 340f),
        label = "cardFlip",
    )
    val effectiveRotY = if (isInstantFlipped) 180f else rotY

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .graphicsLayer {
                rotationY = effectiveRotY
                cameraDistance = 14f * density
            }
            .clip(RoundedCornerShape(22.dp))
            .springPressScale(pressedScale = 0.96f, onClick = onFlip),
        shape = RoundedCornerShape(22.dp),
        color = if (effectiveRotY <= 90f) BookPaper else BookPaperWarm,
        border = BorderStroke(1.5.dp, if (effectiveRotY <= 90f) BookOutline else JadeInk.copy(alpha = 0.5f)),
        shadowElevation = 5.dp,
    ) {
        if (effectiveRotY <= 90f) {
            val isEngCard = card.word.any { it.isLetter() && it.code < 128 }
            Box(
                Modifier.fillMaxSize().padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = card.word,
                    fontFamily = bookFont,
                    fontSize = when {
                        !isEngCard -> 42.sp
                        card.word.length <= 7 -> 32.sp
                        else -> 24.sp
                    },
                    fontWeight = FontWeight.Bold,
                    color = InkPrimary,
                    letterSpacing = if (isEngCard) 0.5.sp else 4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            val isEngCard = card.word.any { it.isLetter() && it.code < 128 }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { rotationY = 180f }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = card.pinyins.joinToString(" "),
                        fontFamily = pinyinFont,
                        fontSize = if (isEngCard) 13.5.sp else 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = JadeInk,
                        textAlign = TextAlign.Center,
                        maxLines = if (isEngCard) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = card.word,
                        fontFamily = bookFont,
                        fontSize = when {
                            isEngCard && card.word.length > 9 -> 22.sp
                            isEngCard -> 26.sp
                            card.word.length >= 4 -> 28.sp
                            else -> 30.sp
                        },
                        fontWeight = FontWeight.Bold,
                        color = InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (card.sentenceText.isNotBlank()) {
                    val excerpt = remember(card.sentenceText, card.word) {
                        buildWordExcerpt(card.sentenceText, card.word, maxChars = 26)
                    }
                    val annotated = buildAnnotatedString {
                        val idx = excerpt.indexOf(card.word)
                        if (idx >= 0) {
                            append(excerpt.substring(0, idx))
                            withStyle(SpanStyle(color = Vermilion, fontWeight = FontWeight.Bold)) {
                                append(card.word)
                            }
                            append(excerpt.substring(idx + card.word.length))
                        } else {
                            append(excerpt)
                        }
                    }
                    Text(
                        text = annotated,
                        fontFamily = bookFont,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        color = InkSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Extracts a compact excerpt centered around [word] so long clauses never clip the target word
 * off the back of a Word Box flashcard.
 */
internal fun buildWordExcerpt(sentence: String, word: String, maxChars: Int = 26): String {
    val trimmed = sentence.trim()
    if (trimmed.isEmpty() || maxChars <= 0) return ""
    if (trimmed.length <= maxChars) return trimmed
    if (word.isBlank()) {
        return if (maxChars <= 1) trimmed.take(maxChars) else trimmed.take(maxChars - 1) + "…"
    }
    val idx = trimmed.indexOf(word)
    if (idx < 0) {
        return if (maxChars <= 1) trimmed.take(maxChars) else trimmed.take(maxChars - 1) + "…"
    }
    if (word.length >= maxChars) return word

    val windowWidth = (maxChars - 2).coerceAtLeast(word.length)
    val extra = windowWidth - word.length
    var start = (idx - extra / 2).coerceAtLeast(0)
    var end = (start + windowWidth).coerceAtMost(trimmed.length)
    start = (end - windowWidth).coerceAtLeast(0)

    while (true) {
        val leadEllipsis = if (start > 0) 1 else 0
        val trailEllipsis = if (end < trimmed.length) 1 else 0
        if (leadEllipsis + (end - start) + trailEllipsis >= maxChars) break
        if (end < trimmed.length) {
            end++
        } else if (start > 0) {
            start--
        } else {
            break
        }
    }

    return buildString {
        if (start > 0) append('…')
        append(trimmed, start, end)
        if (end < trimmed.length) append('…')
    }
}

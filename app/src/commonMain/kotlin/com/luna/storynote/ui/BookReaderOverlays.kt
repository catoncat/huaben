package com.luna.storynote.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.storynote.model.BookIllustration
import com.luna.storynote.model.StoryParagraphGroup
import com.luna.storynote.ui.icons.IconCloseCross
import com.luna.storynote.ui.icons.IconRotateCcw
import com.luna.storynote.ui.icons.IconSparkStar
import com.luna.storynote.ui.motion.springPressScale

internal sealed interface ScrollStoryItem {
    val key: String
    val sceneIndex: Int

    data object TitleHeader : ScrollStoryItem {
        override val key: String = "story_title_header"
        override val sceneIndex: Int = 0
    }

    data object EmptyPrompt : ScrollStoryItem {
        override val key: String = "story_empty_prompt"
        override val sceneIndex: Int = 0
    }

    data class SceneArtwork(
        override val sceneIndex: Int,
        val illustration: BookIllustration?,
        val isIllustrating: Boolean,
    ) : ScrollStoryItem {
        override val key: String = "scene_art_$sceneIndex"
    }

    data class Paragraph(
        override val sceneIndex: Int,
        val paragraphIndex: Int,
        val group: StoryParagraphGroup,
    ) : ScrollStoryItem {
        override val key: String = "para_${sceneIndex}_${paragraphIndex}_${group.clauses.firstOrNull()?.id.orEmpty()}"
    }

    data class EndFlourish(override val sceneIndex: Int) : ScrollStoryItem {
        override val key: String = "story_end_flourish"
    }
}

@Composable
internal fun VoiceSparkOverlayPill(
    visible: Boolean,
    sparkQuestion: String?,
    onSpeakQuestion: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(initialScale = 0.94f),
        exit = fadeOut() + scaleOut(targetScale = 0.94f),
        modifier = modifier,
    ) {
        val sparkText = if (!sparkQuestion.isNullOrBlank()) sparkQuestion else "思考中…"
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = JadeSoft.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, JadeInk.copy(alpha = 0.28f)),
            shadowElevation = 6.dp,
            modifier = Modifier
                .widthIn(max = 420.dp)
                .testTag("voice_spark_pill")
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    if (!sparkQuestion.isNullOrBlank()) onSpeakQuestion(sparkQuestion)
                },
        ) {
            Row(
                modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconSparkStar(color = JadeInk, size = 16.dp)
                Text(
                    text = sparkText,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = InkPrimary,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!sparkQuestion.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .testTag("voice_spark_close")
                            .semantics { contentDescription = "关闭灵感" }
                            .springPressScale(pressedScale = 0.88f, onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconCloseCross(color = InkSubtle, size = 13.dp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun UndoEraseBannerPill(
    visible: Boolean,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(initialScale = 0.92f),
        exit = fadeOut() + scaleOut(targetScale = 0.92f),
        modifier = modifier,
    ) {
        Surface(
            shape = CircleShape,
            color = InkPrimary,
            shadowElevation = 6.dp,
            modifier = Modifier
                .clip(CircleShape)
                .testTag("undo_erase_button")
                .springPressScale(onClick = onUndo),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconRotateCcw(color = BookPaper, size = 14.dp)
                Text(
                    text = "撤回擦除",
                    color = BookPaper,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
internal fun WholeBookAiStatusBanner(
    isBusy: Boolean,
    undoSummary: String?,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = isBusy || !undoSummary.isNullOrBlank(),
        enter = fadeIn() + scaleIn(initialScale = 0.94f),
        exit = fadeOut() + scaleOut(targetScale = 0.94f),
        modifier = modifier,
    ) {
        Surface(
            shape = CircleShape,
            color = if (isBusy) JadeSoft.copy(alpha = 0.97f) else InkPrimary,
            border = if (isBusy) BorderStroke(1.dp, JadeInk.copy(alpha = 0.35f)) else null,
            shadowElevation = 6.dp,
            modifier = Modifier.testTag("whole_book_ai_status_banner"),
        ) {
            Row(
                modifier = Modifier.padding(start = 13.dp, end = if (isBusy) 14.dp else 8.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconSparkStar(color = if (isBusy) JadeInk else HighlightSun, size = 14.dp)
                Text(
                    text = if (isBusy) "AI 正在整理整本书…" else undoSummary.orEmpty(),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isBusy) InkPrimary else BookPaper,
                )
                if (!isBusy && !undoSummary.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(BookPaper.copy(alpha = 0.16f))
                            .testTag("whole_book_ai_undo")
                            .semantics { contentDescription = "撤回AI整理" }
                            .springPressScale(pressedScale = 0.92f, onClick = onUndo)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconRotateCcw(color = HighlightSun, size = 12.dp)
                        Text(
                            text = "撤回",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = HighlightSun,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReaderTopChromeOverlay(
    visible: Boolean,
    isNarrowPhone: Boolean,
    hasContent: Boolean,
    isFullBookPlaying: Boolean,
    isAiConfigured: Boolean,
    isIllustratingThisPage: Boolean,
    isIllustratingAnyPage: Boolean,
    isWholeBookAiEditing: Boolean,
    onBack: () -> Unit,
    onToggleReadAlong: () -> Unit,
    onIllustratePage: () -> Unit,
    onOpenWholeBookAi: () -> Unit,
    onOpenTimeMachine: () -> Unit,
    onOpenFullTextEditor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            CircularChromeIconButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .testTag("back_button")
                    .semantics { contentDescription = "返回" },
            ) {
                com.luna.storynote.ui.icons.IconChevronBack(color = InkPrimary, size = 18.dp)
            }
            ReaderActionPill(
                hasContent = hasContent,
                isFullBookPlaying = isFullBookPlaying,
                isAiConfigured = isAiConfigured,
                isIllustratingThisPage = isIllustratingThisPage,
                isIllustratingAnyPage = isIllustratingAnyPage,
                isWholeBookAiEditing = isWholeBookAiEditing,
                onToggleReadAlong = onToggleReadAlong,
                onIllustratePage = onIllustratePage,
                onOpenWholeBookAi = onOpenWholeBookAi,
                onOpenTimeMachine = onOpenTimeMachine,
                onOpenFullTextEditor = onOpenFullTextEditor,
                compact = isNarrowPhone,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

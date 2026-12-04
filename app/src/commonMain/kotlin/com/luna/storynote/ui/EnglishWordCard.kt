package com.luna.storynote.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.storynote.BookStudioController
import com.luna.storynote.literacy.EnglishWordDictionary
import com.luna.storynote.model.ActiveWordInspection
import com.luna.storynote.model.MicIntent
import com.luna.storynote.model.StudioUiState
import com.luna.storynote.ui.icons.IconCloseCross
import com.luna.storynote.ui.icons.IconMicCapsule
import com.luna.storynote.ui.icons.IconSpeakerMandarin
import com.luna.storynote.ui.icons.IconWordBoxDeck
import com.luna.storynote.ui.motion.ModalPaperSheet
import com.luna.storynote.ui.motion.StorySprings
import com.luna.storynote.ui.motion.springPressScale

/**
 * English word inspection card shown when tapping any English word in a storybook.
 * Mirrors the tactile warm-paper craft of [TianZiGeWordOverlay] with IPA phonetics,
 * phonics syllable tiles, offline/AI Chinese meaning, Word Box bookmarking, and voice swap.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EnglishWordCardOverlay(
    inspection: ActiveWordInspection,
    uiState: StudioUiState,
    controller: BookStudioController,
    bookFont: FontFamily,
) {
    val pinyinFont = rememberPlatformPinyinFontFamily()
    val word = inspection.span.word
    val entry = inspection.englishEntry
    val syllables = remember(word, entry?.syllables) {
        entry?.syllables?.takeIf { it.isNotEmpty() } ?: EnglishWordDictionary.splitSyllables(word)
    }
    val ipa = entry?.ipa.orEmpty()
    val meaningZh = entry?.meaningZh.orEmpty()
    val lemma = entry?.lemma?.takeIf { !it.equals(word, ignoreCase = true) }

    val isCollected = uiState.collectedWords.any { it.word.equals(word, ignoreCase = true) }
    val isListeningForWordSwap = uiState.activeMicIntent is MicIntent.ReplaceWord
    val bookmarkScale = remember { Animatable(1f) }
    LaunchedEffect(isCollected) {
        if (isCollected) {
            bookmarkScale.snapTo(1.24f)
            bookmarkScale.animateTo(1f, animationSpec = StorySprings.BookmarkBounce)
        }
    }

    ModalPaperSheet(onDismiss = { controller.dismissSelectionAndPopovers() }, scrimMaxAlpha = 0.38f) {
        Surface(
            modifier = Modifier
                .padding(20.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .testTag("english_word_sheet")
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            shape = RoundedCornerShape(26.dp),
            color = BookPaper,
            border = BorderStroke(1.5.dp, BookOutline),
            shadowElevation = 16.dp,
        ) {
            Column(modifier = Modifier.padding(22.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = word,
                            fontFamily = bookFont,
                            fontSize = if (word.length > 11) 26.sp else 32.sp,
                            fontWeight = FontWeight.Bold,
                            color = InkPrimary,
                            modifier = Modifier.testTag("word_sheet_tab_0"),
                        )
                        if (ipa.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = ipa,
                                fontFamily = pinyinFont,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = InkPinyin,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularChromeIconButton(
                            onClick = { controller.env.speakStandardWord(word) },
                            containerColor = BookPaperWarm,
                            modifier = Modifier.testTag("word_sheet_speak").semantics { contentDescription = "读音" },
                        ) { IconSpeakerMandarin(color = InkPrimary, size = 19.dp) }
                        CircularChromeIconButton(
                            onClick = { controller.toggleCollectWord(inspection) },
                            containerColor = if (isCollected) JadeSoft else BookPaperWarm,
                            modifier = Modifier
                                .graphicsLayer { scaleX = bookmarkScale.value; scaleY = bookmarkScale.value }
                                .testTag("word_sheet_collect")
                                .semantics { contentDescription = "加入字词盒" },
                        ) { IconWordBoxDeck(filled = isCollected, color = if (isCollected) JadeInk else InkPrimary, size = 19.dp) }
                        CircularChromeIconButton(
                            onClick = { controller.dismissSelectionAndPopovers() },
                            containerColor = BookPaperWarm,
                            modifier = Modifier.testTag("word_sheet_close").semantics { contentDescription = "关闭" },
                        ) { IconCloseCross(color = InkSubtle, size = 15.dp) }
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Phonics syllable breakdown tiles
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    syllables.forEachIndexed { idx, syl ->
                        if (idx > 0) {
                            Text(
                                text = "·",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = InkSubtle,
                                modifier = Modifier.align(Alignment.CenterVertically),
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (syllables.size == 1) VermilionSoft else BookPaperWarm,
                            border = BorderStroke(1.dp, if (syllables.size == 1) Vermilion.copy(alpha = 0.45f) else BookOutline),
                        ) {
                            Text(
                                text = syl,
                                fontFamily = pinyinFont,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (syllables.size == 1) Vermilion else InkPrimary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Meaning card (offline dictionary instant + AI online lookup fallback)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = BookPaperWarm,
                    border = BorderStroke(1.dp, BookOutline.copy(alpha = 0.8f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val meaningText = when {
                            meaningZh.isNotBlank() -> meaningZh
                            inspection.isLookingUpEnglish -> "正在查询词典…"
                            else -> "离线词典未收录（配置 AI 后可自动查生词）"
                        }
                        Text(
                            text = meaningText,
                            fontSize = if (meaningZh.isNotBlank()) 17.sp else 13.5.sp,
                            fontWeight = if (meaningZh.isNotBlank()) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (meaningZh.isNotBlank()) InkPrimary else InkSubtle,
                        )
                        if (lemma != null) {
                            Text(
                                text = "原形：$lemma",
                                fontSize = 12.5.sp,
                                color = InkSecondary,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = BookRuleLine, thickness = 1.dp)
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val softCand = inspection.softSuggestion?.trim()?.takeIf { it.isNotEmpty() && !it.equals(word, ignoreCase = true) }
                    if (softCand != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = HighlightSun,
                            border = BorderStroke(1.dp, TianZiRed),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .springPressScale(pressedScale = 0.92f) {
                                    controller.applyHomophoneReplacement(inspection, softCand)
                                },
                        ) {
                            Text(
                                text = "改为 $softCand",
                                fontFamily = bookFont,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = InkPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    } else {
                        Spacer(Modifier.width(4.dp))
                    }

                    Surface(
                        shape = CircleShape,
                        color = if (isListeningForWordSwap) InkPrimary else Vermilion,
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .testTag("word_sheet_mic")
                            .semantics { contentDescription = "重念换词" }
                            .springPressScale(pressedScale = 0.92f) {
                                if (isListeningForWordSwap) controller.stopRecording()
                                else controller.startRespeakWord(inspection.clauseId, inspection.span)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IconMicCapsule(color = Color.White, size = 16.dp)
                            Text(
                                text = if (isListeningForWordSwap) "正在听…" else "重念换词",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

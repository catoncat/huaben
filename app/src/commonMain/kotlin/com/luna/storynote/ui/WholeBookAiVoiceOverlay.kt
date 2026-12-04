package com.luna.storynote.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.storynote.ui.icons.IconCloseCross
import com.luna.storynote.ui.icons.IconMicCapsule
import com.luna.storynote.ui.icons.IconPenLine
import com.luna.storynote.ui.icons.IconSparkStar
import com.luna.storynote.ui.motion.springPressScale

/**
 * Voice-first whole-book AI assistant floating right over the bottom of the storybook page.
 * Kids never have to leave their story or type on a keyboard: tap once to speak any whole-book
 * change, or tap one-click smart layout cleanup, with instant in-place update + undo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WholeBookAiVoiceSheet(
    isListeningVoice: Boolean,
    liveDraftText: String,
    isApplyingAi: Boolean,
    onToggleVoiceCommand: () -> Unit,
    onOneTapPolish: () -> Unit,
    onRunPresetInstruction: (String) -> Unit,
    onOpenManualKeyboardEditor: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.24f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (!isListeningVoice) onDismiss()
            }
            .testTag("whole_book_ai_sheet"),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp, bottomStart = 22.dp, bottomEnd = 22.dp),
            color = BookPaper,
            border = BorderStroke(1.dp, BookOutline),
            shadowElevation = 14.dp,
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 16.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        IconSparkStar(color = JadeInk, size = 18.dp)
                        Text(
                            text = "AI 帮我改整本书",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = InkPrimary,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(BookPaperWarm)
                            .testTag("whole_book_ai_close")
                            .semantics { contentDescription = "关闭AI改书" }
                            .springPressScale(pressedScale = 0.90f, onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconCloseCross(color = InkSecondary, size = 13.dp)
                    }
                }

                // Big child-friendly voice command button right on the book page
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (isListeningVoice) Vermilion else VermilionSoft,
                    border = BorderStroke(1.4.dp, if (isListeningVoice) Vermilion else Vermilion.copy(alpha = 0.42f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .testTag("whole_book_ai_voice_button")
                        .semantics { contentDescription = "语音告诉AI怎么改书" }
                        .springPressScale(pressedScale = 0.96f, enabled = !isApplyingAi, onClick = onToggleVoiceCommand),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 15.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            IconMicCapsule(
                                color = if (isListeningVoice) Color.White else Vermilion,
                                size = 20.dp,
                            )
                            Text(
                                text = when {
                                    isListeningVoice -> "正在听… 说完点这里立即修改"
                                    else -> "点一下，直接开口说怎么改"
                                },
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isListeningVoice) Color.White else Vermilion,
                            )
                        }
                        if (isListeningVoice && liveDraftText.isNotBlank()) {
                            Text(
                                text = "「$liveDraftText」",
                                fontSize = 14.sp,
                                color = Color.White.copy(alpha = 0.95f),
                                textAlign = TextAlign.Center,
                            )
                        } else if (!isListeningVoice) {
                            Text(
                                text = "比如：“把英文碎句合成完整句子”“把小恐龙都改成蓝色”",
                                fontSize = 12.sp,
                                color = InkSecondary,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                // One-tap smart polish + kid-friendly quick chips (zero typing)
                Surface(
                    shape = CircleShape,
                    color = JadeSoft,
                    border = BorderStroke(1.dp, JadeInk.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .testTag("whole_book_ai_one_tap_polish")
                        .semantics { contentDescription = "一键整理排版" }
                        .springPressScale(pressedScale = 0.96f, enabled = !isListeningVoice && !isApplyingAi, onClick = onOneTapPolish),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconSparkStar(color = JadeInk, size = 15.dp)
                        Text(
                            text = "一键整理排版（合碎句 · 修标点 · 分自然段）",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = JadeInk,
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val quickPrompts = listOf(
                        "合好英文碎句并顺一下" to "把拆碎的英文句子合并成自然完整的句子，修正拼写和标点，保留原意和语种",
                        "给人物对话分段" to "保留原故事内容，把人物说的话和动作理顺并按自然段落清晰分段",
                        "帮我起个好听书名" to "正文只做轻微标点整理，根据全书内容起一个可爱有画面感的简短书名",
                    )
                    for ((label, prompt) in quickPrompts) {
                        Surface(
                            shape = CircleShape,
                            color = BookPaperWarm,
                            border = BorderStroke(1.dp, BookOutline),
                            modifier = Modifier
                                .clip(CircleShape)
                                .springPressScale(pressedScale = 0.94f, enabled = !isListeningVoice && !isApplyingAi) {
                                    onRunPresetInstruction(prompt)
                                },
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = InkSecondary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .testTag("whole_book_ai_open_keyboard")
                        .springPressScale(pressedScale = 0.94f, onClick = onOpenManualKeyboardEditor)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconPenLine(color = InkSubtle, size = 12.dp)
                    Text(
                        text = "家长手动改字",
                        fontSize = 11.5.sp,
                        color = InkSubtle,
                    )
                }
            }
        }
    }
}

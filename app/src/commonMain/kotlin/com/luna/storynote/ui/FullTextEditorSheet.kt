package com.luna.storynote.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.storynote.ai.FullBookAiEditResult
import com.luna.storynote.literacy.FullTextAudioAligner
import com.luna.storynote.model.StoryBook
import com.luna.storynote.ui.icons.IconRotateCcw
import com.luna.storynote.ui.icons.IconSparkStar
import com.luna.storynote.ui.motion.springPressScale
import kotlinx.coroutines.launch

@Composable
internal fun FullTextEditorSheet(
    book: StoryBook,
    bookFont: FontFamily,
    isAiConfigured: Boolean = false,
    onAiPolish: suspend (currentTitle: String, currentBody: String) -> FullBookAiEditResult = { _, _ ->
        FullBookAiEditResult(applied = false, errorMessage = "AI 未配置")
    },
    onAiEditWithInstruction: suspend (currentTitle: String, currentBody: String, instruction: String) -> FullBookAiEditResult = { _, _, _ ->
        FullBookAiEditResult(applied = false, errorMessage = "AI 未配置")
    },
    onCancel: () -> Unit,
    onSave: (newTitle: String, newFullText: String) -> Unit,
) {
    val initialBody = remember(book.id, book.updatedAtMs) {
        FullTextAudioAligner.renderEditableFullText(book)
    }
    var titleDraft by remember(book.id, book.updatedAtMs) { mutableStateOf(book.title) }
    var bodyDraft by remember(book.id, book.updatedAtMs) { mutableStateOf(initialBody) }

    val coroutineScope = rememberCoroutineScope()
    var aiInstruction by remember(book.id) { mutableStateOf("") }
    var isAiBusy by remember(book.id) { mutableStateOf(false) }
    var aiFeedback by remember(book.id) { mutableStateOf<String?>(null) }
    var aiError by remember(book.id) { mutableStateOf<String?>(null) }
    var preAiBackup by remember(book.id) { mutableStateOf<Pair<String, String>?>(null) }

    fun applyAiResult(result: FullBookAiEditResult, beforeTitle: String, beforeBody: String) {
        if (result.applied && !result.body.isNullOrBlank()) {
            preAiBackup = beforeTitle to beforeBody
            result.title?.takeIf { it.isNotBlank() }?.let { titleDraft = it }
            bodyDraft = result.body
            aiFeedback = result.summary?.ifBlank { "已完成全书整理" } ?: "已完成全书整理"
            aiError = null
        } else {
            aiError = result.errorMessage ?: "AI 整理未成功，请稍后重试"
        }
    }

    fun runAiPolish() {
        if (isAiBusy) return
        val beforeTitle = titleDraft
        val beforeBody = bodyDraft
        isAiBusy = true
        aiError = null
        coroutineScope.launch {
            val res = runCatching { onAiPolish(beforeTitle, beforeBody) }
                .getOrElse { FullBookAiEditResult(applied = false, errorMessage = it.message ?: "AI 整理失败") }
            isAiBusy = false
            applyAiResult(res, beforeTitle, beforeBody)
        }
    }

    fun runAiCustomInstruction() {
        val clean = aiInstruction.trim()
        if (isAiBusy || clean.isEmpty()) return
        val beforeTitle = titleDraft
        val beforeBody = bodyDraft
        isAiBusy = true
        aiError = null
        coroutineScope.launch {
            val res = runCatching { onAiEditWithInstruction(beforeTitle, beforeBody, clean) }
                .getOrElse { FullBookAiEditResult(applied = false, errorMessage = it.message ?: "AI 编辑失败") }
            isAiBusy = false
            if (res.applied) aiInstruction = ""
            applyAiResult(res, beforeTitle, beforeBody)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BookPaper)
            .imePadding()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {}
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                    onCancel()
                    true
                } else {
                    false
                }
            }
            .testTag("full_text_editor_sheet"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BookPaperWarm.copy(alpha = 0.72f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = BookPaper,
                    border = BorderStroke(1.dp, BookOutline),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .clip(CircleShape)
                        .testTag("full_text_cancel")
                        .semantics { contentDescription = "取消" }
                        .springPressScale(pressedScale = 0.92f, onClick = onCancel),
                ) {
                    Text(
                        text = "取消",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = InkSecondary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }

                Text(
                    text = "全文校对与 AI 整理",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = InkPrimary,
                    modifier = Modifier.align(Alignment.Center),
                )

                Surface(
                    shape = CircleShape,
                    color = Vermilion,
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .clip(CircleShape)
                        .testTag("full_text_save")
                        .semantics { contentDescription = "完成" }
                        .springPressScale(pressedScale = 0.92f, enabled = !isAiBusy) {
                            onSave(titleDraft, bodyDraft)
                        },
                ) {
                    Text(
                        text = "完成",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                    )
                }
            }

            HorizontalDivider(color = BookRuleLine, thickness = 1.dp)

            if (isAiConfigured) {
                WholeBookAiEditBar(
                    instruction = aiInstruction,
                    onInstructionChange = { aiInstruction = it },
                    isAiBusy = isAiBusy,
                    aiFeedback = aiFeedback,
                    aiError = aiError,
                    canRevert = preAiBackup != null,
                    onAutoPolish = { runAiPolish() },
                    onSubmitInstruction = { runAiCustomInstruction() },
                    onRevertAi = {
                        preAiBackup?.let { (prevTitle, prevBody) ->
                            titleDraft = prevTitle
                            bodyDraft = prevBody
                            preAiBackup = null
                            aiFeedback = null
                            aiError = null
                        }
                    },
                )
                HorizontalDivider(color = BookRuleLine, thickness = 1.dp)
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.Top,
                ) {
                    BasicTextField(
                        value = titleDraft,
                        onValueChange = { next ->
                            titleDraft = next.replace("\r", "").replace("\n", "")
                        },
                        textStyle = TextStyle(
                            fontFamily = bookFont,
                            fontSize = 24.sp,
                            lineHeight = 34.sp,
                            fontWeight = FontWeight.Bold,
                            color = InkPrimary,
                        ),
                        cursorBrush = SolidColor(Vermilion),
                        maxLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("full_text_title_input")
                            .semantics { contentDescription = "书名" },
                        decorationBox = { innerTextField ->
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (titleDraft.isEmpty()) {
                                    Text(
                                        text = "故事标题",
                                        fontFamily = bookFont,
                                        fontSize = 24.sp,
                                        lineHeight = 34.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = InkSubtle.copy(alpha = 0.6f),
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = BookRuleLine, thickness = 1.dp)
                    Spacer(Modifier.height(18.dp))

                    BasicTextField(
                        value = bodyDraft,
                        onValueChange = { bodyDraft = it },
                        textStyle = TextStyle(
                            fontFamily = bookFont,
                            fontSize = 19.sp,
                            lineHeight = 32.sp,
                            color = InkPrimary,
                            letterSpacing = 0.4.sp,
                        ),
                        cursorBrush = SolidColor(Vermilion),
                        minLines = 12,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("full_text_body_input")
                            .semantics { contentDescription = "故事正文" },
                        decorationBox = { innerTextField ->
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (bodyDraft.isEmpty()) {
                                    Text(
                                        text = "在这里直接修改文字，空行可分段…",
                                        fontFamily = bookFont,
                                        fontSize = 19.sp,
                                        lineHeight = 32.sp,
                                        color = InkSubtle.copy(alpha = 0.65f),
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )

                    Spacer(Modifier.height(40.dp))
                }
            }
        }
    }
}

@Composable
private fun WholeBookAiEditBar(
    instruction: String,
    onInstructionChange: (String) -> Unit,
    isAiBusy: Boolean,
    aiFeedback: String?,
    aiError: String?,
    canRevert: Boolean,
    onAutoPolish: () -> Unit,
    onSubmitInstruction: () -> Unit,
    onRevertAi: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(BookPaperWarm.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isAiBusy) BookPaperWarm else JadeSoft,
                    border = BorderStroke(1.dp, JadeInk.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .clip(CircleShape)
                        .testTag("ai_polish_full_book")
                        .semantics { contentDescription = "AI整理排版" }
                        .springPressScale(pressedScale = 0.94f, enabled = !isAiBusy, onClick = onAutoPolish),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        IconSparkStar(color = JadeInk, size = 14.dp)
                        Text(
                            text = if (isAiBusy) "AI 整理中…" else "AI 整理排版",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = JadeInk,
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = BookPaper,
                    border = BorderStroke(1.dp, BookOutline),
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BasicTextField(
                            value = instruction,
                            onValueChange = { onInstructionChange(it.replace("\n", " ")) },
                            enabled = !isAiBusy,
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 13.5.sp, color = InkPrimary),
                            cursorBrush = SolidColor(Vermilion),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("ai_edit_instruction_input")
                                .semantics { contentDescription = "AI全书编辑指令" },
                            decorationBox = { inner ->
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    if (instruction.isEmpty()) {
                                        Text(
                                            text = "告诉 AI 怎么改全书（如：合并英文碎句、给对话分段）",
                                            fontSize = 12.5.sp,
                                            color = InkSubtle.copy(alpha = 0.72f),
                                            maxLines = 1,
                                        )
                                    }
                                    inner()
                                }
                            },
                        )

                        val canSend = !isAiBusy && instruction.isNotBlank()
                        Surface(
                            shape = CircleShape,
                            color = if (canSend) InkPrimary else BookOutline.copy(alpha = 0.45f),
                            modifier = Modifier
                                .clip(CircleShape)
                                .testTag("ai_edit_instruction_submit")
                                .semantics { contentDescription = "执行AI编辑" }
                                .springPressScale(pressedScale = 0.92f, enabled = canSend, onClick = onSubmitInstruction),
                        ) {
                            Text(
                                text = "执行",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (canSend) BookPaper else InkSubtle,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }

            if (aiFeedback != null || aiError != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = aiError ?: "$aiFeedback（点右上角「完成」保存）",
                        fontSize = 12.sp,
                        color = if (aiError != null) Vermilion else JadeInk,
                        modifier = Modifier.weight(1f),
                    )
                    if (canRevert && aiError == null) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(BookPaper)
                                .testTag("ai_edit_revert")
                                .springPressScale(pressedScale = 0.92f, onClick = onRevertAi)
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            IconRotateCcw(color = InkSecondary, size = 12.dp)
                            Text("撤回 AI 修改", fontSize = 11.5.sp, color = InkSecondary, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

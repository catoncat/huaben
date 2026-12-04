package com.luna.storynote.ai

import com.luna.storynote.PlatformEnvironment
import com.luna.storynote.agent.AgentTaskRole
import com.luna.storynote.agent.ToolBus
import com.luna.storynote.agent.ToolId
import com.luna.storynote.agent.ToolRequest
import com.luna.storynote.agent.ToolResult
import com.luna.storynote.literacy.EnglishDictEntry
import com.luna.storynote.literacy.EnglishWordDictionary
import com.luna.storynote.literacy.FullTextAudioAligner
import com.luna.storynote.model.AiEditUndoBanner
import com.luna.storynote.model.IllustrationStyle
import com.luna.storynote.model.StudioUiState
import com.luna.storynote.model.UiMotionEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

internal class BookAiCoordinator(
    private val env: PlatformEnvironment,
    private val toolBus: ToolBus,
    private val aiGatewayClient: AiGatewayClient,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<StudioUiState>,
    private val refreshBookState: (String, (StudioUiState) -> StudioUiState) -> Unit,
    private val postNotice: (String) -> Unit,
) {
    private val copyEditor = SilentCopyEditorAgent(aiGatewayClient, toolBus)
    private val voiceReviser = VoiceRevisionAgent(aiGatewayClient, toolBus)
    private val fullBookEditor = FullBookAiEditorAgent(aiGatewayClient)
    private val illustrator = IllustrationAgent(aiGatewayClient, toolBus)
    private val voiceSpark = VoiceSparkAgent(aiGatewayClient, toolBus, env)

    private val copyEditJobs = ConcurrentHashMap<String, Job>()
    private val revisionJobs = ConcurrentHashMap<String, Job>()
    private val wholeBookEditJobs = ConcurrentHashMap<String, Job>()
    private val illustrationJobs = ConcurrentHashMap<String, Job>()
    private val sparkJobs = ConcurrentHashMap<String, Job>()
    @Volatile
    private var englishLookupJob: Job? = null

    fun lookupEnglishWord(word: String, clauseId: String, startCharIndex: Int) {
        val cfg = uiState.value.aiConfig
        if (!cfg.isConfigured) return
        englishLookupJob?.cancel()
        englishLookupJob = scope.launch(Dispatchers.IO) {
            val resolved = runCatching {
                val prompt = "请为小学生解释英文单词 \"$word\"，仅返回严格 JSON（不要 markdown 代码块）：" +
                    """{"ipa":"/音标/","syllables":["音节1","音节2"],"meaning_zh":"词性. 简明中文释义（不超过16字）"}"""
                val res = aiGatewayClient.chatWithTools(
                    config = cfg,
                    messages = listOf(
                        ChatMessage("system", "你是少儿双语绘本词典助手，只输出一行合法 JSON。"),
                        ChatMessage("user", prompt),
                    ),
                    temperature = 0.1,
                    maxTokens = 140,
                )
                val raw = res.content.orEmpty().trim()
                val jsonStr = raw.substringAfter('{', "").let { if (it.isNotEmpty()) "{${it.substringBeforeLast('}')}}" else "" }
                if (jsonStr.isBlank()) null
                else {
                    val obj = JSONObject(jsonStr)
                    val ipa = obj.optString("ipa", "").trim()
                    val meaning = obj.optString("meaning_zh", "").trim()
                    val sylArr = obj.optJSONArray("syllables")
                    val syls = if (sylArr != null && sylArr.length() > 0) {
                        (0 until sylArr.length()).mapNotNull { sylArr.optString(it, "").trim().takeIf(String::isNotEmpty) }
                    } else {
                        EnglishWordDictionary.splitSyllables(word)
                    }
                    if (meaning.isNotEmpty() || ipa.isNotEmpty()) {
                        EnglishDictEntry(
                            word = word,
                            ipa = ipa,
                            syllables = syls.ifEmpty { EnglishWordDictionary.splitSyllables(word) },
                            meaningZh = meaning,
                        ).also { EnglishWordDictionary.cacheOnlineEntry(word, it) }
                    } else null
                }
            }.getOrNull()

            uiState.update { st ->
                val cur = st.inspectedWord
                if (cur != null && cur.clauseId == clauseId && cur.span.startCharIndex == startCharIndex && cur.span.word == word) {
                    st.copy(
                        inspectedWord = cur.copy(
                            englishEntry = resolved ?: cur.englishEntry,
                            isLookingUpEnglish = false,
                        ),
                    )
                } else {
                    st
                }
            }
        }
    }

    fun scheduleSilentCopyEdit(bookId: String, targetClauseIds: List<String> = emptyList()) {
        if (!uiState.value.aiConfig.isConfigured) return
        copyEditJobs.compute(bookId) { _, prev ->
            prev?.cancel()
            scope.launch(Dispatchers.IO) {
                delay(COPY_EDIT_DEBOUNCE_MS)
                val cfg = uiState.value.aiConfig
                if (!cfg.isConfigured) return@launch
                val result = runCatching {
                    copyEditor.reviewBook(cfg, bookId, targetClauseIds)
                }.getOrNull() ?: return@launch
                if (result.annotatedClauses > 0 || result.bibleUpdated) {
                    refreshBookState(bookId) { it }
                }
            }
        }
    }

    fun submitVoiceRevision(bookId: String, clauseId: String, instruction: String) {
        val cfg = uiState.value.aiConfig
        if (!cfg.isConfigured || uiState.value.isVoiceRevising) return
        var launched = false
        revisionJobs.compute(bookId) { _, prev ->
            if (prev?.isActive == true) {
                prev
            } else {
                launched = true
                scope.launch(Dispatchers.IO) {
                    try {
                        val res = voiceReviser.reviseClause(cfg, bookId, clauseId, instruction)
                        if (res.applied) {
                            refreshBookState(bookId) { st ->
                                if (st.activeBookId == bookId) {
                                    st.copy(
                                        isVoiceRevising = false,
                                        selectedClauseId = null,
                                        lastMotionEvent = UiMotionEvent.ClauseRevised(clauseId),
                                    )
                                } else {
                                    st
                                }
                            }
                            delay(REVISED_HIGHLIGHT_MS)
                            uiState.update { st ->
                                if (st.activeBookId == bookId && st.lastMotionEvent == UiMotionEvent.ClauseRevised(clauseId)) {
                                    st.copy(lastMotionEvent = UiMotionEvent.None)
                                } else {
                                    st
                                }
                            }
                        } else {
                            uiState.update { st -> if (st.activeBookId == bookId) st.copy(isVoiceRevising = false) else st }
                            if (uiState.value.activeBookId == bookId) {
                                postNotice(AiGatewayClient.redactSecrets(res.errorMessage ?: "修改未成功", cfg.apiKey, cfg.imageApiKey))
                            }
                        }
                    } catch (e: CancellationException) {
                        uiState.update { st -> if (st.activeBookId == bookId) st.copy(isVoiceRevising = false) else st }
                        throw e
                    } catch (e: Exception) {
                        uiState.update { st -> if (st.activeBookId == bookId) st.copy(isVoiceRevising = false) else st }
                        if (uiState.value.activeBookId == bookId) {
                            postNotice(AiGatewayClient.redactSecrets(e.message ?: "修改未成功", cfg.apiKey, cfg.imageApiKey))
                        }
                    }
                }
            }
        }
        if (launched) {
            uiState.update { st -> if (st.activeBookId == bookId) st.copy(isVoiceRevising = true) else st }
        }
    }

    suspend fun polishFullBook(currentTitle: String, currentBody: String): FullBookAiEditResult =
        withContext(Dispatchers.IO) {
            fullBookEditor.autoPolish(uiState.value.aiConfig, currentTitle, currentBody)
        }

    suspend fun editFullBookWithInstruction(
        currentTitle: String,
        currentBody: String,
        instruction: String,
    ): FullBookAiEditResult =
        withContext(Dispatchers.IO) {
            fullBookEditor.editWithInstruction(uiState.value.aiConfig, currentTitle, currentBody, instruction)
        }

    fun applyWholeBookAiEditInPlace(bookId: String, instruction: String? = null) {
        val cfg = uiState.value.aiConfig
        if (!cfg.isConfigured || uiState.value.isWholeBookAiEditing) return
        var launched = false
        wholeBookEditJobs.compute(bookId) { _, prev ->
            if (prev?.isActive == true) prev
            else {
                launched = true
                scope.launch(Dispatchers.IO) {
                    try {
                        val readRes = toolBus.dispatch(
                            AgentTaskRole.USER_DIRECT,
                            ToolRequest(ToolId.READ_BOOK_STATE, mapOf("bookId" to bookId)),
                        ) as? ToolResult.Success
                        val book = readRes?.book
                        if (book == null || book.clauses.isEmpty()) {
                            uiState.update { if (it.activeBookId == bookId) it.copy(isWholeBookAiEditing = false) else it }
                            postNotice("当前故事还没有内容可以整理")
                            return@launch
                        }
                        val renderedBody = FullTextAudioAligner.renderEditableFullText(book)
                        val res = if (instruction.isNullOrBlank()) {
                            fullBookEditor.autoPolish(cfg, book.title, renderedBody)
                        } else {
                            fullBookEditor.editWithInstruction(cfg, book.title, renderedBody, instruction)
                        }
                        if (!res.applied || res.body.isNullOrBlank()) {
                            uiState.update { if (it.activeBookId == bookId) it.copy(isWholeBookAiEditing = false) else it }
                            postNotice(res.errorMessage ?: "AI 整理未成功，请重试")
                            return@launch
                        }
                        val editRes = toolBus.dispatch(
                            AgentTaskRole.USER_DIRECT,
                            ToolRequest(
                                ToolId.EDIT_FULL_TEXT,
                                mapOf(
                                    "bookId" to bookId,
                                    "title" to (res.title?.ifBlank { book.title } ?: book.title),
                                    "fullText" to res.body,
                                ),
                            ),
                        ) as? ToolResult.Success
                        val changed = (editRes?.data?.get("changed") as? Boolean) == true
                        val summary = res.summary?.ifBlank { "已完成全书整理" } ?: "已完成全书整理"
                        var createdBanner: AiEditUndoBanner? = null
                        refreshBookState(bookId) { st ->
                            if (st.activeBookId != bookId) st
                            else {
                                val active = st.activeBook
                                val maxPage = ((active?.paginate()?.size ?: 1) - 1).coerceAtLeast(0)
                                val snapId = if (changed) st.timeMachineSnapshots.firstOrNull()?.id else null
                                val banner = snapId?.let { AiEditUndoBanner(bookId, it, summary) }
                                createdBanner = banner
                                st.copy(
                                    isWholeBookAiEditing = false,
                                    currentPageIndex = st.currentPageIndex.coerceAtMost(maxPage),
                                    cursorAfterClauseId = active?.clauses?.lastOrNull()?.id,
                                    selectedClauseId = null,
                                    inspectedWord = null,
                                    aiEditUndoBanner = banner ?: st.aiEditUndoBanner,
                                )
                            }
                        }
                        if (!changed) {
                            postNotice("故事已经很整齐啦")
                        } else if (createdBanner != null) {
                            val ref = createdBanner
                            delay(WHOLE_BOOK_UNDO_MS)
                            uiState.update { st -> if (st.aiEditUndoBanner === ref) st.copy(aiEditUndoBanner = null) else st }
                        }
                    } catch (e: CancellationException) {
                        uiState.update { if (it.activeBookId == bookId) it.copy(isWholeBookAiEditing = false) else it }
                        throw e
                    } catch (e: Exception) {
                        uiState.update { if (it.activeBookId == bookId) it.copy(isWholeBookAiEditing = false) else it }
                        postNotice(AiGatewayClient.redactSecrets(e.message ?: "AI 整理失败", cfg.apiKey, cfg.imageApiKey))
                    }
                }
            }
        }
        if (launched) {
            uiState.update { st ->
                if (st.activeBookId == bookId) {
                    st.copy(isWholeBookAiEditing = true, selectedClauseId = null, inspectedWord = null, aiEditUndoBanner = null)
                } else st
            }
        }
    }

    fun illustrateCurrentPage(
        pageIndexOverride: Int? = null,
        styleOverride: IllustrationStyle? = null,
    ) {
        val st = uiState.value
        val bookId = st.activeBookId ?: return
        val cfg = st.aiConfig
        if (!cfg.isConfigured || st.illustratingPageIndex != null) return
        val pageIndex = pageIndexOverride ?: st.currentPageIndex
        var launched = false
        illustrationJobs.compute(bookId) { _, prev ->
            if (prev?.isActive == true) {
                prev
            } else {
                launched = true
                scope.launch(Dispatchers.IO) {
                    try {
                        val res = illustrator.illustratePage(cfg, bookId, pageIndex, styleOverride)
                        if (res.success) {
                            refreshBookState(bookId) { cur ->
                                if (cur.activeBookId == bookId) cur.copy(illustratingPageIndex = null) else cur
                            }
                        } else {
                            uiState.update { cur -> if (cur.activeBookId == bookId) cur.copy(illustratingPageIndex = null) else cur }
                            if (uiState.value.activeBookId == bookId) {
                                postNotice(AiGatewayClient.redactSecrets(res.errorMessage ?: "插画生成失败", cfg.apiKey, cfg.imageApiKey))
                            }
                        }
                    } catch (e: CancellationException) {
                        uiState.update { cur -> if (cur.activeBookId == bookId) cur.copy(illustratingPageIndex = null) else cur }
                        throw e
                    } catch (_: Exception) {
                        uiState.update { cur -> if (cur.activeBookId == bookId) cur.copy(illustratingPageIndex = null) else cur }
                        if (uiState.value.activeBookId == bookId) {
                            postNotice("插画生成失败")
                        }
                    }
                }
            }
        }
        if (launched) {
            uiState.update { cur ->
                if (cur.activeBookId == bookId) {
                    cur.copy(illustratingPageIndex = pageIndex, selectedClauseId = null, inspectedWord = null)
                } else {
                    cur
                }
            }
        }
    }

    fun triggerVoiceSpark() {
        val st = uiState.value
        val bookId = st.activeBookId ?: return
        val cfg = st.aiConfig
        if (!cfg.isConfigured || st.isVoiceSparkSpeaking) return
        var launched = false
        sparkJobs.compute(bookId) { _, prev ->
            prev?.cancel()
            launched = true
            scope.launch(Dispatchers.IO) {
                var shownQuestion: String? = null
                try {
                    val res = voiceSpark.spark(cfg, bookId)
                    shownQuestion = res.spokenQuestion
                    if (shownQuestion == null) {
                        uiState.update { cur ->
                            if (cur.activeBookId == bookId) cur.copy(isVoiceSparkSpeaking = false, activeSparkQuestion = null) else cur
                        }
                        if (uiState.value.activeBookId == bookId) {
                            postNotice("灵感语音暂不可用")
                        }
                    } else {
                        uiState.update { cur ->
                            if (cur.activeBookId == bookId) {
                                cur.copy(isVoiceSparkSpeaking = false, activeSparkQuestion = shownQuestion)
                            } else {
                                cur
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    uiState.update { cur ->
                        if (cur.activeBookId == bookId) cur.copy(isVoiceSparkSpeaking = false, activeSparkQuestion = null) else cur
                    }
                    throw e
                } catch (_: Exception) {
                    uiState.update { cur ->
                        if (cur.activeBookId == bookId) cur.copy(isVoiceSparkSpeaking = false, activeSparkQuestion = null) else cur
                    }
                    if (uiState.value.activeBookId == bookId) {
                        postNotice("灵感语音暂不可用")
                    }
                }
                if (shownQuestion != null) {
                    delay(SPARK_QUESTION_VISIBLE_MS)
                    uiState.update { cur ->
                        if (cur.activeBookId == bookId &&
                            !cur.isVoiceSparkSpeaking &&
                            cur.activeSparkQuestion == shownQuestion
                        ) {
                            cur.copy(activeSparkQuestion = null)
                        } else {
                            cur
                        }
                    }
                }
            }
        }
        if (launched) {
            uiState.update { cur ->
                if (cur.activeBookId == bookId) {
                    cur.copy(
                        isVoiceSparkSpeaking = true,
                        activeSparkQuestion = null,
                        selectedClauseId = null,
                        inspectedWord = null,
                    )
                } else {
                    cur
                }
            }
        }
    }

    fun cancelTransientOnSwitch(bookId: String) {
        copyEditJobs.remove(bookId)?.cancel()
        sparkJobs.remove(bookId)?.cancel()
        englishLookupJob?.cancel()
    }

    fun cancelForBook(bookId: String) {
        copyEditJobs.remove(bookId)?.cancel()
        revisionJobs.remove(bookId)?.cancel()
        wholeBookEditJobs.remove(bookId)?.cancel()
        illustrationJobs.remove(bookId)?.cancel()
        sparkJobs.remove(bookId)?.cancel()
        englishLookupJob?.cancel()
    }

    fun cancelAll() {
        listOf(copyEditJobs, revisionJobs, wholeBookEditJobs, illustrationJobs, sparkJobs).forEach { map ->
            map.values.forEach { it.cancel() }
            map.clear()
        }
        englishLookupJob?.cancel()
        env.stopSpeaking()
    }

    companion object {
        const val COPY_EDIT_DEBOUNCE_MS = 1000L
        const val REVISED_HIGHLIGHT_MS = 1800L
        const val SPARK_QUESTION_VISIBLE_MS = 7000L
        const val WHOLE_BOOK_UNDO_MS = 12_000L
    }
}

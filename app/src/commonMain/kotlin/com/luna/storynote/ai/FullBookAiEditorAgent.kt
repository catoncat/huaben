package com.luna.storynote.ai

import com.luna.storynote.model.AiGatewayConfig
import org.json.JSONObject

data class FullBookAiEditResult(
    val applied: Boolean,
    val title: String? = null,
    val body: String? = null,
    val summary: String? = null,
    val errorMessage: String? = null,
)

/**
 * Whole-book AI copy-editor & layout organizer.
 * Supports one-tap smart cleanup (merging fragmented Chinese/English ASR clauses, fixing
 * typos/punctuation, and organizing natural paragraphs) as well as custom natural-language
 * whole-book editing instructions.
 */
class FullBookAiEditorAgent(
    private val aiClient: AiGatewayClient,
) {
    fun autoPolish(
        config: AiGatewayConfig,
        currentTitle: String,
        currentBody: String,
    ): FullBookAiEditResult = runEdit(
        config = config,
        currentTitle = currentTitle,
        currentBody = currentBody,
        instruction = "一键智能整理排版：修复明显的语音识别错别字、口语结巴重复和错误标点；把被拆碎的中文或英文残句合并为流畅完整的自然句；按情节与对话整理出清爽的自然段落（段落间用一个空行分隔）；若当前书名明显被截断（例如只剩半个词）或为“未命名故事”，请顺手给出准确简洁的书名。严格保留原作者原本的故事剧情、童趣口吻与语种（中文保持中文，英文保持英文，中英混排各自整理），不要擅自扩写或编造新情节。",
    )

    fun editWithInstruction(
        config: AiGatewayConfig,
        currentTitle: String,
        currentBody: String,
        instruction: String,
    ): FullBookAiEditResult {
        val clean = instruction.trim()
        if (clean.isEmpty()) {
            return FullBookAiEditResult(applied = false, errorMessage = "请输入修改要求")
        }
        return runEdit(config, currentTitle, currentBody, clean)
    }

    private fun runEdit(
        config: AiGatewayConfig,
        currentTitle: String,
        currentBody: String,
        instruction: String,
    ): FullBookAiEditResult {
        if (!config.isConfigured) {
            return FullBookAiEditResult(applied = false, errorMessage = "AI 未配置")
        }
        if (currentBody.isBlank() && currentTitle.isBlank()) {
            return FullBookAiEditResult(applied = false, errorMessage = "当前还没有可整理的故事内容")
        }

        val systemPrompt = """
            你是儿童绘本《话本本》的全书文字整理与编辑助手。
            请严格按照用户的要求修改整本故事的书名和正文，并仅输出严格合法的 JSON（不要输出 markdown 代码块或任何多余解释）：
            {"title":"整理后的书名","body":"整理后的完整正文（自然段落之间用两个换行 \n\n 分隔）","summary":"不超过22字的一句话改动说明"}
            硬性要求：
            1. 英文句子中单词之间必须保留正常空格，缩写/所有格保持完整（例如 sister's, don't），句子按自然标点完整呈现。
            2. 中文使用标准中文全角标点（，。！？），每段篇幅轻盈适合儿童阅读。
            3. 除非用户明确要求翻译或改写剧情，否则严禁改变原文语种，严禁删掉用户已写好的主要情节。
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("当前书名：${currentTitle.ifBlank { "未命名故事" }}")
            appendLine("当前正文：")
            appendLine(currentBody)
            appendLine()
            appendLine("编辑指令：$instruction")
        }

        val resp = try {
            aiClient.chatWithTools(
                config = config,
                messages = listOf(
                    ChatMessage(role = "system", content = systemPrompt),
                    ChatMessage(role = "user", content = userPrompt),
                ),
                temperature = 0.2,
                maxTokens = 2048,
            )
        } catch (e: Exception) {
            val cleanErr = AiGatewayClient.redactSecrets(e.message ?: "AI 整理失败", config.apiKey, config.imageApiKey)
            return FullBookAiEditResult(applied = false, errorMessage = cleanErr)
        }

        val parsed = parseJsonPayload(resp.content)
            ?: return FullBookAiEditResult(applied = false, errorMessage = "AI 返回格式异常，请重试")

        val nextTitle = parsed.optString("title", "").trim().ifEmpty { currentTitle }
        val nextBody = parsed.optString("body", "").replace("\r\n", "\n").trim()
        val summary = parsed.optString("summary", "").trim().ifEmpty { "已完成全书整理" }
        if (nextBody.isEmpty()) {
            return FullBookAiEditResult(applied = false, errorMessage = "AI 返回的正文为空，已保留原文")
        }
        return FullBookAiEditResult(
            applied = true,
            title = nextTitle,
            body = nextBody,
            summary = summary,
        )
    }

    internal fun parseJsonPayload(rawContent: String?): JSONObject? {
        val raw = rawContent?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull()
    }
}

package com.luna.storynote.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.storynote.BookStudioController
import com.luna.storynote.model.BookPage
import com.luna.storynote.model.MicIntent
import com.luna.storynote.model.StoryBook
import com.luna.storynote.model.StudioUiState
import com.luna.storynote.model.UiMotionEvent
import com.luna.storynote.ui.icons.IconIllustratePage
import com.luna.storynote.ui.icons.IconTimeMachine
import com.luna.storynote.ui.motion.springPressScale

@Composable
internal fun TwoPageIllustratedSpread(
    book: StoryBook,
    page: BookPage,
    illustrationBitmap: ImageBitmap?,
    isIllustrating: Boolean,
    isLastPage: Boolean,
    uiState: StudioUiState,
    controller: BookStudioController,
    bookFont: FontFamily,
    topClearance: Dp = 56.dp,
    onTapPageBlank: () -> Unit = {},
    onFitMeasured: ((contentPx: Int, viewportPx: Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize().background(BookPaper)) {
        Row(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = 28.dp, end = 16.dp, top = topClearance, bottom = 78.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    illustrationBitmap != null -> InteractiveIllustrationSlot(
                        book = book,
                        pageIndex = page.pageIndex,
                        bitmap = illustrationBitmap,
                        isAiConfigured = uiState.isAiConfigured,
                        isIllustratingAny = uiState.illustratingPageIndex != null,
                        onTapArtwork = { page.clauseIds.firstOrNull()?.let { controller.playClauseById(it) } },
                        onRegenerate = { controller.illustrateCurrentPage() },
                        onOpenHistory = { controller.openTimeMachine() },
                        modifier = Modifier.fillMaxSize(),
                    )
                    isIllustrating -> IllustrationGeneratingPlaceholder(
                        pageIndex = page.pageIndex,
                        modifier = Modifier.fillMaxSize(),
                    )
                    uiState.isAiConfigured && book.clauses.isNotEmpty() -> EmptyWatercolorArtFrame(
                        pageIndex = page.pageIndex,
                        enabled = uiState.illustratingPageIndex == null,
                        onRequestIllustrate = { controller.illustrateCurrentPage() },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .width(20.dp)
                    .fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(
                            listOf(BookPaper, Color(0xFFEDE6D8), Color(0xFFE3DAC8), Color(0xFFEDE6D8), BookPaper),
                        ),
                    ),
            )

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                BookPageInterior(
                    book = book,
                    page = page,
                    pageCount = 1,
                    showPortraitPageDots = false,
                    onSelectPage = {},
                    topIllustration = null,
                    isIllustrating = false,
                    generousMargins = false,
                    isLastPage = isLastPage,
                    topClearance = topClearance,
                    bottomMicClearance = 28.dp,
                    onFitMeasured = onFitMeasured,
                    onTapPageBlank = onTapPageBlank,
                    uiState = uiState,
                    controller = controller,
                    bookFont = bookFont,
                )
            }
        }
    }
}

@Composable
internal fun SingleHardcoverPageSheet(
    book: StoryBook,
    page: BookPage,
    pageCount: Int,
    showPortraitPageDots: Boolean,
    onSelectPage: (Int) -> Unit,
    illustrationBitmap: ImageBitmap?,
    isIllustrating: Boolean,
    isLandscapeCentered: Boolean,
    isLastPage: Boolean,
    uiState: StudioUiState,
    controller: BookStudioController,
    bookFont: FontFamily,
    topClearance: Dp = 56.dp,
    onTapPageBlank: () -> Unit = {},
    onFitMeasured: ((contentPx: Int, viewportPx: Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val maxColumnWidth = if (isLandscapeCentered) 640.dp else 620.dp
    Box(
        modifier = modifier.fillMaxSize().background(BookPaper),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(modifier = Modifier.widthIn(max = maxColumnWidth).fillMaxSize()) {
            BookPageInterior(
                book = book,
                page = page,
                pageCount = pageCount,
                showPortraitPageDots = showPortraitPageDots,
                onSelectPage = onSelectPage,
                topIllustration = illustrationBitmap,
                isIllustrating = isIllustrating,
                generousMargins = isLandscapeCentered && illustrationBitmap == null && !isIllustrating,
                isLastPage = isLastPage,
                topClearance = topClearance,
                bottomMicClearance = if (isLandscapeCentered) 28.dp else 32.dp,
                onFitMeasured = onFitMeasured,
                onTapPageBlank = onTapPageBlank,
                uiState = uiState,
                controller = controller,
                bookFont = bookFont,
            )
        }
    }
}

@Composable
private fun BookPageInterior(
    book: StoryBook,
    page: BookPage,
    pageCount: Int,
    showPortraitPageDots: Boolean,
    onSelectPage: (Int) -> Unit,
    topIllustration: ImageBitmap?,
    isIllustrating: Boolean,
    generousMargins: Boolean,
    isLastPage: Boolean,
    topClearance: Dp,
    bottomMicClearance: Dp,
    onFitMeasured: ((contentPx: Int, viewportPx: Int) -> Unit)? = null,
    onTapPageBlank: () -> Unit,
    uiState: StudioUiState,
    controller: BookStudioController,
    bookFont: FontFamily,
) {
    val isSpeakingTitle = uiState.activeMicIntent is MicIntent.SpeakBookTitle
    val replacingClauseId = (uiState.activeMicIntent as? MicIntent.ReplaceClause)?.clauseId
    val draftForFlow = if (uiState.activeMicIntent is MicIntent.WriteAtCursor || replacingClauseId != null) {
        uiState.liveDraftText
    } else ""
    val landedClauseId = (uiState.lastMotionEvent as? UiMotionEvent.ClauseLanded)?.clauseId
    val revisedClauseId = (uiState.lastMotionEvent as? UiMotionEvent.ClauseRevised)?.clauseId
    val voiceRevisingClauseId = (uiState.activeMicIntent as? MicIntent.VoiceRevision)?.clauseId
    val lastClauseOnBook = book.clauses.lastOrNull()?.id
    val cursorAtBookEnd = isLastPage &&
        (uiState.cursorAfterClauseId == null || uiState.cursorAfterClauseId == lastClauseOnBook) &&
        book.clauses.isEmpty()

    var contentHeightPx by remember(page.pageIndex, page.clauseIds.size) { mutableStateOf(0) }
    var viewportHeightPx by remember(page.pageIndex) { mutableStateOf(0) }
    LaunchedEffect(contentHeightPx, viewportHeightPx, page.pageIndex) {
        if (contentHeightPx > 0 && viewportHeightPx > 0) {
            onFitMeasured?.invoke(contentHeightPx, viewportHeightPx)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                val tailId = page.clauseIds.lastOrNull() ?: lastClauseOnBook
                controller.moveCursorAfter(tailId)
                onTapPageBlank()
            },
    ) {
        val compactPage = maxWidth < 460.dp
        val sidePad = when {
            generousMargins -> 36.dp
            compactPage -> 20.dp
            else -> 32.dp
        }
        val illusHeight = if (compactPage) 156.dp else 236.dp

        Column(modifier = Modifier.fillMaxSize()) {
            Spacer(Modifier.height(topClearance))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .onSizeChanged { viewportHeightPx = it.height }
                    .padding(start = sidePad, end = sidePad, top = 4.dp, bottom = 4.dp),
            ) {
                if (topIllustration != null) {
                    InteractiveIllustrationSlot(
                        book = book,
                        pageIndex = page.pageIndex,
                        bitmap = topIllustration,
                        isAiConfigured = uiState.isAiConfigured,
                        isIllustratingAny = uiState.illustratingPageIndex != null,
                        onTapArtwork = { page.clauseIds.firstOrNull()?.let { controller.playClauseById(it) } },
                        onRegenerate = { controller.illustrateCurrentPage() },
                        onOpenHistory = { controller.openTimeMachine() },
                        modifier = Modifier.fillMaxWidth().height(illusHeight),
                    )
                    Spacer(Modifier.height(14.dp))
                } else if (isIllustrating) {
                    IllustrationGeneratingPlaceholder(
                        pageIndex = page.pageIndex,
                        modifier = Modifier.fillMaxWidth().height(illusHeight),
                    )
                    Spacer(Modifier.height(14.dp))
                }

                if (page.pageIndex == 0) {
                    val displayedTitle = if (isSpeakingTitle && uiState.liveDraftText.isNotBlank()) {
                        uiState.liveDraftText
                    } else book.title
                    BookTitleBlock(
                        title = displayedTitle,
                        isSpeakingTitle = isSpeakingTitle,
                        bookFont = bookFont,
                        onPlayTitle = { controller.playBookTitleVoice(book) },
                        onSpeakNewTitle = { controller.startSpeakBookTitle() },
                    )
                    Spacer(Modifier.height(6.dp))
                    HorizontalDivider(color = BookRuleLine, thickness = 1.dp)
                    Spacer(Modifier.height(8.dp))
                }

                if (page.paragraphs.isEmpty() && cursorAtBookEnd) {
                    if (draftForFlow.isBlank() && !uiState.isRecording) {
                        EmptyPageDinoPrompt(bookFont = bookFont)
                    } else {
                        Row(modifier = Modifier.padding(start = 48.dp, top = 8.dp)) {
                            BreathingInkCursorWithDraft(liveDraftText = draftForFlow, bookFont = bookFont)
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.onSizeChanged { contentHeightPx = it.height },
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        for (para in page.paragraphs) {
                            InteractiveRubyParagraph(
                                group = para,
                                bookFont = bookFont,
                                playingSentenceId = uiState.playingClauseId,
                                selectedSentenceId = uiState.selectedClauseId,
                                inspectedSentenceId = uiState.inspectedWord?.clauseId,
                                inspectedWordSpan = uiState.inspectedWord?.span,
                                cursorAfterSentenceId = uiState.cursorAfterClauseId
                                    ?: if (isLastPage) lastClauseOnBook else "__NONE__",
                                liveDraftText = draftForFlow,
                                isReplacingSentenceId = replacingClauseId,
                                justLandedClauseId = landedClauseId,
                                revisedClauseId = revisedClauseId,
                                voiceRevisingClauseId = voiceRevisingClauseId,
                                onTapSentenceDot = { c -> controller.onClauseDotTapped(c) },
                                onTapCharacter = { c, charIdx -> controller.onCharacterTapped(c, charIdx) },
                                onPlaceCursorAfter = { cid -> controller.moveCursorAfter(cid) },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(2.dp))

            PageFooterIndicator(
                pageIndex = page.pageIndex,
                pageCount = pageCount,
                showPortraitPageDots = showPortraitPageDots,
                isJustStamped = uiState.newlyStampedPage == page.pageIndex,
                onSelectPage = onSelectPage,
            )

            Spacer(Modifier.height(bottomMicClearance))
        }
    }
}

@Composable
private fun InteractiveIllustrationSlot(
    book: StoryBook,
    pageIndex: Int,
    bitmap: ImageBitmap,
    isAiConfigured: Boolean,
    isIllustratingAny: Boolean,
    onTapArtwork: () -> Unit,
    onRegenerate: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showMenu by remember(pageIndex, book.activeIllustrationFor(pageIndex)?.id) { mutableStateOf(false) }
    val versionCount = remember(book.illustrations, pageIndex) {
        book.illustrations.count { it.pageIndex == pageIndex }
    }
    val hasMenuOptions = isAiConfigured || versionCount > 1

    Box(
        modifier = modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
            if (showMenu) showMenu = false else onTapArtwork()
        },
        contentAlignment = Alignment.Center,
    ) {
        BookIllustrationPanel(pageIndex = pageIndex, bitmap = bitmap, modifier = Modifier.fillMaxSize())

        if (hasMenuOptions) {
            Surface(
                shape = CircleShape,
                color = BookPaper.copy(alpha = if (showMenu) 0.96f else 0.78f),
                border = BorderStroke(1.dp, BookOutline.copy(alpha = 0.75f)),
                shadowElevation = if (showMenu) 4.dp else 1.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .size(30.dp)
                    .clip(CircleShape)
                    .testTag("illustration_actions_toggle_$pageIndex")
                    .semantics { contentDescription = "插图选项" }
                    .springPressScale(pressedScale = 0.90f) { showMenu = !showMenu },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    IconIllustratePage(color = if (showMenu) Vermilion else InkSecondary, size = 14.dp)
                }
            }
        }

        AnimatedVisibility(
            visible = showMenu && hasMenuOptions,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = BookPaper.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, BookOutline),
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isAiConfigured) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(VermilionSoft)
                                .springPressScale(enabled = !isIllustratingAny) {
                                    showMenu = false
                                    onRegenerate()
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconIllustratePage(color = Vermilion, size = 14.dp)
                            Text("重画这张", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Vermilion)
                        }
                    }
                    if (versionCount > 1) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(BookPaperWarm)
                                .springPressScale {
                                    showMenu = false
                                    onOpenHistory()
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconTimeMachine(color = InkPrimary, size = 14.dp)
                            Text("历史版本($versionCount)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary)
                        }
                    }
                }
            }
        }
    }
}

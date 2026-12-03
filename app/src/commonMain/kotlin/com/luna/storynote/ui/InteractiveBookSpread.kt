package com.luna.storynote.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.storynote.BookStudioController
import com.luna.storynote.decodeFileToImageBitmap
import com.luna.storynote.literacy.RubyClusterer
import com.luna.storynote.model.BookPage
import com.luna.storynote.model.BookPageLayout
import com.luna.storynote.model.StoryBook
import com.luna.storynote.model.StudioUiState
import com.luna.storynote.ui.icons.BraunTactileMicButton
import com.luna.storynote.ui.icons.IconChevronBack
import com.luna.storynote.ui.icons.IconCloseCross
import com.luna.storynote.ui.icons.IconRotateCcw
import com.luna.storynote.ui.icons.IconSparkStar
import com.luna.storynote.ui.motion.isLandscapeSpreadWidth
import com.luna.storynote.ui.motion.pagerPageDepth
import com.luna.storynote.ui.motion.springPressScale
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InteractiveBookSpreadScreen(
    book: StoryBook,
    uiState: StudioUiState,
    controller: BookStudioController,
    bookFont: FontFamily,
) {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(BookPaper),
    ) {
        val isLandscapeSpread = isLandscapeSpreadWidth(maxWidth, maxHeight)
        val isNarrowPhone = maxWidth < 560.dp
        val showDesktopPageChevrons = maxWidth >= 760.dp
        // 用真实的 Ruby 排版单元量字宽/行高（含拼音行、最小字宽、行间距），再算每页行数。
        val density = LocalDensity.current
        var rowHeightPx by remember { mutableStateOf(0f) }
        var charWidthPx by remember { mutableStateOf(0f) }
        val rulerClusters = remember { RubyClusterer.annotateAndCluster("测试一下输入法吧") }
        // 用 layout 以「无约束」方式离屏量一个 Ruby 单元的宽高，不影响布局
        Box(
            modifier = Modifier.layout { measurable, _ ->
                val placeable = measurable.measure(Constraints())
                if (placeable.width > 0 && placeable.height > 0) {
                    charWidthPx = placeable.width / rulerClusters.size.toFloat()
                    rowHeightPx = placeable.height.toFloat()
                }
                layout(0, 0) {}
            },
        ) {
            Row {
                RubyWordGroupsContent(
                    wordGroups = listOf(rulerClusters),
                    bookFont = bookFont,
                    hanziSize = 25.sp,
                    pinyinSize = 12.sp,
                    hanziWeight = FontWeight.Normal,
                    hanziColor = InkPrimary,
                    pinyinColor = InkPinyin,
                )
            }
        }
        // 页内可视高度由渲染后实测（见 onFitMeasured），比任何常量估算都准
        var viewportPx by remember { mutableStateOf(0) }
        val metrics = remember(maxWidth, maxHeight, charWidthPx, rowHeightPx, viewportPx, density) {
            // 正文列有最大宽度（640dp）并居中，按实际列宽算每行字数
            val contentWidth = if (maxWidth > 640.dp) 640.dp else maxWidth
            val sidePad = if (contentWidth < 460.dp) 20.dp else 32.dp
            val usableWidthPx = with(density) { (contentWidth - sidePad * 2 - 8.dp).toPx() }
            val charsPerLine = if (charWidthPx > 1f) {
                (usableWidthPx / charWidthPx).toInt().coerceIn(6, 60)
            } else 14
            val linePx = (if (rowHeightPx > 1f) rowHeightPx else with(density) { 60.dp.toPx() }) +
                with(density) { 8.dp.toPx() }
            val linesPerPage = if (viewportPx > 0) {
                // 实测可视高度 / 实测行高；再留一行余量，保证整行整段都能放下
                ((viewportPx - with(density) { 8.dp.toPx() }) / linePx).toInt().coerceIn(2, 30)
            } else {
                ((with(density) { maxHeight.toPx() } - with(density) { 200.dp.toPx() }) / linePx)
                    .toInt().coerceIn(3, 26)
            }
            charsPerLine to linesPerPage
        }
        // 实测自适应：渲染后若内容比可视区高就减少每页行数，明显偏空就增加，直到刚好铺满
        var lineBias by remember(book.id) { mutableStateOf(0) }
        val fitCallback: (Int, Int) -> Unit = { contentPx, measuredViewport ->
            if (measuredViewport > 0 && kotlin.math.abs(measuredViewport - viewportPx) > 2) {
                viewportPx = measuredViewport
            }
            // 兜底：真的还有溢出就再减一行，宁可留白也不裁切
            if (contentPx - measuredViewport > 4 && lineBias > -6) lineBias -= 1
        }
        val effectiveLines = (metrics.second + lineBias).coerceIn(3, 26)
        val pages = remember(book.clauses, book.title, metrics, effectiveLines) {
            BookPageLayout.charsPerLine = metrics.first
            BookPageLayout.linesPerPage = effectiveLines
            book.paginate()
        }
        val pageCount = pages.size.coerceAtLeast(1)
        val showPortraitPageDots = pageCount > 1 && !showDesktopPageChevrons
        // Top reader chrome stays visible across phones and tablets with dedicated top clearance so artwork is never covered
        val topClearance = if (isNarrowPhone) 44.dp else 40.dp
        val targetPage = uiState.currentPageIndex.coerceIn(0, pageCount - 1)
        val pagerState = rememberPagerState(
            initialPage = targetPage,
            pageCount = { pageCount },
        )

        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
        }

        LaunchedEffect(targetPage, pageCount) {
            if (pagerState.currentPage != targetPage) {
                pagerState.animateScrollToPage(targetPage)
            }
        }

        LaunchedEffect(pagerState.settledPage) {
            if (pagerState.settledPage != uiState.currentPageIndex) {
                controller.setCurrentPage(pagerState.settledPage)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { ev ->
                    val modalOpen = uiState.isRecording ||
                        uiState.inspectedWord != null ||
                        uiState.isTimeMachineOpen ||
                        uiState.isFullTextEditorOpen ||
                        uiState.isParentSettingsOpen
                    if (!modalOpen && ev.type == KeyEventType.KeyDown) {
                        when (ev.key) {
                            Key.DirectionLeft -> {
                                if (pagerState.currentPage > 0) {
                                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                    true
                                } else false
                            }
                            Key.DirectionRight -> {
                                if (pagerState.currentPage < pageCount - 1) {
                                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                    true
                                } else false
                            }
                            else -> false
                        }
                    } else false
                },
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                pageSpacing = 0.dp,
            ) { pageIdx ->
                val page = pages.getOrElse(pageIdx) { BookPage(pageIdx, emptyList()) }
                val activeIllus = book.activeIllustrationFor(page.pageIndex)
                val illusFile = activeIllus?.let { book.illustrationFile(it) }
                val illusBitmap = remember(illusFile?.absolutePath, illusFile?.lastModified()) {
                    illusFile?.let { decodeFileToImageBitmap(it) }
                }
                val isIllustratingThisPage = uiState.illustratingPageIndex == page.pageIndex
                val showEmptyArtFrame = isLandscapeSpread &&
                    illusBitmap == null &&
                    !isIllustratingThisPage &&
                    uiState.isAiConfigured &&
                    book.clauses.isNotEmpty()
                val depthMod = Modifier.pagerPageDepth(pagerState, pageIdx)

                if (isLandscapeSpread && (illusBitmap != null || isIllustratingThisPage || showEmptyArtFrame)) {
                    TwoPageIllustratedSpread(
                        book = book,
                        page = page,
                        illustrationBitmap = illusBitmap,
                        isIllustrating = isIllustratingThisPage,
                        isLastPage = page.pageIndex == pages.lastIndex,
                        uiState = uiState,
                        controller = controller,
                        bookFont = bookFont,
                        topClearance = topClearance,
                        onFitMeasured = fitCallback,
                        modifier = depthMod,
                    )
                } else {
                    SingleHardcoverPageSheet(
                        book = book,
                        page = page,
                        pageCount = pageCount,
                        showPortraitPageDots = showPortraitPageDots,
                        onSelectPage = { target ->
                            scope.launch {
                                pagerState.animateScrollToPage(target.coerceIn(0, pageCount - 1))
                            }
                        },
                        illustrationBitmap = illusBitmap,
                        isIllustrating = isIllustratingThisPage,
                        isLandscapeCentered = isLandscapeSpread,
                        isLastPage = page.pageIndex == pages.lastIndex,
                        uiState = uiState,
                        controller = controller,
                        bookFont = bookFont,
                        topClearance = topClearance,
                        onFitMeasured = fitCallback,
                        modifier = depthMod,
                    )
                }
            }

            if (showDesktopPageChevrons && !uiState.isRecording && pagerState.currentPage > 0) {
                EdgePageTurnControl(
                    isForward = false,
                    onClick = {
                        scope.launch {
                            pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0))
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .testTag("prev_page_button")
                        .semantics { contentDescription = "上一页" },
                )
            }

            if (showDesktopPageChevrons && !uiState.isRecording && pagerState.currentPage < pageCount - 1) {
                EdgePageTurnControl(
                    isForward = true,
                    onClick = {
                        scope.launch {
                            pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(pageCount - 1))
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .testTag("next_page_button")
                        .semantics { contentDescription = "下一页" },
                )
            }

            var dismissedSparkQuestion by remember(uiState.activeSparkQuestion) { mutableStateOf(false) }
            val sparkQuestion = uiState.activeSparkQuestion
            val showSparkPill = !dismissedSparkQuestion && (uiState.isVoiceSparkSpeaking || !sparkQuestion.isNullOrBlank())
            AnimatedVisibility(
                visible = showSparkPill,
                enter = fadeIn() + scaleIn(initialScale = 0.94f),
                exit = fadeOut() + scaleOut(targetScale = 0.94f),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topClearance + 2.dp, start = 20.dp, end = 20.dp),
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
                            if (!sparkQuestion.isNullOrBlank()) {
                                controller.env.speakStandardWord(sparkQuestion)
                            }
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
                                    .springPressScale(pressedScale = 0.88f) {
                                        dismissedSparkQuestion = true
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                IconCloseCross(color = InkSubtle, size = 13.dp)
                            }
                        }
                    }
                }
            }

            val selectedId = uiState.selectedClauseId
            AnimatedVisibility(
                visible = selectedId != null && !uiState.isRecording,
                enter = fadeIn() + scaleIn(initialScale = 0.88f),
                exit = fadeOut() + scaleOut(targetScale = 0.88f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 98.dp),
            ) {
                if (selectedId != null) {
                    FloatingSentenceEditCapsule(
                        showVoiceRevise = uiState.isAiConfigured,
                        isPlayingThisClause = uiState.playingClauseId == selectedId,
                        onPlayClause = { controller.playClauseById(selectedId) },
                        onRespeak = { controller.startRespeakClause(selectedId) },
                        onInsertAfter = { controller.startInsertAfterClause(selectedId) },
                        onTimeMachine = { controller.openTimeMachine(selectedId) },
                        onErase = { controller.eraseClause(selectedId) },
                        onVoiceRevise = { controller.startVoiceRevision(selectedId) },
                        onDismiss = { controller.dismissSelectionAndPopovers() },
                    )
                }
            }

            AnimatedVisibility(
                visible = uiState.undoBanner != null,
                enter = fadeIn() + scaleIn(initialScale = 0.92f),
                exit = fadeOut() + scaleOut(targetScale = 0.92f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 18.dp, bottom = 24.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = InkPrimary,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .testTag("undo_erase_button")
                        .springPressScale { controller.undoEraseClause() },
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

            BraunTactileMicButton(
                isRecording = uiState.isRecording,
                voiceEnergy = uiState.voiceEnergy,
                onClick = { controller.togglePrimaryMicButton() },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 28.dp, bottom = 20.dp)
                    .testTag("mic_button")
                    .semantics { contentDescription = "录音" },
            )
        }

        uiState.inspectedWord?.let { inspection ->
            TianZiGeWordOverlay(
                inspection = inspection,
                uiState = uiState,
                controller = controller,
                bookFont = bookFont,
            )
        }

        // Persistent single-row reader chrome stays reachable even while inspecting a word card
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = if (isLandscapeSpread) 24.dp else 12.dp, vertical = 10.dp),
        ) {
            CircularChromeIconButton(
                onClick = { controller.returnToShelf() },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .testTag("back_button")
                    .semantics { contentDescription = "返回" },
            ) {
                IconChevronBack(color = InkPrimary, size = 18.dp)
            }

            if (!isNarrowPhone) {
                Text(
                    text = "${pagerState.currentPage + 1} / $pageCount",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = InkSubtle,
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            ReaderActionPill(
                hasContent = book.clauses.isNotEmpty(),
                isFullBookPlaying = uiState.isFullBookPlaying,
                isAiConfigured = uiState.isAiConfigured,
                isIllustratingThisPage = uiState.illustratingPageIndex == pagerState.currentPage,
                isIllustratingAnyPage = uiState.illustratingPageIndex != null,
                isVoiceSparkSpeaking = uiState.isVoiceSparkSpeaking,
                onToggleReadAlong = { controller.toggleFullBookReadAlong() },
                onIllustratePage = { controller.illustrateCurrentPage() },
                onTriggerSpark = { controller.triggerVoiceSpark() },
                onOpenTimeMachine = { controller.openTimeMachine() },
                onOpenFullTextEditor = { controller.openFullTextEditor() },
                compact = isNarrowPhone,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }

        if (uiState.isTimeMachineOpen) {
            TimeMachineSheet(
                book = book,
                uiState = uiState,
                controller = controller,
                bookFont = bookFont,
            )
        }

        if (uiState.isFullTextEditorOpen) {
            FullTextEditorSheet(
                book = book,
                bookFont = bookFont,
                onCancel = { controller.closeFullTextEditor() },
                onSave = { newTitle, newFullText -> controller.saveFullTextEdit(newTitle, newFullText) },
            )
        }
    }
}

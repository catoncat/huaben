package com.luna.storynote.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.luna.storynote.BookStudioController
import com.luna.storynote.decodeFileToImageBitmap
import com.luna.storynote.model.MicIntent
import com.luna.storynote.model.StoryBook
import com.luna.storynote.model.StudioUiState
import com.luna.storynote.model.UiMotionEvent
import com.luna.storynote.ui.icons.BraunTactileMicButton
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InteractiveBookSpreadScreen(
    book: StoryBook,
    uiState: StudioUiState,
    controller: BookStudioController,
    bookFont: FontFamily,
) {
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()

    var chromeVisible by remember(book.id) { mutableStateOf(book.clauses.isEmpty()) }
    var fullscreenArt by remember(book.id) { mutableStateOf<ImageBitmap?>(null) }
    var stylePickerTargetPage by remember(book.id) { mutableStateOf<Int?>(null) }
    var showWholeBookAiSheet by remember(book.id) { mutableStateOf(false) }

    val isWholeBookVoiceListening = uiState.activeMicIntent is MicIntent.WholeBookAiEdit
    LaunchedEffect(uiState.isWholeBookAiEditing) {
        if (uiState.isWholeBookAiEditing) showWholeBookAiSheet = false
    }

    val scenes = remember(book.clauses, book.title) { book.paginate() }
    val scrollItems = remember(
        book.clauses,
        book.title,
        book.illustrations,
        book.activeIllustrationIds,
        uiState.illustratingPageIndex,
    ) {
        buildList {
            add(ScrollStoryItem.TitleHeader)
            if (book.clauses.isEmpty()) {
                add(ScrollStoryItem.EmptyPrompt)
            } else {
                for (scene in scenes) {
                    val activeIllus = book.activeIllustrationFor(scene.pageIndex)
                    val isIllusHere = uiState.illustratingPageIndex == scene.pageIndex
                    if (activeIllus != null || isIllusHere) {
                        add(
                            ScrollStoryItem.SceneArtwork(
                                sceneIndex = scene.pageIndex,
                                illustration = activeIllus,
                                isIllustrating = isIllusHere,
                            ),
                        )
                    }
                    scene.paragraphs.forEachIndexed { pIdx, para ->
                        add(ScrollStoryItem.Paragraph(sceneIndex = scene.pageIndex, paragraphIndex = pIdx, group = para))
                    }
                }
                add(ScrollStoryItem.EndFlourish(sceneIndex = scenes.lastOrNull()?.pageIndex ?: 0))
            }
        }
    }

    val isSpeakingTitle = uiState.activeMicIntent is MicIntent.SpeakBookTitle
    val replacingClauseId = (uiState.activeMicIntent as? MicIntent.ReplaceClause)?.clauseId
    val isWritingStory = uiState.activeMicIntent is MicIntent.WriteAtCursor || replacingClauseId != null
    val draftForFlow = if (isWritingStory) uiState.liveDraftText else ""
    val landedClauseId = (uiState.lastMotionEvent as? UiMotionEvent.ClauseLanded)?.clauseId
    val revisedClauseId = (uiState.lastMotionEvent as? UiMotionEvent.ClauseRevised)?.clauseId
    val voiceRevisingClauseId = (uiState.activeMicIntent as? MicIntent.VoiceRevision)?.clauseId
    val lastClauseOnBook = book.clauses.lastOrNull()?.id

    // 结束一次“插一句”录音后，自动把默认续讲位置恢复到故事末尾，避免下次点麦克风意外插到中间
    LaunchedEffect(uiState.isRecording, lastClauseOnBook) {
        if (!uiState.isRecording && uiState.cursorAfterClauseId != lastClauseOnBook) {
            controller.moveCursorAfter(lastClauseOnBook)
        }
    }

    val showTopChrome = chromeVisible || book.clauses.isEmpty()
    val showMicFab = chromeVisible || book.clauses.isEmpty() || uiState.isRecording

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    val latestScrollItems by rememberUpdatedState(scrollItems)
    val latestUiState by rememberUpdatedState(uiState)

    LaunchedEffect(listState) {
        snapshotFlow {
            if (!listState.isScrollInProgress) return@snapshotFlow null
            val items = latestScrollItems
            if (items.isEmpty()) return@snapshotFlow null
            val firstIdx = listState.firstVisibleItemIndex.coerceIn(0, items.lastIndex)
            items[firstIdx].sceneIndex
        }
            .distinctUntilChanged()
            .collect { visibleScene ->
                if (visibleScene != null &&
                    !latestUiState.isFullBookPlaying &&
                    visibleScene != latestUiState.currentPageIndex
                ) {
                    controller.setCurrentPage(visibleScene)
                }
            }
    }

    LaunchedEffect(uiState.playingClauseId, scrollItems) {
        val activeId = uiState.playingClauseId ?: return@LaunchedEffect
        val targetIdx = scrollItems.indexOfFirst { item ->
            item is ScrollStoryItem.Paragraph && item.group.clauses.any { it.id == activeId }
        }
        if (targetIdx >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
            listState.animateScrollToItem(targetIdx)
        }
    }

    // 录音续讲或超长实时草稿增长时，持续滚到正在写入的位置底部，让每一行新字始终清晰可见
    LaunchedEffect(book.clauses.size, isWritingStory, draftForFlow.length, uiState.cursorAfterClauseId) {
        if (!isWritingStory || scrollItems.isEmpty()) return@LaunchedEffect
        val activeCursor = uiState.cursorAfterClauseId ?: lastClauseOnBook
        val targetIdx = if (book.clauses.isEmpty()) {
            scrollItems.indexOfFirst { it is ScrollStoryItem.EmptyPrompt }
        } else {
            scrollItems.indexOfFirst { item ->
                item is ScrollStoryItem.Paragraph && item.group.clauses.any { it.id == activeCursor }
            }
        }.let { if (it >= 0) it else (scrollItems.size - 1).coerceAtLeast(0) }

        val visibleInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIdx }
        val viewportEnd = listState.layoutInfo.viewportEndOffset
        if (visibleInfo == null) {
            listState.animateScrollToItem(targetIdx)
        } else if (visibleInfo.offset + visibleInfo.size > viewportEnd) {
            val desiredOffset = (visibleInfo.size - (viewportEnd * 0.72f).toInt()).coerceAtLeast(0)
            listState.scrollToItem(targetIdx, scrollOffset = desiredOffset)
        }
    }

    LaunchedEffect(uiState.illustratingPageIndex) {
        val targetScene = uiState.illustratingPageIndex ?: return@LaunchedEffect
        val artIdx = scrollItems.indexOfFirst { it is ScrollStoryItem.SceneArtwork && it.sceneIndex == targetScene }
        if (artIdx >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == artIdx }) {
            listState.animateScrollToItem(artIdx)
        }
    }

    fun handleBlankAreaTap() {
        if (uiState.selectedClauseId != null || uiState.inspectedWord != null || uiState.activeSparkQuestion != null) {
            controller.dismissSelectionAndPopovers()
        } else {
            chromeVisible = !chromeVisible
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(BookPaper)
            .focusRequester(focusRequester)
            .focusable(),
    ) {
        val isNarrowPhone = maxWidth < 560.dp
        val isLandscape = maxWidth > maxHeight
        val sidePad = if (isNarrowPhone) 18.dp else 28.dp
        val topPad by animateDpAsState(
            targetValue = when {
                showTopChrome -> 58.dp
                isNarrowPhone -> 10.dp
                else -> 12.dp
            },
            label = "readerTopPad",
        )
        val bottomPad = if (showMicFab) 100.dp else 20.dp
        val maxArtHeight = if (isLandscape) {
            (maxHeight * 0.56f).coerceIn(210.dp, 320.dp)
        } else {
            (maxHeight * 0.36f).coerceIn(190.dp, 290.dp)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    handleBlankAreaTap()
                },
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = 960.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(start = sidePad, end = sidePad, top = topPad, bottom = bottomPad),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(items = scrollItems, key = { it.key }) { item ->
                    when (item) {
                        is ScrollStoryItem.TitleHeader -> {
                            val displayedTitle = if (isSpeakingTitle && uiState.liveDraftText.isNotBlank()) {
                                uiState.liveDraftText
                            } else book.title
                            Column(modifier = Modifier.fillMaxWidth()) {
                                BookTitleBlock(
                                    title = displayedTitle,
                                    isSpeakingTitle = isSpeakingTitle,
                                    bookFont = bookFont,
                                    onPlayTitle = { controller.playBookTitleVoice(book) },
                                    onSpeakNewTitle = { controller.startSpeakBookTitle() },
                                )
                                Spacer(Modifier.height(6.dp))
                                HorizontalDivider(color = BookRuleLine, thickness = 1.dp)
                            }
                        }

                        is ScrollStoryItem.EmptyPrompt -> {
                            if (draftForFlow.isBlank() && !isWritingStory) {
                                EmptyPageDinoPrompt(
                                    bookFont = bookFont,
                                    isAiConfigured = uiState.isAiConfigured,
                                    isVoiceSparkSpeaking = uiState.isVoiceSparkSpeaking,
                                    onTriggerSpark = { controller.triggerVoiceSpark() },
                                )
                            } else {
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 18.dp, top = 8.dp),
                                    horizontalArrangement = Arrangement.Start,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    BreathingInkCursorWithDraft(liveDraftText = draftForFlow, bookFont = bookFont)
                                }
                            }
                        }

                        is ScrollStoryItem.SceneArtwork -> {
                            val illusFile = item.illustration?.let { book.illustrationFile(it) }
                            val illusBitmap = remember(illusFile?.absolutePath, illusFile?.lastModified()) {
                                illusFile?.let { decodeFileToImageBitmap(it) }
                            }
                            ScrollStoryIllustrationSlot(
                                book = book,
                                pageIndex = item.sceneIndex,
                                bitmap = illusBitmap,
                                isIllustrating = item.isIllustrating,
                                isAiConfigured = uiState.isAiConfigured,
                                isIllustratingAny = uiState.illustratingPageIndex != null,
                                maxArtHeight = maxArtHeight,
                                onOpenArtwork = { fullscreenArt = it },
                                onRegenerate = {
                                    controller.setCurrentPage(item.sceneIndex)
                                    stylePickerTargetPage = item.sceneIndex
                                },
                                onOpenHistory = { controller.openTimeMachine() },
                            )
                        }

                        is ScrollStoryItem.Paragraph -> {
                            InteractiveRubyParagraph(
                                group = item.group,
                                bookFont = bookFont,
                                playingSentenceId = uiState.playingClauseId,
                                selectedSentenceId = uiState.selectedClauseId,
                                inspectedSentenceId = uiState.inspectedWord?.clauseId,
                                inspectedWordSpan = uiState.inspectedWord?.span,
                                cursorAfterSentenceId = uiState.cursorAfterClauseId ?: lastClauseOnBook,
                                liveDraftText = draftForFlow,
                                isRecording = isWritingStory,
                                isReplacingSentenceId = replacingClauseId,
                                justLandedClauseId = landedClauseId,
                                revisedClauseId = revisedClauseId,
                                voiceRevisingClauseId = voiceRevisingClauseId,
                                onSelectClause = { c -> controller.onClauseDotTapped(c) },
                                onTapCharacter = { c, charIdx -> controller.onCharacterTapped(c, charIdx) },
                            )
                        }

                        is ScrollStoryItem.EndFlourish -> {
                            StoryEndFlourish(onTap = { handleBlankAreaTap() })
                        }
                    }
                }
            }

            if (!showTopChrome && fullscreenArt == null && uiState.inspectedWord == null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(22.dp)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            chromeVisible = true
                        },
                )
            }

            if (fullscreenArt == null && uiState.inspectedWord == null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(18.dp)
                        .testTag("reader_chrome_toggle")
                        .semantics { contentDescription = "显示或隐藏菜单" }
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            chromeVisible = !chromeVisible
                        },
                )
            }

            var dismissedSparkQuestion by remember(uiState.activeSparkQuestion) { mutableStateOf(false) }
            val sparkQuestion = uiState.activeSparkQuestion
            VoiceSparkOverlayPill(
                visible = !dismissedSparkQuestion && (uiState.isVoiceSparkSpeaking || !sparkQuestion.isNullOrBlank()),
                sparkQuestion = sparkQuestion,
                onSpeakQuestion = { controller.env.speakStandardWord(it) },
                onDismiss = { dismissedSparkQuestion = true },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = if (showTopChrome) 58.dp else 16.dp, start = 20.dp, end = 20.dp),
            )

            val selectedId = uiState.selectedClauseId
            AnimatedVisibility(
                visible = selectedId != null && !uiState.isRecording,
                enter = fadeIn() + scaleIn(initialScale = 0.88f),
                exit = fadeOut() + scaleOut(targetScale = 0.88f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (showMicFab) 98.dp else 28.dp),
            ) {
                if (selectedId != null) {
                    FloatingSentenceEditCapsule(
                        isPlayingThisClause = uiState.playingClauseId == selectedId,
                        onPlayClause = { controller.playClauseById(selectedId) },
                        onRespeak = { controller.startRespeakClause(selectedId) },
                        onInsertAfter = { controller.startInsertAfterClause(selectedId) },
                        onErase = { controller.eraseClause(selectedId) },
                        onDismiss = { controller.dismissSelectionAndPopovers() },
                    )
                }
            }

            UndoEraseBannerPill(
                visible = uiState.undoBanner != null,
                onUndo = { controller.undoEraseClause() },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 18.dp, bottom = 24.dp),
            )

            WholeBookAiStatusBanner(
                isBusy = uiState.isWholeBookAiEditing,
                undoSummary = uiState.aiEditUndoBanner?.summary,
                onUndo = { controller.undoLastWholeBookAiEdit() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (showMicFab) 98.dp else 26.dp, start = 18.dp, end = 18.dp),
            )

            AnimatedVisibility(
                visible = showMicFab,
                enter = fadeIn() + scaleIn(initialScale = 0.88f),
                exit = fadeOut() + scaleOut(targetScale = 0.88f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 22.dp, bottom = 18.dp),
            ) {
                BraunTactileMicButton(
                    isRecording = uiState.isRecording,
                    voiceEnergy = uiState.voiceEnergy,
                    onClick = { controller.togglePrimaryMicButton() },
                    modifier = Modifier
                        .testTag("mic_button")
                        .semantics { contentDescription = "录音" },
                )
            }
        }

        uiState.inspectedWord?.let { inspection ->
            TianZiGeWordOverlay(
                inspection = inspection,
                uiState = uiState,
                controller = controller,
                bookFont = bookFont,
            )
        }

        ReaderTopChromeOverlay(
            visible = showTopChrome && fullscreenArt == null && stylePickerTargetPage == null && !showWholeBookAiSheet,
            isNarrowPhone = isNarrowPhone,
            hasContent = book.clauses.isNotEmpty(),
            isFullBookPlaying = uiState.isFullBookPlaying,
            isAiConfigured = uiState.isAiConfigured,
            isIllustratingThisPage = uiState.illustratingPageIndex == uiState.currentPageIndex,
            isIllustratingAnyPage = uiState.illustratingPageIndex != null,
            isWholeBookAiEditing = uiState.isWholeBookAiEditing,
            onBack = { controller.returnToShelf() },
            onToggleReadAlong = { controller.toggleFullBookReadAlong() },
            onIllustratePage = { stylePickerTargetPage = uiState.currentPageIndex },
            onOpenWholeBookAi = { showWholeBookAiSheet = true },
            onOpenTimeMachine = { controller.openTimeMachine() },
            onOpenFullTextEditor = { controller.openFullTextEditor() },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = if (isNarrowPhone) 12.dp else 20.dp, vertical = 10.dp),
        )

        if (showWholeBookAiSheet || isWholeBookVoiceListening) {
            WholeBookAiVoiceSheet(
                isListeningVoice = isWholeBookVoiceListening,
                liveDraftText = if (isWholeBookVoiceListening) uiState.liveDraftText else "",
                isApplyingAi = uiState.isWholeBookAiEditing,
                onToggleVoiceCommand = {
                    if (isWholeBookVoiceListening) {
                        controller.stopRecording()
                        showWholeBookAiSheet = false
                    } else {
                        controller.startWholeBookVoiceEdit()
                    }
                },
                onOneTapPolish = {
                    showWholeBookAiSheet = false
                    controller.applyWholeBookAiInPlace(null)
                },
                onRunPresetInstruction = { prompt ->
                    showWholeBookAiSheet = false
                    controller.applyWholeBookAiInPlace(prompt)
                },
                onOpenManualKeyboardEditor = {
                    if (isWholeBookVoiceListening) controller.stopRecording()
                    showWholeBookAiSheet = false
                    controller.openFullTextEditor()
                },
                onDismiss = {
                    if (isWholeBookVoiceListening) controller.stopRecording()
                    showWholeBookAiSheet = false
                },
            )
        }

        stylePickerTargetPage?.let { targetPage ->
            IllustrationStylePickerSheet(
                selectedStyle = book.artStyle,
                isGenerating = uiState.illustratingPageIndex != null,
                onSelectStyle = { style -> controller.selectBookArtStyle(style) },
                onConfirmGenerate = { style ->
                    stylePickerTargetPage = null
                    controller.illustratePageWithStyle(targetPage, style)
                },
                onDismiss = { stylePickerTargetPage = null },
            )
        }

        fullscreenArt?.let { bmp ->
            FullscreenArtworkViewer(bitmap = bmp, onDismiss = { fullscreenArt = null })
        }

        if (uiState.isTimeMachineOpen) {
            TimeMachineSheet(book = book, uiState = uiState, controller = controller, bookFont = bookFont)
        }

        if (uiState.isFullTextEditorOpen) {
            FullTextEditorSheet(
                book = book,
                bookFont = bookFont,
                isAiConfigured = uiState.isAiConfigured,
                onAiPolish = { t, b -> controller.aiPolishFullBook(t, b) },
                onAiEditWithInstruction = { t, b, ins -> controller.aiEditFullBook(t, b, ins) },
                onCancel = { controller.closeFullTextEditor() },
                onSave = { newTitle, newFullText -> controller.saveFullTextEdit(newTitle, newFullText) },
            )
        }
    }
}

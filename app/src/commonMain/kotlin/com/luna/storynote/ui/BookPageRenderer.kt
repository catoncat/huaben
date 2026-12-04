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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.storynote.model.StoryBook
import com.luna.storynote.ui.icons.IconIllustratePage
import com.luna.storynote.ui.icons.IconTimeMachine
import com.luna.storynote.ui.motion.springPressScale

/**
 * Full-composition illustration slot for the continuous vertical storybook scroll.
 * Preserves the painting's natural aspect ratio (e.g. 3:2 landscape) with gentle paper-edge
 * feathering so 90%+ of the artwork is visible directly inline without cropping.
 */
@Composable
internal fun ScrollStoryIllustrationSlot(
    book: StoryBook,
    pageIndex: Int,
    bitmap: ImageBitmap?,
    isIllustrating: Boolean,
    isAiConfigured: Boolean,
    isIllustratingAny: Boolean,
    maxArtHeight: Dp,
    onOpenArtwork: (ImageBitmap) -> Unit,
    onRegenerate: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        when {
            bitmap != null -> {
                val imgRatio = if (bitmap.height > 0) {
                    (bitmap.width.toFloat() / bitmap.height.toFloat()).coerceIn(0.6f, 2.2f)
                } else 1.5f
                BoxWithConstraints(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    val targetWidth = minOf(maxWidth, maxArtHeight * imgRatio)
                    val targetHeight = (targetWidth / imgRatio).coerceAtMost(maxArtHeight)
                    InteractiveIllustrationSlot(
                        book = book,
                        pageIndex = pageIndex,
                        bitmap = bitmap,
                        isAiConfigured = isAiConfigured,
                        isIllustratingAny = isIllustratingAny,
                        onTapArtwork = { onOpenArtwork(bitmap) },
                        onRegenerate = onRegenerate,
                        onOpenHistory = onOpenHistory,
                        modifier = Modifier
                            .width(targetWidth)
                            .height(targetHeight),
                    )
                }
            }
            isIllustrating -> {
                val placeholderHeight = maxArtHeight.coerceAtMost(240.dp)
                IllustrationGeneratingPlaceholder(
                    pageIndex = pageIndex,
                    modifier = Modifier
                        .widthIn(max = placeholderHeight * 1.5f)
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = placeholderHeight)
                        .aspectRatio(1.5f, matchHeightConstraintsFirst = true),
                )
            }
        }
    }
}

@Composable
internal fun StoryEndFlourish(
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                onTap()
            }
            .padding(top = 18.dp, bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HorizontalDivider(
                modifier = Modifier.width(36.dp),
                color = BookRuleLine,
                thickness = 1.dp,
            )
            Text(
                text = "完",
                fontFamily = FontFamily.Serif,
                fontSize = 11.5.sp,
                color = InkSubtle.copy(alpha = 0.72f),
            )
            HorizontalDivider(
                modifier = Modifier.width(36.dp),
                color = BookRuleLine,
                thickness = 1.dp,
            )
        }
    }
}

@Composable
internal fun InteractiveIllustrationSlot(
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
        BookIllustrationPanel(pageIndex = pageIndex, bitmap = bitmap, modifier = Modifier.matchParentSize())

        if (hasMenuOptions) {
            Surface(
                shape = CircleShape,
                color = BookPaper.copy(alpha = if (showMenu) 0.96f else 0.76f),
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
                            Text("换画风重画", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Vermilion)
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

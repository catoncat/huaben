package com.luna.storynote.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.storynote.literacy.RubyClusterer
import com.luna.storynote.ui.icons.IconCloseCross
import com.luna.storynote.ui.icons.IconMicCapsule
import com.luna.storynote.ui.icons.IconSparkStar
import com.luna.storynote.ui.motion.springCombinedPressScale
import com.luna.storynote.ui.motion.springPressScale

@Composable
internal fun BookIllustrationPanel(
    pageIndex: Int,
    bitmap: ImageBitmap,
    modifier: Modifier = Modifier,
) {
    // 温和的 6.5% 纸缘水彩羽化：按原图真实比例完整显示（不裁切主体），
    // 边缘柔和融进米色棉纸，既有绘本氛围又能直接看清 90%+ 画面细节。
    val edgeFeatherStops = remember {
        arrayOf(
            0.00f to Color.Transparent,
            0.025f to Color.Black.copy(alpha = 0.35f),
            0.065f to Color.Black.copy(alpha = 0.92f),
            0.095f to Color.Black,
            0.905f to Color.Black,
            0.935f to Color.Black.copy(alpha = 0.92f),
            0.975f to Color.Black.copy(alpha = 0.35f),
            1.00f to Color.Transparent,
        )
    }
    BoxWithConstraints(
        modifier = modifier
            .testTag("page_illustration_$pageIndex")
            .semantics { contentDescription = "插图" },
        contentAlignment = Alignment.Center,
    ) {
        val imgRatio = if (bitmap.height > 0) {
            (bitmap.width.toFloat() / bitmap.height.toFloat()).coerceIn(0.55f, 2.4f)
        } else 1.5f
        val boxRatio = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else imgRatio
        val fittedMod = if (boxRatio > imgRatio) {
            Modifier.fillMaxHeight().aspectRatio(imgRatio)
        } else {
            Modifier.fillMaxWidth().aspectRatio(imgRatio)
        }
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = fittedMod
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(brush = Brush.horizontalGradient(*edgeFeatherStops), blendMode = BlendMode.DstIn)
                    drawRect(brush = Brush.verticalGradient(*edgeFeatherStops), blendMode = BlendMode.DstIn)
                },
        )
    }
}

@Composable
internal fun IllustrationGeneratingPlaceholder(
    pageIndex: Int,
    modifier: Modifier = Modifier,
) {
    val inf = rememberInfiniteTransition(label = "illusShimmer")
    val pulse by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "washPulse",
    )
    val warmPeach = Color(0xFFF6DFCA).copy(alpha = 0.45f + 0.35f * pulse)
    val warmAmber = Color(0xFFF8EAC8).copy(alpha = 0.30f + 0.35f * (1f - pulse))
    val softSage = Color(0xFFE1ECE2).copy(alpha = 0.25f + 0.25f * pulse)

    Box(
        modifier = modifier
            .testTag("page_illustration_loading_$pageIndex")
            .semantics { contentDescription = "正在绘制插图" }
            .background(Brush.radialGradient(colors = listOf(warmPeach, warmAmber, softSage, BookPaper))),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(20.dp),
        ) {
            MascotDinoBadge(mood = DinoMood.PAINTING, size = 74.dp)
            Text(
                text = "小恐龙正在为第 ${pageIndex + 1} 页画画…",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = InkSecondary,
            )
        }
    }
}

@Composable
internal fun EmptyWatercolorArtFrame(
    pageIndex: Int,
    enabled: Boolean,
    onRequestIllustrate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(BookPaperWarm.copy(alpha = 0.52f))
            .testTag("empty_art_frame_$pageIndex")
            .semantics { contentDescription = "给这一页画张画" }
            .springPressScale(pressedScale = 0.98f, enabled = enabled, onClick = onRequestIllustrate),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(14.dp)) {
            drawRoundRect(
                color = BookOutline.copy(alpha = 0.85f),
                cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
                style = Stroke(
                    width = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f),
                ),
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(24.dp),
        ) {
            MascotDinoBadge(mood = DinoMood.FRAME, size = 68.dp)
            Text("给这一页画张画", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = InkSecondary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EmptyPageDinoPrompt(
    bookFont: FontFamily,
    isAiConfigured: Boolean = false,
    isVoiceSparkSpeaking: Boolean = false,
    onTriggerSpark: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val promptText = "点下面小红钮，讲出你的第一句话吧"
    val wordGroups = remember(promptText) {
        groupClustersByWord(promptText, RubyClusterer.annotateAndCluster(promptText))
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = 12.dp)
            .testTag("empty_page_guidance"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MascotDinoBadge(mood = DinoMood.WELCOME, size = 78.dp)
        FlowRow(
            modifier = Modifier.widthIn(max = 360.dp),
            horizontalArrangement = Arrangement.Center,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RubyWordGroupsContent(
                wordGroups = wordGroups,
                bookFont = bookFont,
                hanziSize = 17.sp,
                pinyinSize = 9.5.sp,
                hanziWeight = FontWeight.Medium,
                hanziColor = InkSecondary,
                pinyinColor = InkSubtle,
                minHanziWidth = 24.dp,
                pinyinMinHeight = 14.dp,
            )
        }
        if (isAiConfigured) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (isVoiceSparkSpeaking) JadeSoft else BookPaperWarm)
                    .border(1.dp, JadeInk.copy(alpha = 0.30f), CircleShape)
                    .testTag("spark_star_button")
                    .semantics { contentDescription = "灵感" }
                    .springPressScale(pressedScale = 0.94f, enabled = !isVoiceSparkSpeaking, onClick = onTriggerSpark)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconSparkStar(color = JadeInk, size = 14.dp)
                Text(
                    text = if (isVoiceSparkSpeaking) "小恐龙正在想点子…" else "不知道讲什么？问问小恐龙",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = JadeInk,
                )
            }
        }
    }
}

@Composable
internal fun PageFooterIndicator(
    pageIndex: Int,
    pageCount: Int,
    showPortraitPageDots: Boolean,
    isJustStamped: Boolean,
    onSelectPage: (Int) -> Unit,
    onToggleChrome: () -> Unit = {},
) {
    val stampScale by animateFloatAsState(
        targetValue = if (isJustStamped) 1.28f else 1.0f,
        animationSpec = spring(dampingRatio = 0.52f, stiffness = 380f),
        label = "pageStamp",
    )
    val pageLabel = if (pageCount > 1) "— ${pageIndex + 1} / $pageCount —" else "— ${pageIndex + 1} —"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reader_chrome_toggle")
            .semantics { contentDescription = "显示或隐藏菜单" }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                onToggleChrome()
            }
            .padding(top = 1.dp, bottom = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showPortraitPageDots && pageCount > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.testTag("portrait_page_dots"),
            ) {
                for (idx in 0 until pageCount) {
                    val active = idx == pageIndex
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .testTag("page_dot_$idx")
                            .semantics { contentDescription = "第 ${idx + 1} 页" }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onSelectPage(idx) }
                            .padding(horizontal = 3.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(if (active) 18.dp else 6.dp)
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(if (active) Vermilion else BookOutline),
                        )
                    }
                }
            }
        }
        Text(
            text = pageLabel,
            fontFamily = FontFamily.Serif,
            fontSize = 12.sp,
            fontWeight = if (isJustStamped) FontWeight.Bold else FontWeight.Normal,
            color = if (isJustStamped) Vermilion else InkSubtle,
            modifier = Modifier.scale(stampScale),
        )
    }
}

@Composable
internal fun BookTitleBlock(
    title: String,
    isSpeakingTitle: Boolean,
    bookFont: FontFamily,
    onPlayTitle: () -> Unit,
    onSpeakNewTitle: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 轻点书名听标题，长按书名直接语音改书名（零多余按钮，保持纸质绘本卷首美感）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .testTag("book_title_block")
                .semantics { contentDescription = "故事书名" }
                .springCombinedPressScale(
                    pressedScale = 0.97f,
                    onClick = onPlayTitle,
                    onLongClick = onSpeakNewTitle,
                )
                .padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            RubyBookTitle(title = title, bookFont = bookFont, centerAlign = true, hanziSize = 20.sp, pinyinSize = 10.sp)
        }

        if (isSpeakingTitle) {
            Spacer(Modifier.height(5.dp))
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Vermilion)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                IconMicCapsule(color = Color.White, size = 12.dp)
                Text(
                    text = "正在听新书名…",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RubyBookTitle(
    title: String,
    bookFont: FontFamily,
    modifier: Modifier = Modifier,
    hanziSize: TextUnit = 26.sp,
    pinyinSize: TextUnit = 12.sp,
    centerAlign: Boolean = true,
) {
    val wordGroups = remember(title) {
        groupClustersByWord(title, RubyClusterer.annotateAndCluster(title))
    }
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val charCount = title.length.coerceAtLeast(1)
        val baseHanzi = if (maxWidth < 420.dp) 22f else hanziSize.value
        val baseCellDp = if (maxWidth < 420.dp) 30f else 35f
        val neededForOneLine = charCount * baseCellDp
        val scale = when {
            neededForOneLine > maxWidth.value && charCount <= 14 -> (maxWidth.value / neededForOneLine).coerceIn(0.76f, 1f)
            charCount > 14 -> 0.80f
            else -> 1f
        }
        val adaptedHanzi = (baseHanzi * scale).coerceIn(17.5f, hanziSize.value).sp
        val adaptedPinyin = (adaptedHanzi.value * (pinyinSize.value / hanziSize.value).coerceIn(0.44f, 0.50f)).coerceIn(9.5f, pinyinSize.value).sp
        val adaptedMinW = (baseCellDp * scale - 2f).coerceIn(22f, 34f).dp

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (centerAlign) Arrangement.Center else Arrangement.Start,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RubyWordGroupsContent(
                wordGroups = wordGroups,
                bookFont = bookFont,
                hanziSize = adaptedHanzi,
                pinyinSize = adaptedPinyin,
                hanziWeight = FontWeight.Bold,
                hanziColor = InkPrimary,
                pinyinColor = InkPinyin,
                minHanziWidth = adaptedMinW,
                pinyinMinHeight = 18.dp,
            )
        }
    }
}

/**
 * 全屏查看插图：点击任意处或右上角关闭。
 * 绘本页里的插图是缩放显示的，孩子/家长需要能看清整张图。
 */
@Composable
internal fun FullscreenArtworkViewer(
    bitmap: ImageBitmap,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xF2000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() }
            .testTag("fullscreen_artwork"),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = "插图全屏",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(20.dp),
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(20.dp)
                .size(44.dp)
                .clip(CircleShape)
                .background(Color(0x66000000))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() }
                .semantics { contentDescription = "关闭大图" },
            contentAlignment = Alignment.Center,
        ) {
            IconCloseCross(color = Color.White, size = 20.dp)
        }
    }
}

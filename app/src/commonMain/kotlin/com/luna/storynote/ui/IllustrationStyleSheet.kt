package com.luna.storynote.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.storynote.decodeBytesToImageBitmap
import com.luna.storynote.model.IllustrationStyle
import com.luna.storynote.ui.icons.IconCloseCross
import com.luna.storynote.ui.icons.IconIllustratePage
import com.luna.storynote.ui.motion.springPressScale
import java.util.concurrent.ConcurrentHashMap

private object StylePreviewCache {
    private val cache = ConcurrentHashMap<String, ImageBitmap>()

    fun get(style: IllustrationStyle): ImageBitmap? {
        cache[style.id]?.let { return it }
        val stream = IllustrationStyle::class.java.getResourceAsStream("/style_previews/${style.id}.jpg")
            ?: Thread.currentThread().contextClassLoader?.getResourceAsStream("style_previews/${style.id}.jpg")
            ?: return null
        val decoded = runCatching {
            stream.use { decodeBytesToImageBitmap(it.readBytes()) }
        }.getOrNull() ?: return null
        cache[style.id] = decoded
        return decoded
    }
}

@Composable
internal fun IllustrationStylePickerSheet(
    selectedStyle: IllustrationStyle,
    isGenerating: Boolean,
    onSelectStyle: (IllustrationStyle) -> Unit,
    onConfirmGenerate: (IllustrationStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.36f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                onDismiss()
            }
            .testTag("illustration_style_sheet"),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = BookPaper,
            border = BorderStroke(1.dp, BookOutline),
            shadowElevation = 14.dp,
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 18.dp)
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "挑一个喜欢的画风",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = InkPrimary,
                        )
                        Text(
                            text = "点小恐龙样图切换风格，随时可以换画风重画",
                            fontSize = 11.5.sp,
                            color = InkSubtle,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(BookPaperWarm)
                            .testTag("illustration_style_close")
                            .semantics { contentDescription = "关闭画风选择" }
                            .springPressScale(pressedScale = 0.90f, onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconCloseCross(color = InkSecondary, size = 13.dp)
                    }
                }

                Spacer(Modifier.height(8.dp))

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    val cols = if (maxWidth >= 520.dp) 4 else 2
                    val rows = remember(cols) { IllustrationStyle.entries.chunked(cols) }
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        for (rowItems in rows) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                for (style in rowItems) {
                                    ArtStyleVisualCard(
                                        style = style,
                                        selected = style == selectedStyle,
                                        onClick = { onSelectStyle(style) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(cols - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                Surface(
                    shape = CircleShape,
                    color = if (isGenerating) BookOutline else Vermilion,
                    shadowElevation = if (isGenerating) 0.dp else 3.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .testTag("confirm_generate_illustration")
                        .semantics { contentDescription = "生成配图" }
                        .springPressScale(pressedScale = 0.96f, enabled = !isGenerating) {
                            onConfirmGenerate(selectedStyle)
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconIllustratePage(color = Color.White, size = 16.dp)
                        Text(
                            text = if (isGenerating) "正在绘图中…" else "用「${selectedStyle.labelZh}」画这一页",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtStyleVisualCard(
    style: IllustrationStyle,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val preview = remember(style.id) { StylePreviewCache.get(style) }
    val swatch = Color(style.swatchHex)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) VermilionSoft else BookPaperWarm,
        border = BorderStroke(
            width = if (selected) 2.2.dp else 1.dp,
            color = if (selected) Vermilion else BookOutline,
        ),
        shadowElevation = if (selected) 4.dp else 1.dp,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .testTag("art_style_${style.id}")
            .semantics { contentDescription = style.labelZh }
            .springPressScale(pressedScale = 0.95f, onClick = onClick),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.88f)
                    .background(swatch.copy(alpha = 0.25f)),
            ) {
                if (preview != null) {
                    Image(
                        bitmap = preview,
                        contentDescription = style.labelZh,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (selected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Vermilion)
                            .border(1.5.dp, Color.White, CircleShape),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(swatch),
                )
                Text(
                    text = style.labelZh,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (selected) Vermilion else InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

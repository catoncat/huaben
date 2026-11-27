package com.luna.storynote.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal enum class DinoMood {
    WELCOME,
    PAINTING,
    FRAME,
}

private val DinoBodyBlue = Color(0xFF4CA8EB)
private val DinoBellyBlue = Color(0xFF93D4FA)
private val DinoCrestCoral = Color(0xFFE86A4A)
private val DinoOutline = Color(0xFF2D251F)
private val DinoBlush = Color(0xFFF4A390)
private val BrushWood = Color(0xFFA87849)

@Composable
internal fun MascotDinoBadge(
    mood: DinoMood,
    size: Dp = 64.dp,
    modifier: Modifier = Modifier,
) {
    val inf = rememberInfiniteTransition(label = "dinoIdle")
    val breath by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dinoBreath",
    )

    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension / 100f
        val outline = Stroke(width = 3.2f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val thinOutline = Stroke(width = 2.4f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val bobY = (breath - 0.5f) * (if (mood == DinoMood.PAINTING) 2.6f else 1.8f) * s

        // Soft warm paper shadow underneath
        drawOval(
            color = BookOutline.copy(alpha = 0.42f),
            topLeft = Offset(22f * s, 87f * s),
            size = Size(54f * s, 8.5f * s),
        )

        translate(top = bobY) {
            drawDinoCrests(s, outline)
            drawDinoBodyAndHead(s, outline)
            drawDinoFace(s, thinOutline, mood)
            when (mood) {
                DinoMood.WELCOME -> drawWelcomeWaveArm(s, outline, breath)
                DinoMood.PAINTING -> drawPaintingBrushArm(s, outline, thinOutline, breath)
                DinoMood.FRAME -> drawFramePointArm(s, outline, thinOutline, breath)
            }
        }
    }
}

private fun DrawScope.drawDinoCrests(s: Float, outline: Stroke) {
    // Back-to-top three rounded coral plates inspired by app-icon
    val plates = listOf(
        Triple(Offset(20f * s, 43f * s), Size(15f * s, 14f * s), -42f),
        Triple(Offset(28f * s, 24f * s), Size(16f * s, 15f * s), -26f),
        Triple(Offset(42f * s, 13f * s), Size(18f * s, 17f * s), -8f),
    )
    for ((topLeft, sz, angle) in plates) {
        val pivot = Offset(topLeft.x + sz.width / 2f, topLeft.y + sz.height / 2f)
        rotate(angle, pivot = pivot) {
            drawOval(DinoCrestCoral, topLeft = topLeft, size = sz, style = Fill)
            drawOval(DinoOutline, topLeft = topLeft, size = sz, style = outline)
        }
    }
}

private fun DrawScope.drawDinoBodyAndHead(s: Float, outline: Stroke) {
    // Rounded friendly dino silhouette (tail + plump body + domed head + snout)
    val body = Path().apply {
        moveTo(15f * s, 74f * s)
        cubicTo(12f * s, 68f * s, 18f * s, 62f * s, 25f * s, 64f * s)
        cubicTo(24f * s, 46f * s, 30f * s, 23f * s, 52f * s, 22f * s)
        cubicTo(68f * s, 22f * s, 77f * s, 32f * s, 78f * s, 45f * s)
        cubicTo(84f * s, 48f * s, 85f * s, 57f * s, 78f * s, 62f * s)
        cubicTo(78f * s, 74f * s, 72f * s, 84f * s, 58f * s, 86f * s)
        lineTo(34f * s, 86f * s)
        cubicTo(22f * s, 86f * s, 17f * s, 80f * s, 15f * s, 74f * s)
        close()
    }
    drawPath(body, DinoBodyBlue, style = Fill)

    // Soft light-blue belly patch
    drawOval(
        color = DinoBellyBlue,
        topLeft = Offset(44f * s, 64f * s),
        size = Size(25f * s, 20f * s),
    )

    drawPath(body, DinoOutline, style = outline)
}

private fun DrawScope.drawDinoFace(s: Float, thinOutline: Stroke, mood: DinoMood) {
    // Left eye
    drawOval(Color.White, Offset(40f * s, 34f * s), Size(14f * s, 17f * s))
    drawOval(DinoOutline, Offset(40f * s, 34f * s), Size(14f * s, 17f * s), style = thinOutline)
    val pupilOffsetX = when (mood) {
        DinoMood.PAINTING -> 1.6f * s
        DinoMood.FRAME -> 1.8f * s
        DinoMood.WELCOME -> 0.8f * s
    }
    drawCircle(DinoOutline, radius = 4.2f * s, center = Offset(47.5f * s + pupilOffsetX, 43.5f * s))
    drawCircle(Color.White, radius = 1.6f * s, center = Offset(46.2f * s + pupilOffsetX, 41.6f * s))

    // Right eye
    drawOval(Color.White, Offset(60f * s, 33f * s), Size(13.5f * s, 16.5f * s))
    drawOval(DinoOutline, Offset(60f * s, 33f * s), Size(13.5f * s, 16.5f * s), style = thinOutline)
    drawCircle(DinoOutline, radius = 4.0f * s, center = Offset(66.5f * s + pupilOffsetX, 42.5f * s))
    drawCircle(Color.White, radius = 1.5f * s, center = Offset(65.2f * s + pupilOffsetX, 40.8f * s))

    // Subtle rosy cheek
    drawOval(
        color = DinoBlush.copy(alpha = 0.55f),
        topLeft = Offset(34f * s, 50f * s),
        size = Size(7.5f * s, 4.5f * s),
    )

    // Warm open smile matching app-icon
    val mouth = Path().apply {
        moveTo(47f * s, 54.5f * s)
        quadraticTo(58f * s, 56f * s, 67f * s, 54f * s)
        quadraticTo(64.5f * s, 64f * s, 55.5f * s, 63.5f * s)
        quadraticTo(48f * s, 63f * s, 47f * s, 54.5f * s)
        close()
    }
    drawPath(mouth, DinoOutline, style = Fill)
    drawOval(
        color = DinoCrestCoral,
        topLeft = Offset(51f * s, 58f * s),
        size = Size(11f * s, 4.8f * s),
    )
}

private fun DrawScope.drawWelcomeWaveArm(s: Float, outline: Stroke, breath: Float) {
    val waveAngle = -14f + breath * 18f
    rotate(waveAngle, pivot = Offset(72f * s, 69f * s)) {
        val arm = Path().apply {
            moveTo(69f * s, 70f * s)
            cubicTo(78f * s, 68f * s, 86f * s, 60f * s, 89f * s, 54f * s)
            cubicTo(91f * s, 50f * s, 85f * s, 48f * s, 82f * s, 52f * s)
            cubicTo(78f * s, 57f * s, 73f * s, 62f * s, 66f * s, 64f * s)
        }
        drawPath(arm, DinoBodyBlue, style = Fill)
        drawPath(arm, DinoOutline, style = outline)
    }
    // Resting left little arm
    val leftArm = Path().apply {
        moveTo(39f * s, 68f * s)
        quadraticTo(47f * s, 74f * s, 54f * s, 72f * s)
    }
    drawPath(leftArm, DinoOutline, style = outline)
}

private fun DrawScope.drawPaintingBrushArm(s: Float, outline: Stroke, thinOutline: Stroke, breath: Float) {
    val strokeAngle = -10f + breath * 16f
    rotate(strokeAngle, pivot = Offset(70f * s, 70f * s)) {
        // Paintbrush handle + ferrule + vermilion tip
        drawLine(
            color = BrushWood,
            start = Offset(66f * s, 75f * s),
            end = Offset(86f * s, 46f * s),
            strokeWidth = 4.2f * s,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = DinoOutline,
            start = Offset(66f * s, 75f * s),
            end = Offset(86f * s, 46f * s),
            strokeWidth = 1.6f * s,
            cap = StrokeCap.Round,
        )
        val tip = Path().apply {
            moveTo(84f * s, 48f * s)
            quadraticTo(91f * s, 45f * s, 92f * s, 37f * s)
            quadraticTo(84f * s, 39f * s, 82f * s, 46f * s)
            close()
        }
        drawPath(tip, Vermilion, style = Fill)
        drawPath(tip, DinoOutline, style = thinOutline)

        // Small blue paw holding the brush
        drawOval(DinoBodyBlue, Offset(66f * s, 64f * s), Size(12f * s, 9f * s))
        drawOval(DinoOutline, Offset(66f * s, 64f * s), Size(12f * s, 9f * s), style = outline)
    }
}

private fun DrawScope.drawFramePointArm(s: Float, outline: Stroke, thinOutline: Stroke, breath: Float) {
    // Small sketch card held gently on the right side
    val tilt = -4f + breath * 6f
    rotate(tilt, pivot = Offset(82f * s, 66f * s)) {
        drawRoundRect(
            color = BookPaper,
            topLeft = Offset(72f * s, 54f * s),
            size = Size(20f * s, 23f * s),
            cornerRadius = CornerRadius(3.5f * s, 3.5f * s),
        )
        drawRoundRect(
            color = DinoOutline,
            topLeft = Offset(72f * s, 54f * s),
            size = Size(20f * s, 23f * s),
            cornerRadius = CornerRadius(3.5f * s, 3.5f * s),
            style = thinOutline,
        )
        // Tiny warm sun + hill inside sketch card
        drawCircle(color = DinoCrestCoral, radius = 2.6f * s, center = Offset(78.5f * s, 61.5f * s))
        val hill = Path().apply {
            moveTo(75f * s, 73f * s)
            lineTo(81f * s, 66f * s)
            lineTo(85f * s, 70f * s)
            lineTo(89f * s, 65f * s)
            lineTo(89f * s, 73f * s)
            close()
        }
        drawPath(hill, JadeInk.copy(alpha = 0.7f), style = Fill)
    }
    // Little paws steadying the sketch card
    drawOval(DinoBodyBlue, Offset(65f * s, 65f * s), Size(11f * s, 8.5f * s))
    drawOval(DinoOutline, Offset(65f * s, 65f * s), Size(11f * s, 8.5f * s), style = outline)
}

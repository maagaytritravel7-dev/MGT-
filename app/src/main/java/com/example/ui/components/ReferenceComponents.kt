package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.*

@Composable
fun BrandLogoAvatar(
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    Image(
        painter = painterResource(id = R.drawable.mg_travels_logo),
        contentDescription = "MG Travels Logo",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape)
    )
}

@Composable
fun StatusPill(status: String, modifier: Modifier = Modifier) {
    val (bg, fg) = when (status) {
        "Completed", "Paid", "Available", "Verified" -> EmeraldSoft to EmeraldGreen
        "Confirmed", "In Progress", "Ongoing" -> CobaltSoft to BrandBlue
        "Pending", "Partial", "Busy", "On Trip" -> AmberSoft to AmberOrange
        "Cancelled", "Maintenance", "Overdue" -> CrimsonSoft to CrimsonRed
        else -> MutedSurface to TextMuted
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = bg
    ) {
        Text(
            text = status,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun DriverAvatarBadge(
    name: String,
    size: Dp = 46.dp,
    index: Int = 0
) {
    val palette = listOf(
        Color(0xFF1D63DC),
        Color(0xFF0D9488),
        Color(0xFF7C3AED),
        Color(0xFFD97706),
        Color(0xFF2563EB)
    )
    val bg = palette[index % palette.size]
    val initials = name.split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifBlank { "DR" }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(listOf(bg, bg.copy(alpha = 0.78f)))
            )
            .border(2.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.34f).sp
        )
    }
}

@Composable
fun CarSideVectorIllustration(
    modifier: Modifier = Modifier,
    bodyColor: Color = Color(0xFFE2E8F0),
    accentColor: Color = BrandBlue
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // Ground shadow
        drawOval(
            color = Color(0x220F172A),
            topLeft = Offset(w * 0.08f, h * 0.78f),
            size = Size(w * 0.84f, h * 0.14f)
        )

        // Car body silhouette
        val bodyPath = Path().apply {
            moveTo(w * 0.08f, h * 0.68f)
            lineTo(w * 0.10f, h * 0.50f)
            quadraticTo(w * 0.18f, h * 0.44f, w * 0.27f, h * 0.42f)
            lineTo(w * 0.38f, h * 0.22f)
            quadraticTo(w * 0.54f, h * 0.18f, w * 0.70f, h * 0.24f)
            lineTo(w * 0.82f, h * 0.42f)
            quadraticTo(w * 0.93f, h * 0.46f, w * 0.94f, h * 0.58f)
            lineTo(w * 0.92f, h * 0.68f)
            close()
        }
        drawPath(
            path = bodyPath,
            brush = Brush.verticalGradient(
                colors = listOf(Color.White, bodyColor)
            )
        )
        drawPath(
            path = bodyPath,
            color = Color(0xFFCBD5E1),
            style = Stroke(width = 2.5f)
        )

        // Windows
        val glassPath = Path().apply {
            moveTo(w * 0.31f, h * 0.42f)
            lineTo(w * 0.40f, h * 0.26f)
            lineTo(w * 0.67f, h * 0.26f)
            lineTo(w * 0.77f, h * 0.42f)
            close()
        }
        drawPath(
            path = glassPath,
            color = Color(0xFF334155)
        )

        // Headlight & accent stripe
        drawRoundRect(
            color = accentColor,
            topLeft = Offset(w * 0.86f, h * 0.49f),
            size = Size(w * 0.07f, h * 0.06f),
            cornerRadius = CornerRadius(4f, 4f)
        )

        // Wheels
        val wheelY = h * 0.68f
        val rOuter = h * 0.13f
        val rInner = h * 0.06f
        listOf(w * 0.26f, w * 0.76f).forEach { cx ->
            drawCircle(color = Color(0xFF1E293B), radius = rOuter, center = Offset(cx, wheelY))
            drawCircle(color = Color(0xFFCBD5E1), radius = rInner, center = Offset(cx, wheelY))
        }
    }
}

@Composable
fun EarningsAreaLineChart(
    values: List<Float>,
    labels: List<String>,
    peakLabel: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val padLeft = 10f
                val padRight = 16f
                val padTop = 36f
                val padBottom = 14f
                val chartW = size.width - padLeft - padRight
                val chartH = size.height - padTop - padBottom

                // Horizontal grid lines
                val gridCount = 3
                for (i in 0..gridCount) {
                    val y = padTop + (chartH / gridCount) * i
                    drawLine(
                        color = Color(0xFFE5ECF6),
                        start = Offset(padLeft, y),
                        end = Offset(size.width - padRight, y),
                        strokeWidth = 2f
                    )
                }

                val safeVals = if (values.size >= 2) values else listOf(0.4f, 0.7f, 0.55f, 0.85f, 0.72f, 0.92f, 0.95f)
                val maxVal = (safeVals.maxOrNull() ?: 1f).coerceAtLeast(1f)
                val minVal = 0f

                val pts = safeVals.mapIndexed { idx, v ->
                    val x = padLeft + (chartW / (safeVals.size - 1).coerceAtLeast(1)) * idx
                    val norm = ((v - minVal) / (maxVal - minVal).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val y = padTop + chartH - (norm * chartH * 0.9f)
                    Offset(x, y)
                }

                val linePath = Path().apply {
                    pts.forEachIndexed { idx, pt ->
                        if (idx == 0) moveTo(pt.x, pt.y)
                        else {
                            val prev = pts[idx - 1]
                            val cx = (prev.x + pt.x) / 2f
                            cubicTo(cx, prev.y, cx, pt.y, pt.x, pt.y)
                        }
                    }
                }

                val fillPath = Path().apply {
                    addPath(linePath)
                    lineTo(pts.last().x, padTop + chartH)
                    lineTo(pts.first().x, padTop + chartH)
                    close()
                }

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            BrandBlue.copy(alpha = 0.28f),
                            BrandBlue.copy(alpha = 0.02f)
                        ),
                        startY = padTop,
                        endY = padTop + chartH
                    )
                )

                drawPath(
                    path = linePath,
                    color = BrandBlue,
                    style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                pts.forEachIndexed { idx, pt ->
                    val isPeak = idx == pts.indices.maxByOrNull { pts[it].y * -1f }
                    drawCircle(
                        color = Color.White,
                        radius = if (isPeak) 10f else 6f,
                        center = pt
                    )
                    drawCircle(
                        color = BrandBlue,
                        radius = if (isPeak) 6.5f else 4f,
                        center = pt
                    )
                }
            }

            // Floating Peak Pill Badge
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 12.dp, top = 2.dp),
                shape = RoundedCornerShape(50),
                color = BrandNavy,
                shadowElevation = 4.dp
            ) {
                Text(
                    text = peakLabel,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            labels.forEach { label ->
                Text(
                    text = label,
                    fontSize = 11.sp,
                    color = TextMuted
                )
            }
        }
    }
}

@Composable
fun GroupedIncomeExpenseBarChart(
    incomeValues: List<Float>,
    expenseValues: List<Float>,
    labels: List<String>,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(155.dp)
        ) {
            val count = labels.size.coerceAtLeast(1)
            val maxV = maxOf(
                incomeValues.maxOrNull() ?: 1f,
                expenseValues.maxOrNull() ?: 1f,
                1f
            )
            val groupW = size.width / count
            val barW = (groupW * 0.24f).coerceAtMost(24f)
            val bottom = size.height - 8f
            val usableH = size.height - 20f

            for (g in 0..2) {
                val y = 12f + (usableH / 2f) * g
                drawLine(Color(0xFFE5ECF6), Offset(0f, y), Offset(size.width, y), strokeWidth = 2f)
            }

            for (i in 0 until count) {
                val cx = groupW * i + groupW / 2f
                val incH = ((incomeValues.getOrElse(i) { 0f }) / maxV) * usableH
                val expH = ((expenseValues.getOrElse(i) { 0f }) / maxV) * usableH

                drawRoundRect(
                    color = BrandBlue,
                    topLeft = Offset(cx - barW - 3f, bottom - incH.coerceAtLeast(8f)),
                    size = Size(barW, incH.coerceAtLeast(8f)),
                    cornerRadius = CornerRadius(6f, 6f)
                )
                drawRoundRect(
                    color = AmberGold,
                    topLeft = Offset(cx + 3f, bottom - expH.coerceAtLeast(6f)),
                    size = Size(barW, expH.coerceAtLeast(6f)),
                    cornerRadius = CornerRadius(6f, 6f)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            labels.forEach { label ->
                Text(text = label, fontSize = 11.sp, color = TextMuted)
            }
        }
    }
}

@Composable
fun ProfitBarChart(
    values: List<Float>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val safe = if (values.isNotEmpty()) values else listOf(0.4f, 0.55f, 0.48f, 0.7f, 0.65f, 0.8f, 0.9f, 0.96f)
        val maxV = (safe.maxOrNull() ?: 1f).coerceAtLeast(1f)
        val slotW = size.width / safe.size
        val barW = (slotW * 0.56f).coerceAtMost(20f)
        safe.forEachIndexed { idx, v ->
            val h = ((v / maxV) * size.height).coerceAtLeast(8f)
            val x = slotW * idx + (slotW - barW) / 2f
            drawRoundRect(
                color = EmeraldGreen,
                topLeft = Offset(x, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(5f, 5f)
            )
        }
    }
}

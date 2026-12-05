package com.switchnest.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

@Composable
internal fun HomebrewCategoryIcon(category: String) {
    val mark = HomebrewPresentation.mark(category)
    val color = when (mark) {
        HomebrewPresentation.Mark.GAMEPAD, HomebrewPresentation.Mark.STREAM -> MaterialTheme.colorScheme.primary
        HomebrewPresentation.Mark.CHIP, HomebrewPresentation.Mark.MEDIA -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Canvas(Modifier.size(25.dp)) {
        val u = size.minDimension / 24f
        val style = Stroke(width = 1.65f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Int, y: Int) = Offset(x * u, y * u)
        fun line(x: Int, y: Int, x2: Int, y2: Int) =
            drawLine(color, p(x,y), p(x2,y2), 1.65f*u, StrokeCap.Round)
        fun box(x: Int, y: Int, w: Int, h: Int, radius: Float = 2f) =
            drawRoundRect(color, p(x,y), Size(w*u,h*u), CornerRadius(radius*u), style = style)
        fun dot(x: Int, y: Int) = drawCircle(color, 1.1f*u, p(x,y))
        fun outline(vararg pairs: Pair<Int,Int>, closed: Boolean = true) {
            val path = Path().apply {
                moveTo(pairs.first().first*u,pairs.first().second*u)
                pairs.drop(1).forEach { (x,y) -> lineTo(x*u,y*u) }
                if (closed) close()
            }
            drawPath(path, color, style = style)
        }
        when (mark) {
            HomebrewPresentation.Mark.GAMEPAD -> {
                outline(7 to 6, 17 to 6, 20 to 9, 22 to 16, 20 to 19, 17 to 18, 14 to 15,
                    10 to 15, 7 to 18, 4 to 19, 2 to 16, 4 to 9)
                line(6,11,10,11); line(8,9,8,13); dot(17,10); dot(19,13)
            }
            HomebrewPresentation.Mark.CHIP -> {
                box(6,6,12,12); box(9,9,6,6,1f)
                for (i in listOf(8,12,16)) { line(i,3,i,6); line(i,18,i,21); line(3,i,6,i); line(18,i,21,i) }
            }
            HomebrewPresentation.Mark.TOOL -> outline(4 to 17, 12 to 9, 12 to 6, 15 to 3, 19 to 3,
                17 to 7, 18 to 10, 22 to 8, 21 to 13, 18 to 15, 15 to 14, 7 to 22, 4 to 21)
            HomebrewPresentation.Mark.STREAM -> {
                box(3,5,18,13); outline(10 to 8,15 to 11,10 to 14); line(8,21,16,21)
            }
            HomebrewPresentation.Mark.MEDIA -> {
                outline(10 to 17,10 to 6,19 to 3,19 to 14,closed=false)
                line(10,9,19,6); drawCircle(color,2.4f*u,p(8,18)); drawCircle(color,2.4f*u,p(17,15))
            }
            HomebrewPresentation.Mark.SPARK -> outline(12 to 2,14 to 9,22 to 12,14 to 14,12 to 22,
                9 to 14,2 to 12,9 to 9)
            HomebrewPresentation.Mark.APP -> {
                box(4,4,7,7); box(13,4,7,7); box(4,13,7,7); box(13,13,7,7)
            }
        }
    }
}

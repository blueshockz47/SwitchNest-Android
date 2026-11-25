package com.switchnest.android
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

@Composable fun NestNavIcon(index:Int) {
    val color=LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        val u=size.width/24f
        fun line(x:Float,y:Float,a:Float,b:Float) = drawLine(color,Offset(x*u,y*u),Offset(a*u,b*u),2*u,StrokeCap.Round)
        fun rect(x:Float,y:Float,w:Float,h:Float)=drawRect(color,Offset(x*u,y*u),Size(w*u,h*u),style=Stroke(1.8f*u))
        when(index) {
            0 -> { line(3f,11f,12f,3f);line(12f,3f,21f,11f);line(5f,10f,5f,21f);line(19f,10f,19f,21f);line(5f,21f,19f,21f);rect(10f,14f,4f,7f) }
            1 -> { line(3f,8f,21f,8f);line(17f,4f,21f,8f);line(17f,12f,21f,8f);line(21f,16f,3f,16f);line(7f,12f,3f,16f);line(7f,20f,3f,16f) }
            2 -> { rect(3f,3f,7f,7f);rect(14f,3f,7f,7f);rect(3f,14f,7f,7f);rect(14f,14f,7f,7f) }
            else -> { for(y in listOf(5f,12f,19f)) line(3f,y,21f,y); for((x,y) in listOf(8f to 5f,16f to 12f,10f to 19f)) { drawCircle(color,3*u,Offset(x*u,y*u)) } }
        }
    }
}

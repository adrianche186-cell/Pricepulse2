package com.adrian.pricepulse.ui.theme

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adrian.pricepulse.R

@Composable
fun PulseIntro() {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(3800, easing = LinearEasing)) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF080E18))) {
        Row(Modifier.align(Alignment.TopCenter).padding(top = maxHeight * 0.24f), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.pricepulse_logo), "PricePulse", Modifier.size(76.dp))
            Spacer(Modifier.width(10.dp))
            Text("PricePulse", color = Color(0xFFF1F5F9), fontSize = 32.sp, fontWeight = FontWeight.Bold)
        }
        Canvas(Modifier.fillMaxWidth().height(110.dp).align(Alignment.TopCenter).offset(y = maxHeight * 0.48f)) {
            val points = listOf(0f to .5f, .18f to .5f, .24f to .38f, .28f to .5f, .34f to .5f, .38f to .65f, .42f to .06f, .47f to .94f, .52f to .35f, .56f to .5f, .65f to .5f, .71f to .28f, .77f to .5f, 1f to .5f)
            val path = Path().apply { moveTo(0f, size.height * .5f); for ((x,y) in points.drop(1)) lineTo(x*size.width,y*size.height) }
            val measure = PathMeasure().apply { setPath(path,false) }
            val visible = Path()
            measure.getSegment(0f, measure.length * progress.value, visible, true)
            val brush = Brush.horizontalGradient(listOf(Color(0xFF22D3EE), Color(0xFF3B82F6), Color(0xFF34D399)))
            drawPath(visible, brush, alpha = .15f, style = Stroke(10.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(visible, brush, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

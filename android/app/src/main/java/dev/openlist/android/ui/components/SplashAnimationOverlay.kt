package dev.openlist.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.openlist.android.ui.theme.BrandCyan
import dev.openlist.android.ui.theme.BrandIndigo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Smooth 60/120fps animated launch splash overlay with orbital sweep ring,
 * spring-overshoot emblem reveal, and silky fade-out into the main UI.
 */
@Composable
fun OpenListLaunchSplashOverlay(
    onFinished: () -> Unit,
) {
    var visible by remember { mutableStateOf(true) }
    val emblemScale = remember { Animatable(0.5f) }
    val ringSweep = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            emblemScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow,
                ),
            )
        }
        launch {
            ringSweep.animateTo(
                targetValue = 360f,
                animationSpec = tween(durationMillis = 750, easing = FastOutSlowInEasing),
            )
        }
        delay(220L)
        textAlpha.animateTo(1f, animationSpec = tween(380))
        delay(550L)
        visible = false
        delay(320L)
        onFinished()
    }

    AnimatedVisibility(
        visible = visible,
        exit = fadeOut(tween(320)) + scaleOut(targetScale = 1.06f, animationSpec = tween(320)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF070B19), Color(0xFF0F1F4A), Color(0xFF081428)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier.size(152.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawArc(
                            brush = Brush.sweepGradient(listOf(BrandIndigo, BrandCyan, BrandIndigo)),
                            startAngle = -90f,
                            sweepAngle = ringSweep.value,
                            useCenter = false,
                            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .scale(emblemScale.value)
                            .clip(RoundedCornerShape(28.dp))
                            .background(Brush.linearGradient(listOf(BrandCyan, BrandIndigo))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "OpenList",
                            tint = Color.White,
                            modifier = Modifier.size(54.dp),
                        )
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text(
                    text = "OpenList",
                    color = Color.White,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
                    modifier = Modifier.alpha(textAlpha.value),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Cloud Drive • NextPlayer Core Engine",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrandCyan.copy(alpha = 0.9f),
                    modifier = Modifier.alpha(textAlpha.value),
                )
            }
        }
    }
}

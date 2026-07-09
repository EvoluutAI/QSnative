package com.getquick.posnative.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.getquick.posnative.sl
import com.getquick.posnative.ui.theme.Accent
import com.getquick.posnative.ui.theme.Ink
import com.getquick.posnative.ui.theme.Primary
import com.getquick.posnative.ui.theme.Primary2
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(
    onAuthenticated: () -> Unit,
    onNotAuthenticated: () -> Unit,
) {
    val ctx = LocalContext.current
    val scale = remember { Animatable(0.7f) }
    val tagAlpha = remember { Animatable(0f) }
    val pulse = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        // Fade-in / scale-up the brand mark
        scale.animateTo(1f, animationSpec = tween(420, easing = FastOutSlowInEasing))
        tagAlpha.animateTo(1f, animationSpec = tween(380, easing = FastOutSlowInEasing))

        // Hold a beat, then check auth and route
        delay(700)
        val token = ctx.sl.session.token()
        if (!token.isNullOrEmpty()) onAuthenticated() else onNotAuthenticated()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(Primary, Primary2, Accent),
                    start = Offset(0f, 0f),
                    end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        // Decorative soft halo behind the logo
        Box(
            modifier = Modifier
                .size(280.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f))
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // Logo tile
            Box(
                modifier = Modifier
                    .size(112.dp)
                    .scale(scale.value)
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        brush = Brush.linearGradient(
                            colors = listOf(Color.White, Color(0xFFE0EAFE)),
                        )
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "G",
                    color = Primary,
                    fontSize = 64.sp,
                    fontWeight = FontWeight.Black,
                    style = androidx.compose.ui.text.TextStyle(letterSpacing = (-2).sp),
                )
            }

            Spacer(Modifier.height(28.dp))

            Text(
                text = "GetQuick POS",
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                style = androidx.compose.ui.text.TextStyle(letterSpacing = (-0.5).sp),
                modifier = Modifier.scale(scale.value),
            )

            Spacer(Modifier.height(6.dp))

            Text(
                text = "Tap. Sell. Done.",
                color = Color.White.copy(alpha = 0.78f * tagAlpha.value),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                style = androidx.compose.ui.text.TextStyle(letterSpacing = 1.sp),
                textAlign = TextAlign.Center,
            )
        }

        // Subtle "thinking" indicator near the bottom
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 56.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = Color.White.copy(alpha = 0.72f),
                strokeWidth = 2.dp,
            )
        }

        // Footer brand
        Box(
            modifier = Modifier.fillMaxSize().padding(bottom = 20.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Text(
                text = "Anguilla · West Indies",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                style = androidx.compose.ui.text.TextStyle(letterSpacing = 2.sp),
            )
        }
    }
}

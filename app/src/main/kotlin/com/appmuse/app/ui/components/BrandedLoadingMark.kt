package com.appmuse.app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import com.appmuse.app.R
import com.appmuse.app.ui.theme.AppMotion
import com.appmuse.app.ui.theme.AppSpacing

/** A gentle brand pulse; reduced motion keeps the artwork completely still. */
@Composable
fun BrandedLoadingMark(modifier: Modifier = Modifier) {
    val pulse = if (rememberReducedMotion()) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "Asali loading")
        val value by transition.animateFloat(
            initialValue = 0.92f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(AppMotion.slow * 2, easing = AppMotion.standardEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "Brand pulse",
        )
        value
    }
    Box(
        modifier = modifier.size(AppSpacing.xxl * 2)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = pulse
                scaleY = pulse
                alpha = pulse
            }.clip(MaterialTheme.shapes.extraLarge)
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(AppSpacing.sm),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_asali_foreground),
                contentDescription = "Asali Player loading",
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

package com.kwentako.app.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToLong

/**
 * The app's motion: short and calm. Things move to explain what happened (a screen came from the
 * right, a section opened below the button), never just to decorate. Compose follows the phone's
 * "Remove animations" setting, so all of this switches off for people who turn that on.
 */
object Motion {
    /** Fast start, gentle stop: for things arriving on screen. */
    val Decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    /** Gentle start, fast finish: for things leaving. */
    val Accelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    const val SHORT = 150
    const val MEDIUM = 300
    const val LONG = 450
}

/** Shrinks a little while the finger is down and springs back on release, like a real button. */
fun Modifier.pressScale(interaction: InteractionSource, pressedScale: Float = 0.96f): Modifier = composed {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow),
        label = "press",
    )
    graphicsLayer { scaleX = scale; scaleY = scale }
}

/** [onClick] plus a light tap felt through the phone (follows the phone's touch-vibration setting). */
@Composable
fun withTapFeedback(onClick: () -> Unit): () -> Unit {
    val view = LocalView.current
    return {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        onClick()
    }
}

/** Content that slides open below its button and folds away again, instead of popping in. */
@Composable
fun ColumnScope.Expandable(visible: Boolean, spacing: Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(tween(Motion.MEDIUM, easing = Motion.Decelerate)) + fadeIn(tween(Motion.MEDIUM)),
        exit = shrinkVertically(tween(Motion.SHORT + 50, easing = Motion.Accelerate)) + fadeOut(tween(Motion.SHORT)),
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
}

/** A "show more" arrow that turns to point up while [expanded]. */
@Composable
fun ExpandArrow(expanded: Boolean) {
    val angle by animateFloatAsState(if (expanded) 180f else 0f, tween(Motion.MEDIUM, easing = Motion.Decelerate), label = "arrow")
    Icon(Icons.Default.ExpandMore, contentDescription = null, modifier = Modifier.rotate(angle))
}

/**
 * A money amount (centavos) that counts smoothly to its new value when it changes, so a new sale
 * visibly adds to today's total. Always ends on the exact amount.
 */
@Composable
fun animatedAmount(target: Long): Long {
    val progress = remember { Animatable(1f) }
    var from by remember { mutableLongStateOf(target) }
    var to by remember { mutableLongStateOf(target) }
    LaunchedEffect(target) {
        if (target == to) return@LaunchedEffect
        from = between(from, to, progress.value)
        to = target
        progress.snapTo(0f)
        progress.animateTo(1f, tween(Motion.LONG + 250, easing = Motion.Decelerate))
    }
    return between(from, to, progress.value)
}

private fun between(from: Long, to: Long, fraction: Float): Long =
    if (fraction >= 1f) to else from + ((to - from) * fraction.toDouble()).roundToLong()

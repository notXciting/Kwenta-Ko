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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Stable
import androidx.compose.ui.platform.LocalDensity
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

    /**
     * Springs instead of fixed-length curves: they start at the finger's speed, settle naturally, and
     * can be interrupted mid-way (tap Back during a slide and it simply turns around), which is what
     * makes motion feel fluid rather than scripted.
     */
    val SlideSpring = spring(dampingRatio = 1f, stiffness = 420f, visibilityThreshold = IntOffset.VisibilityThreshold)

    /**
     * Page slide: a fixed 320 ms with Material's "emphasized decelerate" curve. A full-width slide on a
     * soft spring spends many frames creeping the last few pixels, which reads as lag; this one moves
     * quickly and lands cleanly.
     */
    val PageSlide = tween<IntOffset>(320, easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f))
    val BarSpring = spring(dampingRatio = 1f, stiffness = 700f, visibilityThreshold = IntOffset.VisibilityThreshold)
    const val TAB_FADE = 120
    val PressSpring = spring<Float>(dampingRatio = 0.6f, stiffness = 900f)
    val ReleaseSpring = spring<Float>(dampingRatio = 0.45f, stiffness = 380f)
    val SizeSpring = spring(dampingRatio = 1f, stiffness = 500f, visibilityThreshold = IntSize.VisibilityThreshold)
}

/** Shrinks a little while the finger is down and springs back on release, like a real button. */
fun Modifier.pressScale(interaction: InteractionSource, pressedScale: Float = 0.96f): Modifier = composed {
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        // Sinks quickly under the finger, springs back with a small bounce on release.
        animationSpec = if (pressed) Motion.PressSpring else Motion.ReleaseSpring,
        label = "press",
    )
    // Read only while drawing: the button is redrawn each frame, never re-laid-out or recomposed.
    graphicsLayer { scaleX = scale.value; scaleY = scale.value }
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
        enter = expandVertically(Motion.SizeSpring) + fadeIn(tween(Motion.MEDIUM, delayMillis = 40)),
        exit = shrinkVertically(Motion.SizeSpring) + fadeOut(tween(Motion.SHORT)),
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
}

/** A "show more" arrow that turns to point up while [expanded]. */
@Composable
fun ExpandArrow(expanded: Boolean) {
    val angle = animateFloatAsState(if (expanded) 180f else 0f, spring(dampingRatio = 0.7f, stiffness = 400f), label = "arrow")
    Icon(Icons.Default.ExpandMore, contentDescription = null, modifier = Modifier.graphicsLayer { rotationZ = angle.value })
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

/**
 * Lets a screen's blocks rise gently into place one after another the first time the screen opens
 * (not again when you come back to it, or scroll back up).
 */
@Stable
class Stagger internal constructor(internal val enabled: Boolean) {
    internal val shown = mutableSetOf<Int>()
}

@Composable
fun rememberStagger(): Stagger {
    var played by rememberSaveable { mutableStateOf(false) }
    val stagger = remember { Stagger(enabled = !played) }
    LaunchedEffect(Unit) { played = true }
    return stagger
}

/** Block number [index] of the screen: fades in and rises 20dp, a little after the one above it. */
fun Modifier.staggerIn(stagger: Stagger, index: Int): Modifier = composed {
    val animate = remember { stagger.enabled && stagger.shown.add(index) }
    val progress = remember { Animatable(if (animate) 0f else 1f) }
    val rise = with(LocalDensity.current) { 20.dp.toPx() }
    LaunchedEffect(Unit) {
        if (animate) progress.animateTo(1f, tween(Motion.LONG, delayMillis = 40 * index.coerceAtMost(6), easing = Motion.Decelerate))
    }
    graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * rise
    }
}

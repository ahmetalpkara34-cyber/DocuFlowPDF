package com.docuflow.pdf.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.navigation.NavBackStackEntry

/**
 * Page changes grow out of the button that opened them and shrink back into it on the way back.
 *
 * The app remembers where the screen was last touched. A page opened shortly after a touch grows
 * from that spot; a page opened without one (a file shared to the app) zooms in gently from the middle.
 */
object Motion {
    private class Origin(val point: TransformOrigin, val fromTouch: Boolean)

    private const val OPEN_MS = 400
    private const val CLOSE_MS = 340
    /** How long a touch can lead to a page: also covers picking from a menu the touch opened, or a short job it started. */
    private const val TOUCH_MS = 4000L
    /** Size of the page, compared to the screen, when it starts growing out of a button. */
    private const val SMALL = 0.06f
    /** How visible the page underneath stays while another one is opened over it. */
    private const val BEHIND = 0.7f

    private var touch: Offset? = null
    private var touchedAt = 0L
    private var size = IntSize.Zero
    private val origins = HashMap<String, Origin>()

    /** Notes every touch on the app's screen, without taking it away from the buttons underneath. */
    fun Modifier.watchTouches(): Modifier = onSizeChanged { size = it }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                e.changes.firstOrNull { it.pressed && !it.previousPressed }?.let {
                    touch = it.position; touchedAt = SystemClock.uptimeMillis()
                }
            }
        }
    }

    /** Where [e] grows from, decided once when the page is opened. */
    private fun originOf(e: NavBackStackEntry): Origin = origins.getOrPut(e.id) {
        val t = touch
        if (t != null && size.width > 0 && size.height > 0 && SystemClock.uptimeMillis() - touchedAt < TOUCH_MS) {
            touch = null
            Origin(TransformOrigin((t.x / size.width).coerceIn(0f, 1f), (t.y / size.height).coerceIn(0f, 1f)), true)
        } else Origin(TransformOrigin.Center, false)
    }

    /** The new page grows out of the pressed button. */
    fun open(scope: AnimatedContentTransitionScope<NavBackStackEntry>): EnterTransition {
        val o = originOf(scope.targetState)
        return if (o.fromTouch)
            scaleIn(tween(OPEN_MS, easing = FastOutSlowInEasing), SMALL, o.point) + fadeIn(tween(OPEN_MS / 4, easing = LinearEasing))
        else scaleIn(tween(OPEN_MS, easing = FastOutSlowInEasing), 0.92f) + fadeIn(tween(OPEN_MS / 2))
    }

    /** The page underneath stays while the new one grows over it, and steps back a little. */
    fun stay(): ExitTransition = fadeOut(tween(OPEN_MS, easing = LinearEasing), targetAlpha = BEHIND)

    /** Going back, the page underneath comes forward again. */
    fun back(): EnterTransition = fadeIn(tween(CLOSE_MS, easing = LinearEasing), initialAlpha = BEHIND)

    /** Going back, the page shrinks into the button it came from. */
    fun close(scope: AnimatedContentTransitionScope<NavBackStackEntry>): ExitTransition {
        // Looked up, not removed: the animation asks for this more than once per page change.
        val o = origins[scope.initialState.id] ?: Origin(TransformOrigin.Center, false)
        return if (o.fromTouch)
            scaleOut(tween(CLOSE_MS, easing = FastOutSlowInEasing), SMALL, o.point) +
                fadeOut(tween(CLOSE_MS / 3, delayMillis = CLOSE_MS * 2 / 3, easing = LinearEasing))
        else scaleOut(tween(CLOSE_MS, easing = FastOutSlowInEasing), 0.92f) + fadeOut(tween(CLOSE_MS / 2, delayMillis = CLOSE_MS / 2))
    }

    /** Switching tabs: the old one fades away, then the new one fades in while settling to full size. */
    fun <S> fadeThrough(): AnimatedContentTransitionScope<S>.() -> ContentTransform = {
        (fadeIn(tween(210, delayMillis = 90)) + scaleIn(tween(210, delayMillis = 90), initialScale = 0.92f)) togetherWith fadeOut(tween(90))
    }
}

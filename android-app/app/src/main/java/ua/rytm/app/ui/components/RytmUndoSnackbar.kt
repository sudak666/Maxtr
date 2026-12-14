package ua.rytm.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.rytm.app.ui.LocalReducedMotion
import ua.rytm.app.ui.theme.RytmSpacing

/** How long a single-item delete can still be undone. */
const val UNDO_SECONDS = 5

/**
 * Undo after deleting one item (owner 2026-12-13): a ring that empties and
 * the seconds left, 5…1, then the delete stays. [RytmSnackbar] draws it;
 * the timer lives there, so the duration here is only a fallback for a host
 * that draws plain snackbars.
 */
class UndoSnackbarVisuals(
    override val message: String,
    override val actionLabel: String,
    val seconds: Int = UNDO_SECONDS,
) : SnackbarVisuals {
    override val withDismissAction: Boolean get() = false
    override val duration: SnackbarDuration get() = SnackbarDuration.Long
}

/** The number on the ring, for tests only: accessibility services ignore custom keys. */
val UndoSecondsKey = SemanticsPropertyKey<Int>("UndoSeconds")
private var SemanticsPropertyReceiver.undoSeconds by UndoSecondsKey

/** The number on the ring: [UNDO_SECONDS] at the start, 1 in the last second, never 0. */
fun undoSecondsLeft(remainingMs: Long): Int {
    val seconds = remainingMs / 1000 + if (remainingMs % 1000 > 0) 1 else 0
    return seconds.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
}

/** Longest countdown the ring shows (Android's own «Час на дію» tops out at 2 minutes). */
private const val MAX_COUNTDOWN_MS = 10 * 60_000L

/**
 * How long the undo bar stays: [baseMs], or longer when Android recommends it
 * for a message with a control (TalkBack, «Час на дію»). Null means no timer:
 * on Android 8–9 with TalkBack the recommendation is «forever», and the ring
 * used to sit at «1» for good. The bar then waits for «Скасувати» or the next one.
 */
fun undoTotalMs(baseMs: Long, recommendedMs: Long?): Long? =
    maxOf(baseMs, recommendedMs ?: baseMs).takeIf { it <= MAX_COUNTDOWN_MS }

/**
 * Shows the undo bar and returns true when the person tapped «Скасувати».
 * A previous undo bar still on screen is closed first (its delete stays),
 * so a second delete never waits in the queue behind the first one's timer.
 */
suspend fun SnackbarHostState.showUndo(message: String, actionLabel: String): Boolean {
    if (currentSnackbarData?.visuals is UndoSnackbarVisuals) currentSnackbarData?.dismiss()
    return showSnackbar(UndoSnackbarVisuals(message, actionLabel)) == SnackbarResult.ActionPerformed
}

/** The app's snackbar: the undo bar for [UndoSnackbarVisuals], the plain M3 one otherwise. */
@Composable
fun RytmSnackbar(data: SnackbarData) {
    val visuals = data.visuals
    if (visuals !is UndoSnackbarVisuals) {
        Snackbar(data)
        return
    }
    val a11y = LocalAccessibilityManager.current
    // TalkBack users get the longer time Android recommends for a message
    // with a control in it; the ring then simply starts at a higher number.
    val totalMs = remember(visuals, a11y) {
        val base = visuals.seconds * 1000L
        undoTotalMs(base, a11y?.calculateRecommendedTimeoutMillis(base, containsIcons = false, containsText = true, containsControls = true))
    }
    var remainingMs by remember(visuals) { mutableLongStateOf(totalMs ?: 0L) }
    LaunchedEffect(visuals) {
        val total = totalMs ?: return@LaunchedEffect
        val start = withFrameMillis { it }
        while (remainingMs > 0L) {
            val now = withFrameMillis { it }
            remainingMs = (total - (now - start)).coerceAtLeast(0L)
        }
        data.dismiss()
    }
    val reducedMotion = LocalReducedMotion.current
    val seconds = undoSecondsLeft(remainingMs)
    // Reduced motion: the ring steps once a second with the number instead of sweeping.
    val fraction = totalMs?.let { total -> if (reducedMotion) (seconds * 1000f / total).coerceAtMost(1f) else remainingMs.toFloat() / total }
    // Laid out by hand, not with Snackbar's action slot: that slot lines the
    // button up with the content's first baseline, which here is the ring's
    // small digit, so «Скасувати» sat visibly lower than the message (A51).
    Surface(
        modifier = Modifier.padding(RytmSpacing.md),
        shape = SnackbarDefaults.shape,
        color = SnackbarDefaults.color,
        contentColor = SnackbarDefaults.contentColor,
        shadowElevation = 6.dp,
    ) {
        ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = RytmSpacing.lg, end = RytmSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (fraction != null) {
                    UndoCountdownRing(fraction = fraction, seconds = seconds)
                    Spacer(Modifier.width(RytmSpacing.md))
                }
                Text(
                    visuals.message,
                    modifier = Modifier.weight(1f).padding(vertical = RytmSpacing.sm),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(
                    onClick = { data.performAction() },
                    colors = ButtonDefaults.textButtonColors(contentColor = SnackbarDefaults.actionColor),
                ) { Text(visuals.actionLabel, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun UndoCountdownRing(fraction: Float, seconds: Int) {
    val color = LocalContentColor.current
    // Decorative: TalkBack reads the message and the button, not a ticking number.
    Box(Modifier.size(28.dp).clearAndSetSemantics { undoSeconds = seconds }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(28.dp)) {
            val stroke = 2.5.dp.toPx()
            val inset = stroke / 2
            val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
            val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)
            drawArc(color.copy(alpha = 0.22f), 0f, 360f, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke))
            drawArc(color, -90f, 360f * fraction, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Text(
            seconds.toString(),
            color = color,
            // «120» (Android's longest «Час на дію») still fits inside the ring.
            fontSize = if (seconds >= 100) 10.sp else 13.sp,
            fontWeight = FontWeight.Bold,
            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

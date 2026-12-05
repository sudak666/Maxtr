package ua.rytm.app.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Fades a horizontal chip row out at whichever edge still has content to
 * scroll to. Without it the last chip was cut by a hard vertical edge
 * ("Картка ПУМБ 55 538,4|"), which reads as a layout bug, not "swipe for more".
 */
fun Modifier.fadingEdges(state: LazyListState, width: Dp = 24.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val w = width.toPx().coerceAtMost(size.width / 3)
        if (state.canScrollBackward) {
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = w), size = size.copy(width = w), blendMode = BlendMode.DstIn)
        }
        if (state.canScrollForward) {
            drawRect(
                Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w, endX = size.width),
                topLeft = Offset(size.width - w, 0f), size = size.copy(width = w), blendMode = BlendMode.DstIn,
            )
        }
    }

/**
 * A long sheet's bottom edge fades while there is more below: the edit form
 * ended exactly at the date chips, and its comment and tags read as absent
 * (A51 check 2026-12-05). Put it before verticalScroll, on the viewport.
 */
fun Modifier.fadingBottomEdge(state: androidx.compose.foundation.ScrollState, height: Dp = 40.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (state.canScrollForward) {
            val h = height.toPx().coerceAtMost(size.height / 3)
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - h, endY = size.height),
                topLeft = Offset(0f, size.height - h), size = size.copy(height = h), blendMode = BlendMode.DstIn,
            )
        }
    }

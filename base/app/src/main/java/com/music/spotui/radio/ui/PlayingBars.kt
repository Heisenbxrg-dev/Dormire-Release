package com.music.spotui.radio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.music.spotui.ui.look.rememberReduceMotion

/**
 * Three bars dancing on a dark plate, laid over a cover to mark the song that is playing.
 * The plate is a fixed square so only the bars move. They step [PLAYING_BARS_FPS] times a second
 * ([com.music.spotui.ui.components.rememberFrameClock], on screen only): three endless animations
 * redrew the window at the screen's top rate (120 Hz) for a 24 dp mark whenever its row was shown.
 */
@Composable
fun PlayingBars(modifier: Modifier = Modifier) {
    val reduceMotion = rememberReduceMotion()
    val clock = com.music.spotui.ui.components.rememberFrameClock(running = !reduceMotion, fps = PLAYING_BARS_FPS)
    val barHeights = listOf(0.38f, 0.78f, 0.52f).mapIndexed { index, minimum ->
        // Under "reduce motion" the bars rest at their low mark instead of dancing.
        if (reduceMotion) return@mapIndexed ({ minimum })
        ({ playingBarHeight(index, minimum, clock.value / 1_000_000L) })
    }
    Box(
        modifier = modifier
            .size(24.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.52f)),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.height(14.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            barHeights.forEach { height ->
                Box(
                    Modifier
                        .width(3.dp)
                        .height(14.dp)
                        // Drawn at its height from the bottom: the dance does not relayout (and
                        // recompose) the bars sixty times a second, and the corners stay round.
                        .drawBehind {
                            val barHeight = size.height * height()
                            drawRoundRect(
                                color = Color.White,
                                topLeft = Offset(0f, size.height - barHeight),
                                size = Size(size.width, barHeight),
                                cornerRadius = CornerRadius(2.dp.toPx()),
                            )
                        },
                )
            }
        }
    }
}

/** The bars' steps a second: the eye sees no difference on a mark this small. */
private const val PLAYING_BARS_FPS = 12

/**
 * Bar [index]'s height at [nowMs]: up from [minimum] to full and back, each bar at its own pace
 * (the keyframes the infinite animation had, played forth and back).
 */
private fun playingBarHeight(index: Int, minimum: Float, nowMs: Long): Float {
    val length = 520 + index * 130
    val peakAt = 260 + index * 50
    val cycle = (nowMs % (2L * length)).toInt()
    val t = if (cycle < length) cycle else 2 * length - cycle
    val rise = if (t <= peakAt) t.toFloat() / peakAt else (length - t).toFloat() / (length - peakAt)
    return minimum + (1f - minimum) * rise.coerceIn(0f, 1f)
}

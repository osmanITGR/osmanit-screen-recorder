package com.osmanit.screenrecorder.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.osmanit.screenrecorder.theme.Gold
import com.osmanit.screenrecorder.theme.GoldDeep
import com.osmanit.screenrecorder.theme.GoldLight
import com.osmanit.screenrecorder.theme.Hairline
import com.osmanit.screenrecorder.theme.Midnight
import com.osmanit.screenrecorder.theme.Navy
import com.osmanit.screenrecorder.theme.NavySurface
import com.osmanit.screenrecorder.theme.RecordRed

/** Shared building blocks of the premium look, so every screen gets the same backdrop, cards and gold. */

val GoldBrush = Brush.linearGradient(listOf(GoldLight, Gold, GoldDeep))

/** The app-wide backdrop: deep navy fading to midnight, with a soft red glow at the top and a hint of gold. */
fun Modifier.premiumBackground(): Modifier = this
    .background(Brush.verticalGradient(listOf(Navy, Midnight, Midnight)))
    .drawBehind {
        val w = size.width
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(RecordRed.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(w * 0.5f, size.height * 0.24f),
                radius = w * 0.8f,
            ),
            radius = w * 0.8f,
            center = Offset(w * 0.5f, size.height * 0.24f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Gold.copy(alpha = 0.09f), Color.Transparent),
                center = Offset(w, 0f),
                radius = w * 0.9f,
            ),
            radius = w * 0.9f,
            center = Offset(w, 0f),
        )
    }

/** A frosted navy card with a fine gold-to-navy edge. */
@Composable
fun PremiumCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    // The see-through container isn't a scheme colour, so the text colour has to be given explicitly
    val colors = CardDefaults.cardColors(containerColor = NavySurface.copy(alpha = 0.86f), contentColor = MaterialTheme.colorScheme.onSurface)
    val border = BorderStroke(1.dp, Brush.linearGradient(listOf(Gold.copy(alpha = 0.55f), Hairline, Hairline.copy(alpha = 0.5f))))
    if (onClick != null) {
        Card(onClick = onClick, modifier = modifier, shape = shape, colors = colors, border = border, content = content)
    } else {
        Card(modifier = modifier, shape = shape, colors = colors, border = border, content = content)
    }
}

/** Lets list rows sit directly on the gradient instead of painting flat bands over it. */
@Composable
fun clearListItemColors(): ListItemColors = ListItemDefaults.colors(containerColor = Color.Transparent, leadingIconColor = Gold)

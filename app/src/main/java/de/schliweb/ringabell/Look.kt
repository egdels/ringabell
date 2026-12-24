// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The same few colours as on the desktop (Look.kt there), in Material's roles. */
private val LIGHT = Color(0xFF3F51B5).let { brand ->
    val screen = Color(0xFFF9F9FB)
    val paper = Color(0xFFFFFFFF)
    val note = Color(0xFFE9EBF7)
    val ink = Color(0xFF1B1B1F)
    val muted = Color(0xFF5F6368)
    lightColorScheme(
        primary = brand, onPrimary = Color.White, primaryContainer = note, onPrimaryContainer = ink,
        secondaryContainer = note, onSecondaryContainer = ink, tertiaryContainer = note, onTertiaryContainer = ink,
        background = screen, onBackground = ink, surface = screen, onSurface = ink, onSurfaceVariant = muted,
        surfaceContainerLowest = paper, surfaceContainerLow = paper, surfaceContainer = paper,
        surfaceContainerHigh = screen, surfaceContainerHighest = note,
        outline = Color(0xFF8A8D91), outlineVariant = Color(0xFFD5D7DB), error = Color(0xFFB3261E),
    )
}
private val DARK = Color(0xFF9FA8DA).let { brand ->
    val screen = Color(0xFF141416)
    val paper = Color(0xFF1E1E21)
    val note = Color(0xFF262A40)
    val ink = Color(0xFFE6E6E9)
    val muted = Color(0xFFA9ACB1)
    darkColorScheme(
        primary = brand, onPrimary = Color(0xFF141A3D), primaryContainer = note, onPrimaryContainer = ink,
        secondaryContainer = note, onSecondaryContainer = ink, tertiaryContainer = note, onTertiaryContainer = ink,
        background = screen, onBackground = ink, surface = screen, onSurface = ink, onSurfaceVariant = muted,
        surfaceContainerLowest = paper, surfaceContainerLow = paper, surfaceContainer = paper,
        surfaceContainerHigh = paper, surfaceContainerHighest = note,
        outline = Color(0xFF7A7D82), outlineVariant = Color(0xFF3A3B40), error = Color(0xFFF2B8B5),
    )
}

@Composable
fun Look(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isSystemInDarkTheme()) DARK else LIGHT,
    shapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(12.dp),
        extraLarge = RoundedCornerShape(16.dp),
    ),
    // Material spaces text wider than the system does.
    typography = Typography().run {
        copy(
            bodyLarge = bodyLarge.copy(letterSpacing = 0.sp),
            bodyMedium = bodyMedium.copy(letterSpacing = 0.sp),
            bodySmall = bodySmall.copy(letterSpacing = 0.sp),
        )
    },
    content = { WithFormats(content) },
)

val ROUND = 12.dp
private val INSIDE = PaddingValues(horizontal = 16.dp, vertical = 8.dp)

/** For the one thing to do. */
@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, modifier, enabled, shape = MaterialTheme.shapes.small, contentPadding = INSIDE) {
        Text(text, fontWeight = FontWeight.Bold)
    }

@Composable
fun PlainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    OutlinedButton(
        onClick, modifier, enabled, shape = MaterialTheme.shapes.small, contentPadding = INSIDE,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) { Text(text) }

/** Small and grey: what stands below it, or something nobody has to read. */
@Composable
fun Caption(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)

/** Something the user should know, on its own ground, and what can be done about it. */
@Composable
fun Notice(text: String, change: (@Composable () -> Unit)? = null) = Column(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(ROUND)).padding(16.dp, 12.dp),
    Arrangement.spacedBy(4.dp),
) {
    Text(text, color = MaterialTheme.colorScheme.error)
    change?.invoke()
}

package com.mmusic.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

/** Top-rounded shape shared by the glass song-menu sheets. */
val GlassSheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

/** Dark scrim laid over the blurred cover so sheet text stays readable. */
private val GlassSheetScrim = Color(0xFF101010).copy(alpha = 0.55f)

/**
 * Sheet content on a glass background: the song cover, heavily blurred, under
 * a dark scrim. The sheet lives in its own window, so a real backdrop blur
 * cannot sample the page behind it - the cover is blurred instead.
 *
 * Pass `containerColor = Color.Transparent`, `shape = GlassSheetShape`,
 * `dragHandle = null` and `contentWindowInsets = WindowInsets(0, 0, 0, 0)` to
 * the surrounding [androidx.compose.material3.ModalBottomSheet].
 */
@Composable
fun GlassMenuSheet(
    coverModel: Any?,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(GlassSheetShape),
    ) {
        GlassSheetBackground(coverModel)
        // Drag handle drawn inside the sheet so it sits on the glass too.
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 10.dp)
                .size(width = 32.dp, height = 4.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.4f)),
        )
        GlassSheetTheme {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(top = 14.dp)
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun BoxScope.GlassSheetBackground(coverModel: Any?) {
    if (coverModel != null) {
        HdAsyncImage(
            model = coverModel,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    // Overscan so the blurred edges don't fade inside the sheet.
                    scaleX = 1.3f
                    scaleY = 1.3f
                }
                .blur(70.dp),
        )
    } else {
        Box(Modifier.matchParentSize().background(Color(0xFF16151B)))
    }
    Box(Modifier.matchParentSize().background(GlassSheetScrim))
}

/**
 * Re-tints the theme for content drawn on the dark glass: light text and
 * translucent white fills for menu rows and quick actions.
 */
@Composable
private fun GlassSheetTheme(content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    MaterialTheme(
        colorScheme = base.copy(
            onSurface = Color.White,
            onSurfaceVariant = Color.White.copy(alpha = 0.72f),
            surfaceVariant = Color.White.copy(alpha = 0.2f),
            outlineVariant = Color.White.copy(alpha = 0.22f),
        ),
        content = content,
    )
}

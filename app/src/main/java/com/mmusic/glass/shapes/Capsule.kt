package com.mmusic.glass.shapes

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape

/**
 * Local stand-in for `com.kyant.shapes.Capsule`.
 *
 * The reference app pulls this from `io.github.kyant0:shapes`. We only need the capsule
 * shape here, so it is expressed as a fully-rounded [RoundedCornerShape] (a
 * `CornerBasedShape`, which the ported lens effect understands).
 */
fun Capsule(): Shape = RoundedCornerShape(percent = 50)

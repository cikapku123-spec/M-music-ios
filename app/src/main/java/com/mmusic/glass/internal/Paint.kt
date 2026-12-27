package com.mmusic.glass.internal

import android.graphics.BlurMaskFilter
import androidx.compose.ui.graphics.AndroidPaint
import androidx.compose.ui.graphics.Paint
import com.mmusic.glass.RuntimeShader
import com.mmusic.glass.asAndroidRuntimeShader

private fun Paint.nativePaint(): android.graphics.Paint =
    (this as AndroidPaint).asFrameworkPaint()

internal fun Paint.blur(radius: Float) {
    this.nativePaint().maskFilter =
        if (radius > 0f) BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
        else null
}

internal fun Paint.setRuntimeShader(runtimeShader: RuntimeShader?) {
    this.nativePaint().shader = runtimeShader?.asAndroidRuntimeShader()
}

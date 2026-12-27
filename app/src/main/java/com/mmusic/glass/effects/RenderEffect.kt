package com.mmusic.glass.effects

import androidx.compose.ui.graphics.RenderEffect
import com.mmusic.glass.BackdropEffectScope
import com.mmusic.glass.RuntimeShader
import com.mmusic.glass.internal.RuntimeShaderEffect
import com.mmusic.glass.internal.chain
import com.mmusic.glass.isRenderEffectSupported
import com.mmusic.glass.isRuntimeShaderSupported
import kotlin.contracts.ExperimentalContracts

fun BackdropEffectScope.effect(effect: RenderEffect) {
    if (!isRenderEffectSupported()) return

    renderEffect = renderEffect.chain(effect)
}

@OptIn(ExperimentalContracts::class)
fun BackdropEffectScope.runtimeShaderEffect(
    key: String,
    shaderString: String,
    uniformShaderName: String,
    block: RuntimeShader.() -> Unit
) {
    if (!isRuntimeShaderSupported()) return

    val effect =
        RuntimeShaderEffect(
            runtimeShader = obtainRuntimeShader(key, shaderString).apply(block),
            uniformShaderName = uniformShaderName
        )
    renderEffect = renderEffect.chain(effect)
}

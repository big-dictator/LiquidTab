package io.github.offlineglass.rendering

/** Only the exact effective translation participates in a unit-scale wrapper key. */
internal object FeedCollapseScene {
    fun stageTranslationKey(inputs: ExactRenderInputs, centerX: Float, centerY: Float,
                            sourceX: Float, sourceY: Float) {
        inputs.set(2, centerX - sourceX)
        inputs.set(3, centerY - sourceY)
        inputs.set(6, 0f)
        inputs.set(7, 0f)
    }
}

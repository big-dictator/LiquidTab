package io.github.offlineglass.hook.adapters.systemui

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Six band energies for the right icon. Preserve left/right energy even for antiphase stereo. */
internal class IslandPcmBands(sampleRate: Int, private val channels: Int = 2) {
    companion object {
        const val COUNT = 6
    }

    private val filters = arrayOf(
        Band(sampleRate, 195.0, 0.707, Shape.LOW),
        Band(sampleRate, 410.0, 0.90, Shape.MIDDLE),
        Band(sampleRate, 890.0, 0.90, Shape.MIDDLE),
        Band(sampleRate, 1850.0, 0.90, Shape.MIDDLE),
        Band(sampleRate, 3700.0, 0.90, Shape.MIDDLE),
        Band(sampleRate, 5900.0, 0.707, Shape.HIGH),
    )
    private val gain = doubleArrayOf(6.0, 5.4, 5.6, 6.8, 9.4, 15.0)

    private val silentLevels = FloatArray(COUNT)
    private var silent = true

    fun read(samples: ShortArray, count: Int): FloatArray {
        val size = count - count % channels
        // A zero PCM block presents no frequency energy. Clear filter history once
        // so prolonged silence needs only a scan of the incoming samples.
        if ((0 until size).none { samples[it] != 0.toShort() }) {
            if (!silent) {
                for (band in filters) {
                    band.left.reset()
                    band.right.reset()
                }
                silent = true
            }
            return silentLevels
        }
        silent = false
        val levels = FloatArray(COUNT)
        for (i in filters.indices) {
            val band = filters[i]
            var power = 0.0
            if (channels == 1) {
                for (n in 0 until size) {
                    val value = band.left.filter(samples[n] / 32768.0)
                    power += value * value
                }
            } else {
                for (n in 0 until size step 2) {
                    val left = band.left.filter(samples[n] / 32768.0)
                    val right = band.right.filter(samples[n + 1] / 32768.0)
                    power += left * left + right * right
                }
            }
            val rms = sqrt(power / size)
            val energy = (rms - 0.001).coerceAtLeast(0.0) * gain[i]
            // Lift low levels smoothly while preserving headroom for peaks.
            levels[i] = sqrt(energy / (1.0 + energy)).toFloat()
        }
        return levels
    }

    private enum class Shape { LOW, MIDDLE, HIGH }

    private class Band(rate: Int, hz: Double, q: Double, shape: Shape) {
        private val angle = 2 * PI * hz / rate
        private val cosine = cos(angle)
        private val alpha = sin(angle) / (2 * q)
        private val scale = 1 / (1 + alpha)
        private val b0 = scale * when (shape) {
            Shape.LOW -> (1 - cosine) / 2
            Shape.MIDDLE -> alpha
            Shape.HIGH -> (1 + cosine) / 2
        }
        private val b1 = when (shape) {
            Shape.LOW -> 2 * b0
            Shape.MIDDLE -> 0.0
            Shape.HIGH -> -2 * b0
        }
        private val b2 = if (shape == Shape.MIDDLE) -b0 else b0
        private val a1 = -2 * cosine * scale
        private val a2 = (1 - alpha) * scale
        val left = Channel()
        val right = Channel()

        inner class Channel {
            private var z1 = 0.0
            private var z2 = 0.0

            fun reset() {
                z1 = 0.0
                z2 = 0.0
            }

            fun filter(input: Double): Double {
                val output = b0 * input + z1
                z1 = b1 * input - a1 * output + z2
                z2 = b2 * input - a2 * output
                return output
            }
        }
    }
}

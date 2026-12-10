package com.enhancedbass.app.analysis

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Direct-form-I biquad, double precision. */
class Biquad private constructor(
    private val b0: Double,
    private val b1: Double,
    private val b2: Double,
    private val a1: Double,
    private val a2: Double,
) {
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    fun process(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1
        x1 = x
        y2 = y1
        y1 = y
        return y
    }

    companion object {
        fun lowPass(sampleRate: Int, cutoffHz: Double, q: Double = 0.707): Biquad {
            require(sampleRate > 0)
            val w0 = 2.0 * PI * cutoffHz / sampleRate.toDouble()
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            return Biquad(
                b0 = (1.0 - cosW0) / 2.0 / a0,
                b1 = (1.0 - cosW0) / a0,
                b2 = (1.0 - cosW0) / 2.0 / a0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha) / a0,
            )
        }

        fun highPass(sampleRate: Int, cutoffHz: Double, q: Double = 0.707): Biquad {
            require(sampleRate > 0)
            val w0 = 2.0 * PI * cutoffHz / sampleRate.toDouble()
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            return Biquad(
                b0 = (1.0 + cosW0) / 2.0 / a0,
                b1 = -(1.0 + cosW0) / a0,
                b2 = (1.0 + cosW0) / 2.0 / a0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha) / a0,
            )
        }
    }
}

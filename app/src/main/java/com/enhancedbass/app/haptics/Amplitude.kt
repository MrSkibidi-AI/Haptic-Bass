package com.enhancedbass.app.haptics

/**
 * Maps a requested 0..255 amplitude onto the played waveform. Values under 8
 * are kept as-is: flooring them to 8 made 1% bass as strong as a low rumble.
 */
internal fun quantizeAmplitude(amplitude: Int): Int = when {
    amplitude <= 0 -> 0
    amplitude < 8 -> amplitude
    else -> (amplitude / 8) * 8
}

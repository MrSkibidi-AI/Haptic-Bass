package com.enhancedbass.app.haptics

/**
 * The analysed lanes shown as ghosts behind the editor's manual clips.
 * [kickOnsets] holds one frame index per detected hit; the cached kick lane
 * itself is the two-frame tap, so its leading edge is the hit.
 */
class AutoLanes(
    val frameMs: Int,
    val bass: ByteArray,
    val kickOnsets: IntArray,
)

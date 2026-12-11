package com.enhancedbass.app.data

import android.content.Context
import com.enhancedbass.app.haptics.HapticTrack
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

class HapticCache(context: Context) {
    private val dir = File(context.filesDir, "haptics").apply { mkdirs() }

    fun fileFor(id: String): File = File(dir, "$id.hpt")

    fun has(id: String): Boolean {
        val file = fileFor(id)
        if (!file.isFile) return false
        return try {
            DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
                input.readInt() == MAGIC && input.readInt() == VERSION
            }
        } catch (_: Exception) {
            false
        }
    }

    fun delete(id: String) {
        fileFor(id).delete()
    }

    fun load(id: String): HapticTrack? {
        val file = fileFor(id)
        if (!file.isFile) return null
        return try {
            DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
                if (input.readInt() != MAGIC) return null
                if (input.readInt() != VERSION) return null
                val frameMs = input.readInt()
                val durationMs = input.readLong()
                val count = input.readInt()
                if (frameMs <= 0 || count <= 0 || count > 2_000_000) return null
                val bass = ByteArray(count)
                val kick = ByteArray(count)
                input.readFully(bass)
                input.readFully(kick)
                val waveformCount = input.readInt()
                if (waveformCount < 0 || waveformCount > 1_000_000) return null
                val waveform = ByteArray(waveformCount)
                input.readFully(waveform)
                HapticTrack(frameMs, bass, kick, durationMs, waveform)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun save(id: String, track: HapticTrack) {
        val target = fileFor(id)
        val tmp = File(dir, "$id.tmp")
        try {
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp))).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(VERSION)
                out.writeInt(track.frameMs)
                out.writeLong(track.durationMs)
                out.writeInt(track.bass.size)
                out.write(track.bass)
                out.write(track.kick)
                out.writeInt(track.waveform.size)
                out.write(track.waveform)
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } catch (_: Exception) {
            tmp.delete()
        }
    }

    private companion object {
        const val MAGIC = 0x45424831

        /** 13: full-strength analysed kicks, plus the earlier band/duck fixes. */
        const val VERSION = 13
    }
}

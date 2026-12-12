package com.example.data.waveform

import com.example.domain.model.DataSourceType
import com.example.domain.model.RespiratorySample
import com.example.security.KeystoreCryptoManager
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Encrypted, GZIP-compressed binary waveform container (`.as11wf`)
 * for high-frequency respiratory signals without bloating Room SQLite tables.
 *
 * Format v2 preserves NULL channels faithfully using `Float.NaN` (and `-1` byte for unknown `maskOn`)
 * so missing telemetry channels are NEVER coerced to `0f`.
 */
class WaveformBinaryStore(
    private val baseDir: File,
    private val cryptoManager: KeystoreCryptoManager,
) {
    private val waveformsDir: File
        get() = File(baseDir, "waveforms").apply { mkdirs() }

    fun writeSessionSamples(sessionId: String, samples: List<RespiratorySample>): File {
        val safeId = sessionId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val targetFile = resolveConfinedFile("$safeId.as11wf")

        val rawBytes = encodeSamples(samples)
        val compressed = ByteArrayOutputStream().use { bos ->
            GZIPOutputStream(bos).use { gzip -> gzip.write(rawBytes) }
            bos.toByteArray()
        }
        val encrypted = cryptoManager.encrypt(compressed)
        targetFile.writeBytes(encrypted)
        return targetFile
    }

    fun readSessionSamples(sessionId: String): List<RespiratorySample> {
        val safeId = sessionId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val file = resolveConfinedFile("$safeId.as11wf")
        if (!file.exists()) return emptyList()

        return runCatching {
            val decrypted = cryptoManager.decrypt(file.readBytes())
            val decompressed = GZIPInputStream(ByteArrayInputStream(decrypted)).use { it.readBytes() }
            decodeSamples(decompressed)
        }.getOrDefault(emptyList())
    }

    fun deleteSessionWaveform(sessionId: String) {
        val safeId = sessionId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        runCatching { resolveConfinedFile("$safeId.as11wf").delete() }
    }

    fun deleteAllWaveforms() {
        waveformsDir.listFiles()?.forEach { it.delete() }
    }

    private fun resolveConfinedFile(fileName: String): File {
        val root = waveformsDir.canonicalFile
        val resolved = File(root, fileName).canonicalFile
        require(resolved.path.startsWith(root.path + File.separator)) {
            "Waveform file path escapes storage directory"
        }
        return resolved
    }

    fun encodeSamples(samples: List<RespiratorySample>): ByteArray {
        val bos = ByteArrayOutputStream()
        DataOutputStream(bos).use { out ->
            out.writeBytes(MAGIC_HEADER)
            out.writeInt(FORMAT_VERSION_V2)
            out.writeInt(samples.size)
            for (s in samples) {
                out.writeLong(s.timestampEpochMs)
                out.writeFloat(s.flowLpm ?: Float.NaN)
                out.writeFloat(s.maskPressureCmH2O ?: Float.NaN)
                out.writeFloat(s.therapyPressureCmH2O ?: Float.NaN)
                out.writeFloat(s.leakLpm ?: Float.NaN)
                out.writeFloat(s.respiratoryRateBpm ?: Float.NaN)
                out.writeFloat(s.tidalVolumeMl ?: Float.NaN)
                out.writeFloat(s.minuteVentilationLpm ?: Float.NaN)
                out.writeFloat(s.flowLimitation ?: Float.NaN)
                out.writeFloat(s.snoreIndex ?: Float.NaN)
                val maskByte = when (s.maskOn) {
                    true -> 1
                    false -> 0
                    null -> -1
                }
                out.writeByte(maskByte)
                out.writeByte(s.sourceType.ordinal)
            }
        }
        return bos.toByteArray()
    }

    fun decodeSamples(rawBytes: ByteArray): List<RespiratorySample> {
        DataInputStream(ByteArrayInputStream(rawBytes)).use { inp ->
            val header = ByteArray(4)
            inp.readFully(header)
            require(String(header, Charsets.US_ASCII) == MAGIC_HEADER) {
                "Invalid .as11wf magic header"
            }
            val version = inp.readInt()
            require(version == FORMAT_VERSION_V1 || version == FORMAT_VERSION_V2) {
                "Unsupported .as11wf format version: $version"
            }
            val count = inp.readInt()
            val list = ArrayList<RespiratorySample>(count)
            repeat(count) {
                val ts = inp.readLong()
                val flow = inp.readFloat().takeUnless { it.isNaN() }
                val maskP = inp.readFloat().takeUnless { it.isNaN() }
                val therapyP = inp.readFloat().takeUnless { it.isNaN() }
                val leak = inp.readFloat().takeUnless { it.isNaN() }
                val rr = inp.readFloat().takeUnless { it.isNaN() }
                val tv = inp.readFloat().takeUnless { it.isNaN() }
                val mv = inp.readFloat().takeUnless { it.isNaN() }
                val fl = inp.readFloat().takeUnless { it.isNaN() }
                val snore = inp.readFloat().takeUnless { it.isNaN() }
                val maskByte = inp.readByte().toInt()
                val maskOn: Boolean? = when (maskByte) {
                    1 -> true
                    0 -> false
                    else -> null
                }
                val sourceType = if (version == FORMAT_VERSION_V2) {
                    val ord = inp.readByte().toInt()
                    DataSourceType.entries.getOrElse(ord) { DataSourceType.BLE_DEVICE }
                } else {
                    DataSourceType.BLE_DEVICE
                }
                list.add(
                    RespiratorySample(
                        timestampEpochMs = ts,
                        flowLpm = flow,
                        maskPressureCmH2O = maskP,
                        therapyPressureCmH2O = therapyP,
                        leakLpm = leak,
                        respiratoryRateBpm = rr,
                        tidalVolumeMl = tv,
                        minuteVentilationLpm = mv,
                        flowLimitation = fl,
                        snoreIndex = snore,
                        maskOn = maskOn,
                        sourceType = sourceType
                    )
                )
            }
            return list
        }
    }

    companion object {
        private const val MAGIC_HEADER = "AS11"
        private const val FORMAT_VERSION_V1 = 1
        private const val FORMAT_VERSION_V2 = 2
    }
}

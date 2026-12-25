package com.bharatbussim.game.scenery

import android.content.Context
import android.util.Log
import com.bharatbussim.game.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * Versioned, content-hashed, CRC32-verified binary startup cache container (`BBSK`).
 *
 * Binary Envelope Header (48 bytes, little-endian):
 *   [0..3]   Magic: "BBSK" (0x4B534242)
 *   [4..7]   FormatVersion (Int)
 *   [8..39]  InputHashSha256 (32 bytes)
 *   [40..43] PayloadLengthBytes (Int)
 *   [44..47] PayloadCrc32 (Int)
 *   [48..]   Payload bytes (aligned to 4-byte boundary for direct FloatBuffer/IntBuffer access)
 *
 * Lookup priority:
 * 1. Pre-baked shipped asset (`assets/baked/<fileName>`) via mmap (fast cold start on first install!)
 * 2. Device internal cache (`<filesDir>/bbs_cache/<fileName>`) via mmap (warm start)
 * 3. Runtime rebuild fallback (writes atomically to `<filesDir>/bbs_cache/<fileName>` if space allows)
 */
internal object StartupBinaryCache {

    private const val TAG = "StartupBinaryCache"
    const val MAGIC_INT = 0x4B534242 // "BBSK" little-endian
    const val HEADER_BYTES = 48
    private const val MIN_FREE_HEADROOM_BYTES = 32L * 1024L * 1024L

    /**
     * Master feature toggle backed by `BuildConfig.USE_BAKED_STARTUP_CACHE`.
     * Tests can override this to compare legacy runtime generation vs baked startup paths.
     */
    @Volatile
    var forceEnabledOverride: Boolean? = null

    val isEnabled: Boolean
        get() = forceEnabledOverride ?: BuildConfig.USE_BAKED_STARTUP_CACHE

    /**
     * Optional cache directory override for JVM tests (simulating fresh install, corrupt cache,
     * low storage, read-only filesystem, etc.).
     */
    @Volatile
    var testCacheDirOverride: File? = null

    @Volatile
    var simulateLowStorageBytes: Long? = null

    fun resolveCacheDir(context: Context?): File? {
        testCacheDirOverride?.let { dir ->
            if (!dir.exists()) runCatching { dir.mkdirs() }
            return dir
        }
        val filesDir = context?.filesDir ?: return null
        val dir = File(filesDir, "bbs_cache")
        if (!dir.exists()) runCatching { dir.mkdirs() }
        return dir
    }

    fun cacheFile(context: Context?, fileName: String): File? {
        val dir = resolveCacheDir(context) ?: return null
        return File(dir, fileName)
    }

    /**
     * Attempts to load a validated payload buffer (positioned at byte 0 of payload, limit = payloadSize)
     * from shipped `assets/baked/<fileName>` first, then from internal disk cache `<filesDir>/bbs_cache/<fileName>`.
     *
     * Automatically deletes corrupt or stale disk cache entries. Never throws on corruption.
     */
    fun loadValidatedPayload(
        context: Context?,
        fileName: String,
        expectedVersion: Int,
        expectedInputHash: ByteArray,
        allowShippedAsset: Boolean = true
    ): ByteBuffer? {
        if (!isEnabled) return null

        if (allowShippedAsset) {
            val shippedBuf = FastAssetReader.readAssetBuffer(context, "baked/$fileName", ByteOrder.LITTLE_ENDIAN)
            if (shippedBuf != null) {
                val payload = validateAndSlice(shippedBuf, expectedVersion, expectedInputHash, "asset:baked/$fileName")
                if (payload != null) return payload
            }
        }

        val diskFile = cacheFile(context, fileName)
        if (diskFile != null && diskFile.isFile) {
            val diskBuf = FastAssetReader.readFileBuffer(diskFile, ByteOrder.LITTLE_ENDIAN)
            if (diskBuf != null) {
                val payload = validateAndSlice(diskBuf, expectedVersion, expectedInputHash, diskFile.absolutePath)
                if (payload != null) return payload
            }
            // Corrupt or stale cache on disk -> delete cleanly so next save replaces it
            safeLogW("Evicting stale/corrupt startup cache: ${diskFile.name}")
            runCatching { diskFile.delete() }
        }
        return null
    }

    /**
     * Validates the 48-byte `BBSK` header and full CRC32 checksum, returning a little-endian
     * slice positioned at payload byte 0, or null on any mismatch/truncation/corruption.
     */
    fun validateAndSlice(
        rawBuf: ByteBuffer,
        expectedVersion: Int,
        expectedInputHash: ByteArray,
        sourceLabel: String
    ): ByteBuffer? {
        return try {
            val dup = rawBuf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            if (dup.remaining() < HEADER_BYTES) {
                safeLogW("Cache truncated ($sourceLabel): ${dup.remaining()} < $HEADER_BYTES")
                return null
            }
            val magic = dup.int
            if (magic != MAGIC_INT) {
                safeLogW("Cache bad magic ($sourceLabel): 0x${Integer.toHexString(magic)}")
                return null
            }
            val version = dup.int
            if (version != expectedVersion) {
                safeLogW("Cache version mismatch ($sourceLabel): found=$version expected=$expectedVersion")
                return null
            }
            val storedHash = ByteArray(32)
            dup.get(storedHash)
            if (!storedHash.contentEquals(expectedInputHash)) {
                safeLogW("Cache input hash mismatch ($sourceLabel): inputs changed, rebuilding")
                return null
            }
            val payloadSize = dup.int
            val expectedCrc = dup.int
            if (payloadSize < 0 || dup.remaining() < payloadSize) {
                safeLogW("Cache payload length invalid ($sourceLabel): declared=$payloadSize avail=${dup.remaining()}")
                return null
            }

            // Compute CRC32 over payload
            val crc = CRC32()
            val payloadDup = dup.slice().order(ByteOrder.LITTLE_ENDIAN)
            payloadDup.limit(payloadSize)
            updateCrc32(crc, payloadDup)
            val actualCrc = crc.value.toInt()
            if (actualCrc != expectedCrc) {
                safeLogW("Cache CRC32 mismatch ($sourceLabel): expected=0x${Integer.toHexString(expectedCrc)} actual=0x${Integer.toHexString(actualCrc)}")
                return null
            }
            payloadDup.rewind()
            payloadDup
        } catch (t: Throwable) {
            safeLogW("Cache validation error ($sourceLabel): ${t.message}")
            null
        }
    }

    /**
     * Wraps [payloadBytes] with the 48-byte `BBSK` header and writes atomically (temp file -> fsync -> rename)
     * to [targetFile]. Safely skips write on low storage or read-only filesystem without throwing.
     */
    fun writeAtomic(
        targetFile: File,
        version: Int,
        inputHash: ByteArray,
        payloadBytes: ByteArray,
        payloadLength: Int = payloadBytes.size
    ): Boolean {
        require(inputHash.size == 32) { "Input hash must be 32-byte SHA-256" }
        val totalBytes = HEADER_BYTES.toLong() + payloadLength.toLong()
        val parent = targetFile.parentFile ?: return false
        if (!parent.exists()) {
            runCatching { parent.mkdirs() }
        }
        if (!parent.isDirectory || !parent.canWrite()) {
            safeLogW("Cache dir not writable, skipping write: ${parent.absolutePath}")
            return false
        }
        val freeBytes = simulateLowStorageBytes ?: parent.usableSpace
        if (freeBytes < totalBytes + MIN_FREE_HEADROOM_BYTES) {
            safeLogW("Low storage (${freeBytes / (1024 * 1024)} MB free), skipping cache write for ${targetFile.name}")
            return false
        }

        val crc = CRC32()
        crc.update(payloadBytes, 0, payloadLength)
        val header = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(MAGIC_INT)
        header.putInt(version)
        header.put(inputHash)
        header.putInt(payloadLength)
        header.putInt(crc.value.toInt())

        val tmpFile = File(parent, "${targetFile.name}.${Thread.currentThread().id}.tmp")
        return try {
            FileOutputStream(tmpFile).use { fos ->
                fos.write(header.array())
                fos.write(payloadBytes, 0, payloadLength)
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            if (targetFile.exists()) {
                runCatching { targetFile.delete() }
            }
            val renamed = tmpFile.renameTo(targetFile)
            if (!renamed) {
                // Fallback copy if rename across mount failed
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
            true
        } catch (t: Throwable) {
            safeLogW("Failed atomic cache write for ${targetFile.name}: ${t.message}")
            runCatching { tmpFile.delete() }
            false
        }
    }

    fun writeToCache(
        context: Context?,
        fileName: String,
        version: Int,
        inputHash: ByteArray,
        payloadBytes: ByteArray,
        payloadLength: Int = payloadBytes.size
    ): Boolean {
        val file = cacheFile(context, fileName) ?: return false
        return writeAtomic(file, version, inputHash, payloadBytes, payloadLength)
    }

    /**
     * Streams payload directly to disk via a 64 KB buffered CRC32 stream (ZERO giant Java-heap ByteArray
     * allocation!), then patches the 48-byte `BBSK` header length + CRC32 in place, fsyncs, and atomically
     * renames into [targetFile]. Prevents OOM during first-launch caching of 30-65 MB world/texture blobs.
     */
    fun writeAtomicStream(
        targetFile: File,
        version: Int,
        inputHash: ByteArray,
        estimatedPayloadBytes: Long,
        writePayload: (java.io.OutputStream) -> Unit
    ): Boolean {
        require(inputHash.size == 32) { "Input hash must be 32-byte SHA-256" }
        val totalEstBytes = HEADER_BYTES.toLong() + estimatedPayloadBytes.coerceAtLeast(0L)
        val parent = targetFile.parentFile ?: return false
        if (!parent.exists()) {
            runCatching { parent.mkdirs() }
        }
        if (!parent.isDirectory || !parent.canWrite()) {
            safeLogW("Cache dir not writable, skipping stream write: ${parent.absolutePath}")
            return false
        }
        val freeBytes = simulateLowStorageBytes ?: parent.usableSpace
        if (freeBytes < totalEstBytes + MIN_FREE_HEADROOM_BYTES) {
            safeLogW("Low storage (${freeBytes / (1024 * 1024)} MB free), skipping stream cache write for ${targetFile.name}")
            return false
        }

        val tmpFile = File(parent, "${targetFile.name}.${Thread.currentThread().id}.tmp")
        return try {
            val crc = CRC32()
            var payloadLen = 0L
            FileOutputStream(tmpFile).use { fos ->
                // Write 48-byte placeholder header first
                fos.write(ByteArray(HEADER_BYTES))
                val countingCrcOut = object : java.io.OutputStream() {
                    override fun write(b: Int) {
                        crc.update(b)
                        fos.write(b)
                        payloadLen++
                    }
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        if (len <= 0) return
                        crc.update(b, off, len)
                        fos.write(b, off, len)
                        payloadLen += len
                    }
                }
                val buffered = java.io.BufferedOutputStream(countingCrcOut, 65536)
                writePayload(buffered)
                buffered.flush()
                fos.flush()
            }
            if (payloadLen > Int.MAX_VALUE.toLong()) {
                runCatching { tmpFile.delete() }
                return false
            }
            val header = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            header.putInt(MAGIC_INT)
            header.putInt(version)
            header.put(inputHash)
            header.putInt(payloadLen.toInt())
            header.putInt(crc.value.toInt())
            java.io.RandomAccessFile(tmpFile, "rw").use { raf ->
                raf.seek(0L)
                raf.write(header.array())
                runCatching { raf.fd.sync() }
            }
            if (targetFile.exists()) {
                runCatching { targetFile.delete() }
            }
            val renamed = tmpFile.renameTo(targetFile)
            if (!renamed) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
            true
        } catch (t: Throwable) {
            safeLogW("Failed streaming atomic cache write for ${targetFile.name}: ${t.message}")
            runCatching { tmpFile.delete() }
            false
        }
    }

    fun writeToCacheStream(
        context: Context?,
        fileName: String,
        version: Int,
        inputHash: ByteArray,
        estimatedPayloadBytes: Long,
        writePayload: (java.io.OutputStream) -> Unit
    ): Boolean {
        val file = cacheFile(context, fileName) ?: return false
        return writeAtomicStream(file, version, inputHash, estimatedPayloadBytes, writePayload)
    }

    fun hasValidCacheOnDisk(
        context: Context?,
        fileName: String,
        expectedVersion: Int,
        expectedInputHash: ByteArray
    ): Boolean {
        val f = cacheFile(context, fileName) ?: return false
        if (!f.isFile || f.length() < HEADER_BYTES) return false
        return try {
            val headerBytes = ByteArray(HEADER_BYTES)
            f.inputStream().use { ins ->
                if (ins.read(headerBytes) != HEADER_BYTES) return false
            }
            val bb = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
            if (bb.int != MAGIC_INT) return false
            if (bb.int != expectedVersion) return false
            val storedHash = ByteArray(32)
            bb.get(storedHash)
            if (!storedHash.contentEquals(expectedInputHash)) return false
            val payloadSize = bb.int
            f.length() == HEADER_BYTES.toLong() + payloadSize.toLong()
        } catch (_: Throwable) {
            false
        }
    }

    private fun updateCrc32(crc: CRC32, buf: ByteBuffer) {
        val dup = buf.duplicate()
        if (dup.hasArray()) {
            crc.update(dup.array(), dup.arrayOffset() + dup.position(), dup.remaining())
            return
        }
        val tmp = ByteArray(minOf(65536, dup.remaining().coerceAtLeast(1)))
        while (dup.hasRemaining()) {
            val n = minOf(tmp.size, dup.remaining())
            dup.get(tmp, 0, n)
            crc.update(tmp, 0, n)
        }
    }

    private fun safeLogW(msg: String) {
        try {
            Log.w(TAG, msg)
        } catch (_: Throwable) {
        }
    }
}

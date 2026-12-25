package com.bharatbussim.game.scenery

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.security.MessageDigest

/**
 * High-speed contiguous / memory-mapped asset & file reader.
 *
 * - For uncompressed APK assets (`noCompress` in Gradle), maps the APK slice directly via
 *   `AssetFileDescriptor` + `FileChannel.map(READ_ONLY)` (zero Java heap copy, zero deflate).
 * - For disk cache files, maps via `FileChannel.map(READ_ONLY)` or reads in a single contiguous call.
 * - Provides bulk primitive array readers (`getFloatArray`, `getIntArray`, `getShortArray`) using
 *   typed NIO view buffers so loaders avoid per-vertex Kotlin loops and boxing.
 */
internal object FastAssetReader {

    private const val MMAP_MIN_BYTES = 16 * 1024

    /**
     * Opens an APK asset (or local project asset file in JVM tests) as a little-endian [ByteBuffer].
     * Uses memory-mapping when the asset is stored uncompressed (`openFd`), falling back to a single
     * contiguous direct buffer read otherwise.
     */
    fun readAssetBuffer(
        context: Context?,
        assetPath: String,
        order: ByteOrder = ByteOrder.LITTLE_ENDIAN
    ): ByteBuffer? {
        if (context != null) {
            // Fast path: uncompressed APK entry -> direct memory map
            runCatching {
                context.assets.openFd(assetPath).use { afd ->
                    val len = afd.length
                    if (len in MMAP_MIN_BYTES..Int.MAX_VALUE.toLong()) {
                        FileInputStream(afd.fileDescriptor).use { fis ->
                            val mapped = fis.channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, len)
                            mapped.order(order)
                            return mapped
                        }
                    }
                }
            }
            // Fallback (compressed asset): stream into a direct ByteBuffer without a giant heap ByteArray spike
            runCatching {
                context.assets.open(assetPath).use { stream ->
                    return readStreamIntoDirectBuffer(stream, order)
                }
            }
        }

        // Local filesystem fallback (JVM unit tests & offline build-time baker)
        val localFile = resolveLocalAssetFile(assetPath) ?: return null
        return readFileBuffer(localFile, order)
    }

    private fun readStreamIntoDirectBuffer(
        stream: java.io.InputStream,
        order: ByteOrder
    ): ByteBuffer? {
        val headerSize = StartupBinaryCache.HEADER_BYTES
        val header = ByteArray(headerSize)
        var headerRead = 0
        while (headerRead < headerSize) {
            val n = stream.read(header, headerRead, headerSize - headerRead)
            if (n < 0) break
            headerRead += n
        }
        if (headerRead == 0) return ByteBuffer.allocateDirect(0).order(order)

        if (headerRead == headerSize) {
            val hbb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val magic = hbb.int
            hbb.position(40)
            val payloadSize = hbb.int
            if (magic == StartupBinaryCache.MAGIC_INT &&
                payloadSize >= 0 &&
                payloadSize <= 512 * 1024 * 1024
            ) {
                val expectedTotal = headerSize + payloadSize
                val direct = ByteBuffer.allocateDirect(expectedTotal).order(order)
                direct.put(header, 0, headerSize)
                val scratch = ByteArray(65536)
                var totalRead = headerSize
                var overflowChunk: ByteArray? = null
                var overflowLen = 0
                while (true) {
                    val rem = expectedTotal - totalRead
                    if (rem <= 0) {
                        val extra = stream.read(scratch)
                        if (extra <= 0) break
                        overflowChunk = scratch
                        overflowLen = extra
                        break
                    }
                    val n = stream.read(scratch, 0, minOf(scratch.size, rem))
                    if (n < 0) break
                    if (n > 0) {
                        direct.put(scratch, 0, n)
                        totalRead += n
                    }
                }
                if (overflowChunk == null) {
                    direct.flip()
                    return direct
                }
                // Trailing bytes beyond declared BBSK payload: fall through cleanly via chunk list
                val chunks = ArrayList<ByteArray>(8)
                val first = ByteArray(totalRead)
                direct.flip()
                direct.get(first)
                chunks.add(first)
                chunks.add(overflowChunk.copyOf(overflowLen))
                var grandTotal = totalRead + overflowLen
                while (true) {
                    val buf = ByteArray(256 * 1024)
                    var off = 0
                    while (off < buf.size) {
                        val n = stream.read(buf, off, buf.size - off)
                        if (n < 0) break
                        off += n
                    }
                    if (off <= 0) break
                    chunks.add(if (off == buf.size) buf else buf.copyOf(off))
                    grandTotal += off
                    if (off < buf.size) break
                }
                val out = ByteBuffer.allocateDirect(grandTotal).order(order)
                for (c in chunks) out.put(c)
                out.flip()
                return out
            }
        }

        // Generic chunked stream read for non-BBSK compressed assets
        val chunks = ArrayList<ByteArray>(16)
        chunks.add(if (headerRead == headerSize) header else header.copyOf(headerRead))
        var total = headerRead
        if (headerRead == headerSize) {
            while (true) {
                val buf = ByteArray(256 * 1024)
                var off = 0
                while (off < buf.size) {
                    val n = stream.read(buf, off, buf.size - off)
                    if (n < 0) break
                    off += n
                }
                if (off <= 0) break
                chunks.add(if (off == buf.size) buf else buf.copyOf(off))
                total += off
                if (off < buf.size) break
            }
        }
        val out = ByteBuffer.allocateDirect(total).order(order)
        for (c in chunks) out.put(c)
        out.flip()
        return out
    }

    /**
     * Reads a file into a [ByteBuffer] via memory-mapping (for files >= 16 KB) or single read.
     */
    fun readFileBuffer(
        file: File,
        order: ByteOrder = ByteOrder.LITTLE_ENDIAN
    ): ByteBuffer? {
        if (!file.isFile || !file.canRead()) return null
        val len = file.length()
        if (len <= 0L || len > Int.MAX_VALUE.toLong()) return null
        if (len >= MMAP_MIN_BYTES) {
            val mapped = runCatching {
                RandomAccessFile(file, "r").use { raf ->
                    raf.channel.map(FileChannel.MapMode.READ_ONLY, 0L, len).order(order)
                }
            }.getOrNull()
            if (mapped != null) return mapped
        }
        return runCatching {
            val bytes = file.readBytes()
            ByteBuffer.wrap(bytes).order(order)
        }.getOrNull()
    }

    /**
     * Reads an asset as a single contiguous [ByteArray]. Uses `openFd` when available to avoid
     * repeated stream buffer reallocations.
     */
    fun readAssetBytes(context: Context?, assetPath: String): ByteArray? {
        if (context != null) {
            runCatching {
                context.assets.openFd(assetPath).use { afd ->
                    val len = afd.length.toInt()
                    if (len > 0) {
                        val out = ByteArray(len)
                        FileInputStream(afd.fileDescriptor).use { fis ->
                            fis.channel.position(afd.startOffset)
                            val bb = ByteBuffer.wrap(out)
                            while (bb.hasRemaining()) {
                                val r = fis.channel.read(bb)
                                if (r <= 0) break
                            }
                        }
                        return out
                    }
                }
            }
            runCatching {
                context.assets.open(assetPath).use { return it.readBytes() }
            }
        }
        val local = resolveLocalAssetFile(assetPath) ?: return null
        return runCatching { local.readBytes() }.getOrNull()
    }

    fun resolveLocalAssetFile(assetPath: String): File? {
        val candidates = listOf(
            File("src/main/assets/$assetPath"),
            File("app/src/main/assets/$assetPath"),
            File("/app/applet/app/src/main/assets/$assetPath")
        )
        return candidates.firstOrNull { it.isFile }
    }

    /**
     * Computes a deterministic SHA-256 digest across one or more asset paths and optional salt strings.
     */
    fun computeAssetInputsHash(
        context: Context?,
        assetPaths: List<String>,
        extraSalts: List<String> = emptyList()
    ): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        for (salt in extraSalts) {
            md.update(salt.toByteArray(Charsets.UTF_8))
            md.update(0)
        }
        val chunk = ByteArray(16384)
        for (path in assetPaths) {
            md.update(path.toByteArray(Charsets.UTF_8))
            md.update(0)
            var hashed = false
            if (context != null) {
                runCatching {
                    context.assets.open(path).use { stream ->
                        while (true) {
                            val n = stream.read(chunk)
                            if (n <= 0) break
                            md.update(chunk, 0, n)
                        }
                        hashed = true
                    }
                }
            }
            if (!hashed) {
                val f = resolveLocalAssetFile(path)
                if (f != null) {
                    runCatching {
                        FileInputStream(f).use { fis ->
                            while (true) {
                                val n = fis.read(chunk)
                                if (n <= 0) break
                                md.update(chunk, 0, n)
                            }
                            hashed = true
                        }
                    }
                }
            }
            if (!hashed) {
                md.update("MISSING".toByteArray(Charsets.UTF_8))
            }
            md.update(0)
        }
        return md.digest()
    }

    fun sha256(vararg parts: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        for (p in parts) md.update(p)
        return md.digest()
    }

    fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        val chars = CharArray(digest.size * 2)
        val hex = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }

    /**
     * Bulk-reads [count] floats from [bb] into a new [FloatArray] and advances [bb.position].
     * Uses NIO `asFloatBuffer().get(...)` (single native bulk transfer, zero per-vertex loops).
     */
    fun readFloatArrayBulk(bb: ByteBuffer, count: Int): FloatArray {
        if (count <= 0) return FloatArray(0)
        val out = FloatArray(count)
        bb.asFloatBuffer().get(out, 0, count)
        bb.position(bb.position() + count * 4)
        return out
    }

    /**
     * Bulk-reads [count] ints from [bb] into a new [IntArray] and advances [bb.position].
     */
    fun readIntArrayBulk(bb: ByteBuffer, count: Int): IntArray {
        if (count <= 0) return IntArray(0)
        val out = IntArray(count)
        bb.asIntBuffer().get(out, 0, count)
        bb.position(bb.position() + count * 4)
        return out
    }

    /**
     * Bulk-reads [count] shorts from [bb] into a new [ShortArray] and advances [bb.position].
     */
    fun readShortArrayBulk(bb: ByteBuffer, count: Int): ShortArray {
        if (count <= 0) return ShortArray(0)
        val out = ShortArray(count)
        bb.asShortBuffer().get(out, 0, count)
        bb.position(bb.position() + count * 2)
        return out
    }

    /**
     * Bulk-writes a [FloatArray] into [bb] and advances [bb.position].
     */
    fun writeFloatArrayBulk(bb: ByteBuffer, src: FloatArray, count: Int = src.size) {
        if (count <= 0) return
        bb.asFloatBuffer().put(src, 0, count)
        bb.position(bb.position() + count * 4)
    }

    /**
     * Bulk-writes a [ShortArray] into [bb] and advances [bb.position].
     */
    fun writeShortArrayBulk(bb: ByteBuffer, src: ShortArray, count: Int = src.size) {
        if (count <= 0) return
        bb.asShortBuffer().put(src, 0, count)
        bb.position(bb.position() + count * 2)
    }
}

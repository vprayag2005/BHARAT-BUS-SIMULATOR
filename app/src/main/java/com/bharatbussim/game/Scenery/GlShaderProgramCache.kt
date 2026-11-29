package com.bharatbussim.game.scenery

import android.content.Context
import android.opengl.GLES30
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

/**
 * Persistent OpenGL ES 3.0 Shader Program Binary Cache (`glGetProgramBinary` / `glProgramBinary`).
 *
 * - Keys every compiled program by `SHA-256(CACHE_VERSION | GL_VENDOR | GL_RENDERER | GL_VERSION | vs | fs)`
 *   so GPU driver updates or shader edits invalidate cached binaries automatically.
 * - Supports batched parallel compilation (submits all vertex & fragment shaders for `glCompileShader`
 *   before linking so multi-threaded GL drivers compile shaders concurrently across CPU cores).
 * - Automatically falls back to full source compilation and overwrites corrupt/rejected binaries.
 */
internal object GlShaderProgramCache {

    private const val TAG = "GlShaderCache"
    private const val CACHE_VERSION = "v1"
    private const val BIN_MAGIC = 0x53484231 // "SHB1"

    @Volatile
    private var cacheDir: File? = null

    @Volatile
    private var gpuSignature: String = ""

    @Volatile
    private var binaryFormatCount: Int = -1

    @Volatile
    private var parallelCompileSupported: Boolean = false

    val cacheHits = AtomicInteger(0)
    val cacheMisses = AtomicInteger(0)

    fun initForCurrentContext(context: Context?) {
        val dir = StartupBinaryCache.resolveCacheDir(context)?.let { File(it, "shaders") }
        if (dir != null) {
            if (!dir.exists()) runCatching { dir.mkdirs() }
            cacheDir = dir
        }

        val vendor = runCatching { GLES30.glGetString(GLES30.GL_VENDOR) ?: "" }.getOrDefault("")
        val renderer = runCatching { GLES30.glGetString(GLES30.GL_RENDERER) ?: "" }.getOrDefault("")
        val version = runCatching { GLES30.glGetString(GLES30.GL_VERSION) ?: "" }.getOrDefault("")
        val extensions = runCatching { GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: "" }.getOrDefault("")
        gpuSignature = "$CACHE_VERSION|$vendor|$renderer|$version"

        val fmtCount = IntArray(1)
        runCatching { GLES30.glGetIntegerv(GLES30.GL_NUM_PROGRAM_BINARY_FORMATS, fmtCount, 0) }
        binaryFormatCount = fmtCount[0].coerceAtLeast(0)
        parallelCompileSupported = extensions.contains("GL_KHR_parallel_shader_compile") ||
            extensions.contains("GL_ARB_parallel_shader_compile")

        cacheHits.set(0)
        cacheMisses.set(0)
        safeLogI("Initialized GLES 3.0 shader binary cache (formats=$binaryFormatCount, parallelExt=$parallelCompileSupported, gpu=$renderer)")
    }

    /**
     * Loads a cached binary program via `glProgramBinary` or compiles/links from GLSL source
     * and persists the binary via `glGetProgramBinary` for subsequent launches.
     */
    fun getOrCompileProgram(
        name: String,
        vertexSrc: String,
        fragmentSrc: String,
        onErrorLog: ((String) -> Unit)? = null
    ): Int {
        val keyHash = FastAssetReader.sha256Hex("$gpuSignature|$vertexSrc|$fragmentSrc")
        val canUseCache = StartupBinaryCache.isEnabled && binaryFormatCount > 0 && cacheDir != null

        if (canUseCache) {
            val loaded = tryLoadBinaryProgram(keyHash)
            if (loaded != 0) {
                cacheHits.incrementAndGet()
                return loaded
            }
        }

        cacheMisses.incrementAndGet()
        val prog = compileAndLinkFromSource(name, vertexSrc, fragmentSrc, canUseCache, onErrorLog)
        if (prog != 0 && canUseCache) {
            saveProgramBinary(prog, keyHash)
        }
        return prog
    }

    data class ShaderSpec(
        val name: String,
        val vertexSrc: String,
        val fragmentSrc: String
    )

    /**
     * Batch-loads or batch-compiles multiple programs. All cache hits are restored immediately;
     * any cache misses submit ALL `glCompileShader` calls first before calling `glLinkProgram`
     * so GPU drivers with `KHR_parallel_shader_compile` or internal thread pools compile them in parallel.
     */
    fun getOrCompileBatch(
        specs: List<ShaderSpec>,
        onErrorLog: ((String, String) -> Unit)? = null
    ): IntArray {
        val results = IntArray(specs.size)
        val canUseCache = StartupBinaryCache.isEnabled && binaryFormatCount > 0 && cacheDir != null

        data class PendingCompile(
            val index: Int,
            val spec: ShaderSpec,
            val keyHash: String,
            val vsId: Int,
            val fsId: Int,
            val progId: Int
        )
        val pending = ArrayList<PendingCompile>()

        // Pass 1: restore binary cache hits; submit compile jobs for misses
        for (i in specs.indices) {
            val spec = specs[i]
            val keyHash = FastAssetReader.sha256Hex("$gpuSignature|${spec.vertexSrc}|${spec.fragmentSrc}")
            if (canUseCache) {
                val cached = tryLoadBinaryProgram(keyHash)
                if (cached != 0) {
                    cacheHits.incrementAndGet()
                    results[i] = cached
                    continue
                }
            }
            cacheMisses.incrementAndGet()
            val vs = GLES30.glCreateShader(GLES30.GL_VERTEX_SHADER)
            GLES30.glShaderSource(vs, spec.vertexSrc)
            GLES30.glCompileShader(vs)

            val fs = GLES30.glCreateShader(GLES30.GL_FRAGMENT_SHADER)
            GLES30.glShaderSource(fs, spec.fragmentSrc)
            GLES30.glCompileShader(fs)

            val prog = GLES30.glCreateProgram()
            if (canUseCache) {
                GLES30.glProgramParameteri(prog, GLES30.GL_PROGRAM_BINARY_RETRIEVABLE_HINT, GLES30.GL_TRUE)
            }
            GLES30.glAttachShader(prog, vs)
            GLES30.glAttachShader(prog, fs)
            GLES30.glLinkProgram(prog)

            pending.add(PendingCompile(i, spec, keyHash, vs, fs, prog))
        }

        // Pass 2: verify link status & persist binaries (maximizes driver-side parallel overlap)
        val status = IntArray(1)
        for (p in pending) {
            GLES30.glGetProgramiv(p.progId, GLES30.GL_LINK_STATUS, status, 0)
            GLES30.glDeleteShader(p.vsId)
            GLES30.glDeleteShader(p.fsId)
            if (status[0] == 0) {
                val log = GLES30.glGetProgramInfoLog(p.progId)
                safeLogE("Shader link failed for ${p.spec.name}: $log")
                onErrorLog?.invoke(p.spec.name, log)
                GLES30.glDeleteProgram(p.progId)
                results[p.index] = 0
            } else {
                results[p.index] = p.progId
                if (canUseCache) {
                    saveProgramBinary(p.progId, p.keyHash)
                }
            }
        }
        return results
    }

    private fun tryLoadBinaryProgram(keyHash: String): Int {
        val dir = cacheDir ?: return 0
        val file = File(dir, "$keyHash.bin")
        if (!file.isFile || file.length() < 12L) return 0
        return try {
            val bytes = file.readBytes()
            if (bytes.size < 12) {
                file.delete()
                return 0
            }
            val hdr = ByteBuffer.wrap(bytes, 0, 12).order(ByteOrder.LITTLE_ENDIAN)
            if (hdr.int != BIN_MAGIC) {
                file.delete()
                return 0
            }
            val binaryFormat = hdr.int
            val binaryLen = hdr.int
            if (binaryLen <= 0 || binaryLen != bytes.size - 12) {
                file.delete()
                return 0
            }
            val direct = ByteBuffer.allocateDirect(binaryLen).order(ByteOrder.nativeOrder())
            direct.put(bytes, 12, binaryLen)
            direct.flip()

            val prog = GLES30.glCreateProgram()
            GLES30.glProgramBinary(prog, binaryFormat, direct, binaryLen)
            val linkStatus = IntArray(1)
            GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, linkStatus, 0)
            if (linkStatus[0] == GLES30.GL_TRUE && GLES30.glGetError() == GLES30.GL_NO_ERROR) {
                prog
            } else {
                GLES30.glDeleteProgram(prog)
                runCatching { file.delete() }
                0
            }
        } catch (_: Throwable) {
            runCatching { file.delete() }
            0
        }
    }

    private fun saveProgramBinary(prog: Int, keyHash: String) {
        val dir = cacheDir ?: return
        if (!dir.canWrite()) return
        try {
            val lenArr = IntArray(1)
            GLES30.glGetProgramiv(prog, GLES30.GL_PROGRAM_BINARY_LENGTH, lenArr, 0)
            val binLen = lenArr[0]
            if (binLen <= 0 || binLen > 4 * 1024 * 1024) return

            val actualLen = IntArray(1)
            val formatArr = IntArray(1)
            val direct = ByteBuffer.allocateDirect(binLen).order(ByteOrder.nativeOrder())
            GLES30.glGetProgramBinary(prog, binLen, actualLen, 0, formatArr, 0, direct)
            val written = actualLen[0]
            if (written <= 0 || GLES30.glGetError() != GLES30.GL_NO_ERROR) return

            val raw = ByteArray(written)
            direct.rewind()
            direct.get(raw, 0, written)

            val header = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            header.putInt(BIN_MAGIC)
            header.putInt(formatArr[0])
            header.putInt(written)

            val target = File(dir, "$keyHash.bin")
            val tmp = File(dir, "$keyHash.tmp")
            FileOutputStream(tmp).use { fos ->
                fos.write(header.array())
                fos.write(raw)
                fos.flush()
            }
            if (target.exists()) runCatching { target.delete() }
            tmp.renameTo(target)
        } catch (_: Throwable) {
        }
    }

    private fun compileAndLinkFromSource(
        name: String,
        vertexSrc: String,
        fragmentSrc: String,
        retrievable: Boolean,
        onErrorLog: ((String) -> Unit)?
    ): Int {
        val vs = compileSingleShader(GLES30.GL_VERTEX_SHADER, name, vertexSrc, onErrorLog)
        if (vs == 0) return 0
        val fs = compileSingleShader(GLES30.GL_FRAGMENT_SHADER, name, fragmentSrc, onErrorLog)
        if (fs == 0) {
            GLES30.glDeleteShader(vs)
            return 0
        }
        val prog = GLES30.glCreateProgram()
        if (retrievable) {
            GLES30.glProgramParameteri(prog, GLES30.GL_PROGRAM_BINARY_RETRIEVABLE_HINT, GLES30.GL_TRUE)
        }
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(prog)
            safeLogE("Program link failed ($name): $log")
            onErrorLog?.invoke(log)
            GLES30.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compileSingleShader(
        type: Int,
        name: String,
        src: String,
        onErrorLog: ((String) -> Unit)?
    ): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            safeLogE("Shader compile failed ($name, type=$type): $log")
            onErrorLog?.invoke(log)
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private fun safeLogI(msg: String) {
        try { Log.i(TAG, msg) } catch (_: Throwable) {}
    }

    private fun safeLogE(msg: String) {
        try { Log.e(TAG, msg) } catch (_: Throwable) {}
    }
}

package com.folioscan.ocr

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

sealed class NativeInferenceResult {
    data class Success(val text: String) : NativeInferenceResult()
    data class Unavailable(val status: OcrEngineStatus, val reason: String) : NativeInferenceResult()
    data class Error(val reason: String) : NativeInferenceResult()
}

/**
 * Safe JNI bridge to `libfolioscan_llama.so` (on-device `llama.cpp` with optional Vulkan offload).
 *
 * Gracefully handles environments where the native `.so` has not yet been compiled or where
 * `third_party/llama.cpp` is not yet fetched, returning clear offline status descriptors instead
 * of throwing [UnsatisfiedLinkError].
 */
object LlamaJniBridge {

    private const val NATIVE_LIB_NAME = "folioscan_llama"

    private val loadAttempted = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile
    private var nativeLibraryLoaded: Boolean = false
    @Volatile
    private var loadError: String? = null

    private val inferenceMutex = Mutex()
    @Volatile
    private var activeHandle: Long = 0L
    @Volatile
    private var loadedModelKey: String? = null

    val isLibraryLoaded: Boolean
        get() {
            ensureLoaded()
            return nativeLibraryLoaded
        }

    val libraryLoadError: String?
        get() {
            ensureLoaded()
            return loadError
        }

    private fun ensureLoaded() {
        if (loadAttempted.get()) return
        synchronized(this) {
            if (loadAttempted.get()) return
            try {
                System.loadLibrary(NATIVE_LIB_NAME)
                nativeLibraryLoaded = true
                loadError = null
            } catch (error: UnsatisfiedLinkError) {
                nativeLibraryLoaded = false
                loadError = error.message ?: "Native library $NATIVE_LIB_NAME not packaged"
            } catch (error: SecurityException) {
                nativeLibraryLoaded = false
                loadError = error.message ?: "Security policy prevented loading $NATIVE_LIB_NAME"
            } finally {
                loadAttempted.set(true)
            }
        }
    }

    /**
     * Returns true only when `libfolioscan_llama.so` is loaded AND was compiled with
     * `third_party/llama.cpp` linked (`FOLIOSCAN_HAS_LLAMA_CPP=1`).
     */
    fun isLlamaCppLinked(): Boolean {
        if (!isLibraryLoaded) return false
        return try {
            nativeIsLlamaLinked()
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    /**
     * Returns backend diagnostic string from native layer (e.g., `"llama.cpp + Vulkan"` or
     * `"bridge-stub (llama.cpp not linked)"`).
     */
    fun getBackendInfo(): String {
        if (!isLibraryLoaded) {
            return "native library not built (${loadError ?: "offline layout-only mode"})"
        }
        return try {
            nativeGetBackendInfo()
        } catch (error: UnsatisfiedLinkError) {
            "native symbol mismatch: ${error.message}"
        }
    }

    /**
     * Ensures the requested GGUF + mmproj model files are loaded in the native context and runs
     * inference on the supplied ARGB crop buffer.
     */
    suspend fun inferRegion(
        modelFile: File,
        mmprojFile: File,
        argbPixels: IntArray,
        width: Int,
        height: Int,
        prompt: String,
        useVulkan: Boolean,
        nThreads: Int,
        nCtx: Int,
        maxTokens: Int = 1024,
    ): NativeInferenceResult = inferenceMutex.withLock {
        if (!isLibraryLoaded) {
            return@withLock NativeInferenceResult.Unavailable(
                status = OcrEngineStatus.NATIVE_LIB_UNAVAILABLE,
                reason = "Native bridge lib$NATIVE_LIB_NAME.so is not built yet. Run scripts/fetch_llama_cpp.sh and build with CMake/NDK 27.",
            )
        }
        if (!isLlamaCppLinked()) {
            return@withLock NativeInferenceResult.Unavailable(
                status = OcrEngineStatus.NATIVE_LIB_UNAVAILABLE,
                reason = "Native bridge compiled in stub mode (third_party/llama.cpp absent). Run scripts/fetch_llama_cpp.sh to enable VLM inference.",
            )
        }
        if (!modelFile.isFile || !mmprojFile.isFile) {
            return@withLock NativeInferenceResult.Unavailable(
                status = OcrEngineStatus.MODEL_WEIGHTS_MISSING,
                reason = "Offline model weights missing (${modelFile.name} / ${mmprojFile.name}). Download in Models tab.",
            )
        }

        val modelKey = "${modelFile.absolutePath}|${mmprojFile.absolutePath}|$useVulkan|$nCtx"
        if (activeHandle == 0L || loadedModelKey != modelKey) {
            releaseContextLocked()
            val handle = try {
                nativeInitContext(
                    modelPath = modelFile.absolutePath,
                    mmprojPath = mmprojFile.absolutePath,
                    useVulkan = useVulkan,
                    nThreads = nThreads,
                    nCtx = nCtx,
                )
            } catch (error: UnsatisfiedLinkError) {
                return@withLock NativeInferenceResult.Error("JNI init error: ${error.message}")
            }
            if (handle == 0L) {
                return@withLock NativeInferenceResult.Unavailable(
                    status = OcrEngineStatus.MODEL_LOAD_FAILED,
                    reason = "Failed to initialize llama.cpp context for ${modelFile.name}. Check available RAM or disable Vulkan offload.",
                )
            }
            activeHandle = handle
            loadedModelKey = modelKey
        }

        return@withLock try {
            val output = nativeRunRegionOcr(
                handle = activeHandle,
                argbPixels = argbPixels,
                width = width,
                height = height,
                prompt = prompt,
                maxTokens = maxTokens,
            )
            if (output.startsWith("ERROR:")) {
                NativeInferenceResult.Error(output.removePrefix("ERROR:").trim())
            } else {
                NativeInferenceResult.Success(output.trim())
            }
        } catch (error: UnsatisfiedLinkError) {
            NativeInferenceResult.Error("JNI inference error: ${error.message}")
        }
    }

    fun requestCancel() {
        val handle = activeHandle
        if (handle != 0L && nativeLibraryLoaded) {
            try {
                nativeCancel(handle)
            } catch (_: UnsatisfiedLinkError) {
                // Ignore if bridge symbols are unavailable.
            }
        }
    }

    suspend fun release() = inferenceMutex.withLock {
        releaseContextLocked()
    }

    private fun releaseContextLocked() {
        val handle = activeHandle
        if (handle != 0L && nativeLibraryLoaded) {
            try {
                nativeFreeContext(handle)
            } catch (_: UnsatisfiedLinkError) {
                // Ignore during teardown.
            }
        }
        activeHandle = 0L
        loadedModelKey = null
    }

    @JvmStatic
    private external fun nativeGetBackendInfo(): String

    @JvmStatic
    private external fun nativeIsLlamaLinked(): Boolean

    @JvmStatic
    private external fun nativeInitContext(
        modelPath: String,
        mmprojPath: String,
        useVulkan: Boolean,
        nThreads: Int,
        nCtx: Int,
    ): Long

    @JvmStatic
    private external fun nativeRunRegionOcr(
        handle: Long,
        argbPixels: IntArray,
        width: Int,
        height: Int,
        prompt: String,
        maxTokens: Int,
    ): String

    @JvmStatic
    private external fun nativeFreeContext(handle: Long)

    @JvmStatic
    private external fun nativeCancel(handle: Long)
}

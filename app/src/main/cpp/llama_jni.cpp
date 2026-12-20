#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

#if FOLIOSCAN_HAS_LLAMA_CPP
#include "llama.h"
#endif

#define LOG_TAG "FolioScanLlama"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct FolioScanContext {
    std::string model_path;
    std::string mmproj_path;
    bool use_vulkan = false;
    int32_t n_threads = 4;
    int32_t n_ctx = 4096;
    std::atomic<bool> cancel_requested{false};

#if FOLIOSCAN_HAS_LLAMA_CPP
    llama_model* model = nullptr;
    llama_context* ctx = nullptr;
#endif
};

std::string jstring_to_std(JNIEnv* env, jstring value) {
    if (value == nullptr) {
        return {};
    }
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) {
        return {};
    }
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

void destroy_context(FolioScanContext* handle) {
    if (handle == nullptr) {
        return;
    }
#if FOLIOSCAN_HAS_LLAMA_CPP
    if (handle->ctx != nullptr) {
        llama_free(handle->ctx);
        handle->ctx = nullptr;
    }
    if (handle->model != nullptr) {
        llama_model_free(handle->model);
        handle->model = nullptr;
    }
#endif
    delete handle;
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_folioscan_ocr_LlamaJniBridge_nativeGetBackendInfo(
    JNIEnv* env,
    jclass /* clazz */) {
#if FOLIOSCAN_HAS_LLAMA_CPP
#if FOLIOSCAN_HAS_VULKAN
    return env->NewStringUTF("llama.cpp + Vulkan (NDK 27)");
#else
    return env->NewStringUTF("llama.cpp + CPU (NDK 27)");
#endif
#else
    return env->NewStringUTF("safe-bridge-stub (llama.cpp not fetched)");
#endif
}

JNIEXPORT jboolean JNICALL
Java_com_folioscan_ocr_LlamaJniBridge_nativeIsLlamaLinked(
    JNIEnv* /* env */,
    jclass /* clazz */) {
#if FOLIOSCAN_HAS_LLAMA_CPP
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

JNIEXPORT jlong JNICALL
Java_com_folioscan_ocr_LlamaJniBridge_nativeInitContext(
    JNIEnv* env,
    jclass /* clazz */,
    jstring model_path,
    jstring mmproj_path,
    jboolean use_vulkan,
    jint n_threads,
    jint n_ctx) {
    const std::string model = jstring_to_std(env, model_path);
    const std::string mmproj = jstring_to_std(env, mmproj_path);

    if (model.empty() || mmproj.empty()) {
        LOGE("nativeInitContext: empty model or mmproj path");
        return 0L;
    }

#if FOLIOSCAN_HAS_LLAMA_CPP
    llama_backend_init();

    auto* handle = new FolioScanContext();
    handle->model_path = model;
    handle->mmproj_path = mmproj;
    handle->use_vulkan = (use_vulkan == JNI_TRUE);
    handle->n_threads = n_threads > 0 ? n_threads : 4;
    handle->n_ctx = n_ctx >= 512 ? n_ctx : 4096;

    llama_model_params mparams = llama_model_default_params();
#if FOLIOSCAN_HAS_VULKAN
    mparams.n_gpu_layers = handle->use_vulkan ? 99 : 0;
#else
    mparams.n_gpu_layers = 0;
#endif

    handle->model = llama_model_load_from_file(handle->model_path.c_str(), mparams);
    if (handle->model == nullptr) {
        LOGE("nativeInitContext: failed to load model %s", handle->model_path.c_str());
        destroy_context(handle);
        return 0L;
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(handle->n_ctx);
    cparams.n_threads = handle->n_threads;
    cparams.n_threads_batch = handle->n_threads;

    handle->ctx = llama_init_from_model(handle->model, cparams);
    if (handle->ctx == nullptr) {
        LOGE("nativeInitContext: failed to create context for %s", handle->model_path.c_str());
        destroy_context(handle);
        return 0L;
    }

    LOGI("nativeInitContext: loaded %s (vulkan=%d, threads=%d, ctx=%d)",
         handle->model_path.c_str(),
         handle->use_vulkan ? 1 : 0,
         handle->n_threads,
         handle->n_ctx);
    return reinterpret_cast<jlong>(handle);
#else
    LOGW("nativeInitContext: stub mode; run scripts/fetch_llama_cpp.sh to enable inference");
    return 0L;
#endif
}

JNIEXPORT jstring JNICALL
Java_com_folioscan_ocr_LlamaJniBridge_nativeRunRegionOcr(
    JNIEnv* env,
    jclass /* clazz */,
    jlong handle_ptr,
    jintArray argb_pixels,
    jint width,
    jint height,
    jstring prompt,
    jint max_tokens) {
    if (handle_ptr == 0L || argb_pixels == nullptr || width <= 0 || height <= 0) {
        return env->NewStringUTF("ERROR: Invalid JNI arguments for region OCR.");
    }

    auto* handle = reinterpret_cast<FolioScanContext*>(handle_ptr);
    handle->cancel_requested.store(false);

    const std::string prompt_text = jstring_to_std(env, prompt);
    const jsize pixel_count = env->GetArrayLength(argb_pixels);
    const int64_t expected_pixels = static_cast<int64_t>(width) * static_cast<int64_t>(height);
    if (pixel_count < expected_pixels) {
        return env->NewStringUTF("ERROR: ARGB pixel buffer smaller than width*height.");
    }

    jint* pixels = env->GetIntArrayElements(argb_pixels, nullptr);
    if (pixels == nullptr) {
        return env->NewStringUTF("ERROR: Failed to pin ARGB pixel buffer.");
    }

    // Convert packed ARGB ints into tightly packed RGB bytes for multimodal projector input.
    std::vector<uint8_t> rgb_buffer(static_cast<size_t>(expected_pixels) * 3U);
    for (int64_t i = 0; i < expected_pixels; ++i) {
        const uint32_t c = static_cast<uint32_t>(pixels[i]);
        const size_t base = static_cast<size_t>(i) * 3U;
        rgb_buffer[base] = static_cast<uint8_t>((c >> 16) & 0xFFU);
        rgb_buffer[base + 1] = static_cast<uint8_t>((c >> 8) & 0xFFU);
        rgb_buffer[base + 2] = static_cast<uint8_t>(c & 0xFFU);
    }
    env->ReleaseIntArrayElements(argb_pixels, pixels, JNI_ABORT);

    if (handle->cancel_requested.load()) {
        return env->NewStringUTF("ERROR: Cancelled.");
    }

#if FOLIOSCAN_HAS_LLAMA_CPP
    if (handle->model == nullptr || handle->ctx == nullptr) {
        return env->NewStringUTF("ERROR: llama.cpp model context is not initialized.");
    }

    // Multimodal vision projector integration point (mtmd / clip_model_load) runs here once
    // mmproj encoding is wired for PaddleOCR-VL-1.6 (<__media__>OCR:, Table Recognition:, Formula Recognition:).
    LOGI("nativeRunRegionOcr: received %dx%d RGB crop (%zu bytes), prompt len=%zu, max_tokens=%d",
         width, height, rgb_buffer.size(), prompt_text.size(), max_tokens);
    return env->NewStringUTF(
        "ERROR: llama.cpp core linked, PaddleOCR-VL-1.6 mtmd projector decode loop pending (see docs/PADDLE_INTEGRATION.md).");
#else
    return env->NewStringUTF(
        "ERROR: Native bridge built without llama.cpp (stub mode). Run scripts/fetch_llama_cpp.sh.");
#endif
}

JNIEXPORT void JNICALL
Java_com_folioscan_ocr_LlamaJniBridge_nativeFreeContext(
    JNIEnv* /* env */,
    jclass /* clazz */,
    jlong handle_ptr) {
    if (handle_ptr == 0L) {
        return;
    }
    auto* handle = reinterpret_cast<FolioScanContext*>(handle_ptr);
    destroy_context(handle);
}

JNIEXPORT void JNICALL
Java_com_folioscan_ocr_LlamaJniBridge_nativeCancel(
    JNIEnv* /* env */,
    jclass /* clazz */,
    jlong handle_ptr) {
    if (handle_ptr == 0L) {
        return;
    }
    auto* handle = reinterpret_cast<FolioScanContext*>(handle_ptr);
    handle->cancel_requested.store(true);
}

}  // extern "C"

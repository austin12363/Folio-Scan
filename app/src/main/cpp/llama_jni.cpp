#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

#if FOLIOSCAN_HAS_LLAMA_CPP
#include "llama.h"
#include "mtmd.h"
#include "mtmd-helper.h"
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
    mtmd_context* mtmd_ctx = nullptr;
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
    if (handle->mtmd_ctx != nullptr) {
        mtmd_free(handle->mtmd_ctx);
        handle->mtmd_ctx = nullptr;
    }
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

#if FOLIOSCAN_HAS_LLAMA_CPP
struct SamplerDeleter {
    void operator()(llama_sampler* sampler) const {
        if (sampler != nullptr) {
            llama_sampler_free(sampler);
        }
    }
};
using sampler_ptr = std::unique_ptr<llama_sampler, SamplerDeleter>;

std::string token_to_string(const llama_vocab* vocab, llama_token token) {
    char buf[256];
    const int32_t n = llama_token_to_piece(vocab, token, buf, static_cast<int32_t>(sizeof(buf)), 0, false);
    if (n >= 0) {
        return std::string(buf, static_cast<size_t>(n));
    }
    std::vector<char> large(static_cast<size_t>(-n));
    const int32_t n2 = llama_token_to_piece(vocab, token, large.data(), static_cast<int32_t>(large.size()), 0, false);
    if (n2 <= 0) {
        return {};
    }
    return std::string(large.data(), static_cast<size_t>(n2));
}
#endif

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_folioscan_ocr_LlamaJniBridge_nativeGetBackendInfo(
    JNIEnv* env,
    jclass /* clazz */) {
#if FOLIOSCAN_HAS_LLAMA_CPP
    return env->NewStringUTF("llama.cpp + libmtmd (NDK 27)");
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
    mparams.n_gpu_layers = 0;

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

    mtmd_context_params mtmd_params = mtmd_context_params_default();
    mtmd_params.use_gpu = false;
    mtmd_params.print_timings = false;
    mtmd_params.n_threads = handle->n_threads;
    mtmd_params.warmup = false;

    handle->mtmd_ctx = mtmd_init_from_file(handle->mmproj_path.c_str(), handle->model, mtmd_params);
    if (handle->mtmd_ctx == nullptr) {
        LOGE("nativeInitContext: failed to load mmproj %s", handle->mmproj_path.c_str());
        destroy_context(handle);
        return 0L;
    }

    if (!mtmd_support_vision(handle->mtmd_ctx)) {
        LOGE("nativeInitContext: mmproj does not report vision support: %s", handle->mmproj_path.c_str());
        destroy_context(handle);
        return 0L;
    }

    LOGI("nativeInitContext: loaded model=%s mmproj=%s (threads=%d, ctx=%d)",
         handle->model_path.c_str(),
         handle->mmproj_path.c_str(),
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
    if (handle->model == nullptr || handle->ctx == nullptr || handle->mtmd_ctx == nullptr) {
        return env->NewStringUTF("ERROR: llama.cpp / libmtmd context is not initialized.");
    }

    const int32_t token_limit = std::clamp(static_cast<int32_t>(max_tokens), 16, 2048);

    llama_memory_t memory = llama_get_memory(handle->ctx);
    if (memory != nullptr) {
        llama_memory_clear(memory, true);
    }

    const char* marker = mtmd_default_marker();
    std::string prompt_with_marker = prompt_text;
    if (prompt_with_marker.empty()) {
        prompt_with_marker = std::string(marker) + "OCR:";
    } else if (prompt_with_marker.find(marker) == std::string::npos) {
        prompt_with_marker = std::string(marker) + prompt_with_marker;
    }
    const std::string full_prompt = "User: " + prompt_with_marker + "\nAssistant:\n";

    mtmd::bitmap_ptr bitmap(mtmd_bitmap_init(
        static_cast<uint32_t>(width),
        static_cast<uint32_t>(height),
        rgb_buffer.data()));
    if (!bitmap) {
        return env->NewStringUTF("ERROR: Failed to initialize mtmd bitmap.");
    }

    mtmd::input_chunks_ptr chunks(mtmd_input_chunks_init());
    if (!chunks) {
        return env->NewStringUTF("ERROR: Failed to allocate mtmd input chunks.");
    }

    mtmd_input_text inp_text;
    inp_text.text = full_prompt.c_str();
    inp_text.text_len = full_prompt.size();
    inp_text.add_special = true;
    inp_text.parse_special = true;

    const mtmd_bitmap* bitmaps[1] = {bitmap.get()};
    const int32_t tok_rc = mtmd_tokenize(
        handle->mtmd_ctx,
        chunks.get(),
        &inp_text,
        bitmaps,
        1);
    if (tok_rc != 0) {
        LOGE("nativeRunRegionOcr: mtmd_tokenize failed with code %d", tok_rc);
        return env->NewStringUTF(
            ("ERROR: mtmd_tokenize failed (code " + std::to_string(tok_rc) + ").").c_str());
    }

    llama_pos n_past = 0;
    const int32_t n_batch = static_cast<int32_t>(llama_n_batch(handle->ctx));
    const int32_t eval_rc = mtmd_helper_eval_chunks(
        handle->mtmd_ctx,
        handle->ctx,
        chunks.get(),
        0,
        0,
        n_batch > 0 ? n_batch : 512,
        true,
        &n_past);
    if (eval_rc != 0) {
        LOGE("nativeRunRegionOcr: mtmd_helper_eval_chunks failed with code %d", eval_rc);
        return env->NewStringUTF(
            ("ERROR: mtmd_helper_eval_chunks failed (code " + std::to_string(eval_rc) + ").").c_str());
    }

    const llama_vocab* vocab = llama_model_get_vocab(handle->model);
    if (vocab == nullptr) {
        return env->NewStringUTF("ERROR: Failed to get model vocabulary.");
    }

    sampler_ptr sampler(llama_sampler_init_greedy());
    if (!sampler) {
        return env->NewStringUTF("ERROR: Failed to initialize greedy sampler.");
    }

    const int32_t ctx_limit = static_cast<int32_t>(llama_n_ctx(handle->ctx));
    std::string output;
    output.reserve(512);

    for (int32_t step = 0; step < token_limit; ++step) {
        if (handle->cancel_requested.load()) {
            return env->NewStringUTF("ERROR: Cancelled.");
        }
        if (n_past >= ctx_limit) {
            LOGW("nativeRunRegionOcr: reached context limit (%d)", ctx_limit);
            break;
        }

        const llama_token next_tok = llama_sampler_sample(sampler.get(), handle->ctx, -1);
        if (llama_vocab_is_eog(vocab, next_tok)) {
            break;
        }

        output.append(token_to_string(vocab, next_tok));

        llama_token tok_buf = next_tok;
        const llama_batch batch = llama_batch_get_one(&tok_buf, 1);
        const int32_t dec_rc = llama_decode(handle->ctx, batch);
        if (dec_rc != 0) {
            LOGE("nativeRunRegionOcr: llama_decode failed with code %d at step %d", dec_rc, step);
            if (output.empty()) {
                return env->NewStringUTF(
                    ("ERROR: llama_decode failed (code " + std::to_string(dec_rc) + ").").c_str());
            }
            break;
        }
        ++n_past;
    }

    LOGI("nativeRunRegionOcr: %dx%d completed, %zu output chars", width, height, output.size());
    return env->NewStringUTF(output.c_str());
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

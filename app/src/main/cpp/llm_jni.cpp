// v0.8.0-localai — on-device Korean LLM bridge (llama.cpp + GGUF).
//
// This file is the only native code in the app. It is a thin, literal
// adaptation of llama.cpp v1.1.1 examples/simple/simple.cpp (same
// llama_batch_ext / llama_process calls), so the inference path is the one the
// library itself documents, not a private invention.
//
// No network, no server: the GGUF weights live in the APK assets and are read
// from the app's private files dir by llama_model_load_from_file().
//
// Everything that fails returns 0 / "" and records the real reason in
// lastError(), which the Kotlin layer shows instead of pretending success.

#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <mutex>
#include <string>
#include <vector>

#include "llama.h"

#define LOG_TAG "TechNoteLLM"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace {

std::once_flag g_backend_once;
std::string g_last_error;
std::mutex g_error_mutex;

void set_error(const std::string & msg) {
    std::lock_guard<std::mutex> lock(g_error_mutex);
    g_last_error = msg;
    LOGW("%s", msg.c_str());
}

struct Engine {
    llama_model *             model = nullptr;
    llama_context *           ctx   = nullptr;
    const llama_vocab *       vocab = nullptr;
    struct llama_batch_ext *  batch = nullptr;
    int32_t                   n_threads = 4;
    std::atomic<bool>         cancel{false};
    // Last run statistics (honest numbers, shown in the diagnostics tab).
    int32_t prompt_tokens = 0;
    int32_t gen_tokens    = 0;
    int64_t load_ms       = 0;
    int64_t prompt_ms     = 0;
    int64_t gen_ms        = 0;
};

/** Add tokens [toks, toks+n) at positions pos0.. and decode them in one go. */
bool decode_tokens(Engine * e, const llama_token * toks, int32_t n, llama_pos pos0) {
    llama_batch_ext_clear(e->batch);
    for (int32_t i = 0; i < n; ++i) {
        const int32_t idx = llama_batch_ext_add_token(e->batch, 0, toks[i]);
        if (idx < 0) {
            set_error("llama_batch_ext_add_token failed at index " + std::to_string(i));
            return false;
        }
        const llama_pos pos = pos0 + i;
        if (!llama_batch_ext_set_pos(e->batch, idx, &pos)) {
            set_error("llama_batch_ext_set_pos failed at index " + std::to_string(i));
            return false;
        }
    }
    if (!llama_batch_ext_set_output_logits(e->batch, n - 1, true)) {
        set_error("llama_batch_ext_set_output_logits failed");
        return false;
    }
    const int32_t rc = llama_process(e->ctx, LLAMA_PROCESS_TYPE_DECODE, e->batch);
    if (rc != 0) {
        set_error("llama_process failed: " + std::to_string(rc));
        return false;
    }
    return true;
}

/** True when the tail of [text] contains one of the chat stop markers. */
bool hits_stop(const std::string & text, std::string * cut) {
    static const char * stops[] = {"<|im_end|>", "<|im_start|>", "<|endoftext|>", "<|end|>"};
    for (const char * s : stops) {
        const size_t at = text.find(s);
        if (at != std::string::npos) {
            if (cut) *cut = text.substr(0, at);
            return true;
        }
    }
    return false;
}

void free_engine(Engine * e) {
    if (e == nullptr) return;
    if (e->batch) llama_batch_ext_free(e->batch);
    if (e->ctx)   llama_free(e->ctx);
    if (e->model) llama_model_free(e->model);
    delete e;
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_technote_governor_step01_LocalLlm_nativeVersion(JNIEnv * env, jclass) {
    return env->NewStringUTF(llama_version());
}

JNIEXPORT jstring JNICALL
Java_com_technote_governor_step01_LocalLlm_nativeLastError(JNIEnv * env, jclass) {
    std::lock_guard<std::mutex> lock(g_error_mutex);
    return env->NewStringUTF(g_last_error.c_str());
}

/**
 * Loads the GGUF file and creates one context. Returns 0 on any failure and
 * leaves the reason in lastError().
 */
JNIEXPORT jlong JNICALL
Java_com_technote_governor_step01_LocalLlm_nativeLoad(
        JNIEnv * env, jclass, jstring j_path, jint n_ctx, jint n_threads) {
    if (j_path == nullptr) {
        set_error("모델 경로가 비어 있습니다");
        return 0;
    }
    const char * raw = env->GetStringUTFChars(j_path, nullptr);
    std::string path = raw ? raw : "";
    if (raw) env->ReleaseStringUTFChars(j_path, raw);
    if (path.empty()) {
        set_error("모델 경로가 비어 있습니다");
        return 0;
    }

    std::call_once(g_backend_once, []() { llama_backend_init(); });

    const auto t0 = std::chrono::steady_clock::now();

    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;  // CPU only: no GPU backend is built into this app
    llama_model * model = llama_model_load_from_file(path.c_str(), mp);
    if (model == nullptr) {
        set_error("모델 파일을 열지 못했습니다: " + path);
        return 0;
    }

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx           = static_cast<uint32_t>(n_ctx > 0 ? n_ctx : 2048);
    cp.n_batch         = static_cast<uint32_t>(std::min<uint32_t>(cp.n_ctx, 512));
    cp.n_ubatch        = cp.n_batch;
    cp.n_threads       = n_threads > 0 ? n_threads : 4;
    cp.n_threads_batch = cp.n_threads;
    cp.no_perf         = false;

    llama_context * ctx = llama_init_from_model(model, cp);
    if (ctx == nullptr) {
        llama_model_free(model);
        set_error("추론 컨텍스트를 만들지 못했습니다 (메모리 부족 가능)");
        return 0;
    }

    auto * e = new Engine();
    e->model     = model;
    e->ctx       = ctx;
    e->vocab     = llama_model_get_vocab(model);
    e->batch     = llama_batch_ext_init(ctx);
    e->n_threads = cp.n_threads;
    if (e->batch == nullptr) {
        free_engine(e);
        set_error("배치 생성 실패");
        return 0;
    }
    const auto t1 = std::chrono::steady_clock::now();
    e->load_ms = std::chrono::duration_cast<std::chrono::milliseconds>(t1 - t0).count();

    char desc[256] = {0};
    llama_model_desc(model, desc, sizeof(desc));
    LOGI("model loaded in %lld ms: %s (n_ctx=%u, threads=%d)",
         static_cast<long long>(e->load_ms), desc, cp.n_ctx, cp.n_threads);
    return reinterpret_cast<jlong>(e);
}

JNIEXPORT void JNICALL
Java_com_technote_governor_step01_LocalLlm_nativeFree(JNIEnv *, jclass, jlong handle) {
    free_engine(reinterpret_cast<Engine *>(handle));
}

/** STOP while generating: the loop below returns what it has so far. */
JNIEXPORT void JNICALL
Java_com_technote_governor_step01_LocalLlm_nativeCancel(JNIEnv *, jclass, jlong handle) {
    auto * e = reinterpret_cast<Engine *>(handle);
    if (e) e->cancel.store(true);
}

/**
 * One turn: tokenise the already-formatted chat prompt, evaluate it, then
 * sample tokens until EOG / a chat stop marker / maxTokens / cancel.
 */
JNIEXPORT jstring JNICALL
Java_com_technote_governor_step01_LocalLlm_nativeGenerate(
        JNIEnv * env, jclass, jlong handle, jstring j_prompt,
        jint max_tokens, jfloat temperature, jfloat top_p, jint top_k) {
    auto * e = reinterpret_cast<Engine *>(handle);
    if (e == nullptr) {
        set_error("모델이 로드되지 않았습니다");
        return env->NewStringUTF("");
    }
    e->cancel.store(false);

    const char * praw = env->GetStringUTFChars(j_prompt, nullptr);
    std::string prompt = praw ? praw : "";
    if (praw) env->ReleaseStringUTFChars(j_prompt, praw);
    if (prompt.empty()) {
        set_error("질문이 비어 있습니다");
        return env->NewStringUTF("");
    }

    // --- tokenise -----------------------------------------------------------
    int32_t n_prompt = -llama_tokenize(e->vocab, prompt.c_str(),
                                       static_cast<int32_t>(prompt.size()),
                                       nullptr, 0, false, true);
    if (n_prompt <= 0) {
        set_error("질문을 토큰으로 나누지 못했습니다");
        return env->NewStringUTF("");
    }
    std::vector<llama_token> tokens(static_cast<size_t>(n_prompt));
    if (llama_tokenize(e->vocab, prompt.c_str(),
                       static_cast<int32_t>(prompt.size()),
                       tokens.data(), n_prompt, false, true) < 0) {
        set_error("토큰화 실패");
        return env->NewStringUTF("");
    }
    e->prompt_tokens = n_prompt;

    const uint32_t n_ctx = llama_n_ctx(e->ctx);
    const int32_t room = static_cast<int32_t>(n_ctx) - n_prompt - 8;
    if (room <= 0) {
        set_error("질문이 너무 깁니다 (컨텍스트 " + std::to_string(n_ctx) + " 토큰)");
        return env->NewStringUTF("");
    }
    const int32_t n_predict = std::min<int32_t>(max_tokens, room);

    // --- fresh KV state for every turn --------------------------------------
    llama_memory_clear(llama_get_memory(e->ctx), true);

    const auto t_prompt0 = std::chrono::steady_clock::now();
    const int32_t n_batch = static_cast<int32_t>(llama_n_batch(e->ctx));
    for (int32_t done = 0; done < n_prompt; done += n_batch) {
        const int32_t chunk = std::min(n_batch, n_prompt - done);
        if (!decode_tokens(e, tokens.data() + done, chunk, done)) {
            return env->NewStringUTF("");
        }
    }
    const auto t_prompt1 = std::chrono::steady_clock::now();
    e->prompt_ms = std::chrono::duration_cast<std::chrono::milliseconds>(t_prompt1 - t_prompt0).count();

    // --- sampler ------------------------------------------------------------
    auto sparams = llama_sampler_chain_default_params();
    sparams.no_perf = true;
    llama_sampler * smpl = llama_sampler_chain_init(sparams);
    if (top_k > 0) {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(top_k));
    }
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(top_p, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    std::string out;
    int32_t pos = n_prompt;
    int32_t generated = 0;
    bool stopped = false;

    const auto t_gen0 = std::chrono::steady_clock::now();
    while (generated < n_predict) {
        if (e->cancel.load()) {
            LOGI("generation cancelled by STOP after %d tokens", generated);
            break;
        }
        const llama_token id = llama_sampler_sample(smpl, e->ctx, -1);
        if (llama_vocab_is_eog(e->vocab, id)) {
            stopped = true;
            break;
        }
        char buf[256];
        const int32_t n = llama_token_to_piece(e->vocab, id, buf, sizeof(buf), 0, true);
        if (n > 0) {
            out.append(buf, static_cast<size_t>(n));
            std::string cut;
            if (hits_stop(out, &cut)) {
                out = cut;
                stopped = true;
                break;
            }
        }
        if (!decode_tokens(e, &id, 1, pos)) {
            break;
        }
        pos += 1;
        generated += 1;
    }
    const auto t_gen1 = std::chrono::steady_clock::now();
    e->gen_ms = std::chrono::duration_cast<std::chrono::milliseconds>(t_gen1 - t_gen0).count();
    e->gen_tokens = generated;

    llama_sampler_free(smpl);

    LOGI("generated %d tokens in %lld ms (prompt %d tokens in %lld ms, eog=%d)",
         generated, static_cast<long long>(e->gen_ms), n_prompt,
         static_cast<long long>(e->prompt_ms), stopped ? 1 : 0);

    return env->NewStringUTF(out.c_str());
}

/** [promptTokens, genTokens, loadMs, promptMs, genMs] for the diagnostics tab. */
JNIEXPORT jlongArray JNICALL
Java_com_technote_governor_step01_LocalLlm_nativeStats(JNIEnv * env, jclass, jlong handle) {
    auto * e = reinterpret_cast<Engine *>(handle);
    jlong values[5] = {0, 0, 0, 0, 0};
    if (e != nullptr) {
        values[0] = e->prompt_tokens;
        values[1] = e->gen_tokens;
        values[2] = e->load_ms;
        values[3] = e->prompt_ms;
        values[4] = e->gen_ms;
    }
    jlongArray arr = env->NewLongArray(5);
    if (arr != nullptr) env->SetLongArrayRegion(arr, 0, 5, values);
    return arr;
}

}  // extern "C"

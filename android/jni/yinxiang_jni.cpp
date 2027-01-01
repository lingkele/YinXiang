// M0 JNI v2: session-oriented bridge between the Android app and the
// JNI bridge for the YinXiang Android app over the SpektraLab-derived Vulkan engine.
// Engine: GPL-3.0-or-later, see the repository NOTICES and the in-app About page.
//
// Differences from the P0 bridge this replaces:
//   * registered with JNI_OnLoad + RegisterNatives, so the symbols no longer
//     embed the Kotlin package name (renaming the app is free);
//   * one long-lived session per opened image: source pixels are uploaded once
//     in nativeOpen, parameter changes go through nativeSetParams and tiers are
//     re-rendered on the same session (cached negative / reprint reuse);
//   * pixels cross the boundary as RGBA8, already display-encoded: callers pass
//     input_color_space="sRGB", input_cctf_decoding=true in the base delta and
//     output_color_space="sRGB", output_cctf_encoding=true;
//   * cancellation is safe from another thread (spk_cancel is documented as
//     callable while a render is in flight), so nativeRender never holds g_mutex
//     across spk_render.
//
// Threading contract: all session lifecycle calls (open/setParams/render/close)
// are expected from one render thread. nativeCancel may be called from any
// thread at any time.
#include <jni.h>

#include <cstdint>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

#include "spektrafilm/spk_engine.h"

namespace {

std::mutex g_mutex;
spk_engine* g_engine = nullptr;
std::string g_last_error;

struct SessionSlot {
    spk_session* session = nullptr;
    std::string last_meta;  // JSON of the last successful render
};
std::unordered_map<jint, SessionSlot> g_sessions;
jint g_next_session_id = 1;

std::string jstring_to_utf8(JNIEnv* env, jstring s) {
    if (!s) return {};
    const char* chars = env->GetStringUTFChars(s, nullptr);
    std::string out = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(s, chars);
    return out;
}

// Minimal JSON string escaping for error messages embedded in replies.
std::string json_escape(const std::string& in) {
    std::string out;
    out.reserve(in.size() + 8);
    for (char c : in) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (static_cast<unsigned char>(c) < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof buf, "\\u%04x", c);
                    out += buf;
                } else {
                    out += c;
                }
        }
    }
    return out;
}

std::string err_reply(const std::string& msg) {
    return "{\"ok\":false,\"error\":\"" + json_escape(msg) + "\"}";
}

spk_session* find_session(jint id) {
    auto it = g_sessions.find(id);
    return it == g_sessions.end() ? nullptr : it->second.session;
}

// spk_image wants tightly packed float32 pixels; the Kotlin side hands us RGBA8
// sRGB-encoded pixels. Keeping the values normalised (0..1) and encoded lets the
// engine apply the input CCTF decode declared in the session's delta.
void rgba8_to_float_rgb(const uint8_t* rgba, uint32_t w, uint32_t h, std::vector<float>& out) {
    const size_t n = size_t(w) * h;
    out.resize(n * 3);
    for (size_t i = 0; i < n; ++i) {
        out[i * 3 + 0] = float(static_cast<unsigned char>(rgba[i * 4 + 0])) / 255.0f;
        out[i * 3 + 1] = float(static_cast<unsigned char>(rgba[i * 4 + 1])) / 255.0f;
        out[i * 3 + 2] = float(static_cast<unsigned char>(rgba[i * 4 + 2])) / 255.0f;
    }
}

}  // namespace

extern "C" {

static jstring JNICALL jni_create(JNIEnv* env, jclass, jstring res_dir) {
    std::lock_guard<std::mutex> lock(g_mutex);
    for (auto& kv : g_sessions) {
        if (kv.second.session) spk_session_release(kv.second.session);
    }
    g_sessions.clear();
    if (g_engine) {
        spk_engine_destroy(g_engine);
        g_engine = nullptr;
    }
    const std::string resources = jstring_to_utf8(env, res_dir);
    g_engine = spk_engine_create(resources.c_str(), nullptr);
    std::string reply;
    if (!g_engine) {
        g_last_error = std::string("spk_engine_create failed: ") + spk_last_error(nullptr);
        reply = err_reply(g_last_error);
    } else {
        reply = "{\"ok\":true,\"capabilities\":" + std::string(spk_capabilities(g_engine)) + "}";
    }
    return env->NewStringUTF(reply.c_str());
}

static void JNICALL jni_destroy(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(g_mutex);
    for (auto& kv : g_sessions) {
        if (kv.second.session) spk_session_release(kv.second.session);
    }
    g_sessions.clear();
    if (g_engine) {
        spk_engine_destroy(g_engine);
        g_engine = nullptr;
    }
}

static jstring JNICALL jni_schema(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_engine) return env->NewStringUTF("");
    return env->NewStringUTF(spk_params_schema(g_engine));
}

static jstring JNICALL jni_open(JNIEnv* env, jclass, jobject rgba_buf, jint width, jint height,
                                jstring delta_json) {
    if (!rgba_buf || width <= 0 || height <= 0 || width > 16384 || height > 16384) {
        return env->NewStringUTF(err_reply("bad image dimensions").c_str());
    }
    const uint32_t w = uint32_t(width), h = uint32_t(height);
    const size_t need = size_t(w) * h * 4;
    // A direct ByteBuffer lets Kotlin decode straight into the buffer nativeOpen
    // reads, with no intermediate ByteArray copy (12 MP = 48 MB saved per open).
    void* raw = env->GetDirectBufferAddress(rgba_buf);
    const jlong cap = env->GetDirectBufferCapacity(rgba_buf);
    if (!raw || cap < jlong(need)) {
        return env->NewStringUTF(
            err_reply("nativeOpen needs a direct ByteBuffer of at least w*h*4 RGBA8 bytes").c_str());
    }
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_engine) return env->NewStringUTF(err_reply("engine not created").c_str());

    std::vector<float> pixels;
    rgba8_to_float_rgb(static_cast<const uint8_t*>(raw), w, h, pixels);

    const std::string delta = jstring_to_utf8(env, delta_json);
    const spk_image image{pixels.data(), w, h, 3};
    char* reply = nullptr;
    spk_session* session =
        spk_open(g_engine, &image, delta.empty() ? nullptr : delta.c_str(), &reply);
    if (!session) {
        g_last_error = std::string("spk_open failed: ") + spk_last_error(g_engine);
        const std::string out = err_reply(g_last_error);
        if (reply) spk_string_free(reply);
        return env->NewStringUTF(out.c_str());
    }
    const jint id = g_next_session_id++;
    SessionSlot slot;
    slot.session = session;
    g_sessions.emplace(id, std::move(slot));
    std::string out = "{\"ok\":true,\"session\":" + std::to_string(id) + ",\"open\":";
    out += (reply && *reply) ? reply : "null";
    out += "}";
    if (reply) spk_string_free(reply);
    return env->NewStringUTF(out.c_str());
}

static jstring JNICALL jni_set_params(JNIEnv* env, jclass, jint session_id, jstring delta_json) {
    std::lock_guard<std::mutex> lock(g_mutex);
    spk_session* session = find_session(session_id);
    if (!session) return env->NewStringUTF(err_reply("unknown session").c_str());
    const std::string delta = jstring_to_utf8(env, delta_json);
    char* reply = nullptr;
    const spk_status st = spk_set_params(session, delta.c_str(), &reply);
    std::string out;
    if (st != SPK_OK) {
        g_last_error = std::string("spk_set_params failed: ") + spk_last_error(g_engine);
        out = err_reply(g_last_error);
    } else {
        out = "{\"ok\":true,\"reply\":";
        out += (reply && *reply) ? reply : "null";
        out += "}";
    }
    if (reply) spk_string_free(reply);
    return env->NewStringUTF(out.c_str());
}

static jbyteArray JNICALL jni_render(JNIEnv* env, jclass, jint session_id, jstring tier_json) {
    spk_session* session = nullptr;
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        session = find_session(session_id);
    }
    if (!session) {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_last_error = "unknown session";
        return nullptr;
    }
    const std::string tier = jstring_to_utf8(env, tier_json);
    spk_result result{};
    // Deliberately no g_mutex across the render: nativeCancel must be able to
    // reach spk_cancel while this call is in flight.
    const spk_status st = spk_render(session, tier.c_str(), &result);
    if (st != SPK_OK || !result.rgba16) {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_last_error = std::string("spk_render(") + tier + ") failed (" + std::to_string(int(st)) +
                       "): " + spk_last_error(g_engine);
        if (result.rgba16 || result.texture) spk_result_free(&result);
        return nullptr;
    }
    const uint32_t w = result.width, h = result.height;
    std::vector<uint8_t> rgba8(size_t(w) * h * 4);
    for (uint32_t y = 0; y < h; ++y) {
        const uint16_t* row = result.rgba16 + size_t(y) * result.row_stride_px * 4;
        uint8_t* dst = rgba8.data() + size_t(y) * w * 4;
        for (uint32_t x = 0; x < w * 4; ++x) dst[x] = uint8_t((row[x] + 128u) / 257u);
    }
    char meta_buf[320];
    std::snprintf(meta_buf, sizeof meta_buf,
                  "{\"ok\":true,\"width\":%u,\"height\":%u,\"elapsed_ms\":%.1f,\"reprint\":%d,"
                  "\"progress_id\":\"%s\",\"row_stride_px\":%u}",
                  w, h, result.elapsed_ms, int(result.reprint), result.progress_id,
                  result.row_stride_px);
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        auto it = g_sessions.find(session_id);
        if (it != g_sessions.end()) it->second.last_meta = meta_buf;
    }
    spk_result_free(&result);

    jbyteArray out = env->NewByteArray(jsize(rgba8.size()));
    if (out) {
        env->SetByteArrayRegion(out, 0, jsize(rgba8.size()),
                                reinterpret_cast<const jbyte*>(rgba8.data()));
    }
    return out;
}

static jstring JNICALL jni_last_result(JNIEnv* env, jclass, jint session_id) {
    std::lock_guard<std::mutex> lock(g_mutex);
    auto it = g_sessions.find(session_id);
    if (it == g_sessions.end() || it->second.last_meta.empty())
        return env->NewStringUTF(err_reply("no result yet").c_str());
    return env->NewStringUTF(it->second.last_meta.c_str());
}

// Safe to call from another thread while nativeRender is in flight.
static void JNICALL jni_cancel(JNIEnv*, jclass, jint session_id) {
    spk_session* session = nullptr;
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        session = find_session(session_id);
    }
    if (session) spk_cancel(session, nullptr);
}

static jstring JNICALL jni_progress(JNIEnv* env, jclass, jint session_id) {
    std::lock_guard<std::mutex> lock(g_mutex);
    spk_session* session = find_session(session_id);
    if (!session) return env->NewStringUTF(err_reply("unknown session").c_str());
    char* reply = nullptr;
    const spk_status st = spk_progress(session, nullptr, &reply);
    std::string out;
    if (st != SPK_OK) {
        out = err_reply(spk_last_error(g_engine));
    } else {
        out = reply && *reply ? reply : "{}";
    }
    if (reply) spk_string_free(reply);
    return env->NewStringUTF(out.c_str());
}

static void JNICALL jni_close(JNIEnv*, jclass, jint session_id) {
    std::lock_guard<std::mutex> lock(g_mutex);
    auto it = g_sessions.find(session_id);
    if (it == g_sessions.end()) return;
    spk_cancel(it->second.session, nullptr);
    spk_session_release(it->second.session);
    g_sessions.erase(it);
}

static jstring JNICALL jni_memory_report(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_engine) return env->NewStringUTF("");
    return env->NewStringUTF(spk_memory_report(g_engine));
}

static jstring JNICALL jni_build_info(JNIEnv* env, jclass) {
    return env->NewStringUTF(spk_build_info());
}

static jstring JNICALL jni_last_error(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return env->NewStringUTF(g_last_error.c_str());
}

}  // extern "C"

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    static const JNINativeMethod kMethods[] = {
        {"nativeCreate",       "(Ljava/lang/String;)Ljava/lang/String;",             (void*)jni_create},
        {"nativeDestroy",      "()V",                                                (void*)jni_destroy},
        {"nativeSchema",       "()Ljava/lang/String;",                               (void*)jni_schema},
        {"nativeOpen",         "(Ljava/nio/ByteBuffer;IILjava/lang/String;)Ljava/lang/String;", (void*)jni_open},
        {"nativeSetParams",    "(ILjava/lang/String;)Ljava/lang/String;",            (void*)jni_set_params},
        {"nativeRender",       "(ILjava/lang/String;)[B",                            (void*)jni_render},
        {"nativeLastResult",   "(I)Ljava/lang/String;",                              (void*)jni_last_result},
        {"nativeCancel",       "(I)V",                                               (void*)jni_cancel},
        {"nativeProgress",     "(I)Ljava/lang/String;",                              (void*)jni_progress},
        {"nativeClose",        "(I)V",                                               (void*)jni_close},
        {"nativeMemoryReport", "()Ljava/lang/String;",                               (void*)jni_memory_report},
        {"nativeBuildInfo",    "()Ljava/lang/String;",                               (void*)jni_build_info},
        {"nativeLastError",    "()Ljava/lang/String;",                               (void*)jni_last_error},
    };
    const jclass cls = env->FindClass("app/yinxiang/darkroom/NativeEngine");
    if (!cls) return JNI_ERR;
    if (env->RegisterNatives(cls, kMethods, jint(sizeof kMethods / sizeof kMethods[0])) != JNI_OK)
        return JNI_ERR;
    return JNI_VERSION_1_6;
}

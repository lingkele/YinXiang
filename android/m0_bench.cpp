// M0 device benchmark for the Vulkan backend.
//
//   m0_bench perf <w> <h> <resources_dir> [strip]
//       Synthetic photo-like scene at w*h: open a session (sRGB in/out), render
//       live (cold + warm), preview, full, then probe live-tier parameter
//       changes (preview_long_edge, non-LIVE rebuild, LIVE reprint). Emits one
//       JSON line per step with engine_ms / wall_ms / VmHWM / VmRSS.
//       With "strip" the full tier is rendered with striped execution enabled.
//
//   m0_bench geom <resources_dir>
//       Probe geometry_crop_* / quarter_turns / flips / rotation output sizes on
//       a small 400x300 frame to pin down their semantics.
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#include "spektrafilm/spk_engine.h"

namespace {

double wall_ms() {
    using clock = std::chrono::steady_clock;
    static const clock::time_point t0 = clock::now();
    return std::chrono::duration<double, std::milli>(clock::now() - t0).count();
}

double read_status_kb(const char* key) {
    FILE* f = std::fopen("/proc/self/status", "r");
    if (!f) return -1.0;
    char line[256];
    double v = -1.0;
    const size_t klen = std::strlen(key);
    while (std::fgets(line, sizeof line, f)) {
        if (std::strncmp(line, key, klen) == 0) {
            v = std::atof(line + klen);
            break;
        }
    }
    std::fclose(f);
    return v;
}

double read_meminfo_kb(const char* key) {
    FILE* f = std::fopen("/proc/meminfo", "r");
    if (!f) return -1.0;
    char line[256];
    double v = -1.0;
    const size_t klen = std::strlen(key);
    while (std::fgets(line, sizeof line, f)) {
        if (std::strncmp(line, key, klen) == 0) {
            v = std::atof(line + klen);
            break;
        }
    }
    std::fclose(f);
    return v;
}

std::string escape(const std::string& s) {
    std::string out;
    out.reserve(s.size());
    for (char c : s) {
        if (c == '"' || c == '\\' || c == '\n' || c == '\r') out += ' ';
        else out += c;
    }
    return out;
}

void emit(const char* step, double wall, const spk_result* r, const char* err) {
    std::printf("{\"step\":\"%s\",\"wall_ms\":%.1f", step, wall);
    if (r) {
        std::printf(",\"engine_ms\":%.1f,\"w\":%u,\"h\":%u,\"reprint\":%d", r->elapsed_ms,
                    r->width, r->height, int(r->reprint));
    }
    if (err && *err) std::printf(",\"err\":\"%s\"", escape(err).c_str());
    std::printf(",\"vmhwm_mb\":%.1f,\"vmrss_mb\":%.1f}\n", read_status_kb("VmHWM:") / 1024.0,
                read_status_kb("VmRSS:") / 1024.0);
    std::fflush(stdout);
}

// Photo-like sRGB-encoded values in [0,1] with texture so every kernel works.
std::vector<float> make_photo(uint32_t w, uint32_t h) {
    std::vector<float> px(size_t(w) * h * 3);
    auto cl = [](float v) { return v < 0.f ? 0.f : (v > 1.f ? 1.f : v); };
    for (uint32_t y = 0; y < h; ++y) {
        const float fy = (y + 0.5f) / float(h);
        for (uint32_t x = 0; x < w; ++x) {
            const float fx = (x + 0.5f) / float(w);
            float r = 0.25f + 0.50f * fx;
            float g = 0.30f + 0.45f * fy;
            float b = 0.65f - 0.35f * fy;
            r += 0.08f * std::sin(fx * 40.0f) * std::cos(fy * 25.0f);
            g += 0.06f * std::sin((fx + fy) * 55.0f);
            b += 0.07f * std::cos(fx * 33.0f - fy * 21.0f);
            if (fy > 0.75f && fy < 0.92f && fx > 0.10f && fx < 0.90f) {
                const int k = int((fx - 0.10f) / 0.20f) % 4;
                r = k == 0 ? 0.70f : k == 1 ? 0.20f : k == 2 ? 0.25f : 0.55f;
                g = k == 0 ? 0.35f : k == 1 ? 0.50f : k == 2 ? 0.30f : 0.55f;
                b = k == 0 ? 0.20f : k == 1 ? 0.25f : k == 2 ? 0.65f : 0.55f;
            }
            const size_t at = (size_t(y) * w + x) * 3;
            px[at + 0] = cl(r);
            px[at + 1] = cl(g);
            px[at + 2] = cl(b);
        }
    }
    return px;
}

const char* kBaseDelta =
    "{\"film_stock\":\"kodak_portra_400\",\"print_stock\":\"kodak_portra_endura\","
    "\"input_color_space\":\"sRGB\",\"input_cctf_decoding\":true,"
    "\"output_color_space\":\"sRGB\",\"output_cctf_encoding\":true,"
    "\"auto_exposure\":true,\"preview_long_edge\":1600}";

int run_perf(int argc, char** argv) {
    if (argc < 5) {
        std::fprintf(stderr, "usage: m0_bench perf <w> <h> <resources_dir> [strip]\n");
        return 2;
    }
    const uint32_t w = uint32_t(std::atoi(argv[2]));
    const uint32_t h = uint32_t(std::atoi(argv[3]));
    const char* res = argv[4];
    const bool strip = argc > 5 && std::strcmp(argv[5], "strip") == 0;

    std::printf("{\"info\":\"perf\",\"w\":%u,\"h\":%u,\"mp\":%.1f,\"striped\":%s,"
                "\"mem_total_mb\":%.0f,\"mem_avail_mb\":%.0f}\n",
                w, h, double(w) * h / 1e6, strip ? "true" : "false",
                read_meminfo_kb("MemTotal:") / 1024.0, read_meminfo_kb("MemAvailable:") / 1024.0);
    std::fflush(stdout);

    double t = wall_ms();
    spk_engine* e = spk_engine_create(res, nullptr);
    if (!e) {
        std::printf("{\"step\":\"create\",\"err\":\"%s\"}\n", escape(spk_last_error(nullptr)).c_str());
        return 1;
    }
    emit("create", wall_ms() - t, nullptr, nullptr);

    t = wall_ms();
    std::vector<float> px = make_photo(w, h);
    emit("make_photo", wall_ms() - t, nullptr, nullptr);

    const spk_image img{px.data(), w, h, 3};
    char* reply = nullptr;
    t = wall_ms();
    spk_session* s = spk_open(e, &img, kBaseDelta, &reply);
    const double open_wall = wall_ms() - t;
    std::vector<float>().swap(px);
    if (!s) {
        emit("open", open_wall, nullptr, spk_last_error(e));
        if (reply) spk_string_free(reply);
        spk_engine_destroy(e);
        return 1;
    }
    if (reply) {
        std::printf("{\"step\":\"open_reply\",\"bytes\":%zu,\"head\":\"%s\"}\n", std::strlen(reply),
                    escape(std::string(reply).substr(0, 240)).c_str());
        std::fflush(stdout);
        spk_string_free(reply);
    }
    emit("open", open_wall, nullptr, nullptr);

    auto render = [&](const char* step, const char* tier) {
        spk_result r{};
        const double t0 = wall_ms();
        const spk_status st = spk_render(s, tier, &r);
        const double wall = wall_ms() - t0;
        if (st == SPK_OK && r.rgba16) {
            emit(step, wall, &r, nullptr);
            spk_result_free(&r);
        } else {
            emit(step, wall, nullptr, (std::string("status=") + std::to_string(int(st)) + " " +
                                       spk_last_error(e)).c_str());
        }
    };
    auto setp = [&](const char* step, const char* delta) {
        char* r = nullptr;
        const double t0 = wall_ms();
        const spk_status st = spk_set_params(s, delta, &r);
        const double wall = wall_ms() - t0;
        if (st == SPK_OK) {
            std::printf("{\"step\":\"%s\",\"wall_ms\":%.1f,\"ok\":true}\n", step, wall);
        } else {
            emit(step, wall, nullptr, (std::string("status=") + std::to_string(int(st)) + " " +
                                       spk_last_error(e)).c_str());
        }
        if (r) spk_string_free(r);
        std::fflush(stdout);
    };

    render("live_cold", "live");
    render("live_warm", "live");
    render("preview", "preview");
    if (strip) {
        setp("set_striped", "{\"striped\":true,\"strip_rows\":128}");
        render("full_striped", "full");
        setp("unset_striped", "{\"striped\":false}");
    } else {
        render("full", "full");
    }
    setp("set_pe_960", "{\"preview_long_edge\":960}");
    render("live_960", "live");
    setp("set_pe_1600", "{\"preview_long_edge\":1600}");
    render("live_1600_again", "live");
    setp("set_grain", "{\"grain_active\":true,\"grain_amount\":0.5}");
    render("live_grain_rebuild", "live");
    setp("set_print_exposure", "{\"print_exposure\":0.2}");
    render("live_print_exposure", "live");

    const char* mem = spk_memory_report(e);
    std::printf("{\"step\":\"memory_report\",\"bytes\":%zu,\"head\":\"%s\"}\n", std::strlen(mem),
                escape(std::string(mem).substr(0, 400)).c_str());
    std::printf("{\"step\":\"vmhwm_final_mb\":%.1f}\n", read_status_kb("VmHWM:") / 1024.0);
    std::fflush(stdout);

    char* reply2 = nullptr;
    spk_progress(s, nullptr, &reply2);
    if (reply2) {
        std::printf("{\"step\":\"progress_final\",\"head\":\"%s\"}\n",
                    escape(std::string(reply2).substr(0, 200)).c_str());
        spk_string_free(reply2);
    }
    spk_session_release(s);
    spk_engine_destroy(e);
    std::printf("{\"step\":\"done\"}\n");
    return 0;
}

int run_geom(int argc, char** argv) {
    if (argc < 3) {
        std::fprintf(stderr, "usage: m0_bench geom <resources_dir>\n");
        return 2;
    }
    spk_engine* e = spk_engine_create(argv[2], nullptr);
    if (!e) {
        std::printf("{\"error\":\"create failed: %s\"}\n", escape(spk_last_error(nullptr)).c_str());
        return 1;
    }
    const uint32_t W = 400, H = 300;
    std::vector<float> px = make_photo(W, H);
    const spk_image img{px.data(), W, H, 3};
    const char* base =
        "{\"film_stock\":\"kodak_portra_400\",\"print_stock\":\"kodak_portra_endura\","
        "\"input_color_space\":\"sRGB\",\"input_cctf_decoding\":true,"
        "\"output_color_space\":\"sRGB\",\"output_cctf_encoding\":true,"
        "\"auto_exposure\":false}";
    char* reply = nullptr;
    spk_session* s = spk_open(e, &img, base, &reply);
    if (reply) spk_string_free(reply);
    if (!s) {
        std::printf("{\"error\":\"open failed: %s\"}\n", escape(spk_last_error(e)).c_str());
        return 1;
    }
    auto probe = [&](const char* name, const char* delta) {
        if (delta) {
            char* r = nullptr;
            const spk_status st = spk_set_params(s, delta, &r);
            if (r) spk_string_free(r);
            if (st != SPK_OK) {
                std::printf("{\"probe\":\"%s\",\"set_ok\":false,\"err\":\"%s\"}\n", name,
                            escape(spk_last_error(e)).c_str());
                std::fflush(stdout);
                return;
            }
        }
        spk_result res{};
        spk_status st = spk_render(s, "live", &res);
        if (st == SPK_OK && res.rgba16) {
            std::printf("{\"probe\":\"%s\",\"ok\":true,\"w\":%u,\"h\":%u}\n", name, res.width,
                        res.height);
            spk_result_free(&res);
        } else {
            std::printf("{\"probe\":\"%s\",\"ok\":false,\"status\":%d,\"err\":\"%s\"}\n", name,
                        int(st), escape(spk_last_error(e)).c_str());
        }
        std::fflush(stdout);
    };
    probe("identity", nullptr);
    probe("crop_x025_y010_w050_h050",
          "{\"geometry_crop_x\":0.25,\"geometry_crop_y\":0.10,\"geometry_crop_w\":0.50,"
          "\"geometry_crop_h\":0.50}");
    probe("crop_plus_qt1", "{\"geometry_quarter_turns\":1}");
    probe("crop_plus_qt3", "{\"geometry_quarter_turns\":3}");
    probe("reset_crop_qt0",
          "{\"geometry_quarter_turns\":0,\"geometry_crop_x\":0.0,\"geometry_crop_y\":0.0,"
          "\"geometry_crop_w\":1.0,\"geometry_crop_h\":1.0}");
    probe("flip_h", "{\"geometry_flip_h\":true}");
    probe("flip_v_off_h_off", "{\"geometry_flip_h\":false,\"geometry_flip_v\":true}");
    probe("flip_v_off", "{\"geometry_flip_v\":false}");
    probe("rotation_10deg", "{\"geometry_rotation_deg\":10.0}");
    probe("reset_rotation", "{\"geometry_rotation_deg\":0.0}");
    spk_session_release(s);
    spk_engine_destroy(e);
    return 0;
}

}  // namespace

int main(int argc, char** argv) {
    if (argc < 2) {
        std::fprintf(stderr, "usage: m0_bench perf <w> <h> <res> [strip] | geom <res>\n");
        return 2;
    }
    if (std::strcmp(argv[1], "perf") == 0) return run_perf(argc, argv);
    if (std::strcmp(argv[1], "geom") == 0) return run_geom(argc, argv);
    std::fprintf(stderr, "unknown mode '%s'\n", argv[1]);
    return 2;
}

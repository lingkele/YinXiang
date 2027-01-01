// P0 smoke: drive the SpektraLab engine through its C ABI on Android, no UI,
// no RAW decode. A synthetic scene-linear RGB frame goes in, an RGBA16 render
// comes back and is written as 8-bit PNG (stb_image_write).
//
// usage: spk_p0 <resources-dir> <out.png> [width height] [delta-json] [tier]
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#define STB_IMAGE_WRITE_IMPLEMENTATION
#include "stb_image_write.h"
#include "spektrafilm/spk_engine.h"

namespace {

void print_json(const char* label, char* json) {
    if (!json) {
        std::printf("%s: (null)\n", label);
        return;
    }
    const size_t n = std::strlen(json);
    std::printf("%s (%zu bytes): %.*s\n", label, n,
                int(std::min<size_t>(n, 2400)), json);
    spk_string_free(json);
}

// A synthetic scene-linear RGB frame: sky-to-sea gradient, a clipped sun disk
// (well above 1.0) and a six-patch colour chart at the bottom.
std::vector<float> make_scene(uint32_t w, uint32_t h) {
    std::vector<float> px(size_t(w) * h * 3);
    const float sun_x = 0.68f, sun_y = 0.30f, sun_r = 0.055f;
    const float patch[6][3] = {
        {0.60f, 0.10f, 0.08f}, {0.12f, 0.42f, 0.10f}, {0.08f, 0.14f, 0.55f},
        {0.72f, 0.62f, 0.10f}, {0.06f, 0.50f, 0.55f}, {0.42f, 0.42f, 0.42f},
    };
    for (uint32_t y = 0; y < h; ++y) {
        for (uint32_t x = 0; x < w; ++x) {
            const float fx = (x + 0.5f) / float(w);
            const float fy = (y + 0.5f) / float(h);
            float r, g, b;
            if (fy < 0.72f) {  // sky
                const float t = fy / 0.72f;
                r = 0.20f + 0.75f * t * t;
                g = 0.32f + 0.42f * t * t;
                b = 0.72f - 0.30f * t;
            } else {  // sea
                const float t = (fy - 0.72f) / 0.28f;
                r = 0.10f * (1.0f - t) + 0.015f;
                g = 0.16f * (1.0f - t) + 0.02f;
                b = 0.26f * (1.0f - t) + 0.03f;
            }
            const float dx = fx - sun_x, dy = (fy - sun_y) * 0.8f;
            const float d2 = dx * dx + dy * dy;
            if (d2 < sun_r * sun_r) {  // clipped highlight: 6x scene white
                const float edge = std::sqrt(d2) / sun_r;
                const float k = edge > 0.82f ? (1.0f - edge) / 0.18f : 1.0f;
                r += 6.0f * k; g += 5.2f * k; b += 3.6f * k;
            }
            // colour patches: bottom-left corner, one row
            if (fy > 0.80f && fy < 0.92f && fx > 0.04f) {
                const int idx = int((fx - 0.04f) / 0.152f);
                if (idx >= 0 && idx < 6) {
                    const float lit = 0.75f + 0.25f * (1.0f - (fy - 0.80f) / 0.12f);
                    r = patch[idx][0] * lit;
                    g = patch[idx][1] * lit;
                    b = patch[idx][2] * lit;
                }
            }
            const size_t at = (size_t(y) * w + x) * 3;
            px[at + 0] = r; px[at + 1] = g; px[at + 2] = b;
        }
    }
    return px;
}

}  // namespace

int main(int argc, char** argv) {
    if (argc < 3) {
        std::fprintf(stderr,
                     "usage: spk_p0 <resources-dir> <out.png> [w h] [delta-json] [tier]\n");
        return 2;
    }
    const char* resources = argv[1];
    const char* out_png = argv[2];
    const uint32_t w = argc > 4 ? uint32_t(std::atoi(argv[3])) : 320u;
    const uint32_t h = argc > 4 ? uint32_t(std::atoi(argv[4])) : 200u;
    const char* delta = argc > 5 ? argv[5] : nullptr;
    const char* tier = argc > 6 ? argv[6] : "full";

    std::printf("build: %s\n", spk_build_info());
    spk_engine* engine = spk_engine_create(resources, nullptr);
    if (!engine) {
        std::fprintf(stderr, "engine create failed: %s\n", spk_last_error(nullptr));
        return 1;
    }
    std::printf("engine created, resources=%s\n", resources);
    std::printf("capabilities: %s\n", spk_capabilities(engine));

    const std::vector<float> pixels = make_scene(w, h);
    const spk_image image{pixels.data(), w, h, 3};
    char* reply = nullptr;
    spk_session* session = spk_open(engine, &image, delta, &reply);
    if (!session) {
        std::fprintf(stderr, "spk_open failed: %s\n", spk_last_error(engine));
        if (reply) spk_string_free(reply);
        spk_engine_destroy(engine);
        return 1;
    }
    print_json("open", reply);

    for (const char* t : {tier, "live"}) {
        spk_result result{};
        const spk_status st = spk_render(session, t, &result);
        if (st != SPK_OK || !result.rgba16) {
            std::fprintf(stderr, "spk_render(%s) failed: %d %s\n", t, int(st),
                         spk_last_error(engine));
            spk_engine_destroy(engine);
            return 1;
        }
        std::printf("render tier=%s status=%d size=%ux%u stride=%u elapsed_ms=%.1f reprint=%d\n",
                    t, int(st), result.width, result.height, result.row_stride_px,
                    result.elapsed_ms, int(result.reprint));
        std::vector<uint8_t> rgba8(size_t(result.width) * result.height * 4);
        for (uint32_t y = 0; y < result.height; ++y) {
            const uint16_t* row = result.rgba16 + size_t(y) * result.row_stride_px * 4;
            uint8_t* dst = rgba8.data() + size_t(y) * result.width * 4;
            for (uint32_t x = 0; x < result.width * 4; ++x)
                dst[x] = uint8_t((row[x] + 128u) / 257u);
        }
        std::string path = std::string(out_png) + (std::strcmp(t, "live") == 0 ? ".live.png" : ".png");
        if (!stbi_write_png(path.c_str(), int(result.width), int(result.height), 4,
                            rgba8.data(), int(result.width * 4))) {
            std::fprintf(stderr, "write %s failed\n", path.c_str());
        } else {
            std::printf("wrote %s\n", path.c_str());
        }
        std::printf("memory: %s\n", spk_memory_report(engine));
        spk_result_free(&result);
    }
    spk_session_release(session);
    spk_engine_destroy(engine);
    return 0;
}

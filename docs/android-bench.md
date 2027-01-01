# M0 真机基准报告（Xiaomi 17 Pro Max / Adreno 840）

> 测试日期：2027-01-01。程序：`android/m0_bench.cpp`（NDK r29 Release，与 App 共用 `libspektralab_engine` + Vulkan 后端）。
> 运行方式：adb push 到 `/data/local/tmp/spk/`，`./m0_bench perf <w> <h> ./resources [strip]` 与 `./m0_bench geom ./resources`。

## 1. 设备与环境

| 项 | 值 |
|---|---|
| 设备 | Xiaomi 17 Pro Max（2509FPN0BC，SM8850 / Adreno (TM) 840） |
| 系统 | Android 17（SDK 37），MemTotal 15084 MB |
| 后端 | Vulkan，capabilities `gpu: Adreno (TM) 840`、`unsupported_features: [contrast_mask]` |
| 参数 | 胶片 kodak_portra_400 / 相纸 kodak_portra_endura；`input_color_space=sRGB, input_cctf_decoding=true, output_color_space=sRGB, output_cctf_encoding=true, auto_exposure=true, preview_long_edge=1600` |
| 输入 | 合成「照片感」sRGB 场景（梯度 + 纹理 + 色块），float32 紧排 RGB，路径与 JNI 接收真实照片一致 |
| 计时口径 | `engine_ms` 为引擎 `elapsed_ms`，`wall_ms` 为调用侧墙钟（两者基本一致）；内存取 `/proc/self/status` 的 VmHWM / VmRSS |

## 2. 性能数据（单位 ms；括号内为复测范围）

| 步骤 | 12MP 4032×3024 | 16MP 4608×3456 | 20MP 5472×3648 | 24MP 6000×4000 | 50MP 8160×6120 |
|---|---|---|---|---|---|
| open（含 float 上传） | 262–278 | 262 | 278 | 278–279 | 343 |
| live 冷（1600 长边） | 484–509 | 532 | 484 | 541–561 | 778 |
| live 热（同参数重渲染） | 97–111 | 114 | 99–102 | 97–105 | 104 |
| live @960 长边 | 104 | — | — | 203* | — |
| preview（3400 长边） | 2251–4213 | 2136 | 1701–1731 | 1620–1937 | 2825 |
| full（原图） | 5547–7768 | 7284 | 1599–1613 | **失败×1 / 14167×1** | **失败（striped 也失败）** |
| full striped（分条 128 行） | — | — | — | 16592 | 失败（4.6 s 时 device lost） |
| 峰值 VmHWM | 262 MB | 302 MB | 348 MB | 395 MB | 691 MB |
| persistent（memory_report） | ~297 MB | 342 MB | — | 494 MB（striped 后 422 MB） | 831 MB |

\* 24MP 在 striped full 之后立即渲染 live @960 为 203 ms、live@1600 223 ms——striped 渲染会驱逐 live 档缓存，之后一次 live 偏慢，随后恢复 ~100 ms。

**full 档失败详情（24MP 首次）**：`spk_render("full")` 在 8.6 s 返回 `status=-5 (SPK_ERR_GPU)`，引擎报 `VkResult -4 (VK_ERROR_DEVICE_LOST)`，进度停在 `preprocess.input_cast` 4.5%。引擎会**锁存 device lost**：此后同一 engine 的设置/渲染全部被拒绝（SPK_ERR_GPU），必须 `spk_engine_destroy` 重建引擎或重启进程。24MP 第二次复测 full 成功（14.2 s），说明该故障是**概率性**的，与 GPU 工作集/看门狗有关，而非固定阈值。

**耗时波动说明**：12MP preview/full 首次测 4213/7768 ms，复测 2251/5547 ms；20MP full 两次都只 1.6 s（反而快于 12MP）——与 GPU 频率/热控状态或跨档缓存命中有关，数据按实测区间记录，不强行解释。交互档 live 热渲染非常稳定（97–114 ms）。

**参数交互（12MP，live 档）**：
- 改非 LIVE 参数（`grain_active=true, grain_amount=0.5`，触发管线重建）后渲染：111–117 ms；
- 改 LIVE 参数（`print_exposure=0.2`）后渲染：114 ms；
- `set_params` 本身：0.1–5.8 ms。
→ **在 live 档上，重建与非重建参数的渲染耗时几乎无差别（都≈100 ms 级）**，M2 的滑杆不需要按 LIVE/非 LIVE 做差别对待，统一用节流 + latest-wins 即可（960 档也约 100 ms，收益有限）。

## 3. geometry 语义探测（400×300 源图，live 档）

| 探测 | 输出尺寸 | 结论 |
|---|---|---|
| identity | 400×300 | — |
| crop (x=0.25, y=0.10, w=0.50, h=0.50) | 200×150 | `crop_x/y/w/h` 为**源图归一化坐标 [0,1]**；输出 = `round(crop_w·W) × round(crop_h·H)` |
| 同上 + `quarter_turns=1` | 150×200 | 奇数旋转交换输出宽高 |
| 同上 + `quarter_turns=3` | 150×200 | 同上（1/3 都交换） |
| 重置 crop + qt=0 | 400×300 | — |
| `flip_h=true` | 400×300 | 翻转不改变尺寸 |
| `flip_v=true` | 400×300 | 同上 |
| `rotation_deg=10` | 400×300 | 小角度旋转在裁剪框内重采样，不改变尺寸 |
| 重置 rotation | 400×300 | — |

实现参考（`pipeline.cpp`）：裁剪中心映射 `((crop_x + crop_w/2)·W − 0.5, (crop_y + crop_h/2)·H − 0.5)`，即裁剪框定义在**未旋转的源图坐标系**上，先裁剪再按 `quarter_turns` 换轴；`rotation_deg ∈ [-45°, 45°]`。

## 4. 结论：分辨率/档位规则（M1/M3 直接采用）

1. **交互预览 = live 档**：`preview_long_edge=1280` 用于松手/静态预览，拖动中可降 960–1280；实测 12–50MP 源图热渲染均 97–114 ms，冷启动（open 后首帧）0.5–0.8 s。**不随源图大小增长**，可以放心用于真实大图。
2. **默认导出 = preview 档（长边 3400）**：12–50MP 源图 1.6–4.2 s，全部成功，最稳。JPEG sRGB q92 输出长边 3400 px 对手机端足够。
3. **高清导出（full 原图档）**：
   - **源图 ≤ 16MP（约 4608×3456 以内）：允许普通 full**，实测 5.5–7.8 s 全部成功；
   - **16–24MP：默认不给 full**（24MP 普通 full 概率性 device lost；striped full 16.6 s 可过但慢且会驱逐 live 缓存）；如要做「超清导出」入口，用 striped 且明确提示约 15–20 s 且可能失败；
   - **> 24MP（含 50MP）：禁止 full**（striped 也在 4.6 s device lost），只走 preview 3400；`open` 与 live/preview 均正常（50MP open 343 ms、preview 2.8 s）。
   - 规则落成阈值常量（按像素数）：`FULL_TIER_MAX_PIXELS = 16_000_000`（最稳）；`STRIPED_FULL_MAX_PIXELS = 24_500_000`（实验入口）；超过一律降级 preview 并提示「已按 3400 px 导出」。
4. **源图尺寸上限**：单张 ≤ 8192 长边可直传 `nativeOpen`（50MP 8160×6120 实测 OK）。更大（100MP/200MP 原图）在解码阶段先降采样到长边 ≤ 4096–8192 再 open；`spk_image` 无法超 16384 的 JNI 保护已在 v2 保留。
5. **device lost 必须可恢复**：引擎锁存后所有调用失败。App 侧策略（M1 实现）：
   - 打开新图/导出前若上次状态为 GPU lost → `nativeCreate` 重建引擎（JNI `nativeCreate` 已内置销毁旧引擎与会话）；
   - 捕获 `SPK_ERR_GPU`：关闭并重建引擎、重开会话、提示「GPU 内存不足，已降级重试」，并自动改用 preview 档导出；
   - 引擎重建期间禁止并发渲染（沿用单渲染线程）。
6. **内存**：峰值 VmHWM 随源图线性增长（12MP 262 MB → 50MP 691 MB），主要来自 `spk_open` 的 float32 源图拷贝与引擎 persistent 持有（50MP 831 MB）。策略：同一时刻仅一个会话；换图先 `nativeClose`；导出结果转 Bitmap 后尽快回收 byte[]；50MP 源图不在 App 层再存第二份全尺寸 ARGB 位图（A/B 对比用采样后的显示位图即可）。
7. **色彩**：显式 sRGB 输入/输出参数下的渲染结果观感正常（视觉核对）；与桌面参考帧的数值比对留到 M5 抽检。

## 5. 对 App 的验证（JNI v2 接入后）

- 安装启动：`am start -W` TotalTime 406 ms（冷）。
- 状态行：`GPU: Adreno (TM) 840 · 未支持: contrast_mask · schema 100 项`（capabilities 的 GPU 在 `capabilities.backend.gpu`，不是顶层字段——解析时注意）。
- 首帧（480×300 合成场景，live 档）：引擎 144–255 ms（首次含管线准备），总 164–284 ms。
- 点击 Ektar 100（同会话 `nativeSetParams` + `nativeRender("live")`）：引擎 34 ms，总 84 ms（会话缓存生效，比 P0 每次重开快 3–5 倍）。
- 无崩溃、无 FATAL/UnsatisfiedLink 日志（RegisterNatives 生效，符号不再绑定包名）。

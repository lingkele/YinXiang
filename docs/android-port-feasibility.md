# SpektraLab 移植到 Android —— 可行性评估与路线

日期：2026-12-31
结论：**可行，而且起点比预想的高得多。** 不需要重写渲染引擎，真正的工作量在「Android 宿主层 + 前端 + 移动端内存/热约束」，不在算法。

---

## 1. 对象与现状（已核对源码）

- SpektraLab 是 macOS 胶片/相纸光谱模拟器（SwiftUI + C++/Metal），另有 iPadOS / iOS 版；**没有 Android 版**。
- 仓库 `github.com/JamesQiu2005/SpektraLab`，**GPL-3.0-or-later**（引擎与应用），胶片/相纸配置为 **CC BY-SA 4.0**（来自上游 spektrafilm），名称与图标不在授权范围内。
- 关键发现：**`Windows_Linux` 分支已经有完整的 C++/Vulkan 计算后端**，并且已经跑通 Windows 真机与 Linux lavapipe：
  - `engine/src/gpu/vulkan_gpu.cpp`（约 1360 行，同步 Vulkan compute，Vulkan 1.0 API，无扩展依赖）；
  - `engine/src/shaders/vulkan/*.comp`（约 44 个 GLSL 450 计算着色器，构建期由 `glslangValidator` 编译成 SPIR-V，**不在手机上编译**）；
  - Vulkan 加载器用 **volk 运行时 `dlopen`**：先 `libvulkan.so.1`，失败回退 `libvulkan.so`（`engine/third_party/volk/volk.c:114-116`）——Android 系统自带的就是 `libvulkan.so`，**后端几乎零改动**；
  - C ABI 稳定（`engine/include/spektrafilm/spk_engine.h`）：参数是 JSON，输出在 Vulkan 路径下是**自带 CPU 拷贝的 RGBA16 句柄**（不是 VkImage），Android 侧可直接转 Bitmap，无需处理跨进程/跨设备纹理；
  - 引擎完全 headless：不依赖窗口系统（Metal/SwiftUI/Core Image 都在 Mac 应用层，不在引擎里）。
- 前端已有两套非 Apple 实现可参考或复用：
  - `windows_UI/`：Qt 6.8 Quick + C++（4 个 QML 文件 + 控制器），**进程内直接调 host**；
  - `desktop/`：Tauri 2 + TypeScript 的完整桌面界面（图库/冲洗/编辑/导出），与 `spektralab-host` 通过 stdin/stdout 二进制协议通信（`desktop/HOST-PROTOCOL.md`）。
- RAW 解码：LibRaw 0.22.2（LGPL-2.1），由 host 进程做；白平衡、镜头校正（lensfun 数据库）、TIFF16/PNG/JPEG 写出也都在 host 里，与 Darwin 无关。

---

## 2. Vulkan 后端能力边界（Android 同样继承）

按 `engine/PORT_COVERAGE.md`：

| 能力 | 状态 |
|---|---|
| 核心渲染 `spk_open / spk_render / spk_reprint / spk_output_transform`、live/preview/full 三档、取消/进度、导出 LUT/DI 表、内存报告 | 已实现，Windows 真机 + lavapipe 有测试 |
| 白平衡、镜头校正、RAW（LibRaw）、TIFF/PNG/JPEG 导出 | 已实现（host 层） |
| 对比蒙版 `contrast_mask`（RFC-024） | **被拒绝**（`SPK_ERR_USER`）；capabilities 的 `unsupported_features` 只列这一项 |
| 场景置位映射 `scene_latitude` / Cineon DI / 片边 `overscan` / 日期背 `date_imprint` | 已接通 Vulkan 路径（`engine/src/pipeline/windows_unported.hpp` 只拒 contrast_mask）；移动端开销未评估，不在本期范围 |
| `spk_open_device`（GPU 零拷贝输入） | 仅 Metal，Android 用 `spk_open` 传 CPU 像素 |

即：**Android 版第一期只缺对比蒙版一项** —— 胶片/相纸/曝光/颗粒/光晕/眩光/裁剪/调色/导出都在；对比蒙版被 Vulkan 后端拒绝（要补就按 `engine/PORT_PLAN.md` 的套路移植内核），片边、日期背、场景置位、DI 引擎已支持但移动端资源开销未评估、不纳入一期。。

---

## 3. 真正要做的改动

### 3.1 GPU 后端（工作量：极小）

- `volk` 在 Android 上能直接 `dlopen("libvulkan.so")`，必要时在 `volk.c` 的 Android 分支直接写死该名字即可。
- 要求：Vulkan 1.0 设备 → **Android 7.0 (API 24) 起、2016 年后的设备基本都满足**；实际建议 minSdk 26。
- 着色器用宿主机的 `glslangValidator` 预编译成 `.spv`，随 `assets/` 打包，首次启动解到 `filesDir/engine/`（引擎资源约 15 MB：profiles 6.1 MB + minilab 表 6.3 MB + constants 等，`spk_engine_create(resources_dir)` 需要真实目录路径，不能读 assets 流）。

### 3.2 构建（工作量：小～中）

- NDK r27+（clang + libc++）、CMake+Ninja；`-DANDROID_ABI=arm64-v8a`，只做 64 位。
- `engine/src/{core,pipeline,gpu}` 加 `vulkan_gpu.cpp` 可原样交叉编译；CMake 已按 `NOT APPLE` 自动走 `SPK_VULKAN_BACKEND`。
- LibRaw 用 NDK 工具链单独编（或直接编进 `libspektralab_android.so`），注意 LGPL 动态链接与许可证随包。
- 需要处理的小事：`std::filesystem`（API 26+ 无问题）、`host/platform.cpp` 里的 POSIX 假设（路径、`set_binary_stdio`、locale）、没有 `fork/exec` 子进程模型。

### 3.3 宿主层：子进程模型改为进程内库（工作量：中）

- 桌面版是「Tauri/Qt 前端 ↔ `spektralab-host` 子进程（stdin/stdout 二进制帧）」。Android 不允许这种 sidecar 模型（不能随意 exec 自带可执行文件），必须把 `engine/host` 编成 `libspektralab_host.so`，通过 **JNI** 暴露同样的协议（同一套 JSON 方法名 + 二进制像素负载，只是传输从 pipe 换成内存/回调）。
- 这一层是薄适配：`host/main.cpp` 的请求分发循环可基本复用，只需替换 IO 与线程/取消。

### 3.4 前端：三条路，按投入排序

| 路线 | 做法 | 优点 | 代价 |
|---|---|---|---|
| **A. 原生 Kotlin + Compose（推荐长期）** | JNI 调 host 库；预览用 `Bitmap`/`ImageReader` 显示 RGBA16→RGBA8；选 RAW 走 SAF `content://` → `ParcelFileDescriptor` → LibRaw `open_fd/open_buffer`；导出走 MediaStore / `ACTION_CREATE_DOCUMENT` | 体验、内存、功耗、分发最可控；APK 小（引擎 + 资源约 30–50 MB） | 界面要重写（图库、冲洗/编辑面板、片边等），量最大 |
| **B. Qt 6.8 for Android 复用 `windows_UI/`** | 把 Qt Quick 工程加 Android 目标，QML + C++ 控制器原样复用 | 最快拿到可用 APK（QML 只 4 个文件，逻辑已写成 C++ 控制器） | Qt Android 打包链重（Qt 运行时 ~50–70 MB）、许可需合规（GPL 项目可用 GPL/LGPL 版 Qt）、触控交互要重调（桌面按鼠标/拖动设计） |
| **C. Tauri 2 for Android 复用 `desktop/`** | 复用整套 TS 界面，Rust/Tauri 侧把「spawn host」换成 JNI 进程内调用 | 界面完成度最高（图库/变体/导出/半格全有） | Tauri v2 Android 成熟度一般，WebView 显示大图与 16-bit 预览性能要实测；协议要改传输层；Rust + Android 工具链组合坑多 |

> 建议：**先用 B 或 C 做可行性原型（验证引擎在真实手机 GPU 上跑得动、跑得对），产品形态再落到 A。** 三者共用同一个 `libspektralab_host.so`，不冲突。

### 3.5 移动端特有的硬约束（真正的风险点）

1. **工作集内存**：引擎全程 float32 平面与中间缓冲，架构文档记录 102 MP 哈苏的峰值曾是 13.7 GB（优化后）。手机上不可能做 45 MP 全分辨率一次渲染；必须限制「可渲染长边」（例如 2048–3072 px 预览、导出上限按设备内存分档），并依赖已有的 `MemoryBudget / Planner` 与 `preview_long_edge`。45 MP 全尺寸在 12 GB 手机上大概率要分带/放弃。
2. **`maxStorageBufferRange`**：部分移动 GPU 报 128–256 MiB。引擎在 lavapipe（128 MiB）上已有探测与降级路径（`vulkan_gpu.cpp:426-473`），但仍要**按设备上限反推最大可渲染像素数**，超限时明确提示而不是失败。
3. **散热与 GPU watchdog**：手机 GPU 长时满载会降频，单次提交过久可能触发驱动重置。引擎已有 `spk_cancel / spk_progress`，UI 要按「一次一张、可取消」调度（桌面 `RenderQueue` 的串行策略可直接搬）。
4. **数值一致性**：引擎有 `spk_math_probe`（拒绝 fast-math / 重结合）与 double-float 对（不依赖 fp64 硬件，Mali/Adreno 可用）。仍需在若干真机上对比 Mac 参考帧，确认是否满足 1/2550 的校验门槛。
5. **色彩**：全程 ProPhoto RGB、输出经 `spk_output_transform` 到 sRGB/Display P3；Android 端 8/16-bit 显示与 HEIF/10-bit 导出需要额外适配（桌面 host 的 `image_writer` 可先用）。
6. **没有 Core Image**：白平衡、镜头校正（lensfun）、RAW 解码全部由 host 的 LibRaw + 自有实现承担 —— Windows/Linux 已走通，Android 同样可行，但镜头数据库要随包（体积）。
7. **交互**：桌面是「180 ms 静止后自动重渲」+ 鼠标快捷键，Android 要改成触控（滑杆抬手提交、双指缩放、长按对比），并处理切后台/锁屏时 GPU 上下文丢失（Vulkan device lost 的恢复路径后端已有）。

---

## 4. 许可证与合规

- 应用与引擎 GPL-3.0-or-later：可以移植、可以分发 APK，但**必须随包提供完整对应源码与许可证**（GPL 传染到整个链接进 APK 的宿主与前端）。
- 胶片/相纸配置 CC BY-SA 4.0：保留署名（spektrafilm / Andrea Volpato / Hanze Qiu）与相同方式共享。
- **名称 "SpektraLab" 与图标不在授权范围内**：公开分发要另起名字、重做图标，并保留 Kodak/Fujifilm/Ilford 商标的说明性声明（"与上述厂商无关"）。
- LibRaw LGPL-2.1：动态链接 + 提供替换方式说明。

---

## 5. 路线图与工作量（1 人估算）

| 阶段 | 内容 | 产出 | 估时 |
|---|---|---|---|
| **P0 冒烟** | NDK 编出引擎 + LibRaw 的 `.so`；命令行可跑的 Android 测试程序：读一张内置测试图 → `spk_open/render` → 写 PNG；打印设备 `maxStorageBufferRange`、耗时、峰值内存 | 证明「Android 上跑得动、跑得对」 | 2–4 天 |
| **P1 最小可用** | JNI host 库 + 资源 assets 化 + Compose 界面：选图 → 选胶片/相纸 → 预览（live tier）→ 导出 JPEG；内存分档与可渲染长边限制 | 可安装 APK | 2–3 周 |
| **P2 交互补齐** | 调色面板、裁剪、颗粒/光晕/眩光开关、撤销/编辑持久化、RGB16 预览与取景 | 日常可用 | 3–5 周 |
| **P3 追平桌面** | 图库/变体/半格拼接；片边、日期背、场景置位、对比蒙版、DI 这些 Vulkan 缺口按 `PORT_PLAN.md` 逐个补 | 功能对齐 | 1–3 个月 |
| **P4 发布** | 改名/图标、GPL 源码与许可随包、Play/国内渠道、真机矩阵回归 | 上架 | 1–2 周 |

**结论一句话**：引擎层面 Android 是「现成的 Vulkan 后端 + 换个宿主」，不是重写；决定项目成败的是移动端的内存/热/触控工程，以及你选哪条前端路线。

---

## 6. 下一步建议（可立即执行）

1. 装 Android SDK + NDK r27 + CMake/Ninja，设 `ANDROID_HOME`。
2. 稀疏检出 `Windows_Linux` 分支（本机已在 `D:\AICode\WorkBudyCode\_ref\SpektraLab`），新增 `android/` 目录：
   - `android/CMakeLists.txt`：`spektralab_core + spektralab_pipeline + vulkan_gpu.cpp` → `libspektralab_android.so`，`-DSPEKTRALAB_BUILD_DESKTOP=OFF`、`SPEKTRALAB_BUILD_HOST=OFF`；
   - 先不碰 UI，用 `adb shell` 跑一个静态链接的 `host_smoke` 可执行文件，完成 P0。
3. P0 数据出来后再定前端路线（A/B/C）。


---

## 7. 真机验证记录：小米 17 Pro Max（2027-01-01）

- **设备**：Xiaomi 17 Pro Max（2509FPN0BC，SM8850 / Adreno 840，Android 17 / SDK 37，1200×2608@480dpi，HyperOS 4）。
- **构建**：NDK r29 + CMake 3.31.6；`android/build_native.sh` 产出 arm64-v8a / x86_64 JNI 库并暂存资源；debug APK 68.8 MB。
- **启动与渲染**：安装启动成功；`spk_engine_create` 成功，capabilities 报 `GPU: Adreno (TM) 840`，未支持功能 `contrast_mask`。480×300 首帧冷渲染 162 ms（进程启动 373 ms），热渲染 39–50 ms（JNI 含 RGBA16→RGBA8 转换与 Bitmap 构造后总耗时 56–93 ms）。
- **功能**：22 种胶片（含黑白 Tri-X 400）与 9 种相纸切换全部出图正常；连续 10 次重渲染无崩溃、无 Vulkan 报错，PSS 128–173 MB 不增长；横竖屏切换 Activity 不重建、进程存活。
- **资源**：首次启动将 `assets/engine` 解包到 `files/engine`，占 31 MB；带版本戳 `.stamp`，二次启动不重复解包。
- **横屏适配（已修复）**：横屏改为双栏布局（左侧控制区、右侧预览 `weight(1.2f)` 等比放置），预览完整落在首屏内；横屏点击切换胶片正常（41 ms / 总 96 ms），切回竖屏进程与选中状态不丢失。原「预览被挤到折叠线以下」问题已消除。
- **调试备注（本机/本设备）**：HyperOS 上 `adb shell input tap x y` 不会落到前台窗口，须用 `input touchscreen -d 0 tap x y`；`adb exec-out screencap` 在 Windows 管道下会被换成 CRLF 损坏 PNG，改用 `screencap -p /sdcard/x.png && adb pull`。

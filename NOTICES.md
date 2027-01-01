# NOTICES — 印相 (YinXiang)

本文件汇总随「印相」Android 应用分发与对应的第三方作品、许可及修改说明。
全部许可全文位于仓库 [`licenses/`](licenses/) 目录，并原样打包进 APK 的 `assets/licenses/`
（应用内「高级 → 关于印相与开源许可」可逐项查看）。

## 1. 本应用

- 名称：印相（YinXiang），包名 `app.yinxiang.darkroom`
- 版权：Copyright (C) 2027 YinXiang contributors
- 许可：**GNU General Public License v3.0 or later**（SPDX: `GPL-3.0-or-later`）
- 全文：[`licenses/GPL-3.0.txt`](licenses/GPL-3.0.txt)（即根目录 `LICENSE`）
- 对应源码：见 `README.md` 与 `AboutScreen.kt` 中的 `SOURCE_URL`；每个发行版本对应仓库同名 tag（如 `v1.0.0`）。

本程序按“现状”提供，不附带任何明示或暗示的担保，包括但不限于可销售性与特定用途适用性的担保。
完整免责声明见 GPL-3.0 第 15、16 条。

## 2. 上游：SpektraLab（引擎与部分产品数据）

- 来源：https://github.com/JamesQiu2005/SpektraLab
- 基准版本：分支 `Windows_Linux`，commit `1aa6f4d8a8b01fc7e1347234d5ca7649bd944e94`（2026-11-16）
- 版权：© Hanze Qiu 等，许可 **GPL-3.0-or-later**
- 本应用使用的部分：
  - `upstream/engine/` C++20 渲染引擎、Vulkan 后端、着色器与 C ABI（`spk_*`）；
  - `engine/resources/`（spektrafilm 配置，见 §3）；
  - `engine/resources_product/` 中的黑白胶片配置（Kodak Tri-X 400、T-Max 100、Fujifilm Neopan Acros II 100 II、Ilford HP5 Plus 400、Ilford Multigrade IV RC）、相纸分阶数据、字体与 DI LUT；
  - 字体：Liberation Sans / Arimo / Tinos / Cousine（SIL OFL 1.1，见 `licenses/OFL-Imprint-fonts.txt`）与 DejaVu Sans Mono（Bitstream Vera / DejaVu 许可，见 `licenses/OFL-DejaVu.txt`）。

### 相对上游的修改说明

本应用是对 SpektraLab 渲染引擎的 Android 移植（上游仅提供 macOS 与 Windows/Linux 桌面宿主），主要修改与新增：

1. **平台适配**：使用 NDK r29 将引擎 + Vulkan 后端交叉编译为 `arm64-v8a` / `x86_64`；关闭原生 RAW（LibRaw）、桌面宿主与测试目标；着色器经 glslang 转为 `.spv` 打包。
2. **JNI 桥**（`android/jni/yinxiang_jni.cpp`）：会话式接口（打开/改参/渲染/取消/进度/内存报告），`JNI_OnLoad + RegisterNatives` 注册，导出符号与包名解耦；输入输出均显式使用 sRGB。
3. **Android 应用**（Kotlin + Jetpack Compose）：选图解码、实时/精修渲染调度、调色面板（范围读运行时 schema）、构图（裁剪/旋转/翻转）、按住对比原片、撤销重做、导出到相册与导出记录、关于与许可页。
4. **引擎源码本身与胶片/相纸配置、放大 LUT 数据未改动**；对引擎的编译期配置仅限上述构建开关。

上游引擎以 GPL-3.0-or-later 授权；本应用整体同样以 GPL-3.0-or-later 发布，完整对应源码随发行提供。
上游名称「SpektraLab」与其图标不在其授权范围内，本应用使用独立名称「印相」与自绘图标，仅在致谢中事实性提及。

## 3. 上游：spektrafilm（胶片与相纸配置、放大 LUT）

- 作者：Andrea Volpato
- 来源：https://github.com/andreavolpato/spektrafilm
- 内容：28 款胶片与相纸的光谱/特性配置（`engine/resources/profiles/*.json`）、放大 LUT（`print_luts.json`）、中性滤色片表等
- 许可：**Creative Commons Attribution-ShareAlike 4.0 International（CC BY-SA 4.0）**
- 全文与作者前言：[`licenses/SPEKTRAFILM_CC-BY-SA-4.0.txt`](licenses/SPEKTRAFILM_CC-BY-SA-4.0.txt)
- 修改：**未修改**。这些数据文件原样随 APK 打包（`assets/engine/`），署名见应用内关于页与本节。
- 另见上游 `Product-profiles-NOTICE.md`（随 APK 打包于 `assets/engine/`），记载黑白胶片配置的数据来源。

## 4. 第三方组件

| 组件 | 版本 / 来源 | 许可 | 用法 | 许可文本 |
|---|---|---|---|---|
| volk | zeux/volk `d979819`（随上游） | MIT | Vulkan 运行时加载器，编入 `libyinxiang_jni.so` | [`licenses/volk-MIT.txt`](licenses/volk-MIT.txt) |
| stb | nothings/stb `2c980bb`（随上游） | MIT / Public Domain（采用 MIT） | 编入 `libyinxiang_jni.so`（图像编解码、zlib 等） | [`licenses/stb-MIT.txt`](licenses/stb-MIT.txt) |
| metal-cpp | Apple（随上游） | Apache-2.0 | 仅 macOS 引擎使用，**Android 版未编译**，仍列入声明 | [`licenses/metal-cpp-Apache-2.0.txt`](licenses/metal-cpp-Apache-2.0.txt) |
| Vulkan-Headers | The Khronos Group | Apache-2.0 | 编译期头文件 | [`licenses/Vulkan-Headers-Apache-2.0.txt`](licenses/Vulkan-Headers-Apache-2.0.txt) |
| LibRaw | — | LGPL-2.1 / CDDL-1.0 | **本版本未启用**（`SPEKTRALAB_BUILD_NATIVE_RAW=OFF`，无 RAW 解码） | 不适用 |
| Liberation / Arimo / Tinos / Cousine 字体 | （随上游） | SIL OFL 1.1 | 片边/扫描仪叠字位图资源 | [`licenses/OFL-Imprint-fonts.txt`](licenses/OFL-Imprint-fonts.txt) |
| DejaVu Sans Mono | （随上游） | Bitstream Vera / DejaVu | 同上 | [`licenses/OFL-DejaVu.txt`](licenses/OFL-DejaVu.txt) |
| AndroidX / Jetpack Compose / Kotlin / kotlinx | 见 [`licenses/androidx-and-kotlin-NOTICES.txt`](licenses/androidx-and-kotlin-NOTICES.txt) | Apache-2.0 | 编入 APK | [`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt) |

## 5. 商标

“Kodak”“Portra”“Ektar”“Ektachrome”“Kodachrome”“Fujifilm”“Provia”“Velvia”“Ilford”“HP5”“Multigrade”“CineStill”等名称是其各自所有者的商标，在本应用中仅用于标明所模拟的胶片或相纸型号，不表示任何关联或背书。

## 6. APK 内置许可文本

APK 的 `assets/licenses/` 包含本文件列出的全部许可文本（与仓库 `licenses/` 一致）；此外 `assets/engine/` 中还随引擎资源附带 `stb-LICENSE.txt`、`Imprint-fonts-LICENSE.txt`、`Imprint-mono-font-DejaVu-LICENSE.txt`、`Product-profiles-NOTICE.md`。应用内「高级 → 关于印相与开源许可」可逐项阅读并查看对应源码地址。

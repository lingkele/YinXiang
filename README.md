# 印相 · YinXiang

Android 上的胶片与放大相纸模拟器：打开一张照片，选胶片与相纸，按物理过程模拟曝光、显影与放大印相；可调色、裁剪/旋转/翻转、按住对比原片、撤销重做，并导出 JPEG 到相册。

渲染引擎基于 [SpektraLab](https://github.com/JamesQiu2005/SpektraLab)（GPL-3.0-or-later），以 GPL-3.0-or-later 发布，详见 [LICENSE](LICENSE) 与 [NOTICES.md](NOTICES.md)。

源码仓库：<https://github.com/lingkele/YinXiang>；每个版本对应一个源码 tag（`v1.0.1` 对应应用版本 `1.0.1`）。

## 当前版本

| | |
|---|---|
| 应用名 | 印相 |
| applicationId / 包名 | `app.yinxiang.darkroom` |
| versionName / versionCode | `1.0.1` / `2` |
| minSdk / targetSdk / compileSdk | 29 / 34 / 37 |
| ABI | arm64-v8a、x86_64 |
| 导出 | JPEG（sRGB，质量 92）到 `Pictures/印相/`，标准档长边 ≤3400 px（不放大）/ 高清档解码分辨率（长边 ≤4608、≤16 MP） |

## 功能

- **选图**：系统 Photo Picker（无需存储权限），也支持其他应用以 `ACTION_VIEW image/*` 打开。
- **胶片/相纸**：22 款胶片、9 种相纸；参数控件范围/默认值/实时标记全部来自引擎运行时 schema，不支持的项（`contrast_mask_*`）自动隐藏。
- **调色与效果**：曝光补偿、相纸曝光、预闪曝光、M/Y 滤镜偏移、颗粒、光晕、眩光、镜头柔化、去抗光晕层、扫描仪校正等；标「实时」的滑杆拖动即出图，其余松手后重建管线。
- **构图**：裁剪（自由 + 9 种比例预设、拖角/框内移动）、左/右转 90°、水平/垂直翻转、±45° 旋转微调、重置构图。
- **对比**：按住「对比原片」显示未处理原图，与当前裁剪/旋转/翻转逐像素对齐。
- **撤销/重做**：参数、胶片/相纸、几何快照，上限 64 步；一次连续拖动合并为一步。
- **会话**：编辑随操作即时落盘；被系统回收后台后从最近任务返回，可接着上次编辑继续；从最近任务划掉或退出应用后再打开则是全新会话（上次来源、参数与几何全部清空）。
- **导出与记录**：预览 → 标准/高清档导出（进度、取消）；导出记录可查看、分享、恢复当时的完整编辑重新打开。
- **关于页**：版本、许可声明、对应源码地址、逐项许可全文与致谢。

## 目录结构

```
android/                 Android 工程（Kotlin + Jetpack Compose，Kotlin 包 app.yinxiang.darkroom）
  app/                   应用模块；main/assets/engine 为引擎资源，main/assets/licenses 为许可全文
  jni/                   JNI 桥（yinxiang_jni.cpp）：JNI_OnLoad + RegisterNatives，导出符号与包名解耦
  CMakeLists.txt         NDK 构建：libyinxiang_jni.so、m0_bench、spk_p0，链接上游 Vulkan 引擎
  build_native.sh        交叉编译 arm64-v8a 与 x86_64 原生库并布置 jniLibs / assets
  app/proguard-rules.pro 保留 JNI 入口类 NativeEngine
licenses/                第三方许可全文（GPL-3.0、CC BY-SA 4.0、MIT、Apache-2.0、OFL 等）
docs/                    可行性评估、基准数据、MVP 方案与执行进度
android/testdata/        12 MP / 24 MP / EXIF 旋转合成测试图
```

以下目录**不入库**（见 `.gitignore`），需按「构建」一节自行准备或生成：

- `upstream/`：上游 SpektraLab 源码（独立 git 仓库，按固定 commit 检出）
- `tools/glslang/`：Khronos glslang 的 Windows 二进制包（仅 `glslangValidator.exe` 构建期使用）
- `dist/`、`android/out/`、`android/build/`、`android/app/build/`：归档产物、截图与构建缓存
- `android/keystore.properties`、`android/keystore/`：发布签名材料

## 构建

环境：JDK 17、Android SDK（platform 37、build-tools 36）、NDK 29.0.14206865、CMake 3.31.6。

首次构建前需要把两个外部依赖放到工作区（均已在 `.gitignore` 中）：

```bash
# 上游引擎源码固定在 NOTICES.md 记录的基准 commit（分支 Windows_Linux）
git clone --filter=blob:none https://github.com/JamesQiu2005/SpektraLab.git upstream
git -C upstream checkout 1aa6f4d8a8b01fc7e1347234d5ca7649bd944e94

# Khronos glslang Windows 包（含 bin/glslangValidator.exe）解压到 tools/glslang/
mkdir -p tools/glslang && unzip glslang.zip -d tools/glslang
```

```bash
# 1) 原生库（默认 ABI: x86_64 arm64-v8a）
bash android/build_native.sh

# 2) release APK（R8 + 资源压缩 + 自有签名）
cd android
JAVA_HOME=<jdk17> ANDROID_HOME=<android-sdk> ./gradlew assembleRelease
# 产物: app/build/outputs/apk/release/app-release.apk
# 归档: dist/YinXiang-1.0.1-release.apk（21,567,424 字节，SHA-256 2753c617…d9ef，见 dist/SHA256SUMS.txt）
# 校验: apksigner verify --verbose app/build/outputs/apk/release/app-release.apk
```

`android/build_native.sh` 会调用 `llvm-strip --strip-unneeded` 精简原生库（每 ABI 约 22 MB → 3.2 MB），JNI 动态符号 `JNI_OnLoad` 保留。

签名材料位于 `android/keystore.properties` 与 `android/keystore/yinxiang-release.jks`（均已 `.gitignore`，不入库；遗失后无法覆盖升级，请离线备份）。调试构建 `./gradlew assembleDebug` 使用 debug 签名，applicationId 带 `.debug` 后缀，可与 release 并存。

## 发布检查清单

- [ ] `app/build.gradle.kts` 中 `versionCode` 递增、`versionName` 更新
- [ ] `AboutScreen.kt` 的 `SOURCE_URL` 指向已发布的公开源码仓库，并推送与 `versionName` 对应的 tag（`v1.0.1`）
- [ ] `bash android/build_native.sh`（若引擎改动）
- [ ] `./gradlew assembleRelease`，`apksigner verify` 通过，记录 APK SHA-256
- [ ] 真机回归：启动、选图、裁剪/旋转/翻转、对比、撤销重做、标准/高清导出、导出记录重编辑、关于页与许可全文

## 更新记录

- **1.0.1**（versionCode 2）：修复 M5 验收发现的三处细节——导出进度阶段改为中文（不再显示 `filming.expose.halation` 这类引擎键名，如「胶片显影」「底片扫描校正」）；图片解码/渲染失败时在预览区直接显示原因，不再依赖调试浮层；Photo Picker 返回纯数字降级文件名（如 `28535.jpg`、`1000000246.png`）时，导出记录的「素材」显示为「相册照片」。另含从最近任务划掉/退出后重新打开为全新会话的调整。
- **1.0.0**（versionCode 1）：首个公开版本。

## 许可与致谢

- 本应用整体（Kotlin 界面、JNI 桥、构建脚本与打包的引擎修改）以 **GPL-3.0-or-later** 发布，全文见 [LICENSE](LICENSE)。
- 渲染引擎与黑白胶片配置来自 **SpektraLab**（© Hanze Qiu 等，GPL-3.0-or-later），上游基准 commit `1aa6f4d8a8b01fc7e1347234d5ca7649bd944e94`（分支 `Windows_Linux`）。
- 胶片过程模型、28 款实测胶片/相纸配置与放大 LUT 来自 **spektrafilm**（© Andrea Volpato，CC BY-SA 4.0，https://github.com/andreavolpato/spektrafilm），未修改。
- 其他第三方组件与字体许可见 [NOTICES.md](NOTICES.md)；全部许可文本随 APK 打包在 `assets/licenses/`，可在应用内「高级 → 关于印相与开源许可」查看。
- 本应用与上述项目不存在隶属或背书关系；“Kodak”“Fujifilm”“Ilford”“CineStill”等名称是其各自所有者的商标，仅用于标明所模拟的胶片或相纸型号。

本程序按“现状”提供，不附带任何明示或暗示的担保；详见 [LICENSE](LICENSE)。

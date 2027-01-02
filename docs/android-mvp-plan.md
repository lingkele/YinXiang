# Android 版 MVP 实施方案：真图导出 + 编辑体验 + 品牌合规

> 基于当前工作区 `android/` 原型（P0 已在 Xiaomi 17 Pro Max 跑通）与上游 `Windows_Linux` 分支源码核对
> 制定日期：2027-01-01。文档中所有引擎能力描述均来自源码，不靠记忆。

---

## 0. 结论先行

三条线合并成 **5 个里程碑、约 8–11 个工作日**（1 人估算，不含设计出图）：

| 里程碑 | 内容 | 产出 | 估时 |
|---|---|---|---|
| **M0** | JNI v2 会话式接口 + 色彩管理 + 真机内存/耗时基准 | 基准数据表、分辨率上限规则 | 1 天 |
| **M1**（线 1） | 相册选图 → 真图渲染 → 导出 JPEG 到相册 / 分享 | 可用的「选图出片」 | 2–3 天 |
| **M2**（线 2a） | 调色面板 + 交互式 live 渲染调度 + 状态持久化 | 可调参数的成片工具 | 2–3 天 |
| **M3**（线 2b） | 裁剪/旋转/翻转 + A/B 对比 + 撤销重做 + 导出记录 | 完整编辑回路 | 2–3 天 |
| **M4**（线 3） | 改名/换图标/换包名 + 许可与关于页 + 发布构建 | 可合规分发的 release APK | 1–2 天 |
| **M5** | 回归测试（17 Pro Max / 15 Ultra / MuMu） | 验收报告 + tag | 1 天 |

顺序依赖：**M0 → M1 → M2 → M3 → M4 → M5**。M4 可与 M3 并行准备（名称/图标需你提前拍板）。

---

## 1. 现状盘点

**已具备（已在 17 Pro Max 实测）**
- NDK r29 交叉编译引擎 + Vulkan 后端 + JNI `libspektralab_jni.so`，arm64-v8a / x86_64。
- Compose 原型：GPU 信息、22 种胶片 + 9 种相纸切换、480×300 预览、横竖屏双栏、冷启动 373 ms、热渲染 39–50 ms、PSS 128–173 MB 稳定。
- 资源首次解包到 `files/engine`（31 MB）。

**缺口（本期要补的核心）**
1. **JNI 是「伪接口」**：`nativeRender(w, h, delta)` 每次自己造合成场景、每次 `spk_open` + `spk_render` 新建会话，无法接真实照片、无法保留会话缓存、无法取消/报进度。
2. **色彩管理缺失**：引擎默认输入输出都是 `ProPhoto RGB`（输入默认线性、输出默认带 CCTF 编码），原型直接把 RGBA16 ÷ 257 当 sRGB 显示——合成场景看不出，真图会明显偏色。必须显式改用 sRGB 输入输出。
3. 无选图、无导出、无裁剪、无参数面板、无对比、无历史。
4. 品牌仍是上游的 `SpektraLab` / `com.spektralab.android`，JNI 符号直接绑定了包名（`Java_com_spektralab_android_*`），改名必须一起处理。

---

## 2. 引擎能力事实（源码核对，方案依据）

| 能力 | 源码事实 |
|---|---|
| 渲染档位 | `kTiers = {live:1600, preview:3400, full:0(原图)}`（`engine.cpp:85`）；live 档长边可由 `preview_long_edge` 覆盖（schema 范围 800–8192，默认 1600） |
| 交互可改参数 | `LIVE_MUTABLE`：`print_exposure`、`m_filter_shift`、`y_filter_shift`、`preflash_exposure`、`filter_shift_scale`（+ 三个执行字段）；其余参数改动走管线重建（桌面实测重建 18.8 ms vs 重印 190 ms，移动端 M0 实测） |
| 色彩空间 | 引擎内部枚举：`sRGB`、`Display P3`、`ProPhoto RGB`、`Adobe RGB (1998)`、Rec.2020/Bt；默认 `input_color_space="ProPhoto RGB"`, `input_cctf_decoding=false`；默认 `output_color_space="ProPhoto RGB"`, `output_cctf_encoding=true` → **调用方必须显式传 sRGB** |
| 输入 | `spk_image`：float32、3 或 4 通道、紧排；引擎拷贝后返回。无 GPU 零拷贝入口（`spk_open_device` 仅 Metal） |
| 输出 | Vulkan 路径 `rgba16` + CPU 拷贝句柄，`row_stride_px` 需按实际步幅读；`spk_result_free` 释放 |
| 不支持功能 | 仅 `contrast_mask` 被拒（`windows_unported.hpp`，capabilities `unsupported_features` 只列这一项）；overscan / date_imprint / scene_latitude / DI 已接通 Vulkan，但移动端开销未评估，不纳入一期 |
| 参数 schema | `spk_params_schema()` 运行时返回 JSON：每字段含 `name/path/type/default/min/max/live` → 控件范围从 schema 读，不硬编码 |
| 控制类接口 | `spk_set_params`（返回 invalidated）、`spk_get_params`、`spk_cancel(session, progress_id)`（跨线程安全）、`spk_progress`、`spk_memory_report`、`spk_warm_up`（提前付掉片号对固定开销） |
| 输入几何/裁剪参数 | `geometry_crop_x/y/w/h`、`geometry_quarter_turns`、`geometry_rotation_deg`、`geometry_flip_h/v`（shoot 层）；`lens_blur_um`、颗粒/光晕/眩光开关与幅度、扫描仪项等均在 schema 内 |

---

## 3. 总体改动：JNI v2（会话式接口）

### 3.1 接口替换（`android/jni/spektralab_jni.cpp` 重写）

| 新 native 方法 | 作用 |
|---|---|
| `nativeCreate(resDir)` | 引擎单例（保留，返回 capabilities JSON） |
| `nativeSchema()` | 返回 `spk_params_schema()` 给 Kotlin 解析控件范围 |
| `nativeOpen(rgba8 bytes, w, h, deltaJson)` → `{sessionId, openReplyJson}` | RGBA8 sRGB → float32 → `spk_open`；解析 open 回复（resolved params/警告） |
| `nativeSetParams(sid, deltaJson)` → `{invalidated, paramsJson}` | 改参数不换会话 |
| `nativeRender(sid, tier)` → `byte[]`(RGBA8) + meta JSON(`elapsed_ms/reprint/progress_id/width/height`) | 返回 sRGB 显示值；像素与 metadata 分开回传避免拼包头 |
| `nativeCancel(sid, progressId)` | 另一线程可直接调用，取消在飞渲染 |
| `nativeProgress(sid, progressId)` | 导出/大图进度轮询 |
| `nativeMemoryReport()` / `nativeBuildInfo()` | 调试浮层与排障 |
| `nativeClose(sid)` / `nativeDestroy()` | 会话与引擎释放 |

> 同时把方法注册从 `Java_com_spektralab_android_*` 改为 `JNI_OnLoad + RegisterNatives`，**解耦包名**，M4 改名零成本、零风险。

### 3.2 线程模型（Kotlin 侧）

- 一个专职渲染线程（单线程 dispatcher + `Channel` 容量 1 的请求队列）：UI 只发「最新意图」，**latest-wins**：拖动滑杆产生的新请求直接挤掉未开始的旧请求，在飞任务用 `nativeCancel` 打断。
- 状态以 `StateFlow<EditState>` 暴露：`Empty / Decoding / Opening / Ready(preview Bitmap, meta) / Rendering / Exporting(progress) / Error`。
- 选图/解码/导出文件写盘在 `Dispatchers.IO`，JNI 调用只在渲染线程。

### 3.3 色彩管线（修正原型的偏色问题）

```
相册/相机 → 解码为 sRGB 8-bit RGBA（ImageDecoder 处理 EXIF 旋转、宽色域→sRGB）
        → JNI 归一化 float32[0,1]
        → base delta: input_color_space="sRGB", input_cctf_decoding=true
                     output_color_space="sRGB", output_cctf_encoding=true
        → spk_render(tier) → RGBA16 sRGB 编码值 → >>8 或 (v+128)/257 → RGBA8 → Bitmap / JPEG
```

- live 预览直接转 `Bitmap` 上屏；导出用 `Bitmap.compress(JPEG, 92)` → MediaStore。
- （可选进阶）宽色域显示器输出 P3：一期只做 sRGB，避免双路径验证成本。

### 3.4 内存与分辨率策略

- 三档用途：**live**（拖动/实时，长边 1280，`preview_long_edge`）→ **preview**（松手后精修 / 标准导出 3400）→ **full**（高清导出，原图长边）。
- 源图在 `nativeOpen` 前按档位降采样：默认源长边上限由 M0 基准决定（预估 12 GB 机 4096、16 GB 机 6000–8192；50 MP 原图 full 档先实测再决定是否开放）。
- `spk_open` 会拷贝 float32 源图（12 MP ≈ 144 MB），加上负片缓存与结果 RGBA16（12 MP ≈ 96 MB），导出阶段峰值需实测；超预算时：先降导出档位（full→preview），仍超则提示「按长边 X 导出」。
- `onTrimMemory(TRIM_MEMORY_RUNNING_LOW)` 时释放非当前会话缓存与缩略图缓存。

### 3.5 会话生命周期

- 同一时刻只保留 **1 个编辑会话**；换图/导出后旧会话 `spk_session_release`。
- 进程被杀：持久化 `sourceUri + paramsJson + film/paper`，重启后可恢复编辑（源图 URI 通过 Photo Picker 的持久化读权限或应用缓存副本保证）。
- 连续切胶片时先 `spk_warm_up(film, print)` 预热点对，避免首次切换卡顿（可选）。

---

## 4. 轨道一：选图 → 渲染 → 导出

### 4.1 流程

1. **入口**：顶部工具栏「选择照片」→ `PickVisualMedia`（系统 Photo Picker，**无需存储权限**）；未选图时保留现有「示例场景」作为演示。
2. **解码**（IO 线程）：`ImageDecoder`（API 28+，minSdk 29 时统一路径）；按目标长边设置 `setTargetSize` 降采样；自动 EXIF 旋转；`info.colorSpace` 若非 sRGB 转换到 sRGB；输出 RGBA8 字节。
3. **开会话**：`nativeOpen`，base delta 示例：
   ```json
   {"film_stock":"kodak_portra_400","print_stock":"kodak_portra_endura",
    "input_color_space":"sRGB","input_cctf_decoding":true,
    "output_color_space":"sRGB","output_cctf_encoding":true,
    "preview_long_edge":1280,"auto_exposure":true}
   ```
   解析 open 回复中的 resolved 参数（自动曝光结果、警告），同步到面板状态。
4. **预览**：`nativeRender(sid, "live")` → Bitmap 显示；状态栏显示档位、耗时、`reprint` 命中情况。
5. **导出**：
   - 用户点「导出」→ 选择档位：标准（preview 3400）/ 高清（full，受源上限约束）→ 渲染 → RGBA8 → JPEG q92 → 写入 `MediaStore.Pictures/<AppName>/`（API 29+ 免权限）→ Snackbar「已保存到相册 · 分享 / 查看」。
   - 导出期间显示**确定性进度**（`spk_progress` 轮询）与**取消**（`spk_cancel`）；离开页面或锁屏自动取消。
6. **记录**：把 `sourceUri + paramsJson + 成片 Uri + 缩略图` 写入轻量本地存储（`filesDir/edits/<id>.json` + 缩略图），供「记录」页列出与重新打开。

### 4.2 验收（M1）

- 17 Pro Max 选一张 12 MP 照片：≤ 1.5 s 出 live 预览，色彩与相册原图观感一致（无整体偏色）。
- 标准导出 3400 px JPEG 到系统相册可见、可分享；进度可见、中途取消不崩不泄漏。
- 横竖屏/切后台/返回再进均不崩溃，资源释放正常。

---

## 5. 轨道二：编辑体验

### 5.1 调色面板（一期控件，参数名与范围以 schema 为准）

| 分组 | 控件 | 参数 | 说明 / 档位 |
|---|---|---|---|
| 胶片 | 胶片选择（现 22 支） | `film_stock` | 会话重建管线，出图档位 live |
| 相纸 | 相纸选择（现 9 种） | `print_stock` | 同上 |
| 曝光 | 曝光补偿 −3…+3 EV | `exposure_compensation_ev` | 步进 0.1；另有「自动曝光」开关 `auto_exposure` |
| 曝光 | 相纸曝光 −2…+2 | `print_exposure` | **LIVE 参数**，拖动即时生效（不重建管线） |
| 色彩 | 滤镜 M / Y 偏移 | `m_filter_shift`、`y_filter_shift` | **LIVE**；`filter_shift_scale` 同组 |
| 色彩 | 预闪曝光 | `preflash_exposure` | **LIVE** |
| 效果 | 颗粒 开关+强度 | `grain_active`、`grain_amount` | 非 LIVE，重建管线 |
| 效果 | 光晕 开关+强度 | `halation_active`、`halation_amount`（+`halation_boost_ev`） | 同上 |
| 效果 | 眩光 开关+强度 | `glare_active`、`glare_amount` | 同上 |
| 效果 | 镜头柔化 | `lens_blur_um` | 同上 |
| 效果 | 抗光晕层去除 | `antihalation_removed` | 同上 |
| 高级（折叠，默认收起） | 扫描仪光/黑校正、扫描仪模糊等 | `scanner_*` | 只读展示 + 复位，限制在设置页 |
| 不支持项 | 对比蒙版 | — | 由 capabilities 驱动**不显示**（引擎拒绝） |

- **交互调度**：拖动中 `preview_long_edge=960` 的 live 渲染 + 40 ms 节流 + latest-wins + `spk_cancel`；松手后切回 1280 渲染一次。非 LIVE 参数（开关类）松手才提交。
- **面板形态**：竖屏 = 上方预览 + 下方可折叠抽屉（胶片/基础/效果三个 Tab）；横屏沿用现有双栏（左控件右预览）。未选图时面板仍可玩示例场景。
- **状态持久化**：每次变更记住参数；退出重进恢复；「重置」一键回到默认。

### 5.2 裁剪与几何

- 预览上覆盖裁剪框：拖角/拖边缩放，框外压暗；比例预设：原始 / 1:1 / 4:3 / 3:2 / 16:9；按钮：左转 / 右转 / 水平翻 / 垂直翻 / 重置；确认后提交 `geometry_crop_x/y/w/h`、`geometry_quarter_turns`、`geometry_rotation_deg`、`geometry_flip_h/v`。
- M0 阶段先验证这些字段的坐标系（归一化还是像素）与适用层级（shoot 层 → 需重建管线），再定 UI 换算。
- 实时预览用 live 档；确认后重渲染。

### 5.3 A/B 对比

- 交互：**按住预览看原图**（解码后的 sRGB 位图），松开回成片；工具条另给「原图/成片」二段开关（方便截图对照）。
- 原图 = 相机原始解码图（不做任何引擎处理），与成片同尺寸显示（同框缩放），差异一目了然。

### 5.4 历史记录

- **撤销/重做**：对「参数快照」栈（胶片、相纸、面板值、裁剪几何），上限 50 步；一次拖动合并为一步；撤销后 live 重渲染。
- **导出记录**：列表展示导出的成片缩略图 + 时间 + 胶片/相纸名；点开可查看、分享、重新编辑（若源图仍可读）。
- （二期再考虑多图批处理与预设保存。）

---

## 6. 轨道三：品牌、包名与合规

### 6.1 改名、包名、图标（**需要你先拍板**）

- 上游 README 明确：「SpektraLab」名称、图标不在授权范围内，公开分发必须换名换标。
- 建议做法：
  - 新应用名：候选 3 个（如「银盐暗房 / SilverDark」「光房 Lumina」「印相 YINXIANG」——最终由你定，需查重名）；
  - `applicationId` 与 Kotlin 包名：`app.<brand>.darkroom`（示例），`namespace` 同步；JNI 已改为 `RegisterNatives`，与包名解耦；
  - 图标：新绘 adaptive icon（前景/背景 + monochrome 单色层，Android 13+ 主题图标），自绘 SVG/VectorDrawable，不使用上游素材；
  - 界面文案去掉 "SpektraLab" 品牌名，保留事实性致谢：「渲染引擎基于 SpektraLab（GPL-3.0-or-later）」。
- 同步替换：`app_name`、`AndroidManifest` label、应用内标题、导出文件夹名 `Pictures/<AppName>`、`versionName`。

### 6.2 GPL-3.0-or-later 义务（必须做，缺一不可）

1. 整款 App（Kotlin + JNI + 构建脚本 + 打包的引擎修改）以 **GPL-3.0-or-later** 发布，仓库根放 `LICENSE`（GPLv3 全文）。
2. **提供对应源码**：公开源码仓库并在「关于」页给出地址与版本 tag；发行 APK 必须能对应到确切源码（打 tag + 附源码包）。上游引擎以固定 commit/分支记录于 `NOTICE/README`。
3. 关于页列出：应用版本、GPL 全文、源码地址、「本程序无任何担保」声明。
4. 保留上游版权声明与修改说明（我们在上游之上的改动清单：Android 移植、JNI、Compose 界面）。

### 6.3 第三方组件与资源声明（随 App 附 `assets/licenses/`，并生成 `NOTICES.md`）

| 组件/资源 | 许可 | 处理 |
|---|---|---|
| SpektraLab 引擎 | GPL-3.0-or-later（© Hanze Qiu 等） | 源码同仓、许可全文、关于页署名 |
| spektrafilm 胶片过程模型 | 按上游 README 致谢（© Andrea Volpato） | 在 NOTICES 里保留致谢与链接 |
| 胶片/相纸配置、放大 LUT | **CC BY-SA 4.0** | 署名 + 协议链接；如修改这些数据文件，改动部分同样 CC BY-SA，并在 NOTICES 注明已修改 |
| volk | MIT | 许可全文入 assets |
| stb | Public Domain / MIT | 同上 |
| metal-cpp | Apache-2.0 | 未在 Android 编译，仍列入 NOTICES |
| DejaVu 等字体（resources 自带许可 txt） | 各自字体许可 | 随资源原样打包 + NOTICES 索引 |
| LibRaw | LGPL-2.1（或 CDDL） | **本期 `SPEKTRALAB_BUILD_NATIVE_RAW=OFF` 不启用 RAW 解码，不涉及**；后续开启需动态链接 + 声明 + 可替换说明 |
| AndroidX / Compose / Kotlin | Apache-2.0 | AGP 自带 notices，脚本汇总 |

### 6.4 发布配置

- release 构建：自有 keystore（`keystore.properties` 不入库、`.gitignore` 保护），开启 R8（Compose 规则）；
- `targetSdk` 34→按需评估（若上架需 35+ 并处理 edge-to-edge 边到边）；
- 版本规范：`versionName 1.0.0`、`versionCode` 递增；产出 `app-release.apk` + SHA256；
- 仓库清理：`upstream/` 作为只读参考保留，发行源码包只含必要部分 + 说明如何取上游。

---

## 7. 里程碑任务清单与验收

| 里程碑 | 任务 | 验收 |
|---|---|---|
| **M0**（1d） | ① JNI v2（Open/SetParams/Render/Cancel/Progress/Close/Schema，RegisterNatives）② 色彩管线切 sRGB ③ 真机基准程序：12 MP / 24 MP / 50 MP 各跑 open + live + preview + full，记录耗时、PSS、`spk_memory_report` ④ 验证 `geometry_*` 语义 ⑤ 验证非 LIVE 参数在移动端的管线重建耗时 | 基准表落盘到 `docs/android-bench.md`；给出分辨率上限与档位映射结论 |
| **M1**（2–3d） | Photo Picker → 解码/EXIF/降采样 → nativeOpen → live 预览 → 导出 JPEG(MediaStore) + 分享 + 进度/取消 + 导出记录底层 | 12 MP 图 ≤1.5 s 出预览，色彩正确；导出 3400 px 成功；取消/后台/旋转无异常 |
| **M2**（2–3d） | 参数面板（分组 Tab + 控件范围读 schema）+ live 调度（节流/latest-wins/取消）+ 状态持久化 + 调试耗时浮层（可关） | 拖动流畅无卡死；LIVE 参数实时生效；退出重进恢复参数；不支持的项不出现 |
| **M3**（2–3d） | 裁剪/旋转/翻转 overlay + A/B 按住对比 + 撤销/重做 + 导出记录页（查看/分享/重编辑） | 裁剪结果与导出尺寸一致；撤销 50 步正确；A/B 无错位 |
| **M4**（1–2d） | 名称/包名/图标替换 + JNI 符号切换验证 + 关于/许可页 + NOTICES 生成 + release 签名构建 + README 更新 | `apksigner verify` 通过；关于页可见源码地址与许可全文；APK 内含全部许可文本；旧包名无残留 |
| **M5**（1d） | 真机回归 17 Pro Max / 15 Ultra / MuMu；导出图像与桌面参考渲染抽检；打 tag | 回归清单全绿；验收报告 + 发行 APK + 源码 tag |

---

## 8. 主要风险与应对

| 风险 | 应对 |
|---|---|
| **full 档内存爆 / OOM**（`spk_open` 拷贝 float32 源图 + 负片缓存 + RGBA16 结果） | M0 先实测 12/24/50 MP；按 RAM 档位设源长边上限；导出默认 preview(3400)，full 仅对 ≤上限 的图开放；`onTrimMemory` 释放；极端情况降级提示 |
| **移动 GPU 数值一致性** | M5 抽检导出图与桌面参考渲染的色差/均值差；引擎自带 math probe 已防 fast-math |
| **非 LIVE 参数拖动卡顿**（重建管线 + 重渲染） | 开关型控件松手才提交；连续型若非 LIVE 用 960 live 档 + 节流；必要时在面板标注「生效稍慢」 |
| **旧系统兼容**（Photo Picker / ImageDecoder / MediaStore） | 建议 minSdk 提到 29（见 §9），统一 ImageDecoder + 分区存储免权限路径；仍保留 26 则需 BitmapFactory+Exif + 旧存储权限分支 |
| **改名破坏 JNI 符号 / 遗留旧标识** | `JNI_OnLoad + RegisterNatives`；M4 全局 grep `spektralab` 清理清单（Manifest/资源/包名/导出目录/关于页只留致谢） |
| **GPL 合规遗漏** | NOTICES 脚本从 `upstream` 许可文件自动汇总 + M4 检查清单（LICENSE、源码地址、tag、CC BY-SA 署名、字体许可随包） |

---

## 9. 需要你拍板的 5 件事

1. **应用名称 + 包名 + 图标风格**（M4 必需，越早定越好）：候选名待你选，或你给方向我出图标草案。
2. **minSdk**：建议从 26 提到 **29（Android 10）**——Photo Picker、ImageDecoder、分区存储免权限全部顺路；若必须覆盖 26–28 则多一套兼容分支（+0.5 天）。
3. **导出格式**：建议一期 **JPEG sRGB q92**（标准 3400 px / 高清原图）；16-bit TIFF 等后续再加。
4. **相机拍摄入口**：建议一期只做相册选图，拍照（TakePicture / CameraX）放二期。
5. **RAW（LibRaw）**：建议本期不启用（保持 OFF，也避开 LGPL 复杂度）；后续作为「RAW 导入」单独立项。

你确认以上 5 项后，我按 M0 → M1 → M2 → M3 → M4 → M5 顺序开工；中途每完成一个里程碑，都在小米 17 Pro Max 上回归并汇报实测数据。


---

## 10. 执行进度

- **M0（已完成，2027-01-01）**：
  - JNI v2 落地（`android/jni/spektralab_jni.cpp`）：`JNI_OnLoad + RegisterNatives`（符号与包名解耦）、会话式 `nativeOpen/nativeSetParams/nativeRender/nativeLastResult/nativeCancel/nativeProgress/nativeClose/nativeSchema/nativeMemoryReport`；取消不持全局锁。
  - 色彩管线切换 sRGB：base delta 显式 `input_color_space=sRGB + input_cctf_decoding=true`、`output_color_space=sRGB + output_cctf_encoding=true`；JNI 接收 RGBA8 sRGB 归一化 float32。
  - App 接入验证通过（小米 17 Pro Max）：`GPU: Adreno (TM) 840 · 未支持: contrast_mask · schema 100 项`；同会话切胶片 34 ms（总 84 ms）。
  - minSdk 26 → 29；原生构建脚本平台目标改 android-29，新增 `m0_bench` 目标。
  - 真机基准与 geometry 语义见 `docs/android-bench.md`。**关键结论**：交互统一 live 档（97–114 ms）；默认导出走 preview 档（3400 px，1.6–4.2 s 全成功）；full 档仅对 ≤16MP 源图开放（16–24MP 概率性 device lost、striped 16.6 s 可过、50MP 必失败）；device lost 引擎会锁存，App 必须能重建引擎并降级重试；`crop_x/y/w/h` 为源图归一化坐标、奇数 `quarter_turns` 交换输出宽高。


- **M1（已完成，2027-01-01）**：选图 → 真图渲染 → 导出
  - **原生层**：`nativeOpen` 改为接收 direct `ByteBuffer`（RGBA8，零拷贝，省 12MP 48 MB 中间拷贝）；JNI 方法表与 `NativeEngine.kt` 同步。
  - **解码**（`Imaging.kt`）：`ImageDecoder` 软件解码 + `setTargetColorSpace(SRGB)`，按 EXIF 方向换算后用 `setTargetSize` 精确降采样，上限长边 4608 / 1600 万像素（超限兜底 `createScaledBitmap`）；`copyPixelsToBuffer` 直接写入 direct ByteBuffer；`rgba8ToBitmap` 回读；示例场景迁入 `Imaging.makeScene`。
  - **导出**（`ExportStore.kt`）：full/preview → RGBA8 → `Bitmap.compress(JPEG, 92)` → `MediaStore` 写 `Pictures/印相/`（API 29+ 免权限，`IS_PENDING` 事务）；同时写 `filesDir/edits/<id>.json` 记录（含 source_uri/output_uri/thumbnail）。
  - **控制器**（`EditorController.kt`）：渲染线程单线程串行；live 走 latest-wins（`AtomicReference` + conflated Channel，`nativeCancel` 打断旧任务）；导出独占（进度轮询 `nativeProgress` 每 120 ms，取消按钮 `nativeCancel`）；device lost（`device was lost` / `DEVICE_LOST`）时重建引擎 + 用保留的 RGBA8 源重新 `nativeOpen`、full 自动降级 preview 重试一次；`ACTION_VIEW image/*` 支持外部打开。
  - **界面**（`MainActivity.kt`）：Photo Picker（`PickVisualMedia`）选图、导出档位对话框（标准 3400 / 高清原图档）、导出遮罩进度 + 阶段 + 取消、保存后「分享」（系统分享面板）；横屏沿用双栏，预览改为右栏 `fillMaxHeight` 内 `ContentScale.Fit`。
  - **真机实测（小米 17 Pro Max / Adreno 840）**：
    - 12MP（4032×3024）：解码 36–74 ms + `nativeOpen` 217–277 ms（合计 253–351 ms），首帧 live 约 400 ms → 选图到预览约 0.8 s（验收 ≤1.5 s ✓）。
    - 24MP（6000×4000）：降采样 4608×3072，解码 104–115 ms + open 235–242 ms；EXIF 旋转竖图（4032×3024 orientation=6）正确显示 3024×4032，渲染 960×1280。
    - 标准导出：preview 3400×2550，渲染 2566–2614 ms + 保存 85 ms，文件 1.38–1.43 MB，相册 `Pictures/印相/` 可见；高清导出：full 4032×3024，渲染 6940 ms + 保存 121 ms，2.38 MB。
    - 取消导出：渲染 2 s 后点取消 →「已取消导出」，无残留文件，会话可继续（随后切胶片 live 91–98 ms）；导出期间进度显示百分比 + stage（如 `filming.expose.halation`）。
    - 分享面板正常弹出并显示成片缩略图；切后台返回、横竖屏切换（横屏点胶片 98 ms）进程不重启、状态保留；连续 5 次换图（12MP/24MP/竖图）无崩溃，PSS 344–386 MB 无增长趋势。
  - **未实测**：device lost 自动恢复分支（M1 未能在真机复现 24MP 以上 device lost；逻辑已实现，等 M2 大图压测或专项注入时验证）。
  - **已知小问题**：横屏时左栏底部「导出到相册/示例场景」按钮贴近屏幕下沿需滚动；分享后的「已保存」行与导出按钮纵向间距略紧。M2 改抽屉式面板时一并调整。

- **M2（已完成，2027-01-02）**：参数面板 + live 调度 + 状态持久化 + 调试浮层
  - **参数模型**（`ParamModel.kt`）：启动时解析 `spk_params_schema()`（100 字段：type/default/range/live/layer）与 capabilities `unsupported_features`，面板控件范围/默认值/实时标记全部读 schema；不支持的族（`contrast_mask_*`）由 `ParamSchema.isSupported` 自动隐藏。面板分 4 个 Tab：胶片（胶片+相纸）、调色（自动曝光、曝光补偿、相纸曝光、预闪曝光、M/Y 偏移、偏移强度 CC）、效果（颗粒/光晕/眩光/镜头柔化/去抗光晕层）、高级（扫描仪光/黑校正、扫描仪模糊、DIR 偶联、密度曲线 γ、耗时浮层开关、恢复全部默认）；每页带「重置本组」，单值偏离默认时高亮。
  - **调度**（`EditorController.kt`）：待处理参数合并进 `pendingDelta`（同 key 取最新，不同 key 累积，不会因 latest-wins 丢改动）；pump 每次取一份快照在渲染线程 `setParams+render`。实测把「每个滑杆 tick 立即 `nativeCancel`」改为「允许在飞 live 渲染跑完（~90 ms），期间新编辑继续合并，结束后立刻跑最新快照」——原方案在 60 Hz 拖动下会不停取消、拖动过程中一帧都出不来。导出仍独占（claim `Idle→Exporting` 原子切换，pending 非空时不放行）；换图/换源才 `nativeCancel` 在飞 live。UI 参数为乐观更新：`previewParam`（实时参数入队，非实时只改本地）与 `commitParam`（松手/开关：非实时触发重建管线）；引擎回包按 `params` 合并且跳过仍在编辑/在飞的 key，旧回包不会把滑杆拉回。`baseDelta` 增补 `product_defaults=true`（产品语义：曝光补偿作用于成片亮度）并叠加用户 overrides。
  - **持久化**（`EditPrefs.kt`，SharedPreferences `edit_state`）：胶片/相纸、仅偏离默认值的 overrides JSON、最近来源（Photo Picker URI 调 `takePersistableUriPermission` 可跨进程恢复；打不开时自动回退示例场景并提示）、耗时浮层开关；`resetAll` 一键回默认并清空 overrides。`ACTION_VIEW` / Photo Picker 均覆盖。
  - **界面**（`MainActivity.kt` / `EditPanel.kt`）：竖屏改为「头部 + 弹性预览 + 状态区 + 底部 Tab 面板（约 36% 屏高、内部滚动）」；横屏改为左栏整体滚动（头部/状态/完整面板/底部留白 12dp）+ 右栏 `fillMaxHeight` 预览，修掉 M1 底部按钮贴边与保存行间距；预览左上角半透明耗时浮层（tier/尺寸/引擎 ms/总 ms/set ms/模式/fresh|reprint/open ms/序号），可在高级页开关。
  - **真机实测（17 Pro Max / Adreno 840）**：
    - 实时参数（相纸曝光、M 偏移，12MP 源 1280×960）：700 ms 拖动出 8 帧（每次 ~93–105 ms，`set=0 ms`，mode=实时）；示例场景 960×600 为 51–64 ms/帧；拖动过程图片逐帧变化无回跳。
    - 非实时参数：松手后单次渲染 `set=5–13 ms`、`engine 79–101 ms`（setup 缓存命中，管线重建在 live 档几乎无额外开销）；开关（自动曝光、胶片颗粒）即时生效；非实时滑杆拖动期间不发请求。
    - 换片/换纸：`set=51 ms`、总 98 ms，既有 overrides 在换片后保留；连续快点 3 次胶片（160→800→160）合并为 2 次渲染，终态与最后一次点击一致。
    - 持久化：杀进程重启后胶片/相纸/overrides/耗时开关/照片来源（Photo Picker URI）全部恢复，首帧即带 overrides；模拟不可读来源时回落示例场景并显示提示。
    - 参数进入导出：带 `m_filter_shift=0.45` 标准导出 3400×2550（3.63 s + 保存 78 ms），与默认导出相比 R 均值 67.5→64.6、G/B 基本不变，偏移生效。
    - 重置本组/恢复全部默认：overrides 清空、回默认管线渲染；横竖屏切换（未重建 Activity）状态保留；进程 PSS 325 MB（12MP + 多次拖动/导出）稳定。
  - **未实测**：device lost 自动恢复分支（M2 仍未触发）；`preflash_exposure` / `filter_shift_scale` 仅验证控件标记与入队逻辑，未逐一手动拖动；非实时参数「60 Hz 连续拖动」在真机上由松手提交路径覆盖。
  - **说明**：`exposure_compensation_ev` 滑杆范围按 schema 取 −8…+8（计划草稿写 −3…+3），步进 0.05 EV；`print_exposure` 用对数映射（0.05–20 即约 −4.3…+4.3 EV）；`filter_shift_scale` 1–60 线性。

- **M3（已完成，2027-01-02）**：裁剪/旋转/翻转 + A/B 按住对比 + 撤销/重做 + 导出记录页
  - **几何模型**（新增 `Geometry.kt`）：`data class Geometry(cropX/Y/W/H, quarterTurns, flipH, flipV, rotationDeg)`，`engineDelta()` 输出 8 个 `geometry_*` 键；语义严格对齐引擎 `node_geometry` + `spk_geometry_resample_df.comp`：**先裁剪（源图归一化，最小边 0.02）→ quarter turns (0–3) → 水平/垂直翻转 → 绕裁剪框中心旋转（-45..45）**；奇数 turns 交换输出宽高。`sourceToDisplay/displayToSource` 为互逆的裁剪框坐标系换算，`withDisplayAspect`（按显示像素比例居中重定框）、`moveCropRectPx`、`dragCropCornerPx`（四角对角锚定 + 可选比例锁）。旋转 UI 顺时针为正，入引擎取 `-uiDeg`。
  - **裁剪交互**（新增 `CropPanel.kt`）：进入裁剪时引擎渲染「去 crop/rot 的全帧预览」（`previewGeom` + `matchesCropPreview` 判定就绪），Canvas 叠 `CropOverlay`：30dp 角点命中、框内拖动整体移动、按显示像素坐标（`displayPixelRect`/`withDisplayPixelRect`）换算保证 90° 旋转后拖动方向仍正确；暗化 + 三分线 + 白框 + 角点高亮；10 个比例预设（自由/1:1/4:5/3:4/5:4/4:3/3:2/2:3/16:9/9:16）居中重定框；裁剪态内可继续「左转/右转/水平翻/垂直翻」（立即重渲染全帧预览）→ `cropApply()` 一次提交 geometry 并入历史栈，`cropCancel()` 恢复进入前状态。
  - **构图页**（`EditPanel.kt` 新增第 5 个 Tab「构图」）：裁剪… / 左转 90° / 右转 90° / 水平翻转 / 垂直翻转 / 旋转微调滑杆（−45…+45°，0.5° 步进；拖动仅预览、松手提交）；重置构图；状态行显示裁剪比例/旋转角/翻转。
  - **A/B 按住对比**（`Imaging.kt` + `EditorController.setCompare`）：`sourceThumb`（1280 长边未处理源缩略，解码后主线程构建）+ `renderOriginal(thumb, outW, outH, geometry)` 按引擎 resample 的精确逆映射（输出像素 → flips → 逆 turns → 裁剪框归一 → 逆旋转 → 源双线性采样）渲染原片，与当前几何输出逐像素对齐；结果按 `geom|WxH|sourceGen` 缓存，后台线程生成 + 代际号丢弃过期；按钮为按住显示、松手恢复，几何变化时失效。
  - **撤销/重做**（`EditorController.kt`）：`EditState(filmId, paperId, overrides, geometry)` 快照栈（上限 64）；滑杆/手势首次 `beginEdit`、结束 `commitEdit` 合并为一步；切胶片/相纸、裁剪应用、旋转/翻转、旋转微调、重置、恢复默认、重编辑记录均入栈；`applyState` 计算 film/paper/overrides/geometry 的最小 diff 一次性入队 live 渲染；`stepHistory` 在锁内弹栈后立即刷新 `canUndo/canRedo`。新选图清空历史（保留胶片/相纸/参数 overrides，几何重置为恒等）。
  - **导出记录**（`ExportStore.kt` 重写 + 新增 `HistoryScreen.kt`）：导出时把 `{film, paper, overrides, geometry, source_kind/uri/label}` 作为 `state` 写入记录 JSON；`listRecords` 按时间倒序列出（含旧记录兼容，缺 state 用默认），缩略图 320px 存 `filesDir/edits/`；记录页每条显示缩略图/名称/时间/尺寸/档位/胶片·相纸/素材名，支持「重新编辑」（恢复完整状态并重新打开原图或示例场景，`fallbackScene` 失败回退恢复现场）、「分享」「查看」；`deleteRecordFiles` 已备但未接 UI。
  - **持久化**（`EditPrefs.kt`）：geometry JSON 独立存 `edit_state.xml` 的 `geometry` 键；`overrides` 跳过 `geometry_` 前缀；冷启动 `openSource(resetEdits=false)` 在 `nativeOpen` 的 delta 中带上已持久化几何。
  - **真机实测（小米 17 Pro Max / Adreno 840，12MP 4032×3024 与示例场景）**：
    - 构图页：右转 90° 首帧约 250 ms（之后 82–118 ms/次，1280×960 → 960×1280）；geometry 持久化正确。
    - 撤销/重做：右转、裁剪应用、旋转微调、水平翻转、开关翻转、换胶片（Ektar 100）逐级 undo/redo 全部正确（film/overrides/geometry 一起回退/恢复）；**连续 50 次翻转 → 50 次撤销 → 50 次重做全部准确回到完全相同状态**（每步约 0.55 s）；修复了「undo 后重做按钮保持禁用」的 bug（`stepHistory` 未及时 `updateHistoryFlags`）。
    - 裁剪：全帧预览就绪后拖右下角缩放（暗化区/框跟随正确）；1:1 预设居中应用（宽 0.75）；裁剪态内右转 90° overlay 跟随旋转；取消恢复原 geometry 且不产生额外状态变更；横屏裁剪面板 + 预览布局正常。
    - A/B：裁剪 + 翻转状态下按住对比，原片与预览的太阳、色块位置逐像素吻合（仅胶片色彩差异）；裁剪模式下禁用对比；旋转变换下的对比未单独截图核对。
    - 导出：裁剪（+右转 90°、1:1）标准档 `preview 2550×2550`，渲染 1190 ms + 保存 83 ms，1.08 MB；高清档 `full 3024×3024`，渲染 4071 ms + 保存 88 ms，1.78 MB；两档缩小后平均绝对差 0.36/255，尺寸与裁剪一致，成片裁剪区域正确。
    - 导出记录页：5 条记录列表正确；在改片/改参后「重新编辑」恢复 Ektar 100 + `auto_exposure=false` + 裁剪/翻转，重新打开 12MP 原图（`live #1 960×960`）；「分享」「查看」正常拉起系统面板。
    - 冷启动：示例场景存 `quarter_turns=1` 后杀进程重启，`open ... geom={..., quarter_turns:1}`、首帧 `600×960`，几何恢复 ✓；12MP 图重启因 Photo Picker URI 跨进程不可读回退示例场景（M2 已知限制，`takePersistableUriPermission` 对 ACTION_VIEW 的 MediaStore URI 不适用，非 M3 回归）。
    - 内存：50 步入栈后 PSS ≈ 296 MB（峰值 480 MB），无泄漏迹象。
  - **未验证/遗留**：`dragCropCornerPx` 带比例锁的四角拖拽边界未逐一实测；1:1 外的预设（4:5/3:4/16:9 等）与旋转组合未逐个真机验证；带旋转的 A/B 视觉核对；device lost 恢复分支仍未触发；记录删除 UI 未接入。

- **M4（已完成，2027-01-02）**：改名 / 图标 / 许可合规 / release 签名构建
  - **改名与包名**：应用名改由 `res/values/strings.xml` 的 `app_name=印相` 提供；`namespace`/`applicationId` 改为 `app.yinxiang.darkroom`（Kotlin 包目录 `java/app/yinxiang/darkroom/`），debug 变体后缀 `.debug`（可与 release 并存）；`rootProject.name=YinXiang`；导出目录仍为 `Pictures/印相/`。
  - **JNI 解耦**：库名 `libyinxiang_jni.so`（CMake 目标 `yinxiang_jni`、`build_native.sh`、`NativeEngine.loadLibrary` 同步），JNI 源改名 `jni/yinxiang_jni.cpp`，`FindClass("app/yinxiang/darkroom/NativeEngine")`；`llvm-nm -D` 确认只导出 `JNI_OnLoad`，无任何 `Java_*` 符号；R8 规则 `proguard-rules.pro` 保留 `app.yinxiang.darkroom.NativeEngine`（mapping 中未混淆，dex 中 `com/spektralab` 计数 0）。全局 grep 源码/配置/原生库/设备包名，旧包名零残留（仅上游 CMake 目标名与致谢文本保留 SpektraLab 字样）。
  - **图标**：自绘 adaptive icon（`ic_launcher_foreground.xml`：米色相纸框 + 琥珀色太阳 + 青色地平线 + 片边齿孔槽；背景 `#1B1512`；`ic_launcher_monochrome.xml` 单色层支持 Android 13 主题图标；`mipmap-anydpi-v26/` 两个入口 + manifest `icon`/`roundIcon`），系统应用详情页与关于页显示正常。
  - **许可与合规**：根 `LICENSE`（GPL-3.0 全文 35 KB）；`NOTICES.md`（本应用、SpektraLab 上游基准 commit `1aa6f4d`、相对上游修改清单、spektrafilm CC BY-SA 4.0 未修改声明、第三方组件表含 volk MIT / stb MIT / metal-cpp Apache-2.0（未编译）/ Vulkan-Headers / 字体 OFL / AndroidX·Compose·Kotlin Apache-2.0 / LibRaw 未启用、商标声明）；`licenses/` 9 份全文 + 由 Gradle 解析的 64 个运行时组件清单；全部原样打包进 APK `assets/licenses/`（校验 GPL 35149 字节、CC BY-SA 23677 字节）。
  - **关于页**（新增 `AboutScreen.kt`）：入口在「高级 → 关于印相与开源许可…」；显示图标/名称/版本（`PackageManager` 读取 `1.0.0 (1)`）、GPL-3.0-or-later 声明、可点击源码地址 `SOURCE_URL` 与“对应仓库 tag v1.0.0”、无担保声明、致谢与商标、相对上游修改说明、10 项许可全文列表（Dialog 内滚动 + 可选中文本，`assets/licenses/*` 读取）；硬件返回键关闭。
  - **release 构建**：`keytool` 生成自用 4096 位 RSA keystore（`android/keystore/yinxiang-release.jks`，别名 `yinxiang`，有效期 10000 天，证书 SHA-256 `DE:BE:00:94:22:E5:8C:75:63:5E:20:EC:F2:9E:1F:EC:C2:B0:2E:22:CE:07:4B:F6:27:2D:48:1B:AC:A3:F7:B7`）；`keystore.properties` 与 `keystore/`、`dist/`、`upstream/` 等写入 `.gitignore`；release 开 `isMinifyEnabled + isShrinkResources`（R8 + 资源压缩）、`abiFilters` 仅 arm64-v8a/x86_64（剔除依赖带入的 32 位 `.so`）；`build_native.sh` 增加 `llvm-strip --strip-unneeded`（每 ABI 22 MB → 3.2/3.3 MB）；`versionName 1.0.0`、`versionCode 1`。
  - **产物**：`dist/YinXiang-1.0.0-release.apk` = 21,321,468 字节（debug 89.9 MB → release 20.3 MB），SHA-256 `f2b7d7551bddb574896840e86855e7dce6b99e699232a6778539abe1170db9d4`；`apksigner verify` 通过（v2 签名，v1/v3 未启用）；`aapt2 dump badging`：`package=app.yinxiang.darkroom versionCode=1 versionName=1.0.0 minSdk=29 targetSdk=34 application-label=印相`。
  - **真机实测（小米 17 Pro Max，卸载旧包后安装 release）**：
    - 启动：`YinXiang: open 960x600 decode=38–71 ms open=189–299 ms`、`live #1 960×600 engine=180–230 ms`；`adb shell pm list packages` 仅 `app.yinxiang.darkroom`；应用详情页显示新图标与「印相 版本 1.0.0」。
    - 12MP 真图（ACTION_VIEW）：`open 4032×3024 decode=45 ms open=261 ms total=307 ms`，`live #1 1280×960 engine=460 ms` 首帧正常，R8 混淆与 strip 后 JNI 正常。
    - 导出：标准档 `3400×2550 render=3826 ms save=95 ms`，写入 `Pictures/印相/YinXiang_20270102_010313.jpg`（1.43 MB）。
    - 导出记录：条目信息正确；「重新编辑」重开 12MP 原图（`open 4032×3024` + `live #2 960×...`）正常。
    - 关于页：版本/源码链接/README 声明/致谢/修改说明排版正常；GPL 对话框全文可读；点击源码链接弹出 MIUI「印相 想要打开 GitHub，是否允许？」（intent 正确），返回键关闭关于页回到编辑器且 tab 状态保留。
    - 干净安装冒烟：`pm clear` 后启动正常出示例场景首帧。
  - **未验证/遗留**：`SOURCE_URL`（`AboutScreen.kt` 中 `https://github.com/YinXiangApp/YinXiang`）为占位地址，公开分发前必须替换为真实公开仓库并推送 `v1.0.0` tag；release 未在 15 Ultra / MuMu 回归（M5）；未开启 v3 签名与 Play App Signing；旧 debug 包 `com.spektralab.android` 已从测试机卸载，新包名不迁移旧状态；`keystore` 与 `keystore.properties` 需用户离线备份；编译告警（TabRow/Slider deprecated、冗余转换/Elvis、恒真条件）仍在，未阻塞构建。

- **M4 发布补充（2027-01-02，源码公开推送）**：
  - **仓库**：<https://github.com/lingkele/YinXiang>（公开，默认分支 `main`），首个提交 `cc6dfe0`（162 个文件，工作区 24 MB），`a3b25e6` 修正 `gradlew`/`build_native.sh` 可执行位；附注 `v1.0.0` 标签。`git ls-remote` 与 GitHub API 核对：`private=false`、`default_branch=main`、tags=`[v1.0.0]`、根目录含 `.gitattributes/.gitignore/LICENSE/NOTICES.md/README.md/android/docs/licenses`，页面 README 与 GPL-3.0 识别正常。
  - **仓库内容边界**：入库 `android/`（含 `app/src/main/assets/engine` 引擎资源 94 个文件、`jniLibs` 两个 ABI 的已 strip 原生库、`testdata/` 3 张合成测试图、Gradle wrapper）、`licenses/`、`docs/`、`README.md`、`NOTICES.md`、`LICENSE`、`.gitattributes`（文本 LF、`.bat` CRLF、二进制标记）；不入库 `upstream/`、`tools/glslang/`、`dist/`、`android/out/`、`android/build|app/build|.gradle|.kotlin`、`local.properties`、`android/keystore*`、`.workbuddy/`（均已写入 `.gitignore`，README 说明如何获取/生成）。
  - **占位地址落地**：`AboutScreen.kt` 的 `SOURCE_URL` 由 `YinXiangApp/YinXiang` 改为 `https://github.com/lingkele/YinXiang`；README 增补源码仓库/标签说明、上游与 glslang 获取步骤、入/不入库目录说明。
  - **重建 release**：因 `SOURCE_URL` 变更重建 APK：`dist/YinXiang-1.0.0-release.apk` = 21,321,468 字节，SHA-256 `9ec333d4f582fd15d88bf9d6802bc3b322e56c924fa6cc52eff91ef8b7a523e2`，`apksigner verify` 通过（v2），与仓库 `v1.0.0` 标签对应；已验证真机安装后关于页“对应源码”显示新地址且可点击。

- **界面与交互优化（2027-01-02，M4 后追加）**：暗房主题 + 布局/组件/动效整体重构
  - **主题**（新增 `Theme.kt` + `res/values/themes.xml`）：应用切换为暖黑暗房配色（背景 `#100E0C`、表面 `#15120F`、琥珀主色 `#F0B45A`、青色辅助 `#8CC3CC`、暖白文字 `#F2E9DC`），照片预览框近黑 `#0A0908` 让成片色彩更准；清单主题改为 `Theme.YinXiang`（windowBackground/statusBar/navigationBar 均深色 + 浅色系统图标），首帧即暗色无白闪。
  - **通用组件**（新增 `Components.kt`）：`IconAction` 圆形图标按钮（禁用/激活色动画）、`SelectChip` 胶囊芯片（选中/描边色动画 + 品牌色圆点）、`ToolTile` 图标标题工具块（旋转/翻转/裁剪工具栏）、`Tag` 小徽章（实时/推荐/档位/几何状态）、`brandColor`（柯达琥珀 / 富士绿 / CineStill 红 / 黑白灰品牌点）、`tierName`。
  - **图标**：新增 22 个 24dp 矢量图标（`res/drawable/ic_*.xml`：撤销、重做、裁剪、左/右转、自绘水平/垂直镜像、对比、导出、记录、图库、示例场景、返回、关闭、对勾、分享、删除、编辑、查看、信息）。
  - **主界面**（`MainActivity.kt` 重写）：
    - 顶栏：应用图标 + 「印相」+ 副标题（`960×600 · 示例场景`，尺寸在前，长文件名省略不挤掉尺寸）+ 圆形「记录」图标按钮 + 「选择照片」胶囊按钮；调试用的 GPU/schema 行移入耗时浮层。
    - 预览区：18dp 圆角近黑底；裁剪入口为右上角半透明胶囊（含图标）；对比为底部居中胶囊，按住变琥珀色并显示「原片」；渲染 >320ms 才淡入「渲染中」小徽章（滑杆实时拖动不闪烁）；`ui.info` 并入调试浮层；导出进度改为居中卡片（圆角 18dp + 圆头进度条 + 取消导出）。
    - 底部操作区：撤销/重做改圆形图标按钮；「导出到相册」宽带主按钮居中；「示例场景」改图标按钮；导出成功由常驻行改为 8 秒自动消失的提示条（`✓ 已保存 W×H · 档位 · 耗时` + 分享 + 关闭），出现/消失带滑动淡入动画。
    - 面板改为底部 dock（顶部 22dp 圆角 + `surfaceContainerLow`）；竖屏编辑器/裁剪两套布局用 `Crossfade` 切换（头部、底部面板分别 180/220ms）；预览→记录→关于整页切换用 `AnimatedContent` 横向滑动 + 淡入淡出（前进从右滑入、返回从左回退），返回键优先关闭关于/记录/裁剪。
    - 导出选择改为 `ModalBottomSheet`（拖拽把手 + 上滑入场）：两张可选卡片「标准（推荐）· 长边 3400 px · 约 1.5–4 秒」「高清（原图档）· 保留解码分辨率…自动降级」。
  - **编辑面板**（`EditPanel.kt` 重写）：Tab 顺序调整为 **胶片 / 调色 / 效果 / 构图 / 高级**（`PrimaryTabRow`，选中项加粗 + 主色指示条）；切换 Tab 内容用 `AnimatedContent`（方向感知滑入 + 淡入，220ms）；胶片/相纸芯片带品牌色点，标题行显示当前选中名，选中项离屏时 `LazyRow` 自动滚动对齐；「实时」标签改青色 `Tag`；构图页改为 5 个 `ToolTile`（裁剪/左转/右转/水平翻/垂直翻，翻转激活时琥珀高亮）+ 旋转微调滑杆（-0.0° 显示修正为 0.0°）+ 几何状态 `Tag` 行；高级页底部按钮统一圆角 + 图标。
  - **裁剪**（`CropPanel.kt`）：取消/应用移到裁剪态顶栏（左上圆形 ✕、右上琥珀圆形 ✓，中间标题 + 状态提示）；底部只留比例芯片行（10 档）与 4 个旋转/翻转 `ToolTile`；裁剪时预览与 `CropOverlay` 同时内缩 12dp，角点手柄不再被圆角预览框裁掉；裁剪框激活时边框与手柄放大并变琥珀色；裁剪覆盖层淡入。
  - **导出记录**（`HistoryScreen.kt` 重写）：返回改图标按钮 + 标题/条数副标题；卡片式条目（圆角 18dp + 描边）：88dp 缩略图、名称、时间·尺寸、档位 `Tag`（高清用青色）、胶片·相纸、素材名；操作行「重新编辑」主按钮 + 分享/查看圆形图标按钮；右上角新增「移除记录」（`AlertDialog` 确认，说明只删记录与缩略图、相册成片保留，`ExportStore.deleteRecordFiles` 接线，列表项 `animateItem()` 动画）；加载中显示进度圈、空态有图标 + 引导文案；加载/失败提示改 Toast。
  - **关于页**（`AboutScreen.kt`）：返回改图标按钮，许可对话框与表面色适配暗色主题。
  - **真机实测（小米 17 Pro Max，debug 逐项 + release R8 冒烟）**：首屏/构图/调色/高级/裁剪（拖动角点、1:1 预设、裁剪态内右转与水平翻转、取消/应用）/导出底部面板/标准导出（提示条 + 分享）/记录页（列表、移除确认、空态）/关于页/横屏布局（左列工具与预览并排）截图正常（`android/out/ui_01…ui_22_*.png`、`m5_01_release_ui.png`）；撤销/重做图标状态正确（`live #3 960×600 裁剪/旋转`）；按住对比原片胶囊变琥珀色并显示「原片」；横屏自动适配；release 清空数据冷启动 `open 180ms`、首帧 `185ms` 正常。
  - **产物**：`dist/YinXiang-1.0.0-release.apk` = 21,567,424 字节，SHA-256 `0a2d7c686ff7daf5843e9d97a058246453c7132df84567917f548b93329b383f`，`apksigner verify` 通过（v2），`aapt2` 包名/标签/版本不变；README 哈希同步。设备已清理本次测试导出、测试照片、临时脚本与 `pm clear`，release 为干净初始状态；debug 变体已卸载。

## 胶片缩略图按真实成片校准 + 反转片/黑白片渲染修复

- 发现并修复两处成片错误（上游 profile/desktop 策略对照）：
  - **反转片（Ektachrome 100 / Kodachrome 64 / Provia 100F / Velvia 100）** 之前走负片印相链，成片严重红棕；现按 desktop 策略 `scan_film=true` 直接正片扫描成片。新增 `StockRules.kt`：`isReversalFilm`，`baseDelta` 增加 `scan_film`，选片/撤销/重置的状态 delta 均同步 `scan_film`。
  - **黑白胶片（Tri-X 400 / T-Max 100 / Acros II 100 / HP5 Plus 400）** 默认配彩纸 Portra Endura 会染成红棕；现选黑白胶片自动配 ❬Ilford Multigrade IV RC❭，切回彩片时若相纸为黑白纸自动切回 Portra Endura（`pairedPaper`）。
  - 反转片时相纸不参与成像：胶片页相纸行禁用并注明「反转片直接成片，无需相纸」。
- 缩略图色调校准：debug-only `CalibrateActivity`（`app/src/debug/...`）用真实引擎渲染与缩略图同一构图的合成场景（720×540，固定曝光 `auto_exposure=false`，配对相纸），逐片采样天空顶/天空底（渐变线性外推）/太阳/远山/草地，22 款胶片 `STOCK_LOOKS` 全部替换为实测色（如 Portra 400 `#7FB0C8 #D4C7B4 #D4C9AE #827B4A #605A2F`，Velvia 100 `#94B2C5 #D8D0BF #D2D0BF #858651 #606232`，Tri-X `#D7D7D7 #DADADA #DADBDB #979797 #616161`）。校准数据归档 `docs/film-swatch-calibration.json`（联系表 `android/out/ui_44_film_render_sheet.png`）。相纸 9 款缩略图未动。
- 真机验证（小米 17 Pro Max）：debug 与 release 均验证选 Ektachrome 成片正常+相纸禁用提示、选 Tri-X/T-Max 自动切 Multigrade 且黑白成片正常、切回 Portra 400 相纸自动回 Portra Endura；截图 ui_39..ui_44、m5_04..m5_06。
- release 重建：dist/YinXiang-1.0.0-release.apk 21,551,040 字节，SHA-256 8d66a61c1a00dec2bbbbb8007a9c82cb391f577d893b341adf9ee111360e1989（SHA256SUMS.txt / README 已同步），apksigner v2 通过；debug 包已卸载、release 已清数据回默认。

## 9 款相纸缩略图按真实成片校准

- `CalibrateActivity` 新增 `--es mode papers`（`runPapers()`）：同一合成场景 720×540、固定曝光 `auto_exposure=false`、preview 档，逐款相纸渲染并采样天空顶/天空底/太阳/远山/草地；8 款彩纸/影院纸统一用参考胶片 Portra 400，黑白纸 Multigrade IV RC 用 Tri-X 400（与编辑器的黑白片配对规则一致）。
- 交叉验证：Portra 400 + Portra Endura 采样 `#7FB0C8 #D4C7B4 #D4C9AE #827B4A #605A2F`，与胶片校准中 Portra 400 完全一致。
- `StockChip.kt` 9 条 `paper(...)` 全部替换为实测色，例如 Endura Premier `#85C1DC #E1D3C4 #D9D3BD #867D3B #575222`、Supra Endura `#81B1C5 #DAC9AF #D9CCA9 #837B44 #5E5827`、Ultra Endura `#8AB9CD #CFC2BC #CBC2B6 #8A6F35 #5E481D`、Vision 2383 `#86ACBB #DBC3AB #D9C6A6 #827B4A #5A5A2A`、Vision Premier 2393 `#80ABBE #DAC4AD #D8C6A6 #7D7543 #565423`、Multigrade IV RC `#D7D7D7 #DADADA #DADBDB #979797 #616161`。原始数据归档 `docs/paper-swatch-calibration.json`，成片联系表 `android/out/ui_45_paper_render_sheet.png`。
- 真机 560b1a11：debug 与 release 均横滚检查全部 9 张相纸卡片、点选 Vision Premier 2393 后标题与预览更新正常；截图 ui_45..ui_48、m5_07_release_paper.png。
- release 重建：dist/YinXiang-1.0.0-release.apk 21,551,040 字节，SHA-256 b8a33a3392ee6dbc873230664dfdd5ba44f5d50e3b1c0f0f1030fc7cb6b97133（SHA256SUMS.txt / README 已同步），apksigner v2 通过；debug 包已卸载、release 清数据回默认。

## 顶栏去掉副标题

- `MainActivity.kt` 顶栏移除「尺寸 · 素材名」副标题与 `TextOverflow` 未用导入；左侧保留应用图标 +「印相」（weight 1f 垂直居中），右侧仍是记录与「选择照片」。
- 真机 560b1a11 debug/release 验证竖屏与横屏顶栏布局、无副标题残留；截图 ui_49_header_clean.png、ui_50_header_landscape.png、m5_08_release_header_clean.png。
- release 重建：dist/YinXiang-1.0.0-release.apk 21,551,040 字节，SHA-256 19363e1cad414effc433c8d2097931e19f4392f0c23bbf196d4d82880fb59cbd（SHA256SUMS.txt / README 已同步），apksigner v2 通过；debug 包已卸载、release 清数据回默认。

## M5 回归与验收（已完成，2027-01-02；15 Ultra 待补测）

- 详细报告见 `docs/android-m5-acceptance.md`。
- 发布物：`dist/YinXiang-1.0.0-release.apk`（21,551,040 字节，SHA-256 `19363e1c…59cbd`）已发布为 GitHub Release `v1.0.0`（https://github.com/lingkele/YinXiang/releases/tag/v1.0.0 ，含 APK 与 `SHA256SUMS.txt`，GitHub 侧摘要一致）；tag `v1.0.0` 指向 `6ce35c7`。
- 小米 17 Pro Max（`560b1a11`，Android 17 / SM8850）：设备内 `base.apk` SHA-256 与 `dist/` 一致；31 项回归全绿（启动 135 ms + 首帧 234 ms；12MP open 176–189 ms / 首帧 258–261 ms；实时滑杆 10 帧/0.9 s 66–95 ms 每帧；标准导出 3400×2550 2.7–4.0 s；高清 4032×3024 9.4 s、24MP 4608×3072 9.9 s；取消导出在 27% 处生效无产物；A/B、撤销重做 4 步往返、裁剪取消、重置、记录查看/分享/重编辑/移除、关于与 GPL、横屏、Photo Picker URI 跨进程恢复、PNG 输入均通过；PSS 222 MB）。截图 `android/out/m5_10..m5_56`。
- MuMu x86_64 模拟器（Android 15）：`adb install -r` 通过，冷启 664 ms / 首帧 459 ms，默认态与 Tri-X 黑白配对、裁剪 1:1、冷启动恢复、标准 hi-res 导出（示例场景 960×600 74 ms；12MP 3400×2550 仅 228 ms——宿主 GPU）、示例场景高清导出全部通过；测后已卸载并清理。
- 数值一致性抽检（替代桌面参考帧，本机无 MSVC/clang/CMake 无法构建桌面渲染器）：17 Pro Max vs MuMu 同参数导出——示例场景标准档 960×600：平均差 0.057/255、最大 5、PSNR 60.51 dB；12MP 标准档 3400×2550：均值 RGB [64.78,95.00,115.84] vs [64.78,94.99,115.84]、平均差 0.090/255、最大 13、>8/255 为 0%、PSNR 57.32 dB → 跨 GPU/架构数值一致。同机 std vs hires（缩到 3400）：均值一致（≤0.1/255），像素差来自颗粒/光晕按分辨率重算 + 重采样（PSNR 31.39 dB），非漂移。
- 观察项（不阻塞，1.0.1）：导出进度卡显示引擎阶段键（`filming.expose.halation`）未本地化；解码失败文案仅「显示耗时浮层」开启时可见（可由不完整 PNG 触发）；记录「素材」名显示 Photo Picker 降级名（如 `28535.jpg`）；示例场景导出不上采样（960×600→960×600），README 已补「不放大」说明。
- 遗留：小米 15 Ultra（`5e0aef2f`）安装时 MIUI 需手机点「继续安装」，期间设备从 adb 掉线，未完成回归；其 `/sdcard/Download/YinXiang-1.0.0-release.apk`、`/sdcard/Pictures/spk_photo_12mp.jpg`、`/data/local/tmp/yx.apk` 待重连后清理。17 Pro Max 与 MuMu 测后已恢复干净状态（17 Pro Max `pm clear` 保留 release 安装；测试导出/照片/截图临时文件已删）。

## 1.0.1 维护更新（2027-01-02）

- 版本：`versionCode 2` / `versionName 1.0.1`；产物 `dist/YinXiang-1.0.1-release.apk`（21,567,424 字节，SHA-256 `2753c61758959bfd6507a2908e0edd2e1d641be481a51396665036f7b821d9ef`），`apksigner verify` v2 通过（同一签名证书 CN=YinXiang）。
- 改动：
  1. 会话：划掉最近任务或退出后再打开为全新会话；仅系统回收后台后从最近任务恢复才续编（`MainActivity.onCreate` 依 `savedInstanceState` 判定，`EditPrefs.clearSession`）。提交 `4fa0300`。
  2. 导出进度阶段本地化（新增 `ProgressStage.kt`）：`filming.expose.*`→胶片曝光、`filming.develop.*`→胶片显影、`scanning.*`→底片扫描校正、`printing.expose.*`→相纸曝光、`printing.develop.*`→相纸显影、`preprocess.*`→读取/构图/测光；未知键回退「成像中…」。
  3. 预览区直接显示失败原因（`EditorUi.previewError`）：解码失败/会话打开失败/无既有帧时渲染失败，不再只写进调试浮层。
  4. 记录素材名：Photo Picker 返回纯数字降级名（`28535.jpg`、`1000000246.png`）时改用「相册照片」，保留 `openUri` 日志。
- 验证（MuMu 模拟器 `127.0.0.1:16384`，Android 15 / x86_64，先 debug 后 release）：
  - 损坏 PNG → 预览区显示「无法打开这张图片：Input was incomplete.」（`android/out/dbg_101_decode_fail.png`）；
  - 导出中截图可见「正在导出 40% / 胶片显影」「正在导出 100% / 底片扫描校正」（`dbg_101_prog1.png`、`dbg_101_prog2.png`）；
  - 记录页显示「素材：相册照片」（`dbg_101_records.png`）；
  - 冷启动日志 `fresh task: starting a new session`；HOME + `am kill` 后重新进入日志 `task restored by system: keeping last session`，4032×3024 照片与编辑恢复；
  - release 1.0.1 安装后 `versionName=1.0.1 / versionCode=2`，冷启 465 ms，首帧正常。
- 线上：GitHub Release `v1.0.1` 已发布 <https://github.com/lingkele/YinXiang/releases/tag/v1.0.1>（「印相 1.0.1」，附件 `YinXiang-1.0.1-release.apk` 21,567,424 字节与 `SHA256SUMS.txt` 186 字节，GitHub 侧摘要与本地一致）；tag `v1.0.1` 指向 `1f10b37`。

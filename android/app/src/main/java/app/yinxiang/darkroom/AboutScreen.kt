package app.yinxiang.darkroom

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Public source repository shown on the About page for GPL-3.0-or-later compliance.
 * The matching source tag for every release must be pushed to this repository
 * (version 1.0.0 -> tag v1.0.0).
 */
const val SOURCE_URL = "https://github.com/lingkele/YinXiang"

private data class LicenseDoc(
    val id: String,
    val title: String,
    val summary: String,
    val asset: String,
)

private val LICENSE_DOCS = listOf(
    LicenseDoc(
        "gpl",
        "GNU GPL v3.0",
        "本应用与渲染引擎：GPL-3.0-or-later",
        "licenses/GPL-3.0.txt"
    ),
    LicenseDoc(
        "spektrafilm",
        "spektrafilm 配置与 LUT",
        "Andrea Volpato · CC BY-SA 4.0",
        "licenses/SPEKTRAFILM_CC-BY-SA-4.0.txt"
    ),
    LicenseDoc(
        "stb",
        "stb",
        "nothings/stb · MIT / Public Domain（采用 MIT）",
        "licenses/stb-MIT.txt"
    ),
    LicenseDoc(
        "volk",
        "volk",
        "Vulkan meta-loader · MIT",
        "licenses/volk-MIT.txt"
    ),
    LicenseDoc(
        "metal-cpp",
        "metal-cpp",
        "Apple · Apache-2.0（Android 版未编译）",
        "licenses/metal-cpp-Apache-2.0.txt"
    ),
    LicenseDoc(
        "vkheaders",
        "Vulkan-Headers",
        "The Khronos Group · Apache-2.0",
        "licenses/Vulkan-Headers-Apache-2.0.txt"
    ),
    LicenseDoc(
        "ofl-imprint",
        "Imprint / Liberation 字体",
        "SIL Open Font License 1.1",
        "licenses/OFL-Imprint-fonts.txt"
    ),
    LicenseDoc(
        "ofl-dejavu",
        "DejaVu 字体",
        "Bitstream Vera / DejaVu 字体许可",
        "licenses/OFL-DejaVu.txt"
    ),
    LicenseDoc(
        "androidx",
        "AndroidX / Compose / Kotlin 组件清单",
        "Apache-2.0 · 随附组件与版本列表",
        "licenses/androidx-and-kotlin-NOTICES.txt"
    ),
    LicenseDoc(
        "apache",
        "Apache License 2.0",
        "AndroidX / Kotlin / metal-cpp / Vulkan-Headers 通用许可全文",
        "licenses/Apache-2.0.txt"
    ),
)

/** "关于印相" screen: version, license, source code address and full license texts. */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val pkgInfo = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
    }
    val versionName = pkgInfo?.versionName ?: "1.0.0"
    val versionCode = pkgInfo?.longVersionCode ?: 1L
    var openDoc by remember { mutableStateOf<LicenseDoc?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.offset(x = (-8).dp)) {
                Icon(painterResource(R.drawable.ic_back), "返回")
            }
            Text(
                "关于印相",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF1B1512)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = "印相图标",
                        modifier = Modifier.requiredSize(104.dp)
                    )
                }
                Spacer(Modifier.size(12.dp))
                Column {
                    Text("印相", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "版本 $versionName ($versionCode)",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "胶片与相纸模拟 · 暗房印相",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "打开一张照片，选胶片与相纸，按物理过程模拟曝光、显影与放大印相，可调色、裁剪、对比并导出到相册。",
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
            Spacer(Modifier.height(6.dp))

            AboutSection("许可与源码") {
                Text(
                    "本应用以 GNU 通用公共许可证第 3 版或更高版本（GPL-3.0-or-later）发布。你可以依据该许可证自由使用、研究、修改与再分发本程序，并获得对应源代码。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "对应源码：",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    SOURCE_URL,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable {
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)))
                            }.onFailure { Toast.makeText(ctx, "无法打开链接", Toast.LENGTH_SHORT).show() }
                        }
                        .padding(vertical = 2.dp)
                )
                Text(
                    "本版本（$versionName）对应的源码为仓库 tag “v$versionName”。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = { openDoc = LICENSE_DOCS.first() },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                ) { Text("查看 GPL-3.0 许可全文", fontSize = 13.sp) }
                Spacer(Modifier.height(4.dp))
                Text(
                    "本程序按“现状”提供，不附带任何明示或暗示的担保，包括但不限于可销售性与特定用途适用性的担保。完整免责声明见 GPL-3.0 第 15、16 条。",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AboutSection("致谢") {
                Text(
                    "渲染引擎与胶片过程模型基于 SpektraLab（© Hanze Qiu 等，GPL-3.0-or-later）及其上游 spektrafilm（© Andrea Volpato，CC BY-SA 4.0）。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "28 款胶片与相纸配置及放大 LUT 来自 Andrea Volpato 的 spektrafilm（https://github.com/andreavolpato/spektrafilm），以 CC BY-SA 4.0 许可随附，本应用未修改这些数据文件。4 款黑白胶片配置来自 SpektraLab 项目。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "本应用与上述项目不存在隶属或背书关系；“Kodak”“Fujifilm”“Ilford”“CineStill”等名称是其各自所有者的商标，仅用于标明所模拟的胶片或相纸型号。",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AboutSection("相对于上游的修改") {
                Text(
                    "本应用是 SpektraLab 渲染引擎的 Android 移植版本（上游分支 Windows_Linux）：新增 Vulkan/Android 平台构建与 JNI 桥接、Compose 界面、参数面板、裁剪与几何变换、A/B 对比、撤销重做、导出与导出记录；引擎与资源数据未改动。完整修改清单见源码仓库。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            }

            AboutSection("开源许可全文") {
                Text(
                    "以下许可文本随应用完整附带，点击查看。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                LICENSE_DOCS.forEachIndexed { i, doc ->
                    if (i > 0) HorizontalDivider(Modifier.padding(vertical = 2.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { openDoc = doc }
                            .padding(vertical = 6.dp)
                    ) {
                        Text(doc.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            doc.summary,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    val doc = openDoc
    if (doc != null) {
        LicenseDialog(doc = doc, onClose = { openDoc = null })
    }
}

@Composable
private fun AboutSection(title: String, content: @Composable () -> Unit) {
    Spacer(Modifier.height(14.dp))
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold
    )
    Spacer(Modifier.height(4.dp))
    content()
}

@Composable
private fun LicenseDialog(doc: LicenseDoc, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val text by produceState<String?>(initialValue = null, key1 = doc.id) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ctx.assets.open(doc.asset).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull()
        }
    }
    Dialog(onDismissRequest = onClose) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp)
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(doc.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            doc.summary,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onClose) { Text("关闭") }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                val body = text
                if (body == null) {
                    Text("加载中…", fontSize = 12.sp)
                } else {
                    SelectionContainer {
                        Text(
                            body,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(460.dp)
                                .verticalScroll(rememberScrollState())
                        )
                    }
                }
            }
        }
    }
}

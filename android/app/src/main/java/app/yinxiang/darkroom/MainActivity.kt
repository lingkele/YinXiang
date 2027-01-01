package app.yinxiang.darkroom

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class Stock(val id: String, val label: String)

val FILMS = listOf(
    Stock("kodak_portra_160", "Portra 160"),
    Stock("kodak_portra_400", "Portra 400"),
    Stock("kodak_portra_800", "Portra 800"),
    Stock("kodak_ektar_100", "Ektar 100"),
    Stock("kodak_gold_200", "Gold 200"),
    Stock("kodak_ultramax_400", "UltraMax 400"),
    Stock("fujifilm_c200", "Fujifilm C200"),
    Stock("fujifilm_pro_400h", "Pro 400H"),
    Stock("fujifilm_xtra_400", "X-Tra 400"),
    Stock("kodak_ektachrome_100", "Ektachrome 100"),
    Stock("kodak_kodachrome_64", "Kodachrome 64"),
    Stock("fujifilm_provia_100f", "Provia 100F"),
    Stock("fujifilm_velvia_100", "Velvia 100"),
    Stock("kodak_vision3_50d", "Vision3 50D"),
    Stock("kodak_vision3_200t", "Vision3 200T"),
    Stock("kodak_vision3_250d", "Vision3 250D"),
    Stock("kodak_vision3_500t", "Vision3 500T"),
    Stock("cinestill_800t", "CineStill 800T"),
    Stock("kodak_tri_x_400", "Tri-X 400"),
    Stock("kodak_tmax_100", "T-Max 100"),
    Stock("fujifilm_neopan_acros_100_ii", "Acros II 100"),
    Stock("ilford_hp5_plus_400", "HP5 Plus 400"),
)

val PAPERS = listOf(
    Stock("kodak_endura_premier", "Endura Premier"),
    Stock("kodak_portra_endura", "Portra Endura"),
    Stock("kodak_supra_endura", "Supra Endura"),
    Stock("kodak_ultra_endura", "Ultra Endura"),
    Stock("kodak_ektacolor_edge", "Ektacolor Edge"),
    Stock("fujifilm_crystal_archive_typeii", "Crystal Archive II"),
    Stock("kodak_2383", "Vision 2383"),
    Stock("kodak_2393", "Vision Premier 2393"),
    Stock("ilford_multigrade_iv_rc", "Multigrade IV RC"),
)

class MainActivity : ComponentActivity() {
    private lateinit var controller: EditorController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = EditorController(applicationContext)
        controller.start()
        setContent { MaterialTheme { App(controller) } }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val data = intent.data ?: return
        controller.openUri(data)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) controller.release()
    }
}

private fun shareExport(ctx: Context, exp: ExportResult) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, exp.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { ctx.startActivity(Intent.createChooser(send, "分享成片")) }
}

@Composable
private fun App(controller: EditorController) {
    val ctx = LocalContext.current
    val ui by controller.ui.collectAsState()
    var showExport by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var cropAspectLabel by remember { mutableStateOf("自由") }
    val cropAspect: Double? = CROP_ASPECTS.firstOrNull { it.first == cropAspectLabel }?.second
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) controller.openUri(uri)
    }
    val config = LocalConfiguration.current
    val landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
    val idle = ui.phase == Phase.Idle
    val stockEnabled = (ui.phase == Phase.Idle || ui.phase == Phase.Rendering) && !ui.cropMode
    val bmp = ui.preview
    val cropReady = ui.cropMode && bmp != null && ui.previewGeom?.matchesCropPreview(ui.cropDraft) == true
    val compareShown = ui.compareActive && ui.originalBmp != null && !ui.cropMode
    val canCompare by rememberUpdatedState(
        !ui.cropMode && bmp != null && (ui.phase == Phase.Idle || ui.phase == Phase.Rendering)
    )

    LaunchedEffect(ui.cropMode) {
        if (!ui.cropMode) cropAspectLabel = "自由"
    }
    BackHandler(enabled = showAbout) { showAbout = false }
    BackHandler(enabled = showHistory) { showHistory = false }
    BackHandler(enabled = ui.cropMode && !showHistory && !showAbout) { controller.cropCancel() }

    val header: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("印相", style = MaterialTheme.typography.titleLarge)
                Text(
                    "素材：${ui.sourceLabel}${ui.sourceDims}",
                    fontSize = 11.sp,
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(
                onClick = { showHistory = true },
                enabled = !ui.cropMode && (ui.phase == Phase.Idle || ui.phase == Phase.Rendering),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) { Text("记录", fontSize = 13.sp) }
            OutlinedButton(
                onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                enabled = !ui.cropMode && (ui.phase == Phase.Idle || ui.phase == Phase.Rendering),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) { Text("选择照片") }
        }
        Text(
            ui.engine,
            fontSize = 10.sp,
            maxLines = 1,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    val preview: @Composable (Modifier) -> Unit = { m ->
        Box(
            m.clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            val shown = if (compareShown) ui.originalBmp else bmp
            if (shown != null) {
                Image(
                    bitmap = shown.asImageBitmap(),
                    contentDescription = if (compareShown) "原片" else "冲印预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (cropReady && bmp != null) {
                CropOverlay(
                    geom = ui.cropDraft,
                    imgW = bmp.width,
                    imgH = bmp.height,
                    aspect = cropAspect,
                    onRect = { controller.cropSetRect(it) },
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (ui.phase == Phase.Starting || ui.phase == Phase.Opening ||
                (ui.phase == Phase.Rendering && bmp == null)
            ) {
                Text(
                    when (ui.phase) {
                        Phase.Opening -> "解码中…"
                        else -> "渲染中…"
                    },
                    fontSize = 12.sp
                )
            }
            if (!ui.cropMode && bmp != null) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = if (ui.phase == Phase.Idle) 0.58f else 0.3f))
                        .clickable(enabled = ui.phase == Phase.Idle) { controller.enterCrop() }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text("裁剪", color = Color.White, fontSize = 12.sp)
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = if (ui.compareActive) 0.78f else 0.55f))
                        .pointerInput(Unit) {
                            detectTapGestures(onPress = {
                                if (!canCompare) return@detectTapGestures
                                controller.setCompare(true)
                                try {
                                    tryAwaitRelease()
                                } finally {
                                    controller.setCompare(false)
                                }
                            })
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        when {
                            !ui.compareActive -> "按住对比原片"
                            ui.originalBmp == null -> "原片生成中…"
                            else -> "原片"
                        },
                        color = Color.White,
                        fontSize = 12.sp
                    )
                }
            }
            if (ui.showDebug && ui.debug.isNotEmpty()) {
                Text(
                    ui.debug,
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
            if (ui.phase == Phase.Exporting) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "正在导出 ${(ui.progress * 100).toInt()}%",
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { ui.progress },
                        modifier = Modifier.fillMaxWidth(0.8f)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        ui.progressStage,
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    TextButton(onClick = { controller.cancelExport() }) { Text("取消") }
                }
            }
        }
    }

    val footer: @Composable () -> Unit = {
        if (!ui.cropMode) {
            Text(ui.info, fontSize = 11.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (ui.notice.isNotEmpty()) {
                Text(ui.notice, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { controller.undo() },
                    enabled = ui.canUndo && stockEnabled && ui.phase != Phase.Exporting,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) { Text("撤销", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { controller.redo() },
                    enabled = ui.canRedo && stockEnabled && ui.phase != Phase.Exporting,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) { Text("重做", fontSize = 12.sp) }
                Button(
                    onClick = { showExport = true },
                    enabled = idle && bmp != null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) { Text("导出到相册", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { controller.openScene() },
                    enabled = stockEnabled,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) { Text("示例场景", fontSize = 12.sp) }
            }
            val exp = ui.lastExport
            if (exp != null) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "已保存 ${exp.width}×${exp.height} · ${exp.tier} · ${"%.1f".format(exp.elapsedMs / 1000.0)} s",
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { shareExport(ctx, exp) }) { Text("分享") }
                }
            }
        }
    }

    val cropPanel: @Composable () -> Unit = {
        CropPanel(
            ui = ui,
            aspectLabel = cropAspectLabel,
            onAspect = { label, ratio ->
                cropAspectLabel = label
                controller.cropSetAspect(ratio)
            },
            onRotate = { controller.cropRotate(it) },
            onFlipH = { controller.cropFlip(true) },
            onFlipV = { controller.cropFlip(false) },
            onCancel = { controller.cropCancel() },
            onApply = { controller.cropApply() },
        )
    }

    val panel: @Composable (Modifier, Boolean) -> Unit = { m, scroll ->
        EditPanel(
            ui = ui,
            tab = tab,
            onTab = { tab = it },
            onFilm = { controller.selectFilm(it) },
            onPaper = { controller.selectPaper(it) },
            onPreview = { n, v -> controller.previewParam(n, v) },
            onCommit = { n, v -> controller.commitParam(n, v) },
            onBeginEdit = { controller.beginEdit() },
            onResetGroup = { controller.resetParams(it) },
            onResetAll = { controller.resetAll() },
            onToggleDebug = { controller.setShowDebug(it) },
            onCrop = { controller.enterCrop() },
            onRotateQuarter = { controller.rotateQuarter(it) },
            onFlipH = { controller.toggleFlip(true) },
            onFlipV = { controller.toggleFlip(false) },
            onStraightenBegin = { controller.beginEdit() },
            onStraightenPreview = { controller.previewStraighten(it) },
            onStraightenCommit = { controller.commitStraighten(it) },
            onResetGeometry = { controller.resetGeometry() },
            onAbout = { showAbout = true },
            modifier = m,
            scrollable = scroll,
        )
    }

    if (showExport) {
        AlertDialog(
            onDismissRequest = { showExport = false },
            title = { Text("导出到相册") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("标准：长边 3400 px，约 1.5–4 s，适合分享。", fontSize = 13.sp)
                    Button(
                        onClick = {
                            showExport = false
                            controller.export("preview")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("标准导出（3400 px）") }
                    Text(
                        "高清：保留解码分辨率（源图长边上限 4608 px / 1600 万像素），耗时较长，个别情况下会自动降级。",
                        fontSize = 13.sp
                    )
                    OutlinedButton(
                        onClick = {
                            showExport = false
                            controller.export("full")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("高清导出（原图档）") }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExport = false }) { Text("取消") }
            }
        )
    }

    Surface(Modifier.fillMaxSize()) {
        if (showAbout) {
            AboutScreen(onBack = { showAbout = false })
        } else if (showHistory) {
            HistoryScreen(
                onBack = { showHistory = false },
                onReedit = { rec ->
                    showHistory = false
                    controller.reopenRecord(rec)
                },
            )
        } else if (landscape) {
            // Landscape: controls on the left (scrolls as one column), preview fills the right.
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(12.dp)
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(end = 4.dp)
                ) {
                    header()
                    Spacer(Modifier.height(6.dp))
                    if (ui.cropMode) {
                        cropPanel()
                    } else {
                        footer()
                        Spacer(Modifier.height(8.dp))
                        panel(Modifier.fillMaxWidth(), false)
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Spacer(Modifier.width(12.dp))
                preview(
                    Modifier
                        .weight(1.2f)
                        .fillMaxHeight()
                )
            }
        } else {
            // Portrait: preview on top, compact status, tabbed panel docked at the bottom.
            val panelHeight = (config.screenHeightDp * 0.36f).coerceIn(220f, 340f).dp
            Column(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, top = 10.dp)
                ) {
                    header()
                }
                Spacer(Modifier.height(4.dp))
                preview(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 12.dp)
                )
                if (ui.cropMode) {
                    cropPanel()
                } else {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        footer()
                    }
                    panel(
                        Modifier
                            .fillMaxWidth()
                            .height(panelHeight),
                        true
                    )
                }
            }
        }
    }
}

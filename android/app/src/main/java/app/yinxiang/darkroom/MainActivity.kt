package app.yinxiang.darkroom

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

data class Stock(val id: String, val label: String, val meta: String)

val FILMS = listOf(
    Stock("kodak_portra_160", "Portra 160", "彩负 · 低饱和柔肤"),
    Stock("kodak_portra_400", "Portra 400", "彩负 · 暖调人像"),
    Stock("kodak_portra_800", "Portra 800", "彩负 · 暖调夜景"),
    Stock("kodak_ektar_100", "Ektar 100", "彩负 · 鲜艳高饱和"),
    Stock("kodak_gold_200", "Gold 200", "彩负 · 复古暖金"),
    Stock("kodak_ultramax_400", "UltraMax 400", "彩负 · 均衡鲜明"),
    Stock("fujifilm_c200", "Fujifilm C200", "彩负 · 清冷青绿"),
    Stock("fujifilm_pro_400h", "Pro 400H", "彩负 · 空气感淡彩"),
    Stock("fujifilm_xtra_400", "X-Tra 400", "彩负 · 日常清透"),
    Stock("kodak_ektachrome_100", "Ektachrome 100", "反转 · 清透冷蓝"),
    Stock("kodak_kodachrome_64", "Kodachrome 64", "反转 · 浓郁红调"),
    Stock("fujifilm_provia_100f", "Provia 100F", "反转 · 中性准确"),
    Stock("fujifilm_velvia_100", "Velvia 100", "反转 · 极致饱和"),
    Stock("kodak_vision3_50d", "Vision3 50D", "电影 · 日光细腻"),
    Stock("kodak_vision3_200t", "Vision3 200T", "电影 · 钨丝偏青"),
    Stock("kodak_vision3_250d", "Vision3 250D", "电影 · 自然日光"),
    Stock("kodak_vision3_500t", "Vision3 500T", "电影 · 青橙夜色"),
    Stock("cinestill_800t", "CineStill 800T", "电影 · 霓虹红晕"),
    Stock("kodak_tri_x_400", "Tri-X 400", "黑白 · 粗颗粒高反差"),
    Stock("kodak_tmax_100", "T-Max 100", "黑白 · 细腻干净"),
    Stock("fujifilm_neopan_acros_100_ii", "Acros II 100", "黑白 · 深黑顺滑"),
    Stock("ilford_hp5_plus_400", "HP5 Plus 400", "黑白 · 经典纪实"),
)

val PAPERS = listOf(
    Stock("kodak_endura_premier", "Endura Premier", "相纸 · 专业中性"),
    Stock("kodak_portra_endura", "Portra Endura", "相纸 · 暖肤柔和"),
    Stock("kodak_supra_endura", "Supra Endura", "相纸 · 浓郁饱和"),
    Stock("kodak_ultra_endura", "Ultra Endura", "相纸 · 鲜亮明快"),
    Stock("kodak_ektacolor_edge", "Ektacolor Edge", "相纸 · 均衡中性"),
    Stock("fujifilm_crystal_archive_typeii", "Crystal Archive II", "相纸 · 洁净清透"),
    Stock("kodak_2383", "Vision 2383", "影院 · 暖调胶片"),
    Stock("kodak_2393", "Vision Premier 2393", "影院 · 高对比浓郁"),
    Stock("ilford_multigrade_iv_rc", "Multigrade IV RC", "黑白 · 经典黑白相纸"),
)

class MainActivity : ComponentActivity() {
    private lateinit var controller: EditorController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A null savedInstanceState means a brand-new task: the old one was
        // swiped away from recents (or the app was exited / force-stopped), so
        // the previous session is over and we start clean. A non-null bundle
        // only arrives when the system recreated the activity from a task that
        // is still alive (process reclaimed in background), so that case keeps
        // the last session. Note rotation does not recreate this activity
        // (configChanges in the manifest).
        if (savedInstanceState == null) {
            EditPrefs(applicationContext).clearSession()
            Log.i(TAG, "fresh task: starting a new session")
        } else {
            Log.i(TAG, "task restored by system: keeping last session")
        }
        controller = EditorController(applicationContext)
        controller.start()
        setContent { YinXiangTheme { App(controller) } }
        handleIntent(intent)
    }

    companion object {
        private const val TAG = "YinXiang"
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

private enum class Screen { Editor, History, About }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(controller: EditorController) {
    val ctx = LocalContext.current
    val ui by controller.ui.collectAsState()
    var screen by remember { mutableStateOf(Screen.Editor) }
    var showExport by remember { mutableStateOf(false) }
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

    // Saved-export toast row: appears when a new export lands, auto-hides after 8 s.
    var savedVisible by remember { mutableStateOf(false) }
    LaunchedEffect(ui.lastExport) {
        if (ui.lastExport != null) {
            savedVisible = true
            delay(8000)
            savedVisible = false
        }
    }
    // Show the "rendering" badge only when a live render takes noticeably long,
    // so dragging a slider does not make a chip flicker on every frame.
    var slowRender by remember { mutableStateOf(false) }
    LaunchedEffect(ui.phase, bmp) {
        if (ui.phase == Phase.Rendering && bmp != null) {
            delay(320)
            slowRender = true
        } else {
            slowRender = false
        }
    }

    BackHandler(enabled = screen != Screen.Editor) { screen = Screen.Editor }
    BackHandler(enabled = screen == Screen.Editor && ui.cropMode) { controller.cropCancel() }

    // ---- header (normal / crop) -------------------------------------------------

    val appLogo: @Composable () -> Unit = {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF1B1512)),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.requiredSize(56.dp),
            )
        }
    }

    val header: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            appLogo()
            Spacer(Modifier.width(10.dp))
            Text(
                "印相",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            IconAction(
                icon = painterResource(R.drawable.ic_history),
                contentDescription = "导出记录",
                onClick = { screen = Screen.History },
                enabled = !ui.cropMode && (ui.phase == Phase.Idle || ui.phase == Phase.Rendering),
                size = 38.dp,
                iconSize = 18.dp,
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                enabled = !ui.cropMode && (ui.phase == Phase.Idle || ui.phase == Phase.Rendering),
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.height(36.dp),
            ) {
                Icon(painterResource(R.drawable.ic_photo_library), null, Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text("选择照片", fontSize = 12.sp)
            }
        }
    }

    val cropHeader: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconAction(
                icon = painterResource(R.drawable.ic_close),
                contentDescription = "取消裁剪",
                onClick = { controller.cropCancel() },
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "调整裁剪",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (cropReady) "拖动角点缩放 · 框内移动 · 可选比例" else "准备全帧预览…",
                    fontSize = 11.sp,
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable { controller.cropApply() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = "应用裁剪",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }

    // ---- preview ----------------------------------------------------------------

    val preview: @Composable (Modifier) -> Unit = { m ->
        Box(
            m
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF0A0908)),
            contentAlignment = Alignment.Center,
        ) {
            val shown = if (compareShown) ui.originalBmp else bmp
            if (shown != null) {
                Image(
                    bitmap = shown.asImageBitmap(),
                    contentDescription = if (compareShown) "原片" else "冲印预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(if (cropReady) 12.dp else 0.dp),
                )
            }
            if (bmp == null && (
                    ui.phase == Phase.Starting || ui.phase == Phase.Opening || ui.phase == Phase.Rendering
                    )
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.5.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (ui.phase == Phase.Opening) "解码中…" else "渲染中…",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (bmp == null && ui.previewError.isNotEmpty() &&
                (ui.phase == Phase.Idle || ui.phase == Phase.Failed)
            ) {
                Text(
                    ui.previewError,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = Color.White.copy(alpha = 0.86f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .padding(horizontal = 28.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            AnimatedVisibility(
                visible = cropReady && bmp != null,
                enter = fadeIn(tween(220)),
                exit = fadeOut(tween(140)),
            ) {
                if (bmp != null) {
                    CropOverlay(
                        geom = ui.cropDraft,
                        imgW = bmp.width,
                        imgH = bmp.height,
                        aspect = cropAspect,
                        onRect = { controller.cropSetRect(it) },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp),
                    )
                }
            }
            // Slow-render badge (only after ~320 ms of continuous rendering).
            AnimatedVisibility(
                visible = slowRender && !ui.cropMode,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(150)),
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
            ) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(11.dp),
                        strokeWidth = 1.5.dp,
                        color = Color.White,
                    )
                    Spacer(Modifier.width(5.dp))
                    Text("渲染中", color = Color.White, fontSize = 10.sp)
                }
            }
            if (!ui.cropMode && bmp != null) {
                val cropEnabled = ui.phase == Phase.Idle
                Surface(
                    onClick = { controller.enterCrop() },
                    enabled = cropEnabled,
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = if (cropEnabled) 0.55f else 0.28f),
                    contentColor = Color.White,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ic_crop), null, Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("裁剪", fontSize = 12.sp)
                    }
                }
                val compareBg by animateColorAsState(
                    if (ui.compareActive) MaterialTheme.colorScheme.primary
                    else Color.Black.copy(alpha = 0.55f),
                    label = "compareBg",
                )
                val compareFg by animateColorAsState(
                    if (ui.compareActive) MaterialTheme.colorScheme.onPrimary else Color.White,
                    label = "compareFg",
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = compareBg,
                    contentColor = compareFg,
                    border = if (ui.compareActive) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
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
                        },
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ic_compare), null, Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                !ui.compareActive -> "按住对比原片"
                                ui.originalBmp == null -> "原片生成中…"
                                else -> "原片"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
            if (ui.showDebug && (ui.debug.isNotEmpty() || ui.info.isNotEmpty())) {
                Text(
                    listOf(ui.debug, ui.info).filter { it.isNotEmpty() }.joinToString("\n"),
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .padding(top = if (slowRender && !ui.cropMode) 28.dp else 0.dp)
                        .widthIn(max = 300.dp)
                        .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
            if (ui.phase == Phase.Exporting) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.62f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 3.dp,
                        modifier = Modifier.widthIn(max = 280.dp),
                    ) {
                        Column(
                            Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                "正在导出 ${(ui.progress * 100).toInt()}%",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { ui.progress },
                                modifier = Modifier.fillMaxWidth(),
                                strokeCap = StrokeCap.Round,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                ui.progressStage.ifEmpty { "处理中…" },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(4.dp))
                            TextButton(onClick = { controller.cancelExport() }) { Text("取消导出") }
                        }
                    }
                }
            }
        }
    }

    // ---- footer (transport row + saved toast) ------------------------------------

    val footer: @Composable () -> Unit = {
        if (!ui.cropMode) {
            AnimatedVisibility(visible = ui.notice.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                ) {
                    Text(
                        ui.notice,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconAction(
                    icon = painterResource(R.drawable.ic_undo),
                    contentDescription = "撤销",
                    onClick = { controller.undo() },
                    enabled = ui.canUndo && stockEnabled && ui.phase != Phase.Exporting,
                )
                IconAction(
                    icon = painterResource(R.drawable.ic_redo),
                    contentDescription = "重做",
                    onClick = { controller.redo() },
                    enabled = ui.canRedo && stockEnabled && ui.phase != Phase.Exporting,
                )
                Button(
                    onClick = { showExport = true },
                    enabled = idle && bmp != null,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.weight(1f).height(44.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_export), null, Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("导出到相册", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                IconAction(
                    icon = painterResource(R.drawable.ic_landscape),
                    contentDescription = "载入示例场景",
                    onClick = { controller.openScene() },
                    enabled = stockEnabled,
                )
            }
            AnimatedVisibility(visible = savedVisible && ui.lastExport != null) {
                val exp = ui.lastExport
                if (exp != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) {
                        Row(
                            Modifier.padding(start = 12.dp, end = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(R.drawable.ic_check), null, Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "已保存 ${exp.width}×${exp.height} · ${tierName(exp.tier)} · ${"%.1f".format(exp.elapsedMs / 1000.0)} s",
                                fontSize = 12.sp,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = { shareExport(ctx, exp) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp),
                            ) { Text("分享", fontSize = 12.sp) }
                            IconButton(
                                onClick = { savedVisible = false },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(painterResource(R.drawable.ic_close), "关闭", Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- crop panel -------------------------------------------------------------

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
            onAbout = { screen = Screen.About },
            modifier = m,
            scrollable = scroll,
        )
    }

    // ---- editor layout ----------------------------------------------------------

    val editor: @Composable () -> Unit = {
        if (landscape) {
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
                    Crossfade(targetState = ui.cropMode, animationSpec = tween(180), label = "headerL") { crop ->
                        if (crop) cropHeader() else header()
                    }
                    Spacer(Modifier.height(8.dp))
                    if (ui.cropMode) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) { cropPanel() }
                    } else {
                        Column(Modifier.fillMaxWidth()) { footer() }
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
            val panelHeight = (config.screenHeightDp * 0.38f).coerceIn(236f, 360f).dp
            Column(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, top = 10.dp)
                ) {
                    Crossfade(targetState = ui.cropMode, animationSpec = tween(180), label = "headerP") { crop ->
                        if (crop) cropHeader() else header()
                    }
                }
                Spacer(Modifier.height(6.dp))
                preview(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 12.dp)
                )
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Crossfade(targetState = ui.cropMode, animationSpec = tween(220), label = "bottom") { crop ->
                        if (crop) {
                            cropPanel()
                        } else {
                            Column(Modifier.fillMaxWidth()) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) { footer() }
                                panel(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(panelHeight),
                                    true,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- export bottom sheet ----------------------------------------------------

    if (showExport) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showExport = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text(
                    "导出到相册",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "选择导出尺寸，成片保存到相册「印相」文件夹。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
                )
                ExportOption(
                    icon = painterResource(R.drawable.ic_export),
                    title = "标准",
                    badge = "推荐",
                    desc = "长边 3400 px · 约 1.5–4 秒 · 适合分享与日常保存",
                    onClick = {
                        showExport = false
                        controller.export("preview")
                    },
                )
                Spacer(Modifier.height(10.dp))
                ExportOption(
                    icon = painterResource(R.drawable.ic_photo_library),
                    title = "高清",
                    badge = "原图档",
                    desc = "保留解码分辨率（长边上限 4608 px / 1600 万像素）· 耗时较长，个别情况自动降级",
                    onClick = {
                        showExport = false
                        controller.export("full")
                    },
                )
            }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                if (forward) {
                    (slideInHorizontally(tween(260)) { it } + fadeIn(tween(200))) togetherWith
                        (slideOutHorizontally(tween(200)) { -it / 4 } + fadeOut(tween(140)))
                } else {
                    (slideInHorizontally(tween(240)) { -it / 4 } + fadeIn(tween(200))) togetherWith
                        (slideOutHorizontally(tween(220)) { it } + fadeOut(tween(140)))
                }
            },
            label = "screen",
            modifier = Modifier.fillMaxSize(),
        ) { s ->
            when (s) {
                Screen.About -> AboutScreen(onBack = { screen = Screen.Editor })
                Screen.History -> HistoryScreen(
                    onBack = { screen = Screen.Editor },
                    onReedit = { rec ->
                        screen = Screen.Editor
                        controller.reopenRecord(rec)
                    },
                )
                Screen.Editor -> editor()
            }
        }
    }
}

@Composable
private fun ExportOption(
    icon: androidx.compose.ui.graphics.painter.Painter,
    title: String,
    badge: String,
    desc: String,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainerHighest,
        contentColor = cs.onSurface,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(cs.primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = cs.primary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(6.dp))
                    Tag(badge)
                }
                Text(
                    desc,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

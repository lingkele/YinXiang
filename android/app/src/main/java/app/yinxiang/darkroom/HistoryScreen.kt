package app.yinxiang.darkroom

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "导出记录" screen: local records of exports with view / share / re-edit / remove. */
@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    onReedit: (ExportStore.ExportRecord) -> Unit,
) {
    val ctx = LocalContext.current
    var records by remember { mutableStateOf<List<ExportStore.ExportRecord>?>(null) }
    var pendingDelete by remember { mutableStateOf<ExportStore.ExportRecord?>(null) }
    LaunchedEffect(Unit) {
        records = withContext(Dispatchers.IO) { ExportStore.listRecords(ctx) }
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_back), "返回")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "导出记录",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    records?.let { "共 ${it.size} 条 · 可回看、分享或恢复当时的编辑" } ?: "加载中…",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        val list = records
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            list.isEmpty() -> Box(
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        painterResource(R.drawable.ic_history),
                        null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(46.dp),
                    )
                    Spacer(Modifier.height(14.dp))
                    Text("还没有导出记录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "在编辑页点「导出到相册」，成片会出现在这里，可回看、分享，或恢复当时的编辑继续调整。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(list, key = { it.id }) { rec ->
                    HistoryItem(
                        rec = rec,
                        onReedit = { onReedit(rec) },
                        onShare = {
                            runCatching {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/jpeg"
                                    putExtra(Intent.EXTRA_STREAM, Uri.parse(rec.outputUri))
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                ctx.startActivity(Intent.createChooser(send, "分享成片"))
                            }.onFailure {
                                Toast.makeText(ctx, "无法分享", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onView = {
                            runCatching {
                                val view = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(rec.outputUri), "image/jpeg")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                ctx.startActivity(view)
                            }.onFailure {
                                Toast.makeText(ctx, "无法打开，照片可能已被删除", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onDelete = { pendingDelete = rec },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
    val pd = pendingDelete
    if (pd != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("移除这条导出记录？") },
            text = {
                Text(
                    "只会移除记录与缩略图，相册「印相」文件夹里的成片会保留。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        records = records?.filterNot { it.id == pd.id }
                        runCatching { ExportStore.deleteRecordFiles(ctx, pd) }
                    }
                ) { Text("移除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun HistoryItem(
    rec: ExportStore.ExportRecord,
    onReedit: () -> Unit,
    onShare: () -> Unit,
    onView: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val thumbState = produceState<Bitmap?>(initialValue = null, key1 = rec.id) {
        value = withContext(Dispatchers.IO) {
            rec.thumbFile?.let { f -> runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull() }
        }
    }
    val thumb = thumbState.value
    val time = remember(rec.createdMs) {
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(rec.createdMs))
    }
    val filmLabel = FILMS.firstOrNull { it.id == rec.film }?.label ?: rec.film
    val paperLabel = PAPERS.firstOrNull { it.id == rec.paper }?.label ?: rec.paper
    val tierLabel = tierName(rec.tier)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(cs.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb.asImageBitmap(),
                        contentDescription = "导出缩略图",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        painterResource(R.drawable.ic_photo_library),
                        null,
                        tint = cs.outline,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        rec.name.ifEmpty { rec.id },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_delete),
                            "移除记录",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Text(
                    "$time · ${rec.width}×${rec.height}",
                    fontSize = 11.sp,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 3.dp),
                ) {
                    Tag(tierLabel, color = if (rec.tier == "full") cs.secondary else cs.primary)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "$filmLabel · $paperLabel",
                        fontSize = 11.sp,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (rec.sourceLabel.isNotEmpty()) {
                    Text(
                        "素材：${rec.sourceLabel}",
                        fontSize = 11.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = onReedit,
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_edit), null, Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("重新编辑", fontSize = 12.sp)
                    }
                    IconAction(
                        icon = painterResource(R.drawable.ic_share),
                        contentDescription = "分享",
                        onClick = onShare,
                        size = 32.dp,
                        iconSize = 15.dp,
                    )
                    IconAction(
                        icon = painterResource(R.drawable.ic_open),
                        contentDescription = "查看",
                        onClick = onView,
                        size = 32.dp,
                        iconSize = 15.dp,
                    )
                }
            }
        }
    }
}

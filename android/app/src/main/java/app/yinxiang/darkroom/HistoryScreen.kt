package app.yinxiang.darkroom

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "导出记录" screen: local records of exports with view / share / re-edit. */
@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    onReedit: (ExportStore.ExportRecord) -> Unit,
) {
    val ctx = LocalContext.current
    var records by remember { mutableStateOf<List<ExportStore.ExportRecord>?>(null) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        records = withContext(Dispatchers.IO) { ExportStore.listRecords(ctx) }
    }
    Column(
        Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = onBack,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) { Text("返回") }
            Text(
                "导出记录",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            if (message.isNotEmpty()) {
                Text(message, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
            }
        }
        Spacer(Modifier.height(4.dp))
        val list = records
        when {
            list == null -> Text(
                "加载中…",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            list.isEmpty() -> Text(
                "还没有导出过成片。在编辑页点「导出到相册」后会出现在这里，可回看、分享或恢复当时的编辑继续调整。",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            else -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(list, key = { it.id }) { rec ->
                    HistoryItem(
                        rec = rec,
                        onReedit = { onReedit(rec) },
                        onMessage = { message = it },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryItem(
    rec: ExportStore.ExportRecord,
    onReedit: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val ctx = LocalContext.current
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
    val tierLabel = when (rec.tier) {
        "preview" -> "标准"
        "full" -> "高清"
        else -> rec.tier
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(8.dp)
    ) {
        Box(
            Modifier
                .size(76.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (thumb != null) {
                Image(
                    bitmap = thumb.asImageBitmap(),
                    contentDescription = "导出缩略图",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text("无缩略图", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                rec.name.ifEmpty { rec.id },
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Text(
                "$time · ${rec.width}×${rec.height} · $tierLabel",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                "$filmLabel · $paperLabel" + (if (rec.sourceLabel.isNotEmpty()) " · ${rec.sourceLabel}" else ""),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onReedit,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                ) { Text("重新编辑", fontSize = 12.sp) }
                TextButton(
                    onClick = {
                        runCatching {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "image/jpeg"
                                putExtra(Intent.EXTRA_STREAM, Uri.parse(rec.outputUri))
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(send, "分享成片"))
                        }.onFailure { onMessage("无法分享") }
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                ) { Text("分享", fontSize = 12.sp) }
                TextButton(
                    onClick = {
                        runCatching {
                            val view = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(Uri.parse(rec.outputUri), "image/jpeg")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(view)
                        }.onFailure { onMessage("无法打开，照片可能已被删除") }
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                ) { Text("查看", fontSize = 12.sp) }
            }
        }
    }
}

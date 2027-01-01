package app.yinxiang.darkroom

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val PANEL_TABS = listOf("胶片", "调色", "效果", "高级", "构图")
private val GROUP_BY_TAB = listOf(null, "tone", "fx", "adv", null)

@Composable
fun EditPanel(
    ui: EditorUi,
    tab: Int,
    onTab: (Int) -> Unit,
    onFilm: (Stock) -> Unit,
    onPaper: (Stock) -> Unit,
    onPreview: (String, Any) -> Unit,
    onCommit: (String, Any) -> Unit,
    onBeginEdit: () -> Unit,
    onResetGroup: (List<String>) -> Unit,
    onResetAll: () -> Unit,
    onToggleDebug: (Boolean) -> Unit,
    onCrop: () -> Unit,
    onRotateQuarter: (Int) -> Unit,
    onFlipH: () -> Unit,
    onFlipV: () -> Unit,
    onStraightenBegin: () -> Unit,
    onStraightenPreview: (Double) -> Unit,
    onStraightenCommit: (Double) -> Unit,
    onResetGeometry: () -> Unit,
    onAbout: () -> Unit,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
) {
    val schema = ui.schema
    val enabled = (ui.phase == Phase.Idle || ui.phase == Phase.Rendering) && !ui.cropMode
    Column(modifier) {
        TabRow(selectedTabIndex = tab.coerceIn(0, PANEL_TABS.size - 1)) {
            PANEL_TABS.forEachIndexed { i, title ->
                Tab(
                    selected = tab == i,
                    onClick = { onTab(i) },
                    text = { Text(title, fontSize = 13.sp, fontWeight = if (tab == i) FontWeight.SemiBold else FontWeight.Normal) },
                )
            }
        }
        val bodyMod = if (scrollable) {
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
        } else {
            Modifier.fillMaxWidth()
        }
        Column(bodyMod.padding(horizontal = 12.dp, vertical = 6.dp)) {
            if (schema == null) {
                Text("参数加载中…", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            if (tab == 0) {
                StockRow("胶片", FILMS, ui.film, enabled, onFilm)
                Spacer(Modifier.height(6.dp))
                StockRow("相纸", PAPERS, ui.paper, enabled, onPaper)
                Spacer(Modifier.height(4.dp))
                Text(
                    "选片与选纸会重建管线；调色页标「实时」的滑杆不重建，拖动即出图。",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (tab == 4) {
                GeometryPanel(
                    ui = ui,
                    enabled = enabled,
                    onCrop = onCrop,
                    onRotateQuarter = onRotateQuarter,
                    onFlipH = onFlipH,
                    onFlipV = onFlipV,
                    onStraightenBegin = onStraightenBegin,
                    onStraightenPreview = onStraightenPreview,
                    onStraightenCommit = onStraightenCommit,
                    onResetGeometry = onResetGeometry,
                )
            } else {
                val group = GROUP_BY_TAB.getOrNull(tab)?.let { PanelSpecs.groupById(it) }
                if (group != null) {
                    GroupContent(
                        group = group,
                        schema = schema,
                        ui = ui,
                        enabled = enabled,
                        onPreview = onPreview,
                        onCommit = onCommit,
                        onBeginEdit = onBeginEdit,
                        onResetGroup = onResetGroup,
                        onResetAll = onResetAll,
                        onToggleDebug = onToggleDebug,
                        onAbout = onAbout,
                    )
                }
            }
        }
    }
}

@Composable
private fun GeometryPanel(
    ui: EditorUi,
    enabled: Boolean,
    onCrop: () -> Unit,
    onRotateQuarter: (Int) -> Unit,
    onFlipH: () -> Unit,
    onFlipV: () -> Unit,
    onStraightenBegin: () -> Unit,
    onStraightenPreview: (Double) -> Unit,
    onStraightenCommit: (Double) -> Unit,
    onResetGeometry: () -> Unit,
) {
    val g = ui.geometry
    val uiAngle = -g.rotationDeg
    var lastDrag by remember { mutableStateOf<Double?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "构图",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            onClick = onResetGeometry,
            enabled = enabled && g != Geometry(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
        ) { Text("重置构图", fontSize = 12.sp) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 2.dp)) {
        Button(
            onClick = onCrop,
            enabled = enabled && ui.preview != null,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier.weight(1f)
        ) { Text("裁剪…", fontSize = 12.sp) }
        OutlinedButton(
            onClick = { onRotateQuarter(-1) },
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
            modifier = Modifier.weight(1f)
        ) { Text("左转 90°", fontSize = 12.sp) }
        OutlinedButton(
            onClick = { onRotateQuarter(1) },
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
            modifier = Modifier.weight(1f)
        ) { Text("右转 90°", fontSize = 12.sp) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
        OutlinedButton(
            onClick = onFlipH,
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier.weight(1f),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = if (g.flipH) MaterialTheme.colorScheme.primaryContainer
                else androidx.compose.ui.graphics.Color.Transparent,
                contentColor = if (g.flipH) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurface,
            )
        ) { Text(if (g.flipH) "水平翻转 ✓" else "水平翻转", fontSize = 12.sp) }
        OutlinedButton(
            onClick = onFlipV,
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier.weight(1f),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = if (g.flipV) MaterialTheme.colorScheme.primaryContainer
                else androidx.compose.ui.graphics.Color.Transparent,
                contentColor = if (g.flipV) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurface,
            )
        ) { Text(if (g.flipV) "垂直翻转 ✓" else "垂直翻转", fontSize = 12.sp) }
    }
    Column(Modifier.padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "旋转微调",
                fontSize = 13.sp,
                fontWeight = if (uiAngle != 0.0) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.weight(1f)
            )
            Text(
                "%+.1f°".format(uiAngle),
                fontSize = 12.sp,
                fontWeight = if (uiAngle != 0.0) FontWeight.SemiBold else FontWeight.Normal,
                color = if (uiAngle != 0.0) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        androidx.compose.material3.Slider(
            value = uiAngle.toFloat().coerceIn(-45f, 45f),
            valueRange = -45f..45f,
            onValueChange = { v ->
                val snapped = Math.round(v * 2.0) / 2.0
                if (lastDrag == null) onStraightenBegin()
                lastDrag = snapped
                onStraightenPreview(snapped)
            },
            onValueChangeFinished = {
                val v = lastDrag ?: uiAngle
                lastDrag = null
                onStraightenCommit(v)
            },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        )
    }
    Text(
        "裁剪 ${(g.cropW * 100).toInt()}% × ${(g.cropH * 100).toInt()}%" +
            " · 旋转 ${((g.quarterTurns % 4 + 4) % 4) * 90}°" +
            (if (g.flipH) " · 水平翻转" else "") + (if (g.flipV) " · 垂直翻转" else ""),
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp)
    )
    Text(
        "裁剪框在「裁剪…」里调整（松开后生效）；旋转微调 ±45°，松手后重建管线出图。",
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp)
    )
}

@Composable
private fun GroupContent(
    group: PanelGroup,
    schema: ParamSchema,
    ui: EditorUi,
    enabled: Boolean,
    onPreview: (String, Any) -> Unit,
    onCommit: (String, Any) -> Unit,
    onBeginEdit: () -> Unit,
    onResetGroup: (List<String>) -> Unit,
    onResetAll: () -> Unit,
    onToggleDebug: (Boolean) -> Unit,
    onAbout: () -> Unit,
) {
    val controls = PanelSpecs.visibleControls(group, schema)
    val overriddenInGroup = controls.map { it.second.name }.filter { it in ui.overridden }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            group.title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            onClick = { onResetGroup(overriddenInGroup) },
            enabled = enabled && overriddenInGroup.isNotEmpty(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
        ) { Text("重置本组", fontSize = 12.sp) }
    }

    controls.forEach { (control, spec) ->
        val value = ui.params[spec.name] ?: spec.default
        val overridden = spec.name in ui.overridden
        when (control) {
            is SliderControl -> SliderRow(
                c = control,
                spec = spec,
                value = (value as? Number)?.toDouble() ?: 0.0,
                overridden = overridden,
                enabled = enabled,
                onBeginEdit = onBeginEdit,
                onPreview = onPreview,
                onCommit = onCommit,
            )
            is ToggleControl -> ToggleRow(
                label = control.label,
                checked = (value as? Boolean) ?: false,
                live = spec.live,
                overridden = overridden,
                enabled = enabled,
                onChange = { onCommit(control.name, it) },
            )
        }
    }

    if (group.id == "adv") {
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        ToggleRow(
            label = "显示耗时浮层",
            checked = ui.showDebug,
            live = false,
            overridden = false,
            enabled = true,
            onChange = onToggleDebug,
        )
        Spacer(Modifier.height(6.dp))
        OutlinedButton(
            onClick = onResetAll,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        ) { Text("恢复全部默认（胶片 / 相纸 / 参数）") }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(
            onClick = onAbout,
            modifier = Modifier.fillMaxWidth()
        ) { Text("关于印相与开源许可…") }
    }
}

@Composable
private fun SliderRow(
    c: SliderControl,
    spec: ParamSpec,
    value: Double,
    overridden: Boolean,
    enabled: Boolean,
    onBeginEdit: () -> Unit,
    onPreview: (String, Any) -> Unit,
    onCommit: (String, Any) -> Unit,
) {
    var lastDrag by remember(c.name) { mutableStateOf<Double?>(null) }
    val t = valueToSlider(value, spec, c)
    Column(Modifier.padding(bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                c.label,
                fontSize = 13.sp,
                fontWeight = if (overridden) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.weight(1f)
            )
            if (spec.live) {
                Text(
                    "实时",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 6.dp)
                )
            }
            Text(
                c.format(value),
                fontSize = 12.sp,
                fontWeight = if (overridden) FontWeight.SemiBold else FontWeight.Normal,
                color = if (overridden) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = t,
            onValueChange = { nt ->
                val nv = sliderToValue(nt, spec, c)
                if (lastDrag == null) onBeginEdit()
                lastDrag = nv
                onPreview(c.name, nv)
            },
            onValueChangeFinished = {
                val v = lastDrag ?: value
                lastDrag = null
                onCommit(c.name, v)
            },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    live: Boolean,
    overridden: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (overridden) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
        if (live) {
            Text(
                "实时",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = 6.dp)
            )
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun StockRow(
    title: String,
    stocks: List<Stock>,
    selected: Stock,
    enabled: Boolean,
    onSelect: (Stock) -> Unit,
) {
    Column(Modifier.padding(vertical = 2.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(top = 4.dp)
        ) {
            items(stocks) { stock ->
                val active = stock.id == selected.id
                Button(
                    onClick = { onSelect(stock) },
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (active) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) {
                    Text(stock.label, fontSize = 12.sp)
                }
            }
        }
    }
}

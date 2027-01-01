package app.yinxiang.darkroom

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val PANEL_TABS = listOf("胶片", "调色", "效果", "构图", "高级")
private val GROUP_BY_TAB = listOf(null, "tone", "fx", null, "adv")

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
    val selected = tab.coerceIn(0, PANEL_TABS.size - 1)
    Column(modifier) {
        PrimaryTabRow(
            selectedTabIndex = selected,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.primary,
        ) {
            PANEL_TABS.forEachIndexed { i, title ->
                Tab(
                    selected = selected == i,
                    onClick = { onTab(i) },
                    text = {
                        Text(
                            title,
                            fontSize = 13.sp,
                            fontWeight = if (selected == i) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    },
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val bodyMod = if (scrollable) {
            Modifier
                .fillMaxWidth()
                .weight(1f)
        } else {
            Modifier.fillMaxWidth()
        }
        AnimatedContent(
            targetState = selected,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { dir * it / 10 }) togetherWith
                    (fadeOut(tween(110)) + slideOutHorizontally(tween(110)) { -dir * it / 14 })
            },
            label = "tabBody",
            modifier = bodyMod,
        ) { tabIndex ->
            val scrollMod = if (scrollable) {
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            } else {
                Modifier.fillMaxWidth()
            }
            Column(scrollMod.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (schema == null) {
                    Text(
                        "参数加载中…",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    return@Column
                }
                when (tabIndex) {
                    0 -> {
                        val reversal = isReversalFilm(ui.film.id)
                        StockRow("胶片", FILMS, ui.film, enabled, onFilm)
                        Spacer(Modifier.height(8.dp))
                        StockRow(
                            "相纸", PAPERS, ui.paper, enabled && !reversal, onPaper,
                            hint = if (reversal) "反转片直接成片，无需相纸" else "",
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (reversal) "反转片是正片，直接扫描成片；相纸只作用于负片。"
                            else "选片与选纸会重建管线；标「实时」的滑杆不重建，拖动即出图。",
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    3 -> GeometryPanel(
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
                    else -> {
                        val group = GROUP_BY_TAB.getOrNull(tabIndex)?.let { PanelSpecs.groupById(it) }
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
    val uiAngle = if (Math.abs(g.rotationDeg) < 0.05) 0.0 else -g.rotationDeg
    var lastDrag by remember { mutableStateOf<Double?>(null) }
    SectionBar(
        title = "构图",
        trailing = {
            TextButton(
                onClick = onResetGeometry,
                enabled = enabled && g != Geometry(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp),
            ) { Text("重置构图", fontSize = 12.sp) }
        },
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = 4.dp),
    ) {
        ToolTile(
            icon = painterResource(R.drawable.ic_crop),
            label = "裁剪",
            onClick = onCrop,
            enabled = enabled && ui.preview != null,
            modifier = Modifier.weight(1f),
        )
        ToolTile(
            icon = painterResource(R.drawable.ic_rotate_left),
            label = "左转",
            onClick = { onRotateQuarter(-1) },
            enabled = enabled,
            modifier = Modifier.weight(1f),
        )
        ToolTile(
            icon = painterResource(R.drawable.ic_rotate_right),
            label = "右转",
            onClick = { onRotateQuarter(1) },
            enabled = enabled,
            modifier = Modifier.weight(1f),
        )
        ToolTile(
            icon = painterResource(R.drawable.ic_flip_h),
            label = "水平翻",
            onClick = onFlipH,
            enabled = enabled,
            active = g.flipH,
            modifier = Modifier.weight(1f),
        )
        ToolTile(
            icon = painterResource(R.drawable.ic_flip_v),
            label = "垂直翻",
            onClick = onFlipV,
            enabled = enabled,
            active = g.flipV,
            modifier = Modifier.weight(1f),
        )
    }
    Column(Modifier.padding(top = 10.dp)) {
        val adjusted = kotlin.math.abs(uiAngle) >= 0.05
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "旋转微调",
                fontSize = 13.sp,
                fontWeight = if (adjusted) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.45f),
                modifier = Modifier.weight(1f),
            )
            Text(
                "%+.1f°".format(uiAngle),
                fontSize = 12.sp,
                fontWeight = if (adjusted) FontWeight.SemiBold else FontWeight.Medium,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = when {
                    !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                    adjusted -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        DarkSlider(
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
            overridden = adjusted,
            origin = 0f,
            defaultValue = 0f,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = 2.dp),
    ) {
        Tag("裁剪 ${(g.cropW * 100).toInt()}% × ${(g.cropH * 100).toInt()}%")
        Tag("旋转 ${((g.quarterTurns % 4 + 4) % 4) * 90}°")
        if (g.flipH) Tag("水平翻转")
        if (g.flipV) Tag("垂直翻转")
    }
    Text(
        "「裁剪」里可拖动角点与比例预设；旋转微调 ±45°，松手后重建管线出图。",
        fontSize = 11.sp,
        lineHeight = 16.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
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

    SectionBar(
        title = group.title,
        trailing = {
            TextButton(
                onClick = { onResetGroup(overriddenInGroup) },
                enabled = enabled && overriddenInGroup.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp),
            ) { Text("重置本组", fontSize = 12.sp) }
        },
    )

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
        HorizontalDivider(
            Modifier.padding(vertical = 8.dp),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        ToggleRow(
            label = "显示耗时浮层",
            checked = ui.showDebug,
            live = false,
            overridden = false,
            enabled = true,
            onChange = onToggleDebug,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onResetAll,
            enabled = enabled,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("恢复全部默认（胶片 / 相纸 / 参数）") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onAbout,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(painterResource(R.drawable.ic_info), null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("关于印相与开源许可…")
        }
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
    val cs = MaterialTheme.colorScheme
    val min = spec.min ?: 0.0
    val max = spec.max ?: 1.0
    val defT = valueToSlider((spec.default as? Number)?.toDouble() ?: 0.0, spec, c)
    // Bipolar ranges fill outward from zero; the log exposure control (stored as a
    // linear factor) fills outward from its neutral 0 EV position; others fill from the left.
    val origin = when {
        c.log -> valueToSlider(1.0, spec, c)
        min < 0.0 && max > 0.0 -> valueToSlider(0.0, spec, c)
        else -> null
    }
    val valueColor by animateColorAsState(
        if (overridden) cs.primary else cs.onSurfaceVariant,
        label = "sliderValueColor",
    )
    Column(Modifier.padding(bottom = 6.dp, top = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                c.label,
                fontSize = 13.sp,
                fontWeight = if (overridden) FontWeight.SemiBold else FontWeight.Normal,
                color = cs.onSurface.copy(alpha = if (enabled) 1f else 0.45f),
                modifier = Modifier.weight(1f),
            )
            if (spec.live) {
                Tag("实时", Modifier.padding(end = 6.dp), color = cs.secondary)
            }
            // Tapping an adjusted value snaps the control back to its schema default.
            val canReset = overridden && enabled
            Text(
                c.format(value),
                fontSize = 12.sp,
                fontWeight = if (overridden) FontWeight.SemiBold else FontWeight.Medium,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = if (enabled) valueColor else cs.onSurface.copy(alpha = 0.35f),
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .then(
                        if (canReset) Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button,
                            onClickLabel = "恢复默认",
                            onClick = { onCommit(c.name, spec.default) },
                        ) else Modifier
                    )
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
        DarkSlider(
            value = t,
            valueRange = 0f..1f,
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
            overridden = overridden,
            origin = origin,
            defaultValue = defT,
            contentDescription = c.label,
            modifier = Modifier.padding(top = 1.dp),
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
            .padding(vertical = 2.dp),
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (overridden) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        if (live) {
            Tag("实时", Modifier.padding(end = 6.dp), color = MaterialTheme.colorScheme.secondary)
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
    hint: String = "",
) {
    val listState = rememberLazyListState()
    val selectedIdx = stocks.indexOfFirst { it.id == selected.id }
    LaunchedEffect(selected.id) {
        if (selectedIdx >= 0) {
            val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == selectedIdx }
            if (!visible) listState.animateScrollToItem((selectedIdx - 1).coerceAtLeast(0))
        }
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                selected.label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
            if (hint.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    hint,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                )
            }
        }
        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 6.dp),
        ) {
            items(stocks, key = { it.id }) { stock ->
                StockChip(
                    stock = stock,
                    selected = stock.id == selected.id,
                    enabled = enabled,
                    onClick = { onSelect(stock) },
                )
            }
        }
    }
}

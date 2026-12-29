/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.controls

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.henshin.volume.HenshinGlass
import com.android.systemui.res.R

/** The templates as small pictures, which show them as they are on the screen as it is held now. */
@Composable
internal fun TemplatePicker(
    viewModel: HenshinControlsViewModel,
    glass: HenshinGlass,
    onPicked: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val now = viewModel.layout
    BoxWithConstraints(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        val isWide = maxWidth > maxHeight
        val lines = ControlsTemplate.entries.chunked(2)
        val high = (maxHeight - GAP * (lines.size - 1)) / lines.size
        Column(
            verticalArrangement = Arrangement.spacedBy(GAP),
            modifier = Modifier.verticalScroll(rememberScrollState()).selectableGroup(),
        ) {
            for (line in lines) {
                Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                    for (template in line) {
                        val layout = remember(template, now) { viewModel.preview(template) }
                        TemplateCard(
                            template,
                            if (isWide) layout.wide(WIDE_LEFT) else layout,
                            isCurrent = layout.blocks.toSet() == now.blocks.toSet(),
                            glass,
                            Modifier.weight(1f).height(if (isWide) high.coerceIn(96.dp, 168.dp) else high.coerceIn(168.dp, 280.dp)),
                        ) {
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            viewModel.apply(template)
                            onPicked()
                        }
                    }
                }
            }
        }
    }
}

@StringRes
private fun nameOf(template: ControlsTemplate): Int =
    when (template) {
        ControlsTemplate.HENSHIN -> R.string.henshin_template_henshin
        ControlsTemplate.CLASSIC -> R.string.henshin_template_classic
        ControlsTemplate.BARS -> R.string.henshin_template_bars
        ControlsTemplate.COMPACT -> R.string.henshin_template_compact
    }

@Composable
private fun TemplateCard(
    template: ControlsTemplate,
    layout: ControlsLayout,
    isCurrent: Boolean,
    glass: HenshinGlass,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val name = stringResource(nameOf(template))
    val isWide = layout.columns > ControlsLayout.COLUMNS
    val side = if (isWide) 24.dp else 16.dp
    val top = if (isWide) 14.dp else 16.dp
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            modifier
                .block(glass)
                .drawWithContent {
                    drawContent()
                    if (!isCurrent) return@drawWithContent
                    val line = 2.dp.toPx()
                    val radius = glass.shape.topStart.toPx(size, this)
                    drawRoundRect(
                        glass.on.takeIf { glass.isNight } ?: glass.accent,
                        Offset(line / 2, line / 2),
                        Size(size.width - line, size.height - line),
                        CornerRadius(radius - line / 2),
                        style = Stroke(line),
                    )
                }
                .clip(glass.shape)
                .selectable(isCurrent, role = Role.RadioButton, onClick = onClick)
                .semantics { contentDescription = name }
                .padding(start = side, top = top, end = side, bottom = if (isWide) 8.dp else 12.dp),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Canvas(Modifier.fillMaxSize()) { drawLayout(layout, glass) }
        }
        Line(
            name,
            glass.ink,
            13.sp,
            if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
            Modifier.fillMaxWidth().padding(top = if (isWide) 4.dp else 8.dp),
            align = TextAlign.Center,
        )
    }
}

/** The units for the large blocks of a wide picture, as on a phone of the usual size. */
private const val WIDE_LEFT = 16
private const val WIDE_ROWS = 3 * ControlsLayout.CELL
/** How large a unit of the panel is, to which the corners of the user belong. */
private val UNIT = 28.dp

private fun DrawScope.drawLayout(layout: ControlsLayout, glass: HenshinGlass) {
    val isWide = layout.columns > ControlsLayout.COLUMNS
    // The two parts of a wide panel are apart from each other.
    val middle = if (isWide) 1 else 0
    val across = size.width / (layout.columns + middle)
    val unit = if (isWide) minOf(across, size.height / WIDE_ROWS) else across
    val gap = unit * .5f
    val left = (size.width - (layout.columns + middle) * unit + gap) / 2
    val top = if (isWide) (size.height - WIDE_ROWS * unit + gap) / 2 else 0f
    val corner = glass.corner / UNIT * unit
    val soft = glass.ink.copy(alpha = .20f)
    val full = if (glass.isNight) glass.on else glass.ink.copy(alpha = .72f)
    for (block in layout.blocks) {
        // The names below the tiles are left out.
        val high = if (block.hasName) ControlsLayout.CELL else block.size.height
        if ((block.y + high) * unit - gap > size.height) continue
        val x = if (isWide && block.x >= WIDE_LEFT) block.x + middle else block.x
        val at = Offset(left + x * unit, top + block.y * unit)
        val area = Size(block.size.width * unit - gap, high * unit - gap)
        val round = CornerRadius(minOf(area.minDimension / 2, corner))
        drawRoundRect(soft, at, area, round)
        when (block.id) {
            ControlsLayout.BRIGHTNESS -> drawLevel(.7f, full, at, area, round)
            ControlsLayout.VOLUME -> drawLevel(.45f, full, at, area, round)
            ControlsLayout.LINKS -> drawLinks(glass, at, area, unit)
            ControlsLayout.MEDIA ->
                drawRoundRect(
                    full.copy(alpha = full.alpha * .55f),
                    at + Offset(unit * .6f, unit * .6f),
                    Size(unit * 1.3f, unit * 1.3f),
                    CornerRadius(unit * .35f),
                )
        }
    }
}

private fun DrawScope.drawLevel(
    level: Float,
    color: Color,
    at: Offset,
    area: Size,
    round: CornerRadius,
) {
    val shape = Path().apply { addRoundRect(RoundRect(Rect(at, area), round)) }
    clipPath(shape) {
        if (area.width > area.height) drawRect(color, at, Size(area.width * level, area.height))
        else
            drawRect(
                color,
                at + Offset(0f, area.height * (1 - level)),
                Size(area.width, area.height * level),
            )
    }
}

/** The colors of the connections, by which one knows the card. */
private fun DrawScope.drawLinks(glass: HenshinGlass, at: Offset, area: Size, unit: Float) {
    val colors = listOf("wifi", "cell", "airplane", "hotspot").map { glass.onColors(it).ground }
    val radius = unit * .8f
    if (area.height < 4 * unit) {
        for ((i, color) in colors.withIndex()) drawCircle(
            color,
            radius,
            at + Offset(area.width * (i + .5f) / colors.size, area.height / 2),
        )
        return
    }
    for ((i, color) in colors.withIndex()) drawCircle(
        color,
        radius,
        at + Offset(area.width * (.28f + .44f * (i % 2)), area.height * (.28f + .44f * (i / 2))),
    )
}

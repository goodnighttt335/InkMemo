package com.liangye.inkmemo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object EinkPalette {
    val Ink = Color(0xFF111111)
    val InkSub = Color(0xFF444444)
    val InkMuted = Color(0xFF6E6E6E)
    val LineLight = Color(0xFFC8C6BE)
    val Paper = Color(0xFFF6F5F0)
    val PureWhite = Color(0xFFFFFFFF)

    fun background(pureWhite: Boolean): Color = if (pureWhite) PureWhite else Paper
}

enum class MainTab(val label: String) {
    LIBRARY("词库"),
    TODAY("今日已学"),
    SETTINGS("设置"),
}

@Composable
internal fun EinkWindow(bg: Color, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(bg).safeDrawingPadding()) { content() }
}

@Composable
fun Modifier.einkClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    return this.clickable(
        interactionSource = source,
        indication = null,
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
fun EinkTopBar(
    title: String,
    bg: Color,
    left: (@Composable () -> Unit)? = null,
    right: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .heightIn(min = 42.dp)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (left != null) left() else Text(title, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = EinkPalette.Ink)
        }
        if (left != null) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = EinkPalette.Ink)
        }
        Box(modifier = if (left != null) Modifier.weight(1f) else Modifier, contentAlignment = Alignment.CenterEnd) {
            if (right != null) right()
        }
    }
    HorizontalDivider(thickness = 2.dp, color = EinkPalette.Ink)
}

@Composable
fun EinkActionChip(
    label: String,
    solid: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val inverted = solid xor pressed
    Text(
        text = label,
        fontSize = 12.sp,
        fontWeight = FontWeight.ExtraBold,
        color = when {
            !enabled -> EinkPalette.InkSub
            inverted -> EinkPalette.PureWhite
            else -> EinkPalette.Ink
        },
        modifier = Modifier
            .border(1.5.dp, EinkPalette.Ink)
            .background(if (inverted) EinkPalette.Ink else Color.Transparent)
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun EinkBlockButton(
    text: String,
    trailing: String? = null,
    solid: Boolean = false,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val inverted = solid xor pressed
    Row(
        modifier = modifier
            .fillMaxWidth()
            .border(1.5.dp, EinkPalette.Ink)
            .background(if (inverted) EinkPalette.Ink else Color.Transparent)
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = if (trailing != null) Arrangement.SpaceBetween else Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = if (inverted) EinkPalette.PureWhite else EinkPalette.Ink)
        if (trailing != null) {
            Text(trailing, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (inverted) EinkPalette.PureWhite else EinkPalette.Ink)
        }
    }
}

@Composable
fun EinkBottomNav(
    current: MainTab,
    bg: Color,
    onSelect: (MainTab) -> Unit,
) {
    HorizontalDivider(thickness = 2.dp, color = EinkPalette.Ink)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(bg),
    ) {
        MainTab.entries.forEachIndexed { index, tab ->
            val selected = tab == current
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(if (selected) EinkPalette.Ink else bg)
                    .einkClickable { onSelect(tab) }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tab.label,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) EinkPalette.PureWhite else EinkPalette.Ink,
                )
            }
            if (index < MainTab.entries.lastIndex) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(EinkPalette.Ink),
                )
            }
        }
    }
}

@Composable
fun RowScope.EinkStatCell(
    label: String,
    value: String,
    showRightBorder: Boolean = true,
) {
    Row(modifier = Modifier.weight(1f).height(IntrinsicSize.Min)) {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(label, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = EinkPalette.InkMuted)
            Text(value, fontSize = 19.sp, fontWeight = FontWeight.Black, color = EinkPalette.Ink)
        }
        if (showRightBorder) {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(EinkPalette.Ink),
            )
        }
    }
}

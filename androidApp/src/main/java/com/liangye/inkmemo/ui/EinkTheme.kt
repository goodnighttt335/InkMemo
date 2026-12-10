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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object EinkPalette {
    val Ink = Color(0xFF000000)
    val InkSub = Color(0xFF222222)
    val InkMuted = Color(0xFF333333)
    val LineLight = Color(0xFF000000)
    val Paper = Color(0xFFF6F5F0)
    val PureWhite = Color(0xFFFFFFFF)

    fun background(pureWhite: Boolean): Color = if (pureWhite) PureWhite else Paper
}

internal object EinkType {
    val Title = 18.sp
    val Body = 16.sp
    val Secondary = 13.5.sp
    val Action = 14.sp
}

enum class MainTab(val label: String) {
    LIBRARY("词库"),
    TODAY("今日已学"),
    SETTINGS("设置"),
}

@Composable
internal fun EinkWindow(bg: Color, fontScale: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * fontScale)) {
        Box(Modifier.fillMaxSize().background(bg).safeDrawingPadding()) { content() }
    }
}

@Composable
fun Modifier.einkClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    return this.border(1.dp, if (pressed) EinkPalette.Ink else Color.Transparent).clickable(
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
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        left?.invoke()
        Text(
            title,
            modifier = Modifier.weight(1f),
            fontSize = EinkType.Title,
            fontWeight = FontWeight.ExtraBold,
            color = EinkPalette.Ink,
            textAlign = if (left == null) TextAlign.Start else TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        right?.invoke()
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
        fontSize = EinkType.Action,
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
            .padding(horizontal = 8.dp, vertical = 5.dp),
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
        Text(text, fontSize = EinkType.Action, fontWeight = FontWeight.ExtraBold, color = if (inverted) EinkPalette.PureWhite else EinkPalette.Ink)
        if (trailing != null) {
            Text(trailing, fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold, color = if (inverted) EinkPalette.PureWhite else EinkPalette.Ink)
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
                    fontSize = EinkType.Action,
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
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = EinkPalette.InkMuted)
            Text(value, fontFamily = FontFamily.Serif, fontSize = 21.sp, fontWeight = FontWeight.Black, color = EinkPalette.Ink)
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

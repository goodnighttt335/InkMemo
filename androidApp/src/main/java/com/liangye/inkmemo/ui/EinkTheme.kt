package com.liangye.inkmemo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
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

internal object EinkShapes {
    val Card = RoundedCornerShape(14.dp)
    val SubCard = RoundedCornerShape(12.dp)
    val Button = RoundedCornerShape(10.dp)
    val Pill = RoundedCornerShape(50)
}

internal object EinkType {
    val Title = 18.sp
    val Body = 16.sp
    val Secondary = 13.5.sp
    val Action = 14.sp
}

enum class MainTab(val label: String) {
    LIBRARY("词库"),
    TODAY("今日"),
    STARRED("收藏"),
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
    return this.clickable(
        interactionSource = source,
        indication = null,
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
fun EinkHole(size: Dp = 10.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .border(1.5.dp, EinkPalette.Ink, CircleShape),
    )
}

@Composable
fun EinkDashedDivider(
    modifier: Modifier = Modifier,
    thickness: Dp = 1.5.dp,
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(thickness),
    ) {
        drawLine(
            color = EinkPalette.Ink,
            start = Offset(0f, size.height / 2f),
            end = Offset(size.width, size.height / 2f),
            strokeWidth = size.height,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
        )
    }
}

@Composable
fun EinkIndexCard(
    modifier: Modifier = Modifier,
    borderWidth: Dp = 2.dp,
    headerLeft: (@Composable RowScope.() -> Unit)? = null,
    headerRight: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(EinkShapes.Card)
            .background(EinkPalette.PureWhite)
            .border(borderWidth, EinkPalette.Ink, EinkShapes.Card),
    ) {
        if (headerLeft != null || headerRight != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    headerLeft?.invoke(this)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    headerRight?.invoke(this)
                }
            }
            EinkDashedDivider()
        }
        content()
    }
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
            .heightIn(min = 40.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (left != null) {
            left()
        } else {
            EinkHole()
        }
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
        fontSize = EinkType.Secondary,
        fontWeight = FontWeight.ExtraBold,
        color = if (inverted) EinkPalette.PureWhite else EinkPalette.Ink,
        modifier = Modifier
            .clip(EinkShapes.Pill)
            .border(1.5.dp, EinkPalette.Ink, EinkShapes.Pill)
            .background(if (inverted) EinkPalette.Ink else EinkPalette.PureWhite)
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    )
}

@Composable
fun EinkBlockButton(
    text: String,
    trailing: String? = null,
    solid: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val inverted = solid xor pressed
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(EinkShapes.SubCard)
            .border(2.dp, EinkPalette.Ink, EinkShapes.SubCard)
            .background(if (inverted) EinkPalette.Ink else EinkPalette.PureWhite)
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MainTab.entries.forEach { tab ->
            val selected = tab == current
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(EinkShapes.Button)
                    .border(1.5.dp, EinkPalette.Ink, EinkShapes.Button)
                    .background(if (selected) EinkPalette.Ink else EinkPalette.PureWhite)
                    .einkClickable { onSelect(tab) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tab.label,
                    fontSize = EinkType.Action,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (selected) EinkPalette.PureWhite else EinkPalette.Ink,
                )
            }
        }
    }
}

@Composable
fun EinkToast(
    message: String,
    busy: Boolean = false,
    onDismiss: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    androidx.compose.runtime.LaunchedEffect(message, busy) {
        if (!busy && onDismiss != null) {
            kotlinx.coroutines.delay(4000L)
            onDismiss()
        }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(EinkShapes.Button)
            .background(EinkPalette.PureWhite)
            .border(2.dp, EinkPalette.Ink, EinkShapes.Button)
            .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            modifier = Modifier.weight(1f),
            fontSize = EinkType.Secondary,
            fontWeight = FontWeight.Bold,
            color = EinkPalette.Ink,
        )
        if (!busy && onDismiss != null) {
            Text(
                text = "✕",
                fontSize = EinkType.Action,
                fontWeight = FontWeight.Black,
                color = EinkPalette.Ink,
                modifier = Modifier
                    .einkClickable(onClick = onDismiss)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
fun RowScope.EinkStatCell(
    label: String,
    value: String,
    @Suppress("UNUSED_PARAMETER") showRightBorder: Boolean = true,
) {
    Column(
        modifier = Modifier
            .weight(1f)
            .clip(EinkShapes.SubCard)
            .border(1.5.dp, EinkPalette.Ink, EinkShapes.SubCard)
            .background(EinkPalette.PureWhite)
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = EinkPalette.InkMuted)
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.Black, color = EinkPalette.Ink)
    }
}

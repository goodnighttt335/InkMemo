package com.liangye.inkmemo.ui

import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

@Composable
internal fun EinkDialog(
    title: String,
    bg: Color,
    onDismiss: () -> Unit,
    headerTrailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setWindowAnimations(0)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xD9FFFFFF))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth(0.9f),
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .offset(x = 5.dp, y = 6.dp)
                        .background(EinkPalette.Ink),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EinkPalette.PureWhite, RectangleShape)
                        .border(3.dp, EinkPalette.Ink, RectangleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = title,
                            fontSize = EinkType.Title,
                            fontWeight = FontWeight.ExtraBold,
                            color = EinkPalette.Ink,
                            modifier = Modifier.weight(1f),
                        )
                        if (headerTrailing != null) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                content = headerTrailing,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .border(1.dp, EinkPalette.Ink),
                    )
                    content()
                }
            }
        }
    }
}

@Composable
internal fun EinkConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String = "确认",
    cancelLabel: String = "取消",
    bg: Color = EinkPalette.PureWhite,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    EinkDialog(title = title, bg = bg, onDismiss = onDismiss) {
        Text(body, fontSize = EinkType.Body, color = EinkPalette.Ink)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EinkBlockButton(
                text = cancelLabel,
                solid = false,
                modifier = Modifier.weight(1f),
                onClick = onDismiss,
            )
            EinkBlockButton(
                text = confirmLabel,
                solid = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    onDismiss()
                    onConfirm()
                },
            )
        }
    }
}

@Composable
internal fun EinkInput(
    label: String,
    value: String,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onValueChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            minLines = if (singleLine) 1 else 2,
            maxLines = if (singleLine) 1 else 5,
            textStyle = TextStyle(color = EinkPalette.Ink, fontSize = EinkType.Body),
            keyboardOptions = keyboardOptions,
            visualTransformation = visualTransformation,
            cursorBrush = SolidColor(EinkPalette.Ink),
            modifier = Modifier.fillMaxWidth()
                .clip(EinkShapes.Button)
                .border(1.5.dp, EinkPalette.Ink, EinkShapes.Button)
                .padding(10.dp)
                .semantics { contentDescription = label },
        )
    }
}

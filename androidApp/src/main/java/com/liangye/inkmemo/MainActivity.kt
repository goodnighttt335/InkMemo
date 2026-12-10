package com.liangye.inkmemo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kompakt.flashcards.core.LibraryData

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initial = LibraryData()
        setContent {
            InkMemoShell(deckCount = initial.decks.size)
        }
    }
}

@Composable
private fun InkMemoShell(deckCount: Int) {
    val ink = Color(0xFF111111)
    val paper = Color(0xFFF6F5F0)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(paper),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("墨记 InkMemo", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = ink)
            Text("S4 · E-INK", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ink)
        }
        HorizontalDivider(thickness = 2.dp, color = ink)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(20.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "墨记",
                fontFamily = FontFamily.Serif,
                fontSize = 34.sp,
                fontWeight = FontWeight.Black,
                color = ink,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "KMP 共享内核已就绪（当前牌组：$deckCount）。",
                fontSize = 14.sp,
                color = ink,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Style A+D · 零动画 · 高对比纯黑白",
                fontSize = 12.sp,
                color = ink,
                modifier = Modifier
                    .border(1.5.dp, ink)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640, name = "S4 E-Ink")
@Composable
private fun InkMemoShellPreview() {
    InkMemoShell(deckCount = 3)
}

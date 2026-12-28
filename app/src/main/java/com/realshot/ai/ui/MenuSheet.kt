package com.realshot.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Lembar menu yang muncul dari bawah di atas editor (bukan halaman terpisah). Ketuk area gelap atau ✕ untuk menutup. */
@Composable
fun MenuSheet(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .clip(shape)
                .background(Ink.copy(alpha = 0.93f))
                .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
                // menahan ketukan agar tidak tembus ke area penutup
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = {}),
        ) {
            Box(Modifier.padding(top = 8.dp).align(Alignment.CenterHorizontally).width(36.dp).height(4.dp).background(Line, RoundedCornerShape(50)))
            Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(RsIcons.Close, contentDescription = "Tutup", tint = Muted, modifier = Modifier.size(20.dp))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}

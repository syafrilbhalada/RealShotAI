package com.realshot.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.realshot.ai.engine.Groups
import com.realshot.ai.engine.Params
import com.realshot.ai.engine.SELECTIVE_LABELS
import com.realshot.ai.engine.SELECTIVE_REGIONS
import com.realshot.ai.engine.SelectiveEngine

@Composable
fun SelectivePanel(vm: AppViewModel) {
    val s = vm.session ?: return
    DisposableEffect(Unit) { onDispose { vm.showRegionMask(false) } }
    val sel = vm.selRegion
    val available = vm.regionMask(s, sel) != null
    val note = if (sel == "hair") {
        if (available) "Mask dari tab Rambut (otomatis + koreksi manual)." else "Belum ada mask rambut. Lukis di tab Rambut."
    } else s.regions?.notes?.get(sel)

    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(SELECTIVE_REGIONS) { k ->
            val on = SelectiveEngine.regionActive(vm.params, k)
            RsChip(
                selected = sel == k, onClick = { vm.chooseRegion(k) },
                label = { Text(SELECTIVE_LABELS[k] + if (on) " •" else "", fontSize = 12.sp) },
            )
        }
        item { RsChip(selected = false, onClick = { vm.editorTool = "Light" }, label = { Text("Seluruh gambar →", fontSize = 12.sp) }) }
    }
    Text(
        "Setiap area punya pengaturan sendiri dan hanya memengaruhi pikselnya. Titik (•) menandai area yang sudah diubah. \"Seluruh gambar\" memakai slider global di tab lain.",
        fontSize = 10.sp, color = Muted,
    )
    if (!available) {
        Text(note ?: "Area ini tidak tersedia pada gambar ini.", fontSize = 11.sp, color = Color(0xFFFF8A80))
    } else {
        if (note != null) Text(note, fontSize = 10.sp, color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RsChip(selected = vm.selShow, onClick = { vm.showRegionMask(!vm.selShow) }, label = { Text("Tampilkan mask", fontSize = 12.sp) })
            OutlinedButton(onClick = { vm.resetRegion(sel) }) { Text("Reset area", fontSize = 12.sp) }
        }
        for (def in Params.group(Groups.selective(sel))) {
            ParamSlider(def, vm.params, vm::live, vm::commit, vm::applyDiscrete)
        }
        if (sel == "skin" || sel == "hair") {
            Text("Untuk tekstur kulit/rambut yang lebih mendalam gunakan tab ${if (sel == "skin") "Kulit" else "Rambut"}.", fontSize = 10.sp, color = Muted)
        }
    }
}

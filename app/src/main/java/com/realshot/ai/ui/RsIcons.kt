package com.realshot.ai.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Ikon garis buatan sendiri (kisi 24×24) agar konsisten tanpa menambah pustaka ikon. Warnanya diatur lewat tint. */
object RsIcons {
    private fun icon(name: String, vararg paths: String): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        for (d in paths) {
            b.addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.7f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return b.build()
    }

    private fun circle(cx: Float, cy: Float, r: Float) =
        "M ${cx - r} $cy a $r $r 0 1 0 ${2 * r} 0 a $r $r 0 1 0 ${-2 * r} 0"

    val Open = icon("open", "M4 5h16v14H4z", "M12 8.5v7", "M8.5 12h7")
    val Editor = icon("editor", "M4 7h9", "M17 7h3", circle(15f, 7f, 2f), "M4 17h3", "M11 17h9", circle(9f, 17f, 2f))
    val Auto = icon("auto", "M11 3l1.8 5.2L18 10l-5.2 1.8L11 17l-1.8-5.2L4 10l5.2-1.8z", "M18 15.5v5", "M15.5 18h5")
    val Preset = icon("preset", "M12 4l8 4-8 4-8-4z", "M4 12l8 4 8-4", "M4 16l8 4 8-4")
    val History = icon("history", circle(12f, 12f, 8.5f), "M12 7.5V12l3.2 2")
    val Settings = icon("settings", circle(12f, 12f, 3f), circle(12f, 12f, 7f), "M12 2.5V5", "M12 19v2.5", "M2.5 12H5", "M19 12h2.5")

    val Video = icon("video", "M3 6.5h12v11H3z", "M15 10.5l6-3.5v10l-6-3.5")
    val Crop = icon("crop", "M7 2.5V17h14.5", "M2.5 7H17v14.5")
    val Light = icon("light", circle(12f, 12f, 4f), "M12 2.5V5", "M12 19v2.5", "M2.5 12H5", "M19 12h2.5", "M5.3 5.3l1.8 1.8", "M16.9 16.9l1.8 1.8", "M5.3 18.7l1.8-1.8", "M16.9 7.1l1.8-1.8")
    val Color_ = icon("color", "M12 3.5C8.5 8 6 11.3 6 14.5a6 6 0 0 0 12 0C18 11.3 15.5 8 12 3.5z")
    val Detail = icon("detail", "M12 4l9 15H3z", "M12 10l4 7H8z")
    val Skin = icon("skin", circle(12f, 12f, 8.5f), "M9 10h.01", "M15 10h.01", "M8.8 14.5c1.8 1.8 4.6 1.8 6.4 0")
    val Camera = icon("camera", "M3 8h4l2-2.5h6L17 8h4v11H3z", circle(12f, 13f, 3.4f))
    val Effects = icon("effects", "M5 19L19 5", "M6 6v3", "M4.5 7.5h3", "M18 15v4", "M16 17h4")
    val Double = icon("double", circle(9f, 12f, 6f), circle(15f, 12f, 6f))
    val Hair = icon("hair", "M5 20c0-7 1-12 5-16", "M10 20c0-7 1-12 5-16", "M15 20c0-7 1-10 4.5-13.5")
    val Select = icon("select", "M4 8V4h4", "M16 4h4v4", "M20 16v4h-4", "M8 20H4v-4", circle(12f, 12f, 3f))
    val Hsl = icon("hsl", circle(12f, 8.5f, 5f), circle(8.5f, 15f, 5f), circle(15.5f, 15f, 5f))
    val Curve = icon("curve", "M4 4v16h16", "M4 20c7 0 7-12 16-14")
    val Balance = icon("balance", "M12 4v16", "M5 7h14", "M5 7l-2.5 6h5z", "M19 7l-2.5 6h5z", "M8 20h8")
    val Grading = icon("grading", circle(12f, 12f, 8.5f), "M12 3.5v17", "M12 12l7.4 4.3")
    val Histogram = icon("histogram", "M4 20h16", "M6 20v-6", "M10 20V8", "M14 20v-9", "M18 20V5")

    val Undo = icon("undo", "M9 7L4.5 11 9 15", "M4.5 11H14a5.5 5.5 0 0 1 0 11h-3")
    val Redo = icon("redo", "M15 7l4.5 4L15 15", "M19.5 11H10a5.5 5.5 0 0 0 0 11h3")
    val Reset = icon("reset", "M5 9a7.5 7.5 0 1 1-.3 5", "M4.5 4v5h5")
    val Compare = icon("compare", "M12 3v18", "M4 6h5v12H4z", "M15 6h5v12h-5z")
    val Fullscreen = icon("fullscreen", "M4 9V4h5", "M15 4h5v5", "M20 15v5h-5", "M9 20H4v-5")
    val Info = icon("info", circle(12f, 12f, 8.5f), "M12 11v5.5", "M12 7.8h.01")
    val Close = icon("close", "M6 6l12 12", "M18 6L6 18")
}

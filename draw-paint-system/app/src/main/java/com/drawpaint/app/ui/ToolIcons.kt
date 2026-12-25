package com.drawpaint.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Ikon garis 24×24 untuk semua tombol, satu gaya (garis 1,8 dengan ujung bulat). Dipanggil dengan id aksi toolbar;
 * warnanya mengikuti tint. Huruf besar "Z" di data path tetap digambar sebagai garis, bukan bidang isi.
 */
object ToolIcons {
    private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

    private val paths = mapOf(
        // navigasi
        "gallery" to "M4 5h4v14H4zM8 5h4v14H8zM13.2 6.2l3.6-1.2 4 13.2-3.6 1.2z",
        "back" to "M15 5l-7 7 7 7",
        "prev" to "M14.5 6l-6 6 6 6",
        "next" to "M9.5 6l6 6-6 6",
        "close" to "M6 6l12 12M18 6L6 18",
        "add" to "M12 5v14M5 12h14",
        "more" to circle(6f, 6f, 1.6f) + circle(18f, 6f, 1.6f) + circle(6f, 18f, 1.6f) + circle(18f, 18f, 1.6f) + circle(12f, 12f, 1.6f),
        "dots" to circle(12f, 5.5f, 1f) + circle(12f, 12f, 1f) + circle(12f, 18.5f, 1f),
        "sort" to "M7 5v14M4 16l3 3 3-3M13 7h7M13 12h5M13 17h3",
        // alat tulis
        "pen" to "M4 20l1.2-4.6L15.6 5a2 2 0 0 1 2.8 0l.6.6a2 2 0 0 1 0 2.8L8.6 18.8zM13.6 7l3.4 3.4",
        "pencil" to "M4 20l3-8 9-8 4 4-8 9zM7 12l5 5M4 20l3-1.2",
        "brushpen" to "M20 4c-5 1.5-9 5-11 9l2 2c4-2 7.5-6 9-11M9 13c-2.500 0-3.500 1.500-3.500 3.500 0 1.500-.8 2.500-2 3 4 .8 7.500-.6 7.500-4.500",
        "highlighter" to "M9 11l8-7 4 4-7 8zM9 11l-2 3 4 4 3-2M7 14l-3 4h5l2-2M4 21h16",
        "brush" to "M20 4c-5 1.5-9 5-11 9l2 2c4-2 7.500-6 9-11M9 13c-2.500 0-3.500 1.500-3.500 3.500 0 1.500-.8 2.500-2 3 4 .8 7.500-.6 7.500-4.500",
        "eraser" to "M8 19l-4-4a1.600 1.600 0 0 1 0-2.300L12.700 4a1.600 1.600 0 0 1 2.300 0L20 9a1.600 1.600 0 0 1 0 2.300L12.300 19zM8.500 8.200l7.300 7.300M8 19h12",
        "select" to "M4 8V5.500A1.500 1.500 0 0 1 5.500 4H8M11 4h2M16 4h2.500A1.500 1.500 0 0 1 20 5.500V8M20 11v2M20 16v2.500a1.500 1.500 0 0 1-1.500 1.500H16M13 20h-2M8 20H5.500A1.500 1.500 0 0 1 4 18.500V16M4 13v-2",
        "shape" to "M4 11.500h8.500V20H4zM16 3.500l4.500 7h-9z" + circle(17f, 17f, 3.5f),
        "text" to "M5 7V5h14v2M12 5v14M9 19h6",
        "eyedropper" to "M13 7l4 4M15 9l-8.500 8.500L4 20l2.500-2.500M14 8l3.300-3.300a1.900 1.900 0 0 1 2.700 2.700L16.700 10.700M11.800 9.200l-6.300 6.300v3h3l6.300-6.300",
        "smudge" to "M9 11V5.500a1.500 1.500 0 0 1 3 0V11l5 1.200a2 2 0 0 1 1.500 2.300l-.8 3.500a3 3 0 0 1-3 2.300h-3.200a3 3 0 0 1-2.300-1.100L5.500 14.500a1.400 1.400 0 0 1 2-1.900L9 14z",
        "blur" to "M12 3.500c3.500 4.200 6 7 6 10.200a6 6 0 0 1-12 0c0-3.200 2.500-6 6-10.200zM9 14.500a3 3 0 0 0 3 2.800",
        "fill" to "M10.500 4l8 8-6.500 6.500a1.500 1.500 0 0 1-2.200 0L4.500 13a1.500 1.500 0 0 1 0-2.200zM4 12h14.500M20 15.500c1 1.500 1.500 2.300 1.500 3a1.500 1.500 0 0 1-3 0c0-.7.5-1.500 1.500-3z",
        "gradient" to "M4 5h16v14H4zM8 5v14M11.500 5v14M14 8v1M14 12v1M14 16v1M17 6.500v1M17 10.500v1M17 14.500v1",
        "liquify" to "M3 8c3-3 5 3 9 0s6-2 9 0M3 13c3-3 5 3 9 0s6-2 9 0M3 18c3-3 5 3 9 0s6-2 9 0",
        "vector" to "M5 19c0-8 4-14 14-14M3.500 17.500h3v3h-3zM17.500 3.500h3v3h-3zM8 7.500h3v3H8z",
        "transform" to "M12 3v18M3 12h18M12 3L9.500 5.500M12 3l2.500 2.500M12 21l-2.500-2.500M12 21l2.500-2.500M3 12l2.500-2.500M3 12l2.500 2.500M21 12l-2.500-2.500M21 12l-2.500 2.500",
        // sisipan
        "image" to "M4 5h16v14H4zM4 16l5-5 4 4 2.500-2.500L20 17" + circle(15.5f, 9f, 1.3f),
        "stickers" to "M12 3.500l2.500 5.300 5.800.7-4.300 4 1.100 5.700-5.100-2.800-5.100 2.800L8 13.500l-4.300-4 5.800-.7z",
        "tape" to "M3 9h18v6H3zM6.500 9l-2 6M11 9l-2 6M15.500 9l-2 6M20 9l-2 6",
        "import" to "M12 4v11M7.500 10.500L12 15l4.500-4.500M4 16v4h16v-4",
        "reference" to "M4 4h11v11H4zM9 18v2h11V9h-2M7 12l2.500-2.500 3 3",
        // belajar
        "record" to "M9 6a3 3 0 0 1 6 0v5a3 3 0 0 1-6 0zM5.500 11a6.500 6.500 0 0 0 13 0M12 17.500V21M9 21h6",
        "cards" to "M7 7h13v12H7zM4 16V5h12M11 13h5M13.500 10.500v5",
        "search" to circle(10.5f, 10.5f, 6f) + "M15 15l5 5",
        "totext" to "M4 8V4h4M20 8V4h-4M4 16v4h4M20 16v4h-4M8.500 9h7M12 9v7",
        // halaman & tampilan
        "pages" to "M7 3.500h9l4 4v12H7zM16 3.500v4h4M4 7v14h12",
        "zoombox" to circle(10.5f, 10.5f, 6f) + "M15 15l5 5M8 10.500h5M10.500 8v5",
        "split" to "M4 5h16v14H4zM12 5v14",
        "layers" to "M12 4l9 5-9 5-9-5zM3 13l9 5 9-5",
        "guides" to "M4 16L16 4l4 4L8 20zM8 12l2 2M11 9l2 2M14 6l2 2",
        "adjust" to "M5 7h9M18 7h1M5 12h2M11 12h8M5 17h8M17 17h2" + circle(16f, 7f, 2f) + circle(9f, 12f, 2f) + circle(15f, 17f, 2f),
        "color" to circle(12f, 12f, 8f),
        // berbagi & lainnya
        "share" to circle(6.5f, 12f, 2.5f) + circle(17.5f, 6f, 2.5f) + circle(17.5f, 18f, 2.5f) + "M8.800 10.800l6.400-3.500M8.800 13.200l6.400 3.500",
        "comments" to "M4 5h16v11h-8l-4.500 4v-4H4zM8 9h8M8 12h5",
        "export" to "M12 15V4M7.500 8.500L12 4l4.500 4.500M4 14v6h16v-6",
        "undo" to "M8 5L4 9l4 4M4 9h10a5.500 5.500 0 0 1 0 11h-4",
        "redo" to "M16 5l4 4-4 4M20 9H10a5.500 5.500 0 0 0 0 11h4",
        "theme" to circle(12f, 12f, 8f) + "M12 4v16M12 7l5 3M12 11l7 2M12 15l6 1.500",
        "settings" to "M4 7h8M16 7h4M4 12h2M10 12h10M4 17h6M14 17h6M14 5v4M8 10v4M12 15v4",
        // rak buku
        "book" to "M5 4h13v16H5zM8.500 4v16M11.500 8.500h4",
        "palette" to "M12 4a8 8 0 0 0 0 16c1.500 0 2-1 1.500-2.200-.6-1.500.3-2.600 1.800-2.600H17c2 0 3-1.300 3-3.200C20 7.500 16.500 4 12 4z" + circle(8.5f, 11f, .8f) + circle(11.5f, 7.8f, .8f) + circle(15.5f, 9.5f, .8f),
        "scan" to "M4 8V4h4M20 8V4h-4M4 16v4h4M20 16v4h-4M4 12h16",
        "pdf" to "M6 3.500h8l4 4v13H6zM14 3.500v4h4M9 12h6M9 15.500h6",
        "star" to "M12 3.500l2.500 5.300 5.800.7-4.300 4 1.100 5.700-5.100-2.800-5.100 2.800L8 13.500l-4.300-4 5.800-.7z",
        "folder" to "M3.500 6h6l2 2.500h9V19h-17z",
        "tag" to "M4 4h7l9 9-7 7-9-9z" + circle(8f, 8f, 1f),
        "lock" to "M5.500 11h13v9h-13zM8.500 11V8a3.500 3.500 0 0 1 7 0v3",
        "clock" to circle(12f, 12f, 8f) + "M12 7.500V12l3 2",
        "target" to circle(12f, 12f, 8f) + circle(12f, 12f, 4f) + circle(12f, 12f, .8f),
        "rename" to "M4 20h16M6 16l1-3.500L15.500 4l2.500 2.500L9.500 15z",
        "copy" to "M8 8h12v12H8zM5 16H4V4h12v1",
        "cut" to circle(6.5f, 17f, 2.5f) + circle(17.5f, 17f, 2.5f) + "M8 15l8-11M16 15L8 4",
        "paste" to "M9 4.500h6v3H9zM9 6H5.500v14h13V6H15M12 10.500v6M9.500 14l2.500 2.500 2.500-2.500",
        "focus" to circle(12f, 13.5f, 7f) + "M12 9.500v4l2.500 1.500M9.500 3.500h5M12 3.500v3",
        "delete" to "M4 7h16M9 7V4.500h6V7M6.500 7l1 13h9l1-13M10.500 10.500v6M13.500 10.500v6",
        "cloud" to "M7 18.500a4 4 0 0 1-.5-8 5.500 5.500 0 0 1 10.700 1A3.500 3.500 0 0 1 17 18.500z",
        "person" to circle(12f, 8f, 3.5f) + "M5 20c.5-4 3-6 7-6s6.500 2 7 6",
        "bell" to "M6 16.500V11a6 6 0 0 1 12 0v5.500l1.500 1.500h-15zM10 20.500h4M12 3.500V5",
        "note_add" to "M4 20l1.200-4.600L15.600 5a2 2 0 0 1 2.800 0l.6.6a2 2 0 0 1 0 2.800L8.600 18.800zM13.600 7l3.400 3.400M13 20h7",
        "link" to "M10 14a4 4 0 0 0 6 .4l3-3a4 4 0 0 0-5.700-5.700l-1.300 1.300M14 10a4 4 0 0 0-6-.4l-3 3a4 4 0 0 0 5.700 5.700l1.300-1.300",
        "restore" to "M4 12a8 8 0 1 0 2.500-5.800L4 8.500M4 4v4.500h4.500M12 8v4.500l3 1.500",
        "play" to "M8 5l11 7-11 7z",
        "pause" to "M8.500 5v14M15.500 5v14",
        "today" to "M4 6h16v14H4zM4 10.500h16M8 3.500V7M16 3.500V7M9 15l2 2 4-4",
        "present" to "M3 4h18M5 4v11h14V4M12 15v5M8.500 20h7M10.500 7.500v4l3.500-2z",
    )

    val ids: Set<String> get() = paths.keys
    private val cache = HashMap<String, ImageVector>()

    fun pathData(id: String): String? = paths[id]

    fun of(id: String): ImageVector = cache.getOrPut(id) {
        ImageVector.Builder(name = id, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = PathParser().parsePathString(paths[id] ?: paths.getValue("more")).toNodes(),
                stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            ).build()
    }
}

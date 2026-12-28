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
 * warnanya mengikuti tint. Bidang tertutup tetap digambar sebagai garis, kecuali yang ada di [solid].
 */
object ToolIcons {
    private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

    private val paths = mapOf(
        // navigasi
        "gallery" to "M4 11l8-6.500 8 6.500M6 9.500v10h12v-10M10 19.500v-5h4v5",
        "back" to "M15 5l-7 7 7 7",
        "prev" to "M14.5 6l-6 6 6 6",
        "next" to "M9.5 6l6 6-6 6",
        "close" to "M6 6l12 12M18 6L6 18",
        "add" to "M12 5v14M5 12h14",
        "more" to circle(6f, 6f, 1.6f) + circle(18f, 6f, 1.6f) + circle(6f, 18f, 1.6f) + circle(18f, 18f, 1.6f) + circle(12f, 12f, 1.6f),
        "dots" to circle(12f, 5.5f, 1f) + circle(12f, 12f, 1f) + circle(12f, 18.5f, 1f),
        "sort" to "M7 5v14M4 16l3 3 3-3M13 7h7M13 12h5M13 17h3",
        // alat tulis
        "pen" to "M9.500 3.500h5v10l-2.500 6-2.500-6zM9.500 7.500h5M12 19.500v1.500",
        "pencil" to "M4 20l1.200-4.600L15.600 5a2 2 0 0 1 2.800 0l.6.6a2 2 0 0 1 0 2.800L8.600 18.800zM13.600 7l3.400 3.400",
        "brushpen" to "M9 3.500h6v7.500l-1 3h-4l-1-3zM10 14c-.4 2.800.8 4.500 2 7 1.200-2.500 2.400-4.200 2-7M9 7.500h6",
        "highlighter" to "M9 11l8-7 4 4-7 8zM9 11l-2 3 4 4 3-2M7 14l-3 4h5l2-2M4 21h16",
        "brush" to "M20 4c-5 1.5-9 5-11 9l2 2c4-2 7.500-6 9-11M9 13c-2.500 0-3.500 1.500-3.500 3.500 0 1.500-.8 2.500-2 3 4 .8 7.500-.6 7.500-4.500",
        "eraser" to "M8 19l-4-4a1.600 1.600 0 0 1 0-2.300L12.700 4a1.600 1.600 0 0 1 2.300 0L20 9a1.600 1.600 0 0 1 0 2.300L12.300 19zM8.500 8.200l7.300 7.300M8 19h12",
        "select" to "M4 8V5.500A1.500 1.500 0 0 1 5.500 4H8M11 4h2M16 4h2.500A1.500 1.500 0 0 1 20 5.500V8M20 11v2M20 16v2.500a1.500 1.500 0 0 1-1.500 1.500H16M13 20h-2M8 20H5.500A1.500 1.500 0 0 1 4 18.500V16M4 13v-2",
        "shape" to "M4 11.500h8.500V20H4zM16 3.500l4.500 7h-9z" + circle(17f, 17f, 3.5f),
        "table" to "M4 5h16v14H4zM4 9.500h16M4 14.250h16M12 9.500V19",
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
        "stickers" to "M20 12.500V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h6.500zM20 12.500h-5.500a2 2 0 0 0-2 2V20M8.500 9h.01M14 9h.01M8 12.500c.8 1 1.800 1.500 3 1.500",
        "tape" to "M3 9h18v6H3zM6.500 9l-2 6M11 9l-2 6M15.500 9l-2 6M20 9l-2 6",
        "import" to "M12 4v11M7.500 10.500L12 15l4.500-4.500M4 16v4h16v-4",
        "reference" to "M4 4h11v11H4zM9 18v2h11V9h-2M7 12l2.500-2.500 3 3",
        // belajar
        "record" to "M9 6a3 3 0 0 1 6 0v5a3 3 0 0 1-6 0zM5.500 11a6.500 6.500 0 0 0 13 0M12 17.500V21M9 21h6",
        "cards" to "M7 7h13v12H7zM4 16V5h12M11 13h5M13.500 10.500v5",
        "search" to circle(10.5f, 10.5f, 6f) + "M15 15l5 5",
        "sparkle" to "M10.500 4.500c.8 4.500 2.700 6.400 7.200 7.200-4.500.8-6.400 2.700-7.200 7.200-.8-4.500-2.700-6.400-7.200-7.200 4.500-.8 6.400-2.700 7.200-7.200zM18.500 3v4.500M16.250 5.250h4.500",
        "tidy" to "M3.600 6.500c1.400-2.600 2.800-2.600 4.200 0s2.800 2.600 4.200 0 2.800-2.600 4.200 0 2.800 2.600 4.200 0M4 13h16M4 18.500h11",
        "totext" to "M4 8V4h4M20 8V4h-4M4 16v4h4M20 16v4h-4M8.500 9h7M12 9v7",
        // halaman & tampilan
        "pages" to "M7 3.500h9l4 4v12H7zM16 3.500v4h4M4 7v14h12",
        "map" to "M9 5L4 7v12l5-2 6 2 5-2V5l-5 2zM9 5v12M15 7v12",
        "whiteboard" to "M4 5h16v11H4zM9 20l3-4 3 4M8 9.500c1.500-1.500 2.500 1.500 4 0s2.500 1 4 0",
        "sticky" to "M5 5h14v9l-5 5H5zM19 14h-5v5M8.500 9h7M8.500 12h4",
        "connector" to "M4 4h6v5H4zM14 15h6v5h-6zM7 9v8.500h7M11.500 15l2.500 2.500-2.500 2.500",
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
        "theme" to circle(12f, 12f, 8f) + "M12 4v16M12 7.500l4.500 0M12 12h8M12 16.500h4.500",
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
        "duplicate" to "M9 9h11v11H9zM5 15H4V4h11v1M14.500 12v5M12 14.500h5",
        "weight" to "M4 6h16M4 11h16M4 12h16M4 16.500h16M4 17.500h16M4 18.500h16",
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
        // perpustakaan
        "home" to "M4 11l8-6.500 8 6.500M6 9.500v10h12v-10M10 19.500v-5h4v5",
        "notes" to "M6 3.500h12v17H6zM9 8h6M9 12h6M9 16h3.500",
        "grid" to "M4.500 4.500h6v6h-6zM13.500 4.500h6v6h-6zM4.500 13.500h6v6h-6zM13.500 13.500h6v6h-6z",
        "bold" to "M8 5h5a3.400 3.400 0 0 1 0 6.800H8zM8 11.800h5.800a3.600 3.600 0 0 1 0 7.200H8z",
        "italic" to "M10.500 5h6M7.500 19h6M14 5l-4 14",
        "straight" to "M4 12h16M4 8.500v7M20 8.500v7",
        "advance" to "M4 12h11M11 8l4 4-4 4M19.5 6v12",
        "underline" to "M7.500 4.500v6.500a4.500 4.500 0 0 0 9 0V4.500M6.500 20h11",
        "strike" to "M16.500 8c-.4-2-2-3.200-4.500-3.200-2.600 0-4.300 1.300-4.300 3.300 0 1.700 1.200 2.700 3 3.300M7.300 15.500c.4 2.300 2.200 3.700 4.900 3.700 2.700 0 4.600-1.400 4.600-3.500 0-.8-.3-1.500-.8-2M4.500 12h15",
        "align_start" to "M5 6h14M5 10h9M5 14h14M5 18h9",
        "align_center" to "M5 6h14M7.500 10h9M5 14h14M7.500 18h9",
        "align_end" to "M5 6h14M10 10h9M5 14h14M10 18h9",
        "bullets" to "M10 6.500h10M10 12h10M10 17.500h10" + circle(5f, 6.5f, 1.1f) + circle(5f, 12f, 1.1f) + circle(5f, 17.5f, 1.1f),
        "numbers" to "M10 6.500h10M10 12h10M10 17.500h10M3.800 5.200L5.300 4.300v4.600M3.700 15.800c.3-.7.9-1 1.500-1 .9 0 1.500.6 1.500 1.300 0 1.200-1.600 1.800-2.900 3.200h3",
        "checklist" to "M11.500 7h8.500M11.500 17h8.500M3.800 7.200l1.700 1.700 3.200-3.600M4 14.500h4.500V19H4z",
        "indent" to "M4 6h16M11 10.500h9M11 14.500h9M4 19h16M4 10l3 2.500L4 15",
        "outdent" to "M4 6h16M11 10.500h9M11 14.500h9M4 19h16M7 10l-3 2.500L7 15",
        "spacing" to "M11 6h9M11 12h9M11 18h9M5.500 5v14M3 7.500L5.500 5 8 7.500M3 16.500L5.500 19 8 16.500",
        "logout" to "M14 4.500H6.500A1.500 1.500 0 0 0 5 6v12a1.500 1.500 0 0 0 1.500 1.500H14M10.500 12H20M16.500 8.500L20 12l-3.500 3.500",
        "move" to "M12 4v16M4 12h16M9.500 6.500L12 4l2.500 2.500M9.500 17.500L12 20l2.500-2.500M6.500 9.500L4 12l2.500 2.500M17.500 9.500L20 12l-2.500 2.500",
        "list" to "M9 6h11M9 12h11M9 18h11M4.500 6h.01M4.500 12h.01M4.500 18h.01",
        "check" to "M5 12.500l4.500 4.500L19 7.500",
        "select_many" to circle(12f, 12f, 8.5f) + "M8 12.300l2.700 2.700L16 9.500",
        "folder_add" to "M3.500 6h6l2 2.500h9V19h-17zM12 11v5M9.500 13.500h5",
        "folder_open" to "M3.500 19V6h6l2 2.500h7V11M3.500 19l3-8h15l-3 8z",
        "image_add" to "M13 5H4v14h16v-8M4 16l5-5 4 4 2.500-2.500L20 17M18 3v6M15 6h6",
        "template" to "M4 4.500h16v15H4zM4 9.500h16M10 9.500v10",
        "sketchbook" to "M6.500 4.500H19v15H6.500zM4.500 8h4M4.500 12h4M4.500 16h4M11 14.500c1.500-5 2.500 1.500 5-3.500",
        "pin" to "M9 4h6l-1 6 3 3.500H7l3-3.500zM12 13.500V20",
        "grip" to circle(9f, 6f, .9f) + circle(15f, 6f, .9f) + circle(9f, 12f, .9f) + circle(15f, 12f, .9f) + circle(9f, 18f, .9f) + circle(15f, 18f, .9f),
        "swap" to "M7 5v13M4 15l3 3 3-3M17 19V6M14 9l3-3 3 3",
        "swap_side" to "M5 7h13M15 4l3 3-3 3M19 17H6M9 14l-3 3 3 3",
        "down" to "M6 9.500l6 6 6-6",
        "up" to "M6 14.500l6-6 6 6",
        "minus" to "M5 12h14",
        "sidebar" to "M4 5h16v14H4zM9.500 5v14",
        "bookmark" to "M7 4h10v16l-5-4-5 4z",
        "outline" to "M4 6h16M8 12h12M12 18h8M4 12h.01M8 18h.01",
        "eye" to "M2.500 12C5 7.500 8.200 5.300 12 5.300s7 2.200 9.500 6.700c-2.500 4.500-5.700 6.700-9.500 6.700S5 16.500 2.500 12z" + circle(12f, 12f, 2.8f),
        "eye_off" to "M4 4l16 16M9.500 5.600a9.500 9.500 0 0 1 2.500-.3c3.800 0 7 2.200 9.500 6.700a17 17 0 0 1-2.600 3.400M6.500 7.200A16 16 0 0 0 2.500 12c2.500 4.500 5.700 6.700 9.500 6.700 1.500 0 2.900-.3 4.200-1M10 10a2.800 2.800 0 0 0 4 4",
        "camera" to "M4 7.500h3.500L9 5h6l1.500 2.500H20V19H4z" + circle(12f, 13f, 3.5f),
        // pena
        "fountain" to "M12 3l4.800 9-3.300 6h-3l-3.300-6zM12 3v8.300M9.500 21h5" + circle(12f, 12.7f, 1.3f),
        "gel" to "M9.500 3.500h5v11L12 20l-2.500-5.500zM9.500 14.500h5M9.500 7h5",
        "fineliner" to "M9 3.500h6v9L13.300 16h-2.600L9 12.500zM12 16v4.500M9 8h6",
        "marker" to "M7.500 3.500h9v8.500l-2 2.500h-5l-2-2.500zM9.500 14.500v5.500l5-2.500v-3M7.500 8h9",
        "calligraphy" to "M8.500 3.500h7V12l1.500 3H7l1.500-3zM7.500 15l9 5V15M8.500 8h7",
        "mechanical" to "M10 5.500h4v10l-2 4-2-4zM11 5.500V3h2v2.500M10 9h4M12 19.500V21.500",
        "airbrush" to "M10 9h7l3 3v7h-4l-1-3h-5zM10 9v7M6.500 9h.01M6.500 12.500h.01M6.500 16h.01M3.500 10.700h.01M3.500 14.300h.01",
        "hand" to "M8 13V6.500a1.500 1.500 0 0 1 3 0V11M11 11V5a1.500 1.500 0 0 1 3 0v6M14 11V6.500a1.500 1.500 0 0 1 3 0v7a7 7 0 0 1-7 7c-2.200 0-3.600-.9-4.800-2.700L3.300 14.500a1.500 1.500 0 0 1 2.500-1.700L8 15",
        "ruler" to "M3 8.500h18v7H3zM6.500 8.500V11M10 8.500V12M13.500 8.500V11M17 8.500V12",
        "laser" to "M4 20l8.500-8.500M16.500 2.500V4M21.500 7.500H20M20 4l-1 1M20 11l-1-1M13 4l1 1" + circle(16.5f, 7.5f, 1.8f),
        "stylus" to "M5 19l1.200-4L15 6.200 17.800 9 9 17.800zM17 3a4 4 0 0 1 4 4",
        "gesture" to "M4.500 17C6.500 11 8.500 8 10 9s-2 6 0 6.500 3-6 5-5.500-.5 4.500 1 5 2.500-1 3.500-2.500",
        "crop" to "M7 3v14h14M3 7h14v14",
        "rotate" to "M19.500 12a7.500 7.500 0 1 1-2.200-5.300L20 9.500M20 4.500v5h-5",
        "rotate_left" to "M4.500 12a7.500 7.500 0 1 0 2.200-5.300L4 9.500M4 4.500v5h5",
        "flip" to "M12 3v18M9 7.500L3.500 17H9zM15 7.500l5.500 9.500H15z",
        "group" to "M4 4h9v9H4zM11 16v4h9v-9h-4",
        "to_front" to "M8 8h12v12H8zM5 13V4h9M14 17v-6M11.500 13.500L14 11l2.500 2.500",
        "to_back" to "M4 4h12v12H4zM19 11v9h-9M10 7v6M7.500 10.500L10 13l2.500-2.500",
        // tampilan & status
        "fit" to "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5M9 9h6v6H9z",
        "fit_width" to "M3.500 5v14M20.500 5v14M7 12h10M7 12l2.500-2.500M7 12l2.500 2.500M17 12l-2.500-2.500M17 12l-2.500 2.500",
        "expand" to "M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5",
        "shrink" to "M9 4v5H4M20 9h-5V4M15 20v-5h5M4 15h5v5",
        "read" to "M12 6.500C10 5 7 4.500 3.500 5v13c3.500-.5 6.500 0 8.500 1.500 2-1.500 5-2 8.500-1.500V5C17 4.500 14 5 12 6.500zM12 6.500v13",
        "sun" to circle(12f, 12f, 4f) + "M12 2.500v2M12 19.500v2M2.500 12h2M19.500 12h2M5.300 5.300l1.400 1.400M17.300 17.300l1.400 1.400M5.300 18.700l1.400-1.400M17.300 6.700l1.400-1.400",
        "moon" to "M20 14.500A8.500 8.500 0 0 1 9.500 4 8.500 8.500 0 1 0 20 14.500z",
        "screen" to "M4 5h16v11H4zM9 20h6M12 16v4",
        "flow_down" to "M5.500 3.500h13v10h-13zM8.500 7h7M8.500 10h4M12 16.500v4.500M9.500 18.500l2.500 2.500l2.500-2.500",
        "flow_side" to "M3.500 5h10v14h-10zM6.500 9h4M6.500 12h4M16.500 12h4.500M18.500 9.500l2.500 2.500l-2.500 2.500",
        "flow_spread" to "M3.500 5.500h17v13h-17zM12 5.500v13M6.500 9.500h2.500M15 9.500h2.500",
        "flow_single" to "M6 3.500h12v17H6zM9.500 8h5M9.500 12h5",
        "cloud_ok" to "M7 18.500a4 4 0 0 1-.5-8 5.500 5.500 0 0 1 10.700 1A3.500 3.500 0 0 1 17 18.500zM9.500 14l2 2 3.500-3.500",
        "cloud_off" to "M4 4l16 16M7 18.500a4 4 0 0 1-.5-8c.2-.9.6-1.700 1.200-2.400M10.500 6.200a5.500 5.500 0 0 1 6.700 5.300 3.500 3.500 0 0 1 3 4.500M7 18.500h10",
        "replay" to "M5 5v5h5M5.500 9.500A7.500 7.500 0 1 1 4.500 13",
        "news" to "M3 16c1.300-5 3-8.500 4.500-8s-1.300 7.500.7 7.500 2.300-3.500 3.800-3.500M15 9.500l6 4-6 4z",
        "questions" to circle(12f, 12f, 8.5f) + "M9.500 9.800a2.500 2.500 0 1 1 3.600 2.200c-.700.400-1.100.900-1.100 1.700M12 16.500h.01",
        "info" to circle(12f, 12f, 8.5f) + "M12 11v5M12 8h.01",
        "warning" to "M12 4l9 16H3zM12 10v4.500M12 17.200h.01",
        "shield" to "M12 3.500l7 2.500v5.500c0 4.500-3 7.500-7 9-4-1.500-7-4.500-7-9V6zM9 12l2 2 4-4",
        "language" to circle(12f, 12f, 8.5f) + "M3.500 12h17M12 3.500c3.200 3 3.200 14 0 17M12 3.500c-3.200 3-3.200 14 0 17",
        "storage" to "M4 6c0-1.400 3.600-2.500 8-2.500S20 4.600 20 6v12c0 1.400-3.600 2.500-8 2.500S4 19.400 4 18zM4 6c0 1.400 3.600 2.500 8 2.500S20 7.400 20 6M4 12c0 1.400 3.600 2.500 8 2.500s8-1.100 8-2.500",
        "keyboard" to "M3 7h18v11H3zM6.500 10.500h.01M10 10.500h.01M14 10.500h.01M17.500 10.500h.01M8 14.500h8",
        "minimap" to "M4 5h16v14H4zM12.500 12H17v4h-4.500z",
        // bintang & penanda berisi: lihat [solid]
        "star_fill" to "M12 3.500l2.500 5.300 5.800.7-4.300 4 1.100 5.700-5.100-2.800-5.100 2.800L8 13.500l-4.300-4 5.800-.7z",
        "bookmark_fill" to "M7 4h10v16l-5-4-5 4z",
        "pin_fill" to "M9 4h6l-1 6 3 3.500H7l3-3.500zM12 13.500V20",
        "play_fill" to "M9 6l9 6-9 6z",
        "stop" to "M7.500 7.500h9v9h-9z",
        "enter" to "M19 6v5a3 3 0 0 1-3 3H5M9 10l-4 4 4 4",
    )

    /** Ikon yang bidangnya diisi: tanda "sudah aktif" untuk favorit, penanda halaman, dan sematan. */
    private val solid = setOf("star_fill", "bookmark_fill", "pin_fill", "play_fill", "stop")

    val ids: Set<String> get() = paths.keys
    private val cache = HashMap<String, ImageVector>()

    fun pathData(id: String): String? = paths[id]

    fun of(id: String): ImageVector = cache.getOrPut(id) {
        ImageVector.Builder(name = id, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = PathParser().parsePathString(paths[id] ?: paths.getValue("more")).toNodes(),
                fill = if (id in solid) SolidColor(Color.Black) else null,
                stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            ).build()
    }
}

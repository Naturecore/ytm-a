package com.ytma.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Line icons from Lucide (https://lucide.dev, ISC licence, see third_party/lucide-LICENSE.txt),
 * converted from SVG to path data so no icon library ships with the APK.
 * Drawn as 1.5 px strokes on a 24 grid (Lucide's default is 2) for a lighter, print-like look.
 * Regenerate with scripts/lucide2kt.py.
 */
object AppIcons {
    private fun icon(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach {
                addPath(
                    addPathNodes(it),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.5f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    val Play = icon(
        "play",
        "M5 5a2 2 0 0 1 3.008-1.728l11.997 6.998a2 2 0 0 1 .003 3.458l-12 7A2 2 0 0 1 5 19z",
    )
    val Pause = icon(
        "pause",
        "M15.0,3.0h3.0a1.0,1.0 0 0 1 1.0,1.0v16.0a1.0,1.0 0 0 1 -1.0,1.0h-3.0a1.0,1.0 0 0 1 -1.0,-1.0v-16.0a1.0,1.0 0 0 1 1.0,-1.0z",
        "M6.0,3.0h3.0a1.0,1.0 0 0 1 1.0,1.0v16.0a1.0,1.0 0 0 1 -1.0,1.0h-3.0a1.0,1.0 0 0 1 -1.0,-1.0v-16.0a1.0,1.0 0 0 1 1.0,-1.0z",
    )
    val Next = icon(
        "skip-forward",
        "M21 4v16",
        "M6.029 4.285A2 2 0 0 0 3 6v12a2 2 0 0 0 3.029 1.715l9.997-5.998a2 2 0 0 0 .003-3.432z",
    )
    val Previous = icon(
        "skip-back",
        "M17.971 4.285A2 2 0 0 1 21 6v12a2 2 0 0 1-3.029 1.715l-9.997-5.998a2 2 0 0 1-.003-3.432z",
        "M3 20V4",
    )
    val Shuffle = icon(
        "shuffle",
        "m18 14 4 4-4 4",
        "m18 2 4 4-4 4",
        "M2 18h1.973a4 4 0 0 0 3.3-1.7l5.454-8.6a4 4 0 0 1 3.3-1.7H22",
        "M2 6h1.972a4 4 0 0 1 3.6 2.2",
        "M22 18h-6.041a4 4 0 0 1-3.3-1.8l-.359-.45",
    )
    val Repeat = icon(
        "repeat",
        "m17 2 4 4-4 4",
        "M3 11v-1a4 4 0 0 1 4-4h14",
        "m7 22-4-4 4-4",
        "M21 13v1a4 4 0 0 1-4 4H3",
    )
    val RepeatOne = icon(
        "repeat-1",
        "m17 2 4 4-4 4",
        "M3 11v-1a4 4 0 0 1 4-4h14",
        "m7 22-4-4 4-4",
        "M21 13v1a4 4 0 0 1-4 4H3",
        "M11 10h1v4",
    )
    val PlayNext = icon(
        "list-start",
        "M3 5h6",
        "M3 12h13",
        "M3 19h13",
        "m16 8-3-3 3-3",
        "M21 19V7a2 2 0 0 0-2-2h-6",
    )
    val History = icon(
        "history",
        "M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8",
        "M3 3v5h5",
        "M12 7v5l4 2",
    )
    val ChevronDown = icon(
        "chevron-down",
        "m6 9 6 6 6-6",
    )
    val Back = icon(
        "arrow-left",
        "m12 19-7-7 7-7",
        "M19 12H5",
    )
    val Download = icon(
        "download",
        "M12 15V3",
        "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4",
        "m7 10 5 5 5-5",
    )
    /** Downloaded. Lucide has no filled variant of download, so this is its circle-arrow-down. */
    val Downloaded = icon(
        "circle-arrow-down",
        "M2.0,12.0a10.0,10.0 0 1,0 20.0,0a10.0,10.0 0 1,0 -20.0,0z",
        "M12 8v8",
        "m8 12 4 4 4-4",
    )
    val Lyrics = icon(
        "mic-vocal",
        "m11 7.601-5.994 8.19a1 1 0 0 0 .1 1.298l.817.818a1 1 0 0 0 1.314.087L15.09 12",
        "M16.5 21.174C15.5 20.5 14.372 20 13 20c-2.058 0-3.928 2.356-6 2s-2.775-3.369-1.5-4.5",
        "M11.0,7.0a5.0,5.0 0 1,0 10.0,0a5.0,5.0 0 1,0 -10.0,0z",
    )
    val Sleep = icon(
        "moon",
        "M20.985 12.486a9 9 0 1 1-9.473-9.472c.405-.022.617.46.402.803a6 6 0 0 0 8.268 8.268c.344-.215.825-.004.803.401",
    )
    val Settings = icon(
        "settings",
        "M9.671 4.136a2.34 2.34 0 0 1 4.659 0 2.34 2.34 0 0 0 3.319 1.915 2.34 2.34 0 0 1 2.33 4.033 2.34 2.34 0 0 0 0 3.831 2.34 2.34 0 0 1-2.33 4.033 2.34 2.34 0 0 0-3.319 1.915 2.34 2.34 0 0 1-4.659 0 2.34 2.34 0 0 0-3.32-1.915 2.34 2.34 0 0 1-2.33-4.033 2.34 2.34 0 0 0 0-3.831A2.34 2.34 0 0 1 6.35 6.051a2.34 2.34 0 0 0 3.319-1.915",
        "M9.0,12.0a3.0,3.0 0 1,0 6.0,0a3.0,3.0 0 1,0 -6.0,0z",
    )
    val AddToQueue = icon(
        "list-end",
        "M16 5H3",
        "M16 12H3",
        "M9 19H3",
        "m16 16-3 3 3 3",
        "M21 5v12a2 2 0 0 1-2 2h-6",
    )
    val AddToPlaylist = icon(
        "list-plus",
        "M16 5H3",
        "M11 12H3",
        "M16 19H3",
        "M18 9v6",
        "M21 12h-6",
    )
    val Plus = icon(
        "plus",
        "M5 12h14",
        "M12 5v14",
    )
    val Queue = icon(
        "list-music",
        "M16 5H3",
        "M11 12H3",
        "M11 19H3",
        "M21 16V5",
        "M15.0,16.0a3.0,3.0 0 1,0 6.0,0a3.0,3.0 0 1,0 -6.0,0z",
    )
    val Grip = icon(
        "grip-vertical",
        "M8.0,12.0a1.0,1.0 0 1,0 2.0,0a1.0,1.0 0 1,0 -2.0,0z",
        "M8.0,5.0a1.0,1.0 0 1,0 2.0,0a1.0,1.0 0 1,0 -2.0,0z",
        "M8.0,19.0a1.0,1.0 0 1,0 2.0,0a1.0,1.0 0 1,0 -2.0,0z",
        "M14.0,12.0a1.0,1.0 0 1,0 2.0,0a1.0,1.0 0 1,0 -2.0,0z",
        "M14.0,5.0a1.0,1.0 0 1,0 2.0,0a1.0,1.0 0 1,0 -2.0,0z",
        "M14.0,19.0a1.0,1.0 0 1,0 2.0,0a1.0,1.0 0 1,0 -2.0,0z",
    )
    val Close = icon(
        "x",
        "M18 6 6 18",
        "m6 6 12 12",
    )
    val Home = icon(
        "house",
        "M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8",
        "M3 10a2 2 0 0 1 .709-1.528l7-6a2 2 0 0 1 2.582 0l7 6A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z",
    )
    val Search = icon(
        "search",
        "m21 21-4.34-4.34",
        "M3.0,11.0a8.0,8.0 0 1,0 16.0,0a8.0,8.0 0 1,0 -16.0,0z",
    )
    val Library = icon(
        "library",
        "m16 6 4 14",
        "M12 6v14",
        "M8 8v12",
        "M4 4v16",
    )
    val SignOut = icon(
        "log-out",
        "m16 17 5-5-5-5",
        "M21 12H9",
        "M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4",
    )
    val Theme = icon(
        "sun-moon",
        "M12 2v2",
        "M14.837 16.385a6 6 0 1 1-7.223-7.222c.624-.147.97.66.715 1.248a4 4 0 0 0 5.26 5.259c.589-.255 1.396.09 1.248.715",
        "M16 12a4 4 0 0 0-4-4",
        "m19 5-1.256 1.256",
        "M20 12h2",
    )
}

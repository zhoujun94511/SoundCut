package com.soundcut.app.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Lightweight local Material-style 24dp vector icons used across SoundCut.
 * Replaces `material-icons-extended` (~11 MB DEX overhead) with only the icons we render.
 */
object AppIcons {

    private fun icon(
        name: String,
        autoMirror: Boolean = false,
        block: PathBuilder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror,
    ).apply {
        path(
            fill = SolidColor(Color.Black),
            fillAlpha = 1f,
            stroke = null,
            strokeAlpha = 1f,
            strokeLineWidth = 1f,
            strokeLineCap = StrokeCap.Butt,
            strokeLineJoin = StrokeJoin.Bevel,
            strokeLineMiter = 1f,
            pathFillType = PathFillType.NonZero,
            pathBuilder = block,
        )
    }.build()

    val GraphicEq: ImageVector by lazy {
        icon("GraphicEq") {
            // 5 vertical rounded soundwave bars
            moveTo(7f, 18f); horizontalLineToRelative(2f); verticalLineTo(6f); horizontalLineTo(7f); verticalLineToRelative(12f); close()
            moveTo(11f, 22f); horizontalLineToRelative(2f); verticalLineTo(2f); horizontalLineToRelative(-2f); verticalLineToRelative(20f); close()
            moveTo(3f, 14f); horizontalLineToRelative(2f); verticalLineToRelative(-4f); horizontalLineTo(3f); verticalLineToRelative(4f); close()
            moveTo(15f, 18f); horizontalLineToRelative(2f); verticalLineTo(6f); horizontalLineToRelative(-2f); verticalLineToRelative(12f); close()
            moveTo(19f, 10f); verticalLineToRelative(4f); horizontalLineToRelative(2f); verticalLineToRelative(-4f); horizontalLineToRelative(-2f); close()
        }
    }

    val LibraryMusic: ImageVector by lazy {
        icon("LibraryMusic") {
            moveTo(20f, 2f); horizontalLineTo(8f)
            curveTo(6.9f, 2f, 6f, 2.9f, 6f, 4f); verticalLineToRelative(12f)
            curveTo(6f, 17.1f, 6.9f, 18f, 8f, 18f); horizontalLineToRelative(12f)
            curveTo(21.1f, 18f, 22f, 17.1f, 22f, 16f); verticalLineTo(4f)
            curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f); close()
            moveTo(18f, 7f); horizontalLineToRelative(-3f); verticalLineToRelative(5.5f)
            curveTo(15f, 13.88f, 13.88f, 15f, 12.5f, 15f)
            reflectiveCurveTo(10f, 13.88f, 10f, 12.5f)
            reflectiveCurveTo(11.12f, 10f, 12.5f, 10f)
            curveTo(13.07f, 10f, 13.58f, 10.19f, 14f, 10.51f); verticalLineTo(5f); horizontalLineToRelative(4f); verticalLineToRelative(2f); close()
            moveTo(4f, 6f); horizontalLineTo(2f); verticalLineToRelative(14f)
            curveTo(2f, 21.1f, 2.9f, 22f, 4f, 22f); horizontalLineToRelative(14f); verticalLineToRelative(-2f)
            horizontalLineTo(4f); verticalLineTo(6f); close()
        }
    }

    val PhotoLibrary: ImageVector by lazy {
        icon("PhotoLibrary") {
            moveTo(22f, 16f); verticalLineTo(4f)
            curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f); horizontalLineTo(8f)
            curveTo(6.9f, 2f, 6f, 2.9f, 6f, 4f); verticalLineToRelative(12f)
            curveTo(6f, 17.1f, 6.9f, 18f, 8f, 18f); horizontalLineToRelative(12f)
            curveTo(21.1f, 18f, 22f, 17.1f, 22f, 16f); close()
            moveTo(11f, 12f); lineToRelative(2.03f, 2.71f); lineTo(16f, 11f); lineToRelative(4f, 5f); horizontalLineTo(8f); lineToRelative(3f, -4f); close()
            moveTo(2f, 6f); verticalLineToRelative(14f)
            curveTo(2f, 21.1f, 2.9f, 22f, 4f, 22f); horizontalLineToRelative(14f); verticalLineToRelative(-2f)
            horizontalLineTo(4f); verticalLineTo(6f); horizontalLineTo(2f); close()
        }
    }

    val FolderOpen: ImageVector by lazy {
        icon("FolderOpen") {
            moveTo(20f, 6f); horizontalLineToRelative(-8f); lineToRelative(-2f, -2f); horizontalLineTo(4f)
            curveTo(2.9f, 4f, 2.01f, 4.9f, 2.01f, 6f); lineTo(2f, 18f)
            curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f); horizontalLineToRelative(16f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f); verticalLineTo(8f)
            curveTo(22f, 6.9f, 21.1f, 6f, 20f, 6f); close()
            moveTo(20f, 18f); horizontalLineTo(4f); verticalLineTo(8f); horizontalLineToRelative(16f); verticalLineToRelative(10f); close()
        }
    }

    val ContentCut: ImageVector by lazy {
        icon("ContentCut") {
            moveTo(9.64f, 7.64f)
            curveTo(9.87f, 7.14f, 10f, 6.59f, 10f, 6f)
            curveTo(10f, 3.79f, 8.21f, 2f, 6f, 2f)
            reflectiveCurveTo(2f, 3.79f, 2f, 6f)
            reflectiveCurveTo(3.79f, 10f, 6f, 10f)
            curveTo(6.59f, 10f, 7.14f, 9.87f, 7.64f, 9.64f); lineTo(10f, 12f); lineToRelative(-2.36f, 2.36f)
            curveTo(7.14f, 14.13f, 6.59f, 14f, 6f, 14f)
            curveTo(3.79f, 14f, 2f, 15.79f, 2f, 18f)
            reflectiveCurveTo(3.79f, 22f, 6f, 22f)
            reflectiveCurveTo(10f, 20.21f, 10f, 18f)
            curveTo(10f, 17.41f, 9.87f, 16.86f, 9.64f, 16.36f); lineTo(12f, 14f); lineToRelative(7f, 7f); horizontalLineToRelative(3f); verticalLineToRelative(-1f); lineTo(9.64f, 7.64f); close()
            moveTo(6f, 8f); curveTo(4.9f, 8f, 4f, 7.11f, 4f, 6f); reflectiveCurveTo(4.9f, 4f, 6f, 4f); reflectiveCurveTo(8f, 4.89f, 8f, 6f); reflectiveCurveTo(7.1f, 8f, 6f, 8f); close()
            moveTo(6f, 20f); curveTo(4.9f, 20f, 4f, 19.11f, 4f, 18f); reflectiveCurveTo(4.9f, 16f, 6f, 16f); reflectiveCurveTo(8f, 16.89f, 8f, 18f); reflectiveCurveTo(7.1f, 20f, 6f, 20f); close()
            moveTo(12f, 12.5f); curveTo(11.72f, 12.5f, 11.5f, 12.28f, 11.5f, 12f); reflectiveCurveTo(11.72f, 11.5f, 12f, 11.5f); reflectiveCurveTo(12.5f, 11.72f, 12.5f, 12f); reflectiveCurveTo(12.28f, 12.5f, 12f, 12.5f); close()
            moveTo(19f, 3f); lineToRelative(-6f, 6f); lineToRelative(2f, 2f); lineToRelative(7f, -7f); verticalLineTo(3f); horizontalLineToRelative(-3f); close()
        }
    }

    val LibraryAdd: ImageVector by lazy {
        icon("LibraryAdd") {
            moveTo(4f, 6f); horizontalLineTo(2f); verticalLineToRelative(14f)
            curveTo(2f, 21.1f, 2.9f, 22f, 4f, 22f); horizontalLineToRelative(14f); verticalLineToRelative(-2f)
            horizontalLineTo(4f); verticalLineTo(6f); close()
            moveTo(20f, 2f); horizontalLineTo(8f)
            curveTo(6.9f, 2f, 6f, 2.9f, 6f, 4f); verticalLineToRelative(12f)
            curveTo(6f, 17.1f, 6.9f, 18f, 8f, 18f); horizontalLineToRelative(12f)
            curveTo(21.1f, 18f, 22f, 17.1f, 22f, 16f); verticalLineTo(4f)
            curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f); close()
            moveTo(19f, 11f); horizontalLineToRelative(-4f); verticalLineToRelative(4f); horizontalLineToRelative(-2f)
            verticalLineToRelative(-4f); horizontalLineTo(9f); verticalLineTo(9f); horizontalLineToRelative(4f)
            verticalLineTo(5f); horizontalLineToRelative(2f); verticalLineToRelative(4f); horizontalLineToRelative(4f); verticalLineToRelative(2f); close()
        }
    }

    val VolumeUp: ImageVector by lazy {
        icon("VolumeUp", autoMirror = true) {
            moveTo(3f, 9f); verticalLineToRelative(6f); horizontalLineToRelative(4f); lineToRelative(5f, 5f); verticalLineTo(4f); lineTo(7f, 9f); horizontalLineTo(3f); close()
            moveTo(16.5f, 12f); curveTo(16.5f, 10.23f, 15.48f, 8.71f, 14f, 7.97f); verticalLineToRelative(8.05f)
            curveTo(15.48f, 15.29f, 16.5f, 13.77f, 16.5f, 12f); close()
            moveTo(14f, 3.23f); verticalLineToRelative(2.06f)
            curveTo(16.89f, 6.15f, 19f, 8.83f, 19f, 12f); reflectiveCurveToRelative(-2.11f, 5.85f, -5f, 6.71f); verticalLineToRelative(2.06f)
            curveTo(18.01f, 19.86f, 21f, 16.28f, 21f, 12f); reflectiveCurveTo(18.01f, 4.14f, 14f, 3.23f); close()
        }
    }

    val CheckCircleOutline: ImageVector by lazy {
        icon("CheckCircleOutline") {
            moveTo(16.59f, 7.58f); lineTo(10f, 14.17f); lineToRelative(-3.59f, -3.58f); lineTo(5f, 12f); lineToRelative(5f, 5f); lineToRelative(8f, -8f); lineToRelative(-1.41f, -1.42f); close()
            moveTo(12f, 2f); curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12f); reflectiveCurveToRelative(4.48f, 10f, 10f, 10f)
            reflectiveCurveToRelative(10f, -4.48f, 10f, -10f); reflectiveCurveTo(17.52f, 2f, 12f, 2f); close()
            moveTo(12f, 20f); curveTo(7.58f, 20f, 4f, 16.42f, 4f, 12f); reflectiveCurveToRelative(3.58f, -8f, 8f, -8f)
            reflectiveCurveToRelative(8f, 3.58f, 8f, 8f); reflectiveCurveToRelative(-3.58f, 8f, -8f, 8f); close()
        }
    }

    val ErrorOutline: ImageVector by lazy {
        icon("ErrorOutline") {
            moveTo(11f, 15f); horizontalLineToRelative(2f); verticalLineToRelative(2f); horizontalLineToRelative(-2f); verticalLineToRelative(-2f); close()
            moveTo(11f, 7f); horizontalLineToRelative(2f); verticalLineToRelative(6f); horizontalLineToRelative(-2f); verticalLineTo(7f); close()
            moveTo(11.99f, 2f); curveTo(6.47f, 2f, 2f, 6.48f, 2f, 12f); reflectiveCurveToRelative(4.47f, 10f, 9.99f, 10f)
            curveTo(17.52f, 22f, 22f, 17.52f, 22f, 12f); reflectiveCurveTo(17.52f, 2f, 11.99f, 2f); close()
            moveTo(12f, 20f); curveTo(7.58f, 20f, 4f, 16.42f, 4f, 12f); reflectiveCurveToRelative(3.58f, -8f, 8f, -8f)
            reflectiveCurveToRelative(8f, 3.58f, 8f, 8f); reflectiveCurveToRelative(-3.58f, 8f, -8f, 8f); close()
        }
    }

    val PriorityHigh: ImageVector by lazy {
        icon("PriorityHigh") {
            moveTo(12f, 19f); curveTo(10.9f, 19f, 10f, 18.1f, 10f, 17f); reflectiveCurveTo(10.9f, 15f, 12f, 15f)
            reflectiveCurveTo(14f, 15.9f, 14f, 17f); reflectiveCurveTo(13.1f, 19f, 12f, 19f); close()
            moveTo(10f, 3f); horizontalLineToRelative(4f); verticalLineToRelative(10f); horizontalLineToRelative(-4f); verticalLineTo(3f); close()
        }
    }

    val Pause: ImageVector by lazy {
        icon("Pause") {
            moveTo(6f, 19f); horizontalLineToRelative(4f); verticalLineTo(5f); horizontalLineTo(6f); verticalLineToRelative(14f); close()
            moveTo(14f, 5f); verticalLineToRelative(14f); horizontalLineToRelative(4f); verticalLineTo(5f); horizontalLineToRelative(-4f); close()
        }
    }

    val Replay: ImageVector by lazy {
        icon("Replay") {
            moveTo(12f, 5f); verticalLineTo(1f); lineTo(7f, 6f); lineToRelative(5f, 5f); verticalLineTo(7f)
            curveTo(15.31f, 7f, 18f, 9.69f, 18f, 13f); reflectiveCurveToRelative(-2.69f, 6f, -6f, 6f)
            reflectiveCurveToRelative(-6f, -2.69f, -6f, -6f); horizontalLineTo(4f)
            curveTo(4f, 17.42f, 7.58f, 21f, 12f, 21f); reflectiveCurveToRelative(8f, -3.58f, 8f, -8f)
            reflectiveCurveTo(16.42f, 5f, 12f, 5f); close()
        }
    }

    val SaveAlt: ImageVector by lazy {
        icon("SaveAlt") {
            moveTo(19f, 12f); verticalLineToRelative(7f); horizontalLineTo(5f); verticalLineToRelative(-7f); horizontalLineTo(3f)
            verticalLineToRelative(7f); curveTo(3f, 20.1f, 3.9f, 21f, 5f, 21f); horizontalLineToRelative(14f)
            curveTo(20.1f, 21f, 21f, 20.1f, 21f, 19f); verticalLineToRelative(-7f); horizontalLineToRelative(-2f); close()
            moveTo(13f, 12.67f); lineToRelative(2.59f, -2.58f); lineTo(17f, 11.5f); lineToRelative(-5f, 5f); lineToRelative(-5f, -5f)
            lineToRelative(1.41f, -1.41f); lineTo(11f, 12.67f); verticalLineTo(3f); horizontalLineToRelative(2f); verticalLineToRelative(9.67f); close()
        }
    }

    val IosShare: ImageVector by lazy {
        icon("IosShare") {
            moveTo(16f, 5f); lineToRelative(-1.42f, 1.42f); lineToRelative(-1.59f, -1.59f); verticalLineTo(16f)
            horizontalLineToRelative(-1.98f); verticalLineTo(4.83f); lineTo(9.42f, 6.42f); lineTo(8f, 5f); lineToRelative(4f, -4f); lineToRelative(4f, 4f); close()
            moveTo(20f, 10f); verticalLineToRelative(11f); curveTo(20f, 22.1f, 19.1f, 23f, 18f, 23f); horizontalLineTo(6f)
            curveTo(4.89f, 23f, 4f, 22.1f, 4f, 21f); verticalLineTo(10f); curveTo(4f, 8.89f, 4.89f, 8f, 6f, 8f)
            horizontalLineToRelative(3f); verticalLineToRelative(2f); horizontalLineTo(6f); verticalLineToRelative(11f)
            horizontalLineToRelative(12f); verticalLineTo(10f); horizontalLineToRelative(-3f); verticalLineTo(8f)
            horizontalLineToRelative(3f); curveTo(19.1f, 8f, 20f, 8.89f, 20f, 10f); close()
        }
    }

    val VideoLibrary: ImageVector by lazy {
        icon("VideoLibrary") {
            moveTo(4f, 6f); horizontalLineTo(2f); verticalLineToRelative(14f)
            curveTo(2f, 21.1f, 2.9f, 22f, 4f, 22f); horizontalLineToRelative(14f); verticalLineToRelative(-2f)
            horizontalLineTo(4f); verticalLineTo(6f); close()
            moveTo(20f, 2f); horizontalLineTo(8f)
            curveTo(6.9f, 2f, 6f, 2.9f, 6f, 4f); verticalLineToRelative(12f)
            curveTo(6f, 17.1f, 6.9f, 18f, 8f, 18f); horizontalLineToRelative(12f)
            curveTo(21.1f, 18f, 22f, 17.1f, 22f, 16f); verticalLineTo(4f)
            curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f); close()
            moveTo(12f, 14.5f); verticalLineToRelative(-9f); lineToRelative(6f, 4.5f); lineToRelative(-6f, 4.5f); close()
        }
    }

    val DeleteOutline: ImageVector by lazy {
        icon("DeleteOutline") {
            moveTo(6f, 19f); curveTo(6f, 20.1f, 6.9f, 21f, 8f, 21f); horizontalLineToRelative(8f)
            curveTo(17.1f, 21f, 18f, 20.1f, 18f, 19f); verticalLineTo(7f); horizontalLineTo(6f); verticalLineToRelative(12f); close()
            moveTo(8f, 9f); horizontalLineToRelative(8f); verticalLineToRelative(10f); horizontalLineTo(8f); verticalLineTo(9f); close()
            moveTo(15.5f, 4f); lineToRelative(-1f, -1f); horizontalLineToRelative(-5f); lineToRelative(-1f, 1f)
            horizontalLineTo(5f); verticalLineToRelative(2f); horizontalLineToRelative(14f); verticalLineTo(4f); horizontalLineToRelative(-3.5f); close()
        }
    }

    val Tune: ImageVector by lazy {
        icon("Tune") {
            moveTo(3f, 17f); verticalLineToRelative(2f); horizontalLineToRelative(6f); verticalLineToRelative(-2f); horizontalLineTo(3f); close()
            moveTo(3f, 5f); verticalLineToRelative(2f); horizontalLineToRelative(10f); verticalLineTo(5f); horizontalLineTo(3f); close()
            moveTo(13f, 21f); verticalLineToRelative(-2f); horizontalLineToRelative(8f); verticalLineToRelative(-2f); horizontalLineToRelative(-8f); verticalLineToRelative(-2f); horizontalLineToRelative(-2f); verticalLineToRelative(6f); horizontalLineToRelative(2f); close()
            moveTo(7f, 9f); verticalLineToRelative(2f); horizontalLineTo(3f); verticalLineToRelative(2f); horizontalLineToRelative(4f); verticalLineToRelative(2f); horizontalLineToRelative(2f); verticalLineTo(9f); horizontalLineTo(7f); close()
            moveTo(21f, 13f); verticalLineToRelative(-2f); horizontalLineTo(11f); verticalLineToRelative(2f); horizontalLineToRelative(10f); close()
            moveTo(15f, 9f); horizontalLineToRelative(2f); verticalLineTo(7f); horizontalLineToRelative(4f); verticalLineTo(5f); horizontalLineToRelative(-4f); verticalLineTo(3f); horizontalLineToRelative(-2f); verticalLineToRelative(6f); close()
        }
    }

    val SurroundSound: ImageVector by lazy {
        icon("SurroundSound") {
            moveTo(20f, 4f); horizontalLineTo(4f)
            curveTo(2.9f, 4f, 2f, 4.9f, 2f, 6f); verticalLineToRelative(12f)
            curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f); horizontalLineToRelative(16f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f); verticalLineTo(6f)
            curveTo(22f, 4.9f, 21.1f, 4f, 20f, 4f); close()
            moveTo(20f, 18f); horizontalLineTo(4f); verticalLineTo(6f); horizontalLineToRelative(16f); verticalLineToRelative(12f); close()
            moveTo(8.29f, 15.71f); lineToRelative(1.42f, -1.42f)
            curveTo(8.63f, 13.21f, 8.63f, 11.45f, 9.71f, 10.37f); lineTo(8.29f, 8.95f)
            curveTo(6.43f, 10.81f, 6.43f, 13.85f, 8.29f, 15.71f); close()
            moveTo(12f, 10f); curveTo(10.9f, 10f, 10f, 10.9f, 10f, 12f); reflectiveCurveToRelative(0.9f, 2f, 2f, 2f)
            reflectiveCurveToRelative(2f, -0.9f, 2f, -2f); reflectiveCurveTo(13.1f, 10f, 12f, 10f); close()
            moveTo(15.71f, 8.95f); lineToRelative(-1.42f, 1.42f)
            curveTo(15.37f, 11.45f, 15.37f, 13.21f, 14.29f, 14.29f); lineToRelative(1.42f, 1.42f)
            curveTo(17.57f, 13.85f, 17.57f, 10.81f, 15.71f, 8.95f); close()
        }
    }

    val Equalizer: ImageVector by lazy {
        icon("Equalizer") {
            moveTo(10f, 20f); horizontalLineToRelative(4f); verticalLineTo(4f); horizontalLineToRelative(-4f); verticalLineToRelative(16f); close()
            moveTo(4f, 20f); horizontalLineToRelative(4f); verticalLineToRelative(-8f); horizontalLineTo(4f); verticalLineToRelative(8f); close()
            moveTo(16f, 9f); verticalLineToRelative(11f); horizontalLineToRelative(4f); verticalLineTo(9f); horizontalLineToRelative(-4f); close()
        }
    }

    val Language: ImageVector by lazy {
        icon("Language") {
            moveTo(11.99f, 2f); curveTo(6.47f, 2f, 2f, 6.48f, 2f, 12f); reflectiveCurveToRelative(4.47f, 10f, 9.99f, 10f)
            curveTo(17.52f, 22f, 22f, 17.52f, 22f, 12f); reflectiveCurveTo(17.52f, 2f, 11.99f, 2f); close()
            moveTo(18.92f, 8f); horizontalLineToRelative(-2.95f)
            curveTo(15.65f, 6.75f, 15.19f, 5.55f, 14.59f, 4.44f)
            curveTo(16.43f, 5.07f, 17.96f, 6.35f, 18.92f, 8f); close()
            moveTo(12f, 4.04f); curveTo(12.83f, 5.24f, 13.48f, 6.57f, 13.91f, 8f); horizontalLineToRelative(-3.82f)
            curveTo(10.52f, 6.57f, 11.17f, 5.24f, 12f, 4.04f); close()
            moveTo(4.26f, 14f); curveTo(4.1f, 13.36f, 4f, 12.69f, 4f, 12f); reflectiveCurveToRelative(0.1f, -1.36f, 0.26f, -2f)
            horizontalLineToRelative(3.38f); curveTo(7.56f, 10.66f, 7.5f, 11.32f, 7.5f, 12f)
            reflectiveCurveToRelative(0.06f, 1.34f, 0.14f, 2f); horizontalLineTo(4.26f); close()
            moveTo(5.08f, 16f); horizontalLineToRelative(2.95f)
            curveTo(8.35f, 17.25f, 8.81f, 18.45f, 9.41f, 19.56f)
            curveTo(7.57f, 18.93f, 6.04f, 17.66f, 5.08f, 16f); close()
            moveTo(8.03f, 8f); horizontalLineTo(5.08f)
            curveTo(6.04f, 6.34f, 7.57f, 5.07f, 9.41f, 4.44f)
            curveTo(8.81f, 5.55f, 8.35f, 6.75f, 8.03f, 8f); close()
            moveTo(12f, 19.96f); curveTo(11.17f, 18.76f, 10.52f, 17.43f, 10.09f, 16f); horizontalLineToRelative(3.82f)
            curveTo(13.48f, 17.43f, 12.83f, 18.76f, 12f, 19.96f); close()
            moveTo(14.34f, 14f); horizontalLineTo(9.66f)
            curveTo(9.57f, 13.34f, 9.5f, 12.68f, 9.5f, 12f)
            reflectiveCurveToRelative(0.07f, -1.35f, 0.16f, -2f); horizontalLineToRelative(4.68f)
            curveTo(14.43f, 10.65f, 14.5f, 11.32f, 14.5f, 12f)
            reflectiveCurveToRelative(-0.07f, 1.34f, -0.16f, 2f); close()
            moveTo(14.59f, 19.56f)
            curveTo(15.19f, 18.45f, 15.65f, 17.25f, 15.97f, 16f); horizontalLineToRelative(2.95f)
            curveTo(17.96f, 17.65f, 16.43f, 18.93f, 14.59f, 19.56f); close()
            moveTo(16.36f, 14f)
            curveTo(16.44f, 13.34f, 16.5f, 12.68f, 16.5f, 12f)
            reflectiveCurveToRelative(-0.06f, -1.34f, -0.14f, -2f); horizontalLineToRelative(3.38f)
            curveTo(19.9f, 10.64f, 20f, 11.31f, 20f, 12f)
            reflectiveCurveToRelative(-0.1f, 1.36f, -0.26f, 2f); horizontalLineToRelative(-3.38f); close()
        }
    }

    val DarkMode: ImageVector by lazy {
        icon("DarkMode") {
            moveTo(12f, 3f); curveTo(7.03f, 3f, 3f, 7.03f, 3f, 12f); reflectiveCurveToRelative(4.03f, 9f, 9f, 9f)
            reflectiveCurveToRelative(9f, -4.03f, 9f, -9f); curveTo(21f, 11.54f, 20.96f, 11.08f, 20.9f, 10.64f)
            curveTo(19.92f, 12.01f, 18.32f, 12.9f, 16.5f, 12.9f); curveTo(13.52f, 12.9f, 11.1f, 10.48f, 11.1f, 7.5f)
            curveTo(11.1f, 5.69f, 11.99f, 4.08f, 13.36f, 3.11f); curveTo(12.92f, 3.04f, 12.46f, 3f, 12f, 3f); close()
        }
    }

    val VerifiedUser: ImageVector by lazy {
        icon("VerifiedUser") {
            moveTo(12f, 1f); lineTo(3f, 5f); verticalLineToRelative(6f)
            curveTo(3f, 16.55f, 6.84f, 21.74f, 12f, 23f)
            curveTo(17.16f, 21.74f, 21f, 16.55f, 21f, 11f); verticalLineTo(5f); lineTo(12f, 1f); close()
            moveTo(10f, 17f); lineToRelative(-4f, -4f); lineToRelative(1.41f, -1.41f); lineTo(10f, 14.17f)
            lineToRelative(6.59f, -6.59f); lineTo(18f, 9f); lineToRelative(-8f, 8f); close()
        }
    }

    val AudioFile: ImageVector by lazy {
        icon("AudioFile") {
            moveTo(14f, 2f); horizontalLineTo(6f)
            curveTo(4.9f, 2f, 4.01f, 2.9f, 4.01f, 4f); lineTo(4f, 20f)
            curveTo(4f, 21.1f, 4.89f, 22f, 5.99f, 22f); horizontalLineTo(18f)
            curveTo(19.1f, 22f, 20f, 21.1f, 20f, 20f); verticalLineTo(8f); lineTo(14f, 2f); close()
            moveTo(16f, 13f); horizontalLineToRelative(-3f); verticalLineToRelative(3.75f)
            curveTo(13f, 17.99f, 11.99f, 19f, 10.75f, 19f)
            reflectiveCurveTo(8.5f, 17.99f, 8.5f, 16.75f)
            reflectiveCurveTo(9.51f, 14.5f, 10.75f, 14.5f)
            curveTo(11.17f, 14.5f, 11.55f, 14.62f, 11.88f, 14.82f); verticalLineTo(11f); horizontalLineTo(16f); verticalLineToRelative(2f); close()
            moveTo(13f, 9f); verticalLineTo(3.5f); lineTo(18.5f, 9f); horizontalLineTo(13f); close()
        }
    }

    val Edit: ImageVector by lazy {
        icon("Edit") {
            moveTo(3f, 17.25f); verticalLineTo(21f); horizontalLineToRelative(3.75f)
            lineTo(17.81f, 9.94f); lineToRelative(-3.75f, -3.75f); lineTo(3f, 17.25f); close()
            moveTo(20.71f, 7.04f); curveTo(21.1f, 6.65f, 21.1f, 6.02f, 20.71f, 5.63f)
            lineToRelative(-2.34f, -2.34f); curveTo(17.98f, 2.9f, 17.35f, 2.9f, 16.96f, 3.29f)
            lineToRelative(-1.83f, 1.83f); lineToRelative(3.75f, 3.75f); lineToRelative(1.83f, -1.83f); close()
        }
    }

    val MusicNote: ImageVector by lazy {
        icon("MusicNote") {
            moveTo(12f, 3f); verticalLineToRelative(10.55f)
            curveTo(11.41f, 13.21f, 10.73f, 13f, 10f, 13f)
            curveTo(7.79f, 13f, 6f, 14.79f, 6f, 17f); reflectiveCurveToRelative(1.79f, 4f, 4f, 4f)
            reflectiveCurveToRelative(4f, -1.79f, 4f, -4f); verticalLineTo(7f); horizontalLineToRelative(4f)
            verticalLineTo(3f); horizontalLineToRelative(-6f); close()
        }
    }

    val Search: ImageVector by lazy {
        icon("Search") {
            moveTo(15.5f, 14f); horizontalLineToRelative(-0.79f); lineToRelative(-0.28f, -0.27f)
            curveTo(15.41f, 12.59f, 16f, 11.11f, 16f, 9.5f)
            curveTo(16f, 5.91f, 13.09f, 3f, 9.5f, 3f); reflectiveCurveTo(3f, 5.91f, 3f, 9.5f)
            reflectiveCurveTo(5.91f, 16f, 9.5f, 16f)
            curveTo(11.11f, 16f, 12.59f, 15.41f, 13.73f, 14.43f); lineToRelative(0.27f, 0.28f)
            verticalLineToRelative(0.79f); lineToRelative(5f, 4.99f); lineTo(20.49f, 19f); lineToRelative(-4.99f, -5f); close()
            moveTo(9.5f, 14f); curveTo(7.01f, 14f, 5f, 11.99f, 5f, 9.5f); reflectiveCurveTo(7.01f, 5f, 9.5f, 5f)
            reflectiveCurveTo(14f, 7.01f, 14f, 9.5f); reflectiveCurveTo(11.99f, 14f, 9.5f, 14f); close()
        }
    }

    val Checklist: ImageVector by lazy {
        icon("Checklist") {
            moveTo(22f, 7f); horizontalLineToRelative(-9f); verticalLineToRelative(2f); horizontalLineToRelative(9f); verticalLineTo(7f); close()
            moveTo(22f, 15f); horizontalLineToRelative(-9f); verticalLineToRelative(2f); horizontalLineToRelative(9f); verticalLineToRelative(-2f); close()
            moveTo(5.54f, 11f); lineTo(2f, 7.46f); lineToRelative(1.41f, -1.41f); lineToRelative(2.12f, 2.12f)
            lineToRelative(4.24f, -4.24f); lineToRelative(1.41f, 1.41f); lineTo(5.54f, 11f); close()
            moveTo(5.54f, 19f); lineTo(2f, 15.46f); lineToRelative(1.41f, -1.41f); lineToRelative(2.12f, 2.12f)
            lineToRelative(4.24f, -4.24f); lineToRelative(1.41f, 1.41f); lineTo(5.54f, 19f); close()
        }
    }
}

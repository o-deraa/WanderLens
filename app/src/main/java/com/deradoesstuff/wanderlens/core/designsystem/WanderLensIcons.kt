package com.deradoesstuff.wanderlens.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The five tab icons from Figma (03 · Components, icon set): 24 dp grid, 2 dp round stroke.
 * They are tinted by the caller, so the stroke colour here is only a placeholder.
 */
object WanderLensIcons {
    private fun icon(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = block,
            )
        }.build()

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcToRelative(r, r, 0f, true, true, 2 * r, 0f)
        arcToRelative(r, r, 0f, true, true, -2 * r, 0f)
        close()
    }

    /** Compass: ring with a needle. */
    val Explore: ImageVector by lazy {
        icon("Explore") {
            circle(12f, 12f, 9f)
            moveTo(16f, 8f)
            lineTo(13.5f, 13.5f)
            lineTo(8f, 16f)
            lineTo(10.5f, 10.5f)
            close()
        }
    }

    /** Route: start dot, S-curve, end dot. */
    val Plan: ImageVector by lazy {
        icon("Plan") {
            circle(6f, 5f, 2.5f)
            circle(18f, 19f, 2.5f)
            moveTo(8.5f, 5f)
            horizontalLineTo(15f)
            arcToRelative(3.5f, 3.5f, 0f, false, true, 0f, 7f)
            horizontalLineTo(9f)
            arcToRelative(3.5f, 3.5f, 0f, false, false, 0f, 7f)
            horizontalLineTo(15.5f)
        }
    }

    /** Scan frame around a lens. */
    val Lens: ImageVector by lazy {
        icon("Lens") {
            moveTo(4f, 8f)
            verticalLineTo(6f)
            arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
            horizontalLineTo(8f)
            moveTo(16f, 4f)
            horizontalLineTo(18f)
            arcToRelative(2f, 2f, 0f, false, true, 2f, 2f)
            verticalLineTo(8f)
            moveTo(20f, 16f)
            verticalLineTo(18f)
            arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
            horizontalLineTo(16f)
            moveTo(8f, 20f)
            horizontalLineTo(6f)
            arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
            verticalLineTo(16f)
            circle(12f, 12f, 3f)
        }
    }

    /** Pennant flag, the same shape as Scout's tail. */
    val Quests: ImageVector by lazy {
        icon("Quests") {
            moveTo(5f, 21f)
            verticalLineTo(4f)
            moveTo(5f, 4f)
            horizontalLineTo(17f)
            lineTo(14.5f, 8.5f)
            lineTo(17f, 13f)
            horizontalLineTo(5f)
        }
    }

    /** Open book. */
    val Journal: ImageVector by lazy {
        icon("Journal") {
            moveTo(7f, 3f)
            horizontalLineTo(17f)
            arcToRelative(2f, 2f, 0f, false, true, 2f, 2f)
            verticalLineTo(19f)
            arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
            horizontalLineTo(7f)
            arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
            verticalLineTo(5f)
            arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
            close()
            moveTo(5f, 17f)
            horizontalLineTo(19f)
        }
    }
}

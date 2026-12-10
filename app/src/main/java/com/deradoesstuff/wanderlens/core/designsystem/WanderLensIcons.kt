package com.deradoesstuff.wanderlens.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.domain.model.QuestCategory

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

    // ---- Category and utility glyphs used by chips, rows and buttons (same 24/2 grid). ----

    /** Fork and knife (Culinary / Street food). */
    val Food: ImageVector by lazy {
        icon("Food") {
            moveTo(7f, 3f); verticalLineTo(21f)
            moveTo(4f, 3f); verticalLineTo(8f)
            arcToRelative(3f, 3f, 0f, false, false, 6f, 0f)
            verticalLineTo(3f)
            moveTo(17f, 21f); verticalLineTo(3f)
            curveTo(14.5f, 4.5f, 14f, 8f, 14f, 13f)
            horizontalLineTo(17f)
        }
    }

    /** Columned building (History). */
    val History: ImageVector by lazy {
        icon("History") {
            moveTo(3f, 9f); lineTo(12f, 4f); lineTo(21f, 9f); close()
            moveTo(5f, 9f); verticalLineTo(18f)
            moveTo(9.5f, 9f); verticalLineTo(18f)
            moveTo(14.5f, 9f); verticalLineTo(18f)
            moveTo(19f, 9f); verticalLineTo(18f)
            moveTo(3f, 21f); horizontalLineTo(21f)
            moveTo(4f, 18f); horizontalLineTo(20f)
        }
    }

    /** Camera (Photography). */
    val Camera: ImageVector by lazy {
        icon("Camera") {
            moveTo(3f, 8f)
            arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
            horizontalLineTo(8f); lineTo(9.5f, 4f); horizontalLineTo(14.5f); lineTo(16f, 6f)
            horizontalLineTo(19f)
            arcToRelative(2f, 2f, 0f, false, true, 2f, 2f)
            verticalLineTo(18f)
            arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
            horizontalLineTo(5f)
            arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
            close()
            circle(12f, 13f, 3.5f)
        }
    }

    /** Mountain (Nature). */
    val Nature: ImageVector by lazy {
        icon("Nature") {
            moveTo(3f, 20f); lineTo(9.5f, 8f); lineTo(13f, 14f); lineTo(15.5f, 10.5f); lineTo(21f, 20f); close()
            circle(17f, 5.5f, 1.5f)
        }
    }

    /** Sparkle (Culture / For you). */
    val Sparkle: ImageVector by lazy {
        icon("Sparkle") {
            moveTo(12f, 3f)
            curveTo(12.6f, 8.2f, 13.8f, 9.4f, 19f, 10f)
            curveTo(13.8f, 10.6f, 12.6f, 11.8f, 12f, 17f)
            curveTo(11.4f, 11.8f, 10.2f, 10.6f, 5f, 10f)
            curveTo(10.2f, 9.4f, 11.4f, 8.2f, 12f, 3f)
            close()
            moveTo(18f, 16f); verticalLineTo(21f)
            moveTo(15.5f, 18.5f); horizontalLineTo(20.5f)
        }
    }

    /** Gem (Hidden gems). */
    val Gem: ImageVector by lazy {
        icon("Gem") {
            moveTo(6f, 4f); horizontalLineTo(18f); lineTo(21f, 9f); lineTo(12f, 20f); lineTo(3f, 9f); close()
            moveTo(3f, 9f); horizontalLineTo(21f)
            moveTo(9f, 9f); lineTo(12f, 20f); lineTo(15f, 9f)
            moveTo(9f, 9f); lineTo(10.5f, 4f)
            moveTo(15f, 9f); lineTo(13.5f, 4f)
        }
    }

    /** Navigation arrow (Allow location, Go). */
    val Navigate: ImageVector by lazy {
        icon("Navigate") {
            moveTo(12f, 3f); lineTo(19f, 21f); lineTo(12f, 17f); lineTo(5f, 21f); close()
        }
    }

    /** Padlock (privacy, locked stamps). */
    val Lock: ImageVector by lazy {
        icon("Lock") {
            moveTo(5f, 11f); horizontalLineTo(19f); verticalLineTo(21f); horizontalLineTo(5f); close()
            moveTo(8f, 11f); verticalLineTo(7f)
            arcToRelative(4f, 4f, 0f, false, true, 8f, 0f)
            verticalLineTo(11f)
        }
    }

    /** Arrow right (CTA). */
    val ArrowRight: ImageVector by lazy {
        icon("ArrowRight") {
            moveTo(4f, 12f); horizontalLineTo(20f)
            moveTo(14f, 6f); lineTo(20f, 12f); lineTo(14f, 18f)
        }
    }

    /** Share (three connected dots). */
    val Share: ImageVector by lazy {
        icon("Share") {
            circle(18f, 5f, 2.5f)
            circle(6f, 12f, 2.5f)
            circle(18f, 19f, 2.5f)
            moveTo(8.2f, 10.8f); lineTo(15.8f, 6.2f)
            moveTo(8.2f, 13.2f); lineTo(15.8f, 17.8f)
        }
    }

    /** Flame (streak, active). */
    val Flame: ImageVector by lazy {
        icon("Flame") {
            moveTo(12f, 21f)
            curveTo(8f, 21f, 5f, 18.5f, 5f, 14.5f)
            curveTo(5f, 10.5f, 9f, 8f, 9.5f, 3f)
            curveTo(12.5f, 5f, 14f, 8f, 13.5f, 11f)
            curveTo(15f, 10.5f, 16f, 9.3f, 16.3f, 8f)
            curveTo(18f, 10f, 19f, 12.3f, 19f, 14.5f)
            curveTo(19f, 18.5f, 16f, 21f, 12f, 21f)
            close()
        }
    }

    /** Pick the glyph for a quest category. */
    fun forCategory(category: QuestCategory): ImageVector = when (category) {
        QuestCategory.EXPLORATION -> Explore
        QuestCategory.PHOTOGRAPHY -> Camera
        QuestCategory.CULINARY -> Food
        QuestCategory.HISTORY -> History
        QuestCategory.CULTURE -> Sparkle
        QuestCategory.NATURE -> Nature
    }
}

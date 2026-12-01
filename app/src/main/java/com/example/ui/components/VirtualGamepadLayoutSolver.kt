package com.example.ui.components

import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Immutable
internal data class SplitDiamondClusterGeometry(
    val boxWidthDp: Float,
    val boxHeightDp: Float,
    val topPos: Pair<Float, Float>,
    val bottomPos: Pair<Float, Float>,
    val leftPos: Pair<Float, Float>,
    val rightPos: Pair<Float, Float>
)

@Immutable
internal data class LandscapeLayoutNodeSpec(
    val id: String,
    val baseLeftPx: Float,
    val baseTopPx: Float,
    val widthPx: Float,
    val heightPx: Float,
    val rawOffsetX: Float,
    val rawOffsetY: Float,
    /** Hệ số di chuyển khi tách va chạm: 0f = cố định (thanh hệ thống), 0.35f = ít dịch (cần gạt), 1.0f = linh hoạt */
    val mobility: Float = 1.0f
)

/**
 * Bộ giải hình học chống va chạm cho tay cầm ảo:
 * 1. Tính khung hình thoi động cho cụm ABXY / D-Pad tách rời theo đúng bề ngang (widthScale) và bề dọc (heightScale)
 *    thực tế của từng nút để không bao giờ đè góc hay chồng lên nhau.
 * 2. Giải va chạm AABB đa vòng trên màn ngang cho toàn bộ các nút tự động theo đúng kích thước thực tế (scale × width × height).
 */
internal object VirtualGamepadLayoutSolver {

    fun computeDiamondClusterGeometry(
        wTop: Float,
        hTop: Float,
        wBottom: Float,
        hBottom: Float,
        wLeft: Float,
        hLeft: Float,
        wRight: Float,
        hRight: Float,
        minGapDp: Float
    ): SplitDiamondClusterGeometry {
        val gap = minGapDp.coerceAtLeast(4f)

        // Khoảng cách tâm tối thiểu theo trục ngang (X ↔ B) và trục dọc (Y ↔ A)
        val rxHoriz = (wLeft + wRight) * 0.25f + gap * 0.85f
        val ryVert = (hTop + hBottom) * 0.25f + gap * 0.85f

        // Khoảng cách tâm tối thiểu theo đường chéo giữa cặp kề nhau (Y-X, Y-B, A-X, A-B)
        // Dùng hệ số 0.78 cho nút tròn / viên thuốc giúp giữ khe hở thực tế >= minGapDp
        val diagX = maxOf(
            (wTop + wLeft) * 0.5f,
            (wTop + wRight) * 0.5f,
            (wBottom + wLeft) * 0.5f,
            (wBottom + wRight) * 0.5f
        ) * 0.78f + gap * 0.65f

        val diagY = maxOf(
            (hTop + hLeft) * 0.5f,
            (hTop + hRight) * 0.5f,
            (hBottom + hLeft) * 0.5f,
            (hBottom + hRight) * 0.5f
        ) * 0.78f + gap * 0.65f

        val rx = max(rxHoriz, diagX)
        val ry = max(ryVert, diagY)

        val leftExtent = maxOf(rx + wLeft * 0.5f, wTop * 0.5f, wBottom * 0.5f)
        val rightExtent = maxOf(rx + wRight * 0.5f, wTop * 0.5f, wBottom * 0.5f)
        val topExtent = maxOf(ry + hTop * 0.5f, hLeft * 0.5f, hRight * 0.5f)
        val bottomExtent = maxOf(ry + hBottom * 0.5f, hLeft * 0.5f, hRight * 0.5f)

        val cx = leftExtent
        val cy = topExtent

        return SplitDiamondClusterGeometry(
            boxWidthDp = leftExtent + rightExtent,
            boxHeightDp = topExtent + bottomExtent,
            topPos = (cx - wTop * 0.5f) to (cy - ry - hTop * 0.5f),
            bottomPos = (cx - wBottom * 0.5f) to (cy + ry - hBottom * 0.5f),
            leftPos = (cx - rx - wLeft * 0.5f) to (cy - hLeft * 0.5f),
            rightPos = (cx + rx - wRight * 0.5f) to (cy - hRight * 0.5f)
        )
    }

    /**
     * Giải va chạm theo hình chữ nhật thực tế (đã nhân scale, widthScale, heightScale) cho bố cục tự động trên màn ngang.
     * Trả về vector dịch bổ sung (dxPx, dyPx) cho từng node bị chồng đè hoặc tràn mép màn hình.
     */
    fun resolveLandscapeCollisions(
        nodes: List<LandscapeLayoutNodeSpec>,
        viewportW: Float,
        viewportH: Float,
        minGapPx: Float,
        marginPx: Float
    ): Map<String, Pair<Float, Float>> {
        if (nodes.isEmpty() || viewportW <= 1f || viewportH <= 1f) return emptyMap()

        val count = nodes.size
        val left = FloatArray(count)
        val top = FloatArray(count)
        val w = FloatArray(count)
        val h = FloatArray(count)
        val mob = FloatArray(count)
        val origLeft = FloatArray(count)
        val origTop = FloatArray(count)

        for (i in 0 until count) {
            val n = nodes[i]
            val l0 = n.baseLeftPx + n.rawOffsetX
            val t0 = n.baseTopPx + n.rawOffsetY
            origLeft[i] = l0
            origTop[i] = t0
            w[i] = n.widthPx.coerceAtLeast(16f)
            h[i] = n.heightPx.coerceAtLeast(16f)
            mob[i] = n.mobility
            left[i] = l0.coerceIn(marginPx, (viewportW - w[i] - marginPx).coerceAtLeast(marginPx))
            top[i] = t0.coerceIn(marginPx, (viewportH - h[i] - marginPx).coerceAtLeast(marginPx))
        }

        val halfGap = minGapPx * 0.5f
        repeat(8) {
            var anyMoved = false
            for (i in 0 until count) {
                for (j in i + 1 until count) {
                    val totalMob = mob[i] + mob[j]
                    if (totalMob <= 0.001f) continue

                    val cxI = left[i] + w[i] * 0.5f
                    val cyI = top[i] + h[i] * 0.5f
                    val cxJ = left[j] + w[j] * 0.5f
                    val cyJ = top[j] + h[j] * 0.5f

                    val reqX = (w[i] + w[j]) * 0.5f + minGapPx
                    val reqY = (h[i] + h[j]) * 0.5f + minGapPx
                    val dx = cxJ - cxI
                    val dy = cyJ - cyI

                    val overlapX = reqX - abs(dx)
                    val overlapY = reqY - abs(dy)
                    if (overlapX > 0.5f && overlapY > 0.5f) {
                        val shareI = mob[i] / totalMob
                        val shareJ = mob[j] / totalMob

                        // Ưu tiên tách theo trục ít lấn nhất; nếu lấn gần bằng nhau ưu tiên tách dọc nhẹ cho cân đối
                        if (overlapX + halfGap < overlapY) {
                            val dir = if (dx >= 0f) 1f else -1f
                            val push = overlapX + 0.5f
                            left[i] -= dir * push * shareI
                            left[j] += dir * push * shareJ
                        } else {
                            val dir = if (dy >= 0f) 1f else -1f
                            val push = overlapY + 0.5f
                            top[i] -= dir * push * shareI
                            top[j] += dir * push * shareJ
                        }
                        anyMoved = true
                    }
                }
            }

            for (i in 0 until count) {
                if (mob[i] <= 0.001f) continue
                left[i] = left[i].coerceIn(marginPx, (viewportW - w[i] - marginPx).coerceAtLeast(marginPx))
                top[i] = top[i].coerceIn(marginPx, (viewportH - h[i] - marginPx).coerceAtLeast(marginPx))
            }
            if (!anyMoved) return@repeat
        }

        val result = LinkedHashMap<String, Pair<Float, Float>>()
        for (i in 0 until count) {
            val adjX = left[i] - origLeft[i]
            val adjY = top[i] - origTop[i]
            if (abs(adjX) >= 0.5f || abs(adjY) >= 0.5f) {
                result[nodes[i].id] = adjX to adjY
            }
        }
        return result
    }
}

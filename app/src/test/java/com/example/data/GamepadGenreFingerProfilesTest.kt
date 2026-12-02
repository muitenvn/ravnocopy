package com.example.data

import com.example.ui.components.ControlOffsetValue
import com.example.ui.components.LandscapeLayoutNodeSpec
import com.example.ui.components.VirtualGamepadLayoutSolver
import com.example.ui.components.parseControlOffsetValues
import com.example.ui.components.serializeControlOffsetValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class GamepadGenreFingerProfilesTest {

    private val coreNodeIds = listOf(
        "btn_lt", "btn_lb", "btn_l3", "btn_r3", "btn_rb", "btn_rt",
        "left_stick", "dpad", "right_stick",
        "btn_a", "btn_b", "btn_x", "btn_y"
    )

    private val baseSizesDp: Map<String, Pair<Float, Float>> = mapOf(
        "btn_lt" to (62f to 36f),
        "btn_rt" to (62f to 36f),
        "btn_lb" to (54f to 34f),
        "btn_rb" to (54f to 34f),
        "btn_l3" to (40f to 30f),
        "btn_r3" to (40f to 30f),
        "left_stick" to (122f to 122f),
        "right_stick" to (122f to 122f),
        "dpad" to (104f to 104f),
        "btn_a" to (46f to 46f),
        "btn_b" to (46f to 46f),
        "btn_x" to (46f to 46f),
        "btn_y" to (46f to 46f),
        "custom_1" to (62f to 36f),
        "custom_2" to (62f to 36f)
    )

    @Test
    fun absoluteRelativeAndPixelOffsetsRoundTripCleanly() {
        val input = linkedMapOf(
            "btn_a" to ControlOffsetValue(0.855f, 0.845f, isRatio = true, isAbsolute = true),
            "btn_lt" to ControlOffsetValue(-0.05f, 0.25f, isRatio = true, isAbsolute = false),
            "left_stick" to ControlOffsetValue(42f, -18f, isRatio = false, isAbsolute = false)
        )
        val encoded = serializeControlOffsetValues(input)
        assertTrue(encoded.contains("btn_a:p0.855,0.845"))
        assertTrue(encoded.contains("btn_lt:r-0.05,0.25"))
        assertTrue(encoded.contains("left_stick:42,-18"))

        val decoded = parseControlOffsetValues(encoded)
        assertEquals(3, decoded.size)
        assertTrue(decoded["btn_a"]!!.isAbsolute)
        assertTrue(decoded["btn_a"]!!.isRatio)
        assertEquals(0.855f, decoded["btn_a"]!!.x, 0.002f)
        assertEquals(0.845f, decoded["btn_a"]!!.y, 0.002f)

        assertFalse(decoded["btn_lt"]!!.isAbsolute)
        assertTrue(decoded["btn_lt"]!!.isRatio)
        assertEquals(-0.05f, decoded["btn_lt"]!!.x, 0.002f)
        assertEquals(0.25f, decoded["btn_lt"]!!.y, 0.002f)

        assertFalse(decoded["left_stick"]!!.isAbsolute)
        assertFalse(decoded["left_stick"]!!.isRatio)
        assertEquals(42f, decoded["left_stick"]!!.x, 0.5f)
        assertEquals(-18f, decoded["left_stick"]!!.y, 0.5f)
    }

    @Test
    fun all52GenreFingerProfilesHaveCompletePositionsAndZeroCollisions() {
        val viewports = listOf(
            860f to 390f, // 20:9 phone landscape
            720f to 405f  // 16:9 phone landscape
        )

        for (genre in DetectedGameGenre.entries) {
            for (fingers in GamepadFingerCount.entries) {
                val profile = GamepadGenreFingerProfiles.buildProfile(genre, fingers)
                assertTrue("$genre/$fingers must split ABXY", profile.abxySplit)
                for (nodeId in coreNodeIds) {
                    assertTrue(
                        "$genre/$fingers missing absolute position for $nodeId",
                        profile.absolutePositions.containsKey(nodeId)
                    )
                }

                val seed = profile.toPerGameSeed(forPortrait = false)
                val parsed = parseControlOffsetValues(seed.offsets)
                for (nodeId in coreNodeIds) {
                    val v = parsed[nodeId]
                    assertTrue("$genre/$fingers serialized $nodeId must be absolute", v != null && v.isAbsolute)
                }

                for ((vw, vh) in viewports) {
                    val specs = mutableListOf<LandscapeLayoutNodeSpec>()
                    specs.add(
                        LandscapeLayoutNodeSpec(
                            id = "__system_bar_guard",
                            baseLeftPx = (vw - 232f) * 0.5f,
                            baseTopPx = 10f,
                            widthPx = 232f,
                            heightPx = 34f,
                            rawOffsetX = 0f,
                            rawOffsetY = 0f,
                            mobility = 0f
                        )
                    )
                    val activeIds = coreNodeIds + profile.customButtons.map { it.id }
                    for (nodeId in activeIds) {
                        val pos = profile.absolutePositions[nodeId] ?: continue
                        val (bw, bh) = baseSizesDp[nodeId] ?: (46f to 46f)
                        val s = profile.scales[nodeId] ?: 1.0f
                        val beh = profile.behaviors[nodeId]
                        val w = bw * s * (beh?.widthScale ?: 1.0f)
                        val h = bh * s * (beh?.heightScale ?: 1.0f)
                        specs.add(
                            LandscapeLayoutNodeSpec(
                                id = nodeId,
                                baseLeftPx = pos.first * vw - w * 0.5f,
                                baseTopPx = pos.second * vh - h * 0.5f,
                                widthPx = w,
                                heightPx = h,
                                rawOffsetX = 0f,
                                rawOffsetY = 0f,
                                mobility = if (nodeId.endsWith("_stick")) 0.35f else 0.9f
                            )
                        )
                    }

                    val deltas = VirtualGamepadLayoutSolver.resolveLandscapeCollisions(
                        nodes = specs,
                        viewportW = vw,
                        viewportH = vh,
                        minGapPx = 6f,
                        marginPx = 8f
                    )

                    // Verify resulting rects stay in-bounds and do not overlap
                    val finalRects = specs.map { sp ->
                        val (dx, dy) = deltas[sp.id] ?: (0f to 0f)
                        val l = sp.baseLeftPx + sp.rawOffsetX + dx
                        val t = sp.baseTopPx + sp.rawOffsetY + dy
                        Triple(sp.id, l to t, sp.widthPx to sp.heightPx)
                    }
                    for ((id, lt, wh) in finalRects) {
                        if (id == "__system_bar_guard") continue
                        assertTrue("$genre/$fingers $id clipped left on ${vw}x${vh}: ${lt.first}", lt.first >= 7.0f)
                        assertTrue("$genre/$fingers $id clipped top on ${vw}x${vh}: ${lt.second}", lt.second >= 7.0f)
                        assertTrue("$genre/$fingers $id clipped right on ${vw}x${vh}", lt.first + wh.first <= vw - 7.0f)
                        assertTrue("$genre/$fingers $id clipped bottom on ${vw}x${vh}", lt.second + wh.second <= vh - 7.0f)
                    }
                    for (i in finalRects.indices) {
                        for (j in i + 1 until finalRects.size) {
                            val (idA, ltA, whA) = finalRects[i]
                            val (idB, ltB, whB) = finalRects[j]
                            val cxA = ltA.first + whA.first * 0.5f
                            val cyA = ltA.second + whA.second * 0.5f
                            val cxB = ltB.first + whB.first * 0.5f
                            val cyB = ltB.second + whB.second * 0.5f
                            val overlapX = (whA.first + whB.first) * 0.5f - abs(cxA - cxB)
                            val overlapY = (whA.second + whB.second) * 0.5f - abs(cyA - cyB)
                            assertFalse(
                                "$genre/$fingers overlap between $idA and $idB on ${vw}x${vh} (ox=$overlapX, oy=$overlapY)",
                                overlapX > 2.0f && overlapY > 2.0f
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun genresHaveDistinctPositionsNotJustDifferentScales() {
        val racing4 = GamepadGenreFingerProfiles.buildProfile(DetectedGameGenre.RACING, GamepadFingerCount.FOUR)
        val fps4 = GamepadGenreFingerProfiles.buildProfile(DetectedGameGenre.FPS, GamepadFingerCount.FOUR)
        val fighting4 = GamepadGenreFingerProfiles.buildProfile(DetectedGameGenre.FIGHTING, GamepadFingerCount.FOUR)
        val platformer4 = GamepadGenreFingerProfiles.buildProfile(DetectedGameGenre.PLATFORMER, GamepadFingerCount.FOUR)
        val standard4 = GamepadGenreFingerProfiles.buildProfile(DetectedGameGenre.STANDARD, GamepadFingerCount.FOUR)

        fun dist(p1: Pair<Float, Float>, p2: Pair<Float, Float>): Float =
            hypot(p1.first - p2.first, p1.second - p2.second)

        // Racing moves right_stick far inward and repositions A/B/X/Y away from FPS & Standard
        assertTrue(
            "Racing right_stick must be meaningfully repositioned vs FPS",
            dist(racing4.absolutePositions["right_stick"]!!, fps4.absolutePositions["right_stick"]!!) >= 0.08f
        )
        assertTrue(
            "FPS btn_a (Jump) must be meaningfully repositioned vs Racing btn_a (Nitro)",
            dist(fps4.absolutePositions["btn_a"]!!, racing4.absolutePositions["btn_a"]!!) >= 0.14f
        )
        // Fighting swaps D-pad to outer-left primary spot
        assertTrue(
            "Fighting D-Pad must be left of Left Stick",
            fighting4.absolutePositions["dpad"]!!.first < fighting4.absolutePositions["left_stick"]!!.first
        )
        // Platformer places X & A horizontally side-by-side unlike Standard diamond
        assertTrue(
            "Platformer X/A positions must differ meaningfully from Standard",
            dist(platformer4.absolutePositions["btn_x"]!!, standard4.absolutePositions["btn_x"]!!) >= 0.06f
        )
    }

    @Test
    fun fingerCountsVisiblyRepositionControlsInEveryGenre() {
        for (genre in DetectedGameGenre.entries) {
            val p2 = GamepadGenreFingerProfiles.buildProfile(genre, GamepadFingerCount.TWO)
            val p3 = GamepadGenreFingerProfiles.buildProfile(genre, GamepadFingerCount.THREE)
            val p4 = GamepadGenreFingerProfiles.buildProfile(genre, GamepadFingerCount.FOUR)
            val p5 = GamepadGenreFingerProfiles.buildProfile(genre, GamepadFingerCount.FIVE)

            // 2-finger drops triggers down to thumb reach vs 4-finger top claw
            val lt2Y = p2.absolutePositions["btn_lt"]!!.second
            val lt4Y = p4.absolutePositions["btn_lt"]!!.second
            assertTrue("$genre: 2-finger LT ($lt2Y) should be much lower than 4-finger LT ($lt4Y)", lt2Y - lt4Y >= 0.15f)

            // 3-finger is asymmetric (one trigger up in claw, one down in thumb reach)
            val lt3Y = p3.absolutePositions["btn_lt"]!!.second
            val rt3Y = p3.absolutePositions["btn_rt"]!!.second
            assertTrue("$genre: 3-finger should be asymmetric (LT y=$lt3Y, RT y=$rt3Y)", abs(lt3Y - rt3Y) >= 0.10f)

            // 5-finger adds 2 upper-inner custom buttons
            assertTrue("$genre: 5-finger must provide custom_1 & custom_2", p5.customButtons.size >= 2)
        }
    }
}

package com.example.data

import com.example.cloudplay.XboxBridge
import com.example.ui.components.ControlOffsetValue
import com.example.ui.components.LandscapeLayoutNodeSpec
import com.example.ui.components.VirtualGamepadLayoutSolver
import com.example.ui.components.cappedControlMultiplier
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

    private fun baseSizeFor(nodeId: String, profile: ResolvedAutoGamepadProfile): Pair<Float, Float> {
        val customDef = profile.customButtons.firstOrNull { it.id == nodeId }
        if (customDef != null) {
            return if (customDef.isRound) {
                SmartGamepadLayoutCatalog.CUSTOM_ROUND_BASE_SIZE_DP to SmartGamepadLayoutCatalog.CUSTOM_ROUND_BASE_SIZE_DP
            } else {
                SmartGamepadLayoutCatalog.CUSTOM_PILL_BASE_WIDTH_DP to SmartGamepadLayoutCatalog.CUSTOM_PILL_BASE_HEIGHT_DP
            }
        }
        return SmartGamepadLayoutCatalog.NODE_BASE_SIZES_DP[nodeId] ?: (46f to 46f)
    }

    @Test
    fun customButtonBaseSizeMatchesSingleSourceOfTruth() {
        val expectedPill = SmartGamepadLayoutCatalog.CUSTOM_PILL_BASE_WIDTH_DP to
            SmartGamepadLayoutCatalog.CUSTOM_PILL_BASE_HEIGHT_DP
        for (id in listOf("custom_1", "custom_2", "custom_3", "custom_4")) {
            assertEquals("Unified base size for $id", expectedPill, SmartGamepadLayoutCatalog.NODE_BASE_SIZES_DP[id])
        }
    }

    @Test
    fun legacyFiveFingerPreferenceMigratesCleanlyToFour() {
        assertEquals(3, GamepadFingerCount.entries.size)
        assertEquals(GamepadFingerCount.TWO, GamepadFingerCount.fromFingers(2))
        assertEquals(GamepadFingerCount.THREE, GamepadFingerCount.fromFingers(3))
        assertEquals(GamepadFingerCount.FOUR, GamepadFingerCount.fromFingers(4))
        assertEquals(GamepadFingerCount.FOUR, GamepadFingerCount.fromFingers(5))
    }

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
    fun all39GenreFingerProfilesHaveCompletePositionsZeroCollisionsAndClearSightline() {
        val viewports = listOf(
            860f to 390f, // 20:9 phone landscape
            720f to 405f  // 16:9 phone landscape
        )

        assertEquals(13 * 3, DetectedGameGenre.entries.size * GamepadFingerCount.entries.size)

        for (genre in DetectedGameGenre.entries) {
            for (fingers in GamepadFingerCount.entries) {
                val profile = GamepadGenreFingerProfiles.buildProfile(genre, fingers)
                assertTrue("$genre/$fingers must split ABXY", profile.abxySplit)
                assertFalse("$genre/$fingers must keep unified D-Pad", profile.dpadSplit)
                assertTrue("$genre/$fingers must not hide any default Xbox button", profile.hiddenButtons.isEmpty())
                assertTrue("$genre/$fingers must leave portraitOffsets empty", profile.portraitOffsets.isEmpty())
                for (nodeId in coreNodeIds) {
                    assertTrue(
                        "$genre/$fingers missing absolute position for $nodeId",
                        profile.absolutePositions.containsKey(nodeId)
                    )
                }

                val seed = profile.toPerGameSeed(forPortrait = false)
                assertFalse("$genre/$fingers auto seed must have userEdited=false", seed.userEdited)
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
                        val (bw, bh) = baseSizeFor(nodeId, profile)
                        val s = profile.scales[nodeId] ?: 1.0f
                        val beh = profile.behaviors[nodeId]
                        val w = bw * cappedControlMultiplier(s, beh?.widthScale ?: 1.0f)
                        val h = bh * cappedControlMultiplier(s, beh?.heightScale ?: 1.0f)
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

                    // 1) Pre-solver check: raw profile coordinates must already stay in-bounds,
                    //    non-overlapping, and out of central sightline [0.35..0.65] x [0.16..0.58]
                    val sightLeft = 0.35f * vw
                    val sightRight = 0.65f * vw
                    val sightTop = 0.16f * vh
                    val sightBottom = 0.58f * vh

                    fun verifyRects(
                        stage: String,
                        rects: List<Triple<String, Pair<Float, Float>, Pair<Float, Float>>>
                    ) {
                        for ((id, lt, wh) in rects) {
                            if (id == "__system_bar_guard") continue
                            val left = lt.first
                            val top = lt.second
                            val right = left + wh.first
                            val bottom = top + wh.second
                            assertTrue("$stage $genre/$fingers $id clipped left on ${vw}x${vh}: $left", left >= 7.0f)
                            assertTrue("$stage $genre/$fingers $id clipped top on ${vw}x${vh}: $top", top >= 7.0f)
                            assertTrue("$stage $genre/$fingers $id clipped right on ${vw}x${vh}: $right", right <= vw - 7.0f)
                            assertTrue("$stage $genre/$fingers $id clipped bottom on ${vw}x${vh}: $bottom", bottom <= vh - 7.0f)

                            val sightOverlapX = minOf(right, sightRight) - maxOf(left, sightLeft)
                            val sightOverlapY = minOf(bottom, sightBottom) - maxOf(top, sightTop)
                            assertFalse(
                                "$stage $genre/$fingers $id intrudes into center sightline on ${vw}x${vh} " +
                                    "(ox=$sightOverlapX, oy=$sightOverlapY)",
                                sightOverlapX > 2.0f && sightOverlapY > 2.0f
                            )
                        }
                        for (i in rects.indices) {
                            for (j in i + 1 until rects.size) {
                                val (idA, ltA, whA) = rects[i]
                                val (idB, ltB, whB) = rects[j]
                                val cxA = ltA.first + whA.first * 0.5f
                                val cyA = ltA.second + whA.second * 0.5f
                                val cxB = ltB.first + whB.first * 0.5f
                                val cyB = ltB.second + whB.second * 0.5f
                                val overlapX = (whA.first + whB.first) * 0.5f - abs(cxA - cxB)
                                val overlapY = (whA.second + whB.second) * 0.5f - abs(cyA - cyB)
                                assertFalse(
                                    "$stage $genre/$fingers overlap between $idA and $idB on ${vw}x${vh} (ox=$overlapX, oy=$overlapY)",
                                    overlapX > 2.0f && overlapY > 2.0f
                                )
                            }
                        }
                    }

                    val preSolverRects = specs.map { sp ->
                        Triple(sp.id, sp.baseLeftPx to sp.baseTopPx, sp.widthPx to sp.heightPx)
                    }
                    verifyRects("pre-solver", preSolverRects)

                    val deltas = VirtualGamepadLayoutSolver.resolveLandscapeCollisions(
                        nodes = specs,
                        viewportW = vw,
                        viewportH = vh,
                        minGapPx = 6f,
                        marginPx = 8f
                    )

                    // 2) Post-solver check: resolved rects remain in-bounds, non-overlapping, and sightline-clear
                    val finalRects = specs.map { sp ->
                        val (dx, dy) = deltas[sp.id] ?: (0f to 0f)
                        val l = sp.baseLeftPx + sp.rawOffsetX + dx
                        val t = sp.baseTopPx + sp.rawOffsetY + dy
                        Triple(sp.id, l to t, sp.widthPx to sp.heightPx)
                    }
                    verifyRects("post-solver", finalRects)
                }
            }
        }
    }

    @Test
    fun fightingUsesCustom3AndCustom4WithoutCustom1Or2() {
        for (fingers in GamepadFingerCount.entries) {
            val profile = GamepadGenreFingerProfiles.buildProfile(DetectedGameGenre.FIGHTING, fingers)
            val ids = profile.customButtons.map { it.id }
            assertEquals("Fighting/$fingers must expose custom_3 and custom_4", listOf("custom_3", "custom_4"), ids)
            assertFalse("Fighting/$fingers must not use custom_1", ids.contains("custom_1"))
            assertFalse("Fighting/$fingers must not use custom_2", ids.contains("custom_2"))

            val c3 = profile.customButtons.first { it.id == "custom_3" }
            val c4 = profile.customButtons.first { it.id == "custom_4" }
            assertEquals(setOf(2, 0), c3.targetButtons)
            assertEquals("A+X", c3.resolvedBadge())
            assertEquals(setOf(3, 1), c4.targetButtons)
            assertEquals("B+Y", c4.resolvedBadge())

            assertTrue(
                "Fighting/$fingers D-Pad must be outer-left of Left Stick",
                profile.absolutePositions["dpad"]!!.first < profile.absolutePositions["left_stick"]!!.first
            )
        }
    }

    @Test
    fun sportsEnablesRtToggleAcrossAllFingerCounts() {
        for (fingers in GamepadFingerCount.entries) {
            val profile = GamepadGenreFingerProfiles.buildProfile(DetectedGameGenre.SPORTS, fingers)
            assertTrue("Sports/$fingers must include btn_rt in toggleButtons", "btn_rt" in profile.toggleButtons)
            val resolvedBehaviors = profile.buildBehaviorsMap()
            assertEquals(
                "Sports/$fingers btn_rt must use TOGGLE_HOLD",
                GamepadButtonPressMode.TOGGLE_HOLD,
                resolvedBehaviors["btn_rt"]?.pressMode
            )
        }
    }

    @Test
    fun racingAndSimulationUseAnalogVerticalTriggers() {
        for (fingers in GamepadFingerCount.entries) {
            val racing = GamepadGenreFingerProfiles.buildProfile(DetectedGameGenre.RACING, fingers)
            assertEquals(true, racing.analogSwipeTriggers)
            val rBeh = racing.buildBehaviorsMap()
            assertEquals(true, rBeh["btn_lt"]?.analogSwipe)
            assertEquals(true, rBeh["btn_rt"]?.analogSwipe)
            assertTrue("Racing/$fingers LT must be tall pedal", (rBeh["btn_lt"]?.heightScale ?: 1f) >= 1.42f)
            assertTrue("Racing/$fingers RT must be tall pedal", (rBeh["btn_rt"]?.heightScale ?: 1f) >= 1.48f)

            val sim = GamepadGenreFingerProfiles.buildProfile(DetectedGameGenre.SIMULATION, fingers)
            assertEquals(true, sim.analogSwipeTriggers)
            val sBeh = sim.buildBehaviorsMap()
            assertEquals(true, sBeh["btn_lt"]?.analogSwipe)
            assertEquals(true, sBeh["btn_rt"]?.analogSwipe)
            assertTrue("Simulation/$fingers LT must be narrow vertical bar", (sBeh["btn_lt"]?.widthScale ?: 1f) < 1.0f)
            assertTrue("Simulation/$fingers LT must be tall vertical bar", (sBeh["btn_lt"]?.heightScale ?: 1f) >= 1.50f)
            assertTrue("Simulation/$fingers RT must be narrow vertical bar", (sBeh["btn_rt"]?.widthScale ?: 1f) < 1.0f)
            assertTrue("Simulation/$fingers RT must be tall vertical bar", (sBeh["btn_rt"]?.heightScale ?: 1f) >= 1.50f)
            assertTrue("Simulation/$fingers LT sits at left edge", sim.absolutePositions["btn_lt"]!!.first <= 0.10f)
            assertTrue("Simulation/$fingers RT sits at right edge", sim.absolutePositions["btn_rt"]!!.first >= 0.90f)
        }
    }

    @Test
    fun userManualEditsOverrideAutoProfileAndPortraitStaysUntouched() {
        val autoProfile = GamepadGenreFingerProfiles.buildProfile(DetectedGameGenre.FPS, GamepadFingerCount.FOUR)
        val landscapeSeed = autoProfile.toPerGameSeed(forPortrait = false)
        assertFalse("Auto landscape seed must not claim userEdited", landscapeSeed.userEdited)

        // Portrait seed keeps portraitOffsets empty (portrait uses its own handheld lower-half frame)
        assertTrue(autoProfile.portraitOffsets.isEmpty())

        // A user-edited layout must never be overwritten as an untouched auto-seed
        val userEditedLayout = landscapeSeed.copy(
            offsets = "btn_rt:p0.880,0.220",
            userEdited = true
        )
        assertFalse(
            "User-edited layout must override auto-seed",
            SmartGamepadLayoutCatalog.isUntouchedV1AutoSeed(userEditedLayout)
        )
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

        assertTrue(
            "Racing right_stick must be meaningfully repositioned vs FPS",
            dist(racing4.absolutePositions["right_stick"]!!, fps4.absolutePositions["right_stick"]!!) >= 0.08f
        )
        assertTrue(
            "FPS btn_a (Jump) must be meaningfully repositioned vs Racing btn_a (Nitro)",
            dist(fps4.absolutePositions["btn_a"]!!, racing4.absolutePositions["btn_a"]!!) >= 0.14f
        )
        assertTrue(
            "Fighting D-Pad must be left of Left Stick",
            fighting4.absolutePositions["dpad"]!!.first < fighting4.absolutePositions["left_stick"]!!.first
        )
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

            // 2-finger drops triggers down to thumb reach vs 4-finger top claw
            val lt2Y = p2.absolutePositions["btn_lt"]!!.second
            val lt4Y = p4.absolutePositions["btn_lt"]!!.second
            assertTrue("$genre: 2-finger LT ($lt2Y) should be much lower than 4-finger LT ($lt4Y)", lt2Y - lt4Y >= 0.15f)

            // 3-finger is asymmetric (one trigger up in claw, one down in thumb reach)
            val lt3Y = p3.absolutePositions["btn_lt"]!!.second
            val rt3Y = p3.absolutePositions["btn_rt"]!!.second
            assertTrue("$genre: 3-finger should be asymmetric (LT y=$lt3Y, RT y=$rt3Y)", abs(lt3Y - rt3Y) >= 0.10f)
        }
    }

    @Test
    fun rlButtonCombinedScaleCappedPreventingRunawayExplosion() {
        // 90% widthScale on ergonomic LT (68x44) remains comfortably tappable (>= 60dp wide)
        val lt90Width = 68f * cappedControlMultiplier(1.0f, 0.90f)
        assertTrue("LT at 90% width should be >= 60dp, got $lt90Width", lt90Width >= 60f)

        // Even at max nodeScale (2.0) * max widthScale (1.65), combined multiplier caps at 2.15x instead of 3.3-4.4x
        assertEquals(2.15f, cappedControlMultiplier(2.0f, 1.65f), 0.001f)
        val ltMaxWidth = 68f * cappedControlMultiplier(2.0f, 1.65f)
        assertTrue("LT max width must stay bounded (<= 150dp), got $ltMaxWidth", ltMaxWidth <= 150f)
    }

    @Test
    fun adaptiveDesktopUaDropsTo720pOn4gLowEndAndDecodeRelief() {
        // 4G + AUTO -> 720p mobile stream (no 1080p Desktop UA)
        assertFalse(
            XboxBridge.shouldUseDesktopUserAgentForStream(
                forceDesktopUserAgent = true,
                lowEndDeviceMode = false,
                cellularMode = CellularOptimizationMode.AUTO,
                isCellular = true,
                isWeakWifiSignal = false,
                decodeRelief720p = false
            )
        )
        // Good Wi-Fi + AUTO -> 1080p Desktop UA
        assertTrue(
            XboxBridge.shouldUseDesktopUserAgentForStream(
                forceDesktopUserAgent = true,
                lowEndDeviceMode = false,
                cellularMode = CellularOptimizationMode.AUTO,
                isCellular = false,
                isWeakWifiSignal = false,
                decodeRelief720p = false
            )
        )
        // Good Wi-Fi + AUTO + sustained slow decoding relief -> drop to 720p
        assertFalse(
            XboxBridge.shouldUseDesktopUserAgentForStream(
                forceDesktopUserAgent = true,
                lowEndDeviceMode = false,
                cellularMode = CellularOptimizationMode.AUTO,
                isCellular = false,
                isWeakWifiSignal = false,
                decodeRelief720p = true
            )
        )
        // DATA_SAVER_HIGH_SPEED (720p Thấp) -> always 720p
        assertFalse(
            XboxBridge.shouldUseDesktopUserAgentForStream(
                forceDesktopUserAgent = true,
                lowEndDeviceMode = false,
                cellularMode = CellularOptimizationMode.DATA_SAVER_HIGH_SPEED,
                isCellular = false,
                isWeakWifiSignal = false,
                decodeRelief720p = false
            )
        )
        // Explicit HIGH mode honors 1080p even on 4G
        assertTrue(
            XboxBridge.shouldUseDesktopUserAgentForStream(
                forceDesktopUserAgent = true,
                lowEndDeviceMode = false,
                cellularMode = CellularOptimizationMode.HIGH,
                isCellular = true,
                isWeakWifiSignal = false,
                decodeRelief720p = true
            )
        )
        // Low-latency H.264 Baseline/Main preference
        assertTrue(
            XboxBridge.shouldPreferLowLatencyH264(
                lowEndDeviceMode = false,
                cellularMode = CellularOptimizationMode.AUTO,
                isCellular = true,
                isWeakWifiSignal = false,
                decodeRelief720p = false
            )
        )
        assertFalse(
            XboxBridge.shouldPreferLowLatencyH264(
                lowEndDeviceMode = false,
                cellularMode = CellularOptimizationMode.HIGH,
                isCellular = false,
                isWeakWifiSignal = false,
                decodeRelief720p = false
            )
        )
    }

    @Test
    fun sdpBitrateClampReplacesHigherExistingAsAndTiasLinesAndInsertsWhenMissing() {
        val sdpWithHighAs = "v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\nc=IN IP4 0.0.0.0\r\nb=AS:15000\r\nb=TIAS:15000000\r\na=rtpmap:96 H264/90000\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\nb=AS:128\r\n"
        val clamped = XboxBridge.clampSdpVideoBitrateKbps(sdpWithHighAs, 5000)
        assertTrue("Video b=AS must clamp to 5000", clamped.contains("b=AS:5000\r\n"))
        assertTrue("Video b=TIAS must clamp to 5000000", clamped.contains("b=TIAS:5000000\r\n"))
        assertTrue("Audio b=AS must remain untouched", clamped.contains("m=audio 9 UDP/TLS/RTP/SAVPF 111\r\nb=AS:128\r\n"))

        val sdpWithLowerAs = "v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\nc=IN IP4 0.0.0.0\r\nb=AS:3000\r\n"
        val keptLower = XboxBridge.clampSdpVideoBitrateKbps(sdpWithLowerAs, 5000)
        assertTrue("Lower existing b=AS must not be raised", keptLower.contains("b=AS:3000\r\n"))

        val sdpWithoutBandwidth = "v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\nc=IN IP4 0.0.0.0\r\na=rtpmap:96 H264/90000\r\n"
        val inserted = XboxBridge.clampSdpVideoBitrateKbps(sdpWithoutBandwidth, 4000)
        assertTrue("Missing bandwidth line must insert b=AS:4000", inserted.contains("c=IN IP4 0.0.0.0\r\nb=AS:4000\r\n"))
    }

    @Test
    fun genreSizeTiersStayCollisionFreeAcrossAll39ProfilesAndViewports() {
        val viewports = listOf(
            860f to 390f, // 20:9 phone landscape
            800f to 360f, // compact 20:9 phone landscape
            720f to 405f  // 16:9 phone landscape
        )
        assertEquals(3, GamepadGenreSizeTier.entries.size)
        assertEquals(0.86f, GamepadGenreSizeTier.SMALL.scaleMultiplier, 0.001f)
        assertEquals(1.08f, GamepadGenreSizeTier.MEDIUM.scaleMultiplier, 0.001f)
        assertEquals(1.30f, GamepadGenreSizeTier.LARGE.scaleMultiplier, 0.001f)

        for (tier in GamepadGenreSizeTier.entries) {
            for (genre in DetectedGameGenre.entries) {
                for (fingers in GamepadFingerCount.entries) {
                    val profile = GamepadGenreFingerProfiles.buildProfile(genre, fingers)
                    for ((vw, vh) in viewports) {
                        val safeCap = minOf(vw / 560f, vh / 270f).coerceIn(0.76f, 1.40f)
                        val baseScale = minOf(tier.scaleMultiplier, safeCap)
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
                            val (bw, bh) = baseSizeFor(nodeId, profile)
                            val s = (profile.scales[nodeId] ?: 1.0f) * baseScale
                            val beh = profile.behaviors[nodeId]
                            val w = bw * cappedControlMultiplier(s, beh?.widthScale ?: 1.0f)
                            val h = bh * cappedControlMultiplier(s, beh?.heightScale ?: 1.0f)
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
                        val resolved = specs.map { sp ->
                            val (dx, dy) = deltas[sp.id] ?: (0f to 0f)
                            Triple(sp.id, (sp.baseLeftPx + dx) to (sp.baseTopPx + dy), sp.widthPx to sp.heightPx)
                        }
                        for (i in resolved.indices) {
                            for (j in i + 1 until resolved.size) {
                                val (idA, ltA, whA) = resolved[i]
                                val (idB, ltB, whB) = resolved[j]
                                val cxA = ltA.first + whA.first * 0.5f
                                val cyA = ltA.second + whA.second * 0.5f
                                val cxB = ltB.first + whB.first * 0.5f
                                val cyB = ltB.second + whB.second * 0.5f
                                val ox = (whA.first + whB.first) * 0.5f - abs(cxA - cxB)
                                val oy = (whA.second + whB.second) * 0.5f - abs(cyA - cyB)
                                assertFalse(
                                    "Tier $tier $genre/$fingers overlap $idA vs $idB on ${vw}x${vh} (ox=$ox, oy=$oy)",
                                    ox > 2.5f && oy > 2.5f
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun perGameLayoutModeAndSizeTierStayIsolatedBetweenGames() {
        val cfg = AppConfig(
            gamepadLayoutMode = GamepadLayoutMode.PER_GAME,
            gamepadGenreSizeTier = GamepadGenreSizeTier.MEDIUM,
            gamepadPerGameLayoutModesJson = """{"fortnite":"GLOBAL","forza_horizon_5":"AUTO_BY_GAME"}""",
            gamepadPerGameSizeTiersJson = """{"forza_horizon_5":"LARGE","street_fighter_6":"SMALL"}"""
        )

        // Switching Forza to AUTO_BY_GAME must never hijack Fortnite away from GLOBAL
        assertEquals(GamepadLayoutMode.GLOBAL, SettingsRepository.getEffectiveGamepadLayoutMode("Fortnite", cfg))
        assertEquals(GamepadLayoutMode.AUTO_BY_GAME, SettingsRepository.getEffectiveGamepadLayoutMode("Forza Horizon 5", cfg))
        assertEquals(GamepadLayoutMode.PER_GAME, SettingsRepository.getEffectiveGamepadLayoutMode("Halo Infinite", cfg))

        // Per-game Small/Medium/Large tiers stay strictly isolated per game with MEDIUM default
        assertEquals(GamepadGenreSizeTier.LARGE, SettingsRepository.getEffectiveGamepadGenreSizeTier("Forza Horizon 5", cfg))
        assertEquals(GamepadGenreSizeTier.SMALL, SettingsRepository.getEffectiveGamepadGenreSizeTier("Street Fighter 6", cfg))
        assertEquals(GamepadGenreSizeTier.MEDIUM, SettingsRepository.getEffectiveGamepadGenreSizeTier("Halo Infinite", cfg))

        // Round-trip serialization preserves existing games when updating another game
        val updatedModes = SettingsRepository.parseFlatStringMapJson(cfg.gamepadPerGameLayoutModesJson)
        updatedModes[SettingsRepository.normalizeGameLayoutKey("Halo Infinite")] = GamepadLayoutMode.AUTO_BY_GAME.name
        val roundTrippedCfg = cfg.copy(
            gamepadPerGameLayoutModesJson = SettingsRepository.serializeFlatStringMapJson(updatedModes)
        )
        assertEquals(GamepadLayoutMode.GLOBAL, SettingsRepository.getEffectiveGamepadLayoutMode("Fortnite", roundTrippedCfg))
        assertEquals(GamepadLayoutMode.AUTO_BY_GAME, SettingsRepository.getEffectiveGamepadLayoutMode("Halo Infinite", roundTrippedCfg))
    }

    @Test
    fun gamepadJsInputBatcherCoalescesSticksAndFlushesCombosAndZeroImmediately() {
        val dispatched = mutableListOf<String>()
        var pendingFrame: (() -> Unit)? = null
        val batcher = com.example.ui.components.GamepadJsInputBatcher(
            dispatchJs = { dispatched.add(it) },
            scheduleFrame = { cb -> pendingFrame = cb },
            cancelFrame = { pendingFrame = null }
        )

        // Multiple L-stick + R-stick updates in the same frame merge into ONE single JS dispatch
        batcher.queueStickPair(0, 0.25f, 1, -0.50f)
        batcher.queueStickPair(0, 0.40f, 1, -0.80f)
        batcher.queueStickPair(2, -0.60f, 3, 0.15f)
        assertEquals(0, dispatched.size)
        assertTrue(pendingFrame != null)

        pendingFrame?.invoke()
        assertEquals(1, dispatched.size)
        assertTrue(dispatched[0].contains("window.__cpStick(0,0.4,1,-0.8);"))
        assertTrue(dispatched[0].contains("window.__cpStick(2,-0.6,3,0.15);"))

        // Combo press (X + A) flushes immediately in ONE JS call and drains any queued stick in the same call
        batcher.queueStickPair(0, 0.70f, 1, -0.20f)
        batcher.queueButton(2, true, 1f)
        batcher.queueButton(0, true, 1f)
        batcher.flushNow()
        assertEquals(2, dispatched.size)
        assertTrue(dispatched[1].contains("window.__cpStick(0,0.7,1,-0.2);"))
        assertTrue(dispatched[1].contains("window.__cpBtn(0,true,1.0);"))
        assertTrue(dispatched[1].contains("window.__cpBtn(2,true,1.0);"))

        // Returning stick to neutral (0, 0) flushes immediately so movement stops with zero lag
        batcher.queueStickPair(0, 0f, 1, 0f)
        assertEquals(3, dispatched.size)
        assertTrue(dispatched[2].contains("window.__cpStick(0,0.0,1,0.0);"))

        // clearPending cancels queued frame so stale stick values never fire after releaseAll
        batcher.queueStickPair(2, 0.9f, 3, 0.1f)
        assertTrue(pendingFrame != null)
        batcher.clearPending()
        assertEquals(null, pendingFrame)
        assertEquals(3, dispatched.size)
    }

    @Test
    fun directStreamRecorderParsesDataUrlAndOutputFormatCorrectly() {
        assertEquals(
            "SGVsbG8=",
            com.example.cloudplay.ZeroLagScreenRecorder.stripDataUrlPrefix("data:video/webm;codecs=vp8,opus;base64,SGVsbG8=")
        )
        assertEquals(
            "SGVsbG8=",
            com.example.cloudplay.ZeroLagScreenRecorder.stripDataUrlPrefix("data:video/mp4;codecs=avc1.42E01E,mp4a.40.2;base64,SGVsbG8=")
        )
        assertEquals(
            "SGVsbG8=",
            com.example.cloudplay.ZeroLagScreenRecorder.stripDataUrlPrefix("SGVsbG8=")
        )
        assertEquals(
            Pair("webm", "video/webm"),
            com.example.cloudplay.ZeroLagScreenRecorder.resolveDirectStreamOutputFormat("video/webm;codecs=h264,opus")
        )
        assertEquals(
            Pair("mp4", "video/mp4"),
            com.example.cloudplay.ZeroLagScreenRecorder.resolveDirectStreamOutputFormat("video/mp4;codecs=avc1.42E01E,mp4a.40.2")
        )
        assertEquals(
            Pair("mp4", "video/mp4"),
            com.example.cloudplay.ZeroLagScreenRecorder.resolveDirectStreamOutputFormat(null)
        )
    }
}


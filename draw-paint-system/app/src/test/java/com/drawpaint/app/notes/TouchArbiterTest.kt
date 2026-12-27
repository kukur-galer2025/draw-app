package com.drawpaint.app.notes

import com.drawpaint.app.engine.InputMode
import com.drawpaint.app.engine.PalmGuard
import com.drawpaint.app.engine.TouchArbiter
import com.drawpaint.app.engine.TouchArbiter.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Urutan sentuhan pen, jari, dan telapak (matriks uji 02, 03, 07, 08, 12, 13). */
class TouchArbiterTest {
    private val pen = TouchArbiter.key(7, 0)
    private val palm = TouchArbiter.key(3, 0)
    private val palm2 = TouchArbiter.key(3, 1)

    private fun arbiter(mode: InputMode = InputMode.PEN_NAVIGATE) = TouchArbiter().also { it.mode = mode; it.penSeen = true; it.pxPerMm = 10f }

    private fun TouchArbiter.finger(key: Long, x: Float, y: Float, now: Long, mm: Float = 8f) = down(key, false, x, y, mm, now)
    private fun TouchArbiter.stylus(x: Float, y: Float, now: Long, key: Long = pen) = down(key, true, x, y, 0f, now)

    @Test fun palmBeforePenNeverBlocksAnyStroke() {
        val a = arbiter()
        assertEquals(Role.NAVIGATE, a.finger(palm, 900f, 900f, 0))
        a.finger(palm2, 960f, 940f, 6)
        for (i in 0 until 5) {
            assertEquals("goresan ke-$i", Role.DRAW, a.stylus(500f + i * 40, 500f, 400L + i * 300))
            assertEquals(Role.IGNORED, a.roleOf(palm))
            a.move(palm, 900f + i * 30, 900f, 450L + i * 300)
            a.up(pen, 600L + i * 300)
            assertEquals("telapak tetap diabaikan setelah pen diangkat", Role.IGNORED, a.roleOf(palm))
        }
        assertTrue(a.navigators.isEmpty())
    }

    @Test fun palmAfterPenIsIgnoredUntilLifted() {
        val a = arbiter()
        assertEquals(Role.DRAW, a.stylus(500f, 500f, 0))
        assertEquals(Role.IGNORED, a.finger(palm, 700f, 800f, 120))
        assertEquals(Role.DRAW, a.roleOf(pen))
        a.up(pen, 900)
        assertEquals(Role.IGNORED, a.roleOf(palm))
        assertEquals(Role.DRAW, a.stylus(560f, 500f, 1000))
    }

    @Test fun palmAndPenAlmostTogether() {
        val a = arbiter()
        a.finger(palm, 700f, 800f, 100)
        assertEquals(Role.DRAW, a.stylus(500f, 500f, 103))
        assertEquals(Role.IGNORED, a.finger(palm2, 760f, 840f, 105))
        assertTrue(a.navigators.isEmpty())
    }

    @Test fun samePointerNumberOnTwoDevicesIsNotMixedUp() {
        val a = arbiter()
        a.stylus(500f, 500f, 0)
        a.finger(palm, 700f, 800f, 10)
        a.up(palm, 40)
        assertEquals(Role.DRAW, a.roleOf(pen))
        a.drop { TouchArbiter.deviceOf(it) == 3 }
        assertEquals("pembatalan sentuhan jari tidak menyentuh pen", Role.DRAW, a.roleOf(pen))
        assertEquals(7, TouchArbiter.deviceOf(pen)); assertEquals(0, TouchArbiter.pointerOf(pen))
        assertEquals(5, TouchArbiter.pointerOf(TouchArbiter.key(-1, 5))); assertEquals(-1, TouchArbiter.deviceOf(TouchArbiter.key(-1, 5)))
    }

    @Test fun automaticModeFollowsThePen() {
        val a = arbiter(InputMode.AUTO).also { it.penSeen = false }
        assertEquals("HP tanpa pen: jari menulis", Role.DRAW, a.finger(palm, 100f, 100f, 0))
        a.up(palm, 50)
        a.penSeen = true
        a.stylus(100f, 100f, 1000); a.up(pen, 1100)
        assertEquals(Role.NAVIGATE, a.finger(palm, 100f, 100f, 9000))
    }

    @Test fun penOnlyIgnoresFingersExceptWithTheHandTool() {
        val a = arbiter(InputMode.PEN_ONLY)
        assertEquals(Role.IGNORED, a.finger(palm, 100f, 100f, 0))
        a.up(palm, 50)
        a.navigateOnly = true
        assertEquals(Role.NAVIGATE, a.finger(palm, 100f, 100f, 100))
        a.up(palm, 150)
        assertEquals("alat Tangan: pen menggeser", Role.NAVIGATE, a.stylus(100f, 100f, 200))
        assertEquals("telapaknya tidak ikut mencubit", Role.IGNORED, a.finger(palm, 200f, 300f, 220))
        assertEquals(1, a.navigators.size)
    }

    @Test fun secondFingerTurnsAFingerStrokeIntoAPinch() {
        for (mode in listOf(InputMode.PEN_FINGER, InputMode.FINGER)) {
            val a = arbiter(mode)
            assertEquals(Role.DRAW, a.finger(palm, 100f, 100f, 0))
            assertEquals(Role.NAVIGATE, a.finger(palm2, 400f, 100f, 80))
            assertEquals(2, a.navigators.size)
            a.up(palm2, 300)
            assertEquals("jari yang tersisa tetap menggeser, tidak mulai menulis", Role.NAVIGATE, a.roleOf(palm))
        }
    }

    @Test fun aLateSecondContactDoesNotBreakAFingerStroke() {
        val a = arbiter(InputMode.FINGER)
        a.finger(palm, 100f, 100f, 0)
        a.move(palm, 300f, 120f, 350)
        assertEquals(Role.IGNORED, a.finger(palm2, 500f, 600f, 400))
        assertEquals(Role.DRAW, a.roleOf(palm))
    }

    @Test fun penTakesOverAFingerStroke() {
        val a = arbiter(InputMode.PEN_FINGER)
        assertEquals(Role.DRAW, a.finger(palm, 800f, 900f, 0))
        assertEquals(Role.DRAW, a.stylus(500f, 500f, 90))
        assertEquals(Role.IGNORED, a.roleOf(palm))
    }

    @Test fun contactsNearARecentPenAreSuspicious() {
        val a = arbiter()
        a.stylus(500f, 500f, 0); a.up(pen, 200)
        a.finger(palm, 800f, 900f, 350)
        assertTrue(a.contact(palm)!!.guarded)
        assertFalse(a.tapAllowed(listOf(a.contact(palm)!!)))
        a.up(palm, 400)
        a.finger(palm, 800f, 900f, 1200)
        assertFalse("setelah jedanya lewat, jari bekerja normal", a.contact(palm)!!.guarded)
        assertTrue(a.tapAllowed(listOf(a.contact(palm)!!)))
        a.up(palm, 1300)
        a.stylus(500f, 500f, 2000); a.up(pen, 2100)
        a.finger(palm, 500f, 1900f, 2200)
        assertFalse("jari tangan lain yang jauh dari pen tidak dicurigai", a.contact(palm)!!.guarded)
    }

    @Test fun suspicionWorksForBothHands() {
        for (side in listOf(-300f, 300f)) {
            val a = arbiter()
            a.stylus(1000f, 500f, 0); a.up(pen, 100)
            a.finger(palm, 1000f + side, 900f, 200)
            assertTrue(a.contact(palm)!!.guarded)
        }
    }

    @Test fun hoveringPenKeepsNearbyContactsSuspicious() {
        val a = arbiter()
        a.hover(500f, 500f, 5000, inside = true)
        a.finger(palm, 700f, 800f, 9000)
        assertTrue(a.contact(palm)!!.guarded)
        a.up(palm, 9100)
        a.hover(500f, 500f, 9200, inside = false)
        a.finger(palm, 700f, 800f, 9900)
        assertFalse(a.contact(palm)!!.guarded)
    }

    @Test fun guardLevelChangesHowLongFingersWait() {
        val seen = PalmGuard.entries.map { g ->
            val a = arbiter().also { it.guard = g }
            a.stylus(500f, 500f, 0); a.up(pen, 100)
            a.finger(palm, 600f, 700f, 700)
            a.contact(palm)!!.guarded
        }
        assertEquals(listOf(false, false, true), seen)
    }

    @Test fun contactSizeIsOnlyAHint() {
        val a = arbiter()
        // Perangkat yang selalu melaporkan angka besar: ukuran tidak bisa dipercaya.
        a.finger(palm, 100f, 100f, 0, mm = 40f)
        assertFalse(a.contact(palm)!!.guarded)
        a.up(palm, 100)
        a.finger(palm, 100f, 100f, 1000, mm = 7f); a.up(palm, 1100)
        assertEquals("dicurigai, tapi tetap boleh menggeser bila gerakannya jelas", Role.NAVIGATE, a.finger(palm, 100f, 100f, 2000, mm = 40f))
        assertTrue(a.contact(palm)!!.guarded)
    }

    @Test fun tapsDoNotCountWhileAPalmRests() {
        val a = arbiter()
        a.stylus(500f, 500f, 0)
        a.finger(palm, 700f, 800f, 50)
        a.up(pen, 300)
        a.finger(palm2, 200f, 1900f, 5000)
        assertFalse(a.tapAllowed(listOf(a.contact(palm2)!!)))
        a.up(palm, 5100)
        assertTrue(a.tapAllowed(listOf(a.contact(palm2)!!)))
    }

    @Test fun pageMovedByASettlingPalmIsRestored() {
        val a = arbiter()
        a.finger(palm, 800f, 900f, 1000)
        val c = listOf(a.contact(palm)!!)
        assertTrue("telapak meluncur pelan: 16 mm dalam 0,8 detik", a.undoesGesture(c, 1000, 1100, 16f, 1900))
        assertTrue("baru bergerak sedikit", a.undoesGesture(c, 1000, 1040, 5f, 1100))
        assertTrue("diam lama lalu terguling", a.undoesGesture(c, 1000, 4000, 30f, 4300))
        assertFalse("jari menggeser cepat dan masih menempel saat pen mendarat", a.undoesGesture(c, 1000, 1040, 40f, 1340))
        assertFalse("sudah lama menggeser", a.undoesGesture(c, 1000, 1040, 90f, 4000))
    }

    @Test fun aRestingContactNeedsAClearMoveBeforeThePageFollows() {
        val a = arbiter()
        a.finger(palm, 800f, 900f, 1000)
        val c = listOf(a.contact(palm)!!)
        val quick = a.slopDp(c, 1000, 1100)
        assertTrue(a.slopDp(c, 1000, 1800) > quick * 2)
        a.up(palm, 1900)
        a.stylus(700f, 800f, 2000); a.up(pen, 2100)
        a.finger(palm, 800f, 900f, 2300)
        assertTrue(a.slopDp(listOf(a.contact(palm)!!), 2300, 2320) > quick * 2)
    }

    @Test fun repeatedCancelLeavesNothingBehind() {
        val a = arbiter()
        repeat(50) { i ->
            val t = i * 100L
            a.finger(palm, 700f, 800f, t)
            assertEquals(Role.DRAW, a.stylus(500f, 500f, t + 10))
            a.drop { true }
            assertFalse(a.penDown)
        }
        assertEquals(Role.DRAW, a.stylus(500f, 500f, 9999))
    }
}

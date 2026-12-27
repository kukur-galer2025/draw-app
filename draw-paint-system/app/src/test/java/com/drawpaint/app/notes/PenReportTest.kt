package com.drawpaint.app.notes

import com.drawpaint.app.engine.PenCheck
import com.drawpaint.app.engine.PenReport
import com.drawpaint.app.engine.PenReport.State
import com.drawpaint.app.ui.calibrated
import com.drawpaint.app.ui.gammaToSlider
import com.drawpaint.app.ui.sliderToGamma
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Halaman uji pena hanya boleh menilai dari yang benar-benar diterima aplikasi. */
class PenReportTest {
    private val report = PenReport(pxPerMm = 10f)
    private var clock = 0L

    /** Goresan [ms] ms sepanjang [mm] mm, satu titik tiap [every] ms. */
    private fun stroke(mm: Float, ms: Long = 200, every: Long = 5, broken: Boolean = false, skipAt: Long = -1, skipMs: Long = 0, pressure: (Float) -> Float = { 0.5f }) {
        val from = clock
        report.down(1, 0f, 0f, pressure(0f), from)
        var t = every
        while (t <= ms) {
            if (skipAt < 0 || t < skipAt || t > skipAt + skipMs) (t / ms.toFloat()).let { report.move(1, mm * 10f * it, 0f, pressure(it), from + t) }
            t += every
        }
        report.up(1, broken)
        clock = from + ms + 50
    }

    private fun state(c: PenCheck) = report.verdict(c).state

    @Test fun nothingIsClaimedBeforeAnythingHappened() {
        for (c in PenCheck.entries) assertEquals(c.name, State.WAITING, state(c))
        assertEquals(0, report.rate)
        assertNull(report.usableRange)
    }

    @Test fun writingShowsTheReceivedRate() {
        repeat(3) { stroke(30f) }
        assertEquals(200, report.rate)
        assertEquals(State.GOOD, state(PenCheck.WRITE))
    }

    @Test fun aGapInTheMiddleOfAStrokeIsReported() {
        repeat(3) { stroke(30f, ms = 400, skipAt = 200, skipMs = 80) }
        assertEquals(State.WARN, state(PenCheck.WRITE))
    }

    @Test fun strokesCancelledByTheSystemAreNotHidden() {
        repeat(3) { stroke(30f) }
        stroke(30f, broken = true)
        assertEquals(State.WARN, state(PenCheck.WRITE))
        report.palm()
        assertEquals(State.WARN, state(PenCheck.PALM))
    }

    @Test fun aPenThatAlwaysSendsTheSamePressureIsRecognised() {
        repeat(2) { stroke(30f, pressure = { 1f }) }
        assertTrue(report.constantPressure)
        assertNull(report.usableRange)
        assertEquals(State.WARN, state(PenCheck.PRESSURE))
    }

    @Test fun realPressureGivesItsRange() {
        repeat(2) { stroke(30f, pressure = { 0.1f + 0.8f * it }) }
        assertFalse(report.constantPressure)
        assertEquals(State.GOOD, state(PenCheck.PRESSURE))
        assertEquals(0.1f, report.usableRange!!.start, 0.01f)
        assertEquals(0.9f, report.usableRange!!.endInclusive, 0.01f)
    }

    @Test fun palmDotsSpeedAndEraser() {
        report.palm(); stroke(30f)
        assertEquals(State.GOOD, state(PenCheck.PALM))
        assertEquals("tidak dinilai kalau penolakannya mati", State.WARN, report.verdict(PenCheck.PALM, palmActive = false).state)
        repeat(3) { stroke(0.4f, ms = 30) }
        assertEquals(State.GOOD, state(PenCheck.DOTS))
        assertEquals("30 mm dalam 0,2 detik belum cepat", State.WAITING, state(PenCheck.FAST))
        stroke(120f, ms = 300)
        assertEquals(State.GOOD, state(PenCheck.FAST))
        report.eraserSeen()
        assertEquals(State.GOOD, state(PenCheck.ERASER))
    }

    @Test fun calibrationIgnoresTheOddOnesOut() {
        // Satu sentuhan kosong dan satu hentakan tidak menentukan profilnya.
        val p = calibrated(listOf(0f) + List(30) { 0.2f + it * 0.001f }, List(30) { 0.7f + it * 0.001f } + 1f, "Pena")!!
        assertEquals(0.2f, p.min, 0.02f)
        assertEquals(0.72f, p.max, 0.02f)
    }

    @Test fun calibrationNeedsARealDifference() {
        assertNull(calibrated(List(30) { 0.50f }, List(30) { 0.55f }, "Pena"))
        assertNull(calibrated(emptyList(), List(30) { 0.9f }, "Pena"))
        assertNotNull(calibrated(List(30) { 0.2f }, List(30) { 0.6f }, "Pena"))
    }

    @Test fun strengthSliderReadsBackWhatItSet() {
        for (i in 0..10) assertEquals(i / 10f, gammaToSlider(sliderToGamma(i / 10f)), 0.001f)
        assertEquals("di tengah = apa adanya", 1f, sliderToGamma(0.5f), 0.001f)
    }
}

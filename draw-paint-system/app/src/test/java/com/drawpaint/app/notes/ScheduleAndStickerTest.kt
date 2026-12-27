package com.drawpaint.app.notes

import com.drawpaint.app.data.ClassSchedule
import com.drawpaint.app.data.ClassSlot
import com.drawpaint.app.data.StickerLine
import com.drawpaint.app.data.Stickers
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleAndStickerTest {
    private val jakarta = ZoneId.of("Asia/Jakarta")

    /** Rabu 24 Des 2026, jam [h]:[m] WIB. */
    private fun wed(h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, 24, h, m, 0, 0, jakarta).minusDays(1)

    @Test fun nextStartFindsThisWeekOrNextWeek() {
        val monday0830 = ClassSlot(day = 1, minute = 8 * 60 + 30, remindBefore = 10)
        val wednesday1000 = ClassSlot(day = 3, minute = 10 * 60, remindBefore = 15)
        val now = wed(9) // Rabu 23 Des 09.00
        assertEquals(java.time.DayOfWeek.WEDNESDAY, now.dayOfWeek)
        // Rabu 10.00 hari ini masih di depan (pengingat 09.45).
        assertEquals(ZonedDateTime.of(2026, 12, 23, 10, 0, 0, 0, jakarta), ClassSchedule.nextStart(wednesday1000, now))
        // Senin sudah lewat: Senin depan.
        assertEquals(ZonedDateTime.of(2026, 12, 28, 8, 30, 0, 0, jakarta), ClassSchedule.nextStart(monday0830, now))
        // Pengingat hari ini sudah lewat (09.50 > 09.45): minggu depan.
        assertEquals(ZonedDateTime.of(2026, 12, 30, 10, 0, 0, 0, jakarta), ClassSchedule.nextStart(wednesday1000, wed(9, 50)))
    }

    @Test fun nextPicksTheEarliestReminderAcrossSlots() {
        val slots = listOf(ClassSlot(5, 7 * 60, 30), ClassSlot(3, 13 * 60, 0), ClassSlot(1, 8 * 60))
        val (slot, start, remindAt) = ClassSchedule.next(slots, wed(9))!!
        assertEquals(ClassSlot(3, 13 * 60, 0), slot)
        assertEquals(start, remindAt)
        assertNull(ClassSchedule.next(emptyList(), wed(9)))
    }

    @Test fun dueFindsTheSlotJustFiredButNotStaleOnes() {
        val slot = ClassSlot(3, 10 * 60, 10) // pengingat Rabu 09.50
        assertEquals(slot, ClassSchedule.due(listOf(slot), wed(9, 50)))
        assertEquals(slot, ClassSchedule.due(listOf(slot), wed(10, 5))) // telat 15 menit: masih ditampilkan
        assertEquals(slot, ClassSchedule.due(listOf(slot), wed(9, 47))) // sedikit lebih awal
        assertNull(ClassSchedule.due(listOf(slot), wed(11, 0)))          // telat 70 menit: basi
        assertNull(ClassSchedule.due(listOf(slot), wed(8, 0)))           // belum waktunya
    }

    @Test fun dueNamesTheNewestOfTwoCloseSlots() {
        val first = ClassSlot(3, 10 * 60, 0); val second = ClassSlot(3, 10 * 60 + 5, 0)
        assertEquals(first, ClassSchedule.due(listOf(first, second), wed(10, 1)))
        assertEquals(second, ClassSchedule.due(listOf(first, second), wed(10, 7)))
    }

    @Test fun daylightSavingDayKeepsWallClockTime() {
        val berlin = ZoneId.of("Europe/Berlin")
        // Minggu 28 Mar 2027 jam 02.00 maju ke 03.00.
        val sat = ZonedDateTime.of(2027, 3, 27, 12, 0, 0, 0, berlin)
        val start = ClassSchedule.nextStart(ClassSlot(7, 9 * 60), sat)
        assertEquals(9, start.hour)
        assertEquals(0, start.minute)
        assertEquals(28, start.dayOfMonth)
    }

    @Test fun jsonRoundTripDropsInvalidAndDuplicateSlots() {
        val slots = listOf(ClassSlot(3, 600, 15), ClassSlot(1, 510, 0))
        val back = ClassSchedule.fromJson(JSONArray(ClassSchedule.toJson(slots).toString()))
        assertEquals(listOf(ClassSlot(1, 510, 0), ClassSlot(3, 600, 15)), back)

        val messy = JSONArray()
            .put(JSONObject().put("day", 8).put("minute", 10))
            .put(JSONObject().put("day", 2).put("minute", 24 * 60))
            .put(JSONObject().put("day", 2).put("minute", 60).put("remind", 999))
            .put("bukan objek")
            .put(JSONObject().put("day", 2).put("minute", 60))
            .put(JSONObject().put("day", 2).put("minute", 60))
        assertEquals(listOf(ClassSlot(2, 60, 10)), ClassSchedule.fromJson(messy))
        assertEquals(emptyList<ClassSlot>(), ClassSchedule.fromJson(null))
        val many = JSONArray().apply { (0 until 30).forEach { put(JSONObject().put("day", 1 + it % 7).put("minute", it * 10)) } }
        assertEquals(ClassSchedule.MAX_SLOTS, ClassSchedule.fromJson(many).size)
    }

    @Test fun summaryAndMessageReadNaturally() {
        assertEquals("Sen 08.30, Rab 10.00", ClassSchedule.summary(listOf(ClassSlot(1, 510), ClassSlot(3, 600))))
        assertEquals("Mulai 08.30 (10 menit lagi)", ClassSchedule.message(ClassSlot(1, 510, 10)))
        assertEquals("Mulai sekarang (08.30)", ClassSchedule.message(ClassSlot(1, 510, 0)))
    }

    @Test fun stickersHaveUniqueIdsKnownCategoriesAndStayInsideTheirBox() {
        assertEquals(Stickers.ALL.size, Stickers.ALL.map { it.id }.toSet().size)
        assertTrue(Stickers.ALL.size >= 20)
        Stickers.ALL.forEach { s ->
            assertTrue("${s.id}: kategori", s.category in Stickers.CATEGORIES)
            assertTrue("${s.id}: ukuran", s.width > 0 && s.height > 0 && s.width <= 80 && s.height <= 60)
            assertTrue("${s.id}: kosong", s.parts.isNotEmpty())
            val b = Stickers.bounds(s)
            val tol = 0.6f
            assertTrue("${s.id}: keluar batas ${b.toList()}", b[0] >= -tol && b[1] >= -tol && b[2] <= s.width + tol && b[3] <= s.height + tol)
            s.parts.filterIsInstance<StickerLine>().forEach { l ->
                assertTrue("${s.id}: titik ganjil", l.points.size % 2 == 0 && l.points.size >= 4)
            }
        }
    }

    @Test fun tablesHaveTheRightNumberOfCellLines() {
        val t = Stickers.byId("table_4x3")!!
        val lines = t.parts.filterIsInstance<StickerLine>().filter { !it.closed }
        // 3 garis kolom + 2 garis baris di dalam bingkai.
        assertEquals(5, lines.size)
        assertEquals(3, lines.count { it.points[0] == it.points[2] })
        assertEquals(2, lines.count { it.points[1] == it.points[3] })
        assertEquals(5, Stickers.byId("checklist")!!.parts.count { it is StickerLine && it.closed })
        assertNull(Stickers.byId("tidak-ada"))
    }
}

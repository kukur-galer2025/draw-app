package com.drawpaint.app.notes

import com.drawpaint.app.data.Repeat
import com.drawpaint.app.data.WhenText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class WhenTextTest {
    /** Minggu, 27 Desember 2026, 09.15. */
    private val now = LocalDateTime.of(2026, 12, 27, 9, 15)

    private fun check(line: String, text: String, at: String?, repeat: Repeat = Repeat.NONE, from: LocalDateTime = now) {
        val f = WhenText.read(line, from)
        assertEquals("teks dari \"$line\"", text, f.text)
        assertEquals("waktu dari \"$line\"", at?.let(LocalDateTime::parse), f.at)
        assertEquals("ulangan dari \"$line\"", repeat, f.repeat)
    }

    @Test fun dayAndHour() {
        check("Bayar listrik Jumat 10.00", "Bayar listrik", "2027-01-01T10:00")
        check("bayar listrik hari Jum'at jam 10", "bayar listrik", "2027-01-01T10:00")
        check("Rapat besok sore", "Rapat", "2026-12-28T16:00")
        check("besok pagi olahraga", "olahraga", "2026-12-28T08:00")
        check("telepon ibu nanti malam", "telepon ibu", "2026-12-27T19:00")
        check("Kumpul tugas sebelum Rabu", "Kumpul tugas", "2026-12-30T08:00")
        check("Lusa ke dokter pukul 14.30 WIB", "ke dokter", "2026-12-29T14:30")
        check("Senin depan: presentasi", "presentasi", "2026-12-28T08:00")
        check("Rapat (Jumat 10.00)", "Rapat", "2027-01-01T10:00")
        check("Ambil paket Selasa minggu depan", "Ambil paket", "2026-12-29T08:00")
    }

    @Test fun calendarDates() {
        check("tgl 5 jam 7 malam makan bersama", "makan bersama", "2027-01-05T19:00")
        check("Servis motor 5 Januari", "Servis motor", "2027-01-05T08:00")
        check("Servis motor Selasa, 5 Januari 2027 09.00", "Servis motor", "2027-01-05T09:00")
        check("Kontrak habis 28.12.2026", "Kontrak habis", "2026-12-28T08:00")
        check("Kontrak habis 28/12/26 13:00", "Kontrak habis", "2026-12-28T13:00")
        check("arisan 3/1", "arisan", "2027-01-03T08:00")
        check("bayar sewa akhir bulan", "bayar sewa", "2026-12-31T08:00")
        check("ulang tahun Rara 14 Februari", "ulang tahun Rara", "2027-02-14T08:00")
        check("pajak 29 Februari", "pajak", "2028-02-29T08:00")
    }

    @Test fun hoursReadTheWayPeopleMeanThem() {
        check("jemput adik jam 3", "jemput adik", "2026-12-27T15:00")
        check("jemput adik jam 03.00", "jemput adik", "2026-12-28T03:00")
        check("minum obat jam 8", "minum obat", "2026-12-27T20:00") // 08.00 sudah lewat
        check("minum obat jam 10", "minum obat", "2026-12-27T10:00")
        check("les piano besok setengah 8 malam", "les piano", "2026-12-28T19:30")
        check("nonton besok 7 malam", "nonton", "2026-12-28T19:00")
        check("begadang Jumat jam 12 malam", "begadang", "2027-01-02T00:00")
        check("makan siang bareng tim besok jam 12 siang", "makan siang bareng tim", "2026-12-28T12:00")
        check("makan malam Jumat 19.00", "makan malam", "2027-01-01T19:00")
    }

    @Test fun relative() {
        check("angkat jemuran 2 jam lagi", "angkat jemuran", "2026-12-27T11:15")
        check("cek oven setengah jam lagi", "cek oven", "2026-12-27T09:45")
        check("cek oven 20 menit lagi", "cek oven", "2026-12-27T09:35")
        check("telepon bengkel 3 hari lagi", "telepon bengkel", "2026-12-30T08:00")
        check("perpanjang buku seminggu lagi jam 9 pagi", "perpanjang buku", "2027-01-03T09:00")
    }

    @Test fun repeating() {
        check("Tiap Senin 07.30 upacara", "upacara", "2026-12-28T07:30", Repeat.WEEKLY)
        check("setiap hari Kamis jam 4 sore futsal", "futsal", "2026-12-31T16:00", Repeat.WEEKLY)
        check("minum vitamin tiap hari jam 8 pagi", "minum vitamin", "2026-12-28T08:00", Repeat.DAILY)
        check("bayar kos tiap tanggal 1", "bayar kos", "2027-01-01T08:00", Repeat.MONTHLY)
        check("tiap minggu pagi lari", "lari", "2027-01-03T08:00", Repeat.WEEKLY)
        check("siram tanaman tiap minggu", "siram tanaman", "2027-01-03T08:00", Repeat.WEEKLY)
        check("gym every tuesday 6 pm", "gym", "2026-12-29T18:00", Repeat.WEEKLY)
    }

    @Test fun english() {
        check("Pay rent tomorrow at 9 am", "Pay rent", "2026-12-28T09:00")
        check("Dentist next Friday 2:30 pm", "Dentist", "2027-01-01T14:30")
        check("Submit report by January 5, 2027", "Submit report", "2027-01-05T08:00")
        check("Call mom tonight", "Call mom", "2026-12-27T19:00")
        check("Turn off oven in 15 minutes", "Turn off oven", "2026-12-27T09:30")
    }

    @Test fun ordinaryTextIsLeftAlone() {
        check("beli kamus bahasa Jepang", "beli kamus bahasa Jepang", null)
        check("gula 1/2 kg", "gula 1/2 kg", null)
        check("baca bab 2-3", "baca bab 2-3", null)
        check("tidur 8 jam", "tidur 8 jam", null)
        check("menu makan malam", "menu makan malam", null)
        check("harga Rp 12.50", "harga Rp 12.50", null)
        check("harga 12.500", "harga 12.500", null)
        check("", "", null)
        assertNull(WhenText.read("x² + 3x = 10", now).at)
    }

    @Test fun misreadDigitsAndOtherReadings() {
        check("Rapat besok 1O.3O", "Rapat", "2026-12-28T10:30")
        check("Rapat besok l0.00", "Rapat", "2026-12-28T10:00")
        val f = WhenText.read(listOf(listOf("Kumpul laporan", "Kumpul lapuran"), listOf("Jumal 10.00", "Jumat 10.00", "Jumat 1000")), now)
        assertEquals("Kumpul laporan", f.text)
        assertEquals(LocalDateTime.parse("2027-01-01T10:00"), f.at)
    }

    @Test fun todayIsNotSkipped() {
        val friday = LocalDateTime.of(2027, 1, 1, 9, 15)
        check("rapat Jumat 10.00", "rapat", "2027-01-01T10:00", from = friday)
        check("rapat Jumat 08.30", "rapat", "2027-01-08T08:30", from = friday)
        check("rapat Jumat", "rapat", "2027-01-08T08:00", from = friday)
        check("rapat Jumat depan 10.00", "rapat", "2027-01-08T10:00", from = friday)
    }

    @Test fun nextOccurrence() {
        val at = LocalDateTime.of(2027, 1, 31, 8, 0)
        // Dihitung dari tanggal awal: Februari pendek tidak menggeser bulan berikutnya.
        assertEquals(LocalDateTime.of(2027, 2, 28, 8, 0), WhenText.next(at, Repeat.MONTHLY, at))
        assertEquals(LocalDateTime.of(2027, 3, 31, 8, 0), WhenText.next(at, Repeat.MONTHLY, LocalDateTime.of(2027, 3, 1, 0, 0)))
        // Diselesaikan sebelum jamnya: tetap pindah ke yang berikutnya.
        assertEquals(at.plusDays(1), WhenText.next(at, Repeat.DAILY, at.minusHours(3)))
        assertEquals(at.plusWeeks(5), WhenText.next(at, Repeat.WEEKLY, at.plusWeeks(4).plusHours(1)))
        assertEquals(at, WhenText.next(at, Repeat.NONE, at.plusDays(9)))
    }

    @Test fun otherReadingsAreOfferedWithoutTheirTimes() {
        val now = java.time.LocalDateTime.of(2026, 12, 27, 9, 0)
        val f = WhenText.read(listOf(listOf("O noyor listrik Jumat 10.00", "Bayar listrik Jumat 10.00", "bayar listrik Jumal 10.00")), now)
        assertEquals("O noyor listrik", f.text)
        assertEquals(java.time.LocalDateTime.of(2027, 1, 1, 10, 0), f.at)
        assertEquals("Bayar listrik", f.others.first())
        assertEquals(emptyList<String>(), WhenText.read(listOf(listOf("Rapat besok")), now).others)
        assertEquals(emptyList<String>(), WhenText.read(emptyList(), now).others)
    }
}

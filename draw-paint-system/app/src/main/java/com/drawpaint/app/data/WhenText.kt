package com.drawpaint.app.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Pengingat yang berulang. */
enum class Repeat(val code: String) {
    NONE(""), DAILY("day"), WEEKLY("week"), MONTHLY("month");

    companion object { fun of(code: String?) = entries.firstOrNull { it.code == code } ?: NONE }
}

/** Yang terbaca dari sebuah kalimat: [text] tanpa bagian waktunya, dan kapan. [at] null = tidak ada tanggal atau jam di dalamnya. [others] = kemungkinan bacaan lain untuk [text]. */
data class WhenFound(val text: String, val at: LocalDateTime?, val repeat: Repeat = Repeat.NONE, val others: List<String> = emptyList())

/**
 * Membaca tanggal dan jam dari tulisan sehari-hari, Indonesia dan Inggris: "bayar listrik Jumat 10.00", "rapat besok sore",
 * "tgl 5 jam 7 malam", "2 jam lagi", "tiap Senin 07.30". Hasilnya selalu diperiksa pengguna sebelum disimpan.
 */
object WhenText {
    /** Jam untuk tulisan yang hanya menyebut tanggalnya. */
    val DAY_START: LocalTime = LocalTime.of(8, 0)

    /**
     * Baca beberapa baris; tiap baris punya beberapa kemungkinan bacaan, terbaik dulu. Yang dipakai adalah bacaan pertama
     * yang menyebut waktu, karena "Jumat" sering terbaca "Jumal" di urutan pertama.
     */
    fun read(lines: List<List<String>>, now: LocalDateTime): WhenFound {
        val filled = lines.filter { it.isNotEmpty() }
        val best = read(filled.joinToString(" ") { options -> options.maxByOrNull { marks(it, now) }.orEmpty() }, now)
        val others = (0 until (filled.maxOfOrNull { it.size } ?: 0)).map { i -> read(filled.joinToString(" ") { it.getOrElse(i) { _ -> it.first() } }, now).text }
        return best.copy(others = others.filter { it.isNotBlank() && !it.equals(best.text, ignoreCase = true) }.distinctBy { it.lowercase() })
    }

    private fun marks(line: String, now: LocalDateTime) = Reading(line, now).let { r -> r.scan(); listOf(r.date, r.time, r.exact).count { it != null } }

    fun read(line: String, now: LocalDateTime): WhenFound {
        val r = Reading(line, now)
        r.scan()
        return WhenFound(r.rest(), r.result(), r.repeat)
    }

    /** Waktu berikutnya untuk pengingat berulang yang jatuh pada [at], setelah [now]. */
    fun next(at: LocalDateTime, repeat: Repeat, now: LocalDateTime): LocalDateTime {
        if (repeat == Repeat.NONE) return at
        // Dihitung dari tanggal awal, supaya "tiap tanggal 31" tidak bergeser setelah melewati bulan yang pendek.
        var n = 0L
        val skip = when (repeat) {
            Repeat.DAILY -> ChronoUnit.DAYS.between(at, now)
            Repeat.WEEKLY -> ChronoUnit.WEEKS.between(at, now)
            else -> ChronoUnit.MONTHS.between(at, now)
        }.coerceAtLeast(0)
        while (true) {
            val t = (skip + n).let { k -> when (repeat) { Repeat.DAILY -> at.plusDays(k); Repeat.WEEKLY -> at.plusWeeks(k); else -> at.plusMonths(k) } }
            if (t.isAfter(at) && t.isAfter(now)) return t
            n++
        }
    }

    // ---------------------------------------------------------------- kata

    private val DAYS = mapOf(
        "senin" to 1, "selasa" to 2, "rabu" to 3, "kamis" to 4, "jumat" to 5, "jum'at" to 5, "jum’at" to 5, "jum at" to 5, "sabtu" to 6, "minggu" to 7, "ahad" to 7,
        "monday" to 1, "tuesday" to 2, "wednesday" to 3, "thursday" to 4, "friday" to 5, "saturday" to 6, "sunday" to 7,
    )
    private val MONTHS = listOf(
        listOf("januari", "january", "jan"), listOf("februari", "february", "pebruari", "feb"), listOf("maret", "march", "mar"), listOf("april", "apr"),
        listOf("mei", "may"), listOf("juni", "june", "jun"), listOf("juli", "july", "jul"), listOf("agustus", "august", "agu", "agt", "ags", "aug"),
        listOf("september", "sept", "sep"), listOf("oktober", "october", "okt", "oct"), listOf("november", "nopember", "nov"), listOf("desember", "december", "des", "dec"),
    )
    private val COUNTS = mapOf("se" to 1L, "satu" to 1L, "dua" to 2L, "tiga" to 3L, "empat" to 4L, "lima" to 5L, "a" to 1L, "an" to 1L, "one" to 1L, "two" to 2L, "three" to 3L)

    private fun any(words: Collection<String>) = words.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }

    /** Angka yang ditulis tangan sering terbaca sebagai huruf: 1O.00, l0.30. */
    private const val D = "[0-9oli]"
    private const val START = "(?<![\\p{L}\\p{N}])"
    private const val END = "(?![\\p{L}\\p{N}])"
    private const val PART = "pagi|siang|sore|malam|malem|a\\.?m\\.?|p\\.?m\\.?"

    private fun rx(p: String) = Regex(START + p + END)

    /** "tiap minggu" berarti sekali seminggu, "tiap minggu pagi" berarti hari Minggu. */
    private val EVERY = Regex("$START(?:setiap|tiap|every)\\s+(?:(?=hari\\s+(?:${any(DAYS.keys)})$END|(?:${any(DAYS.keys - "minggu")})$END|minggu\\s+(?:$PART|jam|pukul|\\d)|(?:tgl|tanggal)$END)|(hari|minggu|bulan|day|week|month)$END)")
    private val AWAY = rx("(?:dalam\\s+|in\\s+)?(?:(\\d{1,3})\\s*|(setengah)\\s+|(${any(COUNTS.keys)})\\s*)(menit|mnt|jam|hari|minggu|bulan|minutes?|mins?|hours?|days?|weeks?|months?)(?:\\s+(lagi|dari\\s+sekarang|from\\s+now))?")
    private val NUMERIC = rx("(?:(?:tgl|tanggal)\\.?\\s*)?(\\d{1,2})\\s*[/.\\-]\\s*(\\d{1,2})\\s*[/.\\-]\\s*(\\d{4}|\\d{2})")
    private val SHORT = rx("((?:tgl|tanggal)\\.?\\s*)?(\\d{1,2})\\s*[/\\-]\\s*(\\d{1,2})")
    private val DAY_MONTH = rx("(?:(?:tgl|tanggal)\\.?\\s*)?(\\d{1,2})(?:st|nd|rd|th)?\\s*(${any(MONTHS.flatten())})\\.?(?:\\s*,?\\s*(\\d{4}))?")
    private val MONTH_DAY = rx("(${any(MONTHS.flatten())})\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:\\s*,?\\s+(\\d{4}))?(?!\\s*[.:]\\s*\\d)")
    private val DAY_ONLY = rx("(?:tgl|tanggal)\\.?\\s*(\\d{1,2})")
    private val NEAR = rx("(hari\\s+ini|today|besok\\s+lusa|day\\s+after\\s+tomorrow|besok|bsk|besuk|tomorrow|tmr|lusa|minggu\\s+depan|pekan\\s+depan|next\\s+week|bulan\\s+depan|next\\s+month|akhir\\s+bulan)")
    private val WEEKDAY = rx("(next\\s+|this\\s+)?(?:hari\\s+)?(${any(DAYS.keys)})(\\s+(?:depan|ini))?")
    private val CLOCK = rx("(?:(?:jam|pukul|pkl|jm|at|@)\\.?\\s*)?($D{1,2})\\s*[.:]\\s*([0-5o]$D)(?:\\s*($PART))?(?:\\s*(?:wib|wita|wit))?")
    private val HALF = rx("(?:(?:jam|pukul|pkl)\\s*)?setengah\\s+(\\d{1,2})(?:\\s*($PART))?")
    private val HOUR = rx("(?:(?:jam|pukul|pkl|jm|at|@)\\.?\\s*)(\\d{1,2})(?:\\s*($PART))?(?:\\s*(?:wib|wita|wit))?")
    private val HOUR_PART = rx("(\\d{1,2})\\s*($PART)")
    private val PART_ONLY = rx("(nanti\\s+(?:pagi|siang|sore|malam)|tonight|this\\s+(?:morning|afternoon|evening)|pagi|siang|sore|malam|malem|morning|noon|afternoon|evening)")

    /** Pecahan yang lebih sering berarti takaran daripada tanggal: beli gula 1/2 kg. */
    private val FRACTIONS = setOf(1 to 2, 1 to 3, 1 to 4, 2 to 3, 3 to 4)
    /** Kata sambung yang tertinggal di ujung setelah waktunya diambil. */
    private val LOOSE_END = Regex("[\\s,;:.@\\-–(]+(?:pada|di|sebelum|paling\\s+lambat|sampai|by|on|at|before|until|nanti)?[\\s,;:.@\\-–(]*$", RegexOption.IGNORE_CASE)
    private val LOOSE_START = Regex("^[\\s,;:.@\\-–•*□☐○)]+|^(?:pada|sebelum|nanti|on|at|by)\\s+", RegexOption.IGNORE_CASE)
    private val EMPTY_PAIR = Regex("\\(\\s*\\)")

    // ---------------------------------------------------------------- satu kalimat

    private class Reading(private val line: String, private val now: LocalDateTime) {
        /** Huruf kecil dengan panjang yang sama, supaya letaknya cocok dengan kalimat aslinya. Yang sudah terbaca diganti spasi. */
        private val low = StringBuilder(line.length).apply { line.forEach { append(it.lowercaseChar()) } }
        private val cut = BooleanArray(line.length)
        private val today = now.toLocalDate()

        var date: LocalDate? = null; private set
        var time: LocalTime? = null; private set
        /** "2 jam lagi": waktunya pasti, bukan gabungan tanggal dan jam. */
        var exact: LocalDateTime? = null; private set
        var repeat = Repeat.NONE; private set
        /** "jam 7" tanpa pagi atau malam: boleh digeser ke yang belum lewat. */
        private var loose = false
        /** Hari tanpa "depan" yang jatuh hari ini: hari ini atau minggu depan, tergantung jamnya. */
        private var weekday = false

        private fun take(m: MatchResult) { for (i in m.range) { cut[i] = true; low.setCharAt(i, ' ') } }
        private fun String.squash() = replace(Regex("\\s+"), " ")

        /** Temuan pertama yang diterima [accept]; yang diterima diambil dari kalimatnya. */
        private fun first(r: Regex, accept: (MatchResult) -> Boolean): Boolean {
            val m = r.findAll(low).firstOrNull(accept) ?: return false
            take(m); return true
        }

        fun scan() {
            first(EVERY) { m ->
                val rest = low.substring(m.range.last + 1)
                repeat = when (m.groupValues[1]) {
                    "hari", "day" -> Repeat.DAILY
                    "bulan", "month" -> Repeat.MONTHLY
                    else -> if (rest.startsWith("tgl") || rest.startsWith("tanggal")) Repeat.MONTHLY else Repeat.WEEKLY
                }
                true
            }
            first(AWAY, ::away)
            if (exact != null) return
            if (date == null) scanDate()
            scanTime()
        }

        private fun away(m: MatchResult): Boolean {
            val (digits, half, word, unit) = m.destructured
            val anchored = m.groupValues[5].isNotEmpty() || m.value.startsWith("dalam") || m.value.startsWith("in ")
            if (!anchored) return false // "2 jam" saja adalah lamanya, bukan kapan
            val n = digits.toLongOrNull() ?: COUNTS[word] ?: 1L
            when {
                unit.startsWith("me") || unit.startsWith("mn") || unit.startsWith("mi") && unit != "minggu" -> exact = now.plusMinutes(if (half.isEmpty()) n else return false)
                unit == "jam" || unit.startsWith("hour") -> exact = if (half.isEmpty()) now.plusHours(n) else now.plusMinutes(30)
                unit == "hari" || unit.startsWith("day") -> date = today.plusDays(n)
                unit == "minggu" || unit.startsWith("week") -> date = today.plusWeeks(n)
                else -> date = today.plusMonths(n)
            }
            exact = exact?.truncatedTo(ChronoUnit.MINUTES)
            return true
        }

        private fun day(y: Int, m: Int, d: Int): LocalDate? = runCatching { LocalDate.of(y, m, d) }.getOrNull()

        /** Tanggal [d] bulan [m] tahun ini, atau tahun depan kalau sudah lewat. */
        private fun soon(m: Int, d: Int): LocalDate? = (0..4).firstNotNullOfOrNull { day(today.year + it, m, d)?.takeIf { x -> !x.isBefore(today) } }

        private fun scanDate() {
            if (first(NUMERIC) { m ->
                    val (a, b, y) = m.destructured
                    val year = y.toInt().let { if (it < 100) 2000 + it else it }
                    date = day(year, b.toInt(), a.toInt()) ?: day(year, a.toInt(), b.toInt())
                    date != null
                }) return
            if (first(DAY_MONTH) { m -> named(m.groupValues[2], m.groupValues[1], m.groupValues[3]) }) { alsoWeekday(); return }
            if (first(MONTH_DAY) { m -> named(m.groupValues[1], m.groupValues[2], m.groupValues[3]) }) { alsoWeekday(); return }
            if (first(SHORT) { m ->
                    val a = m.groupValues[2].toInt(); val b = m.groupValues[3].toInt()
                    // "bab 2-3" bukan tanggal; "5/1" biasanya ya.
                    if (m.groupValues[1].isEmpty() && ((a to b) in FRACTIONS || '-' in m.value)) return@first false
                    date = soon(b, a) ?: soon(a, b)
                    date != null
                }) { alsoWeekday(); return }
            if (first(DAY_ONLY) { m ->
                    val d = m.groupValues[1].toInt()
                    date = (0..12L).firstNotNullOfOrNull { k -> today.plusMonths(k).let { day(it.year, it.monthValue, d) }?.takeIf { !it.isBefore(today) } }
                    date != null
                }) { alsoWeekday(); return }
            if (first(NEAR) { m ->
                    date = when (m.groupValues[1].squash()) {
                        "hari ini", "today" -> today
                        "lusa", "besok lusa", "day after tomorrow" -> today.plusDays(2)
                        "minggu depan", "pekan depan", "next week" -> today.plusWeeks(1)
                        "bulan depan", "next month" -> today.plusMonths(1)
                        "akhir bulan" -> today.with(TemporalAdjusters.lastDayOfMonth())
                        else -> today.plusDays(1)
                    }
                    true
                }) {
                // "Senin minggu depan": harinya di minggu itu.
                if (date == today.plusWeeks(1)) first(WEEKDAY) { m -> date = nextWeek(DAYS.getValue(m.groupValues[2])); true }
                return
            }
            first(WEEKDAY) { m ->
                val d = DAYS.getValue(m.groupValues[2])
                val next = m.groupValues[1].startsWith("next") || m.groupValues[3].trim() == "depan"
                if (next) date = nextWeek(d) else { date = weekday(d); weekday = date == today && m.groupValues[1].isEmpty() && m.groupValues[3].isEmpty() }
                true
            }
        }

        private fun named(month: String, d: String, y: String): Boolean {
            val m = MONTHS.indexOfFirst { month in it } + 1
            date = if (y.isEmpty()) soon(m, d.toInt()) else day(y.toInt(), m, d.toInt())
            return date != null
        }

        /** "Jumat, 5 Januari": nama harinya ikut diambil, tanggalnya yang dipakai. */
        private fun alsoWeekday() { first(WEEKDAY) { true } }

        private fun weekday(d: Int): LocalDate = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(d)))
        private fun nextWeek(d: Int): LocalDate = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).plusDays(d - 1L)

        private fun digits(s: String) = s.map { when (it) { 'o' -> '0'; 'l', 'i' -> '1'; else -> it } }.joinToString("")

        private fun scanTime() {
            if (first(CLOCK) { m ->
                    val h = m.groupValues[1]; val min = m.groupValues[2]
                    if ((h + min).count { it.isDigit() } < 2) return@first false
                    if (Regex("(rp|idr|usd|\\$)\\.?\\s*$").containsMatchIn(low.substring(0, m.range.first))) return@first false
                    at(digits(h).toInt(), digits(min).toInt(), m.groupValues[3], fixed = h.length == 2 && digits(h).startsWith("0"))
                }) return
            if (first(HALF) { m -> m.groupValues[1].toInt().let { h -> h in 1..12 && at(if (h == 1) 12 else h - 1, 30, m.groupValues[2], false) } }) return
            if (first(HOUR) { m -> at(m.groupValues[1].toInt(), 0, m.groupValues[2], false) }) return
            if (first(HOUR_PART) { m -> at(m.groupValues[1].toInt(), 0, m.groupValues[2], false) }) return
            // "besok pagi", "Jumat malam", "nanti sore". Tanpa hari di sebelahnya, "makan malam" bukan jam.
            first(PART_ONLY) { m ->
                val word = m.groupValues[1]
                val today = word.startsWith("nanti") || word == "tonight" || word.startsWith("this ")
                if (!today && !(m.range.first > 0 && beside(m.range.first))) return@first false
                time = when {
                    word.endsWith("pagi") || word.endsWith("morning") -> DAY_START
                    word.endsWith("siang") || word == "noon" -> LocalTime.NOON
                    word.endsWith("sore") || word.endsWith("afternoon") -> LocalTime.of(16, 0)
                    else -> LocalTime.of(19, 0)
                }
                if (today && date == null) date = this.today
                true
            }
        }

        /** Tepat sebelum huruf [i] ada tanggal yang sudah terbaca. */
        private fun beside(i: Int): Boolean { var k = i - 1; while (k >= 0 && !cut[k] && line[k].isWhitespace()) k--; return k >= 0 && cut[k] }

        private fun at(hour: Int, minute: Int, part: String, fixed: Boolean): Boolean {
            if (hour > 24 || minute > 59) return false
            var h = hour % 24
            when (part.replace(".", "")) {
                "pagi", "am" -> if (h == 12) h = 0
                "siang" -> if (h in 1..5) h += 12
                "sore", "pm" -> if (h in 1..11) h += 12
                "malam", "malem" -> if (h in 6..11) h += 12 else if (h == 12) h = 0
                // Dini hari jarang dimaksud: "jam 3" berarti jam 3 sore, kecuali ditulis 03.00.
                else -> if (!fixed && h in 1..5) h += 12 else loose = !fixed && h in 6..11
            }
            // Tengah malam dihitung sebagai akhir harinya: "Jumat jam 12 malam".
            if (h == 0 && part.startsWith("mal") || hour == 24) date = date?.plusDays(1)
            time = LocalTime.of(h, minute)
            return true
        }

        fun result(): LocalDateTime? {
            exact?.let { return it }
            var t = time
            val d = date ?: if (t == null && repeat == Repeat.NONE) return null else today
            // Jam yang sudah lewat hari ini: jam yang sama sore atau malamnya, kalau belum lewat juga.
            if (loose && d == today && t != null && !d.atTime(t).isAfter(now) && d.atTime(t.plusHours(12)).isAfter(now)) t = t.plusHours(12)
            if (t == null) {
                val start = d.atTime(DAY_START)
                if (start.isAfter(now)) return start
                if (weekday) return start.plusWeeks(1)
                if (repeat != Repeat.NONE) return next(start, repeat, now)
                return if (d == today) now.truncatedTo(ChronoUnit.HOURS).plusHours(2) else start
            }
            val at = d.atTime(t)
            if (at.isAfter(now)) return at
            return when {
                repeat != Repeat.NONE -> next(at, repeat, now)
                weekday -> at.plusWeeks(1)
                date == null -> at.plusDays(1)
                else -> at
            }
        }

        fun rest(): String {
            val out = StringBuilder()
            line.forEachIndexed { i, c -> if (!cut[i]) out.append(c) else if (out.isNotEmpty() && out.last() != ' ') out.append(' ') }
            var s = out.toString().replace(EMPTY_PAIR, " ").squash().trim()
            while (true) {
                val t = s.replace(LOOSE_END, "").replace(LOOSE_START, "").trim()
                if (t == s) return s
                s = t
            }
        }
    }
}

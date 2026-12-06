package com.mazan.app.ai

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.mazan.app.domain.IL_ZONE
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToInt

/** A backup thrown at the importer that the app couldn't read, and there's no Gemini key to try with. */
class BackupUnknownException(val fileName: String) : Exception("Unknown backup format: $fileName")

/**
 * Reads shifts out of another shift-tracking app's backup or export file (for example "המשמרות שלי", *.myshifts).
 * The format isn't documented, so the file is sniffed: gzip, ZIP, SQLite, JSON, XML or CSV, and every record that
 * looks like a shift (a start and an end time) is taken.
 */
object ShiftBackup {
    private const val MAX_DEPTH = 3
    private const val MAX_ROWS = 200_000

    /** Shifts found in [bytes], or null when nothing shift-like was found. [tempDir] is needed for SQLite files. */
    fun parse(bytes: ByteArray, fileName: String, tempDir: File? = null): List<ParsedShift>? {
        val rows = mutableListOf<Map<String, Any?>>()
        collect(bytes, fileName, tempDir, rows, 0)
        val shifts = rows.mapNotNull(::rowToShift)
            .distinctBy { Triple(it.date, it.start, it.end) }
            .sortedWith(compareBy({ it.date }, { it.start }))
        return shifts.ifEmpty { null }
    }

    /** The file as text (entries of a ZIP/gzip joined), when it is text at all — for the Gemini fallback. */
    fun textOf(bytes: ByteArray, depth: Int = 0): String? {
        if (depth > MAX_DEPTH) return null
        return when {
            isGzip(bytes) -> runCatching { textOf(GZIPInputStream(ByteArrayInputStream(bytes)).readBytes(), depth + 1) }.getOrNull()
            isZip(bytes) -> runCatching {
                val parts = mutableListOf<String>()
                ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        if (!e.isDirectory) textOf(z.readBytes(), depth + 1)?.let { parts += "--- ${e.name}\n$it" }
                    }
                }
                parts.joinToString("\n").ifBlank { null }
            }.getOrNull()
            isSqlite(bytes) -> null
            else -> decodeText(bytes)
        }
    }

    // ---------- Container sniffing ----------

    private fun isGzip(b: ByteArray) = b.size > 2 && b[0] == 0x1F.toByte() && b[1] == 0x8B.toByte()
    private fun isZip(b: ByteArray) = b.size > 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte() && b[2] == 3.toByte() && b[3] == 4.toByte()
    private fun isSqlite(b: ByteArray) = b.size > 16 && String(b, 0, 15, Charsets.US_ASCII) == "SQLite format 3"

    private fun decodeText(b: ByteArray): String? {
        val head = b.copyOf(minOf(b.size, 4096))
        if (head.any { it == 0.toByte() }) return null
        return String(b, Charsets.UTF_8).removePrefix("﻿").takeIf { it.isNotBlank() }
    }

    private fun collect(bytes: ByteArray, name: String, tempDir: File?, out: MutableList<Map<String, Any?>>, depth: Int) {
        if (depth > MAX_DEPTH || out.size > MAX_ROWS) return
        when {
            isGzip(bytes) -> runCatching { GZIPInputStream(ByteArrayInputStream(bytes)).readBytes() }.getOrNull()
                ?.let { collect(it, name.removeSuffix(".gz"), tempDir, out, depth + 1) }
            isZip(bytes) -> runCatching {
                ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        if (!e.isDirectory) collect(z.readBytes(), e.name, tempDir, out, depth + 1)
                    }
                }
            }
            isSqlite(bytes) -> if (tempDir != null) runCatching { sqliteRows(bytes, tempDir, out) }
            else -> {
                val text = decodeText(bytes) ?: return
                val t = text.trimStart()
                when {
                    t.startsWith("{") || t.startsWith("[") -> runCatching { jsonRows(Json.parseToJsonElement(t), out) }
                    t.startsWith("<") -> runCatching { xmlRows(t, out) }
                    else -> csvRows(text, out)
                }
            }
        }
    }

    private fun sqliteRows(bytes: ByteArray, tempDir: File, out: MutableList<Map<String, Any?>>) {
        val f = File.createTempFile("backup", ".db", tempDir)
        try {
            f.writeBytes(bytes)
            SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(0)) }
                }.filter { !it.startsWith("sqlite_") && it != "android_metadata" && it != "room_master_table" }
                for (t in tables) {
                    db.rawQuery("SELECT * FROM \"${t.replace("\"", "\"\"")}\"", null).use { c ->
                        while (c.moveToNext() && out.size < MAX_ROWS) {
                            out += (0 until c.columnCount).associate { i ->
                                c.getColumnName(i) to when (c.getType(i)) {
                                    Cursor.FIELD_TYPE_INTEGER -> c.getLong(i).toDouble()
                                    Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                                    Cursor.FIELD_TYPE_STRING -> c.getString(i)
                                    else -> null
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            f.delete()
            File(f.path + "-journal").delete()
        }
    }

    /** Every JSON object, anywhere in the tree, as a map of its simple (primitive) members. */
    private fun jsonRows(e: JsonElement, out: MutableList<Map<String, Any?>>) {
        if (out.size > MAX_ROWS) return
        when (e) {
            is JsonObject -> {
                val m = e.mapNotNull { (k, v) ->
                    (v as? JsonPrimitive)?.let { p -> k to if (p.isString) p.content else p.doubleOrNull ?: p.content.takeIf { it != "null" } }
                }.toMap()
                if (m.isNotEmpty()) out += m
                e.values.forEach { jsonRows(it, out) }
            }
            is JsonArray -> e.forEach { jsonRows(it, out) }
            else -> Unit
        }
    }

    /** Every XML element as attributes + the text of its simple child elements. */
    private fun xmlRows(text: String, out: MutableList<Map<String, Any?>>) {
        val f = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        val doc = f.newDocumentBuilder().parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
        fun walk(el: Element) {
            if (out.size > MAX_ROWS) return
            val m = mutableMapOf<String, Any?>()
            val attrs = el.attributes
            for (i in 0 until attrs.length) attrs.item(i).let { m[it.nodeName] = it.nodeValue }
            val kids = el.childNodes
            val childEls = (0 until kids.length).map { kids.item(it) }.filterIsInstance<Element>()
            for (c in childEls) {
                val simple = (0 until c.childNodes.length).none { c.childNodes.item(it).nodeType == Node.ELEMENT_NODE }
                if (simple && c.textContent.isNotBlank()) m[c.tagName] = c.textContent.trim()
            }
            if (m.isNotEmpty()) out += m
            childEls.forEach(::walk)
        }
        walk(doc.documentElement)
    }

    private fun csvRows(text: String, out: MutableList<Map<String, Any?>>) {
        val lines = text.lines().filter { it.isNotBlank() }
        if (lines.size < 2) return
        val header = lines[0]
        val delim = listOf('\t', ';', ',').maxBy { d -> header.count { it == d } }
        val cols = splitCsv(header, delim)
        if (cols.size < 2) return
        for (line in lines.drop(1).take(MAX_ROWS)) {
            val v = splitCsv(line, delim)
            out += cols.indices.associate { i -> cols[i] to v.getOrNull(i) }
        }
    }

    private fun splitCsv(line: String, d: Char): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                ch == d && !quoted -> { out += sb.toString().trim(); sb.clear() }
                else -> sb.append(ch)
            }
            i++
        }
        out += sb.toString().trim()
        return out
    }

    // ---------- One record → one shift ----------

    private val START = Regex("start|begin|from|clockin|checkin|entry|timein|^in$|כניסה|התחלה")
    private val END = Regex("end|finish|until|^to$|clockout|checkout|exit|timeout|^out$|יציאה|סיום")
    private val BREAK = Regex("break|pause|הפסקה")
    private val DATE = Regex("date|day|תאריך")
    private val NOTE = Regex("note|comment|remark|desc|הערה")
    private val TIPS = Regex("^tip|tips|טיפ")
    private val BONUS = Regex("bonus|בונוס")

    private fun normKey(k: String) = k.lowercase().filter { it.isLetterOrDigit() }

    private sealed interface When {
        data class At(val t: LocalDateTime) : When
        data class Day(val d: LocalDate) : When
        data class Clock(val t: LocalTime) : When
    }

    private val ISO_DT = Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})[T ](\d{1,2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?\s*(Z|[+-]\d{2}:?\d{2})?$""")
    private val IL_DT = Regex("""^(\d{1,2})[/.](\d{1,2})[/.](\d{2,4})[ T,]+(\d{1,2}):(\d{2})(?::\d{2})?$""")
    private val ISO_D = Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})$""")
    private val IL_D = Regex("""^(\d{1,2})[/.](\d{1,2})[/.](\d{2,4})$""")
    private val CLOCK = Regex("""^(\d{1,2}):(\d{2})(?::\d{2})?$""")

    private fun epoch(ms: Long) = When.At(Instant.ofEpochMilli(ms).atZone(IL_ZONE).toLocalDateTime())
    private fun year(s: String) = s.toInt().let { if (it < 100) 2000 + it else it }

    private fun parseWhen(v: Any?): When? = runCatching {
        when (v) {
            is Number -> {
                val n = v.toDouble()
                when {
                    n > 1e11 -> epoch(n.toLong())
                    n > 1e8 -> epoch((n * 1000).toLong())
                    else -> null
                }
            }
            is String -> {
                val s = v.trim()
                if (s.isEmpty()) return@runCatching null
                if (s.all { it.isDigit() } && (s.length == 10 || s.length == 13)) return@runCatching parseWhen(s.toDouble())
                ISO_DT.matchEntire(s)?.let { m ->
                    val g = m.groupValues
                    val local = LocalDateTime.of(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].ifEmpty { "0" }.toInt())
                    val zone = g[7]
                    return@runCatching When.At(
                        if (zone.isEmpty()) local
                        else OffsetDateTime.of(local, if (zone == "Z") ZoneOffset.UTC else ZoneOffset.of(zone.let { if (it.length == 5) it.substring(0, 3) + ":" + it.substring(3) else it }))
                            .atZoneSameInstant(IL_ZONE).toLocalDateTime(),
                    )
                }
                IL_DT.matchEntire(s)?.let { m ->
                    val g = m.groupValues
                    return@runCatching When.At(LocalDateTime.of(year(g[3]), g[2].toInt(), g[1].toInt(), g[4].toInt(), g[5].toInt()))
                }
                ISO_D.matchEntire(s)?.let { m -> return@runCatching When.Day(LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())) }
                IL_D.matchEntire(s)?.let { m -> return@runCatching When.Day(LocalDate.of(year(m.groupValues[3]), m.groupValues[2].toInt(), m.groupValues[1].toInt())) }
                CLOCK.matchEntire(s)?.let { m -> return@runCatching When.Clock(LocalTime.of(m.groupValues[1].toInt() % 24, m.groupValues[2].toInt())) }
                null
            }
            else -> null
        }
    }.getOrNull()

    private fun num(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> v.trim().replace(",", ".").toDoubleOrNull()
        else -> null
    }

    private fun breakMinutes(key: String, v: Any?): Int? {
        if (v is String) CLOCK.matchEntire(v.trim())?.let { return it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }
        val n = num(v) ?: return null
        if (n <= 0) return 0
        return when {
            "min" in key -> n
            "hour" in key -> n * 60
            n >= 60_000 -> n / 60_000
            n < 10 -> n * 60
            else -> n
        }.roundToInt()
    }

    private data class Side(val at: LocalDateTime?, val day: LocalDate?, val clock: LocalTime?)

    private fun side(entries: List<Pair<String, Any?>>, pattern: Regex): Side {
        var at: LocalDateTime? = null; var day: LocalDate? = null; var clock: LocalTime? = null
        for ((k, v) in entries) {
            if (!pattern.containsMatchIn(k) || BREAK.containsMatchIn(k)) continue
            val minuteOfDay = if ("min" in k) num(v)?.takeIf { it >= 0 && it < 2880 && v !is String } else null
            val w = minuteOfDay?.let { m -> When.Clock(LocalTime.of((m.toInt() / 60) % 24, m.toInt() % 60)) } ?: parseWhen(v)
            when (w) {
                is When.At -> if (at == null) at = w.t
                is When.Day -> if (day == null) day = w.d
                is When.Clock -> if (clock == null) clock = w.t
                null -> Unit
            }
        }
        return Side(at, day, clock)
    }

    fun rowToShift(row: Map<String, Any?>): ParsedShift? {
        val entries = row.entries.map { normKey(it.key) to it.value }
        val s = side(entries, START)
        val e = side(entries, END)
        val exact = setOf("date", "day", "תאריך", "shiftdate", "workdate", "workday")
        val generic = entries.sortedBy { if (it.first in exact) 0 else 1 }.firstNotNullOfOrNull { (k, v) ->
            if (!DATE.containsMatchIn(k) || START.containsMatchIn(k) || END.containsMatchIn(k)) null
            else when (val w = parseWhen(v)) { is When.Day -> w.d; is When.At -> w.t.toLocalDate(); else -> null }
        }
        val start = s.at ?: s.clock?.let { c -> (s.day ?: generic)?.atTime(c) } ?: return null
        var end = e.at ?: e.clock?.let { c -> (e.day ?: generic ?: start.toLocalDate()).atTime(c) } ?: return null
        if (e.at == null && e.day == null && !end.isAfter(start)) end = end.plusDays(1)
        val minutes = Duration.between(start, end).toMinutes()
        if (minutes <= 0 || minutes > 24 * 60) return null

        var brk: Int? = null; var note: String? = null; var tips: Double? = null; var bonus: Double? = null
        for ((k, v) in entries) {
            when {
                brk == null && BREAK.containsMatchIn(k) -> brk = breakMinutes(k, v)
                note == null && NOTE.containsMatchIn(k) -> note = (v as? String)?.trim()?.takeIf { it.isNotEmpty() }
                tips == null && TIPS.containsMatchIn(k) -> tips = num(v)?.takeIf { it > 0 }
                bonus == null && BONUS.containsMatchIn(k) -> bonus = num(v)?.takeIf { it > 0 }
            }
        }
        fun hm(t: LocalDateTime) = String.format(java.util.Locale.ROOT, "%02d:%02d", t.hour, t.minute)
        return ParsedShift(
            date = start.toLocalDate().toString(), start = hm(start), end = hm(end),
            breakMinutes = brk?.takeIf { it in 1 until minutes.toInt() }, note = note, tips = tips, bonus = bonus,
        )
    }
}

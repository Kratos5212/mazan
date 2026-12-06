package com.mazan.app.ai

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mazan.app.domain.IL_ZONE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class ShiftBackupTest {
    private fun ms(s: String) = LocalDateTime.parse(s).atZone(IL_ZONE).toInstant().toEpochMilli()
    private val tmp: File = Files.createTempDirectory("backup").toFile()

    private val dateJson = """{"version":3,"shifts":[
        {"date":"2026-11-03","start":"08:00","end":"16:30","break":30,"note":"בוקר"},
        {"date":"2026-11-04","start":"22:00","end":"06:00","tips":120}]}"""

    @Test fun jsonEpochMillis() {
        val json = """[{"id":1,"startTime":${ms("2026-11-03T08:00")},"endTime":${ms("2026-11-03T16:15")},"calendarId":7},
            {"id":2,"startTime":${ms("2026-11-05T17:00")},"endTime":${ms("2026-11-06T01:00")}}]"""
        val s = ShiftBackup.parse(json.toByteArray(), "MyShifts.myshifts")!!
        assertEquals(2, s.size)
        assertEquals(ParsedShift("2026-11-03", "08:00", "16:15"), s[0])
        assertEquals(ParsedShift("2026-11-05", "17:00", "01:00"), s[1])
    }

    @Test fun jsonDateAndClock() {
        val s = ShiftBackup.parse(dateJson.toByteArray(), "x.myshifts")!!
        assertEquals(ParsedShift("2026-11-03", "08:00", "16:30", breakMinutes = 30, note = "בוקר"), s[0])
        assertEquals(ParsedShift("2026-11-04", "22:00", "06:00", tips = 120.0), s[1])
    }

    @Test fun csvHebrewHeaders() {
        val csv = "תאריך,כניסה,יציאה,הפסקה\n03/11/2026,08:00,16:30,30\n04/11/2026,22:00,06:00,0\n"
        val s = ShiftBackup.parse(csv.toByteArray(), "export.csv")!!
        assertEquals(listOf(ParsedShift("2026-11-03", "08:00", "16:30", breakMinutes = 30), ParsedShift("2026-11-04", "22:00", "06:00")), s)
    }

    @Test fun zipAndGzip() {
        val zip = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z -> z.putNextEntry(ZipEntry("data/shifts.json")); z.write(dateJson.toByteArray()); z.closeEntry() }
        }.toByteArray()
        assertEquals(2, ShiftBackup.parse(zip, "b.myshifts")!!.size)
        val gz = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(dateJson.toByteArray()) } }.toByteArray()
        assertEquals(2, ShiftBackup.parse(gz, "b.myshifts")!!.size)
    }

    @Test fun xmlAttributesAndChildren() {
        val xml = """<backup><shift start="2026-11-03T08:00:00Z" end="2026-11-03T14:00:00Z"/>
            <shift><date>2026-11-04</date><from>09:00</from><to>13:00</to></shift></backup>"""
        val s = ShiftBackup.parse(xml.toByteArray(), "b.xml")!!
        assertEquals(ParsedShift("2026-11-03", "10:00", "16:00"), s[0]) // UTC → Israel (winter, +2)
        assertEquals(ParsedShift("2026-11-04", "09:00", "13:00"), s[1])
    }

    @Test fun garbageIsNull() {
        assertNull(ShiftBackup.parse(ByteArray(500) { (it * 37 % 256).toByte() }, "x.bin", tmp))
        assertNull(ShiftBackup.parse("hello world\nnothing here".toByteArray(), "x.txt"))
        assertNull(ShiftBackup.parse("""{"name":"x","items":[1,2,3]}""".toByteArray(), "x.json"))
    }

    @Test fun sqliteTable() {
        val f = File(tmp, "src.db")
        SQLiteDatabase.openOrCreateDatabase(f, null).use { db ->
            db.execSQL("CREATE TABLE shifts (id INTEGER PRIMARY KEY, start INTEGER, `end` INTEGER, breakMin INTEGER, comment TEXT)")
            db.execSQL("INSERT INTO shifts (start, `end`, breakMin, comment) VALUES (${ms("2026-11-03T08:00")}, ${ms("2026-11-03T16:00")}, 20, 'x')")
            db.execSQL("CREATE TABLE settings (k TEXT, v TEXT)")
        }
        val s = ShiftBackup.parse(f.readBytes(), "b.myshifts", tmp)!!
        assertEquals(listOf(ParsedShift("2026-11-03", "08:00", "16:00", breakMinutes = 20, note = "x")), s)
    }

    @Test fun textOfForGeminiFallback() {
        assertEquals("abc", ShiftBackup.textOf("﻿abc".toByteArray()))
        assertNull(ShiftBackup.textOf(byteArrayOf(0, 1, 2, 3)))
    }
}

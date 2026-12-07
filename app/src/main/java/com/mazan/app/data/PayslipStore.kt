package com.mazan.app.data

import android.content.Context
import android.net.Uri
import com.mazan.app.ai.ParsedPayslip
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** Moving between what Gemini read ([ParsedPayslip]) and a saved payslip, and keeping the payslip's file. */
object PayslipStore {
    private val json = Json { ignoreUnknownKeys = true }

    /** The full reading as JSON, as stored in [PayslipEntity.raw]. */
    fun rawOf(p: ParsedPayslip): String = json.encodeToString(ParsedPayslip.serializer(), p.copy(sourceIndex = null))

    fun parseRaw(raw: String?): ParsedPayslip? =
        raw?.let { runCatching { json.decodeFromString(ParsedPayslip.serializer(), it) }.getOrNull() }

    /** [e] with every value from [p] (and [p] itself as raw). Id, job, month and file stay as they are. */
    fun applyParsed(e: PayslipEntity, p: ParsedPayslip): PayslipEntity = e.copy(
        gross = p.gross, net = p.net, incomeTax = p.incomeTax, nationalInsurance = p.nationalInsurance, healthTax = p.healthTax,
        pensionEmployee = p.pensionEmployee, studyFund = p.studyFundEmployee, hoursTotal = p.hoursTotal, hours100 = p.hours100,
        hours125 = p.hours125, hours150 = p.hours150, hours175 = p.hours175, hours200 = p.hours200, travel = p.travel,
        hourlyRate = p.hourlyRate, advances = p.advances, netSalary = p.netSalary, meals = p.meals,
        otherDeductions = p.otherDeductions, bonus = p.bonus, employerPension = p.employerPension, severance = p.severance,
        pensionableSalary = p.pensionableSalary, vacationBalance = p.vacationBalance, sickBalance = p.sickBalance,
        raw = rawOf(p),
    )

    /** What was read from the payslip: the stored reading, else rebuilt from the saved values (payslips from before v5). */
    fun toParsed(e: PayslipEntity): ParsedPayslip = parseRaw(e.raw) ?: ParsedPayslip(
        year = e.year, month = e.month, gross = e.gross, net = e.net, incomeTax = e.incomeTax,
        nationalInsurance = e.nationalInsurance, healthTax = e.healthTax, pensionEmployee = e.pensionEmployee,
        studyFundEmployee = e.studyFund, hoursTotal = e.hoursTotal, hours100 = e.hours100, hours125 = e.hours125,
        hours150 = e.hours150, hours175 = e.hours175, hours200 = e.hours200, hourlyRate = e.hourlyRate, travel = e.travel,
        advances = e.advances, netSalary = e.netSalary, meals = e.meals, otherDeductions = e.otherDeductions, bonus = e.bonus,
        employerPension = e.employerPension, severance = e.severance, pensionableSalary = e.pensionableSalary,
        vacationBalance = e.vacationBalance, sickBalance = e.sickBalance,
    )

    /** Copies a picked file into filesDir/payslips under a random name; returns its path. */
    fun copyIn(context: Context, uri: Uri): String? = runCatching {
        val mime = context.contentResolver.getType(uri)
        val ext = if (mime == "application/pdf" || uri.path.orEmpty().endsWith(".pdf", true)) "pdf" else "jpg"
        val dir = File(context.filesDir, "payslips").apply { mkdirs() }
        val f = File(dir, "${UUID.randomUUID()}.$ext")
        context.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } } ?: return null
        f.absolutePath
    }.getOrNull()

    /** The stored file, if it is still there. */
    fun fileOf(e: PayslipEntity): File? = e.filePath?.let(::File)?.takeIf { it.isFile }
}

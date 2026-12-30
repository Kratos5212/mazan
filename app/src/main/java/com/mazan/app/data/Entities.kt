package com.mazan.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mazan.app.domain.JobRules
import com.mazan.app.domain.PayType
import com.mazan.app.domain.PayslipValues
import com.mazan.app.domain.Recurrence
import com.mazan.app.domain.RecurrenceRule
import com.mazan.app.domain.ShiftInput
import com.mazan.app.domain.ShiftKind
import com.mazan.app.domain.TaxMode
import com.mazan.app.domain.WorkWeek
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import java.time.LocalDate

@Serializable
@Entity(tableName = "jobs")
data class JobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val employer: String = "",
    val colorIndex: Int = 0,
    val payType: PayType = PayType.HOURLY,
    val hourlyRate: Double = 0.0,
    val monthlySalary: Double = 0.0,
    val globalOvertimeHours: Double = 0.0,
    val globalOvertimePay: Double = 0.0,
    val workWeek: WorkWeek = WorkWeek.FIVE,
    val customDailyHours: Double? = null,
    val weeklyOvertime: Boolean = true,
    val restDayPay: Boolean = true,
    val nightBonusPct: Double = 0.0,
    val travelPerDay: Double = 0.0,
    val travelMonthlyCap: Double = 0.0,
    val startEpochDay: Long = LocalDate.now().toEpochDay(),
    val pensionEnabled: Boolean = true,
    val pensionEmployeePct: Double = 6.0,
    val pensionProvider: String = "",
    val studyFundEnabled: Boolean = false,
    val studyFundEmployeePct: Double = 2.5,
    val studyFundProvider: String = "",
    val taxMode: TaxMode = TaxMode.PRIMARY,
    val secondaryTaxRatePct: Double = 47.0,
    val paydayOfMonth: Int = 9,
    val defaultBreakMinutes: Int = 0,
    val jobScopePct: Double = 100.0,
    /** Advance received every month (0 = none). Used only when the month has no payslip and no recorded advance. */
    val fixedAdvance: Double = 0.0,
    /** Travel as a fixed monthly sum (replaces travel per day when > 0). */
    val travelMonthly: Double = 0.0,
    /** Bonus paid every month with the same amount (part of gross, not pensionable). */
    val monthlyBonus: Double = 0.0,
    /** Meals deducted from pay (estimate until the payslip arrives). */
    val mealPerShift: Double = 0.0,
    val mealMonthly: Double = 0.0,
    val archived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    /**
     * Weekdays never worked (0 = Sunday … 6 = Saturday); null = from the work week (5 days: Fri+Sat, 6 days: Sat).
     * Stored as "5,6"; in backups as a JSON array (a "5,6" string is read too).
     */
    @Serializable(with = DaysOffSerializer::class)
    val daysOff: List<Int>? = null,
) {
    /** The weekdays (0 = Sunday) this job is never worked. */
    val effectiveDaysOff: Set<Int> get() = daysOff?.toSet() ?: if (workWeek == WorkWeek.SIX) setOf(6) else setOf(5, 6)

    fun toRules() = JobRules(
        id = id, payType = payType, hourlyRate = hourlyRate, monthlySalary = monthlySalary,
        globalOvertimeHours = globalOvertimeHours, globalOvertimePay = globalOvertimePay,
        workWeek = workWeek, customDailyHours = customDailyHours, weeklyOvertime = weeklyOvertime,
        restDayPay = restDayPay, nightBonusPct = nightBonusPct, travelPerDay = travelPerDay,
        travelMonthlyCap = travelMonthlyCap, pensionEnabled = pensionEnabled,
        pensionEmployeePct = pensionEmployeePct, studyFundEnabled = studyFundEnabled,
        studyFundEmployeePct = studyFundEmployeePct, taxMode = taxMode,
        secondaryTaxRate = secondaryTaxRatePct / 100.0,
        jobScopePct = jobScopePct,
        travelMonthly = travelMonthly, monthlyBonus = monthlyBonus,
        mealPerShift = mealPerShift, mealMonthly = mealMonthly,
    )

    val startDate: LocalDate get() = LocalDate.ofEpochDay(startEpochDay)
}

@Serializable
@Entity(
    tableName = "shifts",
    foreignKeys = [ForeignKey(entity = JobEntity::class, parentColumns = ["id"], childColumns = ["jobId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("jobId"), Index("startMillis")],
)
data class ShiftEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: Long,
    val startMillis: Long,
    /** null while the shift is running (clocked in). */
    val endMillis: Long? = null,
    val breakMinutes: Int = 0,
    val kind: ShiftKind = ShiftKind.WORK,
    val bonus: Double = 0.0,
    val tips: Double = 0.0,
    val travel: Boolean = true,
    val note: String = "",
) {
    fun toInput(now: Long) = ShiftInput(
        id = id, startMillis = startMillis, endMillis = endMillis ?: maxOf(now, startMillis),
        breakMinutes = breakMinutes, kind = kind, bonus = bonus, tips = tips, travel = travel,
    )
    val isRunning get() = endMillis == null
}

enum class PaymentCategory {
    HOUSING, ARNONA, UTILITIES, PHONE_INTERNET, INSURANCE, CAR, TRANSPORT, LOAN, CREDIT_CARD,
    SUBSCRIPTIONS, EDUCATION, KIDS, HEALTH, GROCERIES, SAVINGS, DONATIONS, TAXES, INCOME, OTHER,
}

enum class PayMethod { TRANSFER, STANDING_ORDER, CREDIT_CARD, CHEQUE, CASH, OTHER }

enum class InsuranceType {
    HEALTH, LIFE, CAR_MANDATORY, CAR_COMPREHENSIVE, CAR_THIRD_PARTY, HOME_STRUCTURE, HOME_CONTENTS,
    MORTGAGE_LIFE, DISABILITY, CRITICAL_ILLNESS, NURSING, TRAVEL, DENTAL, PET, OTHER,
}

@Serializable
@Entity(tableName = "payments")
data class PaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val amount: Double,
    val category: PaymentCategory = PaymentCategory.OTHER,
    val isIncome: Boolean = false,
    val recurrence: Recurrence = Recurrence.MONTHLY,
    val intervalCount: Int = 1,
    val startEpochDay: Long,
    val endEpochDay: Long? = null,
    val installments: Int? = null,
    val reminderDaysBefore: Int = 1,
    /** Standing order / direct debit: considered paid automatically on the due date. */
    val autoPay: Boolean = false,
    val note: String = "",
    val provider: String = "",
    val policyNumber: String = "",
    val insuranceType: InsuranceType? = null,
    /** Policy renewal date (insurance) — gets its own reminder. */
    val renewalEpochDay: Long? = null,
    val method: PayMethod = PayMethod.OTHER,
    /** Cheques: number of the first cheque in the current batch (digits), how many were given, and the first cheque's date. */
    val chequeFirstNumber: String = "",
    val chequeCount: Int? = null,
    val chequeFromEpochDay: Long? = null,
    val archived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
) {
    fun rule() = RecurrenceRule(
        recurrence = recurrence, interval = intervalCount, start = LocalDate.ofEpochDay(startEpochDay),
        end = endEpochDay?.let(LocalDate::ofEpochDay), installments = installments,
    )
}

@Serializable
@Entity(
    tableName = "payment_marks",
    foreignKeys = [ForeignKey(entity = PaymentEntity::class, parentColumns = ["id"], childColumns = ["paymentId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["paymentId", "dueEpochDay"], unique = true)],
)
data class PaymentMarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val paymentId: Long,
    val dueEpochDay: Long,
    val paidEpochDay: Long,
    val amount: Double,
    /** Set for a payment that would count as paid by itself (standing order, card, cheque) but was unticked. */
    @androidx.room.ColumnInfo(defaultValue = "0") val unpaid: Boolean = false,
)

@Serializable
@Entity(
    tableName = "payslips",
    foreignKeys = [ForeignKey(entity = JobEntity::class, parentColumns = ["id"], childColumns = ["jobId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("jobId")],
)
data class PayslipEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: Long,
    val year: Int,
    val month: Int,
    val gross: Double? = null,
    val net: Double? = null,
    val incomeTax: Double? = null,
    val nationalInsurance: Double? = null,
    val healthTax: Double? = null,
    val pensionEmployee: Double? = null,
    val studyFund: Double? = null,
    val hoursTotal: Double? = null,
    val hours100: Double? = null,
    val hours125: Double? = null,
    val hours150: Double? = null,
    val hours175: Double? = null,
    val hours200: Double? = null,
    val travel: Double? = null,
    val hourlyRate: Double? = null,
    val advances: Double? = null,
    val netSalary: Double? = null,
    val meals: Double? = null,
    val otherDeductions: Double? = null,
    val bonus: Double? = null,
    val employerPension: Double? = null,
    val severance: Double? = null,
    val pensionableSalary: Double? = null,
    val vacationBalance: Double? = null,
    val sickBalance: Double? = null,
    val filePath: String? = null,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    /** The full ParsedPayslip JSON as read from the file (null for payslips saved before v5). */
    val raw: String? = null,
) {
    fun values() = PayslipValues(
        gross, net, incomeTax, nationalInsurance, healthTax, pensionEmployee, studyFund, hoursTotal,
        hours100, hours125, hours150, hours175, hours200, travel, hourlyRate, advances,
        netSalary, meals, otherDeductions, bonus, employerPension, severance, pensionableSalary, vacationBalance, sickBalance,
    )
}

/** A day marked "didn't work" for a job: not paid, and not counted as a missing day. */
@Serializable
@Entity(
    tableName = "day_offs",
    foreignKeys = [ForeignKey(entity = JobEntity::class, parentColumns = ["id"], childColumns = ["jobId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["jobId", "epochDay"])],
)
data class DayOffEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: Long,
    val epochDay: Long,
    val note: String = "",
) {
    val date: LocalDate get() = LocalDate.ofEpochDay(epochDay)
}

/** Room: a list of weekdays as "5,6". */
class Converters {
    @androidx.room.TypeConverter
    fun daysToText(v: List<Int>?): String? = v?.joinToString(",")

    @androidx.room.TypeConverter
    fun textToDays(v: String?): List<Int>? = v?.let(::parseDaysOff)
}

fun parseDaysOff(text: String): List<Int> =
    text.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 0..6 }.distinct().sorted()

/** Reads a JSON array of weekdays, or a "5,6" string (older web backups); writes an array. */
object DaysOffSerializer : kotlinx.serialization.json.JsonTransformingSerializer<List<Int>>(
    kotlinx.serialization.builtins.ListSerializer(Int.serializer()),
) {
    override fun transformDeserialize(element: kotlinx.serialization.json.JsonElement): kotlinx.serialization.json.JsonElement {
        if (element is kotlinx.serialization.json.JsonPrimitive && element.isString)
            return kotlinx.serialization.json.JsonArray(parseDaysOff(element.content).map { kotlinx.serialization.json.JsonPrimitive(it) })
        if (element is kotlinx.serialization.json.JsonArray)
            return kotlinx.serialization.json.JsonArray(element.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() }
                .filter { it in 0..6 }.distinct().sorted().map { kotlinx.serialization.json.JsonPrimitive(it) })
        return element
    }
}

/** A salary advance (מפרעה / מקדמה על חשבון שכר), deducted from the month's net pay. */
@Serializable
@Entity(
    tableName = "advances",
    foreignKeys = [ForeignKey(entity = JobEntity::class, parentColumns = ["id"], childColumns = ["jobId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("jobId"), Index("epochDay")],
)
data class AdvanceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: Long,
    val epochDay: Long,
    val amount: Double,
    val note: String = "",
) {
    val date: LocalDate get() = LocalDate.ofEpochDay(epochDay)
}

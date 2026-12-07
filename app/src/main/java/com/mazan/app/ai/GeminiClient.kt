package com.mazan.app.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class AiException(val kind: Kind, message: String, val code: Int = 0, val retryDelayMs: Long? = null) : Exception(message) {
    /** BUSY: Google overloaded (free to retry). QUOTA_DAY: daily free quota used up. DROPPED: connection lost mid-request. */
    enum class Kind { NO_KEY, BAD_KEY, QUOTA, QUOTA_DAY, BUSY, NETWORK, DROPPED, PARSE, TOO_LARGE, OTHER }
}

/** A document prepared for upload: bytes + MIME type. */
class Attachment(val mime: String, val bytes: ByteArray)

/**
 * Reads payslips, schedules and bills with Google's Gemini API (free tier, the user's own key
 * from aistudio.google.com). Nothing is sent unless the user picks a file and taps "Analyze".
 */
class GeminiClient(private val prefs: android.content.SharedPreferences? = null) {
    /** Models that refuse thinkingConfig (remembered so the extra request happens only once). */
    private val noThinking: MutableSet<String> = prefs?.getStringSet("no_thinking", emptySet()).orEmpty().toMutableSet()

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
    private val base = "https://generativelanguage.googleapis.com/v1beta"

    suspend fun listModels(key: String): List<String> = withContext(Dispatchers.IO) {
        if (key.isBlank()) throw AiException(AiException.Kind.NO_KEY, "No API key")
        val req = Request.Builder().url("$base/models?pageSize=200").header("x-goog-api-key", key).build()
        val body = execute(req)
        val root = json.parseToJsonElement(body).jsonObject
        root["models"]?.jsonArray.orEmpty().mapNotNull { m ->
            val o = m.jsonObject
            val name = o["name"]?.jsonPrimitive?.contentOrNull?.removePrefix("models/") ?: return@mapNotNull null
            val methods = o["supportedGenerationMethods"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
            name.takeIf { "generateContent" in methods && name.startsWith("gemini") }
        }.sortedWith(compareByDescending<String> { "flash" in it }.thenByDescending { it })
    }

    /** [backupText]: the text of a shift-app backup the app couldn't read itself; sent as text instead of a file. */
    suspend fun analyze(key: String, model: String, files: List<Attachment>, context: ImportContext, backupText: String? = null): ImportResult =
        withContext(Dispatchers.IO) {
            if (key.isBlank()) throw AiException(AiException.Kind.NO_KEY, "No API key")
            val total = files.sumOf { it.bytes.size }
            if (total > 18 * 1024 * 1024) throw AiException(AiException.Kind.TOO_LARGE, "Files too large")
            val payload = buildJsonObject {
                putJsonArray("contents") {
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", Prompts.extraction(context)) })
                            if (backupText != null) {
                                add(buildJsonObject { put("text", Prompts.BACKUP_NOTE) })
                                add(buildJsonObject { put("text", backupText) })
                            }
                            files.forEach { f ->
                                add(buildJsonObject {
                                    putJsonObject("inline_data") {
                                        put("mime_type", f.mime)
                                        put("data", Base64.encodeToString(f.bytes, Base64.NO_WRAP))
                                    }
                                })
                            }
                        }
                    })
                }
            }
            val name = model.ifBlank { "gemini-flash-latest" }
            fun request(thinking: Boolean): Request {
                val full = buildJsonObject {
                    payload.forEach { (k, v) -> put(k, v) }
                    putJsonObject("generationConfig") {
                        put("temperature", 0.0)
                        put("responseMimeType", "application/json")
                        // No "thinking": answers come faster (fewer dropped connections) and use fewer tokens.
                        if (thinking) putJsonObject("thinkingConfig") { put("thinkingBudget", 0) }
                    }
                }
                return Request.Builder()
                    .url("$base/models/$name:generateContent")
                    .header("x-goog-api-key", key)
                    .post(full.toString().toRequestBody("application/json".toMediaType()))
                    .build()
            }
            val body = try {
                execute(request(thinking = name !in noThinking))
            } catch (e: AiException) {
                // Any 400 (rejected before any work, so free) may be the thinking setting: some models answer only
                // "Request contains an invalid argument". Ask once more without it and remember the model.
                if (e.code != 400 || e.kind == AiException.Kind.BAD_KEY || name in noThinking) throw e
                noThinking += name
                prefs?.edit()?.putStringSet("no_thinking", noThinking.toSet())?.apply()
                execute(request(thinking = false))
            }
            val text = runCatching {
                val root = json.parseToJsonElement(body).jsonObject
                root["candidates"]!!.jsonArray[0].jsonObject["content"]!!.jsonObject["parts"]!!.jsonArray
                    .mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
                    .joinToString("")
            }.getOrElse { throw AiException(AiException.Kind.PARSE, "Unexpected response") }
            parseResult(text)
        }

    fun parseResult(text: String): ImportResult {
        val cleaned = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        return runCatching { json.decodeFromString<ImportResult>(cleaned) }
            .getOrElse { throw AiException(AiException.Kind.PARSE, "Could not read the AI answer") }
    }

    private fun execute(req: Request): String {
        val resp = try {
            http.newCall(req).execute()
        } catch (e: java.io.IOException) {
            throw AiException(AiException.Kind.NETWORK, e.message ?: "Network error")
        }
        resp.use {
            val body = it.body?.string().orEmpty()
            if (!it.isSuccessful) {
                val (kind, delay) = AiPolicy.classify(it.code, body)
                val msg = runCatching {
                    json.parseToJsonElement(body).jsonObject["error"]!!.jsonObject["message"]!!.jsonPrimitive.content
                }.getOrDefault("HTTP ${it.code}")
                throw AiException(kind, msg, it.code, delay)
            }
            return body
        }
    }

    companion object {
        /** Loads an image/PDF from a content Uri; images are downscaled to keep uploads small. */
        fun load(context: Context, uri: Uri): Attachment {
            val cr = context.contentResolver
            val mime = cr.getType(uri) ?: if (uri.path.orEmpty().endsWith(".pdf", ignoreCase = true)) "application/pdf" else "image/jpeg"
            val raw = cr.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
            if (!mime.startsWith("image/")) return Attachment(mime, raw)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
            val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return Attachment(mime, raw)
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
            bmp.recycle()
            return Attachment("image/jpeg", out.toByteArray())
        }
    }
}

data class ImportContext(
    val today: LocalDate,
    val personName: String,
    val jobNames: List<String>,
)

object Prompts {
    const val BACKUP_NOTE = "This file is a backup/export from a shift-tracking app: return every work shift in it. Its text follows."

    fun extraction(c: ImportContext): String = """
You extract structured data for an Israeli personal work-hours & finance app. The user uploaded one or more images/PDFs.
They may be in Hebrew or English. Analyze this one file. Today is ${c.today}. Classify the document and return ONLY JSON matching this schema:

{
  "documentType": "payslip" | "shift_schedule" | "bill" | "receipt" | "insurance_policy" | "bank_statement" | "other",
  "summary": "one short sentence in Hebrew describing what you found",
  "payslips": [ {
     "employer": string|null, "year": int|null, "month": int|null (1-12, the pay month, not the print date),
     "gross": number|null  (ברוטו / סה"כ תשלומים),
     "net": number|null    (נטו לתשלום — the final amount transferred, after advances),
     "incomeTax": number|null (מס הכנסה),
     "nationalInsurance": number|null (ביטוח לאומי),
     "healthTax": number|null (מס בריאות),
     "pensionEmployee": number|null (employee share only: פנסיה/תגמולי עובד),
     "studyFundEmployee": number|null (קרן השתלמות - employee share),
     "hoursTotal": number|null, "hours100": number|null, "hours125": number|null,
     "hours150": number|null, "hours175": number|null, "hours200": number|null,
     "hourlyRate": number|null (תעריף לשעה), "monthlySalary": number|null (שכר בסיס for monthly employees),
     "travel": number|null (נסיעות), "creditPoints": number|null (נקודות זיכוי),
     "advances": number|null (מפרעה / מקדמה על חשבון שכר deducted this month),
     "travelPerDay": number|null (daily travel rate, נסיעות ליום / תעריף נסיעה), "workDays": number|null (ימי עבודה),
     "pensionEmployeePct": number|null (employee pension % if printed), "studyFundEmployeePct": number|null,
     "jobScopePct": number|null (חלקיות משרה / אחוז משרה, 1-100),
     "startDate": "YYYY-MM-DD"|null (תאריך תחילת עבודה / ותק),
     "fixedTaxRatePct": number|null (only if the payslip states a fixed or coordinated tax rate, e.g. 47 or 10),
     "globalOvertimePay": number|null (שעות נוספות גלובליות amount),
     "pensionProvider": string|null, "studyFundProvider": string|null,
     "netSalary": number|null (שכר נטו — after mandatory deductions, before voluntary ones),
     "meals": number|null (ארוחות / אוכל / כלכלה deducted),
     "otherDeductions": number|null (sum of all OTHER voluntary deductions, excluding advances and meals),
     "bonus": number|null (sum of בונוס / פרמיה / מענק / תוספת lines in the payments table),
     "travelIsMonthly": boolean|null (true when the נסיעות line is a fixed monthly sum, e.g. quantity 1),
     "pensionableSalary": number|null (שכר לקופ"ג / שכר מבוטח), "employerPension": number|null (קופ"ג מעסיק / תגמולי מעסיק),
     "severance": number|null (פיצויים חודשי / פיצויי מעסיק),
     "vacationBalance": number|null (current vacation-days balance, יתרה of חופש), "sickBalance": number|null (יתרה of מחלה)
  } ] (empty array if no payslip; a PDF may contain several months — one entry per month),
  "shifts": [ { "date": "YYYY-MM-DD", "start": "HH:MM", "end": "HH:MM", "breakMinutes": int|null, "note": string|null, "tips": number|null, "bonus": number|null } ],
  "payments": [ {
     "title": string, "amount": number, "dueDate": "YYYY-MM-DD"|null,
     "recurrence": "once"|"weekly"|"monthly"|"yearly"|"every_n_months"|"installments"|null,
     "intervalCount": int|null, "installments": int|null,
     "category": "housing"|"arnona"|"utilities"|"phone_internet"|"insurance"|"car"|"transport"|"loan"|"credit_card"|"subscriptions"|"education"|"kids"|"health"|"groceries"|"savings"|"donations"|"taxes"|"income"|"other",
     "isIncome": boolean,
     "provider": string|null (company name, e.g. insurance company like כלל, מגדל, הראל, הפניקס, מנורה, איילון, ביטוח ישיר),
     "policyNumber": string|null,
     "insuranceType": "health"|"life"|"car_mandatory"|"car_comprehensive"|"car_third_party"|"home_structure"|"home_contents"|"mortgage_life"|"disability"|"critical_illness"|"nursing"|"travel"|"dental"|"pet"|"other"|null,
     "renewalDate": "YYYY-MM-DD"|null,
     "method": "transfer"|"standing_order"|"credit_card"|"cheque"|"cash"|null,
     "chequeNumber": string|null (first cheque number, keep leading zeros), "chequeCount": int|null
  } ]
}

Rules:
- Numbers are plain numbers (no currency symbols or thousands separators). Use null when a value is not visible; never guess.
- Shift schedules: an end time earlier than the start time means the shift ends the next day (keep the start date).
  ${if (c.personName.isNotBlank()) "The schedule may list several people: return ONLY shifts for \"${c.personName}\" (match Hebrew/English spelling variants)." else "If the schedule lists several people and you cannot tell which is the user, return all shifts and say so in summary."}
  If the year is not shown, assume the nearest date to today.
- Bills/receipts/insurance: one entry per distinct charge. Monthly direct debits (הוראת קבע) are "monthly". Payment plans (תשלומים) are "installments" with the count.
- Insurance policies: category "insurance", fill provider, policyNumber, insuranceType, and renewalDate (end of the policy period) when shown.
- Tax advance payments (מקדמות מס הכנסה / ביטוח לאומי / מע"מ) use category "taxes".
- Cheques (צ'קים): if several cheques to the same payee with monthly dates are shown, return ONE payment: recurrence "monthly", method "cheque", dueDate = earliest cheque date, chequeNumber = lowest number, chequeCount = how many. Rent (שכר דירה) is category "housing".
- A rental contract: one monthly "housing" payment with the amount and start date; if it says paid by cheques, method "cheque".
- Payslip "net" is the final amount transferred (נטו לתשלום), after any advances. netSalary = שכר נטו.
- Israeli payslips have ניכויי חובה (mandatory) and ניכויי רשות (voluntary) boxes. Mandatory lines named after a fund company
  (כלל, הראל, מגדל, מנורה, הפניקס, אלטשולר שחם, מיטב, מור, אנליסט, ילין לפידות, הלמן אלדובי, מקפת, מבטחים…) are the employee
  pension: pensionEmployee = amount, pensionProvider = the name. A line with השתלמות is studyFundEmployee.
- In ניכויי רשות: מקדמה / מפרעה = advances; ארוחות / אוכל / כלכלה / מזון = meals; all the rest add up to otherDeductions.
- travel = amount of the נסיעות line. If its quantity is a number of days, travelPerDay = its rate; if the quantity is 1
  (a fixed monthly sum), travelIsMonthly = true and travelPerDay = null.
- hourlyRate = תעריף שעה; for שכר יסוד with an hourly rate, its quantity is hours at 100% (hours100) and hoursTotal =
  שעות עבודה. workDays = ימי עבודה (first number when written like 25/0).
- creditPoints = נ. זיכוי / נקודות זיכוי. startDate = תחילת עבודה (DD/MM/YY → 20YY).
${if (c.jobNames.isNotEmpty()) "- The user's jobs: ${c.jobNames.joinToString()}." else ""}
""".trimIndent()
}

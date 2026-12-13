package com.example.util

import androidx.appcompat.app.AppCompatDelegate
import com.example.data.local.Student
import com.example.data.local.StudentStatus
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

object FormatUtils {
    fun displayLocale(): Locale {
        val appLocale = try {
            AppCompatDelegate.getApplicationLocales().get(0)
        } catch (_: Throwable) {
            null
        }
        return appLocale ?: Locale.getDefault()
    }

    private val threadLocalNumberFormat = object : ThreadLocal<NumberFormat>() {
        override fun initialValue(): NumberFormat {
            return NumberFormat.getNumberInstance(Locale.US).apply {
                maximumFractionDigits = 0
                isGroupingUsed = true
            }
        }
    }

    private val threadLocalDateFormats = object : ThreadLocal<HashMap<String, SimpleDateFormat>>() {
        override fun initialValue(): HashMap<String, SimpleDateFormat> = HashMap(12)
    }

    private fun cachedDateFormat(pattern: String, locale: Locale): SimpleDateFormat {
        val map = threadLocalDateFormats.get()!!
        val key = "$pattern|${locale.toLanguageTag()}"
        return map.getOrPut(key) {
            if (map.size >= 24) map.clear()
            SimpleDateFormat(pattern, locale)
        }
    }

    fun formatCurrency(amount: Long): String {
        val formatter = threadLocalNumberFormat.get()!!
        return if (amount < 0) {
            "-Rs ${formatter.format(-amount)}"
        } else {
            "Rs ${formatter.format(amount)}"
        }
    }

    fun formatDate(epochMillis: Long): String {
        return cachedDateFormat("dd MMM yyyy", displayLocale()).format(Date(epochMillis))
    }

    fun formatDateTime(epochMillis: Long): String {
        return cachedDateFormat("dd MMM yyyy, hh:mm a", displayLocale()).format(Date(epochMillis))
    }

    fun toDateKey(epochMillis: Long): String {
        return cachedDateFormat("yyyy-MM-dd", Locale.US).format(Date(epochMillis))
    }

    fun fromDateKey(dateKey: String): Long {
        return try {
            cachedDateFormat("yyyy-MM-dd", Locale.US).parse(dateKey)?.time ?: System.currentTimeMillis()
        } catch (_: Exception) {
            System.currentTimeMillis()
        }
    }

    fun formatDateKey(dateKey: String): String {
        return formatDate(fromDateKey(dateKey))
    }

    fun toMonthKey(epochMillis: Long): String {
        return cachedDateFormat("yyyy-MM", Locale.US).format(Date(epochMillis))
    }

    fun currentMonthKey(): String = toMonthKey(System.currentTimeMillis())

    fun currentDateKey(): String = toDateKey(System.currentTimeMillis())

    fun formatMonthKey(monthKey: String): String {
        return try {
            val date = cachedDateFormat("yyyy-MM", Locale.US).parse(monthKey)
            if (date != null) cachedDateFormat("MMM yyyy", displayLocale()).format(date) else monthKey
        } catch (_: Exception) {
            monthKey
        }
    }

    fun shiftMonthKey(monthKey: String, deltaMonths: Int): String {
        val sdf = cachedDateFormat("yyyy-MM", Locale.US)
        val cal = Calendar.getInstance()
        cal.time = sdf.parse(monthKey) ?: Date()
        cal.add(Calendar.MONTH, deltaMonths)
        return sdf.format(cal.time)
    }

    fun monthRangeMillis(monthKey: String): Pair<Long, Long> {
        val sdf = cachedDateFormat("yyyy-MM", Locale.US)
        val cal = Calendar.getInstance()
        cal.time = sdf.parse(monthKey) ?: Date()
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val start = cal.timeInMillis
        cal.add(Calendar.MONTH, 1)
        val end = cal.timeInMillis - 1
        return start to end
    }

    fun normalizeDevicePrefix(raw: String): String {
        val cleaned = raw.uppercase(Locale.US).filter { it.isLetterOrDigit() }.take(4)
        return cleaned.ifBlank { "A" }
    }

    fun formatReceiptNumber(prefix: String, devicePrefix: String, sequence: Int): String {
        val dev = normalizeDevicePrefix(devicePrefix)
        return "$prefix-$dev-${sequence.toString().padStart(4, '0')}"
    }

    fun computeGrade(percentage: Double): String {
        return when {
            percentage >= 90.0 -> "A+"
            percentage >= 80.0 -> "A"
            percentage >= 70.0 -> "B"
            percentage >= 60.0 -> "C"
            percentage >= 50.0 -> "D"
            else -> "F"
        }
    }

    fun formatMarks(value: Double): String {
        return if (value % 1.0 == 0.0) {
            value.toInt().toString()
        } else {
            String.format(Locale.US, "%.1f", value)
        }
    }

    fun formatPercent(value: Double): String {
        return "${value.roundToInt()}%"
    }

    fun shiftDateKey(dateKey: String, deltaDays: Int): String {
        val sdf = cachedDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        cal.time = try {
            sdf.parse(dateKey) ?: Date()
        } catch (_: Exception) {
            Date()
        }
        cal.add(Calendar.DAY_OF_MONTH, deltaDays)
        return sdf.format(cal.time)
    }

    fun suggestNextRollNo(existingRollNos: List<String>): String {
        if (existingRollNos.isEmpty()) return "1"
        val regex = Regex("^(.*?)(\\d+)$")
        var bestNum = 0
        var bestPrefix = ""
        var bestPadWidth = 0
        var foundNumeric = false
        for (raw in existingRollNos) {
            val trimmed = raw.trim()
            val match = regex.find(trimmed) ?: continue
            val prefix = match.groupValues[1]
            val numStr = match.groupValues[2]
            val num = numStr.toIntOrNull() ?: continue
            if (!foundNumeric || num >= bestNum) {
                foundNumeric = true
                bestNum = num
                bestPrefix = prefix
                bestPadWidth = if (numStr.startsWith("0") && numStr.length > 1) numStr.length else 0
            }
        }
        if (!foundNumeric) return (existingRollNos.size + 1).toString()
        val nextNum = bestNum + 1
        val nextDigits = if (bestPadWidth > 0) {
            nextNum.toString().padStart(bestPadWidth, '0')
        } else {
            nextNum.toString()
        }
        return "$bestPrefix$nextDigits"
    }

    fun isDuplicateActiveRollNo(
        rollNo: String,
        classId: String,
        students: List<Student>,
        excludeStudentId: String? = null
    ): Boolean {
        val trimmed = rollNo.trim()
        if (trimmed.isEmpty() || classId.isBlank()) return false
        return students.any { st ->
            st.id != excludeStudentId &&
                st.classId == classId &&
                st.status == StudentStatus.ACTIVE &&
                st.rollNo.trim().equals(trimmed, ignoreCase = true)
        }
    }

    fun collectionPercentage(collected: Long, billed: Long): Int {
        if (billed <= 0L) return 0
        return ((collected.coerceAtLeast(0L).coerceAtMost(billed) * 100.0) / billed)
            .roundToInt()
            .coerceIn(0, 100)
    }

    fun initialsFor(name: String): String {
        var firstStart = -1
        var firstSecond = -1
        var lastStart = -1
        var wordCount = 0
        var inWord = false
        for (i in name.indices) {
            val ch = name[i]
            if (ch.isWhitespace()) {
                inWord = false
            } else if (!inWord) {
                inWord = true
                wordCount++
                if (firstStart == -1) {
                    firstStart = i
                } else {
                    lastStart = i
                }
            } else if (wordCount == 1 && firstSecond == -1) {
                firstSecond = i
            }
        }
        if (firstStart == -1) return "?"
        val c1 = name[firstStart].uppercaseChar()
        return when {
            wordCount == 1 && firstSecond != -1 -> "$c1${name[firstSecond].uppercaseChar()}"
            wordCount == 1 -> c1.toString()
            else -> "$c1${name[lastStart].uppercaseChar()}"
        }
    }
}

package com.example.data.local

import androidx.compose.runtime.Immutable

@Immutable
data class TeacherPermissions(
    val viewDashboardStats: Boolean = true,
    val viewDashboardFinance: Boolean = true,
    val viewStudents: Boolean = true,
    val viewClasses: Boolean = true,
    val viewAttendance: Boolean = true,
    val markAttendance: Boolean = true,
    val viewExams: Boolean = true,
    val editExamMarks: Boolean = true,
    val viewFees: Boolean = true,
    val viewTeachers: Boolean = true,
    val viewTeacherSalaries: Boolean = true,
    val viewLedger: Boolean = true,
    val viewReports: Boolean = true
) {
    fun normalized(): TeacherPermissions = copy(
        markAttendance = viewAttendance && markAttendance,
        editExamMarks = viewExams && editExamMarks,
        viewTeacherSalaries = viewTeachers && viewTeacherSalaries
    )

    fun allowedCount(): Int = listOf(
        viewDashboardStats,
        viewDashboardFinance,
        viewStudents,
        viewClasses,
        viewAttendance,
        markAttendance,
        viewExams,
        editExamMarks,
        viewFees,
        viewTeachers,
        viewTeacherSalaries,
        viewLedger,
        viewReports
    ).count { it }

    fun isAllEnabled(): Boolean = allowedCount() == TOTAL_COUNT

    fun toJson(): String {
        val n = normalized()
        return buildString(320) {
            append('{')
            append("\"viewDashboardStats\":").append(n.viewDashboardStats).append(',')
            append("\"viewDashboardFinance\":").append(n.viewDashboardFinance).append(',')
            append("\"viewStudents\":").append(n.viewStudents).append(',')
            append("\"viewClasses\":").append(n.viewClasses).append(',')
            append("\"viewAttendance\":").append(n.viewAttendance).append(',')
            append("\"markAttendance\":").append(n.markAttendance).append(',')
            append("\"viewExams\":").append(n.viewExams).append(',')
            append("\"editExamMarks\":").append(n.editExamMarks).append(',')
            append("\"viewFees\":").append(n.viewFees).append(',')
            append("\"viewTeachers\":").append(n.viewTeachers).append(',')
            append("\"viewTeacherSalaries\":").append(n.viewTeacherSalaries).append(',')
            append("\"viewLedger\":").append(n.viewLedger).append(',')
            append("\"viewReports\":").append(n.viewReports)
            append('}')
        }
    }

    companion object {
        const val TOTAL_COUNT = 13

        val ALL = TeacherPermissions()

        val NONE = TeacherPermissions(
            viewDashboardStats = false,
            viewDashboardFinance = false,
            viewStudents = false,
            viewClasses = false,
            viewAttendance = false,
            markAttendance = false,
            viewExams = false,
            editExamMarks = false,
            viewFees = false,
            viewTeachers = false,
            viewTeacherSalaries = false,
            viewLedger = false,
            viewReports = false
        )

        val PRESET_ATTENDANCE_EXAMS = TeacherPermissions(
            viewDashboardStats = true,
            viewDashboardFinance = false,
            viewStudents = true,
            viewClasses = true,
            viewAttendance = true,
            markAttendance = true,
            viewExams = true,
            editExamMarks = true,
            viewFees = false,
            viewTeachers = false,
            viewTeacherSalaries = false,
            viewLedger = false,
            viewReports = true
        )

        val PRESET_VIEW_ONLY = TeacherPermissions(
            viewDashboardStats = true,
            viewDashboardFinance = true,
            viewStudents = true,
            viewClasses = true,
            viewAttendance = true,
            markAttendance = false,
            viewExams = true,
            editExamMarks = false,
            viewFees = true,
            viewTeachers = true,
            viewTeacherSalaries = true,
            viewLedger = true,
            viewReports = true
        )

        val PRESET_MINIMAL = TeacherPermissions(
            viewDashboardStats = false,
            viewDashboardFinance = false,
            viewStudents = false,
            viewClasses = false,
            viewAttendance = true,
            markAttendance = true,
            viewExams = false,
            editExamMarks = false,
            viewFees = false,
            viewTeachers = false,
            viewTeacherSalaries = false,
            viewLedger = false,
            viewReports = false
        )

        private fun extractBoolean(json: String, key: String, defaultValue: Boolean): Boolean {
            val regex = Regex(""""${Regex.escape(key)}"\s*:\s*(true|false)""")
            return when (regex.find(json)?.groupValues?.get(1)) {
                "true" -> true
                "false" -> false
                else -> defaultValue
            }
        }

        fun fromJson(raw: String?): TeacherPermissions {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isBlank()) return ALL
            return TeacherPermissions(
                viewDashboardStats = extractBoolean(trimmed, "viewDashboardStats", true),
                viewDashboardFinance = extractBoolean(trimmed, "viewDashboardFinance", true),
                viewStudents = extractBoolean(trimmed, "viewStudents", true),
                viewClasses = extractBoolean(trimmed, "viewClasses", true),
                viewAttendance = extractBoolean(trimmed, "viewAttendance", true),
                markAttendance = extractBoolean(trimmed, "markAttendance", true),
                viewExams = extractBoolean(trimmed, "viewExams", true),
                editExamMarks = extractBoolean(trimmed, "editExamMarks", true),
                viewFees = extractBoolean(trimmed, "viewFees", true),
                viewTeachers = extractBoolean(trimmed, "viewTeachers", true),
                viewTeacherSalaries = extractBoolean(trimmed, "viewTeacherSalaries", true),
                viewLedger = extractBoolean(trimmed, "viewLedger", true),
                viewReports = extractBoolean(trimmed, "viewReports", true)
            ).normalized()
        }
    }
}

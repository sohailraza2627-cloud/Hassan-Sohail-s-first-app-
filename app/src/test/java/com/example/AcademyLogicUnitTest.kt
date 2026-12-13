package com.example

import com.example.data.local.AcademyClass
import com.example.data.local.AppPreferencesBackup
import com.example.data.local.AuthSession
import com.example.data.local.ExamMark
import com.example.data.local.PendingRemoteDelete
import com.example.data.local.Student
import com.example.data.local.StudentStatus
import com.example.data.local.Subject
import com.example.data.local.TeacherPermissions
import com.example.data.local.UserRole
import com.example.data.sync.CloudSyncManager
import com.example.ui.navigation.BottomTabSwipeLogic
import com.example.util.FormatUtils
import com.example.util.ParentMessageRequest
import com.example.util.SubjectCatalog
import com.example.util.WhatsAppHelper
import com.example.util.WhatsAppMessageType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AcademyLogicUnitTest {

    @Test
    fun `currency formats as Rs with comma grouping`() {
        assertEquals("Rs 12,500", FormatUtils.formatCurrency(12500L))
        assertEquals("Rs 0", FormatUtils.formatCurrency(0L))
        assertEquals("-Rs 500", FormatUtils.formatCurrency(-500L))
    }

    @Test
    fun `grade boundaries match specification`() {
        assertEquals("A+", FormatUtils.computeGrade(90.0))
        assertEquals("A", FormatUtils.computeGrade(80.0))
        assertEquals("B", FormatUtils.computeGrade(70.0))
        assertEquals("C", FormatUtils.computeGrade(60.0))
        assertEquals("D", FormatUtils.computeGrade(50.0))
        assertEquals("F", FormatUtils.computeGrade(49.9))
    }

    @Test
    fun `receipt numbers with device prefix and month keys format accurately`() {
        assertEquals("R-A-0001", FormatUtils.formatReceiptNumber("R", "A", 1))
        assertEquals("PF-B-0042", FormatUtils.formatReceiptNumber("PF", "B", 42))
        assertEquals("TAB1", FormatUtils.normalizeDevicePrefix("tab-1!"))
        assertEquals("A", FormatUtils.normalizeDevicePrefix("   "))
        assertEquals("2026-12", FormatUtils.shiftMonthKey("2026-11", 1))
        assertEquals("2026-10", FormatUtils.shiftMonthKey("2026-11", -1))
        assertEquals("2026-12-01", FormatUtils.shiftDateKey("2026-11-30", 1))
        assertEquals("2026-11-29", FormatUtils.shiftDateKey("2026-11-30", -1))
        assertEquals("1", FormatUtils.suggestNextRollNo(emptyList()))
        assertEquals("11", FormatUtils.suggestNextRollNo(listOf("1", "2", "10")))
        assertEquals("CS-06", FormatUtils.suggestNextRollNo(listOf("CS-01", "CS-05")))
        assertEquals(75, FormatUtils.collectionPercentage(7500L, 10000L))
        assertEquals(0, FormatUtils.collectionPercentage(0L, 0L))
        assertEquals("AR", FormatUtils.initialsFor("Ali Raza"))
    }

    @Test
    fun `last write wins applies remote only when newer`() {
        assertTrue(CloudSyncManager.shouldApplyRemote(null, 1000L))
        assertTrue(CloudSyncManager.shouldApplyRemote(1000L, 1001L))
        assertFalse(CloudSyncManager.shouldApplyRemote(1000L, 1000L))
        assertFalse(CloudSyncManager.shouldApplyRemote(1500L, 1000L))
    }

    @Test
    fun `whatsapp normalization handles Pakistan 03xx, +92, 0092 and rejects invalid inputs`() {
        assertEquals("+923001234567", WhatsAppHelper.normalizeWhatsAppNumber("0300-1234567"))
        assertEquals("+923001234567", WhatsAppHelper.normalizeWhatsAppNumber("0300 123 4567"))
        assertEquals("+923219876543", WhatsAppHelper.normalizeWhatsAppNumber("+92 321 9876543"))
        assertEquals("+923331112233", WhatsAppHelper.normalizeWhatsAppNumber("00923331112233"))
        assertEquals("+923451234567", WhatsAppHelper.normalizeWhatsAppNumber("3451234567"))
        assertEquals("923001234567", WhatsAppHelper.toWaMeDigits("03001234567"))
        assertNull(WhatsAppHelper.normalizeWhatsAppNumber("0300123"))
        assertNull(WhatsAppHelper.normalizeWhatsAppNumber("   "))
        assertNull(WhatsAppHelper.normalizeWhatsAppNumber("abc1234567"))
    }

    @Test
    fun `whatsapp history appends previous number without duplicating latest entry`() {
        val fixedMillis = 1764240000000L
        val first = WhatsAppHelper.appendHistory("", "+923001111111", fixedMillis)
        assertTrue(first.startsWith("+923001111111"))
        val dedup = WhatsAppHelper.appendHistory(first, "+923001111111", fixedMillis)
        assertEquals(first, dedup)
        val second = WhatsAppHelper.appendHistory(first, "+923002222222", fixedMillis)
        val entries = WhatsAppHelper.parseHistoryEntries(second)
        assertEquals(2, entries.size)
        assertTrue(entries[0].startsWith("+923002222222"))
        assertTrue(entries[1].startsWith("+923001111111"))
    }

    @Test
    fun `individual whatsapp builders format single-student messages cleanly`() {
        val att = WhatsAppHelper.buildAttendanceMessage(
            academyName = "Alhamd Science Evening Academy",
            studentName = "Ayesha Khan",
            className = "Class 10",
            dateLabel = "27 Nov 2026",
            status = "ABSENT"
        )
        assertTrue(att.contains("Ayesha Khan"))
        assertTrue(att.contains("Absent"))

        val fee = WhatsAppHelper.buildFeeReminderMessage(
            academyName = "Alhamd Science Evening Academy",
            studentName = "Bilal Ahmed",
            className = "Class 9",
            tuitionPending = 3000L,
            paperFeePending = 500L
        )
        assertTrue(fee.contains("Rs 3,000"))
        assertTrue(fee.contains("Rs 500"))
        assertTrue(fee.contains("Rs 3,500"))
        val examMsg = WhatsAppHelper.buildParentMessage(
            ParentMessageRequest(
                type = WhatsAppMessageType.EXAM_RESULT,
                academyName = "Alhamd Science Evening Academy",
                studentName = "Hamza Ali",
                className = "Class 10",
                dateLabel = "27 Nov 2026",
                subjectOrExamTitle = "Physics Monthly Test",
                obtainedMarks = "46",
                totalMarks = "50",
                percentageLabel = "92.0%",
                grade = "A+"
            )
        )
        assertTrue(examMsg.contains("Hamza Ali"))
        assertTrue(examMsg.contains("46 / 50"))
    }

    @Test
    fun `class subject setup never guesses from class name and uses explicit selection`() {
        val generic12 = AcademyClass(
            id = "c12",
            name = "12",
            monthlyFee = 4000L,
            additionalCompulsorySubject = SubjectCatalog.PAK_STUDIES,
            customSubjects = "Statistics, Civics"
        )
        assertEquals(
            listOf("English", "Urdu", "Tarjama-tul-Quran", "Pak Studies", "Statistics", "Civics"),
            SubjectCatalog.classConfiguredSubjects(generic12)
        )

        val firstYear = AcademyClass(
            id = "c11",
            name = "1st Year",
            monthlyFee = 3500L,
            additionalCompulsorySubject = SubjectCatalog.ISLAMIYAT,
            customSubjects = "Physics, Chemistry, Biology, Mathematics, Computer Science, Economics, Statistics"
        )
        assertEquals(
            listOf(
                "English",
                "Urdu",
                "Tarjama-tul-Quran",
                "Islamiyat",
                "Physics",
                "Chemistry",
                "Biology",
                "Mathematics",
                "Computer Science",
                "Economics",
                "Statistics"
            ),
            SubjectCatalog.classConfiguredSubjects(firstYear)
        )
    }

    @Test
    fun `student subject selection filters exam students strictly by enrolled subjects`() {
        val bioStudent = Student(
            id = "s_bio",
            name = "Zainab",
            fatherName = "Tariq",
            phone = "03001112222",
            address = "Lahore",
            classId = "c12",
            rollNo = "1",
            admissionDate = 1764240000000L,
            assignedSubjects = "English, Urdu, Tarjama-tul-Quran, Pak Studies, Biology, Chemistry, Physics"
        )
        val icsStudent = Student(
            id = "s_ics",
            name = "Usman",
            fatherName = "Nadeem",
            phone = "03003334444",
            address = "Lahore",
            classId = "c12",
            rollNo = "2",
            admissionDate = 1764240000000L,
            assignedSubjects = "English, Urdu, Tarjama-tul-Quran, Islamiyat, Mathematics, Computer Science, Economics"
        )
        val legacyStudent = Student(
            id = "s_legacy",
            name = "Bilal",
            fatherName = "Akram",
            phone = "03005556666",
            address = "Lahore",
            classId = "c12",
            rollNo = "3",
            admissionDate = 1764240000000L,
            assignedSubjects = ""
        )

        val allStudents = listOf(bioStudent, icsStudent, legacyStudent)

        val mathStudents = SubjectCatalog.filterStudentsForSubject(allStudents, "Mathematics")
        assertTrue(mathStudents.any { it.id == "s_ics" })
        assertFalse(mathStudents.any { it.id == "s_bio" })
        assertTrue(mathStudents.any { it.id == "s_legacy" })

        val bioStudents = SubjectCatalog.filterStudentsForSubject(allStudents, "Biology")
        assertTrue(bioStudents.any { it.id == "s_bio" })
        assertFalse(bioStudents.any { it.id == "s_ics" })

        val pakStudents = SubjectCatalog.filterStudentsForSubject(allStudents, "Pak Studies")
        assertTrue(pakStudents.any { it.id == "s_bio" })
        assertFalse(pakStudents.any { it.id == "s_ics" })

        val classSubjects = listOf(
            Subject(id = "sub_eng", classId = "c12", name = "English", totalMarks = 100),
            Subject(id = "sub_math", classId = "c12", name = "Mathematics", totalMarks = 100),
            Subject(id = "sub_bio", classId = "c12", name = "Biology", totalMarks = 85),
            Subject(id = "sub_pak", classId = "c12", name = "Pak Studies", totalMarks = 50)
        )
        val bioSubjects = SubjectCatalog.filterSubjectsForStudent(bioStudent, classSubjects)
        assertEquals(listOf("English", "Biology", "Pak Studies"), bioSubjects.map { it.name })
        assertEquals(235, bioSubjects.sumOf { it.totalMarks })

        val icsSubjects = SubjectCatalog.filterSubjectsForStudent(icsStudent, classSubjects)
        assertEquals(listOf("English", "Mathematics"), icsSubjects.map { it.name })
        assertEquals(200, icsSubjects.sumOf { it.totalMarks })
    }

    @Test
    fun `passed out students preserve data while active roll numbers restart cleanly for new batch`() {
        val oldBatch12 = listOf(
            Student(
                id = "old_1",
                name = "Ali",
                fatherName = "Tariq",
                phone = "03001111111",
                address = "Lahore",
                classId = "c12",
                rollNo = "1",
                status = StudentStatus.PASSED_OUT,
                admissionDate = 1730000000000L,
                leftDate = 1764240000000L
            ),
            Student(
                id = "old_2",
                name = "Sara",
                fatherName = "Nadeem",
                phone = "03002222222",
                address = "Lahore",
                classId = "c12",
                rollNo = "2",
                status = StudentStatus.PASSED_OUT,
                admissionDate = 1730000000000L,
                leftDate = 1764240000000L
            )
        )
        val activeRollsOnly = oldBatch12
            .filter { it.status == StudentStatus.ACTIVE }
            .map { it.rollNo }

        assertEquals("1", FormatUtils.suggestNextRollNo(activeRollsOnly))

        val newBatchStudent = Student(
            id = "new_1",
            name = "Hamza",
            fatherName = "Imran",
            phone = "03003333333",
            address = "Lahore",
            classId = "c12",
            rollNo = FormatUtils.suggestNextRollNo(activeRollsOnly),
            status = StudentStatus.ACTIVE,
            admissionDate = 1765000000000L
        )
        val combined = oldBatch12 + newBatchStudent
        val activeBatch = combined.filter { it.status == StudentStatus.ACTIVE }
        val alumniBatch = combined.filter { it.status == StudentStatus.PASSED_OUT }

        assertEquals(1, activeBatch.size)
        assertEquals("new_1", activeBatch.single().id)
        assertEquals(2, alumniBatch.size)
        assertEquals("PASSED_OUT", StudentStatus.PASSED_OUT)
    }

    @Test
    fun `duplicate active roll validation isolates active students in same class and allows alumni reuse`() {
        val students = listOf(
            Student(
                id = "s1",
                name = "Ali",
                fatherName = "Tariq",
                phone = "03001111111",
                address = "Lahore",
                classId = "c10",
                rollNo = "10A",
                status = StudentStatus.ACTIVE,
                admissionDate = 1764240000000L
            ),
            Student(
                id = "s2",
                name = "Zara",
                fatherName = "Nadeem",
                phone = "03002222222",
                address = "Lahore",
                classId = "c10",
                rollNo = "01",
                status = StudentStatus.PASSED_OUT,
                admissionDate = 1730000000000L,
                leftDate = 1764240000000L
            ),
            Student(
                id = "s3",
                name = "Bilal",
                fatherName = "Akram",
                phone = "03003333333",
                address = "Lahore",
                classId = "c9",
                rollNo = "10A",
                status = StudentStatus.ACTIVE,
                admissionDate = 1764240000000L
            )
        )

        // Case-insensitive and whitespace-trimmed match in same active class
        assertTrue(FormatUtils.isDuplicateActiveRollNo(" 10a ", "c10", students))
        // Editing the same student should not trigger duplicate error
        assertFalse(FormatUtils.isDuplicateActiveRollNo("10A", "c10", students, excludeStudentId = "s1"))
        // Roll numbers of passed-out or left alumni can be reused in new batches
        assertFalse(FormatUtils.isDuplicateActiveRollNo("01", "c10", students))
        // Different class can reuse same roll number
        assertFalse(FormatUtils.isDuplicateActiveRollNo("02", "c9", students))
        assertTrue(FormatUtils.isDuplicateActiveRollNo("10A", "c9", students))
    }

    @Test
    fun `restore cutoff blocks older pre-restore cloud docs when local row is missing`() {
        val cutoff = 2_000_000L
        assertFalse(CloudSyncManager.shouldApplyRemote(null, 1_500_000L, cutoff))
        assertFalse(CloudSyncManager.shouldApplyRemote(null, 2_000_000L, cutoff))
        assertTrue(CloudSyncManager.shouldApplyRemote(null, 2_000_001L, cutoff))
        assertFalse(CloudSyncManager.shouldApplyRemote(2_000_000L, 1_900_000L, cutoff))
        assertTrue(CloudSyncManager.shouldApplyRemote(2_000_000L, 2_500_000L, cutoff))
    }

    @Test
    fun `preferences backup json serializes and parses cleanly including nullable pin hash`() {
        val original = AppPreferencesBackup(
            devicePrefix = "B2",
            nextTuitionSeq = 47,
            nextPaperSeq = 12,
            darkMode = true,
            remindersEnabled = true,
            reminderHour = 18,
            pinHash = "abc123:def456==",
            autoLockEnabled = false
        )
        val encoded = original.toJson()
        val decoded = AppPreferencesBackup.fromJson(encoded)
        assertEquals(original, decoded)

        val withoutPin = AppPreferencesBackup(
            devicePrefix = "a",
            nextTuitionSeq = 1,
            nextPaperSeq = 1,
            darkMode = false,
            remindersEnabled = false,
            reminderHour = 17,
            pinHash = null,
            autoLockEnabled = true
        )
        val decodedNoPin = AppPreferencesBackup.fromJson(withoutPin.toJson())
        assertEquals(withoutPin.copy(devicePrefix = "A"), decodedNoPin)
        assertNull(decodedNoPin?.pinHash)
        assertNull(AppPreferencesBackup.fromJson("not valid json"))
    }

    @Test
    fun `pending remote delete builds deterministic composite key`() {
        assertEquals(
            "students/stu-123",
            PendingRemoteDelete.keyOf("students", "stu-123")
        )
        assertEquals(
            "fee_charges/fc-456",
            PendingRemoteDelete.keyOf("fee_charges", "fc-456")
        )
    }

    @Test
    fun `live teacher revocation triggers only for active cloud teacher removed or denied`() {
        val cloudTeacher = AuthSession(
            uid = "t_uid_1",
            email = "teacher@example.com",
            name = "Teacher",
            academyId = "acad_1",
            role = UserRole.TEACHER,
            isOfflineLocalMode = false
        )
        val cloudAdmin = cloudTeacher.copy(uid = "admin_1", role = UserRole.ADMIN)
        val offlineAdmin = AuthSession(
            uid = "local_admin",
            email = "",
            name = "Admin",
            academyId = "local_academy",
            role = UserRole.ADMIN,
            isOfflineLocalMode = true
        )

        // Admin and offline sessions are never revoked by teacher listener rules
        assertFalse(CloudSyncManager.shouldRevokeTeacherSession(cloudAdmin, isPermissionDenied = true))
        assertFalse(CloudSyncManager.shouldRevokeTeacherSession(offlineAdmin, isPermissionDenied = true))

        // Active teacher present in member list stays active
        assertFalse(
            CloudSyncManager.shouldRevokeTeacherSession(
                cloudTeacher,
                activeMemberUids = setOf("admin_1", "t_uid_1")
            )
        )
        // Empty snapshot alone without removedIds or permission denied does not prematurely revoke
        assertFalse(CloudSyncManager.shouldRevokeTeacherSession(cloudTeacher))

        // Revoked when removed, missing from non-empty active list, or PERMISSION_DENIED
        assertTrue(
            CloudSyncManager.shouldRevokeTeacherSession(
                cloudTeacher,
                removedMemberIds = listOf("t_uid_1")
            )
        )
        assertTrue(
            CloudSyncManager.shouldRevokeTeacherSession(
                cloudTeacher,
                activeMemberUids = setOf("admin_1")
            )
        )
        assertTrue(
            CloudSyncManager.shouldRevokeTeacherSession(
                cloudTeacher,
                isPermissionDenied = true
            )
        )
    }

    @Test
    fun `bottom tab swipe boundaries prevent wrap-around at first and last tab`() {
        // First tab (Home): right swipe (previous) stays on 0; left swipe (next) goes to 1
        assertFalse(BottomTabSwipeLogic.canMovePrevious(BottomTabSwipeLogic.TAB_HOME))
        assertTrue(BottomTabSwipeLogic.canMoveNext(BottomTabSwipeLogic.TAB_HOME))
        assertEquals(0, BottomTabSwipeLogic.resolveAdjacentIndex(BottomTabSwipeLogic.TAB_HOME, -1))
        assertEquals(1, BottomTabSwipeLogic.resolveAdjacentIndex(BottomTabSwipeLogic.TAB_HOME, +1))

        // Middle tab (Attendance): both previous and next are available
        assertTrue(BottomTabSwipeLogic.canMovePrevious(BottomTabSwipeLogic.TAB_ATTENDANCE))
        assertTrue(BottomTabSwipeLogic.canMoveNext(BottomTabSwipeLogic.TAB_ATTENDANCE))
        assertEquals(1, BottomTabSwipeLogic.resolveAdjacentIndex(BottomTabSwipeLogic.TAB_ATTENDANCE, -1))
        assertEquals(3, BottomTabSwipeLogic.resolveAdjacentIndex(BottomTabSwipeLogic.TAB_ATTENDANCE, +1))

        // Last tab (More): left swipe (next) stays on 4; right swipe (previous) goes to 3
        assertTrue(BottomTabSwipeLogic.canMovePrevious(BottomTabSwipeLogic.TAB_MORE))
        assertFalse(BottomTabSwipeLogic.canMoveNext(BottomTabSwipeLogic.TAB_MORE))
        assertEquals(3, BottomTabSwipeLogic.resolveAdjacentIndex(BottomTabSwipeLogic.TAB_MORE, -1))
        assertEquals(4, BottomTabSwipeLogic.resolveAdjacentIndex(BottomTabSwipeLogic.TAB_MORE, +1))
    }

    @Test
    fun `teacher permissions blank or invalid json defaults safely to all`() {
        assertEquals(TeacherPermissions.ALL, TeacherPermissions.fromJson(null))
        assertEquals(TeacherPermissions.ALL, TeacherPermissions.fromJson(""))
        assertEquals(TeacherPermissions.ALL, TeacherPermissions.fromJson("   "))
        assertEquals(TeacherPermissions.ALL, TeacherPermissions.fromJson("not valid json"))
    }

    @Test
    fun `teacher permissions serialize and deserialize cleanly across presets and custom flags`() {
        val cases = listOf(
            TeacherPermissions.ALL,
            TeacherPermissions.NONE,
            TeacherPermissions.PRESET_ATTENDANCE_EXAMS,
            TeacherPermissions.PRESET_VIEW_ONLY,
            TeacherPermissions.PRESET_MINIMAL,
            TeacherPermissions(
                viewDashboardStats = true,
                viewDashboardFinance = false,
                viewStudents = true,
                viewClasses = false,
                viewAttendance = true,
                markAttendance = false,
                viewExams = true,
                editExamMarks = true,
                viewFees = false,
                viewTeachers = true,
                viewTeacherSalaries = false,
                viewLedger = false,
                viewReports = true
            )
        )

        cases.forEach { expected ->
            val encoded = expected.toJson()
            val decoded = TeacherPermissions.fromJson(encoded)
            assertEquals(expected.normalized(), decoded)
        }
    }

    @Test
    fun `teacher permissions normalized enforces parent-child rules and counts accurately`() {
        val raw = TeacherPermissions(
            viewDashboardStats = true,
            viewDashboardFinance = true,
            viewStudents = true,
            viewClasses = true,
            viewAttendance = false,
            markAttendance = true,
            viewExams = false,
            editExamMarks = true,
            viewFees = false,
            viewTeachers = false,
            viewTeacherSalaries = true,
            viewLedger = false,
            viewReports = true
        )
        val normalized = raw.normalized()

        assertFalse(normalized.markAttendance)
        assertFalse(normalized.editExamMarks)
        assertFalse(normalized.viewTeacherSalaries)
        assertEquals(5, normalized.allowedCount())
        assertFalse(normalized.isAllEnabled())

        assertEquals(13, TeacherPermissions.ALL.allowedCount())
        assertTrue(TeacherPermissions.ALL.isAllEnabled())
        assertEquals(0, TeacherPermissions.NONE.allowedCount())
        assertFalse(TeacherPermissions.NONE.isAllEnabled())
        assertEquals(8, TeacherPermissions.PRESET_ATTENDANCE_EXAMS.allowedCount())
        assertEquals(11, TeacherPermissions.PRESET_VIEW_ONLY.allowedCount())
        assertEquals(2, TeacherPermissions.PRESET_MINIMAL.allowedCount())
    }
}

package com.example.util

import com.example.data.local.AcademyClass
import com.example.data.local.Student
import com.example.data.local.Subject

data class ElectivePair(
    val title: String,
    val first: String,
    val second: String
)

object SubjectCatalog {
    const val ENGLISH = "English"
    const val URDU = "Urdu"
    const val TARJAMA = "Tarjama-tul-Quran"

    const val ISLAMIYAT = "Islamiyat"
    const val PAK_STUDIES = "Pak Studies"

    const val MATHEMATICS = "Mathematics"
    const val BIOLOGY = "Biology"
    const val CHEMISTRY = "Chemistry"
    const val COMPUTER_SCIENCE = "Computer Science"
    const val PHYSICS = "Physics"
    const val ECONOMICS = "Economics"

    val COMPULSORY_BASE: List<String> = listOf(ENGLISH, URDU, TARJAMA)
    val ADDITIONAL_COMPULSORY_OPTIONS: List<String> = listOf(ISLAMIYAT, PAK_STUDIES)

    val ELECTIVE_PAIRS: List<ElectivePair> = listOf(
        ElectivePair("Math / Biology", MATHEMATICS, BIOLOGY),
        ElectivePair("Chemistry / Computer", CHEMISTRY, COMPUTER_SCIENCE),
        ElectivePair("Physics / Economics", PHYSICS, ECONOMICS)
    )

    val ALL_ELECTIVES: List<String> = ELECTIVE_PAIRS.flatMap { listOf(it.first, it.second) }

    fun normalizeAdditionalCompulsory(raw: String?): String {
        val cleaned = raw?.trim().orEmpty()
        return when {
            cleaned.equals(PAK_STUDIES, ignoreCase = true) ||
                cleaned.equals("Pakistan Studies", ignoreCase = true) -> PAK_STUDIES
            else -> ISLAMIYAT
        }
    }

    fun parseSubjects(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val seen = linkedSetOf<String>()
        val result = mutableListOf<String>()
        raw.split(',', '|', ';').forEach { token ->
            val trimmed = token.trim()
            if (trimmed.isNotEmpty()) {
                val canonical = canonicalName(trimmed)
                val key = canonical.lowercase()
                if (seen.add(key)) {
                    result.add(canonical)
                }
            }
        }
        return result
    }

    fun serializeSubjects(subjects: Collection<String>): String {
        val seen = linkedSetOf<String>()
        val ordered = mutableListOf<String>()
        for (item in subjects) {
            val trimmed = item.trim()
            if (trimmed.isEmpty()) continue
            val canonical = canonicalName(trimmed)
            if (seen.add(canonical.lowercase())) {
                ordered.add(canonical)
            }
        }
        return ordered.joinToString(", ")
    }

    fun canonicalName(name: String): String {
        val trimmed = name.trim()
        val allStandard = COMPULSORY_BASE + ADDITIONAL_COMPULSORY_OPTIONS + ALL_ELECTIVES
        return allStandard.find { it.equals(trimmed, ignoreCase = true) } ?: trimmed
    }

    fun isCompulsorySubject(name: String): Boolean {
        val t = name.trim()
        return (COMPULSORY_BASE + ADDITIONAL_COMPULSORY_OPTIONS)
            .any { it.equals(t, ignoreCase = true) }
    }

    fun isStandardSubject(name: String): Boolean {
        val t = name.trim()
        return (COMPULSORY_BASE + ADDITIONAL_COMPULSORY_OPTIONS + ALL_ELECTIVES)
            .any { it.equals(t, ignoreCase = true) }
    }

    fun compulsorySubjectsForClass(academyClass: AcademyClass?): List<String> {
        return COMPULSORY_BASE + normalizeAdditionalCompulsory(academyClass?.additionalCompulsorySubject)
    }

    fun customSubjectsForClass(academyClass: AcademyClass?): List<String> {
        val compulsory = compulsorySubjectsForClass(academyClass)
        return parseSubjects(academyClass?.customSubjects)
            .filterNot { custom -> compulsory.any { it.equals(custom, ignoreCase = true) } }
    }

    fun classConfiguredSubjects(academyClass: AcademyClass?): List<String> {
        val combined = compulsorySubjectsForClass(academyClass) + customSubjectsForClass(academyClass)
        return parseSubjects(combined.joinToString(", "))
    }

    fun allSubjectsNeededForClassAndStudents(
        academyClass: AcademyClass?,
        classStudents: List<Student>,
        existingSubjects: List<Subject>
    ): List<String> {
        val ordered = mutableListOf<String>()
        ordered.addAll(classConfiguredSubjects(academyClass))
        existingSubjects.forEach { ordered.add(it.name) }
        classStudents.forEach { st ->
            ordered.addAll(parseSubjects(st.assignedSubjects))
        }
        return parseSubjects(ordered.joinToString(", "))
    }

    fun hasExplicitSubjects(student: Student): Boolean {
        return parseSubjects(student.assignedSubjects).isNotEmpty()
    }

    fun effectiveSubjectsForStudent(
        student: Student,
        academyClass: AcademyClass?
    ): List<String> {
        val explicit = parseSubjects(student.assignedSubjects)
        return if (explicit.isNotEmpty()) explicit else classConfiguredSubjects(academyClass)
    }

    fun isStudentEnrolledInSubject(
        student: Student,
        subjectName: String
    ): Boolean {
        val explicit = parseSubjects(student.assignedSubjects)
        // Legacy students (created before subject assignment) remain compatible across class subjects
        if (explicit.isEmpty()) return true
        val target = canonicalName(subjectName)
        return explicit.any { it.equals(target, ignoreCase = true) }
    }

    fun filterStudentsForSubject(
        students: List<Student>,
        subjectName: String
    ): List<Student> {
        return students.filter { isStudentEnrolledInSubject(it, subjectName) }
    }

    fun filterSubjectsForStudent(
        student: Student,
        classSubjects: List<Subject>
    ): List<Subject> {
        val explicit = parseSubjects(student.assignedSubjects)
        if (explicit.isEmpty()) return classSubjects
        return classSubjects.filter { sub ->
            val target = canonicalName(sub.name)
            explicit.any { it.equals(target, ignoreCase = true) }
        }
    }

    fun buildStudentSubjectList(
        selectedBaseCompulsory: Collection<String>,
        selectedAdditionalCompulsory: String?,
        pairChoices: List<String?>,
        selectedCustomSubjects: Collection<String>
    ): List<String> {
        val combined = mutableListOf<String>()
        COMPULSORY_BASE.forEach { base ->
            if (selectedBaseCompulsory.any { it.equals(base, ignoreCase = true) }) {
                combined.add(base)
            }
        }
        if (!selectedAdditionalCompulsory.isNullOrBlank()) {
            combined.add(normalizeAdditionalCompulsory(selectedAdditionalCompulsory))
        }
        pairChoices.forEach { choice ->
            if (!choice.isNullOrBlank()) {
                combined.add(canonicalName(choice))
            }
        }
        selectedCustomSubjects.forEach { custom ->
            if (custom.isNotBlank()) {
                combined.add(custom.trim())
            }
        }
        return parseSubjects(combined.joinToString(", "))
    }
}

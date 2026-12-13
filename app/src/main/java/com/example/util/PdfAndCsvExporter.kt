package com.example.util

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.view.View
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.local.AcademyProfile
import com.example.data.local.FeeLedgerType
import com.example.data.repository.ReceiptResult
import com.example.data.repository.StudentExamResult
import java.io.File
import java.io.FileOutputStream

object PdfAndCsvExporter {

    private fun isRtlContext(context: Context): Boolean {
        return context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL ||
            FormatUtils.displayLocale().language == "ur"
    }

    private fun sanitizeFileComponent(raw: String, fallback: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[^\\p{L}\\p{N}_-]+"), "_")
            .trim('_')
        return cleaned.ifBlank { fallback }
    }

    private fun exportsDir(context: Context): File {
        val dir = File(context.cacheDir, "exports")
        if (!dir.exists()) dir.mkdirs()
        // Prune stale temporary export files older than 24 hours so app cache never grows unbounded
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        runCatching {
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.lastModified() in 1 until cutoff) {
                    f.delete()
                }
            }
        }
        return dir
    }

    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String): Boolean {
        return try {
            val authority = "${context.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(context, authority, file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, chooserTitle).apply {
                if (context !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            AppLockSuppressor.suppressNextLock()
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            AppLockSuppressor.clear()
            false
        }
    }

    fun generateReceiptPdf(
        context: Context,
        profile: AcademyProfile,
        receipt: ReceiptResult
    ): File {
        val isRtl = isRtlContext(context)
        val doc = PdfDocument()
        val pageWidth = 595 // A4 width in pt
        val pageHeight = 460
        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas = page.canvas

        val bluePaint = Paint().apply {
            color = Color.parseColor("#1A73E8")
            isAntiAlias = true
        }
        val titlePaint = Paint().apply {
            color = Color.parseColor("#202124")
            textSize = 20f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = if (isRtl) Paint.Align.RIGHT else Paint.Align.LEFT
            isAntiAlias = true
        }
        val subtitlePaint = Paint().apply {
            color = Color.parseColor("#5F6368")
            textSize = 11f
            textAlign = if (isRtl) Paint.Align.RIGHT else Paint.Align.LEFT
            isAntiAlias = true
        }
        val labelPaint = Paint().apply {
            color = Color.parseColor("#5F6368")
            textSize = 12f
            textAlign = if (isRtl) Paint.Align.RIGHT else Paint.Align.LEFT
            isAntiAlias = true
        }
        val valuePaint = Paint().apply {
            color = Color.parseColor("#202124")
            textSize = 13f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = if (isRtl) Paint.Align.LEFT else Paint.Align.RIGHT
            isAntiAlias = true
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#DADCE0")
            strokeWidth = 1f
        }

        // Top accent bar
        canvas.drawRect(0f, 0f, pageWidth.toFloat(), 8f, bluePaint)

        var y = 42f
        val left = 40f
        val right = pageWidth - 40f
        val headerAnchorX = if (isRtl) right else left
        val badgeAnchorX = if (isRtl) left else right

        val logoBmp = ImageStorage.loadBitmap(profile.logoPath)?.takeIf {
            !it.isRecycled && it.width > 0 && it.height > 0
        }
        if (logoBmp != null) {
            val scaled = runCatching {
                android.graphics.Bitmap.createScaledBitmap(logoBmp, 44, 44, true)
            }.getOrNull()
            if (scaled != null) {
                val logoX = if (isRtl) right - 44f else left
                val textX = if (isRtl) right - 56f else left + 56f
                canvas.drawBitmap(scaled, logoX, 24f, null)
                if (scaled !== logoBmp && !scaled.isRecycled) {
                    scaled.recycle()
                }
                canvas.drawText(fitTextToWidth(profile.academyName, titlePaint, 290f), textX, y, titlePaint)
                if (profile.phone.isNotBlank() || profile.address.isNotBlank()) {
                    val info = listOf(profile.phone, profile.address).filter { it.isNotBlank() }.joinToString(" · ")
                    canvas.drawText(fitTextToWidth(info, subtitlePaint, 290f), textX, y + 16f, subtitlePaint)
                }
            } else {
                canvas.drawText(fitTextToWidth(profile.academyName, titlePaint, 340f), headerAnchorX, y, titlePaint)
                if (profile.phone.isNotBlank() || profile.address.isNotBlank()) {
                    val info = listOf(profile.phone, profile.address).filter { it.isNotBlank() }.joinToString(" · ")
                    canvas.drawText(fitTextToWidth(info, subtitlePaint, 340f), headerAnchorX, y + 16f, subtitlePaint)
                }
            }
        } else {
            canvas.drawText(fitTextToWidth(profile.academyName, titlePaint, 340f), headerAnchorX, y, titlePaint)
            if (profile.phone.isNotBlank() || profile.address.isNotBlank()) {
                val info = listOf(profile.phone, profile.address).filter { it.isNotBlank() }.joinToString(" · ")
                canvas.drawText(fitTextToWidth(info, subtitlePaint, 340f), headerAnchorX, y + 16f, subtitlePaint)
            }
        }

        val ledgerBadge = when (receipt.ledgerType) {
            FeeLedgerType.PAPER_FEE -> context.getString(R.string.pdf_receipt_paper)
            FeeLedgerType.TUITION -> context.getString(R.string.pdf_receipt_tuition)
            else -> context.getString(R.string.pdf_receipt_generic)
        }
        val badgePaint = Paint(valuePaint).apply {
            color = Color.parseColor("#1A73E8")
            textAlign = if (isRtl) Paint.Align.LEFT else Paint.Align.RIGHT
        }
        canvas.drawText(ledgerBadge, badgeAnchorX, 38f, badgePaint)
        val recNoPaint = Paint(subtitlePaint).apply {
            textAlign = if (isRtl) Paint.Align.LEFT else Paint.Align.RIGHT
        }
        canvas.drawText(context.getString(R.string.pdf_receipt_no_prefix, receipt.receiptNumber), badgeAnchorX, 54f, recNoPaint)

        y = 84f
        canvas.drawLine(left, y, right, y, linePaint)
        y += 28f

        val labelX = if (isRtl) right else left
        val valueX = if (isRtl) left else right

        fun drawRow(label: String, value: String) {
            canvas.drawText(label, labelX, y, labelPaint)
            canvas.drawText(fitTextToWidth(value, valuePaint, 310f), valueX, y, valuePaint)
            y += 26f
        }

        drawRow(context.getString(R.string.pdf_date), FormatUtils.formatDate(receipt.paidDate))
        drawRow(context.getString(R.string.pdf_student_name), receipt.studentName)
        drawRow(context.getString(R.string.pdf_father_name), receipt.fatherName)
        drawRow(
            context.getString(R.string.pdf_class_roll),
            "${receipt.className} · ${context.getString(R.string.roll_prefix, receipt.rollNo)}"
        )
        drawRow(context.getString(R.string.pdf_fee_desc), receipt.title)

        y += 6f
        canvas.drawLine(left, y, right, y, linePaint)
        y += 26f

        if (receipt.discountApplied > 0L) {
            drawRow(context.getString(R.string.pdf_discount_applied), FormatUtils.formatCurrency(receipt.discountApplied))
        }

        val paidHighlight = Paint(valuePaint).apply {
            color = Color.parseColor("#137333")
            textSize = 15f
        }
        canvas.drawText(context.getString(R.string.pdf_amount_paid), labelX, y, labelPaint)
        canvas.drawText(FormatUtils.formatCurrency(receipt.amountPaid), valueX, y, paidHighlight)
        y += 28f

        val remHighlight = Paint(valuePaint).apply {
            color = if (receipt.remainingBalance > 0L) Color.parseColor("#C5221F") else Color.parseColor("#137333")
        }
        canvas.drawText(context.getString(R.string.pdf_remaining_balance), labelX, y, labelPaint)
        canvas.drawText(FormatUtils.formatCurrency(receipt.remainingBalance), valueX, y, remHighlight)

        y = pageHeight - 48f
        canvas.drawLine(left, y, right, y, linePaint)
        y += 20f
        canvas.drawText(context.getString(R.string.pdf_generated_offline, profile.academyName), labelX, y, subtitlePaint)
        val sigPaint = Paint(subtitlePaint).apply {
            textAlign = if (isRtl) Paint.Align.LEFT else Paint.Align.RIGHT
        }
        canvas.drawText(context.getString(R.string.pdf_authorized_sig), valueX, y, sigPaint)

        return try {
            doc.finishPage(page)
            val safeRecNo = sanitizeFileComponent(receipt.receiptNumber, "receipt")
            val file = File(exportsDir(context), "Receipt_${safeRecNo}.pdf")
            FileOutputStream(file).use { doc.writeTo(it) }
            file
        } finally {
            doc.close()
        }
    }

    fun generateResultCardPdf(
        context: Context,
        profile: AcademyProfile,
        examName: String,
        examDate: Long,
        className: String,
        result: StudentExamResult
    ): File {
        val isRtl = isRtlContext(context)
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842 // A4
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas

        val bluePaint = Paint().apply { color = Color.parseColor("#1A73E8") }
        val headerBgPaint = Paint().apply { color = Color.parseColor("#F1F3F4") }
        val primaryAlign = if (isRtl) Paint.Align.RIGHT else Paint.Align.LEFT
        val oppositeAlign = if (isRtl) Paint.Align.LEFT else Paint.Align.RIGHT

        val titlePaint = Paint().apply {
            color = Color.parseColor("#202124")
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = primaryAlign
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#202124")
            textSize = 12f
            textAlign = primaryAlign
            isAntiAlias = true
        }
        val boldPaint = Paint(bodyPaint).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val mutedPaint = Paint().apply {
            color = Color.parseColor("#5F6368")
            textSize = 11f
            textAlign = primaryAlign
            isAntiAlias = true
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#DADCE0")
            strokeWidth = 1f
        }
        val tagPaint = Paint(boldPaint).apply {
            color = Color.parseColor("#1A73E8")
            textSize = 14f
            textAlign = oppositeAlign
        }
        val gradeHighlightPaint = Paint(boldPaint).apply {
            color = Color.parseColor("#1A73E8")
            textSize = 14f
            textAlign = primaryAlign
        }

        val left = 44f
        val right = pageWidth - 44f
        val usableWidth = right - left
        val primaryX = if (isRtl) right else left
        val secondaryColX = if (isRtl) left + 205f else left + 300f

        val colSubjectX = if (isRtl) right - 8f else left + 8f
        val colTotalX = if (isRtl) left + 230f else left + 260f
        val colObtainedX = if (isRtl) left + 145f else left + 345f
        val colPercentX = if (isRtl) left + 65f else left + 440f

        fun drawResultCardPageHeader(includeTableHeader: Boolean): Float {
            canvas.drawRect(0f, 0f, pageWidth.toFloat(), 10f, bluePaint)
            var yPos = 48f
            canvas.drawText(fitTextToWidth(profile.academyName, titlePaint, 360f), primaryX, yPos, titlePaint)
            canvas.drawText(context.getString(R.string.pdf_result_card), if (isRtl) left else right, yPos, tagPaint)
            yPos += 18f
            canvas.drawText(
                fitTextToWidth("$examName · ${FormatUtils.formatDate(examDate)}", mutedPaint, usableWidth),
                primaryX,
                yPos,
                mutedPaint
            )
            yPos += 22f
            canvas.drawLine(left, yPos, right, yPos, linePaint)
            yPos += 24f

            if (pageNum == 1) {
                canvas.drawText(
                    fitTextToWidth(context.getString(R.string.pdf_student_inline, result.student.name), boldPaint, 285f),
                    primaryX,
                    yPos,
                    boldPaint
                )
                canvas.drawText(
                    fitTextToWidth(context.getString(R.string.pdf_class_inline, className), bodyPaint, 200f),
                    secondaryColX,
                    yPos,
                    bodyPaint
                )
                yPos += 20f
                canvas.drawText(
                    fitTextToWidth(context.getString(R.string.pdf_father_inline, result.student.fatherName), bodyPaint, 285f),
                    primaryX,
                    yPos,
                    bodyPaint
                )
                canvas.drawText(
                    fitTextToWidth(context.getString(R.string.pdf_roll_inline, result.student.rollNo), bodyPaint, 200f),
                    secondaryColX,
                    yPos,
                    bodyPaint
                )
                yPos += 28f
            }

            if (includeTableHeader) {
                canvas.drawRect(left, yPos - 16f, right, yPos + 10f, headerBgPaint)
                canvas.drawText(context.getString(R.string.pdf_col_subject), colSubjectX, yPos, boldPaint)
                canvas.drawText(context.getString(R.string.pdf_col_total), colTotalX, yPos, boldPaint)
                canvas.drawText(context.getString(R.string.pdf_col_obtained), colObtainedX, yPos, boldPaint)
                canvas.drawText(context.getString(R.string.pdf_col_percent), colPercentX, yPos, boldPaint)
                yPos += 26f
            }
            return yPos
        }

        var y = drawResultCardPageHeader(includeTableHeader = true)

        for (item in result.subjectMarks) {
            if (y > pageHeight - 76f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                y = drawResultCardPageHeader(includeTableHeader = true)
            }
            canvas.drawText(fitTextToWidth(item.subject.name, bodyPaint, 230f), colSubjectX, y, bodyPaint)
            canvas.drawText(item.total.toString(), colTotalX, y, bodyPaint)
            val obtStr = item.obtained?.let { FormatUtils.formatMarks(it) } ?: "-"
            canvas.drawText(obtStr, colObtainedX, y, bodyPaint)
            val pctStr = item.obtained?.let {
                if (item.total > 0) FormatUtils.formatPercent((it / item.total) * 100.0) else "-"
            } ?: "-"
            canvas.drawText(pctStr, colPercentX, y, bodyPaint)
            y += 8f
            canvas.drawLine(left, y, right, y, linePaint)
            y += 20f
        }

        if (y + 12f + 58f > pageHeight - 84f) {
            doc.finishPage(page)
            pageNum++
            page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            canvas = page.canvas
            y = drawResultCardPageHeader(includeTableHeader = false)
        }

        y += 12f
        val boxPrimaryX = if (isRtl) right - 12f else left + 12f
        val boxSecondaryX = if (isRtl) left + 205f else left + 280f
        canvas.drawRect(left, y - 16f, right, y + 58f, headerBgPaint)
        canvas.drawText(
            context.getString(R.string.pdf_total_marks, FormatUtils.formatMarks(result.obtainedTotal), result.maxTotal),
            boxPrimaryX,
            y + 6f,
            boldPaint
        )
        canvas.drawText(
            context.getString(R.string.pdf_percentage, String.format(java.util.Locale.US, "%.1f", result.percentage)),
            boxSecondaryX,
            y + 6f,
            boldPaint
        )
        canvas.drawText(
            context.getString(R.string.pdf_grade, result.grade),
            boxPrimaryX,
            y + 34f,
            gradeHighlightPaint
        )
        canvas.drawText(context.getString(R.string.pdf_class_rank, result.rank), boxSecondaryX, y + 34f, boldPaint)

        val footerY = pageHeight - 56f
        canvas.drawLine(left, footerY, left + 150f, footerY, linePaint)
        canvas.drawLine(right - 150f, footerY, right, footerY, linePaint)
        val oppositeFooterPaint = Paint(mutedPaint).apply { textAlign = oppositeAlign }
        canvas.drawText(context.getString(R.string.pdf_principal_teacher), if (isRtl) right else left, footerY + 16f, mutedPaint)
        canvas.drawText(context.getString(R.string.pdf_parent_sig), if (isRtl) left else right, footerY + 16f, oppositeFooterPaint)

        return try {
            doc.finishPage(page)
            val fallbackId = sanitizeFileComponent(result.student.rollNo, result.student.id.take(8))
            val safeName = sanitizeFileComponent(result.student.name, "roll_$fallbackId")
            val file = File(exportsDir(context), "Result_${safeName}.pdf")
            FileOutputStream(file).use { doc.writeTo(it) }
            file
        } finally {
            doc.close()
        }
    }

    fun generateTableReportPdf(
        context: Context,
        profile: AcademyProfile,
        reportTitle: String,
        subtitle: String,
        headers: List<String>,
        rows: List<List<String>>,
        summaryLines: List<String>,
        fileNamePrefix: String
    ): File {
        val isRtl = isRtlContext(context)
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val left = 36f
        val right = pageWidth - 36f
        val usableWidth = right - left
        val textAlign = if (isRtl) Paint.Align.RIGHT else Paint.Align.LEFT
        val anchorX = if (isRtl) right else left

        val bluePaint = Paint().apply { color = Color.parseColor("#1A73E8") }
        val headerBgPaint = Paint().apply { color = Color.parseColor("#F1F3F4") }
        val titlePaint = Paint().apply {
            color = Color.parseColor("#202124")
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            this.textAlign = textAlign
            isAntiAlias = true
        }
        val subtitlePaint = Paint().apply {
            color = Color.parseColor("#5F6368")
            textSize = 11f
            this.textAlign = textAlign
            isAntiAlias = true
        }
        val cellPaint = Paint().apply {
            color = Color.parseColor("#202124")
            textSize = 10f
            this.textAlign = textAlign
            isAntiAlias = true
        }
        val headerTextPaint = Paint(cellPaint).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#DADCE0")
            strokeWidth = 0.8f
        }

        val colCount = headers.size.coerceAtLeast(1)
        val colWidth = usableWidth / colCount

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas: Canvas = page.canvas

        fun columnAnchor(index: Int): Float {
            return if (isRtl) right - index * colWidth - 4f else left + index * colWidth + 4f
        }

        fun drawPageHeader(): Float {
            canvas.drawRect(0f, 0f, pageWidth.toFloat(), 8f, bluePaint)
            canvas.drawText(fitTextToWidth(profile.academyName, titlePaint, usableWidth), anchorX, 34f, titlePaint)
            canvas.drawText(fitTextToWidth("$reportTitle · $subtitle", subtitlePaint, usableWidth), anchorX, 52f, subtitlePaint)
            var yPos = 70f
            if (pageNum == 1 && summaryLines.isNotEmpty()) {
                for (s in summaryLines) {
                    canvas.drawText(fitTextToWidth(s, headerTextPaint, usableWidth), anchorX, yPos, headerTextPaint)
                    yPos += 16f
                }
                yPos += 6f
            }
            canvas.drawRect(left, yPos - 13f, right, yPos + 7f, headerBgPaint)
            headers.forEachIndexed { i, h ->
                canvas.drawText(fitTextToWidth(h, headerTextPaint, colWidth - 8f), columnAnchor(i), yPos, headerTextPaint)
            }
            return yPos + 20f
        }

        var y = drawPageHeader()

        for (row in rows) {
            if (y > pageHeight - 48f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                y = drawPageHeader()
            }
            row.forEachIndexed { i, cell ->
                if (i < colCount) {
                    canvas.drawText(fitTextToWidth(cell, cellPaint, colWidth - 8f), columnAnchor(i), y, cellPaint)
                }
            }
            y += 6f
            canvas.drawLine(left, y, right, y, linePaint)
            y += 16f
        }

        return try {
            doc.finishPage(page)
            val safePrefix = sanitizeFileComponent(fileNamePrefix, "Report")
            val file = File(exportsDir(context), "${safePrefix}_${System.currentTimeMillis()}.pdf")
            FileOutputStream(file).use { doc.writeTo(it) }
            file
        } finally {
            doc.close()
        }
    }

    fun generateCsvFile(
        context: Context,
        headers: List<String>,
        rows: List<List<String>>,
        fileNamePrefix: String
    ): File {
        val safePrefix = sanitizeFileComponent(fileNamePrefix, "Export")
        val file = File(exportsDir(context), "${safePrefix}_${System.currentTimeMillis()}.csv")
        file.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.appendLine(headers.joinToString(",") { escapeCsv(it) })
            for (row in rows) {
                writer.appendLine(row.joinToString(",") { escapeCsv(it) })
            }
        }
        return file
    }

    private fun escapeCsv(value: String): String {
        val clean = value.replace("\"", "\"\"")
        return if (clean.contains(",") || clean.contains("\"") || clean.contains("\n")) {
            "\"$clean\""
        } else {
            clean
        }
    }

    private fun fitTextToWidth(text: String, paint: Paint, maxWidth: Float): String {
        if (text.isEmpty() || maxWidth <= 0f) return ""
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        val ellipsisWidth = paint.measureText(ellipsis)
        val available = (maxWidth - ellipsisWidth).coerceAtLeast(0f)
        val count = paint.breakText(text, true, available, null)
        return if (count <= 0) ellipsis else text.take(count) + ellipsis
    }
}

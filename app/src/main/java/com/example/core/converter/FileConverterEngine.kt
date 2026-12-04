package com.example.core.converter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.core.storage.DocumentContentParser
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets

enum class ImageTargetFormat(val extension: String, val label: String) {
    JPG("jpg", "JPEG"),
    PNG("png", "PNG"),
    WEBP("webp", "WEBP")
}

enum class ConversionType(val labelEn: String, val labelAr: String) {
    IMAGE_FORMAT("Convert Image (JPG / PNG / WEBP)", "تحويل الصور (JPG / PNG / WEBP)"),
    IMAGES_TO_PDF("Images to PDF", "تحويل الصور إلى PDF"),
    TXT_TO_PDF("TXT to PDF", "تحويل نص TXT إلى PDF"),
    DOCX_TO_PDF("DOCX to PDF", "تحويل مستند DOCX إلى PDF"),
    PDF_TO_TEXT("Extract Text from PDF", "استخراج النصوص من PDF")
}

data class ConversionOutcome(
    val outputFile: File,
    val summary: String,
    val extractedTextPreview: String? = null
)

object FileConverterEngine {

    suspend fun convertImageFormat(
        sourceFile: File,
        outputDir: File,
        targetFormat: ImageTargetFormat,
        quality: Int = 92
    ): ConversionOutcome = withContext(Dispatchers.IO) {
        val bitmap = BitmapFactory.decodeFile(sourceFile.absolutePath)
            ?: throw IllegalArgumentException("Could not decode image: ${sourceFile.name}")
        try {
            outputDir.mkdirs()
            val outFile = uniqueFile(outputDir, "${sourceFile.nameWithoutExtension}.${targetFormat.extension}")
            val compressFormat = when (targetFormat) {
                ImageTargetFormat.JPG -> Bitmap.CompressFormat.JPEG
                ImageTargetFormat.PNG -> Bitmap.CompressFormat.PNG
                ImageTargetFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
            }
            FileOutputStream(outFile).use { fos ->
                val ok = bitmap.compress(compressFormat, quality.coerceIn(10, 100), fos)
                if (!ok) throw IllegalStateException("Compression failed for ${targetFormat.label}")
            }
            ConversionOutcome(outFile, "Converted ${sourceFile.name} to ${targetFormat.label}")
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun convertImagesToPdf(
        imageFiles: List<File>,
        outputPdf: File
    ): ConversionOutcome = withContext(Dispatchers.IO) {
        require(imageFiles.isNotEmpty()) { "At least one image is required" }
        outputPdf.parentFile?.mkdirs()
        val pdf = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 28

        try {
            var pageIndex = 1
            for (imgFile in imageFiles) {
                val bmp = BitmapFactory.decodeFile(imgFile.absolutePath) ?: continue
                try {
                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex++).create()
                    val page = pdf.startPage(pageInfo)
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)

                    val availW = (pageWidth - margin * 2).toFloat()
                    val availH = (pageHeight - margin * 2).toFloat()
                    val scale = minOf(availW / bmp.width.toFloat(), availH / bmp.height.toFloat())
                    val drawW = (bmp.width * scale).toInt()
                    val drawH = (bmp.height * scale).toInt()
                    val left = ((pageWidth - drawW) / 2)
                    val top = ((pageHeight - drawH) / 2)
                    canvas.drawBitmap(bmp, null, Rect(left, top, left + drawW, top + drawH), Paint(Paint.FILTER_BITMAP_FLAG))
                    pdf.finishPage(page)
                } finally {
                    bmp.recycle()
                }
            }
            FileOutputStream(outputPdf).use { pdf.writeTo(it) }
            ConversionOutcome(outputPdf, "Created PDF with ${pageIndex - 1} page(s)")
        } finally {
            pdf.close()
        }
    }

    suspend fun convertTextToPdf(
        textFile: File,
        outputPdf: File,
        context: Context? = null
    ): ConversionOutcome = withContext(Dispatchers.IO) {
        val text = textFile.readText(StandardCharsets.UTF_8)
        renderParagraphsToPdf(listOf(text), outputPdf, "TXT -> PDF (${textFile.name})", context)
    }

    suspend fun convertDocxToPdf(
        docxFile: File,
        outputPdf: File,
        context: Context? = null
    ): ConversionOutcome = withContext(Dispatchers.IO) {
        val parsed = DocumentContentParser.parseOfficeOrOdf(docxFile, "docx")
        renderParagraphsToPdf(parsed.sections, outputPdf, "DOCX -> PDF (${docxFile.name})", context)
    }

    suspend fun extractTextFromPdf(
        context: Context,
        pdfFile: File,
        outputTxtFile: File
    ): ConversionOutcome = withContext(Dispatchers.IO) {
        PDFBoxResourceLoader.init(context.applicationContext)
        val extracted = PDDocument.load(pdfFile).use { doc ->
            PDFTextStripper().getText(doc)
        }
        outputTxtFile.parentFile?.mkdirs()
        outputTxtFile.writeText(extracted, StandardCharsets.UTF_8)
        ConversionOutcome(
            outputFile = outputTxtFile,
            summary = "Extracted ${extracted.length} characters to ${outputTxtFile.name}",
            extractedTextPreview = extracted.take(4000)
        )
    }

    private fun renderParagraphsToPdf(
        paragraphs: List<String>,
        outputPdf: File,
        label: String,
        context: Context? = null
    ): ConversionOutcome {
        outputPdf.parentFile?.mkdirs()
        val fullText = paragraphs.joinToString("\n\n").ifBlank { " " }
        val pageWidth = 595
        val pageHeight = 842
        val margin = 44
        val contentWidth = pageWidth - margin * 2
        val contentHeight = pageHeight - margin * 2

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 11.5f
        }

        val layout = StaticLayout.Builder
            .obtain(fullText, 0, fullText.length, textPaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2f, 1.18f)
            .build()

        val nativeResult = runCatching {
            val pdf = PdfDocument()
            try {
                var lineIndex = 0
                var pageNum = 1
                while (lineIndex < layout.lineCount) {
                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum++).create()
                    val page = pdf.startPage(pageInfo)
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)

                    val pageStartY = layout.getLineTop(lineIndex)
                    var endLine = lineIndex
                    while (endLine < layout.lineCount && layout.getLineBottom(endLine) - pageStartY <= contentHeight) {
                        endLine++
                    }
                    if (endLine == lineIndex) endLine = lineIndex + 1

                    val charStart = layout.getLineStart(lineIndex)
                    val charEnd = layout.getLineEnd(endLine - 1)
                    val chunk = fullText.substring(charStart, charEnd)
                    val pageLayout = StaticLayout.Builder
                        .obtain(chunk, 0, chunk.length, textPaint, contentWidth)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(2f, 1.18f)
                        .build()

                    canvas.save()
                    canvas.translate(margin.toFloat(), margin.toFloat())
                    pageLayout.draw(canvas)
                    canvas.restore()

                    pdf.finishPage(page)
                    lineIndex = endLine
                }
                FileOutputStream(outputPdf).use { pdf.writeTo(it) }
                ConversionOutcome(outputPdf, "$label (${pageNum - 1} page(s))")
            } finally {
                pdf.close()
            }
        }
        return nativeResult.getOrElse {
            context?.let { PDFBoxResourceLoader.init(it.applicationContext) }
            PDDocument().use { doc ->
                val page = com.tom_roush.pdfbox.pdmodel.PDPage()
                doc.addPage(page)
                if (context != null) {
                    com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, page).use { cs ->
                        cs.beginText()
                        cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 11f)
                        cs.newLineAtOffset(44f, 760f)
                        val asciiSafe = fullText.replace(Regex("[^\\x20-\\x7E\\n]"), " ").take(2000)
                        asciiSafe.lines().take(45).forEach { line ->
                            cs.showText(line)
                            cs.newLineAtOffset(0f, -15f)
                        }
                        cs.endText()
                    }
                }
                doc.save(outputPdf)
            }
            ConversionOutcome(outputPdf, "$label (1 page(s))")
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        val candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val base = candidate.nameWithoutExtension
        val ext = candidate.extension
        var i = 1
        while (true) {
            val next = File(dir, "${base}_$i.$ext")
            if (!next.exists()) return next
            i++
        }
    }
}

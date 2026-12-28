package com.aivideostudio

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

object PdfAttachmentReader {
    private const val MAX_PDF_BYTES = 12 * 1024 * 1024
    private const val MAX_PAGES = 80
    private const val MAX_EXTRACTED_CHARS = 60000

    fun extract(context: Context, uri: Uri): String {
        PDFBoxResourceLoader.init(context.applicationContext)
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > MAX_PDF_BYTES) {
                    throw IllegalStateException("حجم فایل PDF نباید بیشتر از ۱۲ مگابایت باشد.")
                }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: throw IllegalStateException("خواندن فایل PDF ممکن نشد.")

        return try {
            PDDocument.load(ByteArrayInputStream(bytes)).use { document ->
                if (document.isEncrypted) {
                    throw IllegalStateException("فایل PDF رمزگذاری شده است و فعلاً قابل خواندن نیست.")
                }
                if (document.numberOfPages > MAX_PAGES) {
                    throw IllegalStateException("این فایل بیش از ۸۰ صفحه دارد؛ لطفاً نسخه کوتاه‌تری انتخاب کن.")
                }
                val stripper = PDFTextStripper().apply {
                    startPage = 1
                    endPage = document.numberOfPages
                    sortByPosition = true
                }
                val extracted = stripper.getText(document).trim()
                if (extracted.isBlank()) {
                    throw IllegalStateException("متنی از PDF استخراج نشد؛ ممکن است فایل اسکن‌شده یا تصویری باشد.")
                }
                extracted.take(MAX_EXTRACTED_CHARS)
            }
        } catch (error: IllegalStateException) {
            throw error
        } catch (error: Exception) {
            throw IllegalStateException("خواندن محتوای PDF ناموفق بود: " + (error.message ?: "خطای نامشخص"))
        }
    }
}

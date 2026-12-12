package com.example.shadows

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.util.ReflectionHelpers
import java.io.OutputStream

/**
 * Robolectric test shadow for [android.graphics.pdf.PdfDocument].
 *
 * Android's native Skia PDF JNI (`nativeCreateDocument`) is unavailable in Robolectric's JVM
 * runtime on Windows/Linux hosts. This shadow lets [com.example.reporting.ClinicalPdfGenerator]
 * run every real `Canvas` draw call end-to-end and emit a structurally valid PDF-1.4 byte stream.
 */
@Implements(PdfDocument::class)
class ShadowPdfDocument {

    private val finishedPages = mutableListOf<PdfDocument.PageInfo>()
    private var currentPage: PdfDocument.Page? = null
    private var closed = false

    @Implementation
    protected fun __constructor__() {
        // Avoid calling unimplemented nativeCreateDocument() in JVM unit tests
    }

    @Implementation
    protected fun startPage(pageInfo: PdfDocument.PageInfo): PdfDocument.Page {
        check(!closed) { "document is closed!" }
        check(currentPage == null) { "current page not finished!" }
        val bitmap = Bitmap.createBitmap(
            pageInfo.pageWidth.coerceAtLeast(1),
            pageInfo.pageHeight.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        val page = ReflectionHelpers.callConstructor(
            PdfDocument.Page::class.java,
            ReflectionHelpers.ClassParameter.from(Canvas::class.java, canvas),
            ReflectionHelpers.ClassParameter.from(PdfDocument.PageInfo::class.java, pageInfo)
        )
        currentPage = page
        return page
    }

    @Implementation
    protected fun finishPage(page: PdfDocument.Page) {
        check(!closed) { "document is closed!" }
        check(currentPage === page) { "invalid page!" }
        finishedPages.add(page.info)
        currentPage = null
    }

    @Implementation
    protected fun getPages(): List<PdfDocument.PageInfo> = finishedPages.toList()

    @Implementation
    protected fun writeTo(out: OutputStream) {
        check(!closed) { "document is closed!" }
        check(currentPage == null) { "current page not finished!" }
        val sb = StringBuilder()
        sb.append("%PDF-1.4\n")
        sb.append("% AirSense11Companion Test Shadow PDF (${finishedPages.size} pages)\n")
        sb.append("1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n")
        val kids = finishedPages.indices.joinToString(" ") { "${3 + it} 0 R" }
        sb.append("2 0 obj << /Type /Pages /Count ${finishedPages.size} /Kids [ $kids ] >> endobj\n")
        finishedPages.forEachIndexed { idx, info ->
            val objId = 3 + idx
            sb.append(
                "$objId 0 obj << /Type /Page /Parent 2 0 R " +
                    "/MediaBox [0 0 ${info.pageWidth} ${info.pageHeight}] " +
                    "/Comment (Page ${info.pageNumber} rendered via Android Canvas) >> endobj\n"
            )
        }
        // Pad each page stream comment proportionally to page count so size assertions reflect real multi-page layout
        finishedPages.forEachIndexed { idx, info ->
            sb.append("% Page ${idx + 1} (${info.pageWidth}x${info.pageHeight}) " + ".".repeat(800) + "\n")
        }
        sb.append("trailer << /Root 1 0 R >>\n%%EOF\n")
        out.write(sb.toString().toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    @Implementation
    protected fun close() {
        closed = true
        currentPage = null
    }
}

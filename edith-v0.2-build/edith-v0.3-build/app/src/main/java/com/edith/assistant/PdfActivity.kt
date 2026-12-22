package com.edith.assistant

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.net.Uri
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class PdfActivity : AppCompatActivity() {

    private var renderer: PdfRenderer? = null
    private var descriptor: android.os.ParcelFileDescriptor? = null
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private lateinit var result: TextView
    private lateinit var progress: TextView
    private lateinit var extractButton: Button

    private var extractedText = StringBuilder()
    private var currentPage = 0
    private var totalPages = 0
    private var processing = false

    private val openPdf =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) loadPdf(uri)
        }

    private val saveText =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri != null) saveExtractedText(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 28, 20, 20)
            setBackgroundColor(0xFF050A12.toInt())
        }

        fun addButton(label: String, action: () -> Unit): Button {
            return Button(this).apply {
                text = label
                setOnClickListener { action() }
                layout.addView(
                    this,
                    LinearLayout.LayoutParams(-1, -2).apply {
                        bottomMargin = 8
                    }
                )
            }
        }

        layout.addView(TextView(this).apply {
            text = "E.D.I.T.H.  |  PDF LAB"
            textSize = 21f
            setTextColor(0xFF78E9F0.toInt())
        })

        progress = TextView(this).apply {
            text = "Select a PDF document."
            textSize = 14f
            setTextColor(0xFFEAF7FA.toInt())
            setPadding(0, 12, 0, 12)
        }
        layout.addView(progress)

        addButton("SELECT PDF") {
            if (!processing) openPdf.launch(arrayOf("application/pdf"))
        }

        extractButton = addButton("EXTRACT ALL PAGES") {
            startExtraction()
        }

        addButton("SAVE EXTRACTED TEXT") {
            if (extractedText.isNotEmpty()) {
                saveText.launch("EDITH_Extracted_Text.txt")
            } else {
                progress.text = "Extract text before saving."
            }
        }

        result = TextView(this).apply {
            text = "Extracted document text will appear here."
            textSize = 14f
            setTextColor(0xFFEAF7FA.toInt())
            setPadding(4, 12, 4, 20)
        }

        layout.addView(ScrollView(this).apply {
            addView(result)
        }, LinearLayout.LayoutParams(-1, 0, 1f))

        setContentView(layout)
    }

    private fun loadPdf(uri: Uri) {
        closePdf()

        try {
            descriptor = contentResolver.openFileDescriptor(uri, "r")
                ?: throw IllegalStateException("Could not open this PDF.")

            renderer = PdfRenderer(descriptor!!)
            totalPages = renderer!!.pageCount
            extractedText.clear()

            result.text = ""
            progress.text = "PDF loaded: $totalPages pages."
            extractButton.isEnabled = true
        } catch (e: Exception) {
            closePdf()
            progress.text = "PDF error: ${e.message}"
        }
    }

    private fun startExtraction() {
        if (processing) return

        val pdf = renderer ?: run {
            progress.text = "Select a PDF first."
            return
        }

        if (totalPages == 0) return

        processing = true
        currentPage = 0
        extractedText.clear()
        result.text = ""
        extractButton.isEnabled = false

        processNextPage(pdf)
    }

    private fun processNextPage(pdf: PdfRenderer) {
        if (isFinishing || isDestroyed) {
            finishExtraction()
            return
        }

        if (currentPage >= totalPages) {
            finishExtraction()
            progress.text = "Extraction complete: $totalPages pages."
            result.text = extractedText.toString()
            return
        }

        var bitmap: Bitmap? = null

        try {
            val page = pdf.openPage(currentPage)

            val scale = minOf(
                1800f / page.width,
                1800f / page.height,
                2f
            ).coerceAtLeast(0.5f)

            bitmap = Bitmap.createBitmap(
                (page.width * scale).toInt(),
                (page.height * scale).toInt(),
                Bitmap.Config.ARGB_8888
            )

            page.render(
                bitmap,
                null,
                null,
                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
            )
            page.close()

            val pageNumber = currentPage + 1
            val image = InputImage.fromBitmap(bitmap, 0)

            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    extractedText.append("\n\n--- PAGE $pageNumber ---\n")
                    extractedText.append(visionText.text)
                    currentPage++

                    result.text = extractedText.toString()
                    progress.text = "Processing page $currentPage of $totalPages..."
                    processNextPage(pdf)
                }
                .addOnFailureListener { error ->
                    extractedText.append(
                        "\n\n--- PAGE $pageNumber: OCR FAILED ---\n"
                    )
                    currentPage++
                    progress.text = "Page $pageNumber failed: ${error.message}"
                    processNextPage(pdf)
                }
                .addOnCompleteListener {
                    bitmap?.recycle()
                }

        } catch (e: Exception) {
            bitmap?.recycle()
            extractedText.append(
                "\n\n--- PAGE ${currentPage + 1}: ERROR ---\n${e.message}"
            )
            currentPage++
            processNextPage(pdf)
        }
    }

    private fun finishExtraction() {
        processing = false
        extractButton.isEnabled = renderer != null
    }

    private fun saveExtractedText(uri: Uri) {
        try {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                it.write(extractedText.toString())
            } ?: throw IllegalStateException("Could not create the output file.")

            progress.text = "Extracted text saved successfully."
        } catch (e: Exception) {
            progress.text = "Save failed: ${e.message}"
        }
    }

    private fun closePdf() {
        runCatching { renderer?.close() }
        runCatching { descriptor?.close() }
        renderer = null
        descriptor = null
    }

    override fun onDestroy() {
        closePdf()
        recognizer.close()
        super.onDestroy()
    }
}

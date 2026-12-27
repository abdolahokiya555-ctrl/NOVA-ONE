package com.novaone.agent

import android.content.Context
import android.graphics.BitmapFactory
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * On-device screen perception.
 *
 * Android Accessibility supplies semantic labels (including Arabic). Bundled
 * ML Kit OCR adds pixel-derived Latin text where controls expose no label.
 * Frames are processed locally, never uploaded, and deleted afterward.
 */
object ScreenVisionEngine {
    suspend fun inspect(
        context: Context,
        expectedPackage: String? = null,
        visionModel: LocalLlmRuntime? = null
    ): ScreenObservation {
        val appContext = context.applicationContext
        val initialPackage = withContext(Dispatchers.Main.immediate) {
            AndroidDeviceBridge.activePackageName()
        }
        val accessible = withContext(Dispatchers.Main.immediate) {
            AndroidDeviceBridge.visibleTextSnapshot(expectedPackage)
        }
        val screenshot = withContext(Dispatchers.IO) {
            AndroidScreenCapture.captureLatest(appContext)
        }
        var visualDescription: String? = null
        val ocr = if (screenshot != null) {
            try {
                if (visionModel?.isReady() == true) {
                    visualDescription = runCatching { visionModel.describeImage(screenshot) }.getOrNull()
                }
                recognize(appContext, screenshot)
            } finally {
                screenshot.delete()
            }
        } else emptyList()
        val finalPackage = withContext(Dispatchers.Main.immediate) {
            AndroidDeviceBridge.activePackageName()
        }
        val packageStable = initialPackage == finalPackage &&
            (expectedPackage == null || finalPackage == expectedPackage)
        return ScreenObservation(
            packageName = finalPackage,
            capturedAtMillis = System.currentTimeMillis(),
            screenshotAvailable = screenshot != null && packageStable,
            elements = if (packageStable) {
                (accessible + ocr).distinctBy {
                    ScreenObservation.normalize(it.text) to it.source
                }.take(450)
            } else {
                emptyList()
            },
            visualDescription = visualDescription?.takeIf { packageStable }
        )
    }

    private suspend fun recognize(context: Context, file: File): List<ScreenTextElement> =
        withContext(Dispatchers.IO) {
            val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return@withContext emptyList()
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                val image = InputImage.fromBitmap(bitmap, 0)
                val result = Tasks.await(recognizer.process(image), 8, TimeUnit.SECONDS)
                val width = bitmap.width.coerceAtLeast(1)
                val height = bitmap.height.coerceAtLeast(1)
                result.textBlocks.flatMap { block ->
                    block.lines.mapNotNull { line ->
                        val text = line.text.trim()
                        val bounds = line.boundingBox ?: return@mapNotNull null
                        if (text.isBlank() || text.length > 300) return@mapNotNull null
                        val left = (bounds.left * 1000 / width).coerceIn(0, 1000)
                        val top = (bounds.top * 1000 / height).coerceIn(0, 1000)
                        val right = (bounds.right * 1000 / width).coerceIn(left, 1000)
                        val bottom = (bounds.bottom * 1000 / height).coerceIn(top, 1000)
                        ScreenTextElement(
                            text = text,
                            x = left,
                            y = top,
                            width = right - left,
                            height = bottom - top,
                            source = "ocr-latin"
                        )
                    }
                }.take(250)
            } finally {
                recognizer.close()
                bitmap.recycle()
            }
        }
}

package com.xnotes.english

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Base64
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

internal fun studyImageFingerprint(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal fun readStudyImage(file: File): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2300) sample *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: error("无法打开截图")
}

internal suspend fun recognizeStudyImage(bitmap: Bitmap): String = suspendCancellableCoroutine { continuation ->
    val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    recognizer.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
        recognizer.close()
        if (task.isSuccessful) continuation.resume(task.result.text)
        else continuation.resumeWithException(task.exception ?: IllegalStateException("识别失败"))
    }
}

internal fun studyImageData(bitmap: Bitmap): String {
    val output = ByteArrayOutputStream()
    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output)) { "无法编码截图" }
    return "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
}

internal fun visionTestImage(): String {
    val bitmap = Bitmap.createBitmap(300, 100, Bitmap.Config.ARGB_8888)
    return try {
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawText("TEST 42", 18f, 67f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 48f })
        }
        studyImageData(bitmap)
    } finally {
        bitmap.recycle()
    }
}

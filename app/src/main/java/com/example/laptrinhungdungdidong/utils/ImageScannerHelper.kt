package com.example.laptrinhungdungdidong.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.example.laptrinhungdungdidong.data.aws.CloudApi
import com.example.laptrinhungdungdidong.data.aws.SessionStore
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.google.android.gms.tasks.Task
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imageclassifier.ImageClassifier
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class ScanMode {
    AUTO,
    OBJECT,
    OCR
}

data class OcrLineBox(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

data class ScannedVocabCandidate(
    val term: String,
    val definition: String,
    val phonetic: String = "",
    val wordType: String = "",
    val confidence: Float? = null,
    val source: String = "OCR"
)

data class ScanOutcome(
    val candidates: List<ScannedVocabCandidate>,
    val usedGemini: Boolean,
    val fallbackNotice: String? = null,
    val providerLabel: String = "Quét trên thiết bị"
)

object ImageScannerHelper {

    private const val TAG = "ImageScannerHelper"
    private const val DETECTOR_MODEL = "efficientdet_lite2.tflite"
    private const val CLASSIFIER_MODEL = "efficientnet_lite2.tflite"

    private val LEADING_BULLET_REGEX = Regex("^\\s*(?:\\d+[\\.\\)\\-:]|[•●▪\\-–—\\*])\\s*")
    private val SEPARATOR_REGEX = Regex("[:–—\\-=]")
    private val MULTI_SPACE_REGEX = Regex("\\s{2,}|\t")
    private val ENGLISH_TERM_REGEX = Regex("^[A-Za-z][A-Za-z'\\- ]{1,29}$")
    private val PROSE_WORD_REGEX = Regex("[A-Za-z][A-Za-z'\\-]{2,23}")

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "this", "that", "from", "have", "are", "was", "were",
        "you", "your", "they", "their", "them", "will", "would", "could", "should", "about",
        "into", "been", "being", "what", "when", "where", "which", "while", "there", "these",
        "those", "some", "more", "most", "very", "much", "just", "only", "also", "than",
        "then", "make", "like", "over", "after", "before", "between", "during", "without",
        "because", "however", "through", "every", "other", "such", "here", "well", "even",
        "many", "still", "under", "again", "might", "using", "does", "done", "can", "not",
        "but", "all", "one", "two", "our", "out", "has", "had", "his", "her", "how", "its",
        "may", "new", "now", "old", "see", "way", "who", "did", "get", "let", "put", "say",
        "she", "too", "use", "any", "few", "own", "per", "via"
    )

    private val GENERIC_LABELS = setOf(
        "product", "material", "material property", "pattern", "font", "text",
        "rectangle", "square", "angle", "line", "brand", "logo", "design",
        "snapshot", "photography", "still life", "close-up", "macro photography",
        "monochrome", "black-and-white", "darkness", "shadow", "space", "event",
        "art", "illustration", "graphic design", "screenshot", "multimedia",
        "software", "circle", "oval", "symmetry", "line art",
        "home good", "fashion good", "place", "goods", "object", "thing",
        "background", "unknown", "???"
    )

    fun parseOcrLines(lines: List<OcrLineBox>): List<ScannedVocabCandidate> {
        val cleaned = lines.filter { it.text.isNotBlank() }
        if (cleaned.isEmpty()) return emptyList()

        val sorted = cleaned.sortedBy { (it.top + it.bottom) / 2 }
        val rows = mutableListOf<MutableList<OcrLineBox>>()
        val rowCenters = mutableListOf<Int>()
        val rowHeights = mutableListOf<Int>()

        for (box in sorted) {
            val centerY = (box.top + box.bottom) / 2
            val height = max(1, box.bottom - box.top)
            var matchedIdx = -1
            for (i in rows.indices) {
                val threshold = max(rowHeights[i], height) * 0.65
                if (abs(centerY - rowCenters[i]) <= threshold) {
                    matchedIdx = i
                    break
                }
            }
            if (matchedIdx >= 0) {
                rows[matchedIdx].add(box)
                val all = rows[matchedIdx]
                rowCenters[matchedIdx] = all.map { (it.top + it.bottom) / 2 }.average().toInt()
                rowHeights[matchedIdx] = all.maxOf { max(1, it.bottom - it.top) }
            } else {
                rows.add(mutableListOf(box))
                rowCenters.add(centerY)
                rowHeights.add(height)
            }
        }

        val results = mutableListOf<ScannedVocabCandidate>()
        val seenTerms = mutableSetOf<String>()

        fun addCandidate(termRaw: String, defRaw: String) {
            val term = termRaw.replace(LEADING_BULLET_REGEX, "").trim()
            val def = defRaw.trim()
            if (term.length < 2) return
            val key = term.lowercase(Locale.US)
            if (seenTerms.add(key)) {
                results.add(
                    ScannedVocabCandidate(
                        term = term,
                        definition = def,
                        source = "OCR"
                    )
                )
            }
        }

        for (row in rows) {
            val ordered = row.sortedBy { it.left }
            if (ordered.size >= 2) {
                val firstText = ordered.first().text.replace(LEADING_BULLET_REGEX, "").trim()
                val restText = ordered.drop(1).joinToString(" ") { it.text.trim() }.trim()
                if (SEPARATOR_REGEX.containsMatchIn(firstText)) {
                    for (box in ordered) {
                        parseSingleLine(box.text, ::addCandidate)
                    }
                } else if (firstText.isNotEmpty() && restText.isNotEmpty()) {
                    addCandidate(firstText, restText)
                }
            } else {
                parseSingleLine(ordered.first().text, ::addCandidate)
            }
            if (results.size >= 30) break
        }

        if (results.size < 2) {
            val proseCandidates = extractVocabularyFromProse(rows.flatten())
            if (proseCandidates.isNotEmpty()) {
                return proseCandidates
            }
        }

        return results.take(30)
    }

    private fun extractVocabularyFromProse(lines: List<OcrLineBox>): List<ScannedVocabCandidate> {
        val seen = mutableSetOf<String>()
        val longerWords = mutableListOf<String>()
        val shorterWords = mutableListOf<String>()

        for (line in lines) {
            for (match in PROSE_WORD_REGEX.findAll(line.text)) {
                val cleaned = match.value.trim('\'', '-').lowercase(Locale.US)
                if (cleaned.length < 3 || cleaned in STOP_WORDS || !cleaned.any { it.isLetter() }) {
                    continue
                }
                if (seen.add(cleaned)) {
                    if (cleaned.length >= 5) {
                        longerWords.add(cleaned)
                    } else {
                        shorterWords.add(cleaned)
                    }
                }
            }
        }

        return (longerWords + shorterWords)
            .take(15)
            .map { word ->
                ScannedVocabCandidate(
                    term = word,
                    definition = "",
                    source = "OCR"
                )
            }
    }

    private fun parseSingleLine(
        rawLine: String,
        onFound: (term: String, def: String) -> Unit
    ) {
        val cleaned = rawLine.replace(LEADING_BULLET_REGEX, "").trim()
        if (cleaned.isEmpty()) return

        val sepParts = cleaned.split(SEPARATOR_REGEX, limit = 2)
        if (sepParts.size == 2 && sepParts[0].trim().isNotEmpty() && sepParts[1].trim().isNotEmpty()) {
            onFound(sepParts[0], sepParts[1])
            return
        }

        val spaceParts = cleaned.split(MULTI_SPACE_REGEX, limit = 2)
        if (spaceParts.size == 2 && spaceParts[0].trim().isNotEmpty() && spaceParts[1].trim().isNotEmpty()) {
            onFound(spaceParts[0], spaceParts[1])
            return
        }

        if (ENGLISH_TERM_REGEX.matches(cleaned) && cleaned.split(Regex("\\s+")).size <= 3) {
            onFound(cleaned, "")
        }
    }

    fun normalizeObjectLabel(raw: String): String {
        val cleaned = raw.replace('_', ' ').trim()
        if (cleaned.isEmpty()) return ""
        val parts = cleaned.split(',')
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() && it !in GENERIC_LABELS }
        if (parts.isEmpty()) return ""
        return parts.minByOrNull { it.length } ?: parts.first()
    }

    fun filterObjectLabels(
        rawLabels: List<Pair<String, Float>>,
        minConfidence: Float = 0.25f
    ): List<Pair<String, Float>> {
        val bestByLabel = linkedMapOf<String, Pair<String, Float>>()
        for ((rawName, confidence) in rawLabels) {
            if (confidence < minConfidence) continue
            val normalized = normalizeObjectLabel(rawName)
            if (normalized.isEmpty()) continue
            val existing = bestByLabel[normalized]
            if (existing == null || confidence > existing.second) {
                bestByLabel[normalized] = normalized to confidence
            }
        }
        return bestByLabel.values
            .sortedByDescending { it.second }
            .take(10)
    }

    suspend fun scanImage(
        context: Context,
        uri: Uri,
        mode: ScanMode
    ): List<ScannedVocabCandidate> = scanImageDetailed(context, uri, mode).candidates

    suspend fun scanImageDetailed(
        context: Context,
        uri: Uri,
        mode: ScanMode
    ): ScanOutcome {
        val bitmap = withContext(Dispatchers.IO) {
            decodeOrientedBitmap(context, uri, 1280)
        }
        try {
            var fallbackNotice: String? = null
            var cloudAttemptedAndFailed = false

            // Priority 1: AWS Lambda Cloud AI Vision (9router multimodal, zero client API key needed).
            val canUseAws = !SessionManager(context).isDemoMode() && SessionStore.isSignedIn(context)
            if (canUseAws) {
                val cloudRes = scanViaAwsCloud(context, bitmap, mode)
                if (cloudRes.isSuccess) {
                    val items = cloudRes.getOrNull().orEmpty()
                    if (items.isNotEmpty()) {
                        val needsEnrich = items.any { it.definition.isBlank() }
                        val finalItems = if (needsEnrich) enrichCandidates(items) else items
                        return ScanOutcome(finalItems, usedGemini = true, providerLabel = "EngBetter AI")
                    }
                } else {
                    cloudAttemptedAndFailed = true
                    Log.w(TAG, "AWS cloud vision failed: ${cloudRes.exceptionOrNull()?.message}")
                }
            }

            // Priority 2: Custom local Gemini / OpenRouter / 9Router config (if configured).
            val hasGemini = GeminiVisionScanner.hasApiKey(context)
            if (hasGemini) {
                val providerName = GeminiVisionScanner.getProviderName(context)
                val geminiRes = GeminiVisionScanner.scanBitmap(context, bitmap, mode)
                if (geminiRes.isSuccess) {
                    val items = geminiRes.getOrNull().orEmpty()
                    if (items.isNotEmpty()) {
                        val needsEnrich = items.any { it.definition.isBlank() }
                        val finalItems = if (needsEnrich) enrichCandidates(items) else items
                        return ScanOutcome(finalItems, usedGemini = true, providerLabel = providerName)
                    }
                } else {
                    val reason = geminiRes.exceptionOrNull()?.message ?: "Lỗi kết nối"
                    fallbackNotice = "$providerName tạm gián đoạn ($reason), đã chuyển sang quét trên thiết bị."
                }
            }

            // Priority 3: On-device ML Kit OCR + MediaPipe Object/ImageNet fallback.
            val rawCandidates = when (mode) {
                ScanMode.OCR -> runOcrSafe(bitmap)
                ScanMode.OBJECT -> withContext(Dispatchers.Default) {
                    runObjectScan(context, bitmap)
                }
                ScanMode.AUTO -> {
                    val ocrResults = runOcrSafe(bitmap)
                    val hasPairedDefs = ocrResults.any { it.definition.isNotBlank() }
                    if (hasPairedDefs || ocrResults.size >= 2) {
                        ocrResults
                    } else {
                        val objectResults = withContext(Dispatchers.Default) {
                            runObjectScan(context, bitmap)
                        }
                        if (objectResults.isNotEmpty()) objectResults else ocrResults
                    }
                }
            }
            if (rawCandidates.isEmpty()) {
                val emptyNotice = if (cloudAttemptedAndFailed) {
                    "Kết nối AI tạm gián đoạn và chưa tìm thấy chữ/vật thể rõ nét trong ảnh."
                } else {
                    fallbackNotice
                }
                return ScanOutcome(
                    candidates = emptyList(),
                    usedGemini = false,
                    fallbackNotice = emptyNotice,
                    providerLabel = "Quét trên thiết bị"
                )
            }
            return ScanOutcome(
                candidates = enrichCandidates(rawCandidates),
                usedGemini = false,
                fallbackNotice = fallbackNotice,
                providerLabel = "Quét trên thiết bị"
            )
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun scanViaAwsCloud(
        context: Context,
        bitmap: Bitmap,
        mode: ScanMode
    ): Result<List<ScannedVocabCandidate>> {
        val idToken = CloudExerciseEnricher.getFreshIdToken(context)
            ?: return Result.failure(IllegalStateException("Chưa có phiên đăng nhập hợp lệ"))

        val maxDim = if (mode == ScanMode.OBJECT) 768 else 1024
        val imageBase64 = withContext(Dispatchers.Default) {
            val scaled = scaleDownIfNeeded(bitmap, maxDim)
            try {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        }

        val cloudApi = CloudApi()
        val response = withTimeoutOrNull(30_000L) {
            suspendCancellableCoroutine<Result<JSONObject>> { cont ->
                val call = cloudApi.scanVision(
                    idToken,
                    imageBase64,
                    "image/jpeg",
                    mode.name,
                    object : CloudApi.JsonCallback {
                        override fun onSuccess(body: JSONObject) {
                            if (cont.isActive) cont.resume(Result.success(body))
                        }

                        override fun onError(code: Int, message: String) {
                            if (cont.isActive) cont.resume(Result.failure(RuntimeException("HTTP $code: $message")))
                        }
                    }
                )
                cont.invokeOnCancellation { call?.cancel() }
            }
        } ?: return Result.failure(RuntimeException("Hết thời gian chờ máy chủ AI"))

        return response.mapCatching { json ->
            val itemsArr = json.optJSONArray("items") ?: return@mapCatching emptyList()
            val out = mutableListOf<ScannedVocabCandidate>()
            val sourceTag = if (mode == ScanMode.OBJECT) "OBJECT" else "OCR"
            for (i in 0 until itemsArr.length()) {
                val obj = itemsArr.optJSONObject(i) ?: continue
                val term = obj.optString("term", "").trim()
                if (term.length < 2) continue
                out.add(
                    ScannedVocabCandidate(
                        term = term,
                        definition = obj.optString("definition", "").trim(),
                        phonetic = obj.optString("phonetic", "").trim(),
                        wordType = obj.optString("wordType", "").trim(),
                        source = sourceTag
                    )
                )
            }
            out
        }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxDim || longest <= 0) return bitmap
        val ratio = maxDim.toFloat() / longest.toFloat()
        val w = max(1, (bitmap.width * ratio).toInt())
        val h = max(1, (bitmap.height * ratio).toInt())
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    private suspend fun runOcrSafe(bitmap: Bitmap): List<ScannedVocabCandidate> = try {
        runOcr(bitmap)
    } catch (t: Throwable) {
        Log.w(TAG, "On-device OCR failed", t)
        emptyList()
    }

    private suspend fun runOcr(bitmap: Bitmap): List<ScannedVocabCandidate> {
        val image = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val visionText = recognizer.process(image).awaitResult()
        val lines = mutableListOf<OcrLineBox>()
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox ?: continue
                lines.add(
                    OcrLineBox(
                        text = line.text,
                        left = box.left,
                        top = box.top,
                        right = box.right,
                        bottom = box.bottom
                    )
                )
            }
        }
        return parseOcrLines(lines)
    }

    private fun runObjectScan(context: Context, bitmap: Bitmap): List<ScannedVocabCandidate> {
        val collected = mutableListOf<Pair<String, Float>>()
        val fullMpImage = try {
            BitmapImageBuilder(bitmap).build()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to build MediaPipe image", t)
            return emptyList()
        }
        val detectedBoxes = mutableListOf<android.graphics.RectF>()

        // Step 1: EfficientDet-Lite2 Object Detector (80 COCO classes + bounding boxes)
        try {
            val detectorOptions = ObjectDetector.ObjectDetectorOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath(DETECTOR_MODEL).build())
                .setRunningMode(RunningMode.IMAGE)
                .setScoreThreshold(0.35f)
                .setMaxResults(8)
                .build()
            val detector = ObjectDetector.createFromOptions(context, detectorOptions)
            try {
                val detectionResult = detector.detect(fullMpImage)
                for (det in detectionResult.detections()) {
                    val box = det.boundingBox()
                    if (box.width() >= 48f && box.height() >= 48f && detectedBoxes.size < 4) {
                        detectedBoxes.add(box)
                    }
                    for (cat in det.categories()) {
                        val name = cat.categoryName()
                        if (!name.isNullOrBlank() && name != "???") {
                            collected.add(name to cat.score())
                        }
                    }
                }
            } finally {
                detector.close()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "ObjectDetector failed", t)
        }

        // Step 2: EfficientNet-Lite2 Image Classifier (1000 ImageNet classes on full image + crops)
        try {
            val classifierOptions = ImageClassifier.ImageClassifierOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath(CLASSIFIER_MODEL).build())
                .setRunningMode(RunningMode.IMAGE)
                .setScoreThreshold(0.25f)
                .setMaxResults(5)
                .build()
            val classifier = ImageClassifier.createFromOptions(context, classifierOptions)
            try {
                val fullResult = classifier.classify(fullMpImage)
                for (classification in fullResult.classificationResult().classifications()) {
                    for (cat in classification.categories()) {
                        val name = cat.categoryName()
                        if (!name.isNullOrBlank()) {
                            collected.add(name to cat.score())
                        }
                    }
                }

                for (box in detectedBoxes) {
                    val padX = (box.width() * 0.1f).toInt()
                    val padY = (box.height() * 0.1f).toInt()
                    val left = max(0, box.left.toInt() - padX)
                    val top = max(0, box.top.toInt() - padY)
                    val right = min(bitmap.width, box.right.toInt() + padX)
                    val bottom = min(bitmap.height, box.bottom.toInt() + padY)
                    val cropW = right - left
                    val cropH = bottom - top
                    if (cropW >= 48 && cropH >= 48) {
                        val cropBitmap = Bitmap.createBitmap(bitmap, left, top, cropW, cropH)
                        try {
                            val cropMp = BitmapImageBuilder(cropBitmap).build()
                            val cropResult = classifier.classify(cropMp)
                            for (classification in cropResult.classificationResult().classifications()) {
                                for (cat in classification.categories()) {
                                    val name = cat.categoryName()
                                    if (!name.isNullOrBlank()) {
                                        collected.add(name to cat.score())
                                    }
                                }
                            }
                        } finally {
                            cropBitmap.recycle()
                        }
                    }
                }
            } finally {
                classifier.close()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "ImageClassifier failed", t)
        }

        return filterObjectLabels(collected, minConfidence = 0.25f).map { (label, conf) ->
            ScannedVocabCandidate(
                term = label,
                definition = "",
                wordType = "noun",
                confidence = conf,
                source = "OBJECT"
            )
        }
    }

    private suspend fun enrichCandidates(
        candidates: List<ScannedVocabCandidate>
    ): List<ScannedVocabCandidate> = coroutineScope {
        val toEnrich = candidates.take(15)
        val remainder = candidates.drop(15)
        val enriched = toEnrich.map { candidate ->
            async(Dispatchers.IO) {
                val suggestion = withTimeoutOrNull(4500L) {
                    EnglishDictionaryHelper.lookupSuspend(candidate.term)
                }
                if (suggestion != null) {
                    candidate.copy(
                        definition = candidate.definition.ifBlank {
                            suggestion.definitions.firstOrNull().orEmpty()
                        },
                        phonetic = candidate.phonetic.ifBlank {
                            suggestion.phonetic.orEmpty()
                        },
                        wordType = candidate.wordType.ifBlank {
                            suggestion.wordType.orEmpty()
                        }
                    )
                } else {
                    candidate
                }
            }
        }.awaitAll()
        enriched + remainder
    }

    private fun decodeOrientedBitmap(context: Context, uri: Uri, maxDim: Int = 1280): Bitmap {
        val resolver = context.contentResolver

        val orientation = try {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: throw IllegalArgumentException("Không thể đọc ảnh từ thiết bị")

        val rotationDegrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val oriented = if (rotationDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated !== decoded) decoded.recycle()
            rotated
        } else {
            decoded
        }

        if (oriented.config == Bitmap.Config.ARGB_8888) return oriented
        val argb = oriented.copy(Bitmap.Config.ARGB_8888, false)
        oriented.recycle()
        return argb
    }

    private suspend fun <T> Task<T>.awaitResult(): T =
        suspendCancellableCoroutine { cont ->
            addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result)
            }
            addOnFailureListener { e ->
                if (cont.isActive) cont.resumeWithException(e)
            }
        }
}

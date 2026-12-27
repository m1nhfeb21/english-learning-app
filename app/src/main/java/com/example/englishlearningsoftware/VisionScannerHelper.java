package com.example.englishlearningsoftware;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.util.Base64;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.label.ImageLabel;
import com.google.mlkit.vision.label.ImageLabeler;
import com.google.mlkit.vision.label.ImageLabeling;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Multimodal Vision Scanner supporting:
 * 1. Cloud AI Vision (OpenRouter / Google Gemini / Custom OpenAI-compatible endpoint) when an API key is configured.
 * 2. Offline ML Kit Object Labeling + ML Kit OCR Text Recognition with automatic English->Vietnamese translation.
 */
public class VisionScannerHelper {

    public enum ScanMode {
        AUTO,
        OBJECT,
        OCR
    }

    public static class ScannedCandidate {
        public final String term;
        public final String definition;
        public final String wordType;
        public final String phonetic;
        public final String source;

        public ScannedCandidate(String term, String definition, String wordType, String phonetic, String source) {
            this.term = term;
            this.definition = definition;
            this.wordType = wordType;
            this.phonetic = phonetic;
            this.source = source;
        }
    }

    public static class ScanResult {
        public final List<ScannedCandidate> candidates;
        public final String providerLabel;
        public final String notice;

        public ScanResult(List<ScannedCandidate> candidates, String providerLabel, String notice) {
            this.candidates = candidates;
            this.providerLabel = providerLabel;
            this.notice = notice;
        }
    }

    public interface ScanCallback {
        void onComplete(ScanResult result);
    }

    private static final String PREFS_NAME = "vision_scanner_prefs";
    private static final String KEY_API = "ai_api_key";
    private static final String KEY_BASE_URL = "ai_base_url";
    private static final String KEY_MODEL = "ai_model";

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build();

    public static String getApiKey(Context context) {
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_API, "").trim();
    }

    public static void saveAiConfig(Context context, String apiKey, String baseUrl, String model) {
        SharedPreferences.Editor ed = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit();
        ed.putString(KEY_API, apiKey == null ? "" : apiKey.trim());
        ed.putString(KEY_BASE_URL, baseUrl == null ? "" : baseUrl.trim());
        ed.putString(KEY_MODEL, model == null ? "" : model.trim());
        ed.apply();
    }

    public static String getCustomBaseUrl(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_BASE_URL, "").trim();
    }

    public static String getCustomModel(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_MODEL, "").trim();
    }

    public static void scanBitmap(Context context, Bitmap bitmap, ScanMode mode, ScanCallback callback) {
        EXECUTOR.execute(() -> {
            String apiKey = getApiKey(context);
            String customUrl = getCustomBaseUrl(context);
            String customModel = getCustomModel(context);
            String notice = null;

            if (!apiKey.isEmpty() || !customUrl.isEmpty()) {
                try {
                    List<ScannedCandidate> aiList = callCloudVisionAi(bitmap, mode, apiKey, customUrl, customModel);
                    if (!aiList.isEmpty()) {
                        callback.onComplete(new ScanResult(aiList, "AI Vision", null));
                        return;
                    }
                } catch (Exception e) {
                    notice = "AI Vision không phản hồi (" + e.getMessage() + "), chuyển sang ML Kit Offline.";
                }
            }

            List<ScannedCandidate> offline = runOfflineMlKit(bitmap, mode);
            callback.onComplete(new ScanResult(offline, "ML Kit Offline", notice));
        });
    }

    private static List<ScannedCandidate> callCloudVisionAi(
            Bitmap bitmap, ScanMode mode, String apiKey, String customUrl, String customModel) throws Exception {
        Bitmap scaled = scaleBitmap(bitmap, 1024);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos);
        String base64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);

        String prompt = buildPrompt(mode);
        String jsonText;

        if (!customUrl.isEmpty()) {
            String endpoint = customUrl.endsWith("/chat/completions")
                    ? customUrl
                    : (customUrl.replaceAll("/+$", "") + "/chat/completions");
            String model = customModel.isEmpty() ? "gpt-4o-mini" : customModel;
            jsonText = callOpenAiCompatible(endpoint, apiKey, model, base64, prompt);
        } else if (apiKey.startsWith("sk-or-")) {
            String model = customModel.isEmpty() ? "openrouter/free" : customModel;
            jsonText = callOpenAiCompatible("https://openrouter.ai/api/v1/chat/completions", apiKey, model, base64, prompt);
        } else if (apiKey.startsWith("AIza")) {
            String model = customModel.isEmpty() ? "gemini-2.5-flash" : customModel;
            jsonText = callGemini(apiKey, model, base64, prompt);
        } else {
            String model = customModel.isEmpty() ? "gpt-4o-mini" : customModel;
            jsonText = callOpenAiCompatible("https://api.openai.com/v1/chat/completions", apiKey, model, base64, prompt);
        }

        return parseAiCandidates(jsonText);
    }

    private static String callOpenAiCompatible(
            String endpoint, String apiKey, String model, String base64Jpeg, String prompt) throws Exception {
        JSONObject imageUrl = new JSONObject();
        imageUrl.put("url", "data:image/jpeg;base64," + base64Jpeg);

        JSONArray content = new JSONArray();
        content.put(new JSONObject().put("type", "text").put("text", prompt));
        content.put(new JSONObject().put("type", "image_url").put("image_url", imageUrl));

        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "user").put("content", content));

        JSONObject payload = new JSONObject();
        payload.put("model", model);
        payload.put("messages", messages);
        payload.put("temperature", 0.2);

        Request.Builder rb = new Request.Builder()
                .url(endpoint)
                .post(RequestBody.create(payload.toString(), MediaType.get("application/json")));
        if (!apiKey.isEmpty()) {
            rb.addHeader("Authorization", "Bearer " + apiKey);
        }

        try (Response resp = HTTP.newCall(rb.build()).execute()) {
            String body = resp.body() != null ? resp.body().string() : "";
            if (!resp.isSuccessful()) {
                throw new IllegalStateException("HTTP " + resp.code());
            }
            JSONObject obj = new JSONObject(body);
            return obj.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content");
        }
    }

    private static String callGemini(String apiKey, String model, String base64Jpeg, String prompt) throws Exception {
        JSONObject inlineData = new JSONObject()
                .put("mime_type", "image/jpeg")
                .put("data", base64Jpeg);
        JSONArray parts = new JSONArray()
                .put(new JSONObject().put("text", prompt))
                .put(new JSONObject().put("inline_data", inlineData));
        JSONObject payload = new JSONObject()
                .put("contents", new JSONArray().put(new JSONObject().put("parts", parts)));

        String url = "https://generativelanguage.googleapis.com/v1beta/models/"
                + model + ":generateContent?key=" + apiKey;
        Request req = new Request.Builder()
                .url(url)
                .post(RequestBody.create(payload.toString(), MediaType.get("application/json")))
                .build();

        try (Response resp = HTTP.newCall(req).execute()) {
            String body = resp.body() != null ? resp.body().string() : "";
            if (!resp.isSuccessful()) {
                throw new IllegalStateException("HTTP " + resp.code());
            }
            JSONObject obj = new JSONObject(body);
            return obj.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text");
        }
    }

    private static String buildPrompt(ScanMode mode) {
        String focus = mode == ScanMode.OCR
                ? "Read the English text/words visible in the image."
                : (mode == ScanMode.OBJECT
                ? "Identify the main physical objects visible in the image."
                : "Identify key objects or English words visible in the image.");
        return focus + " Return ONLY a JSON array of up to 5 objects, each with fields: "
                + "\"term\" (English word or short phrase), \"definition\" (concise Vietnamese meaning), "
                + "\"wordType\" (Noun/Verb/Adjective/Phrase), \"phonetic\" (IPA if known).";
    }

    private static List<ScannedCandidate> parseAiCandidates(String rawText) {
        List<ScannedCandidate> list = new ArrayList<>();
        if (rawText == null) return list;
        int start = rawText.indexOf('[');
        int end = rawText.lastIndexOf(']');
        if (start < 0 || end <= start) return list;
        try {
            JSONArray arr = new JSONArray(rawText.substring(start, end + 1));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String term = o.optString("term", "").trim();
                String def = o.optString("definition", "").trim();
                String type = o.optString("wordType", "Noun").trim();
                String phonetic = o.optString("phonetic", "").trim();
                if (!term.isEmpty()) {
                    list.add(new ScannedCandidate(term, def, type, phonetic, "AI Vision"));
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    private static List<ScannedCandidate> runOfflineMlKit(Bitmap bitmap, ScanMode mode) {
        InputImage image = InputImage.fromBitmap(bitmap, 0);
        Set<String> terms = new LinkedHashSet<>();

        if (mode != ScanMode.OBJECT) {
            TextRecognizer recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<Text> textRef = new AtomicReference<>();
            recognizer.process(image)
                    .addOnSuccessListener(textRef::set)
                    .addOnCompleteListener(t -> latch.countDown());
            try {
                latch.await(6, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
            recognizer.close();
            Text text = textRef.get();
            if (text != null) {
                for (Text.TextBlock block : text.getTextBlocks()) {
                    for (Text.Line line : block.getLines()) {
                        String cleaned = line.getText().replaceAll("[^A-Za-z\\s-]", " ").trim();
                        if (cleaned.length() >= 2 && cleaned.length() <= 32) {
                            terms.add(cleaned);
                            if (terms.size() >= 4) break;
                        }
                    }
                    if (terms.size() >= 4) break;
                }
            }
        }

        if (mode != ScanMode.OCR && terms.size() < 5) {
            ImageLabeler labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS);
            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<List<ImageLabel>> labelsRef = new AtomicReference<>();
            labeler.process(image)
                    .addOnSuccessListener(labelsRef::set)
                    .addOnCompleteListener(t -> latch.countDown());
            try {
                latch.await(6, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
            labeler.close();
            List<ImageLabel> labels = labelsRef.get();
            if (labels != null) {
                for (ImageLabel label : labels) {
                    if (label.getConfidence() >= 0.55f) {
                        terms.add(label.getText());
                        if (terms.size() >= 5) break;
                    }
                }
            }
        }

        List<ScannedCandidate> results = new ArrayList<>();
        for (String term : terms) {
            String vi = DictionaryLookupHelper.fetchVietnameseTranslation(term);
            results.add(new ScannedCandidate(
                    term,
                    vi.isEmpty() ? "(Chưa dịch được — nhấn để sửa)" : vi,
                    mode == ScanMode.OCR ? "OCR" : "Object",
                    "",
                    "ML Kit"));
        }
        return results;
    }

    private static Bitmap scaleBitmap(Bitmap src, int maxDim) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= maxDim && h <= maxDim) return src;
        float ratio = Math.min((float) maxDim / w, (float) maxDim / h);
        return Bitmap.createScaledBitmap(src, Math.round(w * ratio), Math.round(h * ratio), true);
    }
}

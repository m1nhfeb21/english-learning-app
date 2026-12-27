package com.example.englishlearningsoftware;

import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Lightweight English-Vietnamese dictionary & translation helper backed by
 * Google Translate public endpoint + Free Dictionary API with LRU caching.
 */
public class DictionaryLookupHelper {

    public static class WordSuggestion {
        public final String term;
        public final String meaning;
        public final String wordType;
        public final String phonetic;
        public final String example;

        public WordSuggestion(String term, String meaning, String wordType, String phonetic, String example) {
            this.term = term;
            this.meaning = meaning;
            this.wordType = wordType;
            this.phonetic = phonetic;
            this.example = example;
        }
    }

    public interface LookupCallback {
        void onResult(WordSuggestion suggestion);
    }

    private static final LruCache<String, WordSuggestion> CACHE = new LruCache<>(200);
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build();

    public static void lookup(String rawQuery, LookupCallback callback) {
        if (rawQuery == null || rawQuery.trim().isEmpty()) {
            MAIN_HANDLER.post(() -> callback.onResult(null));
            return;
        }
        String clean = rawQuery.trim();
        String key = clean.toLowerCase();
        WordSuggestion cached = CACHE.get(key);
        if (cached != null) {
            MAIN_HANDLER.post(() -> callback.onResult(cached));
            return;
        }

        EXECUTOR.execute(() -> {
            String meaning = fetchVietnameseTranslation(clean);
            String wordType = "";
            String phonetic = "";
            String example = "";

            try {
                String encoded = URLEncoder.encode(clean, StandardCharsets.UTF_8.name());
                Request req = new Request.Builder()
                        .url("https://api.dictionaryapi.dev/api/v2/entries/en/" + encoded)
                        .build();
                try (Response resp = CLIENT.newCall(req).execute()) {
                    if (resp.isSuccessful() && resp.body() != null) {
                        JSONArray arr = new JSONArray(resp.body().string());
                        if (arr.length() > 0) {
                            JSONObject entry = arr.getJSONObject(0);
                            phonetic = entry.optString("phonetic", "");
                            JSONArray meanings = entry.optJSONArray("meanings");
                            if (meanings != null && meanings.length() > 0) {
                                JSONObject firstMeaning = meanings.getJSONObject(0);
                                wordType = capitalize(firstMeaning.optString("partOfSpeech", ""));
                                JSONArray defs = firstMeaning.optJSONArray("definitions");
                                if (defs != null && defs.length() > 0) {
                                    example = defs.getJSONObject(0).optString("example", "");
                                }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }

            if (meaning.isEmpty() && wordType.isEmpty()) {
                MAIN_HANDLER.post(() -> callback.onResult(null));
                return;
            }

            WordSuggestion result = new WordSuggestion(clean, meaning, wordType, phonetic, example);
            CACHE.put(key, result);
            MAIN_HANDLER.post(() -> callback.onResult(result));
        });
    }

    public static String fetchVietnameseTranslation(String text) {
        try {
            String encoded = URLEncoder.encode(text, StandardCharsets.UTF_8.name());
            String url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=vi&dt=t&q=" + encoded;
            Request req = new Request.Builder().url(url).build();
            try (Response resp = CLIENT.newCall(req).execute()) {
                if (resp.isSuccessful() && resp.body() != null) {
                    JSONArray root = new JSONArray(resp.body().string());
                    JSONArray sentences = root.optJSONArray(0);
                    if (sentences != null && sentences.length() > 0) {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < sentences.length(); i++) {
                            JSONArray part = sentences.optJSONArray(i);
                            if (part != null && part.length() > 0) {
                                sb.append(part.optString(0, ""));
                            }
                        }
                        return sb.toString().trim();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return "";
        return s.substring(0, 1).toUpperCase() + s.substring(1);
    }
}

package com.example.englishlearningsoftware;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class FlashcardDbHelper extends SQLiteOpenHelper {

    private static final String DATABASE_NAME = "flashcards.db";
    private static final int DATABASE_VERSION = 3;

    public static final String TABLE_FLASHCARDS = "flashcards";
    public static final String KEY_ID = "_id";
    public static final String KEY_WORD = "word";
    public static final String KEY_TYPE = "type";
    public static final String KEY_MEANING = "meaning";
    public static final String KEY_EXAMPLE = "example";
    public static final String KEY_CLOUD_ID = "cloud_id";
    public static final String KEY_DECK_NAME = "deck_name";

    public static final String TABLE_CUSTOM_DECKS = "custom_decks";
    public static final String TABLE_STUDY_SESSIONS = "study_sessions";
    public static final String TABLE_WORD_STATS = "word_stats";

    public static class StudySessionRecord {
        public final long id;
        public final String mode;
        public final String deckName;
        public final int totalItems;
        public final int correctItems;
        public final int durationSec;
        public final long createdAtMs;

        public StudySessionRecord(long id, String mode, String deckName,
                                  int totalItems, int correctItems, int durationSec, long createdAtMs) {
            this.id = id;
            this.mode = mode;
            this.deckName = deckName;
            this.totalItems = totalItems;
            this.correctItems = correctItems;
            this.durationSec = durationSec;
            this.createdAtMs = createdAtMs;
        }
    }

    public static class WordStatRecord {
        public final String word;
        public final int attempts;
        public final int missed;
        public final long avgTimeMs;

        public WordStatRecord(String word, int attempts, int missed, long avgTimeMs) {
            this.word = word;
            this.attempts = attempts;
            this.missed = missed;
            this.avgTimeMs = avgTimeMs;
        }
    }

    public static class LocalAnalyticsSummary {
        public final int totalSessions;
        public final int totalReviews;
        public final double accuracyPercent;
        public final int avgDecisionMs;

        public LocalAnalyticsSummary(int totalSessions, int totalReviews,
                                     double accuracyPercent, int avgDecisionMs) {
            this.totalSessions = totalSessions;
            this.totalReviews = totalReviews;
            this.accuracyPercent = accuracyPercent;
            this.avgDecisionMs = avgDecisionMs;
        }
    }

    public FlashcardDbHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        String CREATE_TABLE = "CREATE TABLE " + TABLE_FLASHCARDS + " ("
                + KEY_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + KEY_WORD + " TEXT NOT NULL, "
                + KEY_TYPE + " TEXT, "
                + KEY_MEANING + " TEXT NOT NULL, "
                + KEY_EXAMPLE + " TEXT, "
                + KEY_CLOUD_ID + " TEXT, "
                + KEY_DECK_NAME + " TEXT DEFAULT 'General'"
                + ");";
        db.execSQL(CREATE_TABLE);
        createV3Tables(db);

        chenTuBanDau(db, "Vocabulary", "Noun", "Từ vựng", "Expanding your vocabulary is essential for learning English.");
        chenTuBanDau(db, "Resilience", "Noun", "Sự kiên cường, khả năng phục hồi", "She showed great resilience in overcoming challenges.");
        chenTuBanDau(db, "Diligent", "Adjective", "Chăm chỉ, siêng năng", "Diligent students usually achieve good results.");
        chenTuBanDau(db, "Fluency", "Noun", "Sự trôi chảy, lưu loát", "He speaks English with native fluency.");
        chenTuBanDau(db, "Ponder", "Verb", "Suy ngẫm, trầm ngâm", "Take time to ponder before answering difficult questions.");
    }

    private void createV3Tables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_CUSTOM_DECKS + " ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "name TEXT UNIQUE NOT NULL"
                + ");");
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_STUDY_SESSIONS + " ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "mode TEXT NOT NULL, "
                + "deck_name TEXT, "
                + "total_items INTEGER NOT NULL, "
                + "correct_items INTEGER NOT NULL, "
                + "duration_sec INTEGER NOT NULL, "
                + "created_at INTEGER NOT NULL"
                + ");");
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_WORD_STATS + " ("
                + "word TEXT PRIMARY KEY, "
                + "attempts INTEGER NOT NULL, "
                + "missed INTEGER NOT NULL, "
                + "total_time_ms INTEGER NOT NULL"
                + ");");
    }

    private void chenTuBanDau(SQLiteDatabase db, String word, String type, String meaning, String example) {
        ContentValues values = new ContentValues();
        values.put(KEY_WORD, word);
        values.put(KEY_TYPE, type);
        values.put(KEY_MEANING, meaning);
        values.put(KEY_EXAMPLE, example);
        values.put(KEY_DECK_NAME, "General");
        db.insert(TABLE_FLASHCARDS, null, values);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE " + TABLE_FLASHCARDS + " ADD COLUMN " + KEY_CLOUD_ID + " TEXT;");
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE " + TABLE_FLASHCARDS + " ADD COLUMN " + KEY_DECK_NAME + " TEXT DEFAULT 'General';");
            createV3Tables(db);
        }
    }

    public long addFlashcard(Flashcard card) {
        SQLiteDatabase db = this.getWritableDatabase();

        ContentValues values = new ContentValues();
        values.put(KEY_WORD, card.getWord());
        values.put(KEY_TYPE, card.getType());
        values.put(KEY_MEANING, card.getMeaning());
        values.put(KEY_EXAMPLE, card.getExample());
        values.put(KEY_CLOUD_ID, card.getCloudId());
        values.put(KEY_DECK_NAME, card.getDeckName());

        long id = db.insert(TABLE_FLASHCARDS, null, values);
        db.close();
        return id;
    }

    public void updateCloudId(int localId, String cloudId) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(KEY_CLOUD_ID, cloudId);
        db.update(TABLE_FLASHCARDS, values, KEY_ID + " = ?", new String[]{String.valueOf(localId)});
        db.close();
    }

    public void replaceAllFromCloud(List<Flashcard> cards) {
        SQLiteDatabase db = this.getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(TABLE_FLASHCARDS, null, null);
            for (int i = cards.size() - 1; i >= 0; i--) {
                Flashcard card = cards.get(i);
                ContentValues values = new ContentValues();
                values.put(KEY_WORD, card.getWord());
                values.put(KEY_TYPE, card.getType());
                values.put(KEY_MEANING, card.getMeaning());
                values.put(KEY_EXAMPLE, card.getExample());
                values.put(KEY_CLOUD_ID, card.getCloudId());
                values.put(KEY_DECK_NAME, card.getDeckName());
                db.insert(TABLE_FLASHCARDS, null, values);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
            db.close();
        }
    }

    public List<Flashcard> getAllFlashcards() {
        return getFlashcardsByDeck(null);
    }

    public List<Flashcard> getFlashcardsByDeck(String deckName) {
        List<Flashcard> list = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();

        Cursor cursor;
        if (deckName == null || deckName.trim().isEmpty()) {
            cursor = db.rawQuery("SELECT * FROM " + TABLE_FLASHCARDS + " ORDER BY " + KEY_ID + " DESC", null);
        } else {
            cursor = db.rawQuery("SELECT * FROM " + TABLE_FLASHCARDS
                    + " WHERE COALESCE(" + KEY_DECK_NAME + ", 'General') = ? ORDER BY " + KEY_ID + " DESC",
                    new String[]{deckName.trim()});
        }

        if (cursor != null && cursor.moveToFirst()) {
            do {
                int idIndex = cursor.getColumnIndex(KEY_ID);
                int wordIndex = cursor.getColumnIndex(KEY_WORD);
                int typeIndex = cursor.getColumnIndex(KEY_TYPE);
                int meaningIndex = cursor.getColumnIndex(KEY_MEANING);
                int exampleIndex = cursor.getColumnIndex(KEY_EXAMPLE);
                int cloudIdIndex = cursor.getColumnIndex(KEY_CLOUD_ID);
                int deckIndex = cursor.getColumnIndex(KEY_DECK_NAME);

                int id = cursor.getInt(idIndex);
                String word = cursor.getString(wordIndex);
                String type = cursor.getString(typeIndex);
                String meaning = cursor.getString(meaningIndex);
                String example = cursor.getString(exampleIndex);

                Flashcard card = new Flashcard(id, word, type, meaning, example);
                if (cloudIdIndex >= 0) {
                    card.setCloudId(cursor.getString(cloudIdIndex));
                }
                if (deckIndex >= 0) {
                    card.setDeckName(cursor.getString(deckIndex));
                }
                list.add(card);
            } while (cursor.moveToNext());
            cursor.close();
        }

        db.close();
        return list;
    }

    public void createCustomDeck(String name) {
        if (name == null || name.trim().isEmpty()) return;
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("name", name.trim());
        db.insertWithOnConflict(TABLE_CUSTOM_DECKS, null, values, SQLiteDatabase.CONFLICT_IGNORE);
        db.close();
    }

    public List<String> getAllDeckNames() {
        Set<String> decks = new LinkedHashSet<>();
        decks.add("General");
        decks.add("Scanned");

        SQLiteDatabase db = this.getReadableDatabase();
        Cursor c1 = db.rawQuery("SELECT name FROM " + TABLE_CUSTOM_DECKS + " ORDER BY _id ASC", null);
        if (c1 != null) {
            while (c1.moveToNext()) {
                String n = c1.getString(0);
                if (n != null && !n.trim().isEmpty()) decks.add(n.trim());
            }
            c1.close();
        }
        Cursor c2 = db.rawQuery("SELECT DISTINCT " + KEY_DECK_NAME + " FROM " + TABLE_FLASHCARDS, null);
        if (c2 != null) {
            while (c2.moveToNext()) {
                String n = c2.getString(0);
                if (n != null && !n.trim().isEmpty()) decks.add(n.trim());
            }
            c2.close();
        }
        db.close();
        return new ArrayList<>(decks);
    }

    public boolean deleteFlashcard(int id) {
        SQLiteDatabase db = this.getWritableDatabase();
        int rowsDeleted = db.delete(TABLE_FLASHCARDS, KEY_ID + " = ?", new String[]{String.valueOf(id)});
        db.close();
        return rowsDeleted > 0;
    }

    public void recordStudySession(String mode, String deckName, int totalItems, int correctItems, int durationSec) {
        if (totalItems <= 0) return;
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("mode", mode == null ? "FLASHCARD" : mode);
        values.put("deck_name", deckName == null ? "General" : deckName);
        values.put("total_items", totalItems);
        values.put("correct_items", Math.max(0, Math.min(correctItems, totalItems)));
        values.put("duration_sec", Math.max(1, durationSec));
        values.put("created_at", System.currentTimeMillis());
        db.insert(TABLE_STUDY_SESSIONS, null, values);
        db.close();
    }

    public List<StudySessionRecord> getRecentStudySessions(int limit) {
        List<StudySessionRecord> list = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor c = db.rawQuery("SELECT _id, mode, deck_name, total_items, correct_items, duration_sec, created_at FROM "
                + TABLE_STUDY_SESSIONS + " ORDER BY created_at DESC LIMIT ?", new String[]{String.valueOf(limit)});
        if (c != null) {
            while (c.moveToNext()) {
                list.add(new StudySessionRecord(
                        c.getLong(0), c.getString(1), c.getString(2),
                        c.getInt(3), c.getInt(4), c.getInt(5), c.getLong(6)));
            }
            c.close();
        }
        db.close();
        return list;
    }

    public void recordWordReview(String word, boolean remembered, long decisionMs) {
        if (word == null || word.trim().isEmpty()) return;
        String cleanWord = word.trim();
        long clampedMs = Math.max(200L, Math.min(decisionMs, 60000L));
        SQLiteDatabase db = this.getWritableDatabase();
        Cursor c = db.rawQuery("SELECT attempts, missed, total_time_ms FROM " + TABLE_WORD_STATS + " WHERE word = ?",
                new String[]{cleanWord});
        int attempts = 0;
        int missed = 0;
        long totalTime = 0;
        if (c != null) {
            if (c.moveToFirst()) {
                attempts = c.getInt(0);
                missed = c.getInt(1);
                totalTime = c.getLong(2);
            }
            c.close();
        }
        ContentValues values = new ContentValues();
        values.put("word", cleanWord);
        values.put("attempts", attempts + 1);
        values.put("missed", missed + (remembered ? 0 : 1));
        values.put("total_time_ms", totalTime + clampedMs);
        db.insertWithOnConflict(TABLE_WORD_STATS, null, values, SQLiteDatabase.CONFLICT_REPLACE);
        db.close();
    }

    public List<WordStatRecord> getLocalMostMissedWords(int limit) {
        List<WordStatRecord> list = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor c = db.rawQuery("SELECT word, attempts, missed, total_time_ms FROM " + TABLE_WORD_STATS
                + " WHERE missed > 0 ORDER BY missed DESC, attempts DESC LIMIT ?", new String[]{String.valueOf(limit)});
        if (c != null) {
            while (c.moveToNext()) {
                int attempts = Math.max(1, c.getInt(1));
                list.add(new WordStatRecord(c.getString(0), c.getInt(1), c.getInt(2), c.getLong(3) / attempts));
            }
            c.close();
        }
        db.close();
        return list;
    }

    public List<WordStatRecord> getLocalSlowestWords(int limit) {
        List<WordStatRecord> list = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor c = db.rawQuery("SELECT word, attempts, missed, total_time_ms, (total_time_ms / MAX(attempts, 1)) AS avg_ms FROM "
                + TABLE_WORD_STATS + " ORDER BY avg_ms DESC LIMIT ?", new String[]{String.valueOf(limit)});
        if (c != null) {
            while (c.moveToNext()) {
                list.add(new WordStatRecord(c.getString(0), c.getInt(1), c.getInt(2), c.getLong(4)));
            }
            c.close();
        }
        db.close();
        return list;
    }

    public LocalAnalyticsSummary getLocalAnalyticsSummary() {
        SQLiteDatabase db = this.getReadableDatabase();
        int sessions = 0;
        int totalItems = 0;
        int correctItems = 0;
        Cursor c1 = db.rawQuery("SELECT COUNT(*), COALESCE(SUM(total_items), 0), COALESCE(SUM(correct_items), 0) FROM "
                + TABLE_STUDY_SESSIONS, null);
        if (c1 != null) {
            if (c1.moveToFirst()) {
                sessions = c1.getInt(0);
                totalItems = c1.getInt(1);
                correctItems = c1.getInt(2);
            }
            c1.close();
        }
        int reviews = 0;
        long totalMs = 0;
        Cursor c2 = db.rawQuery("SELECT COALESCE(SUM(attempts), 0), COALESCE(SUM(total_time_ms), 0) FROM "
                + TABLE_WORD_STATS, null);
        if (c2 != null) {
            if (c2.moveToFirst()) {
                reviews = c2.getInt(0);
                totalMs = c2.getLong(1);
            }
            c2.close();
        }
        db.close();
        double accuracy = totalItems > 0 ? (correctItems * 100.0 / totalItems) : 0.0;
        int avgMs = reviews > 0 ? (int) (totalMs / reviews) : 0;
        return new LocalAnalyticsSummary(sessions, Math.max(reviews, totalItems), accuracy, avgMs);
    }
}

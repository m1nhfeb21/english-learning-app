package com.example.englishlearningsoftware;

import android.content.Context;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Build;

import java.io.File;
import java.io.IOException;

/**
 * Records and replays short flashcard pronunciation clips locally on the device.
 */
public class FlashcardRecorder {

    public interface PlaybackCallback {
        void onComplete();
    }

    private final Context context;
    private MediaRecorder recorder;
    private MediaPlayer player;

    public FlashcardRecorder(Context context) {
        this.context = context.getApplicationContext();
    }

    public boolean isRecording() {
        return recorder != null;
    }

    public boolean isPlaying() {
        return player != null && player.isPlaying();
    }

    public File getRecordingFile(String wordKey) {
        File dir = new File(context.getFilesDir(), "recordings");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        String safe = (wordKey == null ? "card" : wordKey)
                .toLowerCase()
                .replaceAll("[^a-z0-9]+", "_");
        if (safe.isEmpty()) safe = "card";
        return new File(dir, safe + ".m4a");
    }

    public void start(File file) throws IOException {
        stopPlayback();
        MediaRecorder r = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                ? new MediaRecorder(context)
                : new MediaRecorder();
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setAudioEncodingBitRate(64000);
            r.setAudioSamplingRate(16000);
            r.setOutputFile(file.getAbsolutePath());
            r.prepare();
            r.start();
            recorder = r;
        } catch (Exception e) {
            r.release();
            if (file.exists()) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("Cannot start recording: " + e.getMessage(), e);
        }
    }

    public boolean stop() {
        MediaRecorder current = recorder;
        if (current == null) return false;
        recorder = null;
        try {
            current.stop();
            return true;
        } catch (RuntimeException e) {
            return false;
        } finally {
            current.reset();
            current.release();
        }
    }

    public void play(File file, PlaybackCallback onComplete) {
        stopPlayback();
        MediaPlayer p = new MediaPlayer();
        try {
            p.setDataSource(file.getAbsolutePath());
            p.setOnCompletionListener(mp -> {
                stopPlayback();
                if (onComplete != null) onComplete.onComplete();
            });
            p.setOnErrorListener((mp, what, extra) -> {
                stopPlayback();
                if (onComplete != null) onComplete.onComplete();
                return true;
            });
            p.prepare();
            p.start();
            player = p;
        } catch (Exception e) {
            p.release();
            if (onComplete != null) onComplete.onComplete();
        }
    }

    public void stopPlayback() {
        MediaPlayer p = player;
        player = null;
        if (p != null) {
            try {
                if (p.isPlaying()) p.stop();
            } catch (Exception ignored) {
            } finally {
                p.release();
            }
        }
    }

    public void release() {
        stop();
        stopPlayback();
    }
}

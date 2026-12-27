package com.example.englishlearningsoftware;

import android.Manifest;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.label.ImageLabel;
import com.google.mlkit.vision.label.ImageLabeler;
import com.google.mlkit.vision.label.ImageLabeling;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;

import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ScannerActivity extends AppCompatActivity {
    private static final int CAMERA_REQUEST = 100;

    private PreviewView cameraPreview;
    private TextView tvResult;
    private TextView tvScannedMeaning;
    private TextView tvScannerProvider;
    private Button btnModeAuto;
    private Button btnModeObject;
    private Button btnModeOcr;
    private Button btnCaptureScan;

    private ExecutorService cameraExecutor;
    private ImageLabeler labeler;
    private TextToSpeech tts;
    private boolean ttsReady;
    private VisionScannerHelper.ScanMode scanMode = VisionScannerHelper.ScanMode.AUTO;
    private boolean isDeepScanning = false;

    private String currentTerm = "";
    private String currentMeaning = "";
    private String currentWordType = "Noun";

    private final ActivityResultLauncher<String> pickImageLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), this::onGalleryImagePicked);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scanner);

        cameraPreview = findViewById(R.id.cameraPreview);
        tvResult = findViewById(R.id.tvResult);
        tvScannedMeaning = findViewById(R.id.tvScannedMeaning);
        tvScannerProvider = findViewById(R.id.tvScannerProvider);
        btnModeAuto = findViewById(R.id.btnModeAuto);
        btnModeObject = findViewById(R.id.btnModeObject);
        btnModeOcr = findViewById(R.id.btnModeOcr);
        btnCaptureScan = findViewById(R.id.btnCaptureScan);

        ImageButton btnClose = findViewById(R.id.btnCloseScanner);
        btnClose.setOnClickListener(view -> finish());

        cameraExecutor = Executors.newSingleThreadExecutor();
        labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS);
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(Locale.ENGLISH);
                ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED;
            }
        });

        btnModeAuto.setOnClickListener(v -> setScanMode(VisionScannerHelper.ScanMode.AUTO));
        btnModeObject.setOnClickListener(v -> setScanMode(VisionScannerHelper.ScanMode.OBJECT));
        btnModeOcr.setOnClickListener(v -> setScanMode(VisionScannerHelper.ScanMode.OCR));

        findViewById(R.id.btnAiSettings).setOnClickListener(v -> showAiSettingsDialog());
        findViewById(R.id.btnPickGallery).setOnClickListener(v -> pickImageLauncher.launch("image/*"));
        btnCaptureScan.setOnClickListener(v -> captureAndScan());

        findViewById(R.id.btnSpeakScanned).setOnClickListener(v -> {
            if (currentTerm.isEmpty()) {
                Toast.makeText(this, "Chưa có từ để phát âm", Toast.LENGTH_SHORT).show();
                return;
            }
            if (ttsReady && tts != null) {
                tts.speak(currentTerm, TextToSpeech.QUEUE_FLUSH, null, "scan_tts");
            }
        });

        findViewById(R.id.btnSaveScanned).setOnClickListener(v -> saveCurrentTermToFlashcard());

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.CAMERA},
                    CAMERA_REQUEST);
        }
    }

    private void setScanMode(VisionScannerHelper.ScanMode mode) {
        this.scanMode = mode;
        btnModeAuto.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                mode == VisionScannerHelper.ScanMode.AUTO ? Color.parseColor("#3B82F6") : Color.parseColor("#33FFFFFF")));
        btnModeObject.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                mode == VisionScannerHelper.ScanMode.OBJECT ? Color.parseColor("#3B82F6") : Color.parseColor("#33FFFFFF")));
        btnModeOcr.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                mode == VisionScannerHelper.ScanMode.OCR ? Color.parseColor("#3B82F6") : Color.parseColor("#33FFFFFF")));
    }

    private void captureAndScan() {
        Bitmap bmp = cameraPreview.getBitmap();
        if (bmp == null) {
            Toast.makeText(this, "Camera chưa sẵn sàng", Toast.LENGTH_SHORT).show();
            return;
        }
        runDeepScan(bmp);
    }

    private void onGalleryImagePicked(Uri uri) {
        if (uri == null) return;
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            Bitmap bmp = BitmapFactory.decodeStream(is);
            if (bmp != null) {
                runDeepScan(bmp);
            } else {
                Toast.makeText(this, "Không đọc được ảnh đã chọn", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Lỗi mở ảnh: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void runDeepScan(Bitmap bitmap) {
        isDeepScanning = true;
        btnCaptureScan.setEnabled(false);
        tvScannerProvider.setText("ĐANG PHÂN TÍCH...");
        tvResult.setText("Đang nhận diện và dịch nghĩa...");
        tvScannedMeaning.setVisibility(View.GONE);

        VisionScannerHelper.scanBitmap(this, bitmap, scanMode, result -> runOnUiThread(() -> {
            isDeepScanning = false;
            btnCaptureScan.setEnabled(true);
            if (isDestroyed() || isFinishing()) return;

            tvScannerProvider.setText(result.providerLabel.toUpperCase(Locale.US));
            if (result.notice != null && !result.notice.isEmpty()) {
                Toast.makeText(this, result.notice, Toast.LENGTH_SHORT).show();
            }

            if (result.candidates.isEmpty()) {
                tvResult.setText("Không tìm thấy từ hoặc vật thể rõ nét");
                tvScannedMeaning.setVisibility(View.GONE);
                return;
            }

            if (result.candidates.size() == 1) {
                applyCandidate(result.candidates.get(0));
            } else {
                applyCandidate(result.candidates.get(0));
                showCandidatePickerDialog(result.candidates);
            }
        }));
    }

    private void applyCandidate(VisionScannerHelper.ScannedCandidate candidate) {
        currentTerm = candidate.term;
        currentMeaning = candidate.definition;
        currentWordType = candidate.wordType.isEmpty() ? "Noun" : candidate.wordType;

        String title = candidate.term + (candidate.phonetic.isEmpty() ? "" : " " + candidate.phonetic);
        tvResult.setText(title);
        tvScannedMeaning.setText((candidate.wordType.isEmpty() ? "" : "[" + candidate.wordType + "] ") + candidate.definition);
        tvScannedMeaning.setVisibility(View.VISIBLE);
    }

    private void showCandidatePickerDialog(List<VisionScannerHelper.ScannedCandidate> list) {
        String[] items = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            VisionScannerHelper.ScannedCandidate c = list.get(i);
            items[i] = c.term + " — " + c.definition;
        }
        new AlertDialog.Builder(this)
                .setTitle("Chọn từ vựng quét được")
                .setItems(items, (dialog, which) -> applyCandidate(list.get(which)))
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void saveCurrentTermToFlashcard() {
        if (currentTerm.isEmpty()) {
            Toast.makeText(this, "Chưa có từ để lưu", Toast.LENGTH_SHORT).show();
            return;
        }
        String meaningToSave = currentMeaning.isEmpty() ? currentTerm : currentMeaning;
        FlashcardDbHelper db = new FlashcardDbHelper(this);
        Flashcard card = new Flashcard(currentTerm, currentWordType, meaningToSave, "Scanned via AI Camera");
        card.setDeckName("Scanned");
        long localId = db.addFlashcard(card);
        Toast.makeText(this, "Đã lưu \"" + currentTerm + "\" vào bộ thẻ Scanned", Toast.LENGTH_SHORT).show();

        boolean isCloud = !getIntent().getBooleanExtra(HomeActivity.EXTRA_PREVIEW, false)
                && SessionStore.isSignedIn(this);
        if (isCloud && localId > 0) {
            SessionStore.withFreshToken(this, idToken -> new CloudApi().createFlashcard(
                    idToken, currentTerm, currentWordType, meaningToSave, "Scanned via AI Camera",
                    new CloudApi.JsonCallback() {
                        @Override
                        public void onSuccess(org.json.JSONObject body) {
                            String cloudId = body.optString("id", "");
                            if (!cloudId.isEmpty()) {
                                db.updateCloudId((int) localId, cloudId);
                            }
                        }

                        @Override
                        public void onError(int code, String message) {
                        }
                    }));
        }
    }

    private void showAiSettingsDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);

        EditText etKey = new EditText(this);
        etKey.setHint("API Key (Gemini AIza... / OpenRouter sk-or-...)");
        etKey.setText(VisionScannerHelper.getApiKey(this));
        box.addView(etKey);

        EditText etUrl = new EditText(this);
        etUrl.setHint("Custom Base URL (tuỳ chọn)");
        etUrl.setText(VisionScannerHelper.getCustomBaseUrl(this));
        box.addView(etUrl);

        EditText etModel = new EditText(this);
        etModel.setHint("Model (tuỳ chọn, vd: gpt-4o-mini)");
        etModel.setText(VisionScannerHelper.getCustomModel(this));
        box.addView(etModel);

        new AlertDialog.Builder(this)
                .setTitle("Cấu hình AI Vision")
                .setMessage("Để trống nếu dùng ML Kit Offline miễn phí.")
                .setView(box)
                .setPositiveButton("Lưu", (d, w) -> {
                    VisionScannerHelper.saveAiConfig(this,
                            etKey.getText().toString(),
                            etUrl.getText().toString(),
                            etModel.getText().toString());
                    Toast.makeText(this, "Đã lưu cấu hình AI Vision", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> providerFuture =
                ProcessCameraProvider.getInstance(this);
        providerFuture.addListener(() -> {
            try {
                ProcessCameraProvider provider = providerFuture.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(cameraPreview.getSurfaceProvider());

                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();
                analysis.setAnalyzer(cameraExecutor, this::analyzeImage);

                provider.unbindAll();
                provider.bindToLifecycle(
                        this,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis);
            } catch (Exception error) {
                showMessage("Cannot start camera");
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void analyzeImage(ImageProxy imageProxy) {
        if (isDeepScanning || imageProxy.getImage() == null) {
            imageProxy.close();
            return;
        }

        InputImage image = InputImage.fromMediaImage(
                imageProxy.getImage(),
                imageProxy.getImageInfo().getRotationDegrees());

        labeler.process(image)
                .addOnSuccessListener(this::showBestLabel)
                .addOnFailureListener(error -> {
                    if (currentTerm.isEmpty()) showMessage("No object detected");
                })
                .addOnCompleteListener(task -> imageProxy.close());
    }

    private void showBestLabel(List<ImageLabel> labels) {
        if (isDeepScanning || labels.isEmpty()) return;

        ImageLabel best = labels.get(0);
        currentTerm = best.getText();
        currentWordType = "Noun";
        String result = best.getText() + " (" + Math.round(best.getConfidence() * 100) + "%)";
        runOnUiThread(() -> {
            if (!isDeepScanning) {
                tvScannerProvider.setText("LIVE ML KIT");
                tvResult.setText(result);
            }
        });
    }

    private void showMessage(String message) {
        runOnUiThread(() -> tvResult.setText(message));
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            @NonNull String[] permissions,
            @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == CAMERA_REQUEST
                && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            Toast.makeText(this, "Camera permission is required", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onDestroy() {
        if (cameraExecutor != null) cameraExecutor.shutdown();
        if (labeler != null) labeler.close();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }
}

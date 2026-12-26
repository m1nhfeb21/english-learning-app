package com.example.englishlearningsoftware;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

public class WritingActivity extends AppCompatActivity {
    public static final String EXTRA_AI_MODE = "ai_mode";

    private static final String[][] QUESTIONS = {
        {"Từ vựng",        "vocabulary",    "danh từ",      "She has a large ___ of English words."},
        {"Thành thạo",     "fluent",        "tính từ",      "He speaks ___ English after 2 years."},
        {"Phát âm",        "pronunciation", "danh từ",      "Good ___ helps communication greatly."},
        {"Ngữ pháp",       "grammar",       "danh từ",      "English ___ can be tricky for beginners."},
        {"Sự lĩnh hội",    "comprehension", "danh từ",      "Reading ___ is a key IELTS skill."}
    };

    private int     currentIndex = 0;
    private boolean answered     = false;
    private int     score        = 0;
    private boolean hintShown    = false;

    private final String[] userAnswers    = new String[QUESTIONS.length];
    private final String[] correctAnswers = new String[QUESTIONS.length];
    private final String[] questionLabels = new String[QUESTIONS.length];

    private TextView    tvCounter, tvScore, tvMeaning, tvPartOfSpeech, tvExample, tvHint;
    private ProgressBar progressBar;

    private EditText     etAnswer;
    private TextView     btnShowHint;

    private static final String[] AI_PROMPTS = {
        "Describe your favorite daily habit and why it helps you.",
        "Write about a memorable trip you took with friends or family.",
        "What are the benefits of learning English every day?",
        "Describe your ideal study environment and how you stay focused.",
        "Write a short paragraph introducing yourself for a job interview."
    };
    private int aiPromptIndex = 0;

    private LinearLayout layoutFeedback;
    private TextView     tvFeedbackIcon, tvFeedbackText;
    private Button       btnCheck, btnNext;
    private Button       btnModeWord, btnModeAi, btnChangeAiPrompt, btnAiEvaluate;
    private View         layoutWordWriting, layoutWordFooter, layoutAiWriting, layoutAiResult;
    private TextView     tvAiPrompt, tvAiScore, tvAiCorrected, tvAiGrammarErrors, tvAiSpellingErrors, tvAiFeedbackVi;
    private EditText     etAiParagraph;
    private ProgressBar  pbAiLoading;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_writing);

        bindViews();
        setupTextWatcher();
        setupImeAction();

        findViewById(R.id.btnWriteBack).setOnClickListener(v -> finish());
        btnShowHint.setOnClickListener(v -> showHint());
        btnCheck.setOnClickListener(v -> checkAnswer());
        btnNext.setOnClickListener(v -> nextQuestion());
        setupAiMode();

        loadQuestion(currentIndex);
    }

    private void setupAiMode() {
        btnModeWord = findViewById(R.id.btnModeWord);
        btnModeAi = findViewById(R.id.btnModeAi);
        layoutWordWriting = findViewById(R.id.layoutWordWriting);
        layoutWordFooter = findViewById(R.id.layoutWordFooter);
        layoutAiWriting = findViewById(R.id.layoutAiWriting);
        layoutAiResult = findViewById(R.id.layoutAiResult);
        tvAiPrompt = findViewById(R.id.tvAiPrompt);
        btnChangeAiPrompt = findViewById(R.id.btnChangeAiPrompt);
        etAiParagraph = findViewById(R.id.etAiParagraph);
        btnAiEvaluate = findViewById(R.id.btnAiEvaluate);
        pbAiLoading = findViewById(R.id.pbAiLoading);
        tvAiScore = findViewById(R.id.tvAiScore);
        tvAiCorrected = findViewById(R.id.tvAiCorrected);
        tvAiGrammarErrors = findViewById(R.id.tvAiGrammarErrors);
        tvAiSpellingErrors = findViewById(R.id.tvAiSpellingErrors);
        tvAiFeedbackVi = findViewById(R.id.tvAiFeedbackVi);

        tvAiPrompt.setText(AI_PROMPTS[aiPromptIndex]);
        btnModeWord.setOnClickListener(v -> setAiMode(false));
        btnModeAi.setOnClickListener(v -> setAiMode(true));
        btnChangeAiPrompt.setOnClickListener(v -> {
            aiPromptIndex = (aiPromptIndex + 1) % AI_PROMPTS.length;
            tvAiPrompt.setText(AI_PROMPTS[aiPromptIndex]);
            layoutAiResult.setVisibility(View.GONE);
        });
        btnAiEvaluate.setOnClickListener(v -> evaluateWithAi());
        setAiMode(getIntent().getBooleanExtra(EXTRA_AI_MODE, false));
    }

    private void setAiMode(boolean aiMode) {
        layoutWordWriting.setVisibility(aiMode ? View.GONE : View.VISIBLE);
        layoutWordFooter.setVisibility(aiMode ? View.GONE : View.VISIBLE);
        layoutAiWriting.setVisibility(aiMode ? View.VISIBLE : View.GONE);
        btnModeWord.setBackground(getDrawable(aiMode ? R.drawable.bg_btn_outline : R.drawable.bg_primary_red));
        btnModeWord.setTextColor(Color.parseColor(aiMode ? "#374151" : "#FFFFFF"));
        btnModeAi.setBackground(getDrawable(aiMode ? R.drawable.bg_primary_red : R.drawable.bg_btn_outline));
        btnModeAi.setTextColor(Color.parseColor(aiMode ? "#FFFFFF" : "#374151"));
    }

    private void evaluateWithAi() {
        boolean isPreview = getIntent().getBooleanExtra(HomeActivity.EXTRA_PREVIEW, false);
        if (isPreview || !SessionStore.isSignedIn(this)) {
            Toast.makeText(this, "Vui lòng đăng nhập AWS để chấm bài bằng AI.", Toast.LENGTH_SHORT).show();
            return;
        }
        String text = etAiParagraph.getText().toString().trim();
        if (text.length() < 5) {
            Toast.makeText(this, "Vui lòng nhập ít nhất 5 ký tự tiếng Anh.", Toast.LENGTH_SHORT).show();
            return;
        }
        btnAiEvaluate.setEnabled(false);
        pbAiLoading.setVisibility(View.VISIBLE);
        layoutAiResult.setVisibility(View.GONE);

        new CloudApi().evaluateWriting(SessionStore.getIdToken(this),
                AI_PROMPTS[aiPromptIndex], text, new CloudApi.JsonCallback() {
                    @Override
                    public void onSuccess(JSONObject body) {
                        runOnUiThread(() -> {
                            if (isDestroyed() || isFinishing()) return;
                            btnAiEvaluate.setEnabled(true);
                            pbAiLoading.setVisibility(View.GONE);
                            layoutAiResult.setVisibility(View.VISIBLE);

                            int s = body.optInt("score", 0);
                            tvAiScore.setText("Điểm: " + s + "/100");
                            tvAiScore.setTextColor(Color.parseColor(s >= 80 ? "#16A34A" : s >= 60 ? "#D97706" : "#DC2626"));
                            tvAiCorrected.setText(body.optString("correctedText", text));
                            tvAiGrammarErrors.setText(formatErrorList(body.optJSONArray("grammarErrors")));
                            tvAiSpellingErrors.setText(formatErrorList(body.optJSONArray("spellingErrors")));
                            tvAiFeedbackVi.setText(body.optString("overallFeedbackVi", ""));
                        });
                    }

                    @Override
                    public void onError(int code, String message) {
                        runOnUiThread(() -> {
                            if (isDestroyed() || isFinishing()) return;
                            btnAiEvaluate.setEnabled(true);
                            pbAiLoading.setVisibility(View.GONE);
                            Toast.makeText(WritingActivity.this, "Lỗi chấm AI: " + message, Toast.LENGTH_LONG).show();
                        });
                    }
                });
    }

    private String formatErrorList(JSONArray arr) {
        if (arr == null || arr.length() == 0) {
            return "Không phát hiện lỗi.";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            if (i > 0) sb.append("\n");
            sb.append("• ").append(arr.optString(i, ""));
        }
        return sb.toString();
    }

    private void bindViews() {
        tvCounter       = findViewById(R.id.tvWriteCounter);
        tvScore         = findViewById(R.id.tvWriteScore);
        tvMeaning       = findViewById(R.id.tvWriteMeaning);
        tvPartOfSpeech  = findViewById(R.id.tvWritePartOfSpeech);
        tvExample       = findViewById(R.id.tvWriteExample);
        tvHint          = findViewById(R.id.tvWriteHint);
        progressBar     = findViewById(R.id.writeProgressBar);
        etAnswer        = findViewById(R.id.etWriteAnswer);
        btnShowHint     = (TextView) findViewById(R.id.btnShowHint);
        layoutFeedback  = findViewById(R.id.layoutWriteFeedback);
        tvFeedbackIcon  = (TextView) findViewById(R.id.tvWriteFeedbackIcon);
        tvFeedbackText  = (TextView) findViewById(R.id.tvWriteFeedbackText);
        btnCheck        = findViewById(R.id.btnWriteCheck);
        btnNext         = findViewById(R.id.btnWriteNext);
    }

    private void setupTextWatcher() {
        etAnswer.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (!answered) {
                    boolean hasText = s.toString().trim().length() > 0;
                    btnCheck.setEnabled(hasText);
                    btnCheck.setBackground(getDrawable(
                        hasText ? R.drawable.bg_primary_red : R.drawable.bg_btn_disabled));
                }
            }
        });
    }

    private void setupImeAction() {
        etAnswer.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE && !answered) {
                if (etAnswer.getText().toString().trim().length() > 0) checkAnswer();
                return true;
            }
            return false;
        });
    }

    private void loadQuestion(int index) {
        answered  = false;
        hintShown = false;

        String[] q = QUESTIONS[index];
        int total  = QUESTIONS.length;

        tvCounter.setText((index + 1) + " / " + total);
        progressBar.setProgress((int) (((index + 1) / (float) total) * 100));

        tvMeaning.setText(q[0]);
        tvPartOfSpeech.setText(q[2]);
        tvExample.setText("Ví dụ: " + q[3]);

        questionLabels[index] = q[0] + " → " + q[1];
        correctAnswers[index] = q[1];

        etAnswer.setText("");
        etAnswer.setBackground(getDrawable(R.drawable.bg_writing_input));
        etAnswer.setEnabled(true);
        etAnswer.setHint("Nhập từ tiếng Anh...");

        tvHint.setVisibility(View.INVISIBLE);
        btnShowHint.setEnabled(true);
        btnShowHint.setAlpha(1f);

        layoutFeedback.setVisibility(View.GONE);
        btnCheck.setEnabled(false);
        btnCheck.setBackground(getDrawable(R.drawable.bg_btn_disabled));
        btnCheck.setVisibility(View.VISIBLE);
        btnNext.setVisibility(View.GONE);
    }

    private void showHint() {
        if (hintShown || answered) return;
        hintShown = true;
        String word = QUESTIONS[currentIndex][1];

        StringBuilder sb = new StringBuilder();
        sb.append(Character.toUpperCase(word.charAt(0)));
        for (int i = 1; i < word.length(); i++) {
            sb.append(word.charAt(i) == ' ' ? "  " : " _");
        }
        tvHint.setText(sb.toString());
        tvHint.setVisibility(View.VISIBLE);
        btnShowHint.setEnabled(false);
        btnShowHint.setAlpha(0.5f);
    }

    private void checkAnswer() {
        if (answered) return;
        String userInput = etAnswer.getText().toString().trim();
        if (userInput.isEmpty()) return;

        answered = true;
        userAnswers[currentIndex] = userInput;

        String correct    = QUESTIONS[currentIndex][1];
        boolean isCorrect = correct.equalsIgnoreCase(userInput);

        if (isCorrect) score++;
        tvScore.setText(score + " điểm");

        etAnswer.setEnabled(false);
        if (isCorrect) {
            etAnswer.setBackground(getDrawable(R.drawable.bg_writing_input_correct));
            etAnswer.setTextColor(Color.parseColor("#16A34A"));
        } else {
            etAnswer.setBackground(getDrawable(R.drawable.bg_writing_input_wrong));
            etAnswer.setTextColor(Color.parseColor("#DC2626"));
        }

        layoutFeedback.setVisibility(View.VISIBLE);
        if (isCorrect) {
            layoutFeedback.setBackgroundColor(Color.parseColor("#DCFCE7"));
            tvFeedbackIcon.setText("🎉");
            tvFeedbackText.setText("Chính xác! Câu trả lời: \"" + correct + "\"");
            tvFeedbackText.setTextColor(Color.parseColor("#16A34A"));

            if (!hintShown) { hintShown = true; tvHint.setVisibility(View.INVISIBLE); }
        } else {
            layoutFeedback.setBackgroundColor(Color.parseColor("#FEE2E2"));
            tvFeedbackIcon.setText("❌");
            tvFeedbackText.setText("Chưa đúng! Đáp án: \"" + correct + "\"");
            tvFeedbackText.setTextColor(Color.parseColor("#DC2626"));

            tvHint.setText(correct);
            tvHint.setVisibility(View.VISIBLE);
        }

        btnCheck.setVisibility(View.GONE);
        btnNext.setVisibility(View.VISIBLE);
        boolean isLast = (currentIndex >= QUESTIONS.length - 1);
        btnNext.setText(isLast ? "XEM KẾT QUẢ 🏆" : "CÂU TIẾP THEO ▶");
    }

    private void nextQuestion() {
        if (currentIndex >= QUESTIONS.length - 1) {
            launchResult();
        } else {
            currentIndex++;
            loadQuestion(currentIndex);
        }
    }

    private void launchResult() {
        Intent intent = new Intent(this, ResultActivity.class);
        intent.putExtra(ResultActivity.EXTRA_TYPE,      "Luyện Viết");
        intent.putExtra(ResultActivity.EXTRA_SCORE,     score);
        intent.putExtra(ResultActivity.EXTRA_TOTAL,     QUESTIONS.length);
        intent.putExtra(ResultActivity.EXTRA_QUESTIONS, questionLabels);
        intent.putExtra(ResultActivity.EXTRA_USER_ANS,  userAnswers);
        intent.putExtra(ResultActivity.EXTRA_CORRECT,   correctAnswers);
        startActivity(intent);
        finish();
    }
}

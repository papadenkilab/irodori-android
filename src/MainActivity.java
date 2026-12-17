package io.github.afjk.irodori;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.SeekBar;
import android.widget.ProgressBar;
import android.widget.CheckBox;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final String[] MODEL_NAMES = {
            "MF（標準・速い）", "PDD-4step（最速級）", "PDD-2step（最速・長文は崩れやすい）",
            "v5-Small（品質）"};
    private static final String[] MODEL_FILES = {
            "Irodori-TTS-1.3B-MF-v5-Q8_0.gguf",
            "Irodori-TTS-1.3B-PDD-4step-v5-Q8_0.gguf",
            "Irodori-TTS-1.3B-PDD-2step-v5-Q8_0.gguf",
            "Irodori-TTS-1.3B-v5-Q8_0.gguf"};
    private static final long[] MODEL_SIZES = {
            1647491296L, 1759757216L, 1759669920L, 1658369632L};
    private static final String[] MODEL_HASHES = {
            "4f490910588f6ca63165a397c822f7435d438830bbcbb68b36682c96b163d507",
            "33b87bec3b9bcc7d777b7ecdaebd2b987584883098e119949f9aaf40cb3ad25d",
            "de80a83609274d9808ea59ddcafdf5ec6208b5e7c73aa273493a7b4250f59976",
            "b7e32a22df96c0de6c720b8f1fefcb44e4f4f2660e8e55d1ca310e703ac6cda7"};
    private static final String[] MODEL_URLS = {
            "https://huggingface.co/sakasegawa/Irodori-TTS-v5-Small-MF-GGUF/resolve/"
                    + "6b7f6db8ff613a2c176af66abca74abef3164246/Irodori-TTS-1.3B-MF-v5-Q8_0.gguf",
            "https://huggingface.co/sakasegawa/Irodori-TTS-v5-Small-PDD-4step-GGUF/resolve/"
                    + "555e378bc9b97d75ea17888bfc2c03dcd256d479/Irodori-TTS-1.3B-PDD-4step-v5-Q8_0.gguf",
            "https://huggingface.co/sakasegawa/Irodori-TTS-v5-Small-PDD-2step-GGUF/resolve/"
                    + "e74afc94f947742e59ffbbcd85f5ce6c851b72a5/Irodori-TTS-1.3B-PDD-2step-v5-Q8_0.gguf",
            "https://huggingface.co/sakasegawa/Irodori-TTS-v5-Small-GGUF/resolve/"
                    + "2ee8d8a2446038ea34ef09d55f5c0ad51251af33/Irodori-TTS-1.3B-v5-Q8_0.gguf"};
    private int modelIndex() {
        int index = prefs.getInt("model_index", 0);
        return index >= 0 && index < MODEL_FILES.length ? index : 0;
    }
    private String modelName() { return MODEL_FILES[modelIndex()]; }
    private long modelBytes() { return MODEL_SIZES[modelIndex()]; }
    private String modelSha256() { return MODEL_HASHES[modelIndex()]; }
    private boolean modelIsPdd() { return modelIndex() == 1 || modelIndex() == 2; }

    private String modelUrlFor(int index) {
        String saved = prefs.getString("model_url_" + index, null);
        if (saved != null) return saved;
        String legacy = prefs.getString("model_url", null);
        if (legacy != null) {
            for (String known : MODEL_URLS) {
                if (known.equals(legacy)) return MODEL_URLS[index];
            }
            if (index == 0) return legacy;
        }
        return MODEL_URLS[index];
    }
    private static final String[] PRESETS = {"標準", "声 A", "声 B", "声 C"};
    private static final String[] VOICES = {"none", "a", "b", "c"};
    private static final String[] VOICE_FILES = {"preset-1.voice.gguf", "preset-19.voice.gguf", "preset-73.voice.gguf"};
    private static final int INK = 0xff163332;
    private static final int TEAL = 0xff00645d;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile Process worker;
    private volatile boolean closed;
    private BufferedReader responses;
    private BufferedWriter requests;
    private int sampleRate;
    private int requestId;
    private LinearLayout content;
    private EditText input;
    private Spinner voice;
    private ArrayAdapter<String> voiceAdapter;
    private final List<String> voiceNames = new ArrayList<>();
    private final List<String> voiceIds = new ArrayList<>();
    private EditText instructions;
    private SeekBar seedBar, stepsBar, speedBar, durationBar;
    private CheckBox seedRandom, stepsDefault, speedDefault, durationDefault;
    private TextView seedValue, stepsValue, speedValue, durationValue;
    private Spinner threads, precision, language, decoder, modelChoice, mainModelChoice;
    private TextView mainModelLabel;
    private final java.util.List<Integer> mainModelIndices = new java.util.ArrayList<>();
    private ArrayAdapter<String> mainModelAdapter;
    private Switch keepTail, showDetailLog;
    private LinearLayout mainPage, settingsPage, voiceList;
    private TextView modelStatus;
    private TextView settingsStatus, modelShortcut;
    private ProgressBar modelProgress;
    private EditText modelUrl;
    private Button downloadModel, deleteModel;
    private EditText cloneName;
    private Button recordButton, createVoiceButton;
    private TextView recordStatus;
    private volatile boolean recording;
    private volatile boolean discardRecording;
    private Thread recordThread;
    private File recordingFile;
    private SharedPreferences prefs;
    private volatile boolean workerDirty = true;
    private boolean busy;
    private volatile boolean generating;
    private volatile boolean generationCancelled;
    private volatile int generationSeq;
    private volatile int workerPid = -1;
    private volatile boolean streamingEnabled = true;
    private volatile int bufferSeconds = 5;
    private Button speak, stop, importModel, importVoice, reflectSettings, saveAudio;
    private TextView status, timing, memoryLabel;
    private AudioTrack track;
    // Bounded so a fast generation cannot pile a whole long text of PCM
    // into memory; streamChunk blocks when playback falls behind.
    private final java.util.concurrent.BlockingQueue<byte[]> playQueue =
            new java.util.concurrent.ArrayBlockingQueue<>(8);
    private volatile boolean playStopped;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(INK);
        registerReceiver(stopReceiver,
                new android.content.IntentFilter(PlaybackService.ACTION_STOP),
                android.content.Context.RECEIVER_NOT_EXPORTED);
        getWindow().setNavigationBarColor(INK);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        prefs = getSharedPreferences("options", MODE_PRIVATE);
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            java.io.StringWriter trace = new java.io.StringWriter();
            error.printStackTrace(new java.io.PrintWriter(trace));
            getSharedPreferences("options", MODE_PRIVATE).edit()
                    .putString("last_crash", trace.toString()).commit();
            if (previous != null) previous.uncaughtException(thread, error);
        });

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        if (Build.VERSION.SDK_INT >= 35) {
            scroll.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        scroll.setBackgroundColor(0xfff3f7f4);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(25), dp(24), dp(24));
        content.setFocusableInTouchMode(true);
        scroll.addView(content);
        setContentView(scroll);

        mainPage = page();
        settingsPage = page();
        settingsPage.setVisibility(View.GONE);
        content.addView(mainPage);
        content.addView(settingsPage);
        buildMainPage();
        buildSettingsPage();
        refreshVoices();
        content.requestFocus();
        if (model().length() == modelBytes()) {
            warmUp();
        } else {
            speak.setEnabled(false);
            status.setText("設定ページでモデルを登録してください");
        }
        updateModelStatus();
        String crash = prefs.getString("last_crash", null);
        if (crash != null) {
            prefs.edit().remove("last_crash").apply();
            status.setText("前回のクラッシュ:\n" + crash);
        }
    }

    private LinearLayout page() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private void addTo(LinearLayout page, View view, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        page.addView(view, params);
    }

    private void setWorkerDirty() {
        workerDirty = true;
        runOnUiThread(() -> {
            if (reflectSettings != null) reflectSettings.setVisibility(View.VISIBLE);
        });
    }

    @Override public void onBackPressed() {
        if (settingsPage != null && settingsPage.getVisibility() == View.VISIBLE) {
            showSettings(false);
        } else {
            super.onBackPressed();
        }
    }

    private void showSettings(boolean show) {
        if (!show && recording) { discardRecording = true; recording = false; }
        mainPage.setVisibility(show ? View.GONE : View.VISIBLE);
        settingsPage.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            refreshVoices();
            updateModelStatus();
        }
    }

    private void buildMainPage() {
        modelShortcut = label("", 15);
        modelShortcut.setPadding(dp(14), dp(12), dp(14), dp(12));
        modelShortcut.setBackground(surface(0xfff6e3c5));
        modelShortcut.setOnClickListener(view -> showSettings(true));
        addTo(mainPage, modelShortcut, 0);
        TextView title = label("いろどり読み上げ", 28);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        addTo(mainPage, title, 14);
        addTo(mainPage, label("読み上げる文章", 15), 22);
        input = new EditText(this);
        input.setTextColor(INK);
        input.setHint("読み上げたい文章を入力");
        input.setText("[excited, cheerful, laughing]おはよう！[laughing through speech]今日もいい天気だね！[breathy chuckle]公園で遊ぼうよ！[cheerful, gentle]あ、見て見て。[surprised, excited]わあ、大きな虹が出てる！[happy gasp]すごい、きれいだね。[gentle, warm]風が気持ちいいなあ。[soft giggle]鳥さんも歌ってるみたい。[curious, cheerful]ねえ、あの雲、何の形に見える？[playful giggle]わたしは大きな魚だと思うな。[excited]あっ、ちょうちょが来た！[soft whisper]しー、静かにね。逃げちゃうから。[gentle, amazed]わあ、花の蜜を吸ってる。[warm chuckle]おいしいのかなあ。[playful, cheerful]ねえねえ、かけっこしよう！[laughing]よーい、どん！[excited, laughing]待って待って、速すぎるよ！[breathless giggle]はあ、はあ。[surprised]あ、転んじゃった。[gentle, concerned]大丈夫？痛くない？[relieved, cheerful]よかった、笑ってる。[soft giggle]強いねえ。[warm, gentle]おなかすいたね。おにぎり食べよう。[happy hum]んー、おいしい！[sleepy, gentle]なんだか眠くなってきた。[soft yawn]木陰で少し休もうか。[tired, gentle]はあ、疲れたけど楽しかったね。[soft breathy giggle]また明日も遊ぼうね。[cheerful, warm]ばいばい！[laughing]またねー！");
        input.setTextSize(18);
        input.setGravity(Gravity.TOP);
        input.setMinLines(3);
        input.setMaxLines(30);
        input.setPadding(dp(14), dp(12), dp(14), dp(12));
        input.setBackground(surface(Color.WHITE));
        addTo(mainPage, input, 6);

        addTo(mainPage, label("声質（登録した声から選択）", 15), 16);
        voice = new Spinner(this);
        voice.setContentDescription("声質");
        voiceAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, voiceNames);
        voice.setAdapter(voiceAdapter);
        voice.setMinimumHeight(dp(48));
        voice.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,
                    View view, int position, long id) {
                if (position < voiceIds.size()) {
                    prefs.edit().putString("voice", voiceIds.get(position)).apply();
                }
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        addTo(mainPage, voice, 2);

        mainModelLabel = label("モデル", 15);
        addTo(mainPage, mainModelLabel, 16);
        mainModelChoice = new Spinner(this);
        mainModelChoice.setContentDescription("モデル");
        mainModelAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, new java.util.ArrayList<>());
        mainModelChoice.setAdapter(mainModelAdapter);
        mainModelChoice.setMinimumHeight(dp(48));
        mainModelChoice.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,
                    View view, int position, long id) {
                if (position < mainModelIndices.size()
                        && mainModelIndices.get(position) != modelIndex()) {
                    selectModel(mainModelIndices.get(position));
                }
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        addTo(mainPage, mainModelChoice, 2);

        reflectSettings = button("設定変更を反映（エンジン再起動）", 0xfff6e3c5, INK);
        reflectSettings.setVisibility(View.GONE);
        reflectSettings.setOnClickListener(view -> {
            showSettings(false);
            warmUp();
        });
        addTo(mainPage, reflectSettings, 12);
        speak = button("読み上げる", TEAL, Color.WHITE);
        speak.setOnClickListener(view -> synthesize());
        addTo(mainPage, speak, 16);
        stop = button("停止", 0xffdcece6, INK);
        stop.setEnabled(false);
        stop.setOnClickListener(view -> {
            if (generating) {
                // Keep speak/model disabled until the generation thread
                // has cleaned up in reportError; re-enabling here races
                // with the next generation.
                generationCancelled = true;
                stopWorker();
                releasePlayer();
                saveAudio.setEnabled(false);
                status.setText("停止しました");
            } else {
                finishPlayback("停止しました");
            }
        });
        addTo(mainPage, stop, 4);

        status = label("", 15);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addTo(mainPage, status, 16);
        timing = label("生成時間  —\n音声の長さ  —", 17);
        timing.setPadding(dp(14), dp(12), dp(14), dp(12));
        timing.setBackground(surface(0xffe4f0eb));
        addTo(mainPage, timing, 8);
        memoryLabel = label("", 14);
        memoryLabel.setVisibility(View.GONE);
        addTo(mainPage, memoryLabel, 4);
        saveAudio = button("生成した音声を保存", 0xffdcece6, INK);
        saveAudio.setEnabled(false);
        saveAudio.setOnClickListener(view -> {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("audio/wav")
                    .putExtra(Intent.EXTRA_TITLE, "irodori-"
                            + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.JAPAN)
                                    .format(new java.util.Date()) + ".wav");
            startActivityForResult(intent, 3);
        });
        addTo(mainPage, saveAudio, 8);

        Button settings = button("設定（声の登録・モデル・詳細）", 0xffdcece6, INK);
        settings.setOnClickListener(view -> showSettings(true));
        addTo(mainPage, settings, 12);

        addTo(mainPage, label("話し方の指示（instructions）", 15), 16);
        instructions = new EditText(this);
        instructions.setTextColor(INK);
        instructions.setHint("例: 幼児に読み聞かせるように、やさしくゆっくり話す");
        instructions.setText(prefs.getString("instructions", ""));
        instructions.setTextSize(16);
        instructions.setPadding(dp(14), dp(10), dp(14), dp(10));
        instructions.setBackground(surface(Color.WHITE));
        instructions.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                prefs.edit().putString("instructions", s.toString()).apply();
            }
        });
        addTo(mainPage, instructions, 6);

        seedBar = slider(mainPage, "シード（seed）", 0, 100, 1,
                prefs.getInt("seed_value", 1), value -> Integer.toString(value));
        seedValue = sliderValue;
        seedRandom = defaultCheck(mainPage, "毎回ランダム", "seed_random", false, seedBar, -1);
        stepsBar = slider(mainPage, "ステップ数（steps）", 1, 32, 1,
                prefs.getInt("steps_value", 8), value -> Integer.toString(value));
        stepsValue = sliderValue;
        stepsDefault = defaultCheck(mainPage, "既定値を使う", "steps_default", true, stepsBar, 8);
        speedBar = slider(mainPage, "速さ（speed）", 50, 200, 5,
                prefs.getInt("speed_value", 100),
                value -> String.format(Locale.JAPAN, "%.2f", value / 100.0));
        speedValue = sliderValue;
        speedDefault = defaultCheck(mainPage, "既定値を使う", "speed_default", true, speedBar, 100);
        durationBar = slider(mainPage, "長さの倍率（duration_scale）", 50, 200, 5,
                prefs.getInt("duration_value", 100),
                value -> String.format(Locale.JAPAN, "%.2f", value / 100.0));
        durationValue = sliderValue;
        durationDefault = defaultCheck(mainPage, "既定値を使う", "duration_default", true, durationBar, 100);

    }

    private TextView sliderValue;

    private SeekBar slider(LinearLayout page, String title, int min, int max, int step,
            int initial, java.util.function.IntFunction<String> format) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = label(title, 15);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView valueLabel = label("", 15);
        sliderValue = valueLabel;
        row.addView(valueLabel);
        addTo(page, row, 14);
        SeekBar bar = new SeekBar(this);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(Math.max(min, Math.min(max, initial)));
        valueLabel.setText(format.apply(bar.getProgress()));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int snapped = min + Math.round((progress - min) / (float) step) * step;
                if (snapped != progress) seekBar.setProgress(snapped);
                valueLabel.setText(format.apply(snapped));
                saveSlider(title, snapped);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        addTo(page, bar, 2);
        return bar;
    }

    private void saveSlider(String title, int value) {
        String key = title.startsWith("シード") ? "seed_value"
                : title.startsWith("ステップ") ? "steps_value"
                : title.startsWith("速さ") ? "speed_value" : "duration_value";
        prefs.edit().putInt(key, value).apply();
    }

    private CheckBox defaultCheck(LinearLayout page, String text, String key, boolean fallback,
            SeekBar bar, int defaultValue) {
        CheckBox check = new CheckBox(this);
        check.setText(text);
        check.setTextSize(14);
        check.setTextColor(INK);
        check.setChecked(prefs.getBoolean(key, fallback));
        applySliderLock(bar, defaultValue, check.isChecked());
        check.setOnCheckedChangeListener((view, checked) -> {
            prefs.edit().putBoolean(key, checked).apply();
            applySliderLock(bar, defaultValue, checked);
        });
        addTo(page, check, 0);
        return check;
    }

    private void applySliderLock(SeekBar bar, int defaultValue, boolean locked) {
        if (locked && defaultValue >= 0) bar.setProgress(defaultValue);
        bar.setEnabled(!locked);
        bar.setAlpha(locked ? 0.4f : 1.0f);
    }

    private void buildSettingsPage() {
        Button back = button("← 戻る", 0xffdcece6, INK);
        back.setOnClickListener(view -> showSettings(false));
        addTo(settingsPage, back, 0);
        TextView title = label("設定", 24);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        addTo(settingsPage, title, 14);

        addTo(settingsPage, label("声ファイルの登録", 17), 18);
        voiceList = page();
        addTo(settingsPage, voiceList, 6);
        importVoice = button("声ファイル（.voice.gguf）を登録", TEAL, Color.WHITE);
        importVoice.setOnClickListener(view -> {
            Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            picker.addCategory(Intent.CATEGORY_OPENABLE);
            picker.setType("*/*");
            picker.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(picker, 2);
        });
        addTo(settingsPage, importVoice, 8);
        Button restoreVoices = button("非表示にした標準・プリセットの声を戻す", 0xffdcece6, INK);
        restoreVoices.setOnClickListener(view -> {
            prefs.edit().remove("hidden_voices").apply();
            setWorkerDirty();
            refreshVoices();
            settingsStatus.setText("標準・プリセットの声を戻しました");
        });
        addTo(settingsPage, restoreVoices, 4);

        addTo(settingsPage, label("文章を読み上げて声クローンを作る", 17), 22);
        addTo(settingsPage, label("本人の同意なく他人の声をクローンしたり、"
                + "なりすましに使ったりしないでください。", 14), 4);
        TextView script = label("次の文章を、静かな場所でスマホから15〜20cm離れて、"
                + "普段の声量で読み上げてください。\n\n"
                + "今日は朝からよく晴れて、気持ちのよい一日になりました。"
                + "駅前の通りでは、人々が行き交い、店先には色とりどりの花が並んでいます。"
                + "昼過ぎに友人と会い、近くの喫茶店でコーヒーを飲みながら、"
                + "仕事のことや週末の予定についてゆっくり話しました。"
                + "帰り道、夕日の光が川面に反射して、とても美しく見えました。"
                + "家に着いたら、温かいお茶を入れて、今日の出来事を手帳に書き留めます。"
                + "明日も穏やかな日になりますように。おやすみなさい。", 15);
        script.setPadding(dp(14), dp(12), dp(14), dp(12));
        script.setBackground(surface(Color.WHITE));
        addTo(settingsPage, script, 6);
        recordStatus = label("未録音", 15);
        addTo(settingsPage, recordStatus, 8);
        recordButton = button("録音を開始", TEAL, Color.WHITE);
        recordButton.setOnClickListener(view -> toggleRecording());
        addTo(settingsPage, recordButton, 4);
        addTo(settingsPage, label("声の名前", 15), 12);
        cloneName = new EditText(this);
        cloneName.setTextColor(INK);
        cloneName.setHint("例: わたしの声");
        cloneName.setTextSize(16);
        cloneName.setSingleLine(true);
        cloneName.setPadding(dp(14), dp(10), dp(14), dp(10));
        cloneName.setBackground(surface(Color.WHITE));
        addTo(settingsPage, cloneName, 6);
        createVoiceButton = button("録音から声ファイルを作成して登録", TEAL, Color.WHITE);
        createVoiceButton.setEnabled(false);
        createVoiceButton.setOnClickListener(view -> createVoiceFromRecording());
        addTo(settingsPage, createVoiceButton, 8);

        settingsStatus = label("", 15);
        settingsStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addTo(settingsPage, settingsStatus, 14);
        addTo(settingsPage, label("モデル", 17), 22);
        modelChoice = new Spinner(this);
        modelChoice.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, MODEL_NAMES));
        modelChoice.setMinimumHeight(dp(48));
        modelChoice.setSelection(modelIndex());
        modelChoice.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,
                    View view, int position, long id) {
                if (position != modelIndex()) selectModel(position);
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        addTo(settingsPage, modelChoice, 6);
        modelStatus = label("", 15);
        addTo(settingsPage, modelStatus, 6);
        modelProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        modelProgress.setMax(100);
        modelProgress.setVisibility(View.GONE);
        addTo(settingsPage, modelProgress, 8);
        addTo(settingsPage, label("モデルURL（GitHub Releases等）", 15), 14);
        modelUrl = new EditText(this);
        modelUrl.setTextColor(INK);
        modelUrl.setText(modelUrlFor(modelIndex()));
        modelUrl.setTextSize(13);
        modelUrl.setPadding(dp(14), dp(10), dp(14), dp(10));
        modelUrl.setBackground(surface(Color.WHITE));
        addTo(settingsPage, modelUrl, 6);
        downloadModel = button("URLからモデルをダウンロード", TEAL, Color.WHITE);
        downloadModel.setOnClickListener(view -> downloadModelFromUrl());
        addTo(settingsPage, downloadModel, 6);
        importModel = button("モデルファイルを選択", 0xffdcece6, INK);
        importModel.setOnClickListener(view -> {
            Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            picker.addCategory(Intent.CATEGORY_OPENABLE);
            picker.setType("*/*");
            startActivityForResult(picker, 1);
        });
        addTo(settingsPage, importModel, 6);
        deleteModel = button("取り込み済みモデルを削除", 0xfff3e2e2, INK);
        deleteModel.setOnClickListener(view -> confirmDeleteModel());
        addTo(settingsPage, deleteModel, 6);

        addTo(settingsPage, label("言語（language）", 15), 18);
        language = optionSpinner(settingsPage, new String[] {"auto", "ja"}, "language", "auto");
        keepTail = new Switch(this);
        keepTail.setText("末尾の無音を切らない（keep_tail）");
        keepTail.setTextSize(15);
        keepTail.setTextColor(INK);
        keepTail.setChecked(prefs.getBoolean("keep_tail", false));
        keepTail.setOnCheckedChangeListener((view, checked) ->
                prefs.edit().putBoolean("keep_tail", checked).apply());
        addTo(settingsPage, keepTail, 12);
        addTo(settingsPage, label("スレッド数（threads、変更時は再起動）", 15), 12);
        threads = optionSpinner(settingsPage,
                new String[] {"1", "2", "3", "4", "6", "8"}, "threads", "4");
        addTo(settingsPage, label("計算精度（precision、変更時は再起動）", 15), 12);
        precision = optionSpinner(settingsPage,
                new String[] {"int8", "bf16", "f32"}, "precision", "int8");
        addTo(settingsPage, label("デコーダー（codec_decoder、PDDモデルのみ）", 15), 12);
        decoder = new Spinner(this);
        String[] decoderNames = {"標準", "蒸留 w768（速い・音質ほぼ同じ）", "蒸留 w384（最速・音質やや低下）"};
        String[] decoderKeys = {"original", "w768-48k", "w384-48k"};
        decoder.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, decoderNames));
        decoder.setMinimumHeight(dp(48));
        String decoderPref = prefs.getString("decoder", "original");
        if ("w768".equals(decoderPref)) decoderPref = "w768-48k";
        if ("w384".equals(decoderPref)) decoderPref = "w384-48k";
        if (!Arrays.asList(decoderKeys).contains(decoderPref)) decoderPref = "original";
        prefs.edit().putString("decoder", decoderPref).apply();
        int decoderIndex = Arrays.asList(decoderKeys).indexOf(decoderPref);
        decoder.setSelection(decoderIndex >= 0 ? decoderIndex : 0);
        decoder.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,
                    View view, int position, long id) {
                prefs.edit().putString("decoder", decoderKeys[position]).apply();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        addTo(settingsPage, decoder, 2);
        showDetailLog = new Switch(this);
        showDetailLog.setText("生成時間の詳細を表示");
        showDetailLog.setTextSize(15);
        showDetailLog.setTextColor(INK);
        showDetailLog.setChecked(prefs.getBoolean("show_detail_log", false));
        showDetailLog.setOnCheckedChangeListener((view, checked) ->
                prefs.edit().putBoolean("show_detail_log", checked).apply());
        addTo(settingsPage, showDetailLog, 12);
        Switch backgroundPlayback = new Switch(this);
        backgroundPlayback.setText("バックグラウンドでも再生する");
        backgroundPlayback.setTextSize(15);
        backgroundPlayback.setTextColor(INK);
        backgroundPlayback.setChecked(prefs.getBoolean("background_playback", true));
        if (prefs.getBoolean("background_playback", true)
                && android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != android.content.pm.PackageManager.PERMISSION_GRANTED
                && settingsStatus != null) {
            settingsStatus.setText("通知なしで再生します（停止ボタンは出ません）");
        }
        backgroundPlayback.setOnCheckedChangeListener((view, checked) -> {
            prefs.edit().putBoolean("background_playback", checked).apply();
            if (checked) requestNotificationPermission();
        });
        addTo(settingsPage, backgroundPlayback, 12);
        Switch streaming = new Switch(this);
        streaming.setText("生成しながら再生する（ストリーミング）");
        streaming.setTextSize(15);
        streaming.setTextColor(INK);
        streaming.setChecked(prefs.getBoolean("streaming", true));
        streaming.setOnCheckedChangeListener((view, checked) ->
                prefs.edit().putBoolean("streaming", checked).apply());
        addTo(settingsPage, streaming, 12);
        TextView bufferLabel = label("", 15);
        int buffer = prefs.getInt("buffer_seconds", 5);
        bufferLabel.setText("再生開始までのバッファ: " + buffer + " 秒");
        addTo(settingsPage, bufferLabel, 12);
        SeekBar bufferBar = new SeekBar(this);
        bufferBar.setMax(30);
        bufferBar.setProgress(buffer);
        bufferBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                bufferLabel.setText("再生開始までのバッファ: " + value + " 秒");
                prefs.edit().putInt("buffer_seconds", value).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        addTo(settingsPage, bufferBar, 4);
    }

    private void toggleRecording() {
        if (recordThread != null && recordThread.isAlive() && !recording) return;
        if (recording) {
            recording = false;
            return;
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {android.Manifest.permission.RECORD_AUDIO}, 3);
            recordStatus.setText("マイクの許可が必要です。許可してからもう一度押してください");
            return;
        }
        recordingFile = new File(getCacheDir(), "clone-recording.wav");
        recording = true;
        recordButton.setText("録音を停止");
        createVoiceButton.setEnabled(false);
        recordThread = new Thread(this::recordLoop);
        recordThread.start();
    }

    private void recordLoop() {
        int rate = 48000;
        int minBuffer = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                Math.max(minBuffer, rate));
        long samples = 0;
        try (RandomAccessFile output = new RandomAccessFile(recordingFile, "rw")) {
            output.setLength(0);
            output.seek(44);
            recorder.startRecording();
            byte[] buffer = new byte[8192];
            long started = SystemClock.elapsedRealtime();
            while (recording && !closed) {
                int count = recorder.read(buffer, 0, buffer.length);
                if (count > 0) {
                    output.write(buffer, 0, count);
                    samples += count / 2;
                    double seconds = (SystemClock.elapsedRealtime() - started) / 1000.0;
                    runOnUiThread(() -> recordStatus.setText(
                            String.format(Locale.JAPAN, "録音中… %.0f 秒", seconds)));
                    if (seconds >= 115) break;
                }
            }
            recorder.stop();
            writeHeader(output, (int) (samples * 2), rate);
        } catch (Exception error) {
            runOnUiThread(() -> recordStatus.setText("録音に失敗しました。 " + error.getMessage()));
        } finally {
            recorder.release();
            recording = false;
            double seconds = samples / 48000.0;
            boolean discard = discardRecording;
            discardRecording = false;
            if (discard && recordingFile != null) recordingFile.delete();
            runOnUiThread(() -> {
                recordButton.setText("録音を開始");
                if (discard) {
                    recordStatus.setText("未録音");
                    createVoiceButton.setEnabled(false);
                } else if (seconds >= 5) {
                    recordStatus.setText(String.format(Locale.JAPAN,
                            "録音済み（%.0f 秒）。名前を入れて声ファイルを作成してください", seconds));
                    createVoiceButton.setEnabled(true);
                } else if (seconds > 0) {
                    if (recordingFile != null) recordingFile.delete();
                    recordStatus.setText("録音が短すぎます。もう少し長く読み上げてください");
                }
            });
        }
    }

    private void createVoiceFromRecording() {
        if (recordingFile == null || !recordingFile.exists()) {
            recordStatus.setText("先に録音してください");
            return;
        }
        if (model().length() != modelBytes()) {
            recordStatus.setText("先にモデルを取り込んでください");
            return;
        }
        String name = cloneName.getText().toString().trim()
                .replaceAll("[^\\p{L}\\p{N}._-]", "_");
        if (name.isEmpty()) name = "clone-voice";
        File temporary = new File(voicesDir(), ".clone-" + System.nanoTime() + ".part");
        String voiceName = name;
        createVoiceButton.setEnabled(false);
        recordStatus.setText("声ファイルを作成中…");
        executor.execute(() -> {
            try {
                Process process = new ProcessBuilder(
                        new File(getApplicationInfo().nativeLibraryDir, "libirodori.so").getPath(),
                        "voice", "--model", model().getPath(),
                        recordingFile.getPath(), temporary.getPath())
                        .redirectErrorStream(true).start();
                StringBuilder log = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    for (String line; (line = reader.readLine()) != null;) log.append(line).append('\n');
                }
                int code = process.waitFor();
                if (code != 0 || !isVoiceFile(temporary)) {
                    temporary.delete();
                    throw new IOException("エンジンが終了コード " + code + " で終わりました");
                }
                File destination = uniqueVoiceFile(voiceName + ".voice.gguf");
                if (!temporary.renameTo(destination)) {
                    temporary.delete();
                    throw new IOException("声ファイルを保存できません");
                }
                recordingFile.delete();
                setWorkerDirty();
                runOnUiThread(() -> {
                    if (closed) return;
                    refreshVoices();
                    recordStatus.setText("声ファイル「" + destination.getName()
                            + "」を登録しました。声質リストから選べます");
                    createVoiceButton.setEnabled(true);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (closed) return;
                    recordStatus.setText("声ファイルの作成に失敗しました。 " + error.getMessage());
                    createVoiceButton.setEnabled(true);
                });
            }
        });
    }

    private String modelSizeText() {
        return String.format(Locale.JAPAN, "約%.2f GB", modelBytes() / 1000000000.0);
    }

    private void setModelChoicesEnabled(boolean enabled) {
        if (modelChoice != null) modelChoice.setEnabled(enabled);
        if (mainModelChoice != null) mainModelChoice.setEnabled(enabled);
    }

    private void selectModel(int position) {
        prefs.edit().putInt("model_index", position).apply();
        if (modelChoice != null && modelChoice.getSelectedItemPosition() != position) {
            modelChoice.setSelection(position);
        }
        if (modelUrl != null) modelUrl.setText(modelUrlFor(position));
        setWorkerDirty();
        updateModelStatus();
    }

    private void refreshMainModelChoice() {
        if (mainModelChoice == null) return;
        mainModelIndices.clear();
        java.util.List<String> names = new java.util.ArrayList<>();
        for (int i = 0; i < MODEL_FILES.length; i++) {
            if (new File(getFilesDir(), MODEL_FILES[i]).length() == MODEL_SIZES[i]) {
                mainModelIndices.add(i);
                names.add(MODEL_NAMES[i]);
            }
        }
        mainModelAdapter.clear();
        mainModelAdapter.addAll(names);
        mainModelAdapter.notifyDataSetChanged();
        int selected = mainModelIndices.indexOf(modelIndex());
        if (selected >= 0) mainModelChoice.setSelection(selected);
        int visibility = mainModelIndices.size() >= 2 ? View.VISIBLE : View.GONE;
        mainModelChoice.setVisibility(visibility);
        mainModelLabel.setVisibility(visibility);
    }

    private final android.os.Handler memoryHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean memoryUpdating;

    private void updateMemoryLabel() {
        if (memoryLabel == null) return;
        boolean show = prefs.getBoolean("show_detail_log", false);
        memoryLabel.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        android.app.ActivityManager manager =
                (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
        android.app.ActivityManager.MemoryInfo info =
                new android.app.ActivityManager.MemoryInfo();
        manager.getMemoryInfo(info);
        long appPss = android.os.Debug.getPss() / 1024;
        String workerText = "";
        Process process = worker;
        if (process != null && process.isAlive()) {
            try {
                int pid = workerPid;
                java.io.File[] entries = pid > 0 ? null
                        : new java.io.File("/proc").listFiles();
                if (entries != null) {
                    for (java.io.File entry : entries) {
                        if (!entry.getName().matches("[0-9]+")) continue;
                        try {
                            String cmdline = new String(java.nio.file.Files.readAllBytes(
                                    java.nio.file.Paths.get(entry.getPath(), "cmdline")),
                                    StandardCharsets.UTF_8);
                            if (cmdline.contains("libirodori.so")) {
                                pid = Integer.parseInt(entry.getName());
                                workerPid = pid;
                                break;
                            }
                        } catch (Exception ignored) {}
                    }
                }
                for (String line : java.nio.file.Files.readAllLines(
                        java.nio.file.Paths.get("/proc/" + pid + "/status"))) {
                    if (line.startsWith("VmRSS:")) {
                        long rssKb = Long.parseLong(line.replaceAll("[^0-9]", ""));
                        workerText = String.format(Locale.JAPAN,
                                "エンジン %d MB\n", rssKb / 1024);
                        break;
                    }
                }
            } catch (Exception ignored) {
                workerPid = -1; // rescan next time
            }
        }
        memoryLabel.setText(String.format(Locale.JAPAN,
                "メモリ アプリ %d MB / %s空き %d MB / 全体 %d MB%s",
                appPss, workerText, info.availMem / 1048576, info.totalMem / 1048576,
                info.lowMemory ? "（不足気味）" : ""));
    }

    private void startMemoryUpdates() {
        if (memoryUpdating) return;
        memoryUpdating = true;
        memoryHandler.post(new Runnable() {
            @Override public void run() {
                if (closed) { memoryUpdating = false; return; }
                updateMemoryLabel();
                memoryHandler.postDelayed(this, 1000);
            }
        });
    }

    private void updateModelStatus() {
        startMemoryUpdates();
        refreshMainModelChoice();
        boolean ready = model().length() == modelBytes();
        if (modelStatus != null) {
            modelStatus.setText(ready
                    ? "取り込み済み: " + modelName()
                    : "未取り込み（" + MODEL_NAMES[modelIndex()] + "、"
                            + modelSizeText() + "）");
        }
        if (modelShortcut != null) {
            modelShortcut.setVisibility(ready ? View.GONE : View.VISIBLE);
            modelShortcut.setText("モデルが未登録です。タップして登録してください\n"
                    + MODEL_NAMES[modelIndex()] + "（" + modelSizeText() + "）");
        }
        if (speak != null) speak.setEnabled(ready && !busy);
        if (deleteModel != null) deleteModel.setEnabled(ready && !busy);
        if (status != null && !busy) {
            status.setText(ready ? "読み上げできます"
                    : "設定ページで" + MODEL_NAMES[modelIndex()] + "モデル（"
                            + modelSizeText() + "）を登録してください");
        }
        if (decoder != null) {
            decoder.setEnabled(modelIsPdd());
            decoder.setAlpha(modelIsPdd() ? 1.0f : 0.4f);
        }
        if (stepsBar != null && stepsDefault != null) {
            boolean pdd = modelIsPdd();
            stepsDefault.setEnabled(!pdd);
            stepsDefault.setAlpha(pdd ? 0.4f : 1.0f);
            if (pdd) {
                stepsBar.setEnabled(false);
                stepsBar.setAlpha(0.4f);
            } else {
                applySliderLock(stepsBar, 8, stepsDefault.isChecked());
            }
        }
    }

    private void showModelProgress(long done, long total) {
        runOnUiThread(() -> {
            if (closed) return;
            modelProgress.setVisibility(View.VISIBLE);
            int percent = total > 0 ? (int) (done * 100 / total) : 0;
            modelProgress.setProgress(percent);
            modelStatus.setText(String.format(Locale.JAPAN,
                    "モデルを取り込み中… %d%%（%.0f / %.0f MB）",
                    percent, done / 1000000.0, total / 1000000.0));
        });
    }

    private void confirmDeleteModel() {
        if (busy || model().length() != modelBytes()) return;
        new AlertDialog.Builder(this)
                .setTitle("モデルを削除しますか？")
                .setMessage(MODEL_NAMES[modelIndex()] + "（" + modelSizeText()
                        + "）を削除します。再度使うにはダウンロードし直しが必要です。")
                .setPositiveButton("削除", (dialog, which) -> {
                    stopWorker();
                    boolean deleted = model().delete();
                    new File(getFilesDir(), modelName() + ".part").delete();
                    if (!deleted) {
                        updateModelStatus();
                        modelStatus.setText("モデルを削除できませんでした");
                        return;
                    }
                    // Switch to a remaining imported model if there is one.
                    for (int i = 0; i < MODEL_FILES.length; i++) {
                        if (new File(getFilesDir(), MODEL_FILES[i]).length()
                                == MODEL_SIZES[i]) {
                            selectModel(i);
                            return;
                        }
                    }
                    updateModelStatus();
                })
                .setNegativeButton("キャンセル", null)
                .show();
    }

    private void downloadModelFromUrl() {
        String url = modelUrl.getText().toString().trim();
        if (!url.startsWith("https://")) {
            settingsStatus.setText("https:// で始まるモデルURLを入力してください");
            return;
        }
        int index = modelIndex();
        prefs.edit().putString("model_url_" + index, url).apply();
        downloadModel.setEnabled(false);
        importModel.setEnabled(false);
        setModelChoicesEnabled(false);
        executor.execute(() -> {
            // Keep the .part file so a failed download can resume with a
            // Range request instead of starting over.
            File temporary = new File(getFilesDir(), MODEL_FILES[index] + ".part");
            Exception failure = null;
            for (int attempt = 0; attempt < 6 && failure == null; attempt++) {
                try {
                    downloadModelPart(url, temporary, index);
                    MessageDigest digest = MessageDigest.getInstance("SHA-256");
                    long size = 0;
                    try (InputStream source = new BufferedInputStream(new FileInputStream(temporary))) {
                        byte[] buffer = new byte[1024 * 1024];
                        for (int count; (count = source.read(buffer)) != -1;) {
                            size += count;
                            digest.update(buffer, 0, count);
                        }
                    }
                    verifyAndInstallModel(temporary, size, digest, index);
                    return;
                } catch (IOException error) {
                    if (closed) return;
                    if (error.getMessage() != null
                            && (error.getMessage().startsWith("指定の")
                                    || error.getMessage().matches("HTTP 4.."))) {
                        failure = error; // permanent: retrying cannot help
                    } else if (temporary.length() >= MODEL_SIZES[index]) {
                        failure = error; // complete but wrong content
                    } else if (attempt == 5) {
                        failure = error;
                    } else {
                        runOnUiThread(() -> {
                            if (!closed) settingsStatus.setText(
                                    "接続が切れました。続きから再開します…");
                        });
                        try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
                    }
                } catch (Exception error) {
                    failure = error;
                }
            }
            Exception error = failure;
            boolean resumable = temporary.length() > 0
                    && temporary.length() < MODEL_SIZES[index];
            runOnUiThread(() -> {
                if (closed) return;
                settingsStatus.setText("モデルのダウンロードに失敗しました。 "
                        + error.getMessage()
                        + (resumable
                                ? "（途中まで保存してあります。再度押すと続きから再開します）"
                                : ""));
                modelProgress.setVisibility(View.GONE);
                downloadModel.setEnabled(true);
                importModel.setEnabled(true);
                setModelChoicesEnabled(true);
                updateModelStatus();
            });
        });
    }

    private void downloadModelPart(String url, File temporary, int index) throws Exception {
        long existing = temporary.length();
        if (existing > MODEL_SIZES[index]) {
            temporary.delete();
            existing = 0;
        }
        if (existing == MODEL_SIZES[index]) return;
        java.net.HttpURLConnection connection =
                (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        connection.setInstanceFollowRedirects(true);
        connection.setConnectTimeout(30000);
        connection.setReadTimeout(60000);
        if (existing > 0) connection.setRequestProperty("Range", "bytes=" + existing + "-");
        int code = connection.getResponseCode();
        if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
        boolean append = existing > 0 && code == 206;
        long size = append ? existing : 0;
        try (InputStream source = new BufferedInputStream(connection.getInputStream());
             OutputStream destination = new BufferedOutputStream(
                     new FileOutputStream(temporary, append))) {
            byte[] buffer = new byte[1024 * 1024];
            for (int count; (count = source.read(buffer)) != -1;) {
                if (closed) throw new InterruptedIOException();
                size += count;
                if (size > MODEL_SIZES[index]) throw new IOException("モデルのサイズが一致しません");
                destination.write(buffer, 0, count);
                showModelProgress(size, MODEL_SIZES[index]);
            }
        }
        if (size < MODEL_SIZES[index]) throw new IOException("ダウンロードが途中で終わりました");
    }

    private void verifyAndInstallModel(File temporary, long size, MessageDigest digest, int index)
            throws Exception {
        StringBuilder hash = new StringBuilder();
        for (byte b : digest.digest()) {
            hash.append(Character.forDigit((b & 0xff) >> 4, 16));
            hash.append(Character.forDigit(b & 0xf, 16));
        }
        if (size != MODEL_SIZES[index] || !MODEL_HASHES[index].contentEquals(hash)) {
            // A full-size but wrong .part would otherwise fail forever.
            temporary.delete();
            throw new IOException("指定の Irodori Q8_0 モデルではありません");
        }
        if (!temporary.renameTo(new File(getFilesDir(), MODEL_FILES[index])))
            throw new IOException("モデルを保存できません");
        runOnUiThread(() -> {
            if (closed) return;
            setWorkerDirty();
            modelProgress.setVisibility(View.GONE);
            downloadModel.setEnabled(true);
            importModel.setEnabled(true);
            setModelChoicesEnabled(true);
            settingsStatus.setText("モデルを登録しました");
            updateModelStatus();
            warmUp();
        });
    }

    private String displayNameFor(String id, String fallback) {
        return prefs.getString("voice_name_" + id, fallback);
    }

    private void renameVoice(String id, String current) {
        EditText field = new EditText(this);
        field.setText(current);
        field.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("表示名を変更")
                .setView(field)
                .setPositiveButton("保存", (dialog, which) -> {
                    String name = field.getText().toString().trim();
                    if (!name.isEmpty()) {
                        prefs.edit().putString("voice_name_" + id, name).apply();
                        refreshVoices();
                    }
                })
                .setNegativeButton("キャンセル", null)
                .show();
    }

    private void rebuildVoiceList() {
        if (voiceList == null) return;
        voiceList.removeAllViews();
        String selected = prefs.getString("voice", "none");
        for (int i = 0; i < voiceNames.size(); i++) {
            String id = voiceIds.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(8), dp(12), dp(8));
            row.setBackground(surface(Color.WHITE));
            TextView name = label(voiceNames.get(i)
                    + (id.equals(selected) ? "（使用中）" : ""), 16);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            Button use = button("使う", TEAL, Color.WHITE);
            use.setEnabled(!id.equals(selected));
            use.setOnClickListener(view -> {
                prefs.edit().putString("voice", id).apply();
                refreshVoices();
            });
            row.addView(use);
            Button rename = button("名前変更", 0xffdcece6, INK);
            String currentName = voiceNames.get(i);
            rename.setOnClickListener(view -> renameVoice(id, currentName));
            LinearLayout.LayoutParams renameParams = new LinearLayout.LayoutParams(-2, -2);
            renameParams.leftMargin = dp(6);
            row.addView(rename, renameParams);
            if (voiceNames.size() > 1) {
                Button delete = button("削除", 0xffdcece6, INK);
                delete.setOnClickListener(view -> view.post(() -> deleteVoice(id)));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
                params.leftMargin = dp(6);
                row.addView(delete, params);
            }
            addTo(voiceList, row, i == 0 ? 0 : 6);
        }
    }

    private void deleteVoice(String id) {
        try {
            deleteVoiceInner(id);
        } catch (Throwable error) {
            android.util.Log.e("Irodori", "deleteVoice failed", error);
            settingsStatus.setText("削除でエラー: " + error);
        }
    }

    private void deleteVoiceInner(String id) {
        if (voiceNames.size() <= 1) {
            settingsStatus.setText("声は最低1つ必要です");
            return;
        }
        boolean removed;
        if (id.startsWith("custom:")) {
            removed = new File(voicesDir(), id.substring("custom:".length())).delete();
        } else {
            java.util.Set<String> hidden = new java.util.HashSet<>(
                    prefs.getStringSet("hidden_voices", new java.util.HashSet<>()));
            hidden.add(id);
            prefs.edit().putStringSet("hidden_voices", hidden).apply();
            removed = true;
        }
        if (removed) {
            setWorkerDirty();
            refreshVoices();
            settingsStatus.setText("声を削除しました。次回読み上げ時に反映されます");
        } else {
            settingsStatus.setText("声を削除できませんでした");
        }
    }

    private File model() { return new File(getFilesDir(), modelName()); }

    private File voicesDir() {
        File dir = new File(getFilesDir(), "voices");
        dir.mkdirs();
        return dir;
    }

    private void refreshVoices() {
        List<String> names = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        java.util.Set<String> hidden = prefs.getStringSet("hidden_voices",
                new java.util.HashSet<>());
        for (int i = 0; i < PRESETS.length; i++) {
            if (hidden.contains(VOICES[i])) continue;
            names.add(displayNameFor(VOICES[i], PRESETS[i]));
            ids.add(VOICES[i]);
        }
        File[] files = voicesDir().listFiles((dir, name) -> name.endsWith(".voice.gguf"));
        if (files != null) {
            Arrays.sort(files);
            for (File file : files) {
                String name = file.getName();
                if (hidden.contains("custom:" + name)) continue;
                names.add(displayNameFor("custom:" + name,
                        name.substring(0, name.length() - ".voice.gguf".length())));
                ids.add("custom:" + name);
            }
        }
        voiceNames.clear();
        voiceNames.addAll(names);
        voiceIds.clear();
        voiceIds.addAll(ids);
        int index = voiceIds.indexOf(prefs.getString("voice", "none"));
        if (index < 0 && !voiceIds.isEmpty()) {
            index = 0;
            prefs.edit().putString("voice", voiceIds.get(0)).apply();
        }
        voiceAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, new ArrayList<>(voiceNames));
        voice.setAdapter(voiceAdapter);
        if (!voiceIds.isEmpty()) voice.setSelection(Math.max(index, 0));
        rebuildVoiceList();
    }

    private Spinner optionSpinner(LinearLayout page, String[] values, String key, String fallback) {
        Spinner spinner = new Spinner(this);
        spinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, values));
        spinner.setMinimumHeight(dp(48));
        int index = Arrays.asList(values).indexOf(prefs.getString(key, fallback));
        spinner.setSelection(index >= 0 ? index : 0);
        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,
                    View view, int position, long id) {
                String value = values[position];
                if (!value.equals(prefs.getString(key, fallback))) {
                    prefs.edit().putString(key, value).apply();
                    if (key.equals("threads") || key.equals("precision")) setWorkerDirty();
                }
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        addTo(page, spinner, 2);
        return spinner;
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) return cursor.getString(column);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private boolean isVoiceFile(File file) {
        if (file.length() < 16 || file.length() > 64L * 1024 * 1024) return false;
        try (java.io.DataInputStream source = new java.io.DataInputStream(
                new BufferedInputStream(new FileInputStream(file)))) {
            byte[] magic = new byte[4];
            source.readFully(magic);
            if (magic[0] != 'G' || magic[1] != 'G' || magic[2] != 'U' || magic[3] != 'F') return false;
            readIntLE(source);  // version
            long tensors = readLongLE(source);
            long entries = readLongLE(source);
            if (tensors < 1 || tensors > 64 || entries < 0 || entries > 256) return false;
            boolean architecture = false;
            for (long i = 0; i < entries; i++) {
                String key = readStringLE(source);
                int type = readIntLE(source);
                Object value = readValueLE(source, type);
                if (key.equals("general.architecture")) {
                    architecture = "irodori-tts-voice".equals(value);
                }
            }
            if (!architecture) return false;
            for (long i = 0; i < tensors; i++) {
                String name = readStringLE(source);
                int dims = readIntLE(source);
                if (dims < 0 || dims > 4) return false;
                long[] shape = new long[dims];
                for (int d = 0; d < dims; d++) shape[d] = readLongLE(source);
                int type = readIntLE(source);
                readLongLE(source);  // offset
                if (name.equals("latent")) {
                    return dims == 2 && shape[0] == 32 && shape[1] >= 1 && shape[1] <= 3000
                            && type == 0;
                }
            }
            return false;
        } catch (Exception error) {
            return false;
        }
    }

    private int readIntLE(java.io.DataInputStream source) throws IOException {
        return Integer.reverseBytes(source.readInt());
    }

    private long readLongLE(java.io.DataInputStream source) throws IOException {
        return Long.reverseBytes(source.readLong());
    }

    private String readStringLE(java.io.DataInputStream source) throws IOException {
        long length = readLongLE(source);
        if (length < 0 || length > 65536) throw new IOException("文字列が長すぎます");
        byte[] bytes = new byte[(int) length];
        source.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private Object readValueLE(java.io.DataInputStream source, int type) throws IOException {
        switch (type) {
            case 0: case 1: case 7: return source.readByte();
            case 2: case 3: return Short.reverseBytes(source.readShort());
            case 4: case 5: return readIntLE(source);
            case 6: return Float.intBitsToFloat(readIntLE(source));
            case 8: return readStringLE(source);
            case 9: {
                int elementType = readIntLE(source);
                long count = readLongLE(source);
                if (count < 0 || count > 65536) throw new IOException("配列が長すぎます");
                Object last = null;
                for (long i = 0; i < count; i++) last = readValueLE(source, elementType);
                return last;
            }
            case 10: case 11: return readLongLE(source);
            case 12: return Double.longBitsToDouble(readLongLE(source));
            default: throw new IOException("未知の型です");
        }
    }

    private File uniqueVoiceFile(String name) {
        File destination = new File(voicesDir(), name);
        if (!destination.exists()) return destination;
        String base = name.endsWith(".voice.gguf")
                ? name.substring(0, name.length() - ".voice.gguf".length()) : name;
        for (int i = 2; ; i++) {
            destination = new File(voicesDir(), base + "-" + i + ".voice.gguf");
            if (!destination.exists()) return destination;
        }
    }

    private void importVoices(Intent data) {
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                uris.add(data.getClipData().getItemAt(i).getUri());
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.isEmpty()) return;
        settingsStatus.setText("声ファイルを取り込み中…");
        executor.execute(() -> {
            int imported = 0;
            String failure = null;
            for (Uri uri : uris) {
                try {
                    String name = displayName(uri);
                    if (name == null || name.isEmpty()) name = "voice-" + System.currentTimeMillis();
                    if (!name.endsWith(".voice.gguf")) {
                        int dot = name.lastIndexOf('.');
                        if (dot > 0) name = name.substring(0, dot);
                        name = name + ".voice.gguf";
                    }
                    name = name.replaceAll("[^\\p{L}\\p{N}._-]", "_");
                    File temporary = new File(voicesDir(), ".import-" + System.nanoTime() + ".part");
                    try (InputStream source = getContentResolver().openInputStream(uri);
                         OutputStream output = new BufferedOutputStream(new FileOutputStream(temporary))) {
                        if (source == null) throw new IOException("ファイルを開けません");
                        byte[] buffer = new byte[65536];
                        long size = 0;
                        for (int count; (count = source.read(buffer)) != -1;) {
                            size += count;
                            if (size > 64L * 1024 * 1024) throw new IOException("声ファイルが大きすぎます");
                            output.write(buffer, 0, count);
                        }
                        if (size == 0) throw new IOException("声ファイルが空です");
                    }
                    if (!isVoiceFile(temporary)) {
                        temporary.delete();
                        throw new IOException("このモデルで使える声ファイルではありません");
                    }
                    File destination = uniqueVoiceFile(name);
                    if (!temporary.renameTo(destination)) {
                        temporary.delete();
                        throw new IOException("声ファイルを保存できません");
                    }
                    imported++;
                } catch (Exception error) {
                    failure = error.getMessage();
                }
            }
            int count = imported;
            String message = failure;
            runOnUiThread(() -> {
                if (closed) return;
                if (count > 0) {
                    setWorkerDirty();
                    refreshVoices();
                    settingsStatus.setText(count + "件の声ファイルを登録しました。次回読み上げ時に反映されます");
                } else {
                    settingsStatus.setText("声ファイルの登録に失敗しました。 " + message);
                }
            });
        });
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        if (request == 2) {
            importVoices(data);
            return;
        }
        if (request == 3) {
            if (data.getData() == null) return;
            Uri destination = data.getData();
            executor.execute(() -> {
                try (InputStream source = new FileInputStream(new File(getCacheDir(), "speech.wav"));
                     OutputStream output = getContentResolver().openOutputStream(destination)) {
                    if (output == null) throw new IOException("保存先を開けません");
                    byte[] buffer = new byte[65536];
                    for (int count; (count = source.read(buffer)) != -1;) {
                        output.write(buffer, 0, count);
                    }
                    runOnUiThread(() -> status.setText("音声を保存しました"));
                } catch (Exception error) {
                    runOnUiThread(() -> status.setText("音声を保存できませんでした"));
                }
            });
            return;
        }
        if (request != 1 || data.getData() == null) return;
        int index = modelIndex();
        importModel.setEnabled(false);
        downloadModel.setEnabled(false);
        setModelChoicesEnabled(false);
        settingsStatus.setText("モデルを取り込み中…");
        showModelProgress(0, MODEL_SIZES[index]);
        executor.execute(() -> {
            File temporary = new File(getFilesDir(), MODEL_FILES[index] + ".part");
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                long size = 0;
                try (InputStream source = getContentResolver().openInputStream(data.getData());
                     OutputStream destination = new BufferedOutputStream(new FileOutputStream(temporary))) {
                    if (source == null) throw new IOException("ファイルを開けません");
                    byte[] buffer = new byte[1024 * 1024];
                    for (int count; (count = source.read(buffer)) != -1;) {
                        if (closed) throw new InterruptedIOException();
                        size += count;
                        if (size > MODEL_SIZES[index]) throw new IOException("モデルのサイズが一致しません");
                        digest.update(buffer, 0, count);
                        destination.write(buffer, 0, count);
                        showModelProgress(size, MODEL_SIZES[index]);
                    }
                }
                verifyAndInstallModel(temporary, size, digest, index);
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (closed) return;
                    importModel.setEnabled(true);
                    downloadModel.setEnabled(true);
                    setModelChoicesEnabled(true);
                    modelProgress.setVisibility(View.GONE);
                    settingsStatus.setText("モデルの取り込みに失敗しました。 " + error.getMessage());
                    updateModelStatus();
                });
            } finally {
                temporary.delete();
            }
        });
    }

    private void warmUp() {
        busy = true;
        speak.setEnabled(false);
        setModelChoicesEnabled(false);
        status.setText("モデルを読み込み中…");
        executor.execute(() -> {
            try {
                connect();
                runOnUiThread(() -> {
                    if (closed) return;
                    busy = false;
                    speak.setEnabled(true);
                    setModelChoicesEnabled(true);
                    status.setText("読み上げできます");
                });
            } catch (Exception error) {
                reportError(error, generationSeq);
            }
        });
    }

    private void connect() throws Exception {
        try {
            connect(new java.util.HashSet<>());
            return;
        } catch (Exception error) {
            stopWorker();
            File[] custom = voicesDir().listFiles((dir, name) -> name.endsWith(".voice.gguf"));
            if (custom == null || custom.length == 0) throw error;
            Arrays.sort(custom);
            // A registered voice the engine cannot load must not take the other voices
            // down with it. Put back each voice the engine accepts, one at a time, so
            // only the unusable voices stay excluded.
            java.util.Set<String> included = new java.util.HashSet<>();
            for (File file : custom) {
                java.util.Set<String> trialIncluded = new java.util.HashSet<>(included);
                trialIncluded.add(file.getName());
                java.util.Set<String> excluded = new java.util.HashSet<>();
                for (File other : custom) {
                    if (!trialIncluded.contains(other.getName())) excluded.add(other.getName());
                }
                try {
                    stopWorker();
                    connect(excluded);
                    included = trialIncluded;
                } catch (Exception retryError) {
                    stopWorker();
                }
            }
            java.util.Set<String> excluded = new java.util.HashSet<>();
            for (File file : custom) {
                if (!included.contains(file.getName())) excluded.add(file.getName());
            }
            connect(excluded);
            if (!excluded.isEmpty()) {
                java.util.List<String> names = new ArrayList<>(excluded);
                java.util.Collections.sort(names);
                String joined = String.join("、", names);
                runOnUiThread(() -> {
                    if (!closed) status.setText(
                            "使えない声ファイル（" + joined + "）を除いて起動しました");
                });
            }
        }
    }

    private void stopWorker() {
        workerPid = -1;
        if (worker != null) {
            worker.destroy();
            worker = null;
        }
        workerDirty = true;
    }

    private void connect(java.util.Set<String> excludedVoices) throws Exception {
        if (worker != null && worker.isAlive() && !workerDirty) return;
        if (worker != null) {
            worker.destroy();
            worker = null;
            workerPid = -1;
        }
        List<String> args = new ArrayList<>(Arrays.asList(
                new File(getApplicationInfo().nativeLibraryDir, "libirodori.so").getPath(),
                "worker", model().getPath(),
                "--threads", prefs.getString("threads", "4"),
                "--precision", prefs.getString("precision", "int8")));
        for (int i = 0; i < VOICE_FILES.length; i++) {
            File file = new File(getFilesDir(), VOICE_FILES[i]);
            try (InputStream source = getAssets().open(VOICE_FILES[i]);
                 OutputStream destination = new FileOutputStream(file)) {
                byte[] buffer = new byte[8192];
                for (int count; (count = source.read(buffer)) != -1;) destination.write(buffer, 0, count);
            }
            args.add("--add-voice");
            args.add(VOICES[i + 1] + "=" + file.getPath());
        }
        File[] custom = voicesDir().listFiles((dir, name) -> name.endsWith(".voice.gguf"));
        if (custom != null) {
            Arrays.sort(custom);
            for (File file : custom) {
                if (excludedVoices.contains(file.getName())) continue;
                if (!isVoiceFile(file)) continue;
                args.add("--add-voice");
                args.add("custom:" + file.getName() + "=" + file.getPath());
            }
        }
        String[] command = args.toArray(new String[0]);
        Process process = new ProcessBuilder(command)
                .redirectError(new File(getCacheDir(), "worker.log")).start();
        worker = process;
        if (closed) {
            process.destroy();
            throw new InterruptedIOException();
        }
        responses = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
        requests = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
        JSONObject ready = response();
        if (!"ready".equals(ready.optString("type"))) throw workerError(ready);
        sampleRate = ready.getJSONObject("model").getInt("sample_rate");
        workerDirty = false;
        runOnUiThread(() -> {
            if (reflectSettings != null) reflectSettings.setVisibility(View.GONE);
        });
    }

    private final android.content.BroadcastReceiver stopReceiver =
            new android.content.BroadcastReceiver() {
                @Override public void onReceive(android.content.Context context, Intent intent) {
                    stop.performClick();
                }
            };

    private void requestNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1 && grantResults.length > 0
                && grantResults[0] != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
            String note = "通知なしで再生します（停止ボタンは出ません）";
            if (settingsStatus != null) settingsStatus.setText(note);
            if (status != null) status.setText(note);
        }
    }

    private void startPlaybackService() {
        if (!prefs.getBoolean("background_playback", true)) return;
        requestNotificationPermission();
        Intent intent = new Intent(this, PlaybackService.class);
        if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent);
        else startService(intent);
    }

    private void stopPlaybackService() {
        stopService(new Intent(this, PlaybackService.class));
    }

    private void synthesize() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            input.setError("文章を入力してください");
            return;
        }
        String selected = voiceIds.get(voice.getSelectedItemPosition());
        prefs.edit().putString("voice", selected).apply();
        String instructionText = instructions.getText().toString().trim();
        boolean useSeed = !seedRandom.isChecked();
        int seedValueInt = seedBar.getProgress();
        boolean useSteps = !stepsDefault.isChecked();
        int stepsValueInt = stepsBar.getProgress();
        boolean useSpeed = !speedDefault.isChecked();
        double speedValueDouble = speedBar.getProgress() / 100.0;
        boolean useDuration = !durationDefault.isChecked();
        double durationValueDouble = durationBar.getProgress() / 100.0;
        String languageText = (String) language.getSelectedItem();
        boolean keepTailValue = keepTail.isChecked();
        releasePlayer();
        playStopped = false;
        generationCancelled = false;
        generating = true;
        final int genSeq = ++generationSeq;
        playQueue.clear();
        stop.setEnabled(true);
        saveAudio.setEnabled(false);
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(), 0);
        boolean pdd = modelIsPdd();
        String decoderKey = prefs.getString("decoder", "original");
        busy = true;
        streamingEnabled = prefs.getBoolean("streaming", true);
        bufferSeconds = streamingEnabled ? prefs.getInt("buffer_seconds", 5) : 0;
        startPlaybackService();
        speak.setEnabled(false);
        setModelChoicesEnabled(false);
        status.setText("音声を生成中…");
        timing.setText("生成時間  —\n音声の長さ  —");
        executor.execute(() -> {
            try {
                connect();
                // The engine refuses long text in the voice "none" because each
                // split part would draw its own voice. Split here and reuse one
                // seed so the standard voice keeps the same voice throughout.
                java.util.List<String[]> parts = new java.util.ArrayList<>();
                if ("none".equals(selected) && text.length() > 80) {
                    for (String paragraph : text.split("\\n+")) {
                        for (String sentence : paragraph.split("(?<=[。！？!?])")) {
                            String part = sentence.trim();
                            // Split very long sentences at commas / by length
                            // so the engine does not refuse them.
                            while (part.length() > 80) {
                                int cut = part.lastIndexOf('、', 80);
                                if (cut < 30) cut = 79;
                                parts.add(new String[]{part.substring(0, cut + 1).trim(), "0.3"});
                                part = part.substring(cut + 1).trim();
                            }
                            if (!part.isEmpty()) parts.add(new String[]{part, "0.3"});
                        }
                        if (!parts.isEmpty()) parts.get(parts.size() - 1)[1] = "0.7";
                    }
                }
                if (parts.isEmpty()) parts.add(new String[]{text, "0"});
                int seed = useSeed ? seedValueInt
                        : (parts.size() > 1 ? new java.util.Random().nextInt(100000) : -1);
                long start = SystemClock.elapsedRealtime();
                File wav = new File(getCacheDir(), "speech.wav");
                int samples = 0;
                java.util.Map<String, double[]> stageTotals = new java.util.HashMap<>();
                try (RandomAccessFile output = new RandomAccessFile(wav, "rw")) {
                    output.setLength(0);
                    output.seek(44);
                    byte[] previousPcm = null;
                    String previousText = null;
                    for (int i = 0; i < parts.size(); i++) {
                      for (int attempt = 0; attempt < 2; attempt++) {
                        // Continue from the previous sentence so the standard
                        // voice does not change between sentences. The same
                        // seed alone does not fix the voice across texts.
                        boolean continuation = previousPcm != null && attempt == 0;
                        String id = Integer.toString(++requestId);
                        JSONObject request = new JSONObject().put("type", "synthesize").put("id", id)
                                .put("text", parts.get(i)[0]).put("voice", selected)
                                .put("language", languageText).put("keep_tail", keepTailValue);
                        if (!instructionText.isEmpty()) request.put("instructions", instructionText);
                        if (seed >= 0) request.put("seed", seed);
                        if (useSteps && !pdd) request.put("steps", stepsValueInt);
                        if (pdd) request.put("codec_decoder", decoderKey);
                        if (useSpeed) request.put("speed", speedValueDouble);
                        if (useDuration) request.put("duration_scale", durationValueDouble);
                        if (continuation) {
                            request.put("sample_rate", sampleRate)
                                    .put("original_text", previousText);
                            int seq = 0;
                            for (int offset = 0; offset < previousPcm.length; offset += 96000) {
                                int length = Math.min(96000, previousPcm.length - offset);
                                JSONObject chunk = new JSONObject().put("type", "chunk")
                                        .put("id", id).put("seq", seq++)
                                        .put("pcm", Base64.encodeToString(
                                                previousPcm, offset, length, Base64.NO_WRAP));
                                requests.write(chunk.toString());
                                requests.newLine();
                            }
                        }
                        requests.write(request.toString());
                        requests.newLine();
                        requests.flush();
                        int partSamples = 0;
                        java.io.ByteArrayOutputStream partPcm =
                                new java.io.ByteArrayOutputStream();
                        boolean retryPlain = false;
                        while (true) {
                            if (generationCancelled) throw new InterruptedIOException();
                            JSONObject message = response();
                            if (!id.equals(message.optString("id"))) throw workerError(message);
                            String type = message.getString("type");
                            if ("chunk".equals(type)) {
                                byte[] pcm = Base64.decode(message.getString("pcm"), Base64.DEFAULT);
                                output.write(pcm);
                                streamChunk(pcm);
                                partPcm.write(pcm);
                                partSamples += pcm.length / 2;
                            } else if ("end".equals(type)) {
                                if (message.getInt("samples") != partSamples) {
                                    throw new IOException("音声データが不完全です");
                                }
                                addStages(stageTotals, message);
                                break;
                            } else if (continuation && partSamples == 0
                                    && message.toString().contains("continue")) {
                                // Engine without continuation support: retry plain.
                                retryPlain = true;
                                break;
                            } else {
                                throw workerError(message);
                            }
                        }
                        if (retryPlain) continue;
                        // Anchor every later sentence to the first one;
                        // chaining sentence to sentence drifts over time.
                        if (previousPcm == null) {
                            previousPcm = partPcm.toByteArray();
                            previousText = parts.get(i)[0];
                        }
                        samples += partSamples;
                        if (i + 1 < parts.size()) {
                            int silence = (int) (Double.parseDouble(parts.get(i)[1]) * sampleRate);
                            byte[] zeros = new byte[silence * 2];
                            output.write(zeros);
                            streamChunk(zeros);
                            samples += silence;
                        }
                        break;
                      }
                    }
                    if (samples <= 0) throw new IOException("音声データが不完全です");
                    writeHeader(output, samples * 2, sampleRate);
                }
                double seconds = (SystemClock.elapsedRealtime() - start) / 1000.0;
                double duration = (double) samples / sampleRate;
                String log = formatStages(stageTotals);
                generating = false;
                if (!streamingEnabled) {
                    try (InputStream source = new BufferedInputStream(new FileInputStream(wav))) {
                        long skipped = 0;
                        while (skipped < 44) {
                            long step = source.skip(44 - skipped);
                            if (step <= 0) break;
                            skipped += step;
                        }
                        byte[] buffer = new byte[sampleRate * 2];
                        int filled = 0;
                        for (int count; (count = source.read(
                                buffer, filled, buffer.length - filled)) != -1;) {
                            filled += count;
                            int even = filled & ~1; // keep 16-bit samples aligned
                            if (even == buffer.length || even > 0 && count == 0) {
                                if (playStopped) break;
                                streamChunkNow(java.util.Arrays.copyOf(buffer, even));
                                System.arraycopy(buffer, even, buffer, 0, filled - even);
                                filled -= even;
                            }
                        }
                        if (filled >= 2 && !playStopped) {
                            streamChunkNow(java.util.Arrays.copyOf(buffer, filled & ~1));
                        }
                    }
                }
                while (!playQueue.offer(new byte[0], 100,
                        java.util.concurrent.TimeUnit.MILLISECONDS) && !playStopped) {
                }
                runOnUiThread(() -> showTiming(seconds, duration, log));
            } catch (Exception error) {
                reportError(error, genSeq);
            }
        });
    }

    private JSONObject response() throws Exception {
        String line = responses.readLine();
        if (line == null) throw new EOFException("音声合成エンジンが終了しました");
        return new JSONObject(line);
    }

    private IOException workerError(JSONObject message) {
        JSONObject error = message.optJSONObject("error");
        return new IOException(error == null ? "音声合成エンジンの応答を確認できません" : error.optString("message"));
    }

    private void reportError(Exception error, int seq) {
        if (seq != generationSeq) return; // stale thread from a cancelled run
        generating = false;
        if (generationCancelled) {
            stopPlaybackService();
            runOnUiThread(() -> {
                if (closed) return;
                busy = false;
                speak.setEnabled(model().length() == modelBytes());
                setModelChoicesEnabled(true);
                status.setText("停止しました");
            });
            return;
        }
        playStopped = true;
        stopPlaybackService();
        Process process = worker;
        worker = null;
        workerPid = -1;
        if (process != null) process.destroy();
        android.util.Log.e("Irodori", "Synthesis failed", error);
        runOnUiThread(() -> {
            if (closed) return;
            busy = false;
            speak.setEnabled(model().length() == modelBytes());
            setModelChoicesEnabled(true);
            status.setText("処理に失敗しました。 " + error.getMessage());
        });
    }

    private void addStages(java.util.Map<String, double[]> totals, JSONObject message) {
        try {
            JSONObject stages = message.getJSONObject("stages");
            java.util.Iterator<String> keys = stages.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                org.json.JSONArray values = stages.getJSONArray(key);
                double[] total = totals.computeIfAbsent(key, k -> new double[2]);
                total[0] += values.getDouble(0);
                total[1] += values.getDouble(1);
            }
        } catch (Exception ignored) {}
    }

    private String formatStages(java.util.Map<String, double[]> totals) {
        String[][] names = {{"text", "テキスト"}, {"duration", "長さ予測"},
                {"prepare", "準備"}, {"history", "前の音声"}, {"sampling", "サンプリング"},
                {"codec", "デコード"}};
        StringBuilder out = new StringBuilder();
        for (String[] name : names) {
            double[] values = totals.get(name[0]);
            if (values == null) continue;
            out.append(String.format(Locale.JAPAN, "%s %.2f秒 (%.1f GMAC)\n",
                    name[1], values[0], values[1] / 1e9));
        }
        return out.toString().trim();
    }


    private void writeFully(AudioTrack track, byte[] data) {
        // AudioTrack.write may accept only part of a large chunk; dropping
        // the rest makes playback skip ahead like fast-forward.
        int offset = 0;
        while (offset < data.length && !playStopped) {
            int written = track.write(data, offset, data.length - offset);
            if (written <= 0) {
                try { Thread.sleep(20); } catch (InterruptedException e) { return; }
                continue;
            }
            offset += written;
        }
    }

    private void streamChunk(byte[] pcm) {
        if (!streamingEnabled) return; // play the finished file instead
        streamChunkNow(pcm);
    }

    private void streamChunkNow(byte[] pcm) {
        if (playStopped) return;
        if (track == null) {
            int minBuffer = AudioTrack.getMinBufferSize(sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(Math.max(minBuffer, sampleRate))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            track.setPlaybackRate(sampleRate);
            AudioTrack playing = track;
            Thread writer = new Thread(() -> {
                try {
                    long writtenFrames = 0;
                    java.util.List<byte[]> buffered = new java.util.ArrayList<>();
                    long bufferedFrames = 0;
                    boolean started = false;
                    while (true) {
                        byte[] data = playQueue.take();
                        if (data.length == 0) {
                            for (byte[] part : buffered) {
                                if (playing.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) {
                                    playing.play();
                                }
                                writeFully(playing, part);
                                writtenFrames += part.length / 2;
                            }
                            break;
                        }
                        if (playStopped) continue;
                        if (!started) {
                            // Pre-buffer so slow generation does not starve
                            // playback in the middle of a long text.
                            buffered.add(data);
                            bufferedFrames += data.length / 2;
                            if (bufferedFrames < sampleRate * (long) bufferSeconds) continue;
                            started = true;
                            for (byte[] part : buffered) {
                                if (playing.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) {
                                    playing.play();
                                }
                                writeFully(playing, part);
                                writtenFrames += part.length / 2;
                            }
                            buffered.clear();
                            continue;
                        }
                        writeFully(playing, data);
                        writtenFrames += data.length / 2;
                    }
                    if (!playStopped) {
                        // Wait until every written frame has actually played.
                        while (!playStopped
                                && (playing.getPlaybackHeadPosition() & 0xffffffffL) < writtenFrames) {
                            Thread.sleep(50);
                        }
                        runOnUiThread(() -> {
                            if (!closed && !playStopped) finishPlayback("再生が完了しました");
                        });
                    }
                } catch (Exception ignored) {
                    runOnUiThread(() -> {
                        if (!closed && !playStopped) finishPlayback("再生が完了しました");
                    });
                }
            });
            writer.setDaemon(true);
            writer.start();
            runOnUiThread(() -> {
                if (closed) return;
                status.setText("再生中");
                stop.setEnabled(true);
            });
        }
        try {
            while (!playQueue.offer(pcm, 100,
                    java.util.concurrent.TimeUnit.MILLISECONDS) && !playStopped) {
            }
        } catch (InterruptedException ignored) {
        }
    }

    private void showTiming(double seconds, double duration, String stageLog) {
        if (closed) return;
        String text = String.format(Locale.JAPAN, "生成時間  %.2f 秒\n音声の長さ  %.2f 秒", seconds, duration);
        if (prefs.getBoolean("show_detail_log", false) && !stageLog.isEmpty()) {
            text += "\n" + stageLog;
        }
        timing.setText(text);
        busy = false;
        speak.setEnabled(model().length() == modelBytes());
        setModelChoicesEnabled(true);
        if (saveAudio != null) saveAudio.setEnabled(true);
    }

    private void finishPlayback(String message) {
        stopPlaybackService();
        releasePlayer();
        busy = false;
        speak.setEnabled(model().length() == modelBytes());
        setModelChoicesEnabled(true);
        status.setText(message);
    }

    private void releasePlayer() {
        if (track != null) {
            playStopped = true;
            try { track.pause(); track.flush(); } catch (Exception ignored) {}
            track.release();
            track = null;
            playQueue.clear();
        }
        stop.setEnabled(false);
    }

    private static void writeHeader(RandomAccessFile output, int bytes, int rate) throws IOException {
        output.seek(0);
        output.writeBytes("RIFF");
        output.writeInt(Integer.reverseBytes(bytes + 36));
        output.writeBytes("WAVEfmt ");
        output.writeInt(Integer.reverseBytes(16));
        output.writeShort(Short.reverseBytes((short) 1));
        output.writeShort(Short.reverseBytes((short) 1));
        output.writeInt(Integer.reverseBytes(rate));
        output.writeInt(Integer.reverseBytes(rate * 2));
        output.writeShort(Short.reverseBytes((short) 2));
        output.writeShort(Short.reverseBytes((short) 16));
        output.writeBytes("data");
        output.writeInt(Integer.reverseBytes(bytes));
    }

    private TextView label(String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(INK);
        return view;
    }

    private Button button(String text, int background, int foreground) {
        Button view = new Button(this);
        view.setText(text);
        view.setTextColor(foreground);
        view.setBackgroundTintList(new ColorStateList(
                new int[][] {new int[] {-android.R.attr.state_enabled}, new int[0]},
                new int[] {0xffaabdb8, background}));
        view.setAllCaps(false);
        return view;
    }

    private GradientDrawable surface(int color) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(12));
        return background;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void add(View view, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        content.addView(view, params);
    }

    @Override protected void onPause() {
        super.onPause();
        // Unless background playback is on, pause in the background;
        // generation then waits on the bounded queue until return.
        if (!prefs.getBoolean("background_playback", true)
                && track != null && track.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
            try { track.pause(); } catch (Exception ignored) {}
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (track != null && !playStopped
                && track.getPlayState() == AudioTrack.PLAYSTATE_PAUSED) {
            try { track.play(); } catch (Exception ignored) {}
        }
    }

    @Override protected void onDestroy() {
        closed = true;
        try { unregisterReceiver(stopReceiver); } catch (Exception ignored) {}
        stopPlaybackService();
        recording = false;
        releasePlayer();
        Process process = worker;
        if (process != null) process.destroy();
        executor.shutdownNow();
        super.onDestroy();
    }
}

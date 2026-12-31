package com.chromium.agent;
import android.app.*;
import android.content.*;
import android.speech.tts.TextToSpeech;
import java.util.Locale;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.concurrent.CountDownLatch;
public class MainActivity extends VoiceScreen {
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("cfg", MODE_PRIVATE);
        if (!prefs.getBoolean("bundled_voice_default_migrated", false)) {
            prefs.edit().putString("tts_engine", "offline_american_male")
                    .remove("tts_voice").putBoolean("bundled_voice_default_migrated", true).apply();
        }
        try {
            if (prefs.getString("key", "").length()>0 && new VaultStore(this).get("groq_api_key")
                    .isEmpty()) {
                new VaultStore(this).put("groq_api_key", prefs.getString("key", ""));
                prefs.edit().remove("key").apply();
            }
        } catch (Exception ignored) {
        }
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                tts.setLanguage(Locale.UK);
                onTtsReady();
                applyInstalledVoice();
            }
        });
        offlineVoice = new OfflineVoice(this);
        store = new Store(this);
        library = new LibraryStore(store);
        tasks = new TaskQueue(this, store);
        build();
        newChat();
        if (groqKey().isEmpty())settings();
        else new Handler(Looper.getMainLooper()).postDelayed(() -> UpdateManager.checkAtLaunch(this), 2200);
    }
    void build() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(8), dp(8), dp(8), dp(8));
        root.setBackgroundColor(Color.rgb(15, 17, 23));
        LinearLayout nav = new LinearLayout(this);
        nav.addView(button("\u2630", () -> showDrawer()));
        TextView brand = new TextView(this);
        brand.setText("  CHROMIUM");
        brand.setTextColor(0xffe5e9f2);
        brand.setTextSize(20);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        nav.addView(brand, new LinearLayout.LayoutParams(0, 52, 1));
        nav.addView(button("\uff0b", () -> newChat()));
        root.addView(nav);
        feed = new LinearLayout(this);
        feed.setOrientation(LinearLayout.VERTICAL);
        feed.setPadding(12, 16, 12, 16);
        scroll = new ScrollView(this);
        scroll.addView(feed);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        status = new TextView(this);
        status.setTextColor(0xff9ca6b8);
        root.addView(status);
        importProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        importProgress.setIndeterminate(true);
        importProgress.setVisibility(View.GONE);
        root.addView(importProgress, new LinearLayout.LayoutParams(-1, 6));
        HorizontalScrollView attachmentScroll = new HorizontalScrollView(this);
        attachmentTray = new LinearLayout(this);
        attachmentTray.setOrientation(LinearLayout.HORIZONTAL);
        attachmentScroll.addView(attachmentTray);
        root.addView(attachmentScroll, new LinearLayout.LayoutParams(-1, -2));
        // One rounded composer with every action integrated into the textbox.
        LinearLayout compose = new LinearLayout(this);
        compose.setOrientation(LinearLayout.HORIZONTAL);
        compose.setGravity(Gravity.CENTER_VERTICAL);
        compose.setPadding(dp(8), dp(5), dp(7), dp(5));
        GradientDrawable composerBg = new GradientDrawable();
        composerBg.setColor(0xff202631);
        composerBg.setCornerRadius(dp(28));
        composerBg.setStroke(dp(1), 0xff343d4b);
        compose.setBackground(composerBg);
        input = new EditText(this);
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(0xff9aa4b5);
        input.setHint("Message Chromium");
        input.setTextSize(16);
        input.setPadding(dp(10), dp(10), dp(6), dp(10));
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setMinHeight(dp(46));
        input.setMaxLines(6);
        input.setSingleLine(false);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        compose.addView(composerAction("+", "Add attachment", () -> attachmentMenu(), false));
        compose.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        compose.addView(composerAction("🎙", "Voice input", () -> speech(), false));
        compose.addView(composerAction("◖))", "Speak last response", () -> speakLast(), false));
        send = composerAction("↑", "Send message", () -> send(), true);
        compose.addView(send);
        LinearLayout.LayoutParams composerParams = new LinearLayout.LayoutParams(-1, -2);
        composerParams.setMargins(dp(2), dp(7), dp(2), dp(4));
        root.addView(compose, composerParams);
        setContentView(root);
        root.setClipToPadding(false);
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                int top = insets.getSystemWindowInsetTop();
                int bottom = insets.getSystemWindowInsetBottom();
                view.setPadding(dp(8), dp(8) + top, dp(8), dp(8) + bottom);
                return insets;
            });
            root.requestApplyInsets();
        }
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        getWindow().setStatusBarColor(Color.rgb(15, 17, 23));
        getWindow().setNavigationBarColor(Color.rgb(15, 17, 23));
        input.requestFocus();
        input.setOnEditorActionListener((v, action, event) -> {
            if (action == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) {
                send();
                return true;
            }
            return false;
        });
        input.postDelayed(() -> ((android.view.inputmethod.InputMethodManager)getSystemService(
                INPUT_METHOD_SERVICE)).showSoftInput(input,
                android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT), 250);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                "android.permission.POST_NOTIFICATIONS") !=
                android.content.pm.PackageManager.PERMISSION_GRANTED)requestPermissions(new String[] {
            "android.permission.POST_NOTIFICATIONS"
        }, 90);
    }
    int dp(float value) {
        return (int)(value * getResources().getDisplayMetrics().density + 0.5f);
    }
    TextView composerAction(String label, String description, Runnable action, boolean primary) {
        TextView v = new TextView(this);
        v.setText(label);
        v.setTextColor(primary ? Color.WHITE : 0xffd5dbea);
        v.setTextSize(primary ? 22 : 19);
        v.setGravity(Gravity.CENTER);
        v.setContentDescription(description);
        v.setFocusable(true);
        v.setClickable(true);
        v.setPadding(dp(8), 0, dp(8), 0);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(primary ? 0xff5267d8 : Color.TRANSPARENT);
        shape.setCornerRadius(dp(22));
        v.setBackground(shape);
        v.setOnClickListener(view -> action.run());
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(primary ? 42 : 38), dp(42)));
        return v;
    }
    Button button(String s, Runnable r) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(v -> r.run());
        return b;
    }
    LinearLayout messageCard(boolean user) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(18, 14, 18, 14);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(user ? 0xff3446a5:0xff1c202b);
        bg.setCornerRadius(26);
        card.setBackground(bg);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.gravity = user ? Gravity.RIGHT:Gravity.LEFT;
        p.setMargins(user ? 48:0, 8, user ? 0:28, 8);
        feed.addView(card, p);
        return card;
    }
    private String normalizeAssistantFormatting(String source) {
        StringBuilder clean = new StringBuilder();
        boolean code = false;
        for (String line : source.split("\\n", -1)) {
            String trimmed = line.trim();
            if (trimmed.startsWith("```")) {
                code = !code;
                clean.append(line).append("\\n");
                continue;
            }
            if (!code && !trimmed.startsWith("|")) {
                if (trimmed.matches("[-*_]{3,}")) continue;
                line = line.replace("*", "");
                line = line.replaceAll("(?m)^\\\\s*[-+•▪◦]\\\\s+", "");
                line = line.replaceAll("\\\\s+[—–]\\\\s+", ", ");
            }
            clean.append(line).append("\\n");
        }
        return clean.toString().trim();
    }
    void finishStreaming(LinearLayout card, String text) {
        text = normalizeAssistantFormatting(text == null ? "" : text);
        persistMessage("assistant", text);
        card.removeAllViews();
        renderRich(card, text);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }
    boolean confirm(String what) {
        final CountDownLatch latch = new CountDownLatch(1);
        final boolean[] yes = {
            false
        };
        runOnUiThread(() -> new AlertDialog.Builder(this).setMessage(what).setPositiveButton(
                "Confirm", (d, w) -> yes[0] = true).setNegativeButton("Cancel", null)
                .setOnDismissListener(d -> latch.countDown()).show());
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return yes[0];
    }
    void settings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText key = field(box, "Groq API key", groqKey());
        key.setInputType(android.text.InputType.TYPE_CLASS_TEXT|
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText model = field(box, "Model ID", prefs.getString("agent_model", "openai/gpt-oss-20b"));
        TextView modelInfo = new TextView(this);
        modelInfo.setText(("The selected Groq model must support function/tool calling. " +
                "openai/gpt-oss-20b is the tested default."));
        modelInfo.setTextColor(0xff9ca6b8);
        box.addView(modelInfo);
        speechVoiceSettingLabel = new TextView(this);
        speechVoiceSettingLabel.setTextColor(0xffc4d0e2);
        speechVoiceSettingLabel.setTextSize(13);
        speechVoiceSettingLabel.setPadding(dp(8), dp(8), dp(8), dp(4));
        refreshSpeechVoiceSetting();
        box.addView(speechVoiceSettingLabel);
        box.addView(button("Change speech voice", () -> chooseSpeechEngine()));
        box.addView(button("Load models available to this Groq key", () -> new Thread(() -> {
            try {
                JSONArray a = GroqModels.list(groqKey());
                String[] ids = new String[a.length()];
                for (int i = 0; i<a.length(); i++)ids[i] = a.getJSONObject(i).optString("id");
                runOnUiThread(() -> new AlertDialog.Builder(this).setTitle(
                        "Groq models \u00b7 account availability and limits apply").setItems(ids, (d,
                        w) -> model.setText(ids[w])).setNegativeButton("Close", null).show());
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("Could not load models: "+e.getMessage()));
            }
        }).start()));
        EditText name = field(box, "Assistant name", prefs.getString("name", "Chromium"));
        EditText custom = field(box, "Assistant instructions", prefs.getString("custom", (
                "You are Chromium, be loyal, gentle and calm, address the use" + "r as Sir.")));
        new AlertDialog.Builder(this).setTitle("Settings").setView(box).setPositiveButton("Save", (d,
                w) -> {
            try {
                new VaultStore(this).put("groq_api_key", key.getText().toString().trim());
                prefs.edit().remove("key").putString("agent_model", model.getText().toString().trim())
                        .putString("name", name.getText().toString().trim()).putString("custom",
                        custom.getText().toString()).apply();
                status.setText("Settings saved.");
            } catch (Exception e) {
                status.setText("Vault save failed: "+e.getMessage());
            }
        }).setNegativeButton("Cancel", null).show();
    }
    @Override protected void onResume() {
        super.onResume();
        if (root != null) root.postDelayed(() -> UpdateManager.resumeInstall(this), 350);
    }
    @Override protected void onDestroy() {
        speechRequest++;
        stopSpeechPlayback();
        if (offlineVoice != null)offlineVoice.release();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }
    String groqKey() {
        try {
            return new VaultStore(this).get("groq_api_key");
        } catch (Exception e) {
            return prefs.getString("key", "");
        }
    }
    EditText field(LinearLayout b, String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        b.addView(e);
        return e;
    }
}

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
abstract class MainBase extends Activity {
    String normalizeAssistantFormatting(String source) {
        StringBuilder clean = new StringBuilder();
        boolean code = false;
        for (String line : source.split("\\n", -1)) {
            String trimmed = line.trim();
            if (trimmed.startsWith("```")) {
                code = !code;
                clean.append(line).append("\n");
                continue;
            }
            if (!code && !trimmed.startsWith("|")) {
                if (trimmed.matches("[-*_]{3,}")) continue;
                line = line.replace("*", "");
                line = line.replaceAll("(?m)^\\s*[-+•▪◦]\\s+", "");
                line = line.replaceAll("\\s+[—–]\\s+", ", ");
            }
            clean.append(line).append("\n");
        }
        return clean.toString().trim();
    }

    SharedPreferences prefs;
    Store store;
    LibraryStore library;
    TaskQueue tasks;
    LinearLayout root, feed;
    ScrollView scroll;
    EditText input;
    TextView status;
    TextView send;
    Agent agent;
    TextToSpeech tts;
    OfflineVoice offlineVoice;
    android.media.MediaPlayer speechPlayer;
    File speechFile;
    PopupWindow drawer;
    final java.util.ArrayList<String> pendingAttachments = new java.util.ArrayList<>();
    JSONArray history = new JSONArray();
    String chatId;
    File pendingCameraFile;
    LinearLayout attachmentTray;
    ProgressBar importProgress;
    int importingCount = 0;
    volatile int speechRequest = 0;
    final StringBuilder liveSpeechBuffer = new StringBuilder();
    final java.util.ArrayDeque<String> pendingLiveSpeech = new java.util.ArrayDeque<>();
    final java.util.ArrayDeque<String> pendingOfflineSpeech = new java.util.ArrayDeque<>();
    volatile boolean offlineSpeechWorkerRunning = false;
    volatile java.util.concurrent.CountDownLatch offlinePlaybackFinished;
    volatile boolean ttsReady = false;
    void onTtsReady() {
        ttsReady = true;
        while (!pendingLiveSpeech.isEmpty())queueLiveSpeech(pendingLiveSpeech.removeFirst());
    }
    void beginLiveSpeech() {
        liveSpeechBuffer.setLength(0);
        pendingLiveSpeech.clear();
        synchronized (pendingOfflineSpeech) {
            pendingOfflineSpeech.clear();
        }
        stopSpeechPlayback();
        if (tts != null && ttsReady) tts.stop();
    }
    void speakStreamToken(String token) {
        if (!prefs.getBoolean("speak_streamed_replies", true) || token == null || token.isEmpty())return;
        liveSpeechBuffer.append(token);
        int boundary;
        while ((boundary = sentenceBoundary(liveSpeechBuffer)) >= 0) {
            String sentence = liveSpeechBuffer.substring(0, boundary).trim();
            liveSpeechBuffer.delete(0, boundary);
            if (!sentence.isEmpty())queueLiveSpeech(sentence);
        }
        while (liveSpeechBuffer.length() > 260) {
            int cut = liveSpeechBuffer.lastIndexOf(" ", 240);
            if (cut < 80)cut = 240;
            String part = liveSpeechBuffer.substring(0, cut).trim();
            liveSpeechBuffer.delete(0, cut);
            if (!part.isEmpty())queueLiveSpeech(part);
        }
    }
    private int sentenceBoundary(StringBuilder text) {
        for (int i=0; i<text.length(); i++) {
            char ch=text.charAt(i);
            if ((ch=='.' || ch=='!' || ch=='?' || ch=='\n') &&
                    (i+1==text.length() || Character.isWhitespace(text.charAt(i+1))))return i+1;
        }
        return -1;
    }
    void finishLiveSpeech() {
        String rest=liveSpeechBuffer.toString().trim();
        liveSpeechBuffer.setLength(0);
        if (!rest.isEmpty())queueLiveSpeech(rest);
    }
    String cleanSpeechText(String source) {
        if (source == null) return "";
        String text = source.replaceAll("(?s)\\x60{3}.*?\\x60{3}", " ");
        text = text.replaceAll("!\\[([^\\]]*)\\]\\([^)]*\\)", "$1");
        text = text.replaceAll("\\[([^\\]]+)\\]\\([^)]*\\)", "$1");
        text = text.replaceAll("(?m)^\\s*#{1,6}\\s*", "");
        text = text.replaceAll("(?m)^\\s*(?:[-*+•▪◦]+)\\s+", "");
        text = text.replaceAll("(?m)^\\s*\\d+[.)]\\s*", "");
        text = text.replaceAll("(?m)^\\s*[|: -]{3,}\\s*$", " ");
        text = text.replace("**", "").replace("__", "").replace("~~", "")
                .replace("*", "").replace("_", "").replace("`", "");
        text = text.replaceAll("(?m)^\\s*>+\\s*", "");
        text = text.replaceAll("[-–—]{2,}>?", " ");
        text = text.replaceAll("[→⇒↔←⇢]", " ");
        text = text.replace("|", ", ");
        text = text.replaceAll("(?m)^\\s*[-–—]+\\s*", "");
        text = text.replaceAll("\\s+[-–—]\\s+", ", ");
        text = text.replaceAll("<[^>]+>", " ");
        text = text.replaceAll("[\\t ]+", " ").replaceAll(" *\\n+ *", ". ");
        return text.trim();
    }
    private void queueLiveSpeech(String text) {
        if (isFinishing())return;
        text = cleanSpeechText(text);
        if (text.isEmpty()) return;
        if ("offline_american_male".equals(prefs.getString("tts_engine",
                "offline_american_male"))) {
            queueOfflineLiveSpeech(text);
            return;
        }
        if (tts == null || !ttsReady) {
            pendingLiveSpeech.addLast(text);
            return;
        }
        for (int start=0; start<text.length();) {
            int end=Math.min(text.length(), start+260);
            if (end<text.length()) {
                int space=text.lastIndexOf(" ", end);
                if (space>start+80)end=space;
            }
            String part=text.substring(start,end).trim();
            if (!part.isEmpty())tts.speak(part, TextToSpeech.QUEUE_ADD, null,
                    "chromium-live-"+System.nanoTime());
            start=end;
        }
    }
    private void queueOfflineLiveSpeech(String text) {
        synchronized (pendingOfflineSpeech) {
            pendingOfflineSpeech.addLast(text);
            if (offlineSpeechWorkerRunning)return;
            offlineSpeechWorkerRunning = true;
        }
        new Thread(() -> {
            while (true) {
                String next;
                synchronized (pendingOfflineSpeech) {
                    next = pendingOfflineSpeech.pollFirst();
                    if (next == null) {
                        offlineSpeechWorkerRunning = false;
                        return;
                    }
                }
                if (isFinishing())return;
                File wav = null;
                try {
                    if (offlineVoice == null)throw new IllegalStateException(
                            "Bundled offline voice is not initialized.");
                    wav = offlineVoice.synthesize(next);
                    final File audio = wav;
                    java.util.concurrent.CountDownLatch finished =
                            new java.util.concurrent.CountDownLatch(1);
                    offlinePlaybackFinished = finished;
                    runOnUiThread(() -> {
                        if (isFinishing() || finished.getCount() == 0 ||
                                !"offline_american_male".equals(
                                prefs.getString("tts_engine", "offline_american_male"))) {
                            audio.delete();
                            finished.countDown();
                        } else playOfflineSpeech(audio, finished);
                    });
                    finished.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    if (wav != null)wav.delete();
                    return;
                } catch (Exception e) {
                    if (wav != null)wav.delete();
                    runOnUiThread(() -> status.setText("Bundled voice failed: "+e.getMessage()));
                } finally {
                    offlinePlaybackFinished = null;
                }
            }
        }, "Chromium-Live-Offline-TTS").start();
    }
    abstract void build();
    abstract void showDrawer();
    abstract Button button(String s, Runnable r);
    abstract void navigate(String s);
    abstract LinearLayout messageCard(boolean user);
    abstract void bubble(String text, boolean user);
    abstract void persistMessage(String role, String text);
    abstract void finishStreaming(LinearLayout card, String text);
    abstract void renderRich(LinearLayout parent, String text);
    abstract void flushPlain(LinearLayout parent, StringBuilder plain);
    abstract void newChat();
    abstract void add(String role, String text);
    abstract void send();
    abstract boolean confirm(String what);
    abstract void showChats();
    abstract void openChat(File f);
    abstract void showLibrary();
    abstract void refreshAttachmentTray();
    abstract void previewAttachment(File file);
    abstract void searchLibrary();
    abstract void showLibraryFolders();
    abstract void showFolderContents(String folder);
    abstract void moveLibraryFile(File file);
    abstract void preview(File f);
    abstract void attachmentMenu();
    abstract void scanDocument();
    abstract void startCamera();
    abstract void pickFile();
    abstract void importUri(android.net.Uri u);
    abstract void research();
    abstract void showAutonomySettings();
    abstract void chooseAutonomyMode(AutonomyManager manager);
    abstract void chooseToolPermission(AutonomyManager manager);
    abstract void chooseProjectPermission(AutonomyManager manager);
    abstract void chooseTaskPermission(AutonomyManager manager);
    abstract void chooseScopedTool(AutonomyManager manager, String scopeType, String scope);
    abstract void choosePermission(AutonomyManager manager, String scopeType, String scope, String
            tool);
    abstract void showActivityLog();
    abstract void showTasks();
    abstract void plugins();
    abstract void showAdapterOptions(JSONObject adapter);
    abstract void testAdapterConnection(String id);
    abstract void manageRestActionPermissions(String id);
    abstract void manageMcpToolPermissions(String id);
    abstract void bindAdapterCredential(String id);
    abstract void vault();
    abstract void showMemory();
    abstract void applyInstalledVoice();
    abstract void chooseVoice();
    abstract void speakLast();
    abstract void playOfflineSpeech(File wav);
    abstract void playOfflineSpeech(File wav, CountDownLatch finished);
    abstract void stopSpeechPlayback();
    abstract void stopSpeech();
    abstract void chooseSpeechEngine();
    abstract void speech();
    abstract void settings();
    abstract String groqKey();
    abstract EditText field(LinearLayout b, String hint, String value);
}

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
abstract class VoiceScreen extends PluginScreen {
    private final StringBuilder liveSpeechBuffer = new StringBuilder();
    private final java.util.ArrayDeque<String> pendingLiveSpeech = new java.util.ArrayDeque<>();
    volatile boolean ttsReady = false;
    void onTtsReady() {
        ttsReady = true;
        while (!pendingLiveSpeech.isEmpty())queueLiveSpeech(pendingLiveSpeech.removeFirst());
    }
    void beginLiveSpeech() {
        liveSpeechBuffer.setLength(0);\n        pendingLiveSpeech.clear();\n        if (tts != null && ttsReady) tts.stop();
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
    private void queueLiveSpeech(String text) {
        if (isFinishing())return;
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

    void applyInstalledVoice() {
        if (tts == null)return;
        String wanted = prefs.getString("tts_voice", "");
        if (wanted.isEmpty())return;
        try {
            for (android.speech.tts.Voice v:tts.getVoices())if (wanted.equals(v.getName())) {
                tts.setVoice(v);
                return;
            }
        } catch (Exception ignored) {
        }
    }
    void chooseVoice() {
        if (tts == null) {
            status.setText("Speech engine is still starting.");
            return;
        }
        try {
            java.util.ArrayList<android.speech.tts.Voice> voices = new java.util.ArrayList<>();
            for (android.speech.tts.Voice v:tts.getVoices())if (v.getLocale() != null && "en"
                    .equalsIgnoreCase(v.getLocale().getLanguage()))voices.add(v);
            if (voices.isEmpty()) {
                status.setText(("No installed English TTS voices found. Install an English vo" +
                        "ice in Android Text-to-Speech settings."));
                return;
            }
            String[] names = new String[voices.size()];
            for (int i = 0; i<voices.size(); i++) {
                android.speech.tts.Voice v = voices.get(i);
                names[i] = v.getName()+" \u00b7 "+v.getLocale().toLanguageTag()+(
                        v.isNetworkConnectionRequired() ? " \u00b7 network":" \u00b7 local");
            }
            new AlertDialog.Builder(this).setTitle("Installed English voices").setItems(names, (d, i)
                    -> {
                android.speech.tts.Voice v = voices.get(i);
                if (tts.setVoice(v) == TextToSpeech.SUCCESS) {
                    prefs.edit().putString("tts_voice", v.getName()).putString("tts_engine",
                            "android").apply();
                    status.setText("Speech voice selected: "+v.getName());
                    tts.speak("Hello Sir. This is a preview of the selected voice.",
                            TextToSpeech.QUEUE_FLUSH, null, "chromium-voice-preview");
                } else status.setText("Could not select this voice.");
            }).setNegativeButton("Cancel", null).show();
        } catch (Exception e) {
            status.setText("Could not list speech voices: "+e.getMessage());
        }
    }
    void speakLast() {
        stopSpeechPlayback();
        final int request = ++speechRequest;
        String last = "";
        for (int i = history.length()-1; i >= 0; i--) {
            JSONObject m = history.optJSONObject(i);
            if (m != null && "assistant".equals(m.optString("role"))) {
                last = m.optString("content");
                break;
            }
        }
        if (last.isEmpty())return;
        final String text = last;
        if ("android".equals(prefs.getString("tts_engine", "offline_american_male"))) {
            if (tts != null)tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "chromium-last");
            return;
        }
        status.setText("Generating speech locally with the bundled American male voice\u2026");
        new Thread(() -> {
            try {
                if (request != speechRequest)return;
                File wav = offlineVoice.synthesize(text);
                runOnUiThread(() -> {
                    if (request != speechRequest) {
                        wav.delete();
                        return;
                    }
                    playOfflineSpeech(wav);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (request != speechRequest)return;
                    status.setText("Bundled voice unavailable; using Android speech: "+e.getMessage());
                    if (tts != null)tts.speak(text, TextToSpeech.QUEUE_FLUSH, null,
                            "chromium-last-fallback");
                });
            }
        }, "Chromium-Offline-TTS").start();
    }
    void playOfflineSpeech(File wav) {
        stopSpeechPlayback();
        speechFile = wav;
        try {
            android.media.MediaPlayer player = new android.media.MediaPlayer();
            speechPlayer = player;
            player.setDataSource(wav.getAbsolutePath());
            player.setOnPreparedListener(mp -> {
                status.setText("Reading aloud \u00b7 offline American male voice");
                mp.start();
            });
            player.setOnCompletionListener(mp -> {
                mp.release();
                if (speechPlayer == mp)speechPlayer = null;
                wav.delete();
                if (speechFile == wav)speechFile = null;
                status.setText("Finished reading response.");
            });
            player.setOnErrorListener((mp, what, extra) -> {
                mp.release();
                if (speechPlayer == mp)speechPlayer = null;
                wav.delete();
                if (speechFile == wav)speechFile = null;
                status.setText("Offline voice playback failed.");
                return true;
            });
            player.prepareAsync();
        } catch (Exception e) {
            wav.delete();
            if (speechFile == wav)speechFile = null;
            status.setText("Could not play generated speech: "+e.getMessage());
        }
    }
    void stopSpeechPlayback() {
        if (offlineVoice != null)offlineVoice.cancel();
        if (speechPlayer != null) {
            try {
                speechPlayer.stop();
            } catch (Exception ignored) {
            }
            try {
                speechPlayer.release();
            } catch (Exception ignored) {
            }
            speechPlayer = null;
        }
        if (speechFile != null) {
            speechFile.delete();
            speechFile = null;
        }
    }
    void stopSpeech() {
        speechRequest++;\n        pendingLiveSpeech.clear();\n        liveSpeechBuffer.setLength(0);\n        stopSpeechPlayback();
        if (tts != null)tts.stop();
        status.setText("Speech stopped.");
    }
    void chooseSpeechEngine() {
        new AlertDialog.Builder(this).setTitle("Speech voice").setItems(new String[] {
            "Bundled American male (Joe) \u00b7 offline", "Android installed English voices"
        }, (d, w) -> {
            if (w == 0) {
                prefs.edit().putString("tts_engine", "offline_american_male").apply();
                status.setText("Bundled American male (Joe) voice selected.");
                speakLast();
            } else {
                prefs.edit().putString("tts_engine", "android").apply();
                chooseVoice();
            }
        }).setNegativeButton("Cancel", null).show();
    }
    void speech() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission("android.permission.RECORD_AUDIO") !=
                android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {
                "android.permission.RECORD_AUDIO"
            }, 91);
            return;
        }
        try {
            Intent i = new Intent("android.speech.action.RECOGNIZE_SPEECH");
            i.putExtra("android.speech.extra.LANGUAGE_MODEL", "free_form");
            i.putExtra("android.speech.extra.PROMPT", "Speak to Chromium");
            startActivityForResult(i, 22);
        } catch (Exception e) {
            status.setText("Speech recognition unavailable on this device.");
        }
    }
}

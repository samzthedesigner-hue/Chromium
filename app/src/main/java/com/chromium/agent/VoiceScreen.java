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
    TextView speechVoiceSettingLabel;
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
            for (android.speech.tts.Voice v:tts.getVoices())if (v.getLocale() != null)voices.add(v);
            if (voices.isEmpty()) {
                status.setText(("No installed Android TTS voices found. Install a voice in Android " +
                        "Text-to-Speech settings."));
                return;
            }
            String[] names = new String[voices.size()];
            for (int i = 0; i<voices.size(); i++) {
                android.speech.tts.Voice v = voices.get(i);
                names[i] = v.getName()+" \u00b7 "+v.getLocale().toLanguageTag()+(
                        v.isNetworkConnectionRequired() ? " \u00b7 network":" \u00b7 local");
            }
            new AlertDialog.Builder(this).setTitle("Installed Android voices").setItems(names, (d, i)
                    -> {
                android.speech.tts.Voice v = voices.get(i);
                if (tts.setVoice(v) == TextToSpeech.SUCCESS) {
                    prefs.edit().putString("tts_voice", v.getName()).putString("tts_engine",
                            "android").apply();
                    status.setText("Speech voice selected and saved: "+v.getName());
                    refreshSpeechVoiceSetting();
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
        final String text = cleanSpeechText(last);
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
        playOfflineSpeech(wav, null);
    }
    void playOfflineSpeech(File wav, java.util.concurrent.CountDownLatch finished) {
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
                if (finished != null)finished.countDown();
                status.setText("Finished reading response.");
            });
            player.setOnErrorListener((mp, what, extra) -> {
                mp.release();
                if (speechPlayer == mp)speechPlayer = null;
                wav.delete();
                if (speechFile == wav)speechFile = null;
                if (finished != null)finished.countDown();
                status.setText("Offline voice playback failed.");
                return true;
            });
            player.prepareAsync();
        } catch (Exception e) {
            wav.delete();
            if (speechFile == wav)speechFile = null;
            if (finished != null)finished.countDown();
            status.setText("Could not play generated speech: "+e.getMessage());
        }
    }
    void stopSpeechPlayback() {
        synchronized (pendingOfflineSpeech) {
            pendingOfflineSpeech.clear();
        }
        java.util.concurrent.CountDownLatch waiting = offlinePlaybackFinished;
        if (waiting != null)waiting.countDown();
        if (offlineVoice != null)offlineVoice.cancel();
        if (tts != null)tts.stop();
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
        speechRequest++;
        pendingLiveSpeech.clear();
        liveSpeechBuffer.setLength(0);
        stopSpeechPlayback();
        if (tts != null)tts.stop();
        status.setText("Speech stopped.");
    }
    void chooseSpeechEngine() {
        String current = prefs.getString("tts_engine", "offline_american_male");
        String[] choices = {
            "Bundled American male (Joe) · offline",
            "Android installed voices" + (prefs.getString("tts_voice", "").isEmpty() ?
                    " · system default":" · " + prefs.getString("tts_voice", ""))
        };
        new AlertDialog.Builder(this).setTitle("Speech voice").setSingleChoiceItems(choices,
                "android".equals(current) ? 1 : 0, (dialog, which) -> {
            if (which == 0) {
                prefs.edit().putString("tts_engine", "offline_american_male").apply();
                stopSpeechPlayback();
                dialog.dismiss();
                status.setText("Bundled American male (Joe) selected and saved.");
                speakLast();
            } else {
                dialog.dismiss();
                chooseVoice();
            }
            refreshSpeechVoiceSetting();
        }).setNegativeButton("Cancel", null).show();
    }
    String speechVoiceLabel() {
        if ("android".equals(prefs.getString("tts_engine", "offline_american_male"))) {
            String id = prefs.getString("tts_voice", "");
            return "Android voice · " + (id.isEmpty() ? "system default" : id);
        }
        return "Bundled American male · Joe · offline";
    }
    void refreshSpeechVoiceSetting() {
        if (speechVoiceSettingLabel != null) speechVoiceSettingLabel.setText(
                "Current voice: " + speechVoiceLabel());
    }
    String listSpeechVoicesForAgent() {
        if (Looper.myLooper() == Looper.getMainLooper())return listSpeechVoicesOnUi();
        final java.util.concurrent.atomic.AtomicReference<String> result =
                new java.util.concurrent.atomic.AtomicReference<>("");
        final CountDownLatch latch = new CountDownLatch(1);
        runOnUiThread(() -> {
            try { result.set(listSpeechVoicesOnUi()); }
            finally { latch.countDown(); }
        });
        try { if (!latch.await(8, java.util.concurrent.TimeUnit.SECONDS))
            return "Timed out listing installed voices."; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return "Voice listing interrupted."; }
        return result.get();
    }
    private String listSpeechVoicesOnUi() {
        StringBuilder out = new StringBuilder();
        out.append("Bundled voice ID: bundled_joe | American male | offline\n");
        if (tts == null || !ttsReady)return out.append("Android voices are still loading.").toString();
        try {
            for (android.speech.tts.Voice v : tts.getVoices()) {
                if (v.getLocale() == null)continue;
                out.append("Android voice ID: ").append(v.getName()).append(" | ")
                        .append(v.getLocale().toLanguageTag()).append(" | ")
                        .append(v.isNetworkConnectionRequired() ? "network" : "local").append("\n");
            }
        } catch (Exception e) {
            out.append("Could not list Android voices: ").append(e.getMessage());
        }
        return out.toString();
    }
    String setSpeechVoiceFromAgent(String requested) {
        if (Looper.myLooper() == Looper.getMainLooper())return setSpeechVoiceOnUi(requested);
        final java.util.concurrent.atomic.AtomicReference<String> result =
                new java.util.concurrent.atomic.AtomicReference<>("");
        final CountDownLatch latch = new CountDownLatch(1);
        runOnUiThread(() -> {
            try { result.set(setSpeechVoiceOnUi(requested)); }
            finally { latch.countDown(); }
        });
        try { if (!latch.await(8, java.util.concurrent.TimeUnit.SECONDS))
            return "Timed out changing the speech voice."; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return "Voice change interrupted."; }
        return result.get();
    }
    private String setSpeechVoiceOnUi(String requested) {
        if (requested == null)return "Voice selection was not provided.";
        String choice = requested.trim().replaceFirst("(?i)\\s+voice$", "").trim();
        if (choice.equalsIgnoreCase("bundled_joe") || choice.equalsIgnoreCase("joe") ||
                choice.equalsIgnoreCase("bundled") || choice.equalsIgnoreCase("offline") ||
                choice.equalsIgnoreCase("bundled american male") ||
                choice.equalsIgnoreCase("bundled joe") ||
                choice.equalsIgnoreCase("american male")) {
            prefs.edit().putString("tts_engine", "offline_american_male").remove("tts_voice").apply();
            stopSpeechPlayback();
            refreshSpeechVoiceSetting();
            return "Selected bundled American male voice Joe (offline). Saved in Settings.";
        }
        if (choice.equalsIgnoreCase("android") || choice.equalsIgnoreCase("system")) {
            prefs.edit().putString("tts_engine", "android").remove("tts_voice").apply();
            stopSpeechPlayback();
            if (tts != null && ttsReady)tts.setLanguage(Locale.UK);
            refreshSpeechVoiceSetting();
            return "Selected Android system default voice. Saved in Settings.";
        }
        if (tts == null || !ttsReady)return "Android voice engine is still loading. Try again shortly.";
        try {
            for (android.speech.tts.Voice voice : tts.getVoices()) {
                if (voice.getLocale() == null)continue;
                if (choice.equalsIgnoreCase(voice.getName()) ||
                        choice.equalsIgnoreCase(voice.getName() + " (" +
                        voice.getLocale().toLanguageTag() + ")")) {
                    if (tts.setVoice(voice) == TextToSpeech.SUCCESS) {
                        prefs.edit().putString("tts_engine", "android").putString("tts_voice",
                                voice.getName()).apply();
                        stopSpeechPlayback();
                        refreshSpeechVoiceSetting();
                        return "Selected Android voice " + voice.getName() + " (" +
                                voice.getLocale().toLanguageTag() + "). Saved in Settings.";
                    }
                }
            }
        } catch (Exception e) {
            return "Could not select Android voice: " + e.getMessage();
        }
        return "Voice not found. Call list_speech_voices to see available voice IDs.";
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

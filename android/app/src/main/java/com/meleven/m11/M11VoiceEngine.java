package com.meleven.m11;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Native Meleven M11 Voice Engine (Pure Android SDK — Zero External Dependencies):
 * - Headless in-app SpeechRecognizer (NO generic Google popup dialog!)
 *   Provides real-time audio volume (RMS dB) and streaming live Turkish partial transcripts
 *   to drive the custom Meleven M11 Voice UI orb & reactive waveform.
 * - High-quality Turkish TextToSpeech engine with smart voice selection, sentence chunking,
 *   markdown/emoji sanitizer, adjustable rate/pitch, and clean barge-in support.
 */
public class M11VoiceEngine {

    public interface EventListener {
        void onVoiceEvent(String eventJson);
    }

    private static final String VOICE_PREFS = "meleven_m11_voice_prefs";
    private static final String KEY_VOICE_NAME = "voice_name";
    private static final String KEY_VOICE_RATE = "voice_rate";
    private static final String KEY_VOICE_PITCH = "voice_pitch";

    private final Context appCtx;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final EventListener listener;

    private SpeechRecognizer speechRecognizer;
    private boolean isListening = false;
    private boolean userStoppedEarly = false;
    private String lastPartialText = "";
    private long lastRmsEmitMs = 0L;
    private float lastRmsVal = 0f;

    private TextToSpeech tts;
    private volatile boolean ttsReady = false;
    private volatile boolean ttsSpeaking = false;
    private long speakSessionSeq = 0L;
    private String activeSpeakMsgId = "";
    private String pendingSpeakText = null;
    private String pendingSpeakMsgId = "";
    private final List<Voice> turkishVoices = new ArrayList<>();

    public M11VoiceEngine(Context ctx, EventListener listener) {
        this.appCtx = ctx.getApplicationContext();
        this.listener = listener;
        initTts();
    }

    public boolean hasMicPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        return appCtx.checkSelfPermission("android.permission.RECORD_AUDIO") == PackageManager.PERMISSION_GRANTED;
    }

    public boolean isSpeechRecognitionAvailable() {
        try {
            if (SpeechRecognizer.isRecognitionAvailable(appCtx)) return true;
            if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(appCtx)) return true;
        } catch (Exception ignored) {}
        return false;
    }

    private void initTts() {
        try {
            tts = new TextToSpeech(appCtx, status -> {
                if (status != TextToSpeech.SUCCESS || tts == null) {
                    ttsReady = false;
                    return;
                }
                try {
                    AudioAttributes attrs = new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build();
                    tts.setAudioAttributes(attrs);
                } catch (Exception ignored) {}

                try {
                    tts.setLanguage(new Locale("tr", "TR"));
                } catch (Exception ignored) {}

                loadTurkishVoicesAndApplyPrefs();

                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String utteranceId) {
                        handleTtsUtteranceStart(utteranceId);
                    }

                    @Override
                    public void onDone(String utteranceId) {
                        handleTtsUtteranceDone(utteranceId);
                    }

                    @Override
                    @SuppressWarnings("deprecation")
                    public void onError(String utteranceId) {
                        handleTtsUtteranceError(utteranceId);
                    }

                    @Override
                    public void onError(String utteranceId, int errorCode) {
                        handleTtsUtteranceError(utteranceId);
                    }
                });

                ttsReady = true;
                emitSimple("tts_ready", null);

                // Flush any speech request queued while TTS was warming up
                if (pendingSpeakText != null && !pendingSpeakText.isEmpty()) {
                    final String txt = pendingSpeakText;
                    final String mid = pendingSpeakMsgId;
                    pendingSpeakText = null;
                    pendingSpeakMsgId = "";
                    speak(txt, mid);
                }
            });
        } catch (Exception ignored) {
            ttsReady = false;
        }
    }

    private void loadTurkishVoicesAndApplyPrefs() {
        turkishVoices.clear();
        if (tts == null) return;
        try {
            Set<Voice> all = tts.getVoices();
            if (all != null) {
                for (Voice v : all) {
                    if (v == null || v.getLocale() == null) continue;
                    String lang = v.getLocale().getLanguage();
                    if ("tr".equalsIgnoreCase(lang)) {
                        turkishVoices.add(v);
                    }
                }
            }
            Collections.sort(turkishVoices, new Comparator<Voice>() {
                @Override
                public int compare(Voice a, Voice b) {
                    int sa = scoreVoice(a);
                    int sb = scoreVoice(b);
                    if (sb != sa) return Integer.compare(sb, sa);
                    return String.valueOf(a.getName()).compareTo(String.valueOf(b.getName()));
                }
            });
        } catch (Exception ignored) {}

        SharedPreferences sp = appCtx.getSharedPreferences(VOICE_PREFS, Context.MODE_PRIVATE);
        String savedName = sp.getString(KEY_VOICE_NAME, "");
        float rate = clamp(sp.getFloat(KEY_VOICE_RATE, 1.04f), 0.65f, 1.6f);
        float pitch = clamp(sp.getFloat(KEY_VOICE_PITCH, 1.0f), 0.75f, 1.35f);

        applyTtsVoiceByName(savedName);
        try {
            tts.setSpeechRate(rate);
            tts.setPitch(pitch);
        } catch (Exception ignored) {}
    }

    private static int scoreVoice(Voice v) {
        int s = 0;
        if (v == null) return -100;
        if (v.getQuality() >= Voice.QUALITY_VERY_HIGH) s += 40;
        else if (v.getQuality() >= Voice.QUALITY_HIGH) s += 30;
        else if (v.getQuality() >= Voice.QUALITY_NORMAL) s += 15;
        if (!v.isNetworkConnectionRequired()) s += 20;
        String name = v.getName() != null ? v.getName().toLowerCase(Locale.US) : "";
        if (name.contains("local")) s += 10;
        if (name.contains("neural") || name.contains("wavenet") || name.contains("tr-tr-x")) s += 8;
        if (v.getFeatures() != null && v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) {
            s -= 60;
        }
        return s;
    }

    private void applyTtsVoiceByName(String voiceName) {
        if (tts == null || turkishVoices.isEmpty()) return;
        Voice chosen = null;
        if (voiceName != null && !voiceName.isEmpty()) {
            for (Voice v : turkishVoices) {
                if (voiceName.equals(v.getName())) {
                    chosen = v;
                    break;
                }
            }
        }
        if (chosen == null) {
            chosen = turkishVoices.get(0);
        }
        try {
            tts.setVoice(chosen);
        } catch (Exception ignored) {}
    }

    public void setVoiceConfig(String voiceName, float rate, float pitch) {
        float r = clamp(rate, 0.65f, 1.6f);
        float p = clamp(pitch, 0.75f, 1.35f);
        SharedPreferences sp = appCtx.getSharedPreferences(VOICE_PREFS, Context.MODE_PRIVATE);
        SharedPreferences.Editor ed = sp.edit().putFloat(KEY_VOICE_RATE, r).putFloat(KEY_VOICE_PITCH, p);
        if (voiceName != null) ed.putString(KEY_VOICE_NAME, voiceName.trim());
        ed.apply();
        mainHandler.post(() -> {
            if (tts != null && ttsReady) {
                if (voiceName != null && !voiceName.trim().isEmpty()) {
                    applyTtsVoiceByName(voiceName.trim());
                }
                try {
                    tts.setSpeechRate(r);
                    tts.setPitch(p);
                } catch (Exception ignored) {}
            }
        });
    }

    public String getVoiceInfoJson() {
        JSONObject obj = new JSONObject();
        try {
            SharedPreferences sp = appCtx.getSharedPreferences(VOICE_PREFS, Context.MODE_PRIVATE);
            String savedName = sp.getString(KEY_VOICE_NAME, "");
            float rate = clamp(sp.getFloat(KEY_VOICE_RATE, 1.04f), 0.65f, 1.6f);
            float pitch = clamp(sp.getFloat(KEY_VOICE_PITCH, 1.0f), 0.75f, 1.35f);
            if (savedName.isEmpty() && !turkishVoices.isEmpty()) {
                savedName = turkishVoices.get(0).getName();
            }
            obj.put("ttsReady", ttsReady);
            obj.put("ttsSpeaking", ttsSpeaking);
            obj.put("isListening", isListening);
            obj.put("hasMicPerm", hasMicPermission());
            obj.put("speechAvailable", isSpeechRecognitionAvailable());
            obj.put("rate", rate);
            obj.put("pitch", pitch);
            obj.put("selectedVoice", savedName);

            JSONArray arr = new JSONArray();
            int limit = Math.min(8, turkishVoices.size());
            for (int i = 0; i < limit; i++) {
                Voice v = turkishVoices.get(i);
                JSONObject vo = new JSONObject();
                vo.put("name", v.getName());
                String qual = v.getQuality() >= Voice.QUALITY_HIGH ? "HD" : "Standart";
                String mode = v.isNetworkConnectionRequired() ? "Çevrimiçi" : "Yerel";
                vo.put("label", "Türkçe Ses " + (i + 1) + " (" + qual + " · " + mode + ")");
                arr.put(vo);
            }
            obj.put("voices", arr);
        } catch (Exception ignored) {}
        return obj.toString();
    }

    // ==================== HEADLESS SPEECH RECOGNITION (NO GOOGLE POPUP) ====================

    public void startListening() {
        mainHandler.post(() -> {
            // Stop M11's own speech immediately (barge-in) so mic never hears TTS
            stopSpeakingInternal(true);

            if (!hasMicPermission()) {
                emitError("perm", "Mikrofon izni gerekiyor.");
                return;
            }
            if (!isSpeechRecognitionAvailable()) {
                emitError("unavailable", "Bu cihazda yerleşik ses tanıma servisi bulunamadı.");
                return;
            }

            destroyRecognizerLocked();
            lastPartialText = "";
            userStoppedEarly = false;
            lastRmsEmitMs = 0L;
            lastRmsVal = 0f;

            try {
                if (SpeechRecognizer.isRecognitionAvailable(appCtx)) {
                    speechRecognizer = SpeechRecognizer.createSpeechRecognizer(appCtx);
                } else if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(appCtx)) {
                    speechRecognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(appCtx);
                }
                if (speechRecognizer == null) {
                    emitError("unavailable", "Ses tanıma motoru başlatılamadı.");
                    return;
                }

                speechRecognizer.setRecognitionListener(new RecognitionListener() {
                    @Override
                    public void onReadyForSpeech(Bundle params) {
                        if (!isListening) return;
                        emitState("listening");
                    }

                    @Override
                    public void onBeginningOfSpeech() {
                        if (!isListening) return;
                        emitState("listening");
                    }

                    @Override
                    public void onRmsChanged(float rmsdB) {
                        if (!isListening) return;
                        long now = System.currentTimeMillis();
                        float norm = clamp((rmsdB + 2.0f) / 11.5f, 0f, 1f);
                        if (now - lastRmsEmitMs >= 50L || Math.abs(norm - lastRmsVal) > 0.16f) {
                            lastRmsEmitMs = now;
                            lastRmsVal = norm;
                            try {
                                JSONObject ev = new JSONObject();
                                ev.put("type", "rms");
                                ev.put("level", Math.round(norm * 100f) / 100.0);
                                emitRaw(ev.toString());
                            } catch (Exception ignored) {}
                        }
                    }

                    @Override
                    public void onBufferReceived(byte[] buffer) {}

                    @Override
                    public void onEndOfSpeech() {
                        if (!isListening) return;
                        emitState("processing");
                    }

                    @Override
                    public void onError(int error) {
                        if (!isListening) return;
                        isListening = false;
                        destroyRecognizerLocked();

                        // If user already spoke partial words and tapped send/finished, preserve them!
                        if ((error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                                && !lastPartialText.isEmpty()) {
                            String rescued = lastPartialText;
                            lastPartialText = "";
                            emitFinal(rescued);
                            return;
                        }

                        String code = "other";
                        String msg = "Ses algılanamadı, tekrar dokunup konuşabilirsin.";
                        switch (error) {
                            case SpeechRecognizer.ERROR_NO_MATCH:
                            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                                code = "no_match";
                                msg = "Ses duyulmadı — küreye dokunup tekrar konuş.";
                                break;
                            case SpeechRecognizer.ERROR_NETWORK:
                            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                                code = "network";
                                msg = "Ses tanıma için internet bağlantısı gerekiyor.";
                                break;
                            case SpeechRecognizer.ERROR_AUDIO:
                                code = "audio";
                                msg = "Mikrofon sesi alınamadı — başka bir uygulama kullanıyor olabilir.";
                                break;
                            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                                code = "perm";
                                msg = "Mikrofon izni gerekiyor.";
                                break;
                            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                            case SpeechRecognizer.ERROR_CLIENT:
                                code = "busy";
                                msg = "Mikrofon sıfırlandı — tekrar dokunup konuşabilirsin.";
                                break;
                            case SpeechRecognizer.ERROR_SERVER:
                                code = "server";
                                msg = "Ses servisi geçici olarak yanıt vermedi.";
                                break;
                        }
                        emitError(code, msg);
                    }

                    @Override
                    public void onResults(Bundle results) {
                        if (!isListening && !userStoppedEarly) return;
                        isListening = false;
                        userStoppedEarly = false;
                        destroyRecognizerLocked();

                        String best = extractTopText(results);
                        if (best.isEmpty()) best = lastPartialText;
                        lastPartialText = "";

                        if (!best.isEmpty()) {
                            emitFinal(best);
                        } else {
                            emitError("no_match", "Ses duyulmadı — küreye dokunup tekrar konuş.");
                        }
                    }

                    @Override
                    public void onPartialResults(Bundle partialResults) {
                        if (!isListening) return;
                        String part = extractTopText(partialResults);
                        if (!part.isEmpty()) {
                            lastPartialText = part;
                            try {
                                JSONObject ev = new JSONObject();
                                ev.put("type", "partial");
                                ev.put("text", part);
                                emitRaw(ev.toString());
                            } catch (Exception ignored) {}
                        }
                    }

                    @Override
                    public void onEvent(int eventType, Bundle params) {}
                });

                Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR");
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR");
                intent.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false);
                intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
                intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
                intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appCtx.getPackageName());
                intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1700L);
                intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L);

                isListening = true;
                emitState("preparing");
                speechRecognizer.startListening(intent);
            } catch (Exception e) {
                isListening = false;
                destroyRecognizerLocked();
                emitError("other", "Mikrofon başlatılamadı: " + e.getMessage());
            }
        });
    }

    public void stopListening() {
        mainHandler.post(() -> {
            if (!isListening) return;
            userStoppedEarly = true;
            emitState("processing");
            if (speechRecognizer != null) {
                try {
                    speechRecognizer.stopListening();
                } catch (Exception e) {
                    isListening = false;
                    destroyRecognizerLocked();
                    if (!lastPartialText.isEmpty()) {
                        String rescued = lastPartialText;
                        lastPartialText = "";
                        emitFinal(rescued);
                    } else {
                        emitState("idle");
                    }
                }
            }
        });
    }

    public void cancelListening() {
        mainHandler.post(() -> {
            boolean was = isListening;
            isListening = false;
            userStoppedEarly = false;
            lastPartialText = "";
            destroyRecognizerLocked();
            if (was) emitState("idle");
        });
    }

    private void destroyRecognizerLocked() {
        if (speechRecognizer != null) {
            try { speechRecognizer.cancel(); } catch (Exception ignored) {}
            try { speechRecognizer.destroy(); } catch (Exception ignored) {}
            speechRecognizer = null;
        }
    }

    // ==================== NATURAL TURKISH TEXT-TO-SPEECH ====================

    public void speak(String rawText, String msgId) {
        final String clean = cleanTextForSpeech(rawText);
        final String safeMsgId = msgId != null ? msgId : "";
        if (clean.isEmpty()) {
            emitTtsEvent("tts_done", safeMsgId);
            return;
        }
        mainHandler.post(() -> {
            // Stop mic if active so TTS & mic never collide
            if (isListening) {
                isListening = false;
                userStoppedEarly = false;
                destroyRecognizerLocked();
            }

            if (tts == null) {
                pendingSpeakText = clean;
                pendingSpeakMsgId = safeMsgId;
                initTts();
                return;
            }
            if (!ttsReady) {
                pendingSpeakText = clean;
                pendingSpeakMsgId = safeMsgId;
                return;
            }

            speakSessionSeq++;
            final long seq = speakSessionSeq;
            activeSpeakMsgId = safeMsgId;
            ttsSpeaking = true;

            List<String> chunks = splitIntoSpeechChunks(clean, 360);
            int total = chunks.size();
            try {
                for (int i = 0; i < total; i++) {
                    int mode = (i == 0) ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
                    String uid = "m11s_" + seq + "_" + i + "_" + total;
                    Bundle params = new Bundle();
                    params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);
                    tts.speak(chunks.get(i), mode, params, uid);
                }
            } catch (Exception e) {
                ttsSpeaking = false;
                emitTtsEvent("tts_done", safeMsgId);
            }
        });
    }

    public void stopSpeaking() {
        mainHandler.post(() -> stopSpeakingInternal(true));
    }

    private void stopSpeakingInternal(boolean emitEvent) {
        speakSessionSeq++;
        pendingSpeakText = null;
        pendingSpeakMsgId = "";
        boolean wasSpeaking = ttsSpeaking;
        ttsSpeaking = false;
        String prevId = activeSpeakMsgId;
        activeSpeakMsgId = "";
        if (tts != null) {
            try { tts.stop(); } catch (Exception ignored) {}
        }
        if (emitEvent && wasSpeaking) {
            emitTtsEvent("tts_stop", prevId);
        }
    }

    private void handleTtsUtteranceStart(String utteranceId) {
        if (utteranceId == null || !utteranceId.startsWith("m11s_")) return;
        String[] parts = utteranceId.split("_");
        if (parts.length < 4) return;
        try {
            long seq = Long.parseLong(parts[1]);
            int idx = Integer.parseInt(parts[2]);
            if (seq == speakSessionSeq && idx == 0) {
                ttsSpeaking = true;
                emitTtsEvent("tts_start", activeSpeakMsgId);
            }
        } catch (Exception ignored) {}
    }

    private void handleTtsUtteranceDone(String utteranceId) {
        if (utteranceId == null || !utteranceId.startsWith("m11s_")) return;
        String[] parts = utteranceId.split("_");
        if (parts.length < 4) return;
        try {
            long seq = Long.parseLong(parts[1]);
            int idx = Integer.parseInt(parts[2]);
            int total = Integer.parseInt(parts[3]);
            if (seq == speakSessionSeq && idx >= total - 1) {
                ttsSpeaking = false;
                String doneId = activeSpeakMsgId;
                activeSpeakMsgId = "";
                emitTtsEvent("tts_done", doneId);
            }
        } catch (Exception ignored) {}
    }

    private void handleTtsUtteranceError(String utteranceId) {
        if (utteranceId == null || !utteranceId.startsWith("m11s_")) return;
        String[] parts = utteranceId.split("_");
        if (parts.length < 4) return;
        try {
            long seq = Long.parseLong(parts[1]);
            if (seq == speakSessionSeq) {
                ttsSpeaking = false;
                String errId = activeSpeakMsgId;
                activeSpeakMsgId = "";
                emitTtsEvent("tts_done", errId);
            }
        } catch (Exception ignored) {}
    }

    public void shutdown() {
        mainHandler.post(() -> {
            isListening = false;
            destroyRecognizerLocked();
            stopSpeakingInternal(false);
            if (tts != null) {
                try { tts.shutdown(); } catch (Exception ignored) {}
                tts = null;
            }
            ttsReady = false;
        });
    }

    // ==================== TEXT SANITIZATION & HELPERS ====================

    private static String extractTopText(Bundle b) {
        if (b == null) return "";
        ArrayList<String> list = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (list == null || list.isEmpty()) return "";
        String s = list.get(0);
        return s != null ? s.trim() : "";
    }

    public static String cleanTextForSpeech(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        // Strip markdown links [label](url) -> label, then raw URLs
        String s = raw.replaceAll("\\[([^\\]]+)\\]\\((https?://[^)]+)\\)", "$1");
        s = s.replaceAll("https?://\\S+", "");
        s = s.replace("&", " ve ");
        s = s.replace("\r\n", "\n").replace("\r", "\n");
        s = s.replace("•", ", ").replace("▪", ", ").replace("▸", ", ");
        s = s.replace("—", ", ").replace("–", ", ");

        // Character-by-character filter preserving Turkish letters, numbers & natural punctuation (drops emojis & markdown syntax)
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0;
        int len = s.length();
        while (i < len) {
            int cp = s.codePointAt(i);
            int cc = Character.charCount(cp);
            i += cc;
            if (cp == '\n') {
                sb.append(". ");
            } else if (Character.isLetterOrDigit(cp)) {
                sb.appendCodePoint(cp);
            } else if (cp == ' ' || cp == '\t') {
                sb.append(' ');
            } else if (cp == '.' || cp == ',' || cp == '!' || cp == '?' || cp == ':' || cp == ';'
                    || cp == '%' || cp == '-' || cp == '\'' || cp == '\u2019') {
                sb.appendCodePoint(cp);
            } else if (cp == '/' || cp == '|') {
                sb.append(' ');
            }
        }

        String out = sb.toString()
                .replaceAll("\\s+", " ")
                .replaceAll("(\\.\\s*){2,}", ". ")
                .replaceAll(",\\s*\\.", ".")
                .replaceAll("^\\s*[.,:;\\-]+\\s*", "")
                .trim();

        // Keep spoken monologue reasonably crisp (max ~1800 chars)
        if (out.length() > 1800) {
            int cut = out.lastIndexOf('.', 1780);
            out = (cut > 900 ? out.substring(0, cut + 1) : out.substring(0, 1780)).trim();
        }
        return out;
    }

    private static List<String> splitIntoSpeechChunks(String text, int maxChunkLen) {
        List<String> out = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return out;
        String rem = text.trim();
        while (rem.length() > maxChunkLen) {
            int cut = -1;
            for (int i = Math.min(rem.length() - 1, maxChunkLen); i >= maxChunkLen / 2; i--) {
                char c = rem.charAt(i);
                if (c == '.' || c == '!' || c == '?') {
                    cut = i + 1;
                    break;
                }
            }
            if (cut < 0) {
                cut = rem.lastIndexOf(' ', maxChunkLen);
            }
            if (cut <= 0) cut = maxChunkLen;
            String piece = rem.substring(0, cut).trim();
            if (!piece.isEmpty()) out.add(piece);
            rem = rem.substring(cut).trim();
        }
        if (!rem.isEmpty()) out.add(rem);
        return out;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    private void emitState(String state) {
        try {
            JSONObject ev = new JSONObject();
            ev.put("type", "state");
            ev.put("state", state);
            emitRaw(ev.toString());
        } catch (Exception ignored) {}
    }

    private void emitFinal(String text) {
        try {
            JSONObject ev = new JSONObject();
            ev.put("type", "final");
            ev.put("text", text);
            emitRaw(ev.toString());
        } catch (Exception ignored) {}
    }

    private void emitError(String code, String msg) {
        try {
            JSONObject ev = new JSONObject();
            ev.put("type", "error");
            ev.put("code", code);
            ev.put("message", msg);
            emitRaw(ev.toString());
        } catch (Exception ignored) {}
    }

    private void emitTtsEvent(String type, String msgId) {
        try {
            JSONObject ev = new JSONObject();
            ev.put("type", type);
            ev.put("msgId", msgId != null ? msgId : "");
            emitRaw(ev.toString());
        } catch (Exception ignored) {}
    }

    private void emitSimple(String type, String detail) {
        try {
            JSONObject ev = new JSONObject();
            ev.put("type", type);
            if (detail != null) ev.put("detail", detail);
            emitRaw(ev.toString());
        } catch (Exception ignored) {}
    }

    private void emitRaw(String json) {
        if (listener == null) return;
        mainHandler.post(() -> listener.onVoiceEvent(json));
    }
}

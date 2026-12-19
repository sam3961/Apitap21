package com.apitap.app.views;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Silent PCM capture with isolated sessions, live transcription and sound levels. */
final class ShoppingVoiceInput {
    interface Listener {
        void onText(String words);
        void onLevel(float level);
        void onSearching();
        void onFinished(String words, boolean submit, boolean failed);
    }

    private static final int SAMPLE_RATE = 16000;
    private static final int FRAME_SAMPLES = SAMPLE_RATE / 10;
    private static final int MAX_BYTES = 2_500_000;
    private static final String DEFAULT_HEAR_URL = "https://ai.atapai.com/embed/hear";
    private static final Settings DEFAULTS = new Settings(DEFAULT_HEAR_URL, 5, 12, 60);
    private static volatile Settings settings = DEFAULTS;

    static final class Settings {
        final String hearUrl;
        final int pauseSeconds;
        final int nothingSeconds;
        final int longestSeconds;
        private final Map<String, String> words = new HashMap<>();

        Settings(String hearUrl, int pauseSeconds, int nothingSeconds, int longestSeconds) {
            this(hearUrl, pauseSeconds, nothingSeconds, longestSeconds, null);
        }

        Settings(String hearUrl, int pauseSeconds, int nothingSeconds, int longestSeconds,
                 JSONObject translations) {
            this.hearUrl = hearUrl == null || hearUrl.isEmpty() ? DEFAULT_HEAR_URL : hearUrl;
            this.pauseSeconds = Math.max(1, pauseSeconds);
            this.nothingSeconds = Math.max(this.pauseSeconds + 1, nothingSeconds);
            this.longestSeconds = Math.max(this.nothingSeconds, longestSeconds);
            if (translations != null) {
                java.util.Iterator<String> keys = translations.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    String value = translations.optString(key, "").trim();
                    if (!value.isEmpty()) words.put(key, value);
                }
            }
        }

        String word(String key) {
            String value = words.get(key);
            return value == null ? key : value;
        }
    }

    static void configure(Settings value) { settings = value == null ? DEFAULTS : value; }
    static Settings configuration() { return settings; }

    private static final class Session {
        final Settings config = settings;
        final Listener listener;
        final String language;
        final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        volatile boolean stop;
        volatile boolean submit;
        volatile boolean canceled;
        volatile boolean failed;
        volatile boolean uploading;
        volatile boolean searching;
        volatile boolean nothingHeard;
        volatile String words = "";
        volatile HttpURLConnection connection;

        Session(String language, Listener listener) {
            this.language = language;
            this.listener = listener;
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService uploads = Executors.newSingleThreadExecutor();
    private volatile Session current;

    ShoppingVoiceInput(android.content.Context context) { }

    boolean start(String language, Listener listener) {
        if (current != null) return false;
        Session session = new Session(language, listener);
        current = session;
        new Thread(() -> record(session), "ApitapVoiceCapture").start();
        return true;
    }

    private void post(Session session, Runnable callback) {
        main.post(() -> {
            if (current == session && !session.canceled) callback.run();
        });
    }

    private void searching(Session session) {
        if (session.searching) return;
        session.searching = true;
        post(session, session.listener::onSearching);
    }

    private void record(Session session) {
        AudioRecord recorder = null;
        try {
            int minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (minimum <= 0) throw new IllegalStateException("Audio capture unavailable");
            recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(minimum, FRAME_SAMPLES * 4));
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED)
                throw new IllegalStateException("Audio capture unavailable");
            short[] frame = new short[FRAME_SAMPLES];
            long started = SystemClock.elapsedRealtime();
            long nextUpload = started + 2000;
            long lastSound = started;
            recorder.startRecording();
            while (!session.stop && !session.canceled) {
                int read = recorder.read(frame, 0, frame.length, AudioRecord.READ_BLOCKING);
                if (read <= 0) throw new IllegalStateException("Audio capture interrupted");
                int peak = 0;
                synchronized (session.pcm) {
                    for (int i = 0; i < read; i++) {
                        peak = Math.max(peak, Math.abs((int) frame[i]));
                        session.pcm.write(frame[i] & 0xff);
                        session.pcm.write((frame[i] >>> 8) & 0xff);
                    }
                }
                float level = Math.min(1f, peak / 12000f);
                post(session, () -> { if (!session.searching) session.listener.onLevel(level); });
                long now = SystemClock.elapsedRealtime();
                if (peak > 1500) {
                    lastSound = now;
                }
                if (now >= nextUpload && !session.uploading) {
                    nextUpload = now + 2000;
                    upload(session, false);
                }
                if (session.words.isEmpty()
                        && now - started >= session.config.nothingSeconds * 1000L) {
                    session.nothingHeard = true;
                    session.stop = true;
                } else if (now - started >= session.config.longestSeconds * 1000L
                        || (!session.words.isEmpty()
                            && now - lastSound >= session.config.pauseSeconds * 1000L)
                        || session.pcm.size() >= MAX_BYTES) {
                    session.submit = true;
                    session.stop = true;
                }
            }
        } catch (RuntimeException error) {
            if (!session.canceled) session.failed = true;
        } finally {
            if (recorder != null) {
                try { recorder.stop(); } catch (RuntimeException ignored) { }
                recorder.release();
            }
            if (!session.canceled) {
                if (session.nothingHeard && !session.failed) {
                    // End at the server's no-words deadline, even if an upload is still waiting.
                    post(session, () -> {
                        cancel();
                        session.listener.onFinished("", false, false);
                    });
                } else {
                    if (session.submit && !session.failed) searching(session);
                    upload(session, true);
                }
            }
        }
    }

    private void upload(Session session, boolean finalRequest) {
        byte[] snapshot;
        synchronized (session.pcm) { snapshot = wav(session.pcm.toByteArray()); }
        session.uploading = true;
        // The final snapshot is queued after any partial request, without blocking the UI.
        uploads.execute(() -> {
            if (session.canceled) return;
            if (!session.failed && snapshot.length > 44) {
                try {
                    String result = hear(session, snapshot);
                    session.words = result;
                    post(session, () -> session.listener.onText(result));
                } catch (Exception error) {
                    if (!session.canceled) {
                        session.failed = true;
                        session.stop = true;
                    }
                }
            }
            session.uploading = false;
            if (finalRequest) {
                post(session, () -> {
                    current = null;
                    session.listener.onFinished(session.words,
                            session.submit && !session.words.isEmpty() && !session.failed,
                            session.failed);
                });
            }
        });
    }

    private String hear(Session session, byte[] wav) throws Exception {
        HttpURLConnection connection = null;
        String boundary = "----ApitapVoice" + System.nanoTime();
        try {
            if (session.canceled) return "";
            connection = (HttpURLConnection) new URL(session.config.hearUrl).openConnection();
            session.connection = connection;
            if (session.canceled) return "";
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(8000);
            connection.setDoOutput(true);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            try (DataOutputStream out = new DataOutputStream(connection.getOutputStream())) {
                out.writeBytes("--" + boundary + "\r\n");
                out.writeBytes("Content-Disposition: form-data; name=\"audio\"; filename=\"voice.wav\"\r\n");
                out.writeBytes("Content-Type: audio/wav\r\n\r\n");
                out.write(wav);
                out.writeBytes("\r\n--" + boundary + "--\r\n");
            }
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK)
                throw new java.io.IOException("Voice request failed");
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            try (java.io.InputStream input = connection.getInputStream()) {
                byte[] buffer = new byte[1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (body.size() + count > 16384)
                        throw new java.io.IOException("Voice response too large");
                    body.write(buffer, 0, count);
                }
            }
            JSONObject response = new JSONObject(new String(body.toByteArray(), StandardCharsets.UTF_8));
            // The hear endpoint uses this HTTP-200 response for a silent partial snapshot.
            // Keep listening; the local no-words deadline decides when to show Try Again.
            if (response.optString("text", "").trim().isEmpty()
                    && "I did not hear anything. Please try again."
                        .equals(response.optString("error", ""))) return "";
            if (response.optBoolean("error", false)
                    || (response.has("error") && !response.isNull("error")
                        && !response.optString("error", "").isEmpty()
                        && !"false".equals(response.optString("error")))
                    || (response.has("ok") && !response.optBoolean("ok", true)))
                throw new java.io.IOException("Voice server error");
            if (!response.has("text")) throw new java.io.IOException("Missing voice text");
            return response.optString("text", "").trim();
        } finally {
            if (connection != null) connection.disconnect();
            session.connection = null;
        }
    }

    void submit() {
        Session session = current;
        if (session == null || session.searching) return;
        searching(session);
        session.submit = true;
        session.stop = true;
    }

    void cancel() {
        Session session = current;
        current = null;
        if (session == null) return;
        session.canceled = true;
        session.stop = true;
        HttpURLConnection connection = session.connection;
        if (connection != null) {
            // Disconnect off the UI thread: some HTTP implementations wait for I/O.
            new Thread(connection::disconnect, "ApitapVoiceCancel").start();
        }
    }

    private static byte[] wav(byte[] pcm) {
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + pcm.length);
        header.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII));
        header.putInt(16).putShort((short) 1).putShort((short) 1).putInt(SAMPLE_RATE);
        header.putInt(SAMPLE_RATE * 2).putShort((short) 2).putShort((short) 16);
        header.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(pcm.length);
        ByteArrayOutputStream output = new ByteArrayOutputStream(44 + pcm.length);
        output.write(header.array(), 0, 44);
        output.write(pcm, 0, pcm.length);
        return output.toByteArray();
    }
}

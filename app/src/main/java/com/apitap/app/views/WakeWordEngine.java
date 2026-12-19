package com.apitap.app.views;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.nio.FloatBuffer;
import java.util.ArrayDeque;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;

/** Foreground-only, on-device openWakeWord inference using the server's verified models. */
final class WakeWordEngine {
    private static final String TAG = "WakeWordEngine";
    private static final int SAMPLE_RATE = 16000;
    private static final int FRAME_SAMPLES = 1280;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private volatile AudioRecord recorder;
    private Thread worker;
    private long generation;

    synchronized void start(WakeModelStore.Files files, Runnable detected) {
        if (running || (worker != null && worker.isAlive()) || files == null) return;
        running = true;
        long session = ++generation;
        worker = new Thread(() -> run(files, detected, session), "ApitapWakeWord");
        worker.start();
    }

    synchronized void stop() {
        running = false;
        generation++;
        main.removeCallbacksAndMessages(null);
        AudioRecord audio = recorder;
        if (audio != null) {
            try { audio.stop(); } catch (RuntimeException ignored) { }
        }
    }

    boolean isRunning() { return running; }

    private void run(WakeModelStore.Files files, Runnable detected, long session) {
        boolean heard = false;
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
            options.setIntraOpNumThreads(1);
            options.setInterOpNumThreads(1);
            OrtEnvironment env = OrtEnvironment.getEnvironment();
            try (OrtSession mel = env.createSession(files.paths[0].getAbsolutePath(), options);
                 OrtSession embed = env.createSession(files.paths[1].getAbsolutePath(), options);
                 OrtSession word = env.createSession(files.paths[2].getAbsolutePath(), options)) {
                int melSamples = dimension(mel, 1, 1760);
                int melWindow = dimension(embed, 1, 76);
                int melBins = dimension(embed, 2, 32);
                int featureWindow = dimension(word, 1, 16);
                int featureSize = dimension(word, 2, 96);
                if (melSamples > SAMPLE_RATE * 5 || melWindow > 256 || melBins > 256
                        || featureWindow > 128 || featureSize > 1024)
                    throw new IllegalArgumentException("Wake model dimensions are too large");
                int minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (minimum <= 0) return;
                AudioRecord audio = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, Math.max(minimum, FRAME_SAMPLES * 4));
                if (audio.getState() != AudioRecord.STATE_INITIALIZED) {
                    audio.release();
                    return;
                }
                recorder = audio;
                ArrayDeque<float[]> melFrames = new ArrayDeque<>();
                ArrayDeque<float[]> features = new ArrayDeque<>();
                for (int i = 0; i < melWindow; i++) {
                    float[] padding = new float[melBins];
                    java.util.Arrays.fill(padding, 1f);
                    melFrames.addLast(padding);
                }
                for (int i = 0; i < featureWindow; i++)
                    features.addLast(new float[featureSize]);
                int rawLength = Math.max(SAMPLE_RATE * 2, melSamples);
                float[] raw = new float[rawLength];
                int writePosition = 0;
                long samples = 0;
                int newMels = 0;
                int realMelFrames = 0;
                int predictions = 0;
                int consecutiveHighScores = 0;
                short[] frame = new short[FRAME_SAMPLES];
                audio.startRecording();
                while (running) {
                    int received = 0;
                    while (running && received < FRAME_SAMPLES) {
                        int read = audio.read(frame, received, FRAME_SAMPLES - received,
                                AudioRecord.READ_BLOCKING);
                        if (read <= 0) break;
                        received += read;
                    }
                    if (!running || received != FRAME_SAMPLES) break;
                    for (int i = 0; i < FRAME_SAMPLES; i++) {
                        raw[writePosition] = frame[i];
                        writePosition = (writePosition + 1) % raw.length;
                    }
                    samples += FRAME_SAMPLES;
                    if (samples < melSamples) continue;
                    float[] slice = new float[melSamples];
                    int start = (writePosition - melSamples + raw.length) % raw.length;
                    for (int i = 0; i < melSamples; i++) slice[i] = raw[(start + i) % raw.length];
                    float[][] nextMel = runMel(env, mel, slice, melBins);
                    for (float[] next : nextMel) {
                        melFrames.addLast(next);
                        if (melFrames.size() > melWindow) melFrames.removeFirst();
                        newMels++;
                        realMelFrames = Math.min(melWindow, realMelFrames + 1);
                    }
                    // Do not produce embeddings from the artificial startup padding.
                    if (realMelFrames < melWindow || newMels < 8) continue;
                    newMels %= 8;
                    float[] embedding = runVector(env, embed,
                            flatten(melFrames, melWindow, melBins),
                            new long[]{1, melWindow, melBins, 1}, featureSize);
                    features.addLast(embedding);
                    if (features.size() > featureWindow) features.removeFirst();
                    // Every feature must come from captured audio before scoring a phrase.
                    if (++predictions < featureWindow) continue;
                    float[] score = runVector(env, word,
                            flatten(features, featureWindow, featureSize),
                            new long[]{1, featureWindow, featureSize}, 1);
                    // A single high frame can be background speech. Require the phrase
                    // model to stay above the server threshold for two audio frames.
                    consecutiveHighScores = score[0] >= files.threshold
                            ? consecutiveHighScores + 1 : 0;
                    if (consecutiveHighScores >= 2) {
                        heard = true;
                        break;
                    }
                }
            }
        } catch (Exception error) {
            Log.e(TAG, "Wake detection stopped", error);
        } finally {
            running = false;
            AudioRecord audio = recorder;
            recorder = null;
            if (audio != null) {
                try { audio.stop(); } catch (RuntimeException ignored) { }
                audio.release();
            }
            if (heard) main.post(() -> {
                synchronized (WakeWordEngine.this) {
                    if (session != generation) return;
                }
                detected.run();
            });
        }
    }

    private static int dimension(OrtSession session, int index, int fallback) throws Exception {
        TensorInfo info = (TensorInfo) session.getInputInfo().values().iterator().next().getInfo();
        long[] shape = info.getShape();
        return shape.length > index && shape[index] > 0 ? Math.toIntExact(shape[index]) : fallback;
    }

    private static float[][] runMel(OrtEnvironment env, OrtSession session,
                                     float[] samples, int bins) throws Exception {
        try (OnnxTensor input = OnnxTensor.createTensor(env, FloatBuffer.wrap(samples),
                new long[]{1, samples.length});
             OrtSession.Result result = session.run(java.util.Collections.singletonMap(
                     session.getInputNames().iterator().next(), input))) {
            OnnxTensor output = (OnnxTensor) result.get(0);
            FloatBuffer values = output.getFloatBuffer();
            if (values.remaining() % bins != 0) throw new IllegalArgumentException("Mel shape mismatch");
            int frames = values.remaining() / bins;
            float[][] mel = new float[frames][bins];
            for (int frame = 0; frame < frames; frame++)
                for (int bin = 0; bin < bins; bin++)
                    mel[frame][bin] = values.get() / 10f + 2f;
            return mel;
        }
    }

    private static float[] runVector(OrtEnvironment env, OrtSession session, float[] values,
                                     long[] shape, int length) throws Exception {
        try (OnnxTensor input = OnnxTensor.createTensor(env, FloatBuffer.wrap(values), shape);
             OrtSession.Result result = session.run(java.util.Collections.singletonMap(
                     session.getInputNames().iterator().next(), input))) {
            FloatBuffer output = ((OnnxTensor) result.get(0)).getFloatBuffer();
            if (output.remaining() < length) throw new IllegalArgumentException("Wake output is short");
            float[] data = new float[length];
            output.get(data);
            return data;
        }
    }

    private static float[] flatten(ArrayDeque<float[]> rows, int count, int width) {
        float[] data = new float[count * width];
        int index = 0;
        for (float[] row : rows) {
            if (index >= count) break;
            System.arraycopy(row, 0, data, index++ * width, width);
        }
        return data;
    }
}

package com.apitap.app.views;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Verified private storage for the three server-owned wake-word models. */
final class WakeModelStore {
    static final class Files {
        final File[] paths;
        final String phrase;
        final float threshold;

        Files(File[] paths, String phrase, float threshold) {
            this.paths = paths;
            this.phrase = phrase;
            this.threshold = threshold;
        }
    }

    private static final String[] NAMES = {"mel", "embed", "word"};
    private static final String PREFS = "shopping_wake_models";

    private WakeModelStore() { }

    static Files ensure(Context context, ShoppingHomeIcons.Wake wake) {
        if (!wake.on) return null;
        File root = new File(context.getFilesDir(), "wake_models");
        File destination = new File(root, wake.version);
        File[] wanted = paths(destination);
        if (verified(wanted, wake.hashes)) {
            remember(context, wake);
            return new Files(wanted, wake.phrase, wake.threshold);
        }
        File[] staged = new File[3];
        try {
            if (!root.exists() && !root.mkdirs()) throw new IOException("Wake directory unavailable");
            for (int i = 0; i < 3; i++) {
                staged[i] = File.createTempFile(NAMES[i] + "_", ".onnx", root);
                download(wake.urls[i], staged[i], wake.hashes[i]);
            }
            if (!destination.exists() && !destination.mkdirs())
                throw new IOException("Wake version directory unavailable");
            for (int i = 0; i < 3; i++) {
                if (wanted[i].exists() && !wanted[i].delete())
                    throw new IOException("Cannot replace wake model");
                if (!staged[i].renameTo(wanted[i])) throw new IOException("Cannot save wake model");
            }
            if (!verified(wanted, wake.hashes)) throw new IOException("Wake model check failed");
            remember(context, wake);
            return new Files(wanted, wake.phrase, wake.threshold);
        } catch (Exception ignored) {
            return previous(context, root);
        } finally {
            for (File file : staged) if (file != null && file.exists()) file.delete();
        }
    }

    private static File[] paths(File directory) {
        File[] files = new File[3];
        for (int i = 0; i < 3; i++) files[i] = new File(directory, NAMES[i] + ".onnx");
        return files;
    }

    private static void download(String address, File output, String expected) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(20000);
        connection.setInstanceFollowRedirects(false);
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK)
                throw new IOException("Wake download HTTP " + connection.getResponseCode());
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long bytes = 0;
            try (InputStream input = connection.getInputStream();
                 FileOutputStream stream = new FileOutputStream(output)) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    bytes += count;
                    if (bytes > 50L * 1024 * 1024) throw new IOException("Wake model is too large");
                    digest.update(buffer, 0, count);
                    stream.write(buffer, 0, count);
                }
                stream.getFD().sync();
            }
            if (bytes == 0 || !hex(digest.digest()).equalsIgnoreCase(expected))
                throw new IOException("Wake model hash mismatch");
        } finally {
            connection.disconnect();
        }
    }

    private static boolean verified(File[] files, String[] hashes) {
        if (hashes == null || hashes.length != 3) return false;
        try {
            for (int i = 0; i < 3; i++) {
                if (!files[i].isFile() || !hash(files[i]).equalsIgnoreCase(hashes[i])) return false;
            }
            return true;
        } catch (Exception error) { return false; }
    }

    private static String hash(File file) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return hex(digest.digest());
    }

    private static String hex(byte[] bytes) {
        char[] digits = "0123456789abcdef".toCharArray();
        char[] result = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            result[2 * i] = digits[(bytes[i] >>> 4) & 15];
            result[2 * i + 1] = digits[bytes[i] & 15];
        }
        return new String(result);
    }

    private static void remember(Context context, ShoppingHomeIcons.Wake wake) {
        try {
            JSONObject info = new JSONObject();
            info.put("version", wake.version);
            info.put("phrase", wake.phrase);
            info.put("threshold", wake.threshold);
            JSONArray hashes = new JSONArray();
            for (String hash : wake.hashes) hashes.put(hash);
            info.put("hashes", hashes);
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString("active", info.toString()).apply();
        } catch (Exception ignored) { }
    }

    private static Files previous(Context context, File root) {
        String saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("active", null);
        if (saved == null) return null;
        try {
            JSONObject info = new JSONObject(saved);
            String version = info.getString("version");
            if (!version.matches("[a-zA-Z0-9_.-]{1,40}")) return null;
            JSONArray array = info.getJSONArray("hashes");
            if (array.length() != 3) return null;
            String[] hashes = {array.getString(0), array.getString(1), array.getString(2)};
            File[] files = paths(new File(root, version));
            return verified(files, hashes) ? new Files(files, info.getString("phrase"),
                    (float) info.getDouble("threshold")) : null;
        } catch (Exception ignored) { return null; }
    }
}

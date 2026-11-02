package com.apitap.app.views.fragments.checkinTv;

import java.net.URI;
import java.net.URLDecoder;
import java.util.Locale;

/** Routes provider pages before the native audio player is created; never extracts media streams. */
final class StreamSource {
    enum Type { DIRECT, YOUTUBE, VIMEO }
    final Type type;
    final String value;

    private StreamSource(Type type, String value) {
        this.type = type;
        this.value = value;
    }

    static StreamSource parse(String input) {
        try {
            if (input == null || input.trim().isEmpty()) throw new IllegalArgumentException();
            String value = input.trim();
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null) throw new IllegalArgumentException();
            host = host.toLowerCase(Locale.US);
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                throw new IllegalArgumentException();
            }
            String[] path = uri.getPath().split("/");
            if (host.equals("youtu.be") || host.equals("www.youtu.be")
                    || host.equals("youtube.com") || host.endsWith(".youtube.com")
                    || host.equals("youtube-nocookie.com") || host.endsWith(".youtube-nocookie.com")) {
                String id = null;
                if (host.endsWith("youtu.be") && path.length == 2) id = path[1];
                else if ("/watch".equals(uri.getPath())) id = query(uri, "v");
                else if (path.length == 3 && ("live".equals(path[1])
                        || "shorts".equals(path[1]) || "embed".equals(path[1]))) id = path[2];
                if (id == null || !id.matches("[A-Za-z0-9_-]{11}")) throw new IllegalArgumentException();
                return new StreamSource(Type.YOUTUBE, id);
            }
            if (host.equals("vimeo.com") || host.endsWith(".vimeo.com")) {
                // Vimeo also supplies direct media URLs, e.g. /external/...hd.mp4.
                if (uri.getPath().toLowerCase(Locale.US).matches(".*\\.(mp4|m3u8|mpd|webm|mov|m4v|mkv|ts)$")) {
                    return new StreamSource(Type.DIRECT, value);
                }
                String id = null;
                String hash = query(uri, "h");
                // An unlisted hash can be all digits; do not mistake it for the ID.
                if (path.length >= 2 && path[1].matches("[0-9]+")) {
                    id = path[1];
                    if (hash == null && path.length == 3) hash = path[2];
                    if (path.length > 3) throw new IllegalArgumentException();
                }
                // Player, channel and group video URLs.
                for (int i = path.length - 1; id == null && i >= 1; i--) {
                    if (path[i].matches("[0-9]+")) {
                        id = path[i];
                        if (hash == null && i + 1 < path.length) hash = path[i + 1];
                        break;
                    }
                }
                if (id == null || (hash != null && !hash.matches("[A-Za-z0-9]+"))) {
                    throw new IllegalArgumentException();
                }
                return new StreamSource(Type.VIMEO, "https://player.vimeo.com/video/" + id
                        + (hash == null ? "" : "?h=" + hash));
            }
            return new StreamSource(Type.DIRECT, value);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid or unsupported stream URL", e);
        }
    }

    private static String query(URI uri, String key) throws Exception {
        if (uri.getRawQuery() == null) return null;
        for (String pair : uri.getRawQuery().split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length == 2 && key.equals(URLDecoder.decode(parts[0], "UTF-8"))) {
                return URLDecoder.decode(parts[1], "UTF-8");
            }
        }
        return null;
    }
}

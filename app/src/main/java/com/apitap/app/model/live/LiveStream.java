package com.apitap.app.model.live;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;

/** Stream returned by the advertising service; availability is decided by the backend. */
public final class LiveStream {
    public final String id, name, url;
    public LiveStream(String id, String name, String url) {
        this.id = id; this.name = name; this.url = url;
    }
    public static List<LiveStream> decode(String json) {
        JsonArray rows = JsonParser.parseString(json).getAsJsonArray();
        List<LiveStream> streams = new ArrayList<>();
        for (JsonElement row : rows) {
            JsonObject object = row.getAsJsonObject();
            LiveStream stream = new LiveStream(object.get("id").getAsString(),
                    object.get("name").getAsString(), object.get("url").getAsString());
            if (!stream.isValid()) throw new IllegalArgumentException("Invalid live stream");
            streams.add(stream);
        }
        return streams;
    }
    public boolean isValid() {
        return valid(id) && valid(name) && valid(url);
    }
    public static boolean valid(String value) {
        return value != null && !value.trim().isEmpty() && !"null".equalsIgnoreCase(value.trim());
    }
}

package com.apitap.app.model.live;

import java.util.ArrayList;
import java.util.List;

/** Debug harness only. Supply owned/authorized playback URLs; no production factory references this. */
public final class DemoLiveStreamRepository implements LiveStreamRepository {
    public final List<LiveStream> streams = new ArrayList<>();
    public String error;
    public void load(String merchant, Callback callback) {
        if (error != null) callback.error(error);
        else callback.success(new ArrayList<>(streams));
    }
    public void cancel() { }
}

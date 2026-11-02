package com.apitap.app.model.live;

import android.util.Log;
import com.apitap.app.BuildConfig;
import java.util.List;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Response;

/** Loads backend-selected active streams; a merchant-bound location filter is optional. */
public final class RetrofitLiveStreamRepository implements LiveStreamRepository {
    public interface Contract {
        String checkedInLocation(String merchantId);
        List<LiveStream> decode(ResponseBody body) throws Exception;
    }
    private final Api api;
    private final Contract contract;
    private Call<ResponseBody> pending;
    public RetrofitLiveStreamRepository(Api api, Contract contract) {
        this.api = api; this.contract = contract;
    }
    public void load(String merchant, Callback callback) {
        cancel();
        if (!LiveStream.valid(merchant) || merchant.trim().length() != 20) {
            debugLog("Request skipped: merchantId must be a 20-character NMC ID.");
            callback.error("Open a merchant with a valid merchant ID first."); return;
        }
        String location = contract.checkedInLocation(merchant);
        if (location != null) {
            try {
                if (Long.parseLong(location) <= 0) throw new NumberFormatException();
            } catch (NumberFormatException e) {
                debugLog("Request skipped: locationId must be a positive number.");
                callback.error("Invalid store selection. Select a store and retry."); return;
            }
        }
        pending = api.get(merchant.trim(), location);
        pending.enqueue(new retrofit2.Callback<ResponseBody>() {
            public void onResponse(Call<ResponseBody> call, Response<ResponseBody> response) {
                try {
                    if (call != pending || call.isCanceled()) return;
                    if (!response.isSuccessful() || response.body() == null) {
                        debugLog("Unable to load streams: HTTP " + response.code()
                                + ", body present=" + (response.body() != null));
                        callback.error("Unable to load live streams. Refresh to retry."); return;
                    }
                    List<LiveStream> streams = contract.decode(response.body());
                    if (streams == null) throw new IllegalArgumentException("Missing stream list");
                    debugLog("Loaded " + streams.size() + " live stream(s).");
                    callback.success(streams);
                } catch (Exception e) {
                    debugLog("Unable to decode live streams: " + e.getClass().getSimpleName());
                    callback.error("Unable to read the live stream response. Refresh to retry.");
                } finally {
                    if (response.body() != null) response.body().close();
                    if (response.errorBody() != null) response.errorBody().close();
                }
            }
            public void onFailure(Call<ResponseBody> call, Throwable error) {
                debugLog(call.isCanceled() ? "Request canceled."
                        : "Request failed: " + error.getClass().getSimpleName() + ": " + error.getMessage());
                if (call == pending && !call.isCanceled()) callback.error("Connection failed. Check your connection and retry.");
            }
        });
    }
    private static void debugLog(String message) {
        if (BuildConfig.DEBUG) Log.d("ListenLiveApi", message);
    }
    public void cancel() { if (pending != null) pending.cancel(); pending = null; }
}

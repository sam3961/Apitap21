package com.apitap.app.model.live;

import android.content.Context;
import android.util.Log;
import com.apitap.app.BuildConfig;
import java.util.List;
import okhttp3.OkHttpClient;
import okhttp3.ResponseBody;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.Retrofit;
import retrofit2.http.Query;

/** Callbacks must be delivered on the main thread. Implementations must not cache active lists. */
public interface LiveStreamRepository {
    interface Callback {
        void success(List<LiveStream> streams);
        void error(String message);
    }
    void load(String merchantId, Callback callback);
    void cancel();

    // Advertising service uses its own base URL, without the legacy advertising prefix.
    interface Api {
        @GET("/campaigns/api/live-streams")
        Call<ResponseBody> get(@Query("merchantId") String merchantId, @Query("locationId") String locationId);
    }

    static LiveStreamRepository production(Context context) {
        OkHttpClient.Builder client = new OkHttpClient.Builder();
        if (BuildConfig.DEBUG) {
            HttpLoggingInterceptor logging = new HttpLoggingInterceptor(
                    message -> Log.d("ListenLiveApi", message));
            logging.setLevel(HttpLoggingInterceptor.Level.BODY);
            client.addInterceptor(logging);
        }
        Api api = new Retrofit.Builder()
                .baseUrl("https://aiodctesting.org:3181/")
                .client(client.build())
                .build()
                .create(Api.class);
        return new RetrofitLiveStreamRepository(api, new RetrofitLiveStreamRepository.Contract() {
            public String checkedInLocation(String merchantId) {
                // No verified merchant-bound store selection exists in this entry point.
                // Null omits the optional filter and requests all active merchant streams.
                return null;
            }
            public List<LiveStream> decode(ResponseBody body) throws Exception {
                return LiveStream.decode(body.string());
            }
        });
    }
}

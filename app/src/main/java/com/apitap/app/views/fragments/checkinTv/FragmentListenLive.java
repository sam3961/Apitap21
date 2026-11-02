package com.apitap.app.views.fragments.checkinTv;

import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.media.AudioManager;
import android.content.Context;
import com.apitap.app.BuildConfig;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import com.apitap.app.views.fragments.checkinTv.adapter.AdapterStreamDirectory;
import com.apitap.app.R;
import com.apitap.app.model.Constants;
import com.apitap.app.model.preferences.ATPreferences;
import com.apitap.app.model.live.LiveStream;
import com.apitap.app.model.live.LiveStreamRepository;
import com.apitap.app.views.fragments.BaseFragment;
import com.google.android.exoplayer2.*;
import com.google.android.exoplayer2.audio.AudioAttributes;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import java.util.ArrayList;
import java.util.List;

/** Foreground-only playback. Returning always revalidates availability before selection. */
public class FragmentListenLive extends BaseFragment {
    private LiveStreamRepository repository;
    private SimpleExoPlayer player;
    private EmbeddedStreamPlayer embeddedPlayer;
    private boolean embeddedPlaybackRequested;
    private FrameLayout webContainer;
    private TextView status;
    private ProgressBar loading;
    private RecyclerView list;
    private AdapterStreamDirectory streamAdapter;
    private Button pause;
    private final List<LiveStream> streams = new ArrayList<>();
    private LiveStream selected;
    private int generation;
    private boolean active;

    protected LiveStreamRepository createRepository() {
        return LiveStreamRepository.production(requireContext());
    }
    @Override public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle state) {
        return inflater.inflate(R.layout.fragment_stream_directory, container, false);
    }
    @Override public void onViewCreated(View view, Bundle state) {
        super.onViewCreated(view, state);
        repository = createRepository();
        status = view.findViewById(R.id.liveStatus);
        loading = view.findViewById(R.id.liveLoading);
        list = view.findViewById(R.id.rvStreamDirectory);
        ((TextView) view.findViewById(R.id.textViewDirectoryTitle)).setText("Listen Live");
        view.findViewById(R.id.liveStatusPanel).setVisibility(View.VISIBLE);
        view.findViewById(R.id.liveControls).setVisibility(View.VISIBLE);
        streamAdapter = AdapterStreamDirectory.forLiveStreams(requireContext(), position -> {
            LiveStream stream = streams.get(position);
            if (stream == selected) togglePlayback();
            else play(stream);
        });
        list.setAdapter(streamAdapter);
        pause = view.findViewById(R.id.livePause);
        webContainer = view.findViewById(R.id.liveWebContainer);
        view.findViewById(R.id.imageViewBack).setOnClickListener(v -> getParentFragmentManager().popBackStack());
        view.findViewById(R.id.liveRefresh).setOnClickListener(v -> refresh());
        view.findViewById(R.id.liveStop).setOnClickListener(v -> { release(); render(); status.setText("Stopped"); });
        pause.setOnClickListener(v -> togglePlayback());
    }
    @Override public void onResume() { super.onResume(); active = true; refresh(); }
    private void refresh() {
        int request = ++generation;
        repository.cancel();
        release(); // Never continue playback while availability is unknown or stale.
        streams.clear(); render(); loading.setVisibility(View.VISIBLE); status.setText("Loading live streams…");
        String merchant = ATPreferences.readString(requireContext(), Constants.MERCHANT_ID);
        repository.load(merchant, new LiveStreamRepository.Callback() {
            public void success(List<LiveStream> result) {
                if (!active || request != generation) return;
                loading.setVisibility(View.GONE);
                if (result != null) for (LiveStream stream : result) {
                    if (stream != null && stream.isValid()) streams.add(stream);
                }
                render(); status.setText(streams.isEmpty() ? "No live streams available" : "Tap a stream to listen");
            }
            public void error(String message) {
                if (!active || request != generation) return;
                loading.setVisibility(View.GONE); status.setText(message);
            }
        });
    }
    private void render() {
        streamAdapter.submitLiveStreams(streams, selected, embeddedPlayer != null
                ? embeddedPlaybackRequested : player != null && player.getPlayWhenReady()
                && player.getPlaybackState() != Player.STATE_ENDED);
        pause.setEnabled(player != null || embeddedPlayer != null);
        pause.setText(embeddedPlayer != null ? (embeddedPlaybackRequested ? "Pause" : "Resume")
                : player != null && player.getPlaybackState() == Player.STATE_ENDED
                ? "Replay" : player != null && player.getPlayWhenReady() ? "Pause" : "Resume");
    }
    private void togglePlayback() {
        if (embeddedPlayer != null) {
            embeddedPlaybackRequested = !embeddedPlaybackRequested;
            if (embeddedPlaybackRequested) embeddedPlayer.resume();
            else embeddedPlayer.pause();
            status.setText(embeddedPlaybackRequested ? "Starting playback…" : "Paused: " + selected.name);
            render();
        } else if (player != null) {
            if (player.getPlaybackState() == Player.STATE_ENDED) {
                player.seekTo(0);
                player.play();
            } else player.setPlayWhenReady(!player.getPlayWhenReady());
        }
    }
    private void play(LiveStream stream) {
        release();
        StreamSource source;
        try {
            source = StreamSource.parse(stream.url);
        } catch (IllegalArgumentException e) {
            render();
            status.setText("Invalid or unsupported playback URL. Select another stream.");
            return;
        }
        if (source.type != StreamSource.Type.DIRECT) {
            selected = stream;
            webContainer.setVisibility(View.VISIBLE);
            status.setText("Loading player… Use the video controls to play or pause.");
            render();
            try {
                embeddedPlaybackRequested = true;
                embeddedPlayer = new EmbeddedStreamPlayer(webContainer, source, (state, detail) -> {
                    if (!active || selected != stream || status == null) return;
                    if (BuildConfig.DEBUG) Log.d("ListenLivePlayer", "Embedded " + state + ": " + detail);
                    embeddedPlaybackRequested = "playing".equals(state);
                    render();
                    status.setText("playing".equals(state) ? "Playing: " + stream.name
                            : "paused".equals(state) ? "Paused: " + stream.name
                            : "ended".equals(state) ? "Stream ended" : detail);
                });
                render();
            } catch (Exception e) {
                if (BuildConfig.DEBUG) Log.e("ListenLivePlayer", "Unable to create embedded player", e);
                release();
                render();
                status.setText("Unable to load the video player. Check Android System WebView and retry.");
            }
            return;
        }
        Uri uri = Uri.parse(source.value);
        selected = stream;
        if (BuildConfig.DEBUG) {
            AudioManager audio = (AudioManager) requireContext().getSystemService(Context.AUDIO_SERVICE);
            Log.d("ListenLivePlayer", "Selected stream id=" + stream.id
                    + ", mediaVolume=" + audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    + "/" + audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    + ", muted=" + audio.isStreamMute(AudioManager.STREAM_MUSIC));
        }
        DefaultTrackSelector trackSelector = new DefaultTrackSelector(requireContext());
        player = new SimpleExoPlayer.Builder(requireContext()).setTrackSelector(trackSelector).build();
        // Select only audio, including when the source also contains video tracks.
        DefaultTrackSelector.ParametersBuilder parameters = trackSelector.buildUponParameters();
        for (int i = 0; i < player.getRendererCount(); i++) {
            if (player.getRendererType(i) != C.TRACK_TYPE_AUDIO) {
                parameters.setRendererDisabled(i, true);
            }
        }
        trackSelector.setParameters(parameters);
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.CONTENT_TYPE_MUSIC).build(), true);
        player.setHandleAudioBecomingNoisy(true);
        player.addListener(new Player.EventListener() {
            @Override public void onPlaybackStateChanged(int state) {
                if (player == null) return;
                logPlaybackState();
                render();
                updatePlaybackStatus();
            }
            @Override public void onPlayWhenReadyChanged(boolean ready, int reason) {
                if (active) { logPlaybackState(); render(); updatePlaybackStatus(); }
            }
            @Override public void onIsPlayingChanged(boolean isPlaying) {
                if (active) { logPlaybackState(); updatePlaybackStatus(); }
            }
            @Override public void onPlayerError(ExoPlaybackException error) {
                if (BuildConfig.DEBUG) Log.e("ListenLivePlayer", "Playback failed", error);
                release(); render(); status.setText("Playback failed. Refresh and try again, or select another stream.");
            }
        });
        player.setMediaItem(MediaItem.fromUri(uri)); player.prepare(); player.play(); render();
    }
    private void logPlaybackState() {
        if (!BuildConfig.DEBUG || player == null) return;
        String state;
        switch (player.getPlaybackState()) {
            case Player.STATE_BUFFERING: state = "BUFFERING"; break;
            case Player.STATE_READY: state = "READY"; break;
            case Player.STATE_ENDED: state = "ENDED"; break;
            default: state = "IDLE";
        }
        Format audio = player.getAudioFormat();
        Log.d("ListenLivePlayer", "state=" + state + ", playing=" + player.isPlaying()
                + ", playWhenReady=" + player.getPlayWhenReady()
                + ", suppressionReason=" + player.getPlaybackSuppressionReason()
                + ", positionMs=" + player.getCurrentPosition() + ", durationMs=" + player.getDuration()
                + ", audio=" + (audio == null ? "not selected" : audio.sampleMimeType
                + ", sampleRate=" + audio.sampleRate + ", channels=" + audio.channelCount));
    }
    private void updatePlaybackStatus() {
        if (player == null || selected == null || status == null) return;
        if (player.getPlaybackState() == Player.STATE_BUFFERING) status.setText("Buffering…");
        else if (player.getPlaybackState() == Player.STATE_ENDED) status.setText("Stream ended");
        else status.setText((player.isPlaying() ? "Listening: " : player.getPlayWhenReady()
                ? "Waiting for audio: " : "Paused: ") + selected.name);
    }
    private void release() {
        embeddedPlaybackRequested = false;
        if (embeddedPlayer != null) {
            embeddedPlayer.destroy();
            embeddedPlayer = null;
        }
        if (webContainer != null) webContainer.setVisibility(View.GONE);
        SimpleExoPlayer old = player; player = null; selected = null;
        if (old != null) old.release();
    }
    @Override public void onPause() {
        active = false; generation++; repository.cancel(); release(); super.onPause();
    }
    @Override public void onDestroyView() {
        repository.cancel(); release(); streams.clear();
        list.setAdapter(null);
        streamAdapter = null; webContainer = null; list = null; status = null; loading = null; pause = null; repository = null;
        super.onDestroyView();
    }
}

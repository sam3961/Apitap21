package com.apitap.app.views.fragments.storefront.adapter;

import android.content.Context;
import android.net.Uri;
import android.os.Parcelable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.viewpager.widget.PagerAdapter;

import com.apitap.app.App;
import com.apitap.app.R;
import com.apitap.app.model.Constants;
import com.apitap.app.model.customclasses.CustomImageView;
import com.apitap.app.model.preferences.ATPreferences;
import com.apitap.app.model.storeFrontItems.ads.AdsData;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.DefaultRenderersFactory;
import com.google.android.exoplayer2.LoadControl;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.PlaybackPreparer;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.source.MediaSource;
import com.google.android.exoplayer2.source.ProgressiveMediaSource;
import com.google.android.exoplayer2.trackselection.AdaptiveTrackSelection;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.trackselection.TrackSelector;
import com.google.android.exoplayer2.ui.PlayerView;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DefaultBandwidthMeter;
import com.google.android.exoplayer2.upstream.DefaultDataSourceFactory;
import com.google.android.exoplayer2.upstream.DefaultHttpDataSourceFactory;
import com.google.android.exoplayer2.util.Util;

import java.util.ArrayList;
import java.util.List;


public class AdapterStoreAdsPager extends PagerAdapter implements PlaybackPreparer {


    private final LayoutInflater inflater;
    private final Context context;
    private List<AdsData> adsList;
    private PlayerView playerView;
    private View activePage;
    private AdsItemClick adapterClick;
    private SimpleExoPlayer player;
    private String videoUrl = "";

    public AdapterStoreAdsPager(Context context, ArrayList<AdsData> result, AdsItemClick adapterClick) {

        this.context = context;
        this.adsList = result;
        this.adapterClick = adapterClick;
        inflater = LayoutInflater.from(context);

    }

    @Override
    public int getCount() {
        return adsList.size();
    }

    @Override
    public Object instantiateItem(ViewGroup container, final int position) {
        View view = inflater.inflate(R.layout.adapter_store_pager, container, false);
        assert view != null;
        final CustomImageView imageView = view.findViewById(R.id.image);
        final ImageView imageViewSeen = view.findViewById(R.id.seen);
        final TextView textViewStoreName = view.findViewById(R.id.textViewStoreName);
        final TextView textViewAdTitle = view.findViewById(R.id.textViewAdTitle);
        PlayerView pagePlayerView = view.findViewById(R.id.video_view);

        if (adsList.get(position).getIsSeen().equals("true"))
            imageViewSeen.setImageDrawable(context.getResources().getDrawable(R.drawable.grey_seen));
        else
            imageViewSeen.setImageDrawable(context.getResources().getDrawable(R.drawable.green_seen));

        boolean hasVideo = adsList.get(position).getVideoUrl() != null
                && !adsList.get(position).getVideoUrl().isEmpty();
        if (!hasVideo) {
            Glide.with(context).load(ATPreferences.readString(context, Constants.KEY_IMAGE_URL)
                    + adsList.get(position).getImageUrl()).placeholder
                    (R.drawable.loading_no_border).diskCacheStrategy(DiskCacheStrategy.AUTOMATIC).into(imageView);
        }


        textViewAdTitle.setText(adsList.get(position).getAdName());
        textViewStoreName.setText(adsList.get(position).getStoreName());

        if (hasVideo) {
            pagePlayerView.setVisibility(View.VISIBLE);
        } else {
            pagePlayerView.setVisibility(View.GONE);
        }

        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                releasePlayer();
                adapterClick.onAdClick(position);
            }
        });


        container.addView(view, 0);
        return view;
    }


    @Override
    public boolean isViewFromObject(View view, Object object) {
        return view.equals(object);
    }

    @Override
    public void restoreState(Parcelable state, ClassLoader loader) {

    }

    @Override
    public Parcelable saveState() {
        return null;
    }


    @Override
    public void destroyItem(ViewGroup container, int position, Object object) {
        if (object == activePage) {
            releasePlayer();
            activePage = null;
        }
        container.removeView((View) object);
    }

    @Override
    public void setPrimaryItem(ViewGroup container, int position, Object object) {
        if (object == activePage) return;
        releasePlayer();
        activePage = (View) object;
        videoUrl = adsList.get(position).getVideoUrl();
        if (videoUrl != null && !videoUrl.isEmpty()) {
            playerView = activePage.findViewById(R.id.video_view);
            playerReadyInitialization();
            initializePlayer(videoUrl);
        }
    }

    public interface AdsItemClick {
        public void onAdClick(int position);
    }


    @Override
    public void preparePlayback() {
        if (player != null && !videoUrl.isEmpty())
            initializePlayer(videoUrl);
    }


    private void playerReadyInitialization() {
        // Create an instance of the AdaptiveTrackSelection.Factory
        AdaptiveTrackSelection.Factory adaptiveTrackSelectionFactory = new AdaptiveTrackSelection.Factory();

        // Initialize the TrackSelector with the AdaptiveTrackSelection.Factory
        TrackSelector trackSelector = new DefaultTrackSelector(context, adaptiveTrackSelectionFactory);

// 2. Create a default LoadControl
        LoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(15000, 50000, 1500, 5000)
                .build();

        @DefaultRenderersFactory.ExtensionRendererMode int extensionRendererMode =
                App.getInstance().useExtensionRenderers()
                        ? (DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
                        : DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF;


        DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(context)
                .setExtensionRendererMode(extensionRendererMode);


        player = new SimpleExoPlayer.Builder(context, renderersFactory)
                .setTrackSelector(trackSelector)
                .setLoadControl(loadControl)
                .build();
    }

    public void initializePlayer(String videoUrl) {

        final Uri videoUri = Uri.parse(ATPreferences.readString(context, Constants.KEY_VIDEO_URL) + videoUrl);
        MediaSource mediaSources = buildMediaSource(videoUri);
        playerView.setPlaybackPreparer(this);
        playerView.setPlayer(player);
//        player.addListener(eventLogger);
        player.setRepeatMode(Player.REPEAT_MODE_ALL);
        player.setPlayWhenReady(true); //run file/link when ready to play.
        player.setVolume(0f);
        player.prepare(mediaSources, false, false);
    }

    private MediaSource buildMediaSource(Uri videoUri) {
        String userAgent = Util.getUserAgent(context, context.getString(R.string.app_name));
        DefaultBandwidthMeter bandwidthMeter = new DefaultBandwidthMeter();
        DataSource.Factory dataSourceFactory = new DefaultDataSourceFactory(context, bandwidthMeter,
                new DefaultHttpDataSourceFactory(userAgent, bandwidthMeter));
        return new ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(MediaItem.fromUri(videoUri));
    }


    public void releasePlayer() {
        if (player != null) {
            player.setPlayWhenReady(false);
            if (playerView != null) playerView.setPlayer(null);
            player.stop();
            player.release();
            player = null;
        }
        playerView = null;
    }

    public void pauseResumePlayer(boolean isPause) {
        if (player != null) {
            player.setPlayWhenReady(!player.getPlayWhenReady());

        }
    }

    public void seekToStart() {
        if (player != null && !videoUrl.isEmpty()) {
            player.seekTo(0);
        }
    }

}


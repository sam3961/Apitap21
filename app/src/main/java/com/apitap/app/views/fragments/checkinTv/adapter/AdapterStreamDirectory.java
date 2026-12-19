package com.apitap.app.views.fragments.checkinTv.adapter;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import android.content.res.ColorStateList;

import androidx.recyclerview.widget.RecyclerView;

import com.apitap.app.R;
import com.apitap.app.model.live.LiveStream;
import java.util.List;

import java.util.ArrayList;

/**
 * Created by Shami on 1/9/16.
 */

public class AdapterStreamDirectory extends RecyclerView.Adapter<AdapterStreamDirectory.ViewHolder> {
    private Context context;
    private OnItemClickListener adapterClick;
    private ArrayList<String> requestList;
    private List<LiveStream> liveStreams;
    private LiveStream selectedStream;
    private boolean playbackRequested;

    public static AdapterStreamDirectory forLiveStreams(Context context, OnItemClickListener listener) {
        AdapterStreamDirectory adapter = new AdapterStreamDirectory(context, new ArrayList<>(), listener);
        adapter.liveStreams = new ArrayList<>();
        return adapter;
    }

    public void submitLiveStreams(List<LiveStream> streams, LiveStream selected, boolean playbackRequested) {
        liveStreams = new ArrayList<>(streams);
        selectedStream = selected;
        this.playbackRequested = playbackRequested;
        notifyDataSetChanged();
    }

    public AdapterStreamDirectory(Context context, ArrayList<String> requestList,OnItemClickListener adapterClick) {
        this.requestList = requestList;
        this.context = context;
        this.adapterClick = adapterClick;
    }



    @Override
    public ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.adapter_stream_directory, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, final int position) {


        boolean selected = liveStreams != null && liveStreams.get(position) == selectedStream;
        if (liveStreams != null) {
            LiveStream stream = liveStreams.get(position);
            holder.textViewChannelName.setText(stream.name);
        } else {
            holder.textViewChannelName.setText(requestList.get(position));
        }
        holder.textViewChannelDescription.setText(selected
                ? R.string.live_audio_selected : R.string.live_audio_tap);
        holder.textViewChannelDescription.setTextColor(ContextCompat.getColor(context, selected
                ? R.color.live_audio_selected_text : R.color.live_audio_secondary));
        holder.itemView.setSelected(selected);
        holder.card.setSelected(selected);
        holder.badge.setSelected(selected);
        holder.number.setText(String.valueOf(position + 1));
        int iconColor = ContextCompat.getColor(context, selected
                ? R.color.colorPurple : R.color.live_audio_icon);
        holder.number.setTextColor(iconColor);
        ImageViewCompat.setImageTintList(holder.tv, ColorStateList.valueOf(iconColor));
        holder.playPause.setSelected(selected);
        ImageViewCompat.setImageTintList(holder.playPause, ColorStateList.valueOf(
                ContextCompat.getColor(context, selected ? R.color.colorWhite : R.color.live_audio_text)));
        boolean showPause = selected && playbackRequested;
        holder.playPause.setImageResource(showPause ? R.drawable.ic_pause_24 : R.drawable.ic_baseline_play_arrow_24);
        holder.card.setContentDescription(context.getString(showPause
                ? R.string.live_audio_pause_channel : R.string.live_audio_play,
                holder.textViewChannelName.getText()) + ", "
                + holder.textViewChannelDescription.getText());
        holder.card.setOnClickListener(v -> {
            int current = holder.getBindingAdapterPosition();
            if (current != RecyclerView.NO_POSITION) adapterClick.onItemClick(current);
        });

    }

    @Override
    public long getItemId(int i) {
        return i;
    }

    @Override
    public int getItemCount() {
        return liveStreams == null ? requestList.size() : liveStreams.size();
    }


    public class ViewHolder extends RecyclerView.ViewHolder {

        private TextView textViewChannelName, textViewChannelDescription, number;
        private ImageView playPause, tv;
        private View card, badge;

        public ViewHolder(View itemView) {
            super(itemView);
            playPause = itemView.findViewById(R.id.imageViewNext);
            textViewChannelName = itemView.findViewById(R.id.textViewChannelName);
            textViewChannelDescription = itemView.findViewById(R.id.textViewChannelDescription);
            card = itemView.findViewById(R.id.liveChannelCard);
            badge = itemView.findViewById(R.id.liveTvBadge);
            number = itemView.findViewById(R.id.liveTvNumber);
            tv = itemView.findViewById(R.id.imageViewTv);
            textViewChannelName.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            textViewChannelDescription.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);


        }
    }

    public interface OnItemClickListener {
        public void onItemClick(int position);
    }
}

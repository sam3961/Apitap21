package com.apitap.app.views.fragments.checkinTv.adapter;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.ImageButton;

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


        if (liveStreams != null) {
            LiveStream stream = liveStreams.get(position);
            holder.textViewChannelName.setText(stream.name);
            holder.textViewChannelDescription.setText(stream == selectedStream ? "Selected" : "Tap to listen");
            holder.itemView.setSelected(stream == selectedStream);
        }
        boolean showPause = liveStreams != null && liveStreams.get(position) == selectedStream && playbackRequested;
        holder.playPause.setImageResource(showPause ? R.drawable.ic_pause_24 : R.drawable.ic_baseline_play_arrow_24);
        holder.playPause.setContentDescription(showPause ? "Pause" : "Play");
        holder.playPause.setOnClickListener(v -> holder.itemView.performClick());
        holder.itemView.setOnClickListener(v -> {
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
       // return requestList.size();
        return liveStreams == null ? 6 : liveStreams.size();
    }


    public class ViewHolder extends RecyclerView.ViewHolder {

        private TextView textViewChannelName, textViewChannelDescription;
        private ImageView playPause;

        public ViewHolder(View itemView) {
            super(itemView);
            playPause = itemView.findViewById(R.id.imageViewNext);
            textViewChannelName = itemView.findViewById(R.id.textViewChannelName);
            textViewChannelDescription = itemView.findViewById(R.id.textViewChannelDescription);


        }
    }

    public interface OnItemClickListener {
        public void onItemClick(int position);
    }
}

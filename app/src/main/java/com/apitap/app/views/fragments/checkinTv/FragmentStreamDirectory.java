package com.apitap.app.views.fragments.checkinTv;

import com.apitap.app.R;

/** Storefront entry point using the same real channel list and player as Listen Live. */
public class FragmentStreamDirectory extends FragmentListenLive {
    @Override protected int directoryTitle() { return R.string.live_audio_directory; }
}

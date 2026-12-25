package com.gathin.tvhome;

/** Called on the main thread when a preview feed has loaded new items. */
interface FeedListener {
    void onFeedUpdated();
}

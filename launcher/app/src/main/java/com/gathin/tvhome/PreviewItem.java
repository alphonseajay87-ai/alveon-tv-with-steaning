package com.gathin.tvhome;

import android.graphics.Bitmap;

/** One picture plus caption on the home screen's top shelf (a trending YouTube video or a Netflix title). */
final class PreviewItem {
    final String id;
    final String title;
    /** Channel name or release year; may be empty. */
    final String subtitle;
    final Bitmap thumb;

    PreviewItem(String id, String title, String subtitle, Bitmap thumb) {
        this.id = id;
        this.title = title;
        this.subtitle = subtitle == null ? "" : subtitle;
        this.thumb = thumb;
    }
}

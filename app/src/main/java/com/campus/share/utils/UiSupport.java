package com.campus.share.utils;

import android.content.Context;
import android.view.View;

public final class UiSupport {
    private UiSupport() {}

    public static void clipToOutline(View... views) {
        if (views == null) return;
        for (View view : views) {
            if (view != null) view.setClipToOutline(true);
        }
    }

    public static int listingColumns(Context context) {
        android.content.res.Configuration config = context.getResources().getConfiguration();
        int width = config.screenWidthDp;
        if (width < 360 || (config.fontScale >= 1.3f && width < 600)) return 1;
        return Math.max(2, Math.min(4, width / 200));
    }
}

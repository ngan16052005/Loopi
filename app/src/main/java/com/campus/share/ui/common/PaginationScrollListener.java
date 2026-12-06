package com.campus.share.ui.common;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

/**
 * Triggers cursor pagination cleanly when the user scrolls within {@code threshold} items
 * of the bottom of a LinearLayoutManager / GridLayoutManager RecyclerView.
 */
public final class PaginationScrollListener extends RecyclerView.OnScrollListener {

    public interface Callback {
        boolean canLoadMore();
        void onLoadMore();
    }

    private static final int DEFAULT_VISIBLE_THRESHOLD = 3;

    private final Callback callback;
    private final int visibleThreshold;

    public PaginationScrollListener(@NonNull Callback callback) {
        this(callback, DEFAULT_VISIBLE_THRESHOLD);
    }

    public PaginationScrollListener(@NonNull Callback callback, int visibleThreshold) {
        this.callback = callback;
        this.visibleThreshold = Math.max(1, visibleThreshold);
    }

    @Override
    public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
        super.onScrolled(recyclerView, dx, dy);
        if (dy <= 0 || !callback.canLoadMore()) return;

        RecyclerView.LayoutManager lm = recyclerView.getLayoutManager();
        if (!(lm instanceof LinearLayoutManager)) return;
        int total = lm.getItemCount();
        if (total == 0) return;

        int lastVisible = ((LinearLayoutManager) lm).findLastVisibleItemPosition();
        if (lastVisible != RecyclerView.NO_POSITION && lastVisible + visibleThreshold >= total) {
            recyclerView.post(() -> {
                if (recyclerView.isAttachedToWindow() && callback.canLoadMore()) {
                    callback.onLoadMore();
                }
            });
        }
    }

    /**
     * If filtered content does not yet fill the viewport, automatically pulls the next cursor
     * batch so the user is never stuck unable to scroll.
     */
    public static void requestNextIfUnderfilled(@NonNull RecyclerView recyclerView,
                                                @NonNull Callback callback) {
        recyclerView.post(() -> {
            if (!recyclerView.isAttachedToWindow() || !callback.canLoadMore()) return;
            if (!recyclerView.canScrollVertically(1)) {
                callback.onLoadMore();
            }
        });
    }
}

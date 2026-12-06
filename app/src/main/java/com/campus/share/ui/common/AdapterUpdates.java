package com.campus.share.ui.common;

import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

public final class AdapterUpdates {
    private static final Object REBIND = new Object();

    private AdapterUpdates() {}

    public static <T> void replace(RecyclerView.Adapter<?> adapter, List<T> items, List<T> updated,
                                   BiPredicate<T, T> sameItem, BiPredicate<T, T> sameContent) {
        if (items.isEmpty() && (updated == null || updated.isEmpty())) {
            return;
        }
        List<T> replacement = updated == null ? new ArrayList<>() : new ArrayList<>(updated);
        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override public int getOldListSize() { return items.size(); }
            @Override public int getNewListSize() { return replacement.size(); }

            @Override public boolean areItemsTheSame(int before, int after) {
                return sameItem.test(items.get(before), replacement.get(after));
            }

            @Override public boolean areContentsTheSame(int before, int after) {
                return sameContent.test(items.get(before), replacement.get(after));
            }

            @Override public Object getChangePayload(int before, int after) {
                return REBIND;
            }
        });
        items.clear();
        items.addAll(replacement);
        diff.dispatchUpdatesTo(adapter);
    }
}

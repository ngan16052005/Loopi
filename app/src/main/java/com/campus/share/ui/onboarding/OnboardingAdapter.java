package com.campus.share.ui.onboarding;

import android.content.res.Configuration;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.campus.share.databinding.ItemOnboardingPageBinding;

public class OnboardingAdapter extends RecyclerView.Adapter<OnboardingAdapter.PageViewHolder> {

    public static class PageItem {
        @LayoutRes
        public final int previewLayoutRes;
        public final String title;
        public final String description;

        public PageItem(@LayoutRes int previewLayoutRes, String title, String description) {
            this.previewLayoutRes = previewLayoutRes;
            this.title = title;
            this.description = description;
        }
    }

    private final PageItem[] pages;

    public OnboardingAdapter(PageItem[] pages) {
        this.pages = pages;
    }

    @NonNull
    @Override
    public PageViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemOnboardingPageBinding binding = ItemOnboardingPageBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new PageViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull PageViewHolder holder, int position) {
        PageItem item = pages[position];
        Configuration config = holder.itemView.getResources().getConfiguration();
        float density = holder.itemView.getResources().getDisplayMetrics().density;
        boolean compact = config.screenHeightDp < 640
                || config.screenWidthDp < 360
                || config.fontScale >= 1.3f;

        int previewPadPx = Math.round((compact ? 11 : 14) * density);
        holder.binding.previewContainer.setPadding(previewPadPx, previewPadPx, previewPadPx, previewPadPx);
        if (holder.boundPreviewRes != item.previewLayoutRes) {
            holder.binding.previewContainer.removeAllViews();
            LayoutInflater.from(holder.itemView.getContext())
                    .inflate(item.previewLayoutRes, holder.binding.previewContainer, true);
            holder.boundPreviewRes = item.previewLayoutRes;
        }

        ViewGroup.MarginLayoutParams titleParams =
                (ViewGroup.MarginLayoutParams) holder.binding.tvTitle.getLayoutParams();
        titleParams.topMargin = Math.round((compact ? 16 : 22) * density);
        holder.binding.tvTitle.setLayoutParams(titleParams);
        holder.binding.tvTitle.setTextSize(compact ? 19.5f : 22f);

        ViewGroup.MarginLayoutParams descParams =
                (ViewGroup.MarginLayoutParams) holder.binding.tvDesc.getLayoutParams();
        descParams.topMargin = Math.round((compact ? 8 : 10) * density);
        holder.binding.tvDesc.setLayoutParams(descParams);

        holder.binding.tvTitle.setText(item.title);
        holder.binding.tvDesc.setText(item.description);
    }

    @Override
    public int getItemCount() {
        return pages.length;
    }

    static class PageViewHolder extends RecyclerView.ViewHolder {
        final ItemOnboardingPageBinding binding;
        @LayoutRes
        int boundPreviewRes;

        PageViewHolder(ItemOnboardingPageBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}

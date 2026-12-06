package com.campus.share.ui.common;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.campus.share.databinding.ItemCategoryBinding;
import com.campus.share.model.Category;

import java.util.List;

public class CategoryAdapter extends RecyclerView.Adapter<CategoryAdapter.ViewHolder> {

    public interface OnCategoryClickListener {
        void onCategoryClick(Category category);
    }

    private final List<Category> categories;
    private final OnCategoryClickListener listener;

    public CategoryAdapter(List<Category> categories, OnCategoryClickListener listener) {
        this.categories = categories;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemCategoryBinding binding = ItemCategoryBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Category cat = categories.get(position);
        holder.binding.ivCategory.setImageResource(cat.getImageResId());
        String name = cat.getName();
        if (name.equals("Đồ Cũ")) name = "Đồ cũ";
        else if (name.equals("Thất Lạc")) name = "Thất lạc";
        else if (name.equals("Phòng Trọ")) name = "Phòng trọ";
        else if (name.equals("Dịch Vụ")) name = "Dịch vụ";
        holder.binding.tvCategoryName.setText(name);
        holder.itemView.setContentDescription("Khám phá chuyên mục " + name);
        holder.itemView.setFocusable(true);
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onCategoryClick(cat);
        });
    }

    @Override
    public int getItemCount() {
        return categories.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ItemCategoryBinding binding;

        ViewHolder(ItemCategoryBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}

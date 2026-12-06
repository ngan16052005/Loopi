package com.campus.share.utils;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.campus.share.R;
import com.campus.share.ui.common.AdapterUpdates;
import com.campus.share.ui.common.LoopiBottomSheets;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Shared canonical catalog of Vietnam provinces, major cities, and popular campus/urban areas
 * so filters and post-creation pickers stay consistent across the entire app.
 */
public final class VietnamLocations {

    public static final String ALL_NATION = "Toàn Quốc";

    public static final List<String> PROVINCES_AND_CITIES = Arrays.asList(
            ALL_NATION,
            "Hà Nội",
            "TP.HCM",
            "Đà Nẵng",
            "Hải Phòng",
            "Cần Thơ",
            "Bình Dương",
            "Đồng Nai",
            "Thừa Thiên Huế",
            "Khánh Hòa",
            "Nghệ An",
            "Thanh Hóa",
            "Thái Nguyên",
            "Bắc Ninh",
            "Quảng Ninh",
            "Lâm Đồng",
            "Bà Rịa - Vũng Tàu",
            "An Giang",
            "Đắk Lắk",
            "Quảng Nam",
            "Hải Dương",
            "Nam Định",
            "Thái Bình",
            "Long An",
            "Tiền Giang",
            "Vĩnh Long",
            "Kiên Giang",
            "Bình Định",
            "Gia Lai",
            "Bình Thuận",
            "Vĩnh Phúc",
            "Hưng Yên",
            "Phú Thọ",
            "Hà Tĩnh",
            "Quảng Ngãi"
    );

    public static final List<String> QUICK_POST_AREAS = Arrays.asList(
            "Cầu Giấy, Hà Nội",
            "Đống Đa, Hà Nội",
            "Hai Bà Trưng, Hà Nội",
            "Thanh Xuân, Hà Nội",
            "Gia Lâm / Long Biên, Hà Nội",
            "Bình Thạnh, TP.HCM",
            "Quận 10, TP.HCM",
            "Thủ Đức (Làng ĐH), TP.HCM",
            "Quận 7, TP.HCM",
            "Gò Vấp, TP.HCM",
            "Hải Châu, Đà Nẵng",
            "Liên Chiểu, Đà Nẵng",
            "Ninh Kiều, Cần Thơ",
            "Lê Chân, Hải Phòng",
            "TP. Huế, Thừa Thiên Huế",
            "Thủ Dầu Một, Bình Dương",
            "Biên Hòa, Đồng Nai",
            "Nha Trang, Khánh Hòa",
            "TP. Vinh, Nghệ An",
            "TP. Thái Nguyên",
            "TP. Đà Lạt, Lâm Đồng"
    );

    private static final List<NormalizedLocation> PROVINCES_INDEXED = indexLocations(PROVINCES_AND_CITIES);
    private static final List<NormalizedLocation> QUICK_POST_AREAS_INDEXED = indexLocations(QUICK_POST_AREAS);

    private VietnamLocations() {}

    private static List<NormalizedLocation> indexLocations(List<String> labels) {
        List<NormalizedLocation> indexed = new ArrayList<>(labels.size());
        for (String label : labels) {
            indexed.add(new NormalizedLocation(label, ListingText.normalize(label)));
        }
        return Collections.unmodifiableList(indexed);
    }

    public static String[] filterCitiesArray() {
        return PROVINCES_AND_CITIES.toArray(new String[0]);
    }

    public static String[] quickPostAreasArray() {
        return QUICK_POST_AREAS.toArray(new String[0]);
    }

    public static boolean matchesCity(@Nullable String postLocation, @Nullable String selectedCity) {
        String normFilter = ListingText.normalize(selectedCity);
        if (normFilter.isEmpty() || "toan quoc".equals(normFilter)) {
            return true;
        }
        String normLoc = ListingText.normalize(postLocation);
        if (normLoc.isEmpty()) return false;
        if (normLoc.contains(normFilter)) return true;

        if ("tp.hcm".equals(normFilter) || "ho chi minh".equals(normFilter)) {
            return normLoc.contains("tp hcm") || normLoc.contains("tphcm")
                    || normLoc.contains("ho chi minh") || normLoc.contains("sai gon")
                    || normLoc.contains("thu duc");
        }
        if ("thua thien hue".equals(normFilter)) {
            return normLoc.contains("hue");
        }
        if ("ba ria - vung tau".equals(normFilter)) {
            return normLoc.contains("vung tau") || normLoc.contains("ba ria");
        }
        if ("khanh hoa".equals(normFilter)) {
            return normLoc.contains("nha trang");
        }
        if ("lam dong".equals(normFilter)) {
            return normLoc.contains("da lat");
        }
        if ("nghe an".equals(normFilter)) {
            return normLoc.contains("vinh");
        }
        if ("dong nai".equals(normFilter)) {
            return normLoc.contains("bien hoa");
        }
        if ("binh duong".equals(normFilter)) {
            return normLoc.contains("thu dau mot") || normLoc.contains("di an");
        }
        return false;
    }

    public interface OnLocationSelected {
        void onSelected(@NonNull String location);
    }

    public static void showSearchableLocationDialog(@NonNull Context context,
                                                    @NonNull String title,
                                                    boolean includeAllNation,
                                                    @Nullable String currentSelection,
                                                    @NonNull OnLocationSelected listener) {
        List<NormalizedLocation> source = includeAllNation
                ? PROVINCES_INDEXED
                : QUICK_POST_AREAS_INDEXED;

        BottomSheetDialog dialog = new BottomSheetDialog(context);
        View root = LayoutInflater.from(context).inflate(R.layout.sheet_fb_location_picker, null);
        TextView tvTitle = root.findViewById(R.id.tvLocationSheetTitle);
        View btnClose = root.findViewById(R.id.btnCloseLocationSheet);
        EditText searchInput = root.findViewById(R.id.etLocationSearch);
        View btnClear = root.findViewById(R.id.btnClearLocationSearch);
        RecyclerView recyclerView = root.findViewById(R.id.rvLocationChoices);
        TextView tvEmpty = root.findViewById(R.id.tvLocationEmpty);

        tvTitle.setText(title);
        btnClose.setOnClickListener(v -> dialog.dismiss());

        final String normalizedCurrent = ListingText.normalize(currentSelection == null ? "" : currentSelection.trim());
        final int selectedColor = ContextCompat.getColor(context, R.color.loopi_primary);
        final int defaultColor = ContextCompat.getColor(context, R.color.fb_text_primary);
        final ColorStateList selectedTint = ColorStateList.valueOf(selectedColor);
        final ColorStateList defaultTint = ColorStateList.valueOf(defaultColor);
        final List<NormalizedLocation> shown = new ArrayList<>(source);
        final List<NormalizedLocation> filtered = new ArrayList<>(source.size());

        RecyclerView.Adapter<LocationRowHolder> adapter = new RecyclerView.Adapter<LocationRowHolder>() {
            @NonNull
            @Override
            public LocationRowHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                View row = LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_fb_location_row, parent, false);
                return new LocationRowHolder(row);
            }

            @Override
            public void onBindViewHolder(@NonNull LocationRowHolder holder, int position) {
                NormalizedLocation item = shown.get(position);
                boolean selected = !normalizedCurrent.isEmpty()
                        && normalizedCurrent.equals(item.normalized);
                holder.itemView.setSelected(selected);
                holder.tvName.setText(item.label);
                holder.tvName.setTypeface(holder.tvName.getTypeface(), selected ? Typeface.BOLD : Typeface.NORMAL);
                holder.tvName.setTextColor(selected ? selectedColor : defaultColor);
                holder.framePin.setBackgroundResource(
                        selected ? R.drawable.bg_fb_icon_circle_blue : R.drawable.bg_fb_icon_circle);
                ImageViewCompat.setImageTintList(holder.ivPin, selected ? selectedTint : defaultTint);
                holder.ivChecked.setVisibility(selected ? View.VISIBLE : View.GONE);
                holder.itemView.setOnClickListener(v -> {
                    dialog.dismiss();
                    listener.onSelected(item.label);
                });
            }

            @Override
            public int getItemCount() {
                return shown.size();
            }
        };

        recyclerView.setLayoutManager(new LinearLayoutManager(context));
        recyclerView.setAdapter(adapter);

        btnClear.setOnClickListener(v -> searchInput.setText(""));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable s) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String raw = s == null ? "" : s.toString();
                btnClear.setVisibility(raw.isEmpty() ? View.GONE : View.VISIBLE);
                String q = ListingText.normalize(raw);
                filtered.clear();
                if (q.isEmpty()) {
                    filtered.addAll(source);
                } else {
                    for (int i = 0, size = source.size(); i < size; i++) {
                        NormalizedLocation item = source.get(i);
                        if (item.normalized.contains(q)) {
                            filtered.add(item);
                        }
                    }
                }
                AdapterUpdates.replace(
                        adapter,
                        shown,
                        filtered,
                        (a, b) -> a.label.equals(b.label),
                        (a, b) -> a.label.equals(b.label)
                );
                boolean empty = shown.isEmpty();
                tvEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
                recyclerView.setVisibility(empty ? View.GONE : View.VISIBLE);
            }
        });

        dialog.setContentView(root);
        LoopiBottomSheets.configureExpanded(dialog);
        dialog.show();
    }

    private static final class NormalizedLocation {
        final String label;
        final String normalized;

        NormalizedLocation(String label, String normalized) {
            this.label = label;
            this.normalized = normalized;
        }
    }

    private static final class LocationRowHolder extends RecyclerView.ViewHolder {
        final View framePin;
        final ImageView ivPin;
        final TextView tvName;
        final ImageView ivChecked;

        LocationRowHolder(@NonNull View itemView) {
            super(itemView);
            framePin = itemView.findViewById(R.id.frameLocationPin);
            ivPin = itemView.findViewById(R.id.ivLocationPin);
            tvName = itemView.findViewById(R.id.tvLocationName);
            ivChecked = itemView.findViewById(R.id.ivLocationChecked);
        }
    }
}

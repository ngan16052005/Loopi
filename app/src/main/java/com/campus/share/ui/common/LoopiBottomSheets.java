package com.campus.share.ui.common;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckedTextView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;

import com.campus.share.R;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.List;

/**
 * Reusable Facebook Android-style modal bottom sheets for dropdown pickers,
 * single-choice filters, contextual action menus, and report reason sheets.
 */
public final class LoopiBottomSheets {

    private LoopiBottomSheets() {}

    public interface OnChoiceSelected {
        void onSelected(int index);
    }

    public static final class ActionItem {
        @NonNull public final String title;
        @Nullable public final String subtitle;
        @DrawableRes public final int iconRes;
        public final boolean destructive;
        public final boolean dangerIconOnly;
        public final boolean showChevron;
        @Nullable public final Runnable action;

        public ActionItem(@NonNull String title,
                          @Nullable String subtitle,
                          @DrawableRes int iconRes,
                          boolean destructive,
                          boolean showChevron,
                          @Nullable Runnable action) {
            this(title, subtitle, iconRes, destructive, false, showChevron, action);
        }

        public ActionItem(@NonNull String title,
                          @Nullable String subtitle,
                          @DrawableRes int iconRes,
                          boolean destructive,
                          boolean dangerIconOnly,
                          boolean showChevron,
                          @Nullable Runnable action) {
            this.title = title;
            this.subtitle = subtitle;
            this.iconRes = iconRes;
            this.destructive = destructive;
            this.dangerIconOnly = dangerIconOnly;
            this.showChevron = showChevron;
            this.action = action;
        }

        public static ActionItem standard(@NonNull String title,
                                          @Nullable String subtitle,
                                          @DrawableRes int iconRes,
                                          @NonNull Runnable action) {
            return new ActionItem(title, subtitle, iconRes, false, false, action);
        }

        public static ActionItem nav(@NonNull String title,
                                     @Nullable String subtitle,
                                     @DrawableRes int iconRes,
                                     @NonNull Runnable action) {
            return new ActionItem(title, subtitle, iconRes, false, true, action);
        }

        public static ActionItem danger(@NonNull String title,
                                        @Nullable String subtitle,
                                        @DrawableRes int iconRes,
                                        @NonNull Runnable action) {
            return new ActionItem(title, subtitle, iconRes, true, false, action);
        }
    }

    /** Ensures every modal sheet opens cleanly expanded with crisp rounded corners. */
    public static void configureExpanded(@NonNull BottomSheetDialog dialog) {
        dialog.setOnShowListener(d -> {
            FrameLayout bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(bottomSheet);
                behavior.setSkipCollapsed(true);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        });
    }

    @NonNull
    public static BottomSheetDialog showSingleChoice(@NonNull Context context,
                                                     @NonNull CharSequence title,
                                                     @Nullable CharSequence subtitle,
                                                     @NonNull String[] labels,
                                                     int checkedIndex,
                                                     @NonNull OnChoiceSelected listener) {
        BottomSheetDialog dialog = createSingleChoice(context, title, subtitle, labels, checkedIndex, null, listener);
        dialog.show();
        return dialog;
    }

    @NonNull
    public static BottomSheetDialog createSingleChoice(@NonNull Context context,
                                                       @NonNull CharSequence title,
                                                       @Nullable CharSequence subtitle,
                                                       @NonNull String[] labels,
                                                       int checkedIndex,
                                                       @Nullable String cancelLabel,
                                                       @NonNull OnChoiceSelected listener) {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        LayoutInflater inflater = LayoutInflater.from(context);
        View root = inflater.inflate(R.layout.sheet_fb_picker, null);

        bindHeader(root, title, subtitle, dialog);
        LinearLayout container = root.findViewById(R.id.layoutSheetContainer);

        int selectedColor = ContextCompat.getColor(context, R.color.loopi_primary);
        int unselectedColor = ContextCompat.getColor(context, R.color.fb_text_primary);
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            CheckedTextView row = (CheckedTextView) inflater.inflate(
                    R.layout.item_fb_sheet_choice, container, false);
            row.setText(labels[i]);
            boolean selected = index == checkedIndex;
            row.setChecked(selected);
            row.setTypeface(row.getTypeface(), selected ? Typeface.BOLD : Typeface.NORMAL);
            row.setTextColor(selected ? selectedColor : unselectedColor);
            row.setOnClickListener(v -> {
                dialog.dismiss();
                listener.onSelected(index);
            });
            container.addView(row);
        }

        bindCancelButton(root, cancelLabel, dialog);
        dialog.setContentView(root);
        configureExpanded(dialog);
        return dialog;
    }

    @NonNull
    public static BottomSheetDialog showActions(@NonNull Context context,
                                                @NonNull CharSequence title,
                                                @Nullable CharSequence subtitle,
                                                @NonNull List<ActionItem> items,
                                                @Nullable String cancelLabel) {
        BottomSheetDialog dialog = createActions(context, title, subtitle, items, cancelLabel);
        dialog.show();
        return dialog;
    }

    @NonNull
    public static BottomSheetDialog createActions(@NonNull Context context,
                                                  @NonNull CharSequence title,
                                                  @Nullable CharSequence subtitle,
                                                  @NonNull List<ActionItem> items,
                                                  @Nullable String cancelLabel) {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        LayoutInflater inflater = LayoutInflater.from(context);
        View root = inflater.inflate(R.layout.sheet_fb_picker, null);
        root.setBackgroundResource(R.drawable.bg_fb_sheet_surface);

        bindHeader(root, title, subtitle, dialog);
        LinearLayout container = root.findViewById(R.id.layoutSheetContainer);

        List<ActionItem> regularItems = new ArrayList<>();
        List<ActionItem> dangerItems = new ArrayList<>();
        for (ActionItem item : items) {
            if (item.destructive) dangerItems.add(item);
            else regularItems.add(item);
        }

        float density = context.getResources().getDisplayMetrics().density;
        int cardGap = Math.round(10 * density);

        if (!regularItems.isEmpty()) {
            LinearLayout card = createActionCard(context);
            populateActionCard(context, inflater, card, regularItems, dialog);
            container.addView(card);
        }

        if (!dangerItems.isEmpty()) {
            LinearLayout dangerCard = createActionCard(context);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (!regularItems.isEmpty()) lp.topMargin = cardGap;
            dangerCard.setLayoutParams(lp);
            populateActionCard(context, inflater, dangerCard, dangerItems, dialog);
            container.addView(dangerCard);
        }

        bindCancelButton(root, cancelLabel, dialog);
        dialog.setContentView(root);
        configureExpanded(dialog);
        return dialog;
    }

    @NonNull
    public static BottomSheetDialog showReasons(@NonNull Context context,
                                                @NonNull CharSequence title,
                                                @Nullable CharSequence subtitle,
                                                @NonNull String[] reasons,
                                                @DrawableRes int iconRes,
                                                boolean dangerIcon,
                                                @Nullable String cancelLabel,
                                                @NonNull OnChoiceSelected listener) {
        List<ActionItem> items = new ArrayList<>(reasons.length);
        for (int i = 0; i < reasons.length; i++) {
            final int index = i;
            items.add(new ActionItem(reasons[i], null, iconRes, false, dangerIcon, true,
                    () -> listener.onSelected(index)));
        }
        return showActions(context, title, subtitle, items, cancelLabel);
    }

    private static void bindHeader(@NonNull View root,
                                   @NonNull CharSequence title,
                                   @Nullable CharSequence subtitle,
                                   @NonNull BottomSheetDialog dialog) {
        TextView tvTitle = root.findViewById(R.id.tvSheetTitle);
        TextView tvSub = root.findViewById(R.id.tvSheetSubtitle);
        View btnClose = root.findViewById(R.id.btnSheetClose);
        tvTitle.setText(title);
        if (subtitle != null && subtitle.length() > 0) {
            tvSub.setText(subtitle);
            tvSub.setVisibility(View.VISIBLE);
        } else {
            tvSub.setVisibility(View.GONE);
        }
        btnClose.setOnClickListener(v -> dialog.dismiss());
    }

    private static void bindCancelButton(@NonNull View root,
                                         @Nullable String cancelLabel,
                                         @NonNull BottomSheetDialog dialog) {
        TextView btnCancel = root.findViewById(android.R.id.button2);
        if (cancelLabel != null && !cancelLabel.trim().isEmpty()) {
            btnCancel.setText(cancelLabel);
            btnCancel.setVisibility(View.VISIBLE);
            btnCancel.setOnClickListener(v -> dialog.dismiss());
        } else {
            btnCancel.setVisibility(View.GONE);
        }
    }

    private static LinearLayout createActionCard(@NonNull Context context) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_fb_sheet_card);
        card.setClipToOutline(true);
        card.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private static void populateActionCard(@NonNull Context context,
                                           @NonNull LayoutInflater inflater,
                                           @NonNull LinearLayout card,
                                           @NonNull List<ActionItem> items,
                                           @NonNull BottomSheetDialog dialog) {
        float density = context.getResources().getDisplayMetrics().density;
        int dividerMarginStart = Math.round(64 * density);
        int dividerMarginEnd = Math.round(14 * density);
        int dividerHeight = Math.max(1, Math.round(density));
        int primaryText = ContextCompat.getColor(context, R.color.fb_text_primary);
        int dangerColor = ContextCompat.getColor(context, R.color.loopi_form_error);
        int dividerColor = ContextCompat.getColor(context, R.color.fb_circle_btn);
        ColorStateList primaryTint = ColorStateList.valueOf(primaryText);
        ColorStateList dangerTint = ColorStateList.valueOf(dangerColor);

        for (int i = 0; i < items.size(); i++) {
            ActionItem item = items.get(i);
            View row = inflater.inflate(R.layout.item_fb_sheet_action, card, false);
            View iconBg = row.findViewById(R.id.frameActionIcon);
            ImageView ivIcon = row.findViewById(R.id.ivActionIcon);
            TextView tvTitle = row.findViewById(R.id.tvActionTitle);
            TextView tvSubtitle = row.findViewById(R.id.tvActionSubtitle);
            ImageView ivChevron = row.findViewById(R.id.ivActionChevron);

            tvTitle.setText(item.title);
            if (item.subtitle != null && !item.subtitle.trim().isEmpty()) {
                tvSubtitle.setText(item.subtitle);
                tvSubtitle.setVisibility(View.VISIBLE);
            } else {
                tvSubtitle.setVisibility(View.GONE);
            }
            ivChevron.setVisibility(item.showChevron ? View.VISIBLE : View.GONE);

            if (item.iconRes != 0) {
                ivIcon.setImageResource(item.iconRes);
                iconBg.setVisibility(View.VISIBLE);
            } else {
                iconBg.setVisibility(View.GONE);
            }

            if (item.destructive) {
                iconBg.setBackgroundResource(R.drawable.bg_fb_icon_circle_danger);
                ImageViewCompat.setImageTintList(ivIcon, dangerTint);
                tvTitle.setTextColor(dangerColor);
            } else if (item.dangerIconOnly) {
                iconBg.setBackgroundResource(R.drawable.bg_fb_icon_circle_danger);
                ImageViewCompat.setImageTintList(ivIcon, dangerTint);
                tvTitle.setTextColor(primaryText);
            } else {
                iconBg.setBackgroundResource(R.drawable.bg_fb_icon_circle);
                ImageViewCompat.setImageTintList(ivIcon, primaryTint);
                tvTitle.setTextColor(primaryText);
            }

            row.setOnClickListener(v -> {
                dialog.dismiss();
                if (item.action != null) item.action.run();
            });
            card.addView(row);

            if (i < items.size() - 1) {
                View divider = new View(context);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dividerHeight);
                dlp.setMarginStart(dividerMarginStart);
                dlp.setMarginEnd(dividerMarginEnd);
                divider.setLayoutParams(dlp);
                divider.setBackgroundColor(dividerColor);
                divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                card.addView(divider);
            }
        }
    }
}

package com.campus.share.ui.setting;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.campus.share.R;
import com.campus.share.data.MockDataRepository;
import com.campus.share.databinding.DialogSearchAlertsBinding;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.utils.ListingText;
import com.campus.share.utils.VietnamLocations;

final class SearchAlertSettingsDialog {
    private SearchAlertSettingsDialog() {}

    static void show(Fragment fragment) {
        show(fragment, null);
    }

    static void show(Fragment fragment, Runnable onUpdated) {
        AlertDialog dialog = create(fragment, onUpdated);
        if (dialog == null) return;
        dialog.show();
        configureWindow(dialog);
    }

    @Nullable
    static AlertDialog create(Fragment fragment, @Nullable Runnable onUpdated) {
        if (fragment == null || !fragment.isAdded()) return null;
        DialogSearchAlertsBinding binding = DialogSearchAlertsBinding.inflate(fragment.getLayoutInflater());
        binding.etSearchAlertKeyword.setText(MockDataRepository.getAlertKeyword());
        binding.etSearchAlertArea.setText(MockDataRepository.getAlertArea());

        TextView[] areaChips = {
                binding.chipAlertAreaAll,
                binding.chipAlertAreaHanoi,
                binding.chipAlertAreaHcm,
                binding.chipAlertAreaDanang,
                binding.chipAlertAreaCantho
        };
        String[] areaValues = {
                VietnamLocations.ALL_NATION,
                "Hà Nội",
                "TP.HCM",
                "Đà Nẵng",
                "Cần Thơ"
        };

        Runnable syncAreaChips = () -> {
            if (!fragment.isAdded()) return;
            Context ctx = fragment.requireContext();
            String currentNorm = ListingText.normalize(
                    binding.etSearchAlertArea.getText() == null
                            ? "" : binding.etSearchAlertArea.getText().toString().trim());
            int activeColor = ContextCompat.getColor(ctx, R.color.loopi_primary);
            int idleColor = ContextCompat.getColor(ctx, R.color.fb_text_primary);
            for (int i = 0; i < areaChips.length; i++) {
                boolean selected = !currentNorm.isEmpty()
                        && currentNorm.equals(ListingText.normalize(areaValues[i]));
                areaChips[i].setSelected(selected);
                areaChips[i].setTextColor(selected ? activeColor : idleColor);
            }
        };

        View.OnClickListener openLocationPicker = v -> {
            if (!fragment.isAdded()) return;
            hideKeyboard(fragment.requireContext(), binding.etSearchAlertArea);
            VietnamLocations.showSearchableLocationDialog(
                    fragment.requireContext(),
                    "Chọn khu vực cảnh báo",
                    true,
                    binding.etSearchAlertArea.getText() == null ? "" : binding.etSearchAlertArea.getText().toString(),
                    picked -> {
                        binding.inputSearchAlertArea.setError(null);
                        binding.etSearchAlertArea.setText(picked);
                        binding.etSearchAlertArea.setSelection(picked.length());
                        syncAreaChips.run();
                    });
        };

        binding.inputSearchAlertArea.setEndIconOnClickListener(openLocationPicker);
        binding.chipAlertAreaMore.setOnClickListener(openLocationPicker);
        for (int i = 0; i < areaChips.length; i++) {
            String value = areaValues[i];
            areaChips[i].setOnClickListener(v -> {
                if (!fragment.isAdded()) return;
                hideKeyboard(fragment.requireContext(), binding.etSearchAlertArea);
                binding.inputSearchAlertArea.setError(null);
                binding.etSearchAlertArea.setText(value);
                binding.etSearchAlertArea.setSelection(value.length());
                syncAreaChips.run();
            });
        }
        syncAreaChips.run();

        binding.etSearchAlertKeyword.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                binding.inputSearchAlertKeyword.setError(null);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        binding.etSearchAlertArea.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                binding.inputSearchAlertArea.setError(null);
                syncAreaChips.run();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        binding.etSearchAlertArea.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            if (fragment.isAdded()) hideKeyboard(fragment.requireContext(), view);
            view.clearFocus();
            return true;
        });

        AlertDialog dialog = LoopiDialogs.builder(fragment.requireContext())
                .setTitle("Cảnh báo tìm kiếm")
                .setView(binding.getRoot())
                .setPositiveButton("Lưu", null)
                .setNeutralButton("Tắt", null)
                .setNegativeButton("Đóng", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (!fragment.isAdded()) {
                    dialog.dismiss();
                    return;
                }
                String query = binding.etSearchAlertKeyword.getText() == null
                        ? "" : binding.etSearchAlertKeyword.getText().toString().trim();
                String area = binding.etSearchAlertArea.getText() == null
                        ? "" : binding.etSearchAlertArea.getText().toString().trim();
                if (query.isEmpty()) {
                    binding.inputSearchAlertKeyword.setError("Nhập từ khóa để lưu cảnh báo");
                    binding.etSearchAlertKeyword.requestFocus();
                    return;
                }
                hideKeyboard(fragment.requireContext(), binding.getRoot());
                MockDataRepository.saveAlertSettings(query, area);
                if (onUpdated != null) onUpdated.run();
                dialog.dismiss();
                Toast.makeText(fragment.requireContext(), "Đã lưu cảnh báo tìm kiếm", Toast.LENGTH_SHORT).show();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                        && ContextCompat.checkSelfPermission(fragment.requireContext(), Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(
                            fragment.requireActivity(),
                            new String[]{Manifest.permission.POST_NOTIFICATIONS},
                            1001);
                }
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                if (!fragment.isAdded()) {
                    dialog.dismiss();
                    return;
                }
                String area = binding.etSearchAlertArea.getText() == null
                        ? "" : binding.etSearchAlertArea.getText().toString().trim();
                hideKeyboard(fragment.requireContext(), binding.getRoot());
                MockDataRepository.saveAlertSettings("", area);
                if (onUpdated != null) onUpdated.run();
                dialog.dismiss();
                Toast.makeText(fragment.requireContext(), "Đã tắt cảnh báo tìm kiếm", Toast.LENGTH_SHORT).show();
            });
        });
        return dialog;
    }

    static void configureWindow(AlertDialog dialog) {
        if (dialog != null && dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
    }

    private static void hideKeyboard(Context context, View view) {
        if (context == null || view == null) return;
        InputMethodManager keyboard = (InputMethodManager) context
                .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }
}

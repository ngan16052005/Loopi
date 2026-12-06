package com.campus.share.ui.admin;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.campus.share.R;
import com.campus.share.data.AdminModerationRepository;
import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.data.SocialCommunityRepository;
import com.campus.share.databinding.ActivityAdminModerationBinding;
import com.campus.share.model.CommunityGroup;
import com.campus.share.model.ModerationReport;
import com.campus.share.model.PostItem;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.ui.groups.GroupDetailActivity;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.campus.share.utils.ListingText;
import com.google.android.gms.tasks.Task;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class AdminModerationActivity extends AppCompatActivity implements AdminModerationAdapter.Listener {

    private enum AdminTab { PENDING_REPORTS, PROCESSED_REPORTS, ALL_LISTINGS, REMOVED_LISTINGS, GROUPS }

    private ActivityAdminModerationBinding binding;
    private AdminModerationRepository repository;
    private SocialCommunityRepository socialRepository;
    private AdminModerationAdapter adapter;
    private AlertDialog activeDialog;
    private final TextWatcher searchTextWatcher = new TextWatcher() {
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
            renderFilteredRows();
        }
        @Override public void afterTextChanged(Editable s) {}
    };

    private AdminTab selectedTab = AdminTab.PENDING_REPORTS;
    private List<ModerationReport> allReports = new ArrayList<>();
    private List<PostItem> allListings = new ArrayList<>();
    private List<CommunityGroup> allGroups = new ArrayList<>();
    private boolean loading;
    private boolean loadFailed;
    private boolean mutationPending;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityAdminModerationBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        repository = new AdminModerationRepository();
        socialRepository = new SocialCommunityRepository();

        if (savedInstanceState != null) {
            try {
                selectedTab = AdminTab.valueOf(
                        savedInstanceState.getString("admin_tab", AdminTab.PENDING_REPORTS.name()));
            } catch (IllegalArgumentException ignored) {
                selectedTab = AdminTab.PENDING_REPORTS;
            }
        }

        binding.btnBackAdmin.setOnClickListener(v -> finish());
        binding.btnRefreshAdmin.setOnClickListener(v -> verifyAdminAndLoad(true));
        binding.btnClearAdminSearch.setOnClickListener(v -> binding.etSearchAdmin.setText(""));
        binding.btnAdminEmptyAction.setOnClickListener(v -> {
            if (!ListingText.normalize(binding.etSearchAdmin.getText().toString()).isEmpty()) {
                binding.etSearchAdmin.setText("");
            } else {
                verifyAdminAndLoad(true);
            }
        });

        binding.etSearchAdmin.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_SEARCH) return false;
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
            v.clearFocus();
            return true;
        });

        binding.etSearchAdmin.addTextChangedListener(searchTextWatcher);

        binding.chipAdminPendingReports.setOnClickListener(v -> selectTab(AdminTab.PENDING_REPORTS));
        binding.chipAdminProcessedReports.setOnClickListener(v -> selectTab(AdminTab.PROCESSED_REPORTS));
        binding.chipAdminAllListings.setOnClickListener(v -> selectTab(AdminTab.ALL_LISTINGS));
        binding.chipAdminRemovedListings.setOnClickListener(v -> selectTab(AdminTab.REMOVED_LISTINGS));
        binding.chipAdminGroups.setOnClickListener(v -> selectTab(AdminTab.GROUPS));
        updateTabChips();

        adapter = new AdminModerationAdapter(this);
        binding.rvAdminItems.setLayoutManager(new LinearLayoutManager(this));
        binding.rvAdminItems.setAdapter(adapter);

        verifyAdminAndLoad(false);
    }

    private void selectTab(@NonNull AdminTab tab) {
        selectedTab = tab;
        updateTabChips();
        renderFilteredRows();
    }

    private void updateTabChips() {
        if (binding == null) return;
        TextView[] chips = {
                binding.chipAdminPendingReports,
                binding.chipAdminProcessedReports,
                binding.chipAdminAllListings,
                binding.chipAdminRemovedListings,
                binding.chipAdminGroups
        };
        AdminTab[] values = AdminTab.values();
        for (int i = 0; i < chips.length; i++) {
            boolean active = selectedTab == values[i];
            chips[i].setSelected(active);
            chips[i].setBackgroundResource(
                    active ? R.drawable.bg_fb_admin_tab_active : R.drawable.bg_fb_admin_tab_inactive);
            chips[i].setTextColor(ContextCompat.getColor(
                    this, active ? R.color.loopi_primary : R.color.fb_text_primary));
            chips[i].setTypeface(chips[i].getTypeface(), active ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private void verifyAdminAndLoad(boolean forceRefreshRole) {
        if (loading || binding == null || isFinishing() || isDestroyed()) return;
        loading = true;
        loadFailed = false;
        renderFilteredRows();

        repository.isCurrentUserAdmin(forceRefreshRole).addOnCompleteListener(this, roleTask -> {
            if (binding == null || isFinishing() || isDestroyed()) return;
            if (!roleTask.isSuccessful() || !Boolean.TRUE.equals(roleTask.getResult())) {
                loading = false;
                Toast.makeText(this, "Tài khoản này không có quyền quản trị viên.", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            repository.loadDashboard().addOnSuccessListener(this, snapshot -> {
                loading = false;
                loadFailed = false;
                if (binding == null || isFinishing() || isDestroyed()) return;
                allReports = snapshot.reports;
                allListings = snapshot.allListings;
                binding.tvStatOpenReports.setText(String.valueOf(snapshot.openReportCount));
                binding.tvStatActiveListings.setText(String.valueOf(snapshot.activeListingCount));
                binding.tvStatRemovedListings.setText(String.valueOf(snapshot.removedListingCount));
                binding.chipAdminPendingReports.setText(snapshot.openReportCount > 0
                        ? "Chờ xử lý (" + snapshot.openReportCount + ")"
                        : "Chờ xử lý");
                renderFilteredRows();
                socialRepository.loadAllGroupsForAdmin().addOnSuccessListener(this, groups -> {
                    if (binding == null || isFinishing() || isDestroyed()) return;
                    allGroups = groups;
                    renderFilteredRows();
                });
            }).addOnFailureListener(this, err -> {
                loading = false;
                loadFailed = true;
                if (binding == null || isFinishing() || isDestroyed()) return;
                renderFilteredRows();
            });
        });
    }

    private void renderFilteredRows() {
        if (binding == null) return;
        String rawQuery = binding.etSearchAdmin.getText().toString();
        String q = ListingText.normalize(rawQuery);
        binding.btnClearAdminSearch.setVisibility(rawQuery.isEmpty() ? View.GONE : View.VISIBLE);

        Map<String, PostItem> listingMap = AdminModerationAdapter.indexById(allListings);
        List<AdminModerationAdapter.AdminRow> rows = new ArrayList<>();

        if (selectedTab == AdminTab.PENDING_REPORTS) {
            for (PostItem p : allListings) {
                boolean isRemoved = MarketplaceListingRepository.TAG_REMOVED_VIOLATION.equals(p.getStatusTag());
                if (isRemoved || !p.isPendingAdminReview()) continue;
                if (!q.isEmpty()
                        && !ListingText.normalize(p.getTitle()).contains(q)
                        && !ListingText.normalize(p.getContactName()).contains(q)
                        && !ListingText.normalize(p.getModerationReason()).contains(q)) {
                    continue;
                }
                rows.add(AdminModerationAdapter.AdminRow.forListing(p));
            }
            for (ModerationReport r : allReports) {
                if (!r.isOpen() || !matchesReportQuery(r, q)) continue;
                rows.add(AdminModerationAdapter.AdminRow.forReport(r, listingMap.get(r.getListingId())));
            }
        } else if (selectedTab == AdminTab.PROCESSED_REPORTS) {
            for (ModerationReport r : allReports) {
                if (r.isOpen() || !matchesReportQuery(r, q)) continue;
                rows.add(AdminModerationAdapter.AdminRow.forReport(r, listingMap.get(r.getListingId())));
            }
        } else if (selectedTab == AdminTab.GROUPS) {
            for (CommunityGroup g : allGroups) {
                if (!q.isEmpty()
                        && !ListingText.normalize(g.getName()).contains(q)
                        && !ListingText.normalize(g.getDescription()).contains(q)
                        && !ListingText.normalize(g.getCreatorName()).contains(q)
                        && !ListingText.normalize(g.getTopicTag()).contains(q)) {
                    continue;
                }
                rows.add(AdminModerationAdapter.AdminRow.forGroup(g));
            }
        } else {
            boolean onlyRemoved = selectedTab == AdminTab.REMOVED_LISTINGS;
            for (PostItem p : allListings) {
                boolean isRemoved = MarketplaceListingRepository.TAG_REMOVED_VIOLATION.equals(p.getStatusTag());
                if (onlyRemoved && !isRemoved) continue;
                if (!q.isEmpty()
                        && !ListingText.normalize(p.getTitle()).contains(q)
                        && !ListingText.normalize(p.getContactName()).contains(q)
                        && !ListingText.normalize(p.getLocation()).contains(q)) {
                    continue;
                }
                rows.add(AdminModerationAdapter.AdminRow.forListing(p));
            }
        }

        adapter.submitRows(rows);
        boolean searching = !q.isEmpty();

        if (loading && rows.isEmpty()) {
            binding.tvAdminResultCount.setText("Đang đồng bộ dữ liệu kiểm duyệt từ Cloud…");
            binding.tvAdminEmptyTitle.setText("Đang tải dữ liệu…");
            binding.tvAdminEmptyDesc.setText("Vui lòng chờ giây lát.");
            binding.btnAdminEmptyAction.setVisibility(View.GONE);
            binding.ivAdminEmptyIcon.setImageResource(R.drawable.ic_empty_sprout_box);
        } else if (loadFailed && rows.isEmpty()) {
            binding.tvAdminResultCount.setText("Không thể tải dữ liệu kiểm duyệt");
            binding.tvAdminEmptyTitle.setText("Chưa tải được dữ liệu Cloud");
            binding.tvAdminEmptyDesc.setText("Kiểm tra kết nối mạng rồi bấm Thử lại.");
            binding.btnAdminEmptyAction.setText("Thử lại");
            binding.btnAdminEmptyAction.setVisibility(View.VISIBLE);
            binding.ivAdminEmptyIcon.setImageResource(R.drawable.ic_empty_sprout_box);
        } else {
            binding.tvAdminResultCount.setText(summaryCountLabel(rows.size(), searching));
            if (searching) {
                binding.tvAdminEmptyTitle.setText("Không tìm thấy mục phù hợp");
                binding.tvAdminEmptyDesc.setText("Thử từ khóa khác hoặc xóa bộ lọc tìm kiếm.");
                binding.btnAdminEmptyAction.setText("Xóa tìm kiếm");
                binding.btnAdminEmptyAction.setVisibility(View.VISIBLE);
                binding.ivAdminEmptyIcon.setImageResource(R.drawable.ic_empty_sprout_search);
            } else {
                binding.ivAdminEmptyIcon.setImageResource(R.drawable.ic_empty_sprout_box);
                binding.btnAdminEmptyAction.setText("Làm mới");
                binding.btnAdminEmptyAction.setVisibility(View.VISIBLE);
                switch (selectedTab) {
                    case PENDING_REPORTS:
                        binding.tvAdminEmptyTitle.setText("Không có báo cáo chờ xử lý");
                        binding.tvAdminEmptyDesc.setText("Tất cả báo cáo từ cộng đồng đã được kiểm duyệt sạch sẽ.");
                        break;
                    case PROCESSED_REPORTS:
                        binding.tvAdminEmptyTitle.setText("Chưa có lịch sử xử lý báo cáo");
                        binding.tvAdminEmptyDesc.setText("Các báo cáo đã gỡ bài hoặc bỏ qua sẽ được lưu lại tại đây.");
                        break;
                    case REMOVED_LISTINGS:
                        binding.tvAdminEmptyTitle.setText("Chưa có bài đăng nào bị gỡ");
                        binding.tvAdminEmptyDesc.setText("Các bài đăng bị gỡ do vi phạm sẽ nằm ở mục này để tiện tra cứu hoặc khôi phục.");
                        break;
                    case GROUPS:
                        binding.tvAdminEmptyTitle.setText("Chưa có hội nhóm cộng đồng");
                        binding.tvAdminEmptyDesc.setText("Các hội nhóm công khai trên Loopi sẽ xuất hiện tại đây để quản trị viên theo dõi.");
                        break;
                    case ALL_LISTINGS:
                    default:
                        binding.tvAdminEmptyTitle.setText("Chưa có bài đăng Cloud");
                        binding.tvAdminEmptyDesc.setText("Hiện chưa có bài đăng nào trên hệ thống.");
                        break;
                }
            }
        }

        binding.layoutAdminEmpty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        binding.rvAdminItems.setVisibility(rows.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private String summaryCountLabel(int size, boolean searching) {
        String prefix = searching ? size + " kết quả tìm thấy · " : "";
        switch (selectedTab) {
            case PENDING_REPORTS:
                return prefix + size + " phiếu báo cáo chờ kiểm duyệt";
            case PROCESSED_REPORTS:
                return prefix + size + " phiếu báo cáo đã xử lý";
            case REMOVED_LISTINGS:
                return prefix + size + " bài đăng đã gỡ khỏi bảng tin";
            case GROUPS:
                return prefix + size + " hội nhóm cộng đồng trên Cloud";
            case ALL_LISTINGS:
            default:
                return prefix + size + " bài đăng trên Cloud";
        }
    }

    private static boolean matchesReportQuery(@NonNull ModerationReport r, @NonNull String q) {
        return q.isEmpty()
                || ListingText.normalize(r.getListingTitle()).contains(q)
                || ListingText.normalize(r.getSellerName()).contains(q)
                || ListingText.normalize(r.getReason()).contains(q);
    }

    private void showTrackedDialog(@NonNull AlertDialog dialog) {
        if (isFinishing() || isDestroyed()) return;
        if (activeDialog != null) {
            activeDialog.setOnDismissListener(null);
            activeDialog.dismiss();
        }
        activeDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (activeDialog == dialog) activeDialog = null;
        });
        dialog.show();
    }

    private void runModerationMutation(@NonNull Task<?> task,
                                       @NonNull String successMessage,
                                       @NonNull String failureMessage,
                                       @Nullable Runnable onSuccessExtra) {
        mutationPending = true;
        task.addOnSuccessListener(this, ignored -> {
            mutationPending = false;
            if (onSuccessExtra != null) onSuccessExtra.run();
            if (isFinishing() || isDestroyed()) return;
            Toast.makeText(this, successMessage, Toast.LENGTH_SHORT).show();
            verifyAdminAndLoad(false);
        }).addOnFailureListener(this, err -> {
            mutationPending = false;
            if (isFinishing() || isDestroyed()) return;
            Toast.makeText(this, failureMessage, Toast.LENGTH_SHORT).show();
        });
    }

    @Override
    public void onViewListing(@NonNull PostItem post) {
        startActivity(new Intent(this, ProductDetailsActivity.class).putExtra("POST_ITEM", post));
    }

    @Override
    public void onDismissReport(@NonNull ModerationReport report) {
        if (mutationPending) return;
        showTrackedDialog(LoopiDialogs.builder(this)
                .setTitle("Bỏ qua báo cáo này?")
                .setMessage("Bài đăng \"" + report.getListingTitle() + "\" sẽ tiếp tục hiển thị bình thường trên Loopi.")
                .setPositiveButton("Bỏ qua báo cáo", (d, w) -> runModerationMutation(
                        repository.dismissReport(report.getId()),
                        "Đã đánh dấu bỏ qua báo cáo",
                        "Không thể cập nhật báo cáo. Hãy thử lại.",
                        null))
                .setNegativeButton("Hủy", null)
                .create());
    }

    @Override
    public void onApprovePendingListing(@NonNull PostItem post) {
        if (mutationPending) return;
        showTrackedDialog(LoopiDialogs.builder(this)
                .setTitle("Duyệt hiển thị bài đăng?")
                .setMessage("Bài đăng \"" + post.getTitle() + "\" sẽ được mở hiển thị công khai trở lại trên Trang chủ và Khám phá.")
                .setPositiveButton("Duyệt hiển thị", (d, w) -> {
                    List<ModerationReport> related = AdminModerationRepository.filterOpenForListing(allReports, post.getId());
                    runModerationMutation(
                            repository.approvePendingListing(post.getId(), related),
                            "Đã duyệt hiển thị bài đăng",
                            "Không thể duyệt bài đăng. Hãy thử lại.",
                            null);
                })
                .setNegativeButton("Hủy", null)
                .create());
    }

    @Override
    public void onRemoveListing(@NonNull String listingId,
                                @NonNull String title,
                                @Nullable ModerationReport sourceReport) {
        if (mutationPending) return;
        showTrackedDialog(LoopiDialogs.destructive(this)
                .setTitle("Gỡ bài đăng vi phạm?")
                .setMessage("Bài đăng \"" + title + "\" sẽ bị ẩn khỏi Trang chủ & Khám phá của toàn bộ người dùng ngay lập tức.")
                .setPositiveButton("Gỡ bài vi phạm", (d, w) -> {
                    List<ModerationReport> related = AdminModerationRepository.filterOpenForListing(allReports, listingId);
                    runModerationMutation(
                            repository.removeListing(listingId, related),
                            "Đã gỡ bài đăng vi phạm khỏi hệ thống",
                            "Không thể gỡ bài đăng. Hãy thử lại.",
                            null);
                })
                .setNegativeButton("Hủy", null)
                .create());
    }

    @Override
    public void onRestoreListing(@NonNull PostItem post) {
        if (mutationPending) return;
        showTrackedDialog(LoopiDialogs.builder(this)
                .setTitle("Khôi phục bài đăng?")
                .setMessage("Bài đăng \"" + post.getTitle() + "\" sẽ được mở lại trạng thái hiển thị công khai trên bảng tin.")
                .setPositiveButton("Khôi phục", (d, w) -> runModerationMutation(
                        repository.restoreListing(post.getId()),
                        "Đã khôi phục hiển thị bài đăng",
                        "Không thể khôi phục bài đăng. Hãy thử lại.",
                        null))
                .setNegativeButton("Hủy", null)
                .create());
    }

    @Override
    public void onViewGroup(@NonNull CommunityGroup group) {
        Intent intent = new Intent(this, GroupDetailActivity.class);
        intent.putExtra(GroupDetailActivity.EXTRA_GROUP, group);
        startActivity(intent);
    }

    @Override
    public void onToggleGroupStatus(@NonNull CommunityGroup group) {
        if (mutationPending) return;
        boolean currentlyRemoved = group.isRemoved();
        String nextStatus = currentlyRemoved
                ? CommunityGroup.STATUS_ACTIVE : CommunityGroup.STATUS_REMOVED;
        MaterialAlertDialogBuilder dialog = currentlyRemoved
                ? LoopiDialogs.builder(this)
                : LoopiDialogs.destructive(this);
        showTrackedDialog(dialog.setTitle(currentlyRemoved ? "Mở lại hội nhóm?" : "Tạm khóa hội nhóm vi phạm?")
                .setMessage(currentlyRemoved
                        ? "Hội nhóm \"" + group.getName() + "\" sẽ xuất hiện trở lại trong mục Hội nhóm cộng đồng."
                        : "Hội nhóm \"" + group.getName() + "\" sẽ bị ẩn khỏi danh sách khám phá nhóm công khai.")
                .setPositiveButton(currentlyRemoved ? "Mở lại nhóm" : "Tạm khóa nhóm", (d, w) -> runModerationMutation(
                        socialRepository.setGroupModerationStatus(group.getId(), nextStatus),
                        currentlyRemoved ? "Đã mở lại hội nhóm" : "Đã tạm khóa hội nhóm",
                        "Không thể cập nhật trạng thái hội nhóm.",
                        socialRepository::invalidateGroupsCache))
                .setNegativeButton("Hủy", null)
                .create());
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putString("admin_tab", selectedTab.name());
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        if (activeDialog != null) {
            activeDialog.setOnDismissListener(null);
            activeDialog.dismiss();
            activeDialog = null;
        }
        if (binding != null) {
            binding.etSearchAdmin.removeTextChangedListener(searchTextWatcher);
            binding.rvAdminItems.setAdapter(null);
            binding = null;
        }
        super.onDestroy();
    }
}

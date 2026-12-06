package com.campus.share.ui.chat;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckedTextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.widget.TextViewCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.campus.share.MainActivity;
import com.campus.share.R;
import com.campus.share.data.ChatRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.UgcModerationStore;
import com.campus.share.databinding.FragmentChatInboxBinding;
import com.campus.share.databinding.SheetInboxFiltersBinding;
import com.campus.share.model.ChatRoom;
import com.campus.share.model.PostItem;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.common.LoopiBottomSheets;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.utils.ListingText;
import com.campus.share.utils.UiSupport;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.FirebaseApp;
import com.google.android.material.snackbar.Snackbar;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class ChatInboxFragment extends Fragment {
    private enum InboxFilter { ALL, UNREAD, DO_CU, THAT_LAC, NHA_TRO, TANG_DO }

    private FragmentChatInboxBinding binding;
    private ConversationAdapter adapter;
    private InboxFilter currentFilter = InboxFilter.ALL;
    private boolean unreadOnly;
    private BottomSheetDialog filterDialog;
    private AlertDialog deleteDialog;
    private Snackbar errorSnackbar;
    private Typeface tabTypeface;
    private ChatRepository chatRepository;
    private ListenerRegistration roomsRegistration;
    private final Map<PostItem, ChatRoom> cloudRooms = new IdentityHashMap<>();
    private final List<PostItem> cloudPosts = new ArrayList<>();
    private String listeningUid;
    private String listeningScope;
    private FirebaseAuth.AuthStateListener sessionListener;
    private final TextWatcher searchWatcher = new TextWatcher() {
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void afterTextChanged(Editable s) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
            refreshConversations();
        }
    };
    private final Runnable scrollToTopRunnable = () -> {
        if (binding != null && binding.rvInboxConversations.getVisibility() == View.VISIBLE) {
            binding.rvInboxConversations.scrollToPosition(0);
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentChatInboxBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        ViewCompat.setAccessibilityHeading(binding.tvInboxTitle, true);
        UiSupport.clipToOutline(
                binding.btnInboxOptions, binding.chipFilterAll, binding.tabInboxUnread);
        MockDataRepository.init(requireContext());
        chatRepository = new ChatRepository();
        if (savedInstanceState != null) {
            try {
                currentFilter = InboxFilter.valueOf(savedInstanceState.getString("inbox_filter", "ALL"));
            } catch (IllegalArgumentException ignored) {
                currentFilter = InboxFilter.ALL;
            }
            unreadOnly = savedInstanceState.getBoolean("inbox_unread", currentFilter == InboxFilter.UNREAD);
            if (currentFilter == InboxFilter.UNREAD) currentFilter = InboxFilter.ALL;
        }
        tabTypeface = binding.chipFilterAll.getTypeface();
        binding.btnBackInbox.setVisibility(getActivity() instanceof ChatInboxActivity ? View.VISIBLE : View.GONE);
        binding.btnBackInbox.setOnClickListener(v -> requireActivity().finish());
        binding.btnInboxOptions.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            showTypeFilters();
        });

        binding.rvInboxConversations.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new ConversationAdapter(MockDataRepository.getActiveConversationPosts(),
                new ConversationAdapter.OnConversationListener() {
                    @Override
                    public void onOpenChat(PostItem post) {
                        if (!isAdded()) return;
                        Intent intent = new Intent(requireContext(), ChatDetailActivity.class);
                        intent.putExtra("POST_ITEM", post);
                        ChatRoom room = cloudRooms.get(post);
                        if (room != null) intent.putExtra(ChatDetailActivity.EXTRA_ROOM_ID, room.getRoomId());
                        startActivity(intent);
                    }

                    @Override
                    public void onLongPressDelete(PostItem post) {
                        if (!isAdded()) return;
                        if (cloudRooms.containsKey(post)) {
                            Toast.makeText(requireContext(), "Cuộc trò chuyện đang được lưu trên tài khoản Loopi.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (deleteDialog != null) {
                            deleteDialog.setOnDismissListener(null);
                            deleteDialog.dismiss();
                        }
                        AlertDialog dialog = LoopiDialogs.destructive(requireContext())
                                .setTitle("Xóa cuộc trò chuyện")
                                .setMessage("Bạn muốn xóa cuộc trò chuyện với " + post.getContactName() + "?")
                                .setPositiveButton("Xóa", (d, w) -> {
                                    if (!isAdded() || binding == null) return;
                                    MockDataRepository.deleteConversation(post.getId());
                                    ChatUiState.clearConversation(requireContext(), post.getId());
                                    refreshConversations();
                                    Toast.makeText(requireContext(), "Đã xóa hội thoại", Toast.LENGTH_SHORT).show();
                                })
                                .setNegativeButton("Hủy", null).create();
                        deleteDialog = dialog;
                        dialog.setOnDismissListener(ignored -> {
                            if (deleteDialog == dialog) deleteDialog = null;
                        });
                        dialog.show();
                    }
                });
        binding.rvInboxConversations.setAdapter(new ConcatAdapter(adapter, new InboxSafetyAdapter()));
        binding.btnClearInboxSearch.setOnClickListener(v -> {
            binding.etSearchInbox.setText("");
            scrollInboxToTop();
        });
        binding.btnClearInboxType.setOnClickListener(v -> selectTypeFilter(InboxFilter.ALL));
        binding.btnResetInboxFilter.setOnClickListener(v -> {
            if (chatRepository == null || chatRepository.currentUid() == null) {
                startActivity(new Intent(requireContext(), LoginActivity.class));
                return;
            }
            hideKeyboard(binding.etSearchInbox);
            binding.etSearchInbox.clearFocus();
            currentFilter = InboxFilter.ALL;
            unreadOnly = false;
            binding.etSearchInbox.setText("");
            updateTabs();
            refreshConversations();
            scrollInboxToTop();
        });
        binding.etSearchInbox.setOnEditorActionListener((v, actionId, event) -> {
            boolean isSearch = actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE;
            boolean isEnter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER;
            if (!isSearch && !isEnter) return false;
            if (isEnter && event.getAction() != KeyEvent.ACTION_DOWN) return true;
            hideKeyboard(v);
            v.clearFocus();
            scrollInboxToTop();
            return true;
        });
        binding.etSearchInbox.addTextChangedListener(searchWatcher);
        binding.chipFilterAll.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            selectUnread(false);
        });
        binding.tabInboxUnread.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            selectUnread(true);
        });
        binding.chipFilterUnread.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            selectUnread(true);
        });
        binding.tvInboxCountBadge.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            selectUnread(true);
        });

        if (savedInstanceState != null) {
            binding.etSearchInbox.setText(savedInstanceState.getString("inbox_query", ""));
        }
        updateTabs();
        refreshConversations();
    }

    private void selectUnread(boolean selected) {
        unreadOnly = selected;
        updateTabs();
        refreshConversations();
        scrollInboxToTop();
    }

    private void selectTypeFilter(InboxFilter filter) {
        currentFilter = filter;
        refreshConversations();
        scrollInboxToTop();
    }

    private void hideKeyboard(@Nullable View view) {
        if (!isAdded() || view == null) return;
        InputMethodManager input = (InputMethodManager) requireContext()
                .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (input != null && view.getWindowToken() != null) {
            input.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }

    private void scrollInboxToTop() {
        if (binding == null) return;
        binding.rvInboxConversations.removeCallbacks(scrollToTopRunnable);
        binding.rvInboxConversations.post(scrollToTopRunnable);
    }

    private void updateTabs() {
        binding.chipFilterAll.setSelected(!unreadOnly);
        binding.chipFilterUnread.setSelected(unreadOnly);
        binding.tabInboxUnread.setSelected(unreadOnly);
        binding.chipFilterAll.setTypeface(tabTypeface, !unreadOnly ? Typeface.BOLD : Typeface.NORMAL);
        binding.chipFilterUnread.setTypeface(tabTypeface, unreadOnly ? Typeface.BOLD : Typeface.NORMAL);
        binding.chipFilterAll.setTextColor(ContextCompat.getColor(requireContext(),
                !unreadOnly ? R.color.loopi_primary : R.color.fb_text_primary));
        binding.chipFilterUnread.setTextColor(ContextCompat.getColor(requireContext(),
                unreadOnly ? R.color.loopi_primary : R.color.fb_text_primary));
    }

    private void showTypeFilters() {
        if (!isAdded() || binding == null || (filterDialog != null && filterDialog.isShowing())) return;
        SheetInboxFiltersBinding filters = SheetInboxFiltersBinding.inflate(getLayoutInflater());
        BottomSheetDialog dialog = new BottomSheetDialog(requireContext());
        filterDialog = dialog;
        dialog.setContentView(filters.getRoot());
        filters.btnCloseInboxFilters.setOnClickListener(v -> dialog.dismiss());
        CheckedTextView[] buttons = {filters.chipFilterAllTypes, filters.chipFilterDoCu,
                filters.chipFilterThatLac, filters.chipFilterNhaTro, filters.chipFilterTangDo};
        InboxFilter[] values = {InboxFilter.ALL, InboxFilter.DO_CU, InboxFilter.THAT_LAC,
                InboxFilter.NHA_TRO, InboxFilter.TANG_DO};
        for (int i = 0; i < values.length; i++) {
            InboxFilter value = values[i];
            CheckedTextView button = buttons[i];
            boolean selected = currentFilter == value;
            button.setSelected(selected);
            button.setChecked(selected);
            button.setTypeface(tabTypeface, selected ? Typeface.BOLD : Typeface.NORMAL);
            button.setTextColor(ContextCompat.getColor(requireContext(),
                    selected ? R.color.loopi_primary : R.color.fb_text_primary));
            button.setOnClickListener(v -> {
                selectTypeFilter(value);
                dialog.dismiss();
            });
        }
        dialog.setOnDismissListener(ignored -> {
            if (filterDialog == dialog) filterDialog = null;
        });
        LoopiBottomSheets.configureExpanded(dialog);
        dialog.show();
    }

    private boolean matchesType(PostItem post) {
        switch (currentFilter) {
            case DO_CU: return post.getPostType() == PostItem.PostType.DO_CU;
            case THAT_LAC: return post.getPostType() == PostItem.PostType.THAT_LAC
                    || post.getPostType() == PostItem.PostType.NHAT_DUOC;
            case NHA_TRO: return post.getPostType() == PostItem.PostType.NHA_TRO;
            case TANG_DO: return post.getPostType() == PostItem.PostType.TANG_DO;
            default: return true;
        }
    }

    private int typeLabel() {
        switch (currentFilter) {
            case DO_CU: return R.string.inbox_type_secondhand;
            case THAT_LAC: return R.string.inbox_type_lostfound;
            case NHA_TRO: return R.string.inbox_type_rooms;
            case TANG_DO: return R.string.inbox_type_giveaway;
            default: return R.string.inbox_all_types;
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        startListeningCloudRooms();
        sessionListener = auth -> {
            if (binding == null) return;
            startListeningCloudRooms();
            refreshConversations();
        };
        FirebaseAuth.getInstance().addAuthStateListener(sessionListener);
        refreshConversations();
    }

    @Override
    public void onPause() {
        if (sessionListener != null) FirebaseAuth.getInstance().removeAuthStateListener(sessionListener);
        sessionListener = null;
        if (roomsRegistration != null) {
            roomsRegistration.remove();
            roomsRegistration = null;
        }
        super.onPause();
    }

    private void startListeningCloudRooms() {
        if (roomsRegistration != null) {
            roomsRegistration.remove();
            roomsRegistration = null;
        }
        if (chatRepository != null) {
            String uid = chatRepository.currentUid();
            if (!Objects.equals(uid, listeningUid)) {
                listeningUid = uid;
                listeningScope = uid == null ? null : FirebaseApp.getInstance().getOptions().getProjectId() + ":" + uid;
                cloudRooms.clear();
                cloudPosts.clear();
            }
            if (uid != null) {
                roomsRegistration = chatRepository.listenRooms(uid, new ChatRepository.OnRoomsListener() {
                    @Override
                    public void onRooms(@NonNull List<ChatRoom> rooms) {
                        if (!isAdded() || binding == null || !uid.equals(chatRepository.currentUid())) return;
                        cloudRooms.clear();
                        cloudPosts.clear();
                        for (ChatRoom room : rooms) {
                            List<String> images = room.getListingPhotoUrl().isEmpty() ? Collections.emptyList()
                                    : Collections.singletonList(room.getListingPhotoUrl());
                            PostItem post = new PostItem(room.getListingId(), room.getListingTitle(), "",
                                    room.getListingPrice(), "", "", "", "", 0xFF2E7D32,
                                    R.drawable.ic_cat_secondhand, room.getPostType(), "",
                                    room.otherParticipantName(uid), uid.equals(room.getSellerUid()), images, 1.0f);
                            post.markCloudBacked(room.getSellerUid());
                            cloudPosts.add(post);
                            cloudRooms.put(post, room);
                        }
                        ChatUiState.rememberCloudRooms(uid, rooms);
                        refreshConversations();
                    }

                    @Override
                    public void onError(@NonNull Exception error) {
                        if (!isAdded() || binding == null || !uid.equals(chatRepository.currentUid())) return;
                        if (errorSnackbar != null) errorSnackbar.dismiss();
                        errorSnackbar = Snackbar.make(binding.getRoot(), ChatRepository.errorMessage(error), Snackbar.LENGTH_INDEFINITE)
                                .setAction("Thử lại", view -> startListeningCloudRooms());
                        errorSnackbar.show();
                    }
                });
            }
        }
    }

    public void refreshConversations() {
        if (!isAdded() || binding == null || adapter == null) return;
        boolean typeFiltered = currentFilter != InboxFilter.ALL;
        binding.btnInboxOptions.setSelected(typeFiltered);
        int filterColor = ContextCompat.getColor(requireContext(),
                typeFiltered ? R.color.loopi_primary : R.color.fb_text_primary);
        binding.btnInboxOptions.setTextColor(filterColor);
        TextViewCompat.setCompoundDrawableTintList(
                binding.btnInboxOptions, ColorStateList.valueOf(filterColor));
        binding.inboxFilterDot.setVisibility(typeFiltered ? View.VISIBLE : View.GONE);
        binding.btnInboxOptions.setContentDescription(typeFiltered
                ? getString(R.string.inbox_filter_active, getString(typeLabel()))
                : getString(R.string.inbox_filter_options));
        String uid = chatRepository == null ? null : chatRepository.currentUid();
        if (uid == null) {
            adapter.updateList(Collections.emptyList());
            binding.tvGuestInboxNotice.setVisibility(View.GONE);
            binding.tvInboxCountBadge.setVisibility(View.GONE);
            binding.layoutInboxResults.setVisibility(View.GONE);
            binding.rvInboxConversations.setVisibility(View.GONE);
            binding.layoutEmptyInbox.setVisibility(View.VISIBLE);
            binding.ivEmptyInboxIcon.setImageResource(R.drawable.cs_ic_chat);
            binding.tvEmptyInboxTitle.setText("Đăng nhập để nhắn tin");
            binding.tvEmptyInbox.setText("Hãy đăng nhập tài khoản Loopi để trò chuyện với người bán và theo dõi hộp thư của bạn.");
            binding.btnResetInboxFilter.setText("Đăng nhập ngay");
            binding.btnResetInboxFilter.setVisibility(View.VISIBLE);
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).refreshChatBadge();
            }
            return;
        }
        List<PostItem> all = uid.equals(listeningUid) ? new ArrayList<>(cloudPosts) : Collections.emptyList();
        binding.tvGuestInboxNotice.setVisibility(View.GONE);
        adapter.setCloudRooms(cloudRooms, uid, listeningScope);
        String query = ListingText.normalize(binding.etSearchInbox.getText().toString());
        List<PostItem> filtered = new ArrayList<>();
        int unreadConversations = 0;
        for (PostItem post : all) {
            ChatRoom room = cloudRooms.get(post);
            if (room == null ? UgcModerationStore.isConversationHidden(requireContext(), post)
                    : ChatUiState.isCloudRoomHidden(requireContext(), room, uid, listeningScope)) continue;
            boolean unread = room == null ? ChatUiState.unreadCount(requireContext(), post) > 0
                    : ChatUiState.unreadCloudCount(requireContext(), room, uid, listeningScope) > 0;
            if (unread) unreadConversations++;
            if (!matchesType(post) || (unreadOnly && !unread)) continue;
            if (query.isEmpty()
                    || ListingText.normalize(post.getContactName()).contains(query)
                    || ListingText.normalize(post.getTitle()).contains(query)
                    || ListingText.normalize(post.getPrice()).contains(query)
                    || ListingText.normalize(post.getLocation()).contains(query)) {
                filtered.add(post);
            }
        }

        adapter.updateList(filtered);
        binding.tvInboxCountBadge.setText(unreadConversations > 99 ? "99+" : String.valueOf(unreadConversations));
        binding.tvInboxCountBadge.setVisibility(unreadConversations == 0 ? View.GONE : View.VISIBLE);
        binding.tabInboxUnread.setContentDescription(getResources().getQuantityString(
                R.plurals.inbox_unread_summary, unreadConversations, unreadConversations));
        binding.layoutEmptyInbox.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
        binding.rvInboxConversations.setVisibility(filtered.isEmpty() ? View.GONE : View.VISIBLE);
        binding.btnClearInboxSearch.setVisibility(binding.etSearchInbox.length() == 0 ? View.GONE : View.VISIBLE);
        binding.layoutInboxResults.setVisibility(!query.isEmpty() || typeFiltered ? View.VISIBLE : View.GONE);
        binding.btnClearInboxType.setVisibility(typeFiltered ? View.VISIBLE : View.GONE);
        String results = getResources().getQuantityString(
                unreadOnly ? R.plurals.inbox_results_unread : R.plurals.inbox_results,
                filtered.size(), filtered.size());
        binding.tvInboxResults.setText(typeFiltered
                ? getString(R.string.inbox_filtered_results, getString(typeLabel()), results) : results);

        boolean filtering = !query.isEmpty() || typeFiltered || unreadOnly;
        boolean caughtUp = unreadOnly && !typeFiltered && query.isEmpty();
        binding.ivEmptyInboxIcon.setImageResource(!caughtUp && filtering
                ? R.drawable.cs_ic_search : R.drawable.cs_ic_chat);
        binding.tvEmptyInboxTitle.setText(caughtUp ? R.string.inbox_no_unread_title
                : filtering ? R.string.inbox_no_results_title : R.string.inbox_empty_title);
        binding.tvEmptyInbox.setText(caughtUp ? R.string.inbox_no_unread_body
                : filtering ? R.string.inbox_no_results_body : R.string.inbox_empty_body);
        binding.btnResetInboxFilter.setText(caughtUp ? R.string.inbox_show_all : R.string.inbox_reset);
        binding.btnResetInboxFilter.setVisibility(filtering ? View.VISIBLE : View.GONE);

        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).refreshChatBadge();
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putString("inbox_filter", currentFilter.name());
        outState.putBoolean("inbox_unread", unreadOnly);
        if (binding != null) outState.putString("inbox_query", binding.etSearchInbox.getText().toString());
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onDestroyView() {
        if (sessionListener != null) {
            FirebaseAuth.getInstance().removeAuthStateListener(sessionListener);
            sessionListener = null;
        }
        if (roomsRegistration != null) {
            roomsRegistration.remove();
            roomsRegistration = null;
        }
        cloudPosts.clear();
        cloudRooms.clear();
        if (errorSnackbar != null) {
            errorSnackbar.dismiss();
            errorSnackbar = null;
        }
        if (deleteDialog != null) {
            deleteDialog.setOnDismissListener(null);
            deleteDialog.dismiss();
            deleteDialog = null;
        }
        if (filterDialog != null) {
            filterDialog.setOnDismissListener(null);
            filterDialog.dismiss();
            filterDialog = null;
        }
        if (binding != null) {
            binding.etSearchInbox.removeTextChangedListener(searchWatcher);
            binding.rvInboxConversations.removeCallbacks(scrollToTopRunnable);
            binding.rvInboxConversations.setAdapter(null);
            binding = null;
        }
        adapter = null;
        super.onDestroyView();
    }
}

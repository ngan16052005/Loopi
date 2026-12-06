package com.campus.share.ui.product;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.campus.share.data.PublicProfileRepository;
import com.campus.share.databinding.ItemPostCommentBinding;
import com.campus.share.model.PostComment;
import com.campus.share.ui.common.AdapterUpdates;

import java.util.ArrayList;
import java.util.List;

public final class PostCommentAdapter extends RecyclerView.Adapter<PostCommentAdapter.CommentHolder> {

    public interface Listener {
        void onOpenAuthor(@NonNull PostComment comment);
        void onDeleteComment(@NonNull PostComment comment);
        default void onReportComment(@NonNull PostComment comment) {}
    }

    private final List<PostComment> items = new ArrayList<>();
    private final Listener listener;
    private String currentUid = "";
    private boolean isAdminViewer;

    public PostCommentAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    public void setViewerContext(@NonNull String currentUid, boolean isAdminViewer) {
        if (this.currentUid.equals(currentUid) && this.isAdminViewer == isAdminViewer) {
            return;
        }
        this.currentUid = currentUid;
        this.isAdminViewer = isAdminViewer;
        if (!items.isEmpty()) {
            notifyItemRangeChanged(0, items.size(), Boolean.TRUE);
        }
    }

    public void submitList(@NonNull List<PostComment> comments) {
        AdapterUpdates.replace(this, items, comments,
                (before, after) -> before.getId().equals(after.getId()),
                (before, after) -> before.getCreatedAtMillis() == after.getCreatedAtMillis()
                        && before.getAuthorUid().equals(after.getAuthorUid())
                        && before.getAuthorName().equals(after.getAuthorName())
                        && before.getText().equals(after.getText())
                        && before.getTimeAgo().equals(after.getTimeAgo()));
    }

    @NonNull
    @Override
    public CommentHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemPostCommentBinding binding = ItemPostCommentBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new CommentHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull CommentHolder holder, int position) {
        PostComment c = items.get(position);
        PublicProfileRepository.bindAvatar(
                holder.itemView.getContext(),
                c.getAuthorUid(),
                c.getAuthorName(),
                holder.binding.ivCommentAvatar,
                holder.binding.tvCommentInitials);
        holder.binding.tvCommentAuthorName.setText(c.getAuthorName());
        holder.binding.tvCommentText.setText(c.getText());
        holder.binding.tvCommentTime.setText(c.getTimeAgo());

        View.OnClickListener authorClick = v -> listener.onOpenAuthor(c);
        holder.binding.btnCommentAuthorAvatar.setOnClickListener(authorClick);
        holder.binding.tvCommentAuthorName.setOnClickListener(authorClick);

        boolean isOwnComment = !currentUid.isEmpty() && currentUid.equals(c.getAuthorUid());
        boolean canDelete = isOwnComment || isAdminViewer;
        boolean canReport = !isOwnComment;
        holder.binding.btnReportComment.setVisibility(canReport ? View.VISIBLE : View.GONE);
        holder.binding.btnReportComment.setOnClickListener(canReport ? v -> listener.onReportComment(c) : null);
        holder.binding.btnDeleteComment.setVisibility(canDelete ? View.VISIBLE : View.GONE);
        holder.binding.btnDeleteComment.setOnClickListener(canDelete ? v -> listener.onDeleteComment(c) : null);
    }

    @Override
    public void onViewRecycled(@NonNull CommentHolder holder) {
        holder.binding.btnCommentAuthorAvatar.setOnClickListener(null);
        holder.binding.tvCommentAuthorName.setOnClickListener(null);
        holder.binding.btnReportComment.setOnClickListener(null);
        holder.binding.btnDeleteComment.setOnClickListener(null);
        super.onViewRecycled(holder);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class CommentHolder extends RecyclerView.ViewHolder {
        final ItemPostCommentBinding binding;

        CommentHolder(@NonNull ItemPostCommentBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}

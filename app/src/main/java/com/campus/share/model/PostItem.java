package com.campus.share.model;

import com.campus.share.R;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

public class PostItem implements Serializable {
    public enum PostType {
        DO_CU,          // Đồ cũ / Thanh lý
        TRAO_DOI,       // Giao lưu / Trao đổi đồ cũ
        THAT_LAC,       // Tìm đồ thất lạc (cần tìm)
        NHAT_DUOC,      // Nhặt được của rơi (tìm chủ)
        NHA_TRO,        // Phòng trọ / Nhà thuê
        TANG_DO,        // Tặng đồ 0đ / Từ thiện
        DICH_VU         // Dịch vụ tiện ích
    }

    private final String id;
    private String title;
    private String description;
    private String price;
    private String oldPrice;
    private String location;
    private String timeAgo;
    private String statusTag;
    private int statusColor;
    private int imageResId;
    private PostType postType;
    private String contactPhone;
    private String contactName;
    private boolean ownedByCurrentUser;
    private List<String> imageUris;
    // null distinguishes a legacy listing from an explicitly empty published gallery.
    private List<String> cloudImagePaths;
    // Provider-aware gallery is authoritative when present, including an explicitly empty list.
    private List<ListingPhotoRef> cloudPhotos;
    private float distanceKm;
    private boolean vipPost;
    private int viewCount;
    private boolean cloudBacked;
    private String sellerUid;
    private String groupId = "";
    private String groupName = "";
    private String groupApprovalStatus = GROUP_APPROVAL_APPROVED;
    private int likeCount;
    private int commentCount;
    private boolean likedByMe;
    private boolean commentsLocked;
    private String moderationStatus = MODERATION_APPROVED;
    private String moderationReason = "";
    private int reportCount;

    public static final String GROUP_APPROVAL_APPROVED = "APPROVED";
    public static final String GROUP_APPROVAL_PENDING = "PENDING";
    public static final String GROUP_APPROVAL_REJECTED = "REJECTED";
    public static final String MODERATION_APPROVED = "APPROVED";
    public static final String MODERATION_PENDING_REVIEW = "PENDING_REVIEW";

    public PostItem(String id, String title, String description, String price, String oldPrice,
                    String location, String timeAgo, String statusTag, int statusColor,
                    int imageResId, PostType postType, String contactPhone, String contactName) {
        this(id, title, description, price, oldPrice, location, timeAgo, statusTag,
                statusColor, imageResId, postType, contactPhone, contactName, false, new ArrayList<>(), 1.2f, false, 24);
    }

    public PostItem(String id, String title, String description, String price, String oldPrice,
                    String location, String timeAgo, String statusTag, int statusColor,
                    int imageResId, PostType postType, String contactPhone, String contactName,
                    boolean ownedByCurrentUser) {
        this(id, title, description, price, oldPrice, location, timeAgo, statusTag,
                statusColor, imageResId, postType, contactPhone, contactName, ownedByCurrentUser, new ArrayList<>(), 1.2f, false, 36);
    }

    public PostItem(String id, String title, String description, String price, String oldPrice,
                    String location, String timeAgo, String statusTag, int statusColor,
                    int imageResId, PostType postType, String contactPhone, String contactName,
                    boolean ownedByCurrentUser, List<String> imageUris, float distanceKm) {
        this(id, title, description, price, oldPrice, location, timeAgo, statusTag,
                statusColor, imageResId, postType, contactPhone, contactName, ownedByCurrentUser, imageUris, distanceKm, ownedByCurrentUser, 48);
    }

    public PostItem(String id, String title, String description, String price, String oldPrice,
                    String location, String timeAgo, String statusTag, int statusColor,
                    int imageResId, PostType postType, String contactPhone, String contactName,
                    boolean ownedByCurrentUser, List<String> imageUris, float distanceKm,
                    boolean vipPost, int viewCount) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.price = price;
        this.oldPrice = oldPrice;
        this.location = location;
        this.timeAgo = timeAgo;
        this.statusTag = statusTag;
        this.statusColor = statusColor;
        this.imageResId = imageResId;
        this.postType = postType;
        this.contactPhone = contactPhone;
        this.contactName = contactName;
        this.ownedByCurrentUser = ownedByCurrentUser;
        this.imageUris = imageUris != null ? new ArrayList<>(imageUris) : new ArrayList<>();
        this.distanceKm = distanceKm;
        this.vipPost = vipPost;
        this.viewCount = viewCount;
    }

    public String getId() { return id; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getPrice() { return price; }
    public String getOldPrice() { return oldPrice; }
    public String getLocation() { return location; }
    public String getTimeAgo() { return timeAgo; }
    public String getStatusTag() { return statusTag; }
    public int getStatusColor() { return statusColor; }
    public int getImageResId() {
        if (id != null) {
            switch (id) {
                case "lf_1": return R.drawable.ic_post_wallet_id;
                case "lf_4": return R.drawable.ic_post_wallet_found;
                case "lf_2": return R.drawable.ic_post_smartkey;
                case "lf_3": return R.drawable.ic_post_cat_pet;
                case "sh_1": return R.drawable.figma_asset_17;
                case "sh_2": return R.drawable.figma_asset_08;
                case "sh_3": return R.drawable.ic_post_smartphone;
                case "sh_4": return R.drawable.ic_post_books;
                case "sh_5": return R.drawable.figma_asset_24;
                case "sh_6": return R.drawable.ic_post_desk_lamp;
                case "sh_7": return R.drawable.ic_post_bicycle;
                case "rm_1": return R.drawable.ic_post_room_rental;
                case "rm_2": return R.drawable.ic_post_room_shared;
                case "rm_3": return R.drawable.ic_post_room_studio;
                default: break;
            }
        }
        return imageResId != 0 ? imageResId : R.drawable.ic_cat_secondhand;
    }
    public PostType getPostType() { return postType; }
    public String getContactPhone() { return contactPhone; }
    public String getContactName() { return contactName; }
    public boolean isOwnedByCurrentUser() { return ownedByCurrentUser; }
    public boolean isCloudBacked() { return cloudBacked; }
    public String getSellerUid() { return sellerUid; }
    public List<String> getImageUris() {
        if (imageUris == null) imageUris = new ArrayList<>();
        return imageUris;
    }
    public boolean hasCloudImagePaths() { return cloudImagePaths != null; }
    public List<String> getCloudImagePaths() {
        return cloudImagePaths == null ? new ArrayList<>() : new ArrayList<>(cloudImagePaths);
    }
    public void setCloudImagePaths(List<String> paths) {
        cloudImagePaths = paths == null ? new ArrayList<>() : new ArrayList<>(paths);
    }
    public boolean hasCloudPhotos() { return cloudPhotos != null; }
    public List<ListingPhotoRef> getCloudPhotos() {
        return cloudPhotos == null ? new ArrayList<>() : new ArrayList<>(cloudPhotos);
    }
    public void setCloudPhotos(List<ListingPhotoRef> photos) {
        cloudPhotos = photos == null ? new ArrayList<>() : new ArrayList<>(photos);
    }
    public void clearCloudPhotosPresence() { cloudPhotos = null; }
    public float getDistanceKm() { return distanceKm > 0 ? distanceKm : 1.2f; }
    public boolean isVipPost() { return vipPost; }
    public int getViewCount() { return viewCount > 0 ? viewCount : 18; }

    public void setTimeAgo(String timeAgo) {
        this.timeAgo = timeAgo;
    }

    public void setStatus(String statusTag, int statusColor) {
        this.statusTag = statusTag;
        this.statusColor = statusColor;
    }

    public void updateListing(String title, String description, String price, String oldPrice, String location,
                              PostType postType, String contactPhone, String contactName,
                              int imageResId, List<String> imageUris) {
        this.title = title;
        this.description = description;
        this.price = price;
        this.oldPrice = oldPrice;
        this.location = location;
        this.postType = postType;
        this.contactPhone = contactPhone;
        this.contactName = contactName;
        this.imageResId = imageResId;
        setImageUris(imageUris);
    }

    public void setOwnedByCurrentUser(boolean ownedByCurrentUser) {
        this.ownedByCurrentUser = ownedByCurrentUser;
    }

    public void markCloudBacked(String sellerUid) {
        this.cloudBacked = sellerUid != null && !sellerUid.isEmpty();
        this.sellerUid = this.cloudBacked ? sellerUid : null;
    }

    public void setCloudBacked(boolean backed, String sellerUid) {
        this.cloudBacked = backed && sellerUid != null && !sellerUid.isEmpty();
        this.sellerUid = this.cloudBacked ? sellerUid : null;
    }

    public void setImageUris(List<String> imageUris) {
        this.imageUris = imageUris != null ? new ArrayList<>(imageUris) : new ArrayList<>();
    }

    public void setDistanceKm(float distanceKm) {
        this.distanceKm = distanceKm;
    }

    public void setVipPost(boolean vipPost) {
        this.vipPost = vipPost;
    }

    public void setViewCount(int viewCount) {
        this.viewCount = viewCount;
    }

    public void incrementViewCount() {
        this.viewCount = getViewCount() + 1;
    }

    public String getGroupId() { return groupId == null ? "" : groupId; }
    public String getGroupName() { return groupName == null ? "" : groupName; }
    public boolean hasGroup() { return !getGroupId().trim().isEmpty() && !getGroupName().trim().isEmpty(); }
    public void setGroupContext(String groupId, String groupName) {
        this.groupId = groupId == null ? "" : groupId.trim();
        this.groupName = groupName == null ? "" : groupName.trim();
    }

    public String getGroupApprovalStatus() {
        return groupApprovalStatus == null || groupApprovalStatus.trim().isEmpty()
                ? GROUP_APPROVAL_APPROVED : groupApprovalStatus;
    }

    public void setGroupApprovalStatus(String groupApprovalStatus) {
        if (GROUP_APPROVAL_PENDING.equals(groupApprovalStatus)
                || GROUP_APPROVAL_REJECTED.equals(groupApprovalStatus)) {
            this.groupApprovalStatus = groupApprovalStatus;
        } else {
            this.groupApprovalStatus = GROUP_APPROVAL_APPROVED;
        }
    }

    public boolean isGroupApprovedForPublicFeed() {
        return !hasGroup() || GROUP_APPROVAL_APPROVED.equals(getGroupApprovalStatus());
    }

    public boolean isGroupPendingApproval() {
        return hasGroup() && GROUP_APPROVAL_PENDING.equals(getGroupApprovalStatus());
    }

    public boolean isGroupRejectedFromGroup() {
        return hasGroup() && GROUP_APPROVAL_REJECTED.equals(getGroupApprovalStatus());
    }

    public String getModerationStatus() {
        return moderationStatus == null || moderationStatus.trim().isEmpty()
                ? MODERATION_APPROVED : moderationStatus;
    }

    public void setModerationStatus(String moderationStatus) {
        this.moderationStatus = MODERATION_PENDING_REVIEW.equals(moderationStatus)
                ? MODERATION_PENDING_REVIEW : MODERATION_APPROVED;
    }

    public boolean isPendingAdminReview() {
        return MODERATION_PENDING_REVIEW.equals(getModerationStatus());
    }

    public boolean isApprovedForPublicFeed() {
        return isGroupApprovedForPublicFeed() && !isPendingAdminReview();
    }

    public String getModerationReason() {
        return moderationReason == null ? "" : moderationReason;
    }

    public void setModerationReason(String moderationReason) {
        this.moderationReason = moderationReason == null ? "" : moderationReason.trim();
    }

    public int getReportCount() { return Math.max(0, reportCount); }
    public void setReportCount(int reportCount) { this.reportCount = Math.max(0, reportCount); }

    public int getLikeCount() { return Math.max(0, likeCount); }
    public void setLikeCount(int likeCount) { this.likeCount = Math.max(0, likeCount); }

    public int getCommentCount() { return Math.max(0, commentCount); }
    public void setCommentCount(int commentCount) { this.commentCount = Math.max(0, commentCount); }

    public boolean isLikedByMe() { return likedByMe; }
    public void setLikedByMe(boolean likedByMe) { this.likedByMe = likedByMe; }

    public boolean isCommentsLocked() { return commentsLocked; }
    public void setCommentsLocked(boolean commentsLocked) { this.commentsLocked = commentsLocked; }
}

package com.campus.share.data;

import com.campus.share.R;
import com.campus.share.model.ListingPhotoRef;
import com.campus.share.model.PostItem;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;

public class MarketplaceListingRepositoryTest {
    @Test
    public void publicDocumentOmitsPrivatePhoneAndDeviceImageUris() {
        PostItem post = new PostItem("local-1", "Máy ảnh", "Tình trạng tốt", "1.250.000 đ", "",
                "Hà Nội", "Vừa xong", "Còn hàng", 0xFF2E7D32, R.drawable.ic_cat_secondhand,
                PostItem.PostType.DO_CU, "0900000000", "Người bán", true,
                Collections.singletonList("file:///private/photo.jpg"), 0.5f);

        Map<String, Object> document = MarketplaceListingRepository.publicDocument(post, "seller-uid");

        assertEquals("seller-uid", document.get("sellerUid"));
        assertEquals("Người bán", document.get("sellerName"));
        assertEquals(1_250_000L, document.get("priceAmount"));
        assertEquals("ACTIVE", document.get("status"));
        assertFalse(document.containsKey("contactPhone"));
        assertFalse(document.containsKey("imageUris"));
        assertFalse(document.containsKey("sellerPhone"));
        assertFalse("Legacy documents retain their original schema", document.containsKey("imagePaths"));
    }

    @Test
    public void publicDocumentPublishesOnlyCanonicalPathsAndPreservesCoverOrder() {
        PostItem post = post("photos-1", "Published gallery");
        List<String> paths = Arrays.asList(imagePath("seller-1", "photos-1", 'a'),
                imagePath("seller-1", "photos-1", 'b'));
        post.setCloudImagePaths(paths);
        post.setImageUris(Collections.singletonList("file:///private/original.jpg"));

        Map<String, Object> document = MarketplaceListingRepository.publicDocument(post, "seller-1");

        assertEquals(paths, document.get("imagePaths"));
        assertFalse(document.toString().contains("file:///"));
        post.setCloudImagePaths(Collections.emptyList());
        assertEquals(Collections.emptyList(),
                MarketplaceListingRepository.publicDocument(post, "seller-1").get("imagePaths"));
    }

    @Test
    public void publicDocumentRejectsForeignDuplicateAndOversizedPhotoPaths() {
        PostItem post = post("photos-2", "Rejected gallery");
        String ownPath = imagePath("seller-1", "photos-2", 'a');
        List<List<String>> invalid = Arrays.asList(
                Collections.singletonList("file:///private/photo.jpg"),
                Collections.singletonList(imagePath("seller-2", "photos-2", 'a')),
                Collections.singletonList(imagePath("seller-1", "other-listing", 'a')),
                Arrays.asList(ownPath, ownPath),
                Arrays.asList(imagePath("seller-1", "photos-2", 'a'), imagePath("seller-1", "photos-2", 'b'),
                        imagePath("seller-1", "photos-2", 'c'), imagePath("seller-1", "photos-2", 'd'),
                        imagePath("seller-1", "photos-2", 'e'), imagePath("seller-1", "photos-2", 'f')));
        for (List<String> paths : invalid) {
            post.setCloudImagePaths(paths);
            assertThrows(IllegalArgumentException.class,
                    () -> MarketplaceListingRepository.publicDocument(post, "seller-1"));
        }
    }

    @Test
    public void remotePhotoPathsReplaceStaleOwnersLocalGallery() {
        PostItem local = post("photos-3", "Stale local copy");
        local.markCloudBacked("seller-1");
        local.setOwnedByCurrentUser(true);
        local.setImageUris(Collections.singletonList("file:///private/stale.jpg"));
        local.setCloudImagePaths(Collections.singletonList(imagePath("seller-1", "photos-3", 'a')));
        PostItem remote = post("photos-3", "Remote gallery");
        remote.markCloudBacked("seller-1");
        remote.setOwnedByCurrentUser(true);
        List<String> remotePaths = Arrays.asList(imagePath("seller-1", "photos-3", 'c'),
                imagePath("seller-1", "photos-3", 'b'));
        remote.setCloudImagePaths(remotePaths);
        List<String> remoteUris = Arrays.asList("https://example.invalid/cover.jpg", "https://example.invalid/second.jpg");
        remote.setImageUris(remoteUris);

        List<PostItem> merged = MarketplaceListingRepository.mergeCloudSnapshotWithLocal(
                Collections.singletonList(local), Collections.singletonList(remote));

        assertSame(local, merged.get(0));
        assertTrue(local.hasCloudImagePaths());
        assertEquals(remotePaths, local.getCloudImagePaths());
        assertEquals(remoteUris, local.getImageUris());
    }

    @Test
    public void explicitlyEmptyRemoteGalleryClearsStaleImagesWithoutRemovingPrivatePhone() {
        PostItem local = new PostItem("photos-4", "Local", "Private phone", "1.000 đ", "", "Hà Nội",
                "Hôm qua", "Còn hàng", 0xFF2E7D32, R.drawable.ic_post_books,
                PostItem.PostType.DO_CU, "0900000000", "Người bán", true,
                Collections.singletonList("file:///private/stale.jpg"), 0.5f);
        local.markCloudBacked("seller-1");
        local.setCloudImagePaths(Collections.singletonList(imagePath("seller-1", "photos-4", 'a')));
        PostItem remote = post("photos-4", "Removed on another device");
        remote.markCloudBacked("seller-1");
        remote.setOwnedByCurrentUser(true);
        remote.setCloudImagePaths(Collections.emptyList());

        MarketplaceListingRepository.mergeWithLocal(Collections.singletonList(local), Collections.singletonList(remote));

        assertTrue(local.hasCloudImagePaths());
        assertTrue(local.getCloudImagePaths().isEmpty());
        assertTrue(local.getImageUris().isEmpty());
        assertEquals("0900000000", local.getContactPhone());
    }

    @Test
    public void cloudGalleryPresenceAndListsAreIndependentOfMutableCallerLists() {
        PostItem post = post("photos-5", "Defensive gallery");
        assertFalse(post.hasCloudImagePaths());
        List<String> paths = new ArrayList<>(Collections.singletonList(imagePath("seller-1", "photos-5", 'a')));
        post.setCloudImagePaths(paths);
        paths.clear();
        post.getCloudImagePaths().clear();
        assertEquals(1, post.getCloudImagePaths().size());
        post.setCloudImagePaths(Collections.emptyList());
        assertTrue(post.hasCloudImagePaths());
        assertTrue(post.getCloudImagePaths().isEmpty());
    }

    @Test
    public void providerGalleryPreservesMixedOrderWithoutPublishingDeviceUris() {
        PostItem post = post("mixed-photos", "Mixed gallery");
        List<ListingPhotoRef> photos = Arrays.asList(cloudinaryPhoto("mixed-photos", 'a', 1L),
                ListingPhotoRef.firebase(imagePath("seller-1", "mixed-photos", 'b')));
        post.setCloudPhotos(photos);
        post.setImageUris(Collections.singletonList("file:///private/original.jpg"));

        Map<String, Object> document = MarketplaceListingRepository.publicDocument(post, "seller-1", "loopi-staging");

        assertEquals(Arrays.asList(photos.get(0).toMap(), photos.get(1).toMap()), document.get("photos"));
        assertFalse(document.toString().contains("file:///"));
        assertEquals(Collections.emptyList(), document.get("imagePaths"));
        post.setCloudPhotos(Collections.emptyList());
        assertEquals(Collections.emptyList(),
                MarketplaceListingRepository.publicDocument(post, "seller-1", "loopi-staging").get("photos"));
    }

    @Test
    public void providerGalleryRejectsWrongNamespaceAndExactDuplicates() {
        PostItem post = post("mixed-photos", "Rejected gallery");
        ListingPhotoRef own = cloudinaryPhoto("mixed-photos", 'a', 1L);
        for (List<ListingPhotoRef> photos : Arrays.asList(
                Arrays.asList(own, cloudinaryPhoto("mixed-photos", 'a', 1L)),
                Collections.singletonList(cloudinaryPhoto("other-listing", 'a', 1L)),
                Collections.singletonList(ListingPhotoRef.cloudinary("other-cloud", own.getPublicId(), 1L)),
                Collections.singletonList(ListingPhotoRef.cloudinary("py4nfxxx",
                        own.getPublicId().replace("loopi-staging", "campusshare-bfa0b"), 1L)),
                Arrays.asList(own, null),
                Arrays.asList(own, cloudinaryPhoto("mixed-photos", 'b', 1L), cloudinaryPhoto("mixed-photos", 'c', 1L),
                        cloudinaryPhoto("mixed-photos", 'd', 1L), cloudinaryPhoto("mixed-photos", 'e', 1L),
                        cloudinaryPhoto("mixed-photos", 'f', 1L)))) {
            post.setCloudPhotos(photos);
            assertThrows(IllegalArgumentException.class,
                    () -> MarketplaceListingRepository.publicDocument(post, "seller-1", "loopi-staging"));
        }
        post.setCloudPhotos(Collections.singletonList(own));
        assertThrows(IllegalArgumentException.class,
                () -> MarketplaceListingRepository.publicDocument(post, "seller-1", "demo-loopi-rules"));
    }

    @Test
    public void remoteProviderGalleryReplacesLocalGalleryAndClearsExplicitly() {
        PostItem local = post("mixed-photos", "Local copy");
        local.markCloudBacked("seller-1");
        local.setOwnedByCurrentUser(true);
        local.setCloudPhotos(Collections.singletonList(cloudinaryPhoto("mixed-photos", 'a', 1L)));
        local.setImageUris(Collections.singletonList("file:///private/stale.jpg"));
        PostItem remote = post("mixed-photos", "Remote copy");
        remote.markCloudBacked("seller-1");
        remote.setOwnedByCurrentUser(true);
        remote.setCloudPhotos(Collections.emptyList());

        MarketplaceListingRepository.mergeWithLocal(Collections.singletonList(local), Collections.singletonList(remote));

        assertTrue(local.hasCloudPhotos());
        assertTrue(local.getCloudPhotos().isEmpty());
        assertTrue(local.getImageUris().isEmpty());
    }

    @Test
    public void providerGalleryPresenceUsesDefensiveListsAndPreservesLegacyAbsence() {
        PostItem post = post("mixed-photos", "Defensive gallery");
        assertFalse(post.hasCloudPhotos());
        List<ListingPhotoRef> photos = new ArrayList<>(Collections.singletonList(cloudinaryPhoto("mixed-photos", 'a', 1L)));
        post.setCloudPhotos(photos);
        photos.clear();
        post.getCloudPhotos().clear();
        assertEquals(1, post.getCloudPhotos().size());
        post.setCloudPhotos(Collections.emptyList());
        assertTrue(post.hasCloudPhotos());
        assertTrue(post.getCloudPhotos().isEmpty());
        assertFalse(post.hasCloudImagePaths());
    }

    @Test
    public void priceParserHandlesVietnameseThousandsAndFreeListings() {
        assertEquals(1_250_000L, MarketplaceListingRepository.parsePriceAmount("₫ 1.250.000 đ"));
        assertEquals(0L, MarketplaceListingRepository.parsePriceAmount("Miễn phí (0đ)"));
        assertEquals(0L, MarketplaceListingRepository.parsePriceAmount(null));
        assertEquals(MarketplaceListingRepository.MAX_PRICE_AMOUNT,
                MarketplaceListingRepository.parsePriceAmount("100.000.000.000 đ"));
        assertTrue(MarketplaceListingRepository.parsePriceAmount("100.000.000.001 đ")
                > MarketplaceListingRepository.MAX_PRICE_AMOUNT);
    }

    @Test
    public void cloudSnapshotPreservesOwnersPrivateFieldsAndKeepsLocalSamplesOnce() {
        PostItem localOwner = new PostItem("cloud-1", "Local title", "Old local description", "1.000 đ", "",
                "Local area", "Yesterday", "Còn hàng", 0xFF2E7D32, R.drawable.ic_post_books,
                PostItem.PostType.DO_CU, "0900000000", "Local seller", true,
                Collections.singletonList("file:///private/photo.jpg"), 0.5f);
        localOwner.markCloudBacked("seller-1");
        localOwner.setOwnedByCurrentUser(true);
        PostItem remoteOwner = post("cloud-1", "public cloud version");
        remoteOwner.updateListing("Remote title", "public cloud version", "2.000.000 đ", "",
                "Remote area", PostItem.PostType.DO_CU, "", "Remote seller",
                R.drawable.ic_cat_secondhand, Collections.emptyList());
        remoteOwner.setStatus("Đã bán / Đã pass", 0xFF6A707C);
        remoteOwner.setTimeAgo("Vừa cập nhật");
        remoteOwner.markCloudBacked("seller-1");
        remoteOwner.setOwnedByCurrentUser(true);
        PostItem localSample = post("sh_1", "sample");

        List<PostItem> merged = MarketplaceListingRepository.mergeCloudSnapshotWithLocal(
                Arrays.asList(localOwner, localSample), Collections.singletonList(remoteOwner));

        assertEquals(2, merged.size());
        assertSame(localOwner, merged.get(0));
        assertSame(localSample, merged.get(1));
        assertTrue(merged.get(0).isCloudBacked());
        assertEquals("Remote title", localOwner.getTitle());
        assertEquals("public cloud version", localOwner.getDescription());
        assertEquals("2.000.000 đ", localOwner.getPrice());
        assertEquals("Remote area", localOwner.getLocation());
        assertEquals("Đã bán / Đã pass", localOwner.getStatusTag());
        assertEquals("0900000000", localOwner.getContactPhone());
        assertEquals("Remote seller", localOwner.getContactName());
        assertEquals(R.drawable.ic_post_books, localOwner.getImageResId());
        assertEquals(Collections.singletonList("file:///private/photo.jpg"), localOwner.getImageUris());
    }

    @Test
    public void mergeDoesNotExposeLocalPrivateCopyWhenSellerUidDiffers() {
        PostItem localOwner = new PostItem("cloud-2", "Private local title", "Private description", "1.000 đ", "",
                "Local area", "Yesterday", "Còn hàng", 0xFF2E7D32, R.drawable.ic_post_books,
                PostItem.PostType.DO_CU, "0900000000", "Local seller", true,
                Collections.singletonList("file:///private/photo.jpg"), 0.5f);
        localOwner.markCloudBacked("seller-a");
        localOwner.setOwnedByCurrentUser(true);
        PostItem remoteListing = post("cloud-2", "Public description");
        remoteListing.markCloudBacked("seller-b");

        List<PostItem> merged = MarketplaceListingRepository.mergeWithLocal(
                Collections.singletonList(localOwner), Collections.singletonList(remoteListing));

        assertEquals(1, merged.size());
        assertSame(remoteListing, merged.get(0));
        assertEquals("Public description", merged.get(0).getDescription());
        assertTrue(merged.get(0).getContactPhone().isEmpty());
        assertTrue(merged.get(0).getImageUris().isEmpty());
    }

    @Test
    public void localCloudCopyIsVisibleOnlyToItsSeller() {
        PostItem localOwner = post("cloud-3", "Private local copy");
        localOwner.markCloudBacked("seller-a");

        assertTrue(MockDataRepository.isVisibleLocalPost(localOwner, "seller-a"));
        assertFalse(MockDataRepository.isVisibleLocalPost(localOwner, "seller-b"));
        assertFalse(MockDataRepository.isVisibleLocalPost(localOwner, null));
    }

    @Test
    public void sessionOwnershipExcludesGuestSamplesWhenSignedInAndKeepsThemForGuest() {
        PostItem cloudSellerA = post("cloud-own-a", "Cloud post by seller-a");
        cloudSellerA.markCloudBacked("seller-a");
        cloudSellerA.setOwnedByCurrentUser(true);

        PostItem guestOwnedSample = post("sh_1", "Guest local sample");
        guestOwnedSample.setOwnedByCurrentUser(true);

        assertTrue(MockDataRepository.isOwnedBySession(cloudSellerA, "seller-a"));
        assertFalse(MockDataRepository.isOwnedBySession(cloudSellerA, "seller-b"));
        assertFalse(MockDataRepository.isOwnedBySession(guestOwnedSample, "seller-a"));
        assertTrue(MockDataRepository.isOwnedBySession(guestOwnedSample, null));
        assertFalse(MockDataRepository.isOwnedBySession(cloudSellerA, null));
    }

    @Test
    public void mergeDoesNotKeepPrivateLocalCopyWhenRemoteOwnershipIsFalse() {
        PostItem localOwner = new PostItem("cloud-4", "Local title", "Private local description", "1.000 đ", "",
                "Local area", "Yesterday", "Còn hàng", 0xFF2E7D32, R.drawable.ic_post_books,
                PostItem.PostType.DO_CU, "0900000000", "Local seller", true,
                Collections.singletonList("file:///private/photo.jpg"), 0.5f);
        localOwner.markCloudBacked("seller-a");
        localOwner.setOwnedByCurrentUser(true);
        PostItem remoteListing = post("cloud-4", "Public description");
        remoteListing.markCloudBacked("seller-a");
        remoteListing.setOwnedByCurrentUser(false);

        List<PostItem> merged = MarketplaceListingRepository.mergeCloudSnapshotWithLocal(
                Collections.singletonList(localOwner), Collections.singletonList(remoteListing));

        assertSame(remoteListing, merged.get(0));
        assertTrue(merged.get(0).getContactPhone().isEmpty());
        assertTrue(merged.get(0).getImageUris().isEmpty());
    }

    @Test
    public void successfulEmptyCloudSnapshotOmitsClosedAndMissingCloudCopiesWithoutDeletingLocals() {
        PostItem soldLocal = post("cloud-sold", "Saved owner copy of a closed listing");
        soldLocal.markCloudBacked("seller-a");
        soldLocal.setStatus("Đã bán / Đã pass", 0xFF6A707C);
        PostItem missingLocal = post("cloud-missing", "Deleted on another device");
        missingLocal.markCloudBacked("seller-a");
        PostItem sample = post("sample-1", "Local-only sample");
        List<PostItem> stored = new ArrayList<>(Arrays.asList(soldLocal, missingLocal, sample));

        List<PostItem> visible = MarketplaceListingRepository.mergeCloudSnapshotWithLocal(
                stored, Collections.emptyList());

        assertEquals(Collections.singletonList(sample), visible);
        assertEquals(3, stored.size());
        assertSame(soldLocal, stored.get(0));
        assertSame(missingLocal, stored.get(1));
    }

    @Test
    public void offlineOrPartialPageMergeRetainsUnmatchedLocalCloudCopies() {
        PostItem olderLocal = post("older-cloud", "Outside the owner's first query page");
        olderLocal.markCloudBacked("seller-a");

        List<PostItem> offline = MarketplaceListingRepository.mergeWithLocal(
                Collections.singletonList(olderLocal), Collections.emptyList());
        PostItem firstPagePost = post("newer-cloud", "First query page");
        firstPagePost.markCloudBacked("seller-a");
        List<PostItem> partialPage = MarketplaceListingRepository.mergeWithLocal(
                Collections.singletonList(olderLocal), Collections.singletonList(firstPagePost));

        assertEquals(Collections.singletonList(olderLocal), offline);
        assertEquals(Arrays.asList(firstPagePost, olderLocal), partialPage);
    }

    @Test
    public void cloudLocationValidationAcceptsVietnameseBoundaryAndRejectsOversizedDraft() {
        String maximum = "ắ".repeat(MarketplaceListingRepository.MAX_LOCATION_LENGTH);

        assertTrue(MarketplaceListingRepository.isValidLocation(maximum));
        assertTrue(MarketplaceListingRepository.isValidLocation("  Hà Nội  "));
        assertFalse(MarketplaceListingRepository.isValidLocation(maximum + "a"));
        assertFalse(MarketplaceListingRepository.isValidLocation("   "));
        assertFalse(MarketplaceListingRepository.isValidLocation(null));
    }

    @Test
    public void publicDocumentSupportsAllCommunityPillarsAndRejectsServiceCategory() {
        PostItem lost = new PostItem("lost-1", "Rơi ví", "Rơi gần cổng", "Xin cảm ơn và hậu tạ", "",
                "Cầu Giấy", "Vừa xong", "Cần tìm đồ thất lạc", 0xFFEB3030, R.drawable.ic_post_wallet_id,
                PostItem.PostType.THAT_LAC, "0900000000", "Minh");
        Map<String, Object> lostDoc = MarketplaceListingRepository.publicDocument(lost, "uid-1");
        assertEquals("THAT_LAC", lostDoc.get("postType"));
        assertEquals("", lostDoc.get("subStatus"));
        assertEquals(0L, lostDoc.get("priceAmount"));

        PostItem found = new PostItem("found-1", "Nhặt được thẻ", "Giữ giúp bạn", "Miễn phí (0đ)", "",
                "Đống Đa", "Vừa xong", "Nhặt được của rơi", 0xFF2F80ED, R.drawable.ic_post_wallet_found,
                PostItem.PostType.NHAT_DUOC, "0900000000", "An");
        assertEquals("NHAT_DUOC", MarketplaceListingRepository.publicDocument(found, "uid-1").get("postType"));

        PostItem roommate = new PostItem("room-1", "Tìm bạn ở ghép", "Phòng 25m2 sạch đẹp", "1.500.000 đ/tháng", "",
                "Bình Thạnh", "Vừa xong", "Tìm ở ghép", 0xFF2F80ED, R.drawable.ic_post_room_shared,
                PostItem.PostType.NHA_TRO, "0900000000", "Hoa");
        Map<String, Object> roomDoc = MarketplaceListingRepository.publicDocument(roommate, "uid-1");
        assertEquals("NHA_TRO", roomDoc.get("postType"));
        assertEquals("Tìm ở ghép", roomDoc.get("subStatus"));
        assertEquals(1_500_000L, roomDoc.get("priceAmount"));

        PostItem gift = new PostItem("gift-1", "Tặng bàn học", "Còn chắc chắn", "Miễn phí (0đ)", "",
                "Quận 10", "Vừa xong", "Miễn phí 0đ", 0xFFFF6B2C, R.drawable.ic_post_books,
                PostItem.PostType.TANG_DO, "0900000000", "Linh");
        assertEquals("TANG_DO", MarketplaceListingRepository.publicDocument(gift, "uid-1").get("postType"));

        PostItem unsupported = new PostItem("svc-1", "Dịch vụ", "Mô tả", "100.000 đ", "",
                "Hà Nội", "Vừa xong", "Đang mở", 0xFF2E7D32, R.drawable.ic_cat_misc,
                PostItem.PostType.DICH_VU, "0900000000", "Shop");
        assertThrows(IllegalArgumentException.class,
                () -> MarketplaceListingRepository.publicDocument(unsupported, "uid-1"));
    }

    @Test
    public void mergeOwnerCopyUpdatesPlaceholderWhenCloudPillarChanges() {
        PostItem localOwner = new PostItem("switch-1", "Đồ cũ", "Mô tả", "200.000 đ", "",
                "Hà Nội", "Hôm qua", "Còn hàng", 0xFF2E7D32, R.drawable.ic_post_books,
                PostItem.PostType.DO_CU, "0900000000", "Người bán", true,
                Collections.singletonList("file:///private/photo.jpg"), 0.5f);
        localOwner.markCloudBacked("seller-1");
        localOwner.setOwnedByCurrentUser(true);

        PostItem remoteRoom = new PostItem("switch-1", "Phòng tìm ở ghép", "Mô tả phòng", "1.800.000 đ/tháng", "",
                "Cầu Giấy", "Vừa xong", "Tìm ở ghép", 0xFF2F80ED, R.drawable.ic_post_room_shared,
                PostItem.PostType.NHA_TRO, "", "Người bán", true);
        remoteRoom.markCloudBacked("seller-1");

        List<PostItem> merged = MarketplaceListingRepository.mergeCloudSnapshotWithLocal(
                Collections.singletonList(localOwner), Collections.singletonList(remoteRoom));

        assertSame(localOwner, merged.get(0));
        assertEquals(PostItem.PostType.NHA_TRO, localOwner.getPostType());
        assertEquals("Tìm ở ghép", localOwner.getStatusTag());
        assertEquals(R.drawable.ic_post_room_shared, localOwner.getImageResId());
        assertEquals("0900000000", localOwner.getContactPhone());
    }

    @Test
    public void mergeCloudListingsOnlyDropsAllLocalSamplePostsWhilePreservingOwnerPrivatePhone() {
        PostItem localOwner = new PostItem("cloud-only-1", "Local title", "Old desc", "500.000 đ", "",
                "Hà Nội", "Hôm qua", "Còn hàng", 0xFF2E7D32, R.drawable.ic_post_books,
                PostItem.PostType.DO_CU, "0911223344", "Anh Tuấn", true);
        localOwner.markCloudBacked("seller-1");
        localOwner.setOwnedByCurrentUser(true);

        PostItem remoteOwner = new PostItem("cloud-only-1", "Máy ảnh Nikon D7200", "Mô tả mới", "6.500.000 đ", "",
                "Đống Đa, Hà Nội", "Vừa xong", "Còn hàng", 0xFF27AE60, R.drawable.ic_cat_secondhand,
                PostItem.PostType.DO_CU, "", "Anh Tuấn", true);
        remoteOwner.markCloudBacked("seller-1");

        PostItem localMockSample = post("sh_1", "tin mẫu cục bộ");

        List<PostItem> result = MarketplaceListingRepository.mergeCloudListingsOnly(
                Arrays.asList(localOwner, localMockSample),
                Collections.singletonList(remoteOwner));

        assertEquals(1, result.size());
        assertEquals("cloud-only-1", result.get(0).getId());
        assertEquals("0911223344", result.get(0).getContactPhone());
    }

    @Test
    public void publicDocumentSupportsItemExchangeAndGroupMetadata() {
        PostItem swapPost = new PostItem("swap-1", "Giao lưu bàn phím cơ lấy chuột không dây",
                "Bàn phím dùng kỹ, muốn đổi ngang chuột văn phòng êm tay.",
                "Đổi ngang chuột Logitech", "", "Cầu Giấy, Hà Nội", "Vừa xong",
                "Đang mở giao lưu", 0xFF7B61FF, R.drawable.ic_cat_secondhand,
                PostItem.PostType.TRAO_DOI, "0900000000", "Minh Hoàng", true);
        swapPost.setGroupContext("grp_tram_trao_doi", "Trạm Trao Đổi Đồ Cũ");

        Map<String, Object> document = MarketplaceListingRepository.publicDocument(swapPost, "uid-swap");

        assertEquals("TRAO_DOI", document.get("postType"));
        assertEquals("ACTIVE", document.get("status"));
        assertEquals("", document.get("subStatus"));
        assertEquals("grp_tram_trao_doi", document.get("groupId"));
        assertEquals("Trạm Trao Đổi Đồ Cũ", document.get("groupName"));
        assertEquals(0L, document.get("likeCount"));
        assertEquals(0L, document.get("commentCount"));
        assertFalse(document.containsKey("contactPhone"));
    }

    @Test
    public void mergeOwnerCopySyncsGroupAndSocialCountersWithoutRemovingPrivatePhone() {
        PostItem localOwner = new PostItem("social-1", "Ghế gỗ sồi", "Mô tả cũ", "450.000 đ", "",
                "Hà Nội", "Hôm qua", "Còn hàng", 0xFF2E7D32, R.drawable.ic_cat_secondhand,
                PostItem.PostType.DO_CU, "0988776655", "Chị Lan", true);
        localOwner.markCloudBacked("seller-lan");
        localOwner.setOwnedByCurrentUser(true);

        PostItem remote = new PostItem("social-1", "Ghế gỗ sồi nguyên tấm", "Mô tả mới", "450.000 đ", "",
                "Long Biên, Hà Nội", "5 phút trước", "Còn hàng", 0xFF2E7D32, R.drawable.ic_cat_secondhand,
                PostItem.PostType.DO_CU, "", "Chị Lan", true);
        remote.markCloudBacked("seller-lan");
        remote.setGroupContext("grp_giadinh_noithat", "Chợ Đồ Cũ Gia Đình & Nội Thất");
        remote.setLikeCount(7);
        remote.setCommentCount(3);

        List<PostItem> merged = MarketplaceListingRepository.mergeCloudSnapshotWithLocal(
                Collections.singletonList(localOwner), Collections.singletonList(remote));

        assertSame(localOwner, merged.get(0));
        assertEquals("grp_giadinh_noithat", localOwner.getGroupId());
        assertEquals("Chợ Đồ Cũ Gia Đình & Nội Thất", localOwner.getGroupName());
        assertEquals(7, localOwner.getLikeCount());
        assertEquals(3, localOwner.getCommentCount());
        assertEquals("0988776655", localOwner.getContactPhone());
    }

    @Test
    public void mergeFeedForSessionUsesLocalSamplesForOfflineGuestAndStrictCloudOtherwise() {
        PostItem localSample = post("sh_1", "Tin mẫu local cho Khách");
        PostItem foreignCloudCached = post("cloud_stale_1", "Tin cloud cũ");
        foreignCloudCached.markCloudBacked("other-uid");
        PostItem liveCloud = post("cloud_live_1", "Tin cloud trực tuyến");
        liveCloud.markCloudBacked("seller-live");

        List<PostItem> guestOffline = MarketplaceListingRepository.mergeFeedForSession(
                false, Collections.emptyList(), Arrays.asList(localSample, foreignCloudCached), Collections.emptyList());
        assertEquals(1, guestOffline.size());
        assertEquals("sh_1", guestOffline.get(0).getId());

        List<PostItem> guestOnline = MarketplaceListingRepository.mergeFeedForSession(
                false, Collections.emptyList(), Collections.singletonList(localSample), Collections.singletonList(liveCloud));
        assertEquals(1, guestOnline.size());
        assertEquals("cloud_live_1", guestOnline.get(0).getId());

        List<PostItem> signedInEmpty = MarketplaceListingRepository.mergeFeedForSession(
                true, Collections.emptyList(), Collections.singletonList(localSample), Collections.emptyList());
        assertTrue(signedInEmpty.isEmpty());
    }

    @Test
    public void countNewlyAddedListingsAndTopChangeTrackFreshPulls() {
        PostItem postB = post("post_b", "Tin cu B");
        PostItem postC = post("post_c", "Tin cu C");
        PostItem postA = post("post_a", "Tin moi A");
        PostItem postA2 = post("post_a2", "Tin moi A2");

        List<PostItem> before = Arrays.asList(postB, postC);
        List<PostItem> same = Arrays.asList(post("post_b", "Tin B cap nhat"), postC);
        List<PostItem> withOneNew = Arrays.asList(postA, postB, postC);
        List<PostItem> withTwoNew = Arrays.asList(postA2, postA, postB, postC);

        assertEquals(0, MarketplaceListingRepository.countNewlyAddedListings(before, same));
        assertFalse(MarketplaceListingRepository.didTopListingChange(before, same));

        assertEquals(1, MarketplaceListingRepository.countNewlyAddedListings(before, withOneNew));
        assertTrue(MarketplaceListingRepository.didTopListingChange(before, withOneNew));

        assertEquals(2, MarketplaceListingRepository.countNewlyAddedListings(before, withTwoNew));
        assertEquals(2, MarketplaceListingRepository.countNewlyAddedListings(Collections.emptyList(), before));
        assertFalse(MarketplaceListingRepository.didTopListingChange(before, Collections.emptyList()));
    }

    private static PostItem post(String id, String description) {
        return new PostItem(id, "Tin", description, "1.000 đ", "", "Hà Nội", "Vừa xong",
                "Còn hàng", 0xFF2E7D32, R.drawable.ic_cat_secondhand,
                PostItem.PostType.DO_CU, "", "Người bán");
    }

    private static String imagePath(String uid, String listingId, char hashCharacter) {
        return "listing-images/" + uid + "/" + listingId + "/"
                + String.valueOf(hashCharacter).repeat(64) + ".jpg";
    }

    private static ListingPhotoRef cloudinaryPhoto(String listingId, char hashCharacter, long version) {
        return ListingPhotoRef.cloudinary("py4nfxxx", "loopi/loopi-staging/listing-images/seller-1/"
                + listingId + "/" + String.valueOf(hashCharacter).repeat(64), version);
    }
}

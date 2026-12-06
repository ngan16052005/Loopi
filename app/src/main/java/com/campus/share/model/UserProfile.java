package com.campus.share.model;

import java.util.regex.Pattern;

/** Private account contact details. Revision zero represents a new, unsaved profile. */
public final class UserProfile {
    public static final int MAX_NAME_LENGTH = 80;
    public static final int MAX_EMAIL_LENGTH = 254;
    public static final int MAX_PHONE_LENGTH = 32;
    public static final int MAX_ADDRESS_LENGTH = 300;
    public static final int MAX_CITY_LENGTH = 160;
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final String displayName;
    private final String contactEmail;
    private final String phone;
    private final String address;
    private final String city;
    private final long revision;

    public UserProfile(String displayName, String contactEmail, String phone,
                       String address, String city, long revision) {
        this.displayName = trim(displayName);
        this.contactEmail = trim(contactEmail);
        this.phone = trim(phone);
        this.address = trim(address);
        this.city = trim(city);
        this.revision = revision;
    }

    public String getDisplayName() { return displayName; }
    public String getContactEmail() { return contactEmail; }
    public String getPhone() { return phone; }
    public String getAddress() { return address; }
    public String getCity() { return city; }
    public long getRevision() { return revision; }

    /** Validation remains explicit so an incomplete form can be retained as a draft. */
    public String validationError() {
        if (displayName.isEmpty()) return "Vui lòng nhập tên hiển thị.";
        if (displayName.length() > MAX_NAME_LENGTH) return "Tên hiển thị tối đa 80 ký tự.";
        if (contactEmail.length() > MAX_EMAIL_LENGTH
                || (!contactEmail.isEmpty() && !EMAIL.matcher(contactEmail).matches())) {
            return "Email liên hệ chưa hợp lệ (tối đa 254 ký tự).";
        }
        String digits = normalizedPhone();
        if (phone.length() > MAX_PHONE_LENGTH
                || (!phone.isEmpty() && (digits.length() < 9 || digits.length() > 11))) {
            return "Số điện thoại cần từ 9 đến 11 chữ số, hoặc để trống.";
        }
        if (address.length() > MAX_ADDRESS_LENGTH) return "Địa chỉ tối đa 300 ký tự.";
        if (city.length() > MAX_CITY_LENGTH) return "Khu vực tối đa 160 ký tự.";
        if (revision < 0 || revision == Long.MAX_VALUE) return "Phiên bản hồ sơ không hợp lệ. Hãy tải lại hồ sơ.";
        return null;
    }

    public String normalizedPhone() {
        if (phone.isEmpty()) return "";
        int len = phone.length();
        int firstNonDigit = -1;
        for (int i = 0; i < len; i++) {
            char c = phone.charAt(i);
            if (c < '0' || c > '9') {
                firstNonDigit = i;
                break;
            }
        }
        if (firstNonDigit < 0) return phone;
        StringBuilder sb = new StringBuilder(len - 1);
        sb.append(phone, 0, firstNonDigit);
        for (int i = firstNonDigit + 1; i < len; i++) {
            char c = phone.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
        }
        return sb.toString();
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}

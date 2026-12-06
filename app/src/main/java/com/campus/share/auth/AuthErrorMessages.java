package com.campus.share.auth;

/** Stable, localized messages that never expose provider exception text or account existence. */
public final class AuthErrorMessages {
    public enum Operation {
        SIGN_IN,
        REGISTER,
        RESET_PASSWORD,
        VERIFY_EMAIL,
        CHANGE_PASSWORD,
        DELETE_ACCOUNT,
        RELOAD
    }

    public static final String RESET_CONFIRMATION =
            "Nếu email phù hợp với một tài khoản, bạn sẽ nhận được hướng dẫn khôi phục mật khẩu.";

    private AuthErrorMessages() {}

    public static String forCode(String code, Operation operation) {
        if (operation == null) operation = Operation.SIGN_IN;
        if (code == null) code = "";
        switch (code) {
            case "LOOPI_DELETE_NOT_CONFIGURED":
                return "Dịch vụ xóa dữ liệu chưa sẵn sàng. Tài khoản đăng nhập chưa bị xóa. Vui lòng thử lại sau.";
            case "LOOPI_DELETE_SESSION_CHANGED":
                return "Phiên đăng nhập đã thay đổi nên yêu cầu đã dừng. Một phần dữ liệu có thể đã được xóa. Hãy mở lại phần xóa tài khoản đúng tài khoản để tiếp tục.";
            case "LOOPI_DELETE_REAUTH":
                return "Chưa thể xác nhận phiên đăng nhập để tiếp tục. Một phần dữ liệu có thể đã được xóa. Nhập lại mật khẩu hoặc đăng nhập lại rồi tiếp tục xóa.";
            case "LOOPI_DELETE_LIMIT":
                return "Dịch vụ đang giới hạn yêu cầu. Một phần dữ liệu có thể đã được xóa. Hãy đợi một lúc, rồi nhập lại mật khẩu để tiếp tục xóa.";
            case "LOOPI_DELETE_MEDIA_BLOCKED":
                return "Chưa xác định được kết quả một tác vụ ảnh nên chưa thể xác nhận đã dọn hết ảnh. Tài khoản đăng nhập chưa bị xóa nhưng một phần dữ liệu có thể đã được dọn. Vui lòng liên hệ hỗ trợ để kiểm tra trước khi tiếp tục xóa.";
            case "LOOPI_DELETE_AUTH_PENDING":
                return "Dữ liệu đã được dọn nhưng chưa xác nhận xóa tài khoản đăng nhập. Nhập lại mật khẩu để hoàn tất; nếu phiên đã thoát, hãy đăng nhập lại. Dữ liệu đã xóa không thể khôi phục.";
            case "LOOPI_DELETE_RESPONSE":
            case "LOOPI_DELETE_RETRY":
                return "Chưa hoàn tất xóa tài khoản. Một phần dữ liệu có thể đã được xóa và không thể khôi phục. Kiểm tra mạng, rồi nhập lại mật khẩu để tiếp tục từ bước còn lại.";
            case "LOOPI_NOT_CONFIGURED":
                return "Chức năng tài khoản chưa sẵn sàng. Vui lòng thử lại sau.";
            case "LOOPI_SIGN_IN_REQUIRED":
            case "LOOPI_SESSION_CHANGED":
            case "ERROR_REQUIRES_RECENT_LOGIN":
            case "ERROR_USER_TOKEN_EXPIRED":
            case "ERROR_INVALID_USER_TOKEN":
                return "Phiên đăng nhập cần được xác nhận lại. Vui lòng đăng nhập lại.";
            case "ERROR_NETWORK_REQUEST_FAILED":
                return "Không thể kết nối. Kiểm tra mạng rồi thử lại.";
            case "ERROR_TOO_MANY_REQUESTS":
            case "ERROR_QUOTA_EXCEEDED":
                return "Bạn đã thử quá nhiều lần. Vui lòng đợi một lúc rồi thử lại.";
            case "ERROR_INVALID_EMAIL":
                return "Vui lòng nhập email hợp lệ.";
            case "ERROR_WEAK_PASSWORD":
            case "ERROR_PASSWORD_DOES_NOT_MEET_REQUIREMENTS":
                return "Mật khẩu chưa đáp ứng yêu cầu bảo mật. Hãy dùng ít nhất 8 ký tự và thử mật khẩu mạnh hơn.";
            case "LOOPI_PASSWORD_REQUIRED":
                return "Vui lòng nhập mật khẩu.";
            case "LOOPI_PASSWORD_UNCHANGED":
                return "Mật khẩu mới phải khác mật khẩu hiện tại.";
            case "LOOPI_GOOGLE_NOT_CONFIGURED":
                return "Đăng nhập Google chưa được kích hoạt trên cấu hình hiện tại. Vui lòng dùng email hoặc hoàn tất cấu hình OAuth Web Client ID trên Firebase.";
            case "LOOPI_GOOGLE_NO_ACCOUNT":
                return "Thiết bị chưa có tài khoản Google khả dụng. Hãy thêm tài khoản Google trong Cài đặt máy rồi thử lại.";
            case "LOOPI_GOOGLE_FAILED":
                return operation == Operation.DELETE_ACCOUNT
                        ? "Chưa thể xác nhận lại tài khoản Google để xóa. Vui lòng thử lại."
                        : "Chưa thể đăng nhập với Google. Vui lòng thử lại.";
            case "ERROR_OPERATION_NOT_ALLOWED":
            case "ERROR_INVALID_API_KEY":
            case "ERROR_APP_NOT_AUTHORIZED":
                return "Chức năng tài khoản hiện chưa khả dụng. Vui lòng thử lại sau.";
            case "ERROR_USER_NOT_FOUND":
            case "ERROR_WRONG_PASSWORD":
            case "ERROR_INVALID_CREDENTIAL":
            case "ERROR_INVALID_LOGIN_CREDENTIALS":
            case "ERROR_USER_DISABLED":
            case "ERROR_EMAIL_ALREADY_IN_USE":
            case "ERROR_CREDENTIAL_ALREADY_IN_USE":
            case "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL":
                if (operation == Operation.RESET_PASSWORD) return RESET_CONFIRMATION;
                if (operation == Operation.CHANGE_PASSWORD || operation == Operation.DELETE_ACCOUNT) {
                    return "Không thể xác thực lại. Kiểm tra mật khẩu hiện tại hoặc đăng nhập lại.";
                }
                break;
            default:
                break;
        }
        switch (operation) {
            case REGISTER:
                return "Chưa thể tạo tài khoản bằng thông tin này. Vui lòng thử đăng nhập hoặc khôi phục mật khẩu.";
            case RESET_PASSWORD:
                return "Chưa thể xử lý yêu cầu khôi phục mật khẩu. Vui lòng thử lại sau.";
            case VERIFY_EMAIL:
                return "Chưa thể gửi email xác minh. Vui lòng thử lại sau.";
            case CHANGE_PASSWORD:
                return "Chưa thể đổi mật khẩu. Vui lòng thử lại sau.";
            case DELETE_ACCOUNT:
                return "Chưa thể xóa tài khoản. Vui lòng thử lại sau.";
            case RELOAD:
                return "Chưa thể kiểm tra trạng thái tài khoản. Vui lòng thử lại.";
            default:
                return "Không thể đăng nhập bằng thông tin này. Kiểm tra email và mật khẩu hoặc khôi phục mật khẩu.";
        }
    }
}

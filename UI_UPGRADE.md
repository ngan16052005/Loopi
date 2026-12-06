# Hoàn thiện giao diện CampusShare

- Đồng bộ nhận diện xanh nước biển và bộ icon vector nét.
- Thiết kế lại chi tiết tin: ảnh đúng bài đăng, số ảnh thực tế, nội dung rõ ràng, nút liên hệ cố định, lưu và chia sẻ.
- Tìm kiếm không dấu, lọc giá miễn phí chính xác; trạng thái không có kết quả có nút xóa bộ lọc.
- Tự lưu và khôi phục bản nháp đăng tin trên thiết bị, gồm chuyên mục và danh sách ảnh; có thao tác xóa nháp.
- Kiểm tra nhập liệu và đưa người dùng về mục cần sửa.
- Giữ tab, vị trí cuộn và bộ lọc khi chuyển tab; khôi phục tab khi Android tái tạo Activity.
- Bố cục lưới chuyển về một cột trên màn hình hẹp hoặc chữ lớn, tăng vùng chạm và nhãn trợ năng cho các nút chính.
- Bỏ ảnh thay thế không liên quan, thông báo gửi email/báo cáo/ảnh đính kèm giả và nhãn xác minh không có căn cứ.

## Trang chủ và thẻ tin

- Đưa chợ đồ cũ lên trước banner để người dùng thấy tin sớm hơn.
- Thu gọn banner, phân cấp tiêu đề, giá và thông tin phụ; chuyển nhãn trạng thái xuống dưới ảnh.
- Tăng chiều rộng thẻ cuộn ngang khi chữ lớn, giữ lưới thích ứng; tên ứng dụng tự điều chỉnh để không bị tách dòng trên màn hình hẹp.
- Kiểm tra trên máy ảo: chuyển tab, mở chi tiết, cuộn nhóm tin; kiểm tra thêm ở 320dp và chữ 140%.

## Kiểm chứng

- Build qua Android Studio MCP.
- ListingTextTest: 3 kiểm thử, 0 lỗi. Kiểm tra giá có phí kết thúc bằng 0, giá miễn phí và tìm kiếm tiếng Việt.
- Máy ảo: mở chế độ xem thử; tìm kiếm không có kết quả và xóa bộ lọc; lọc miễn phí; mở chi tiết; lưu và bỏ lưu; mở hội thoại; nhập bản nháp và khôi phục khi quay lại; báo lỗi biểu mẫu.
- Kiểm tra màn khám phá và chi tiết ở 320dp, chữ 140%; khôi phục cài đặt máy ảo sau kiểm tra.

## Phạm vi hiện tại

Ứng dụng vẫn là bản trải nghiệm dùng MockDataRepository và dữ liệu lưu trên thiết bị. Chưa tích hợp máy chủ cho xác thực, gửi email, kiểm duyệt, thanh toán hoặc tin nhắn thời gian thực. Các thay đổi này không xác nhận ứng dụng đã đáp ứng toàn bộ tiêu chí phát hành thương mại.

## Màn Khám phá và bộ lọc

- Thu gọn khoảng cách đầu trang; đưa số kết quả ngay phía trên danh sách.
- Thể hiện lựa chọn bằng nhãn và nền xanh; hộp chọn đánh dấu giá trị hiện tại.
- Thêm Đặt lại ngay cả khi có kết quả, xóa riêng từ khóa và nút Tìm trên bàn phím.
- Sắp xếp rõ ràng theo giá tăng/giảm hoặc khoảng cách; giá chưa xác định nằm cuối danh sách khi sắp xếp theo giá.
- Chọn bán kính trực tiếp, không mở thêm bảng tin chiếm chỗ.
- Build thành công. Máy ảo: miễn phí 3 tin; Hà Nội 7 tin; Hà Nội trong 1 km 3 tin; kiểm tra sắp xếp giá, tìm kiếm rỗng và đặt lại. Kiểm tra thêm ở 320dp, chữ 140%; khôi phục cài đặt sau kiểm tra.

## Luồng đăng tin

- Nhóm biểu mẫu thành danh mục, hình ảnh, thông tin tin đăng, giá/khu vực và liên hệ; làm rõ các mục bắt buộc.
- Đổi CTA thành Xem trước bài đăng. Bản xem trước có thao tác Chỉnh sửa và chỉ thêm tin vào dữ liệu cục bộ khi người dùng xác nhận Đăng tin.
- Build thành công. Máy ảo: kiểm tra lỗi trường bắt buộc, xem bản xem trước với dữ liệu thử và đóng bằng Chỉnh sửa; không xác nhận đăng tin.

## Định vị sản phẩm

- Cập nhật thông điệp onboarding và màn bắt đầu để nêu rõ chợ đồ cũ phục vụ mọi người, không giới hạn nhóm sinh viên.

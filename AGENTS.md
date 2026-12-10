# Hướng dẫn Agent cho PeopleBase

## Phạm vi và context

- Xác định mục tiêu, phạm vi và hướng dẫn `AGENTS.md` áp dụng. Tận dụng context đã có. Chỉ mở tài liệu khi thiếu thông tin cần thiết để thực hiện hoặc xác minh task.
- Chỉ đọc source, configuration, caller, kiểm thử và dependency trực tiếp liên quan. Tìm theo tên file hoặc symbol rồi đọc đoạn cần thiết. Xác minh implementation hiện tại trước khi sửa hoặc tạo mới.
- Dùng [yêu cầu nghiệp vụ](docs/requirements/) để xác định hành vi mục tiêu. Dùng source, configuration và kiểm thử để xác định hành vi thực tế. Khi nguồn mâu thuẫn, ghi rõ nguồn, ảnh hưởng và quyết định còn thiếu.
- Giữ phạm vi sản phẩm một công ty, một địa điểm làm việc. Chỉ thay đổi module và hành vi được giao. Tái sử dụng thành phần phù hợp, giữ convention và tránh code, abstraction, dependency hoặc tài liệu dư thừa. Mọi thay đổi kiến trúc, công nghệ, cấu hình hoặc Business Rule phải nằm trong phạm vi được giao.
- Tuân thủ điều kiện phê duyệt trong backlog đối với quyết định, cấu hình và Technical HOLD còn mở. Không tự chọn giá trị để làm luồng chạy được.

## Kiểm thử và bàn giao

- Chọn kiểm thử theo thay đổi thực tế. Đối chiếu diff với phạm vi trước khi bàn giao.
- Báo ngắn gọn phạm vi thay đổi, hành vi đạt được, kiểm thử đã chạy và kết quả, phần skip hoặc chưa xác minh, blocker và công việc còn phụ thuộc. Chỉ kết luận hoàn thành trong phạm vi đã xác minh và dừng ở ranh giới task.

## Git và dữ liệu làm việc

- Kiểm tra Git status trước khi thay đổi, phân biệt thay đổi có sẵn với thay đổi của task.
- Bảo toàn công việc của developer khác, gồm file chưa track và staging. Không tự rollback hàng loạt.
- Không dùng `git clean`, `git reset --hard` hoặc force push.
- Chỉ commit, push hoặc stage khi được yêu cầu. Không tự stage toàn bộ repository.
- Giữ credential, secret, dữ liệu nhạy cảm và build artifact ngoài Git. Dùng cấu hình môi trường theo convention hiện có và che giá trị nhạy cảm khi báo cáo.

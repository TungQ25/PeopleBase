# Hướng dẫn Agent cho PeopleBase

## Phạm vi và context

- Xác định mục tiêu, phạm vi và hướng dẫn `AGENTS.md` áp dụng. Tận dụng context đã có. Chỉ mở tài liệu khi thiếu thông tin cần thiết để thực hiện hoặc xác minh task.
- Chỉ đọc source, configuration, caller, kiểm thử và dependency trực tiếp liên quan. Tìm theo tên file hoặc symbol rồi đọc đoạn cần thiết. Xác minh implementation hiện tại trước khi sửa hoặc tạo mới.
- Dùng [yêu cầu nghiệp vụ](docs/requirements/) để xác định hành vi mục tiêu. Dùng source, configuration và kiểm thử để xác định hành vi thực tế. Khi nguồn mâu thuẫn, ghi rõ nguồn, ảnh hưởng và quyết định còn thiếu.
- Giữ phạm vi sản phẩm một công ty, một địa điểm làm việc. Chỉ triển khai mục tiêu và chức năng thuộc task; được thay đổi các thành phần kỹ thuật cần thiết theo quy tắc tự chủ bên dưới. Tái sử dụng thành phần phù hợp, giữ convention và tránh code, abstraction, dependency hoặc tài liệu dư thừa. Mọi thay đổi kiến trúc, công nghệ, cấu hình hoặc Business Rule phải nằm trong phạm vi được giao.
- Tuân thủ điều kiện phê duyệt trong backlog đối với quyết định, cấu hình và Technical HOLD còn mở. Không tự chọn giá trị để làm luồng chạy được.

## Agent Autonomy & Decision Authority

### Nguyên tắc

Agent được chủ động lựa chọn giải pháp kỹ thuật để hoàn thành mục tiêu và tiêu chí nghiệm thu của task.

Phạm vi task giới hạn mục tiêu và chức năng cần triển khai, không giới hạn cứng danh sách file, API, DTO hoặc thành phần kỹ thuật cần thiết.

### Agent được tự quyết

- Thiết kế, bổ sung và mở rộng API thuộc phạm vi nghiệp vụ đã duyệt.
- Tạo hoặc sửa DTO, service, repository, query, projection, validation và mapper.
- Hoàn thiện technical contract khi đặc tả nghiệp vụ đã đủ rõ.
- Tạo, tái sử dụng và điều chỉnh Frontend components.
- Xử lý loading, empty, error, forbidden, responsive và accessibility.
- Refactor cục bộ cần thiết để bảo đảm tính đúng đắn, khả năng bảo trì và tái sử dụng.
- Bổ sung kiểm thử và sửa regression liên quan trực tiếp.
- Cập nhật tài liệu kỹ thuật tương ứng với implementation.

Không yêu cầu Owner phê duyệt từng quyết định kỹ thuật thông thường.

Ưu tiên convention, architecture và component hiện hành. Không xây dựng lại implementation đang hoạt động đúng.

### Các quyết định cần Owner phê duyệt

- Thay đổi hoặc bổ sung business rules chưa được xác định.
- Thay đổi Permission Matrix, authorization model, data scope hoặc quyền truy cập dữ liệu nhạy cảm.
- Thay đổi lifecycle, workflow hoặc trạng thái nghiệp vụ.
- Thay đổi database schema hoặc migration baseline đã nghiệm thu.
- Breaking changes đối với API contract đang được sử dụng.
- Mở Technical HOLD.
- Mở rộng phạm vi chức năng ngoài task.

### Xử lý thông tin chưa đầy đủ

- Tận dụng context đã có.
- Chỉ đọc thêm tài liệu hoặc source khi cần thông tin để hoàn thành task.
- Nếu nghiệp vụ đã rõ nhưng thiếu implementation hoặc technical contract, Agent chủ động thiết kế và triển khai.
- Nếu phát hiện xung đột nghiệp vụ hoặc thiếu quyết định thuộc thẩm quyền Owner, ghi rõ vấn đề, phương án đề xuất và ảnh hưởng.
- Tiếp tục các phần công việc không bị ảnh hưởng. Không dừng toàn bộ task chỉ vì một hạng mục chưa được chốt.
- Không lặp lại yêu cầu phê duyệt khi chưa có thông tin mới.

### Bảo vệ baseline

- Không làm suy yếu authorization, validation, business invariants hoặc kiểm thử để đạt acceptance.
- Bảo toàn công việc ngoài phạm vi và các thay đổi của developer khác.
- Không stage, commit, push, merge hoặc thay đổi branch nếu chưa được yêu cầu.

### Kiểm thử và báo cáo

- Kiểm thử tương ứng với phạm vi thay đổi và rủi ro.
- Tái sử dụng evidence còn hiệu lực, không chạy lại toàn bộ suite không liên quan.
- Tạo một báo cáo tổng hợp cho task nếu được yêu cầu.
- Ghi nhận các quyết định kỹ thuật quan trọng, discrepancy, blocker, test results và remaining risks.
- Dừng khi đạt mục tiêu và tiêu chí nghiệm thu của task.

## Kiểm thử và bàn giao

- Chọn kiểm thử theo thay đổi thực tế. Đối chiếu diff với phạm vi trước khi bàn giao.
- Báo ngắn gọn phạm vi thay đổi, hành vi đạt được, kiểm thử đã chạy và kết quả, phần skip hoặc chưa xác minh, blocker và công việc còn phụ thuộc. Chỉ kết luận hoàn thành trong phạm vi đã xác minh và dừng ở ranh giới task.

## Git và dữ liệu làm việc

- Kiểm tra Git status trước khi thay đổi, phân biệt thay đổi có sẵn với thay đổi của task.
- Bảo toàn công việc của developer khác, gồm file chưa track và staging. Không tự rollback hàng loạt.
- Không dùng `git clean`, `git reset --hard` hoặc force push.
- Chỉ commit, push hoặc stage khi được yêu cầu. Không tự stage toàn bộ repository.
- Giữ credential, secret, dữ liệu nhạy cảm và build artifact ngoài Git. Dùng cấu hình môi trường theo convention hiện có và che giá trị nhạy cảm khi báo cáo.

# Hướng dẫn Agent cho PeopleBase

## Dự án và nguồn căn cứ

PeopleBase là hệ thống quản lý nhân sự cho một công ty, một địa điểm làm việc. Phạm vi nghiệp vụ gồm Organization, Employee, Auth, Workflow, Lifecycle, Contract, Attendance, Leave, Overtime, KPI và Payroll. Mức độ triển khai từng module phải xác minh từ source và kiểm thử hiện có.

- [backend/](backend/) chứa API Java/Spring, persistence, migration và kiểm thử. Đọc thêm [hướng dẫn Backend](backend/AGENTS.md) khi làm việc ở đây.
- [frontend/](frontend/) chứa ứng dụng React/TypeScript. Đọc thêm [hướng dẫn Frontend](frontend/AGENTS.md) khi làm việc ở đây.
- [docs/requirements/](docs/requirements/) chứa yêu cầu nghiệp vụ V1.1 Hybrid RBAC, S01–S10 và [changelog](docs/requirements/CHANGELOG_V1_1.md).
- [README Database và Backend Contract](docs/database/backend_contract/README.md) là điểm bắt đầu chọn tài liệu module. Baseline Database chính thức là V1–V11.
- [docs/design/](docs/design/) chứa Design System, UI Specification và Figma Export. Chọn tài liệu tương ứng với màn hình hoặc component đang làm.

Yêu cầu nghiệp vụ xác định hành vi cần đạt, tài liệu thiết kế xác định thiết kế mục tiêu, source/configuration và kết quả kiểm thử xác định implementation thực tế. Khi có mâu thuẫn, ghi rõ nguồn, ảnh hưởng và phần cần quyết định. Không tự đổi Business Rule hoặc coi tính năng có trong thiết kế là đã triển khai.

## Quy tắc thực hiện task

1. Đọc task, xác định phạm vi và kiểm tra implementation/caller hiện có trước khi sửa hoặc tạo mới.
2. Ưu tiên tái sử dụng thành phần phù hợp. Giữ convention của module, tránh code, abstraction, dependency hoặc tài liệu dư thừa.
3. Chỉ sửa module và hành vi thuộc task. Không tự đổi kiến trúc, công nghệ, cấu hình hoặc phạm vi nghiệp vụ.
4. Quyết định, cấu hình và Technical HOLD còn mở cần điều kiện được phê duyệt theo backlog. Không tự chọn giá trị để làm luồng chạy được.
5. Kiểm thử theo thay đổi thực tế. Báo rõ kiểm thử đã chạy, kết quả, phần bị skip/chưa xác minh và blocker.
6. Bàn giao ngắn gọn phạm vi thay đổi, hành vi đạt được, bằng chứng kiểm tra và công việc còn phụ thuộc. Chỉ kết luận hoàn thành theo đúng phạm vi đã xác minh.

## Git và dữ liệu làm việc

- Kiểm tra Git status trước khi thay đổi, phân biệt thay đổi có sẵn với thay đổi của task.
- Bảo toàn công việc của developer khác, gồm file chưa track và staging. Không tự rollback hàng loạt.
- Không dùng `git clean`, `git reset --hard` hoặc force push.
- Chỉ commit, push hoặc stage khi được yêu cầu. Không tự stage toàn bộ repository.
- Giữ credential, secret, dữ liệu nhạy cảm và build artifact ngoài Git. Dùng cấu hình môi trường theo convention hiện có và che giá trị nhạy cảm khi báo cáo.

# PeopleBase · Tiến độ dự án

**16/12/2026 · Mốc tích hợp [develop @ 70adc8b](https://github.com/TungQ25/PeopleBase/commit/70adc8b)** · [PR #61](https://github.com/TungQ25/PeopleBase/pull/61) đã merge. `main` ở `cf1382a`. Chưa có PR mở khi kiểm tra.

**Tiếp tục LIFE-03 trên `feature/account-management`.** Đã có phần tra cứu local. Chưa có lệnh áp dụng quyết định nhân sự. Chưa chuyển sang LIFE-04.

## Baseline và quyết định

- Một công ty, một địa điểm, ngoài phạm vi tuyển dụng. Hybrid RBAC V1.1 kết hợp cấp quản lý và vai trò bổ sung. Kiểm tra quyền cùng phạm vi trên một nguồn cấp. Bổ nhiệm và gán vai trò là hai quyết định riêng.
- Java 21, Spring Boot 4.1.0, React 19, TypeScript, Vite 8, Node 24, PostgreSQL 18.4. Flyway V1–V51 từ develop, V52–V57 từ Account Management. Dev1 đã kiểm tra DB mới V57. DB từng chạy V35–V37.3 của feature cần đối chiếu lịch sử trước khi chạy, không tự reset hoặc repair.
- [CI develop #16](https://github.com/TungQ25/PeopleBase/actions/runs/49458322721) đạt **225/225 ca đã chọn** gồm 54 Java unit, 30 integration, 20 API, 103 Frontend, 18 IAM. Docker bỏ qua khi push develop, đạt trên [PR #61](https://github.com/TungQ25/PeopleBase/actions/runs/49457414274). Chưa có bằng chứng triển khai production.

## Giai đoạn, module và Use Case

Mã theo sơ đồ 37 Use Case ngày 28/10/2026. **Đã tích hợp** nghĩa là có mã trên develop trong phạm vi ghi dưới đây. **Một phần** ghi rõ phần thiếu. **Chưa triển khai** xét luồng nghiệp vụ, kể cả khi đã có bảng dữ liệu. Các giai đoạn dưới đây tổng hợp lịch sử, không thay đổi roadmap.

| Giai đoạn · đầu mối | Module và Use Case | Trạng thái tại develop |
|---|---|---|
| Nền tảng · Dev1 | ER-01–10, xác thực E06, tài khoản A01, vai trò và quyền A02 | Đã tích hợp persistence, đăng nhập, đổi mật khẩu, quản lý tài khoản, cấp và vai trò qua PR #5, #6, #8, #10 và #18. |
| Tổ chức · Dev1 | ORG-01–05 H01, EMP-01–04 H02, M03, H11 | Đã tích hợp phòng, nhóm, chức danh, tra cứu theo phạm vi, hồ sơ, nhận việc và API bổ nhiệm. `c7ad657`, `f236b9d`, `b25dcbd`. |
| Hồ sơ cá nhân · Dev1 | E01 | Một phần. Xem và sửa các trường được phép. Chưa xác minh toàn bộ luồng hồ sơ cá nhân. |
| Vòng đời · Dev1 | LIFE-01/02 H12, M06 | Một phần. Tạo nháp, gửi, duyệt, từ chối và hủy đề xuất theo tuyến đã có. Duyệt cuối chưa đổi phân công. `06c3723`, `23fa389`. |
| Hợp đồng · Dev1 | Cá nhân E04, quản lý H03 | Đã có persistence ER-04. Chưa triển khai màn hình hợp đồng cá nhân và quản lý. |
| Vòng đời · Dev1 | Nghỉ việc E09, M07, H13, H14 · tiếp nhận và bàn giao E10 | Tạm ngừng và nghỉ việc đang HOLD. Chưa xác minh thực thi nhiệm vụ E10. |
| Công và phép · Dev2 | Lịch, chấm công E02, M02, H04 · phép E03, E05, M01, H05, H06 | Đã tích hợp lịch, ca, bổ sung và chốt công, đơn, duyệt, ngoại lệ, quỹ phép, nghỉ bù và OT. `ae003c3`, `96d2fa3`, `6b426fb`. |
| Lương · Dev2 | Chính sách H07, bảng lương H08, phiếu lương E07 | Đã tích hợp đầu vào, khóa bản chụp, tính, duyệt độc lập và phát hành phiếu. Có ghi/đảo nguồn OT và đọc nguồn thưởng KPI. `5cf7644`, `21e8aa8`, `5110237`. |
| Quyết toán · Dev1 và Dev2 | H08, đối soát sau duyệt | Một phần. Có đối soát và chuyển chênh lệch sang tài chính. Chưa xác minh đủ thanh toán, điều chỉnh và đóng kỳ. `46722a2`, `ffffcba`. |
| KPI · Dev1, Dev2 nhận nguồn lương | Cá nhân E08, đánh giá M04, kỳ và tiêu chí H09, báo cáo R04 | Có persistence ER-08. Chưa triển khai các màn hình KPI. Chưa xác minh ghi thưởng vào lương. |
| Báo cáo và tác vụ · hai Dev | R01, R02, R03, R06, R07 | Đã có báo cáo lương R03. R01 có công, phép và OT. R02 mở 6/105 widget. R07 có hàng đợi nhân sự. Chưa xác minh báo cáo hồ sơ, hợp đồng và biến động R06. [PR #59](https://github.com/TungQ25/PeopleBase/pull/59), #61. |

## Bàn giao ngoài develop

| Người và nhánh | Mốc có thể lấy mã | Việc tiếp theo |
|---|---|---|
| Dev1 · Nguyễn Quang Tùng (`TungQ25`) · `feature/account-management` | Remote trùng develop. Đã commit local badge README `30cf4bb`. LIFE-03 **chưa commit** gồm 5 file nghiệp vụ và 3 file `tools/employee/life03-*`. | Đối chiếu phần đọc trên V57. Hoàn thiện và kiểm chứng lệnh ghi theo S03 trong phạm vi được phép. |
| Dev2 · Pham Van Huy · các nhánh remote `fix/*` | Đã commit ngoài develop. `fix/my-attendance-layout` → `6bf61cd`, `fix/frontend-navigation` → `1cda306`, `fix/frontend-figma-alignment` → `15818a7`. Nhánh cuối chứa cả 5 commit. | Đối chiếu UI-05, UI-21 và điều hướng với develop trước khi lập PR. Tránh tích hợp lặp. |

## Điều kiện còn thiếu và nợ kỹ thuật

- **LIFE-03** · Owner đã chốt áp dụng thủ công đúng ngày, kiểm quyền `lifecycle.apply` cấp tổ chức và bảo lưu kế hoạch đã duyệt. Cần kiểm chứng giao dịch, chống thực thi lặp, xung đột, rollback và hủy hợp lệ. DB-010/011/012/017/031/033 chưa đủ bằng chứng mở toàn bộ. Scheduler và system actor vẫn HOLD.
- **Kiểm thử** · Dev1 có 80 file local ngoài Git hoặc khác HEAD, đã gồm LIFE-03. Còn thay đổi `FoundationPersistenceTests` và các test, helper, fixture chưa track. Ba lớp H2 từng lỗi trên baseline cũ chưa được xác minh lại. CI chưa bao phủ toàn bộ nghiệm thu trình duyệt và SQL nhiều phiên.
- **Quản trị** · Chờ Owner duyệt bảo vệ nhánh. Develop chưa có ruleset, main bắt buộc PR nhưng chưa bắt buộc review và CI. Cần xác minh trigger PR vào main trước khi đặt check bắt buộc.

## Nhật ký theo ngày

| Ngày | Người hoặc nhánh | Thay đổi và bằng chứng |
|---|---|---|
| 10/12/2026 | Dev1 | Tích hợp persistence và xác thực qua PR #5, #6. |
| 11/12/2026 | Dev1 và Dev2 | Tích hợp quản lý tài khoản và phân lịch qua PR #18, #20. |
| 12/12/2026 | Dev2 | Tích hợp lịch, chấm công và OT qua PR #24, #25, #27. |
| 14/12/2026 | Dev1 | Commit LIFE-01/02, thử một phần tra cứu LIFE-03 trên lab. `23fa389`. |
| 14/12/2026 | Dev2 · `feature/frontend-reports-integration` | Tích hợp các phân hệ công, phép, lương và báo cáo qua PR #59. |
| 15/12/2026 | Dev1 · `chore/cicd-testing` và `feature/account-management` | [PR #60](https://github.com/TungQ25/PeopleBase/pull/60) và #61 vào develop. Chốt V57 và CI #16. |
| 16/12/2026 | Dev1 · `feature/account-management` | Thêm badge `30cf4bb`, đề xuất bảo vệ nhánh và khởi tạo bảng tiến độ. Chưa push. |

**Tra cứu khi cần** · [Quy tắc cập nhật](AGENTS.md#theo-dõi-tiến-độ) · [Workflow](.github/workflows/ci-cd.yml). Thư mục `docs/` không đi kèm bản clone. Nếu có bản tài liệu nội bộ, tra `PeopleBase_UseCase_Tong_Chot_NoRecruitment.puml`, `requirements/CHANGELOG_V1_1.md`, `database/backend_contract/{TWO_DEVELOPER_MODULE_OWNERSHIP,DATABASE_REFACTOR_BACKLOG}.md` và các báo cáo trong `reports/` gồm `develop-integration-report.md`, `LIFE-03_PERSONNEL_CHANGE_APPLICATION_REPORT.md`, `test-backlog-commit-report.md`, `ci-governance-report.md`.

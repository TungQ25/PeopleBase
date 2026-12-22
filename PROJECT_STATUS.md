# PeopleBase · Tiến độ dự án

**22/12/2026 · [PR #74](https://github.com/TungQ25/PeopleBase/pull/74)** đã khôi phục nội dung `main` về `cf1382a`. Mốc đối chiếu `develop` là `523ef42` sau [#72](https://github.com/TungQ25/PeopleBase/pull/72). Development giữ release `3d94fa5` với 92 liên kết IAM đã nghiệm thu. **Operational Go-live HOLD**.

**21/12/2026 · [LIFE-06 Technical Deployment PASS](docs/reports/LIFE-06_INTEGRATION_AND_DEPLOYMENT_REPORT.md)** · [PR #69](https://github.com/TungQ25/PeopleBase/pull/69) đã tích hợp LIFE-04/05 vào `develop` tại [3d94fa5](https://github.com/TungQ25/PeopleBase/commit/3d94fa5d414278465901ac8c70ec6c99ba0c698f). [CI PR](https://github.com/TungQ25/PeopleBase/actions/runs/50748121723) đạt 4/4. [CI develop](https://github.com/TungQ25/PeopleBase/actions/runs/50750930277) đạt 290/290, Docker chỉ chạy trên PR trong hai lượt này. Tại thời điểm triển khai #69, Development V59 có 41 liên kết mặc định.

### Các mốc trước LIFE-06

**18/12/2026 · LIFE-03 đã tích hợp vào `develop` qua [PR #65](https://github.com/TungQ25/PeopleBase/pull/65) tại [0f28ce5](https://github.com/TungQ25/PeopleBase/commit/0f28ce56415a2af69c79548d184822c3ce5924b3).** [CI của PR](https://github.com/TungQ25/PeopleBase/actions/runs/50283380404) đạt 4/4 check. [CI develop](https://github.com/TungQ25/PeopleBase/actions/runs/50289262777) đạt 237/237 ca, khớp từng ca của PR. Docker đạt trên PR và push feature, bỏ qua khi push develop. Chưa triển khai Development.

**18/12/2026 · Mốc trước LIFE-03 [develop @ 0ae9be8](https://github.com/TungQ25/PeopleBase/commit/0ae9be828e8e15a66d8c7c64856072849ea138e5)** · [#62 tài liệu](https://github.com/TungQ25/PeopleBase/pull/62), [#63 Frontend](https://github.com/TungQ25/PeopleBase/pull/63) và [#64 Test Discovery](https://github.com/TungQ25/PeopleBase/pull/64) đã merge đúng đích.

**Test Discovery đã tích hợp trên V57.** [PR #64](https://github.com/TungQ25/PeopleBase/actions/runs/50080573910) đạt 4/4 check. [CI develop](https://github.com/TungQ25/PeopleBase/actions/runs/50081832908) đạt 227/227 ca, gồm 225 ca cũ và 2 ca điều hướng từ #63. Docker bỏ qua khi push develop.

**20/12/2026 · [LIFE-04](docs/reports/LIFE-04_TEMPORARY_INACTIVE_REPORT.md) đã được Owner nghiệm thu local và commit tại `d81f47d` trên `feature/account-management`.** Bản sạch từ `0f28ce5` đạt 242/242 ca mặc định. Đã kiểm tra Chrome, phiên, giao dịch và rủi ro ghi đồng thời. Ba vấn đề phối hợp Dev2 còn mở. Chưa push hoặc có PR LIFE-04. `origin/develop` tại `086e6bb` vẫn V57.

## Baseline và quyết định

- Một công ty, một địa điểm, ngoài phạm vi tuyển dụng. Hybrid RBAC V1.1 kết hợp cấp quản lý và vai trò bổ sung. Kiểm tra quyền cùng phạm vi trên một nguồn cấp. Bổ nhiệm và gán vai trò là hai quyết định riêng.
- Java 21, Spring Boot 4.1.0, React 19, TypeScript, Vite 8, Node 24, PostgreSQL 18.4. Flyway V1–V59 trên develop và Development. Đã xác minh nâng V58 → V59, 214 quyền active, giữ 12 liên kết cấp quản lý và 29 liên kết vai trò. DB từng chạy V35–V37.3 của feature cần đối chiếu lịch sử trước khi chạy, không tự reset hoặc repair.
- [CI develop #16](https://github.com/TungQ25/PeopleBase/actions/runs/49458322721) đạt **225/225 ca đã chọn** gồm 54 Java unit, 30 integration, 20 API, 103 Frontend, 18 IAM. Docker bỏ qua khi push develop, đạt trên [PR #61](https://github.com/TungQ25/PeopleBase/actions/runs/49457414274). Chưa có bằng chứng triển khai production.

## Giai đoạn, module và Use Case

Đã đối chiếu 37/37 mã theo sơ đồ ngày 28/10/2026. Số mã được theo dõi không thể hiện số ca đã nghiệm thu. **Đã tích hợp** nghĩa là có mã trên develop trong phạm vi ghi dưới đây. **Một phần** ghi rõ phần thiếu. **Chưa triển khai** xét luồng nghiệp vụ, kể cả khi đã có bảng dữ liệu. Các giai đoạn dưới đây tổng hợp lịch sử, không thay đổi roadmap.

| Giai đoạn · đầu mối | Module và Use Case | Trạng thái tại develop |
|---|---|---|
| Nền tảng · Dev1 | ER-01–10, xác thực E06, tài khoản A01, vai trò và quyền A02 | Đã tích hợp persistence, đăng nhập, đổi mật khẩu, quản lý tài khoản, cấp và vai trò qua PR #5, #6, #8, #10 và #18. |
| Tổ chức · Dev1 | H01 cơ cấu (ORG-01–05), H02 hồ sơ, M03 tra cứu, H11 nhận việc (EMP-01–04) | Đã tích hợp phòng, nhóm, chức danh, tra cứu theo phạm vi, hồ sơ, nhận việc và API bổ nhiệm. `c7ad657`, `f236b9d`, `b25dcbd`. |
| Hồ sơ cá nhân · Dev1 | E01 | Một phần. Xem và sửa các trường được phép. Chưa xác minh toàn bộ luồng hồ sơ cá nhân. |
| Vòng đời · Dev1 | LIFE-01/02 H12 đề xuất, M06 phê duyệt và LIFE-03 thực thi thủ công | Đã tích hợp tạo nháp, gửi, duyệt, từ chối và hủy theo tuyến. Duyệt cuối giữ APPROVED. LIFE-03 cho phép thực thi thủ công đúng ngày và hủy kế hoạch đủ điều kiện để lập lại. `06c3723`, `23fa389`, #65 `0f28ce5`. |
| Vòng đời · Dev1 | LIFE-04 · Tạm ngừng và trở lại | Đã tích hợp `d81f47d` qua #69, triển khai kỹ thuật V59 cùng LIFE-05. Recovery PC/TI chỉ dành cho SYSTEM_OWNER. |
| Hợp đồng · Dev1 | Cá nhân E04, quản lý H03 | Đã có persistence ER-04. Chưa triển khai màn hình hợp đồng cá nhân và quản lý. |
| Vòng đời · Dev1 | Nghỉ việc E09, M07, H13, H14 · tiếp nhận và bàn giao E10 | [LIFE-05](docs/reports/LIFE-05_RESIGNATION_MANAGEMENT_REPORT.md) đã tích hợp `2da2d40` qua #69, gồm lập đơn, duyệt và thực thi nghỉ việc. Reconciliation chỉ dành cho SYSTEM_OWNER. E10 vẫn chờ contract bàn giao. |
| Công và phép · Dev2 | Công cá nhân E02, giám sát M02, chốt công H04 · đơn E03, quỹ cá nhân E05, duyệt M01, ngoại lệ H05, quản lý quỹ H06 | Đã tích hợp lịch, ca, bổ sung và chốt công, đơn, duyệt, ngoại lệ, quỹ phép, nghỉ bù và OT. `ae003c3`, `96d2fa3`, `6b426fb`. |
| Lương · Dev2 | Chính sách H07, bảng lương H08, phiếu lương E07 | Đã tích hợp đầu vào, khóa bản chụp, tính, duyệt độc lập và phát hành phiếu. Có ghi/đảo nguồn OT và đọc nguồn thưởng KPI. `5cf7644`, `21e8aa8`, `5110237`. |
| Quyết toán · Dev1 và Dev2 | H08, đối soát sau duyệt | Một phần. Có đối soát và chuyển chênh lệch sang tài chính. Chưa xác minh đủ thanh toán, điều chỉnh và đóng kỳ. `46722a2`, `ffffcba`. |
| KPI · Dev1, Dev2 nhận nguồn lương | Cá nhân E08, đánh giá M04, kỳ và tiêu chí H09, báo cáo R04 | Có persistence ER-08. Chưa triển khai các màn hình KPI. Chưa xác minh ghi thưởng vào lương. |
| Báo cáo và tác vụ · hai Dev | R01 tra cứu, R02 Dashboard, R03 lương, R06 biến động, R07 yêu cầu | Đã có báo cáo lương R03. R01 có công và phép. Có thêm báo cáo OT. R02 mở 6/105 widget. R07 có hàng đợi nhân sự. Chưa xác minh báo cáo hồ sơ và hợp đồng (R01) hoặc biến động (R06). [PR #59](https://github.com/TungQ25/PeopleBase/pull/59), #61. |

## Bàn giao ngoài develop

| Người và nhánh | Mốc có thể lấy mã | Việc tiếp theo |
|---|---|---|
| Dev1 · Nguyễn Quang Tùng (`TungQ25`) · `feature/account-management` | Đã triển khai kỹ thuật từ `develop` qua #69. LIFE-05 ở `2da2d40` đã tích hợp. Bản sửa tải Maven Wrapper ở `05d50d4`. | Owner đã nghiệm thu 92 liên kết IAM, công cụ đã tích hợp qua [#71](https://github.com/TungQ25/PeopleBase/pull/71). Chưa cấp vai trò thật. Go-live chờ nhân sự, nhiệm kỳ, phân công và diễn tập vận hành. |
| Dev2 · Pham Van Huy · các nhánh remote `fix/*` | Đã commit ngoài develop. `fix/my-attendance-layout` → `6bf61cd`, `fix/frontend-navigation` → `1cda306`, `fix/frontend-figma-alignment` → `15818a7`. Nhánh cuối chứa cả 5 commit. | Đối chiếu UI-05, UI-21 và điều hướng với develop trước khi lập PR. Tránh tích hợp lặp. |

## Điều kiện còn thiếu và nợ kỹ thuật

- **LIFE-03** · Đã kiểm chứng thực thi thủ công đúng ngày và bảo lưu kế hoạch đã duyệt. Chỉ mở phần Personnel Change của DB-011/031 theo S03. Giữ HOLD cho scheduler, system actor và các luồng ngoài phạm vi. Đã tích hợp qua #65 trên V57.
- **LIFE-04/05** · Đã triển khai phần tạm ngừng, trở lại và nghỉ việc được duyệt. Giữ HOLD cho scheduler, hồi tố, tác động chưa có chính sách và hủy hoặc recovery nghỉ việc đã duyệt. Xem mục 6 báo cáo LIFE-06.
- **Bảo vệ nhánh** · [Protect develop](https://github.com/TungQ25/PeopleBase/rules/29613969) buộc qua PR, giải quyết thảo luận, cập nhật theo nhánh đích và đủ 4 check CI, không cấp ngoại lệ. [Develop review approval](https://github.com/TungQ25/PeopleBase/rules/29811463) đã tắt. Owner và Dev2 có thể tự merge vào develop khi đáp ứng các điều kiện trên. Main giữ nguyên.

### Hạng mục kỹ thuật đang hoãn

| Hạng mục | Hiện trạng và bước cần xác minh trước khi hoàn tất |
|---|---|
| Swagger / OpenAPI | Chưa xác minh tài liệu API sinh từ ứng dụng. Đối chiếu endpoint, xác thực và lỗi với API hiện hành. |
| Postman | [Collection và environment](backend/src/test/postman/) có 50 request về xác thực, tài khoản, tổ chức và nhận việc. Chưa chạy trong CI. Cần kiểm tra trên dữ liệu mẫu và rà phần API còn thiếu. |
| Load Testing | Chưa có kết quả kiểm thử tải được xác minh. Cần thống nhất kịch bản, môi trường riêng và ngưỡng đánh giá. |
| Migration consolidation | Giữ V1–V59. Chỉ gộp sau khi Owner duyệt phương án cho DB mới và DB có lịch sử, kèm đối chiếu schema và dữ liệu. |
| Test backlog | Trên develop, 25 lớp legacy, 15 lab và 3 acceptance vẫn ngoài tập mặc định. Giữ WIP của feature gồm `FoundationPersistenceTests` và fixture riêng. Các lớp Java chưa track chưa phân loại sẽ chặn bước classify trong worktree có WIP. Cần xác minh lại 3 lớp H2 từng lỗi trên baseline cũ. CI chưa bao phủ hết trình duyệt và SQL nhiều phiên. |
| Docker Registry | CI mới build và kiểm tra image. Chưa publish. Cần xác định registry, quyền và cách gắn phiên bản. |
| CD (triển khai tự động) | Chưa triển khai. Cần xác định môi trường, phê duyệt, kiểm tra sau triển khai và cách quay lui. |
| Required checks cho [main](https://github.com/TungQ25/PeopleBase/rules/26017801) | Chưa bật. Trước khi bật phải xác minh PR vào main chạy thành công `Backend unit tests`, `Backend CI`, `Frontend CI` và `Docker images` trên cùng SHA. |

## Nhật ký theo ngày

| Ngày | Người hoặc nhánh | Thay đổi và bằng chứng |
|---|---|---|
| 10/12/2026 | Dev1 | Tích hợp persistence và xác thực qua PR #5, #6. |
| 11/12/2026 | Dev1 và Dev2 | Tích hợp quản lý tài khoản và phân lịch qua PR #18, #20. |
| 12/12/2026 | Dev2 | Tích hợp lịch, chấm công và OT qua PR #24, #25, #27. |
| 14/12/2026 | Dev1 | Commit LIFE-01/02, thử một phần tra cứu LIFE-03 trên lab. `23fa389`. |
| 14/12/2026 | Dev2 · `feature/frontend-reports-integration` | Tích hợp các phân hệ công, phép, lương và báo cáo qua PR #59. |
| 15/12/2026 | Dev1 · `chore/cicd-testing` và `feature/account-management` | [PR #60](https://github.com/TungQ25/PeopleBase/pull/60) và #61 vào develop. Chốt V57 và CI #16. |
| 16/12/2026 | Dev1 · `feature/account-management` | Thêm badge `30cf4bb` và khởi tạo bảng tiến độ cùng quy định cập nhật `17c1cb4`. |
| 16/12/2026 | `develop` và `main` | Owner đã duyệt. Tạo Protect develop và cập nhật Protect main. Đã xác minh quy tắc hiệu lực qua GitHub API. Xem `ci-governance-report.md`. |
| 16/12/2026 | Dev1 · `docs/project-status-ci` | Tập hợp tài liệu để review vào develop, đối chiếu 37 mã và ghi 8 hạng mục kỹ thuật đang hoãn. |
| 17/12/2026 | `chore/ci-test-discovery` | [CI PR #64 tại a943cb3](https://github.com/TungQ25/PeopleBase/actions/runs/50055349668) có đủ ba artifact, khớp 225/225 ca và JaCoCo với local. [CI #64 tại aae78c3](https://github.com/TungQ25/PeopleBase/actions/runs/50055952824) đạt 225/225 và JaCoCo khớp local. Đã thử tự nhận diện, lỗi, skip và nhóm rỗng. Sau #63, SHA cuối `657f0c7` đạt 227/227. |
| 17/12/2026 | `develop` · quản trị GitHub | Tách rồi tắt Develop review approval theo yêu cầu Owner, giữ 4 check bắt buộc. #62, #63 và #64 lần lượt merge vào develop qua `498c482`, `2227560` và `0ae9be8`. |
| 17/12/2026 | Dev1 · `feature/account-management` | [LIFE-03](docs/reports/LIFE-03_PERSONNEL_CHANGE_APPLICATION_REPORT.md) đạt local trên V57. Unit 64/64 gồm 10 ca mới, tích hợp LIFE-03 2/2, API và Chrome, hồi quy LIFE-01/02 và EMP-02/03. Đã commit `7b9b559`. [LIFE-04](docs/reports/LIFE-04_TEMPORARY_INACTIVE_REPORT.md) có V58, 4 unit mới, 3 ca đọc, 6 ca ghi PostgreSQL, API, Chrome và rollback. Chờ review, commit và CI riêng. |
| 18/12/2026 | `feature/account-management` | Đồng bộ #64 qua `de03de6`, commit tag `779daad` và mở [PR #65](https://github.com/TungQ25/PeopleBase/pull/65). [PR](https://github.com/TungQ25/PeopleBase/actions/runs/50283380404) và [push](https://github.com/TungQ25/PeopleBase/actions/runs/50283312390) đạt 4/4 check, giữ 227 ca cũ và tự nhận thêm 10 unit LIFE-03. Đã kiểm tra JaCoCo và Docker. Merge #65 tại [0f28ce5](https://github.com/TungQ25/PeopleBase/commit/0f28ce56415a2af69c79548d184822c3ce5924b3). [CI develop](https://github.com/TungQ25/PeopleBase/actions/runs/50289262777) đạt 237/237. Fast-forward feature local, 105 tệp WIP khớp trước khi cập nhật tiến độ. Acceptance giữ guard lab. WIP ngoài PR, classify trên worktree chính vẫn dừng ở AccountActivationIntegrationTests chưa có tag. [LIFE-04](docs/reports/LIFE-04_TEMPORARY_INACTIVE_REPORT.md) kiểm 32 tệp WIP, gắn 3 tag và cập nhật MigrationBaseline cho V58. Local 237 + 5 ca, Docker đạt, migration 205/41, đọc/ghi 3/3 và 6/6, Java LIFE-03 2/2, Chrome và 20 tình huống chờ khóa hai chiều. Đã tái hiện 40P01 khi đảo thứ tự khóa và rủi ro ghi nguồn cũ qua SQL. Chờ Owner và Dev2, giữ HOLD và backlog. |
| 20/12/2026 | Dev1 · `feature/account-management` | Owner nghiệm thu LIFE-04, commit `d81f47d` đúng 33 tệp, giữ backlog ngoài commit. Fetch `origin/develop` đến `086e6bb`. [LIFE-05](docs/reports/LIFE-05_RESIGNATION_MANAGEMENT_REPORT.md) thử phần đọc trên bản sao riêng V58, 243/243 ca mặc định gồm 242 ca cũ và 1 ca điều hướng mới. Đã đưa DTO, truy vấn và test vào workspace, chưa mở API. Đọc PostgreSQL LIFE-05 đạt 10/10 và LIFE-04 đạt 3/3. Chờ quyết định Owner, chưa mở writer hay V59. |
| 21/12/2026 | Dev1 · `integration/life-06-pr` → `develop` | [LIFE-06](docs/reports/LIFE-06_INTEGRATION_AND_DEPLOYMENT_REPORT.md) · #69 merge `3d94fa5`, CI develop 290/290. Đã thử restore V58 cô lập, nâng Development V59 và kiểm tra 15/15 màn hình với SYSTEM_OWNER. Patch IAM riêng đã thử offline, chưa áp dụng. Chưa go-live nghiệp vụ. |
| 22/12/2026 | Dev1 · `feature/account-management` | PR #73 unit job `157472973048` failed before Maven/tests: cold wrapper cache, a `wget` failure fetching Maven 3.9.16 from Maven Central. Same SHA `e84e42b` passed the push unit job with wrapper cache restored. Added bounded retries for transient wrapper downloads; shell syntax passed and local Backend unit tests passed 68/68 on Java 21. |
| 22/12/2026 | `integration/73-account-management-develop` | [#74](https://github.com/TungQ25/PeopleBase/pull/74) hoàn tác #73 trên `main` tại `23cc25e`, cây Git khớp `cf1382a`, không có workflow. Khi phát hành, cần đối chiếu lại các thay đổi đã hoàn tác. Giữ My Tasks theo [#70](https://github.com/TungQ25/PeopleBase/pull/70) trên `develop` và đưa bản sửa Maven Wrapper từ `05d50d4` vào nhánh tích hợp. |

**Tra cứu khi cần** · [Quy tắc cập nhật](AGENTS.md#theo-dõi-tiến-độ) · [Workflow](.github/workflows/ci-cd.yml). Thư mục `docs/` không đi kèm bản clone. Nếu có bản tài liệu nội bộ, tra `PeopleBase_UseCase_Tong_Chot_NoRecruitment.puml`, `requirements/CHANGELOG_V1_1.md`, `database/backend_contract/{TWO_DEVELOPER_MODULE_OWNERSHIP,DATABASE_REFACTOR_BACKLOG}.md` và các báo cáo trong `reports/` gồm `develop-integration-report.md`, `LIFE-03_PERSONNEL_CHANGE_APPLICATION_REPORT.md`, `test-backlog-commit-report.md`, `ci-governance-report.md`.

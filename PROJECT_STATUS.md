# PeopleBase · Tiến độ dự án

> Mốc báo cáo: 30/12/2026. Trạng thái dưới đây theo bằng chứng đã ghi nhận, không phải kết quả fetch hoặc kiểm tra Git mới. Báo cáo trong `docs/` là tài liệu nội bộ, không bắt buộc có trong bản clone. Mã giai đoạn dùng để theo dõi, không đưa vào commit message. Owner giữ mã CTR-01–10, EMP-05, KPI-01–04, FIN-01 và GIT-01; Module/Use Case ghi riêng. Không đổi lịch sử commit.

## 1. Hiện trạng và baseline

- **Dev1:** FIN-01 (H08/UI-32) Owner đã nghiệm thu LOCAL PASS độc lập và commit `d4253d1d5e0bcb99472f1aa43f7594f71cae3496`, tree `f6dc266e93c2ab4fd9e8537202b69c8eb3659ad5`, đúng54tệp V74, 435/435 automated PASS (147 unit, 25 PG, 2 migration, 15 API, 220 frontend, 26 IAM), build/lint và 12 Chrome UI contract scenarios 1440/390. Manifest `e376234792428a16c65f0b20b5bd1f6360731ded505288642a78eb1c47cbdb31`. Đã commit local; chưa tích hợp develop/Dev2 hoặc production-ready.
- **Dev2:** chưa có cập nhật mới trong bản trạng thái này; giữ các mốc tích hợp và nhánh đã ghi nhận bên dưới.
- **Develop:** mốc IAM #71 `50066f6`, CI 312/312; cached `da5d34a` V59 được dùng trong kiểm kê 26/12, không fetch. Không coi đây là HEAD remote hiện tại.
- **Development:** release `3d94fa5`, V59, IAM 92 liên kết; Operational Go-live HOLD. Chưa có bằng chứng production.
- **Tiếp theo (đề xuất, chờ Owner giao):** hoàn tất GIT-01 trên baseline Dev1 V74; Lifecycle Tasks chưa được giao. Không tự push/merge/deploy.

### Nền tảng
- Một công ty, một địa điểm, ngoài phạm vi tuyển dụng. Hybrid RBAC V1.1 kết hợp cấp quản lý và vai trò bổ sung. Kiểm tra quyền cùng phạm vi trên một nguồn cấp. Bổ nhiệm và gán vai trò là hai quyết định riêng.
- Java 21, Spring Boot 4.1.0, React 19, TypeScript, Vite 8, Node 24, PostgreSQL 18.4. Flyway V1–V59 trên develop và Development. Đã xác minh nâng V58 → V59, 214 quyền active, 12 liên kết cấp quản lý và 29 liên kết vai trò tại mốc migration. Cấu hình IAM tiếp theo qua API đạt 46 + 46 trên Development. DB từng chạy V35–V37.3 của feature cần đối chiếu lịch sử trước khi chạy, không tự reset hoặc repair.
- [CI develop #16](https://github.com/TungQ25/PeopleBase/actions/runs/49458322721) đạt **225/225 ca đã chọn** gồm 54 Java unit, 30 integration, 20 API, 103 Frontend, 18 IAM. Docker bỏ qua khi push develop, đạt trên [PR #61](https://github.com/TungQ25/PeopleBase/actions/runs/49457414274). Chưa có bằng chứng triển khai production.

## 2. Tiến độ nghiệp vụ

Trạng thái local, commit, tích hợp develop, CI và triển khai là các mốc riêng. Số ca PASS chỉ áp dụng cho candidate tương ứng, không cộng dồn. 37/37 mã Use Case đã được đối chiếu theo sơ đồ 28/10/2026, không đồng nghĩa nghiệm thu toàn bộ.

### Phạm vi đã tích hợp và phần còn thiếu

| Giai đoạn · đầu mối | Module và Use Case | Trạng thái tại develop |
|---|---|---|
| Nền tảng · Dev1 | ER-01–10, xác thực E06, tài khoản A01, vai trò và quyền A02 | Đã tích hợp persistence, đăng nhập, đổi mật khẩu, quản lý tài khoản, cấp và vai trò qua PR #5, #6, #8, #10 và #18. |
| Tổ chức · Dev1 | H01 cơ cấu (ORG-01–05), H02 hồ sơ, M03 tra cứu, H11 nhận việc (EMP-01–04) | Đã tích hợp phòng, nhóm, chức danh, tra cứu theo phạm vi, hồ sơ, nhận việc và API bổ nhiệm. `c7ad657`, `f236b9d`, `b25dcbd`. |
| Hồ sơ cá nhân · Dev1 | E01 | [Owner nghiệm thu LOCAL PASS độc lập](docs/reports/E01_MY_PROFILE_REPORT.md),28/12; commit `8fabd3f`,9tệp/manifest đã duyệt, tái sử dụng382/382. UI04 ba tab/modal, SELF contact/version/session và reporting reader hiện có. Avatar binary, financial/legal SELF và reporting ngoại lệ chưa mở. Chưa push/tích hợp develop/deploy. |
| Vòng đời · Dev1 | LIFE-01/02 H12 đề xuất, M06 phê duyệt và LIFE-03 thực thi thủ công | Đã tích hợp tạo nháp, gửi, duyệt, từ chối và hủy theo tuyến. Duyệt cuối giữ APPROVED. LIFE-03 cho phép thực thi thủ công đúng ngày và hủy kế hoạch đủ điều kiện để lập lại. `06c3723`, `23fa389`, #65 `0f28ce5`. |
| Vòng đời · Dev1 | LIFE-04 · Tạm ngừng và trở lại | Đã tích hợp `d81f47d` qua #69, triển khai kỹ thuật V59 cùng LIFE-05. Recovery PC/TI chỉ dành cho SYSTEM_OWNER. |
| Hợp đồng · Dev1 | Cá nhân E04, quản lý H03 | ER-04 có persistence trên develop. H03/E04 và các mốc Draft/Renewal/Finalize/Return/Cancel/Termination/Activation/History đã commit local. Expiration V65 E `464ff1f`, Documents V66 D `13dee49` và [M hợp nhất `620ef73`](docs/reports/M04_INDEPENDENT_CLOSEOUT_2026-12-26.md) đã được Owner nghiệm thu; feature local fast-forward tới M, evidence363/363. Kết thúc phạm vi M04 độc lập local, chưa tích hợp develop hoặc production. M09/storage/scanner production, scheduler và các HOLD còn giữ nguyên. |
| Vòng đời · Dev1 | Nghỉ việc E09, M07, H13, H14 · tiếp nhận và bàn giao E10 | [LIFE-05](docs/reports/LIFE-05_RESIGNATION_MANAGEMENT_REPORT.md) đã tích hợp `2da2d40` qua #69, gồm lập đơn, duyệt và thực thi nghỉ việc. Reconciliation chỉ dành cho SYSTEM_OWNER. E10 có Entity/enum nhưng chưa có writer/API/UI nhiệm vụ tiếp nhận/bàn giao; cần contract authority/transition/evidence, không nhầm với inbox phê duyệt đã có. Xem [kiểm kê](docs/reports/DEV1_BUSINESS_SCOPE_INVENTORY_2026-12-26.md). |
| Công và phép · Dev2 | Công cá nhân E02, giám sát M02, chốt công H04 · đơn E03, quỹ cá nhân E05, duyệt M01, ngoại lệ H05, quản lý quỹ H06 | Đã tích hợp lịch, ca, bổ sung và chốt công, đơn, duyệt, ngoại lệ, quỹ phép, nghỉ bù và OT. `ae003c3`, `96d2fa3`, `6b426fb`. |
| Lương · Dev2 | Chính sách H07, bảng lương H08, phiếu lương E07 | Đã tích hợp đầu vào, khóa bản chụp, tính, duyệt độc lập và phát hành phiếu. Có ghi/đảo nguồn OT và đọc nguồn thưởng KPI. `5cf7644`, `21e8aa8`, `5110237`. |
| Quyết toán · Dev1 và Dev2 | H08, đối soát sau duyệt | Develop vẫn một phần. Dev1 local candidate Finance54tệp V74 đạt435/435 automated +12UI contract scenarios, Owner đã nghiệm thu/commit `d4253d1`; Command/API/UI32 và native rollback/concurrency đã kiểm độc lập. Canonical source/corrected refs/atomic ACK Dev2 và Storage/Security/Secure Delivery production còn chờ tích hợp/kiểm thử chung. Giữ Close/Posting và mọi HOLD; đã commit local, chưa tích hợp Finance. [Báo cáo](docs/reports/PAYROLL_FINANCE_UI32_REPORT.md). |
| KPI · Dev1, Dev2 nhận nguồn lương | Cá nhân E08, đánh giá M04, kỳ và tiêu chí H09, báo cáo R04 | Foundation `dea0a7c`/477, Assignment/Progress `456abc5`/529, Review/Scoring/Approval/E08 `34d707d`/601 và Bonus/UI30 `a86c783`/640 đã được Owner nghiệm thu/commit độc lập; chưa tích hợp develop. Bonus28tệp V72–V73/manifest ca089f…1e024 đúng nghiệm thu, không default grant. Production Review/Payout proof chưa tích hợp, runtime fail-closed; không sửa Dev2/Payroll/comparator hoặc mở HOLD. [Báo cáo](docs/reports/KPI_BONUS_UI30_REPORT.md). |
| Báo cáo và tác vụ · hai Dev | R01 tra cứu, R02 Dashboard, R03 lương, R04 KPI, R06 biến động, R07 yêu cầu | R03 có Summary/Breakdown, R01 có công/phép và thêm OT; giữ code Dev2. R02 có14/105 binding tĩnh theo source, chưa nghiệm thu toàn bộ runtime. R07 có Personnel + công/phép/OT inbox, chưa có E10 task execution/KPI sources. Chưa có report riêng headcount/contracts/workforce movement/KPI/Payments/Adjustments; không nhầm directory/lookup với báo cáo lịch sử. [Kiểm kê và thứ tự đề xuất](docs/reports/DEV1_BUSINESS_SCOPE_INVENTORY_2026-12-26.md). |

### Các giai đoạn Dev1 ngoài develop (mã Owner đã chốt)

| Mã | Phạm vi | Commit / migration | Evidence local | Trạng thái |
|---|---|---|---|---|
| CTR-01 | H03 Lookup / E04 My Contracts | `2daad41`, `c1c5b55` | 246/255 PASS | Committed |
| CTR-02 | Draft / Renewal | `ec18d08`, `e775bf9` / V60 | 265/276 PASS | Committed |
| CTR-03 | Finalization | `3ccdb1a` / V61 | 85 backend + 202 Node PASS | Committed |
| CTR-04 | Return / Cancel | `9b4b534` / V62 | 298 PASS | Committed |
| CTR-05 | Termination | `a60b6c8` / V63 | 307 PASS | Committed |
| CTR-06 | Activation | `a89efa1` / V64 | 320 PASS | Committed |
| CTR-07 | Event History | `1ad6b1b` / V64 | 333 PASS | Committed |
| CTR-08 | Expiration | `464ff1f` / V65 | 344 PASS | Committed |
| CTR-09 | Documents | `13dee49` / V66 | 344 PASS | Committed |
| CTR-10 | Contract Integration | `620ef73` / V66 | 363 PASS | Local merge accepted |
| EMP-05 | E01 My Profile | `8fabd3f` / V66 | 382 PASS | Committed |
| KPI-01 | Foundation UI28 | `dea0a7c` / V67 | 477 PASS | Committed |
| KPI-02 | Assignment/Progress/Cancel UI29 | `456abc5` / V68 | 529 PASS | Committed |
| KPI-03 | Review/Scoring/Approval E08 | `34d707d` / V69–71 | 601 PASS | Committed |
| KPI-04 | Bonus UI30 | `a86c783` / V72–73 | 640 PASS | Committed |
| FIN-01 | Finance H08/UI32 | `d4253d1` / V74 | 435 PASS + 12 UI scenarios | Owner accepted, committed local |
| GIT-01 | Git / Dev1 Baseline Consolidation | Baseline `d4253d1`; Foundation test delta kiểm riêng | PASS1/1 PostgreSQL, classify PASS; archives/bundle verified | Main ở `feature/dev1-baseline`;17worktree lịch sử đã đóng bình thường, không merge develop/Dev2 |

Các commit trên được ghi nhận local; không suy ra đã tích hợp develop. Remote Contract từng được xác minh tại `3ccdb1a` ngày 22/12; chưa có bằng chứng push mới hơn.

## 3. Quyết định và dependency dùng chung

| Hạng mục | Quyết định / phạm vi đã ghi nhận | Còn thiếu |
|---|---|---|
| Contract | Manual Activate/Expire, giữ chronology, end date và chain; History ghép reason theo event ID. Documents H03 có quyền upload/download riêng ORGANIZATION, không SELF; file optional khi finalize. | M09 expiration proof/version lineage/locking; frozen Payroll fail-closed; production storage/scanner. |
| E01 | SELF contact/version/session; avatar metadata, không mở binary hoặc financial/legal SELF. | Storage/privacy và reporting ngoại lệ. |
| KPI | Foundation V67 ba quyền config; V68 Assignment/Progress và Cancel; V69–71 Review/Scoring/Approval, protected và SELF locked summary; V72–73 Bonus policy/proposal/decision. Không default grants. | Production Review/System Evidence, Payroll Payout Proof; correction/reversal Bonus đã approved; kiểm thử chung Dev2. |
| Finance | SoD, DB-062, Reject DRAFT stale, V74 đã duyệt. Command/API/UI32 và native ACK/audit rollback/concurrency kiểm độc lập. Không default grant/binding/scope change/SELF. | Canonical source, corrected refs, atomic ACK Dev2; Storage/Security/Delivery và operational proof. Runtime thiếu proof fail-closed. |
| E10 | Persistence có sẵn; inbox phê duyệt không phải task execution. | Authority transition/evidence, writer/API/UI. |
| Reports | R02 có 14/105 binding tĩnh; R03 và báo cáo công/phép/OT đã có phần Dev2. | Runtime verification, headcount/contracts/workforce movement/KPI/Payments/Adjustments. |

Authority/API chi tiết phải có nguồn dùng chung được version hóa trước tích hợp. Báo cáo local chỉ là tham chiếu tùy chọn, không thay thế authority hoặc source/test.

## 4. Bàn giao nhánh và worktree

| Nhánh / Owner | Mốc xác minh local | Trạng thái / việc tiếp theo |
|---|---|---|
| Dev1 `feature/dev1-baseline` | Workspace chính trên accepted Dev1 `d4253d1` V74, thêm Foundation test delta đã PASS1/1 | Baseline Dev1 đã về main workspace; chưa tích hợp develop/Dev2. Xem Git HEAD để lấy commit test/status mới nhất. |
| Dev1 `feature/contract-management` | Giữ ref `d4253d1`, tree `f6dc266e93c2ab4fd9e8537202b69c8eb3659ad5` | Accepted Finance baseline; linked worktree cũ đã đóng. |
| Dev1 `feature/database-refactor`, `feature/account-management` | Giữ refs `e84e42b`; không đổi lịch sử | 77WIP đã archive/restore-check. e84 khác integrated LIFE-05 `2da2d40` duy nhất PROJECT_STATUS, không cherry-pick lại nghiệp vụ. |
| Dev1 Contract Documents / Integration | Giữ refs `13dee49`, `620ef73`, ancestry nằm trong d425 | Hai worktree đã đóng bằng Git remove thường sau backup/evidence checks. |
| Dev2 `integration/life-06` worktree cũ | HEAD `2da2d40`,239WIP:214duplicate/22khác baseline/3deleted | Owner cho archive toàn bộ rồi đóng; raw WIP/patch giữ nguyên, không port hoặc commit các thay đổi Dev2. |
| CI/docs và các worktree Dev1 lịch sử | Tổng17linked worktree đã đóng; registry chỉ còn workspace chính | Giữ branch refs, archive detached HEAD riêng nếu chưa là tổ tiên baseline; không force-remove. Các worktree sạch CI đã kiểm không có runner/job cục bộ. |
| Dev2 Pham Van Huy | Cached refs `fix/my-attendance-layout@6bf61cd`, `fix/frontend-navigation@1cda306`, `fix/frontend-figma-alignment@15818a7` | Giữ các mốc trước, chưa fetch/xác nhận remote mới; Owner/Dev2 tiếp tục review nghiệp vụ/UI theo phạm vi riêng. |

### GIT-01 · Source/WIP, archive và khả năng phục hồi

- Đã giữ accepted Finance d425 V74 nguyên ancestry; main dùng nhánh mới, không reset/rebase các commit cũ. Cached develop da5d34a phân kỳ41/18 với d425; không merge develop hoặc lấy thay source Dev2. Shared migrationsV1–59 cùng blob; Dev1 có V60–74, không đổi checksum/slot/HOLD.
- 77WIP trước chuyển:1PROJECT_STATUS/4IAMduplicate/33Java-test-helper/9SQLfixtures/23SQLacceptance/5browser-lab/2ORGtools. Đã extract đủ77tệp và đối chiếu SHA trước chuyển;4IAM không recommit. Chỉ port Foundation delta23dòng về future-assignment overlap/adjacent boundary; PostgreSQL CI riêng PASS1/1, không chạy lại suite lịch sử.
- 32Java-test/helper còn lại trùng snapshot backup86b4e2e sau bỏ annotationTag, nhưng chưa chứng minh phù hợp V74; giữ trong Git backup ref và archive, không bulk commit/quarantine hoặc nhận là đã phục hồi CI. 32SQL và7browser/fixture tools giữ với manifest để phục hồi; đây là lab lịch sử, không migrations hoặc acceptance mới. Việc nâng cấp bộ legacy không thuộc ưu tiên dọn worktree Owner vừa chốt, chưa làm mất source hoặc test nào.
- Archive local ngoài Git: `.tmp/git01-archives/<worktree>/verified.json`, `files.zip`, `status.raw`, `tracked.patch`, `staged.patch`, `index.raw`, `raw-preserved/`; main77 ở `main-77/`, gồm `restore-check/` và `untracked-preserved/`. `all-refs.bundle` bảo toàn lịch sử trước chuyển. Archive nguồn đọc lại theo SHA; không coi file zip đã tạo là đủ nếu chưa có verified receipt.
- Phục hồi: tạo worktree mới ở HEAD ghi trong verified.json và kiểm SHA của zip. Chọn một cách: overlay files.zip/raw-preserved rồi áp danh sách deleted từ status.raw; HOẶC từ HEAD sạch áp tracked/staged patch và chỉ lấy untracked từ zip. Không áp patch lần nữa sau overlay cùng tệp. Đối chiếu manifest/status sau phục hồi. Không chép index.raw sang worktree khác; index.raw chỉ giữ forensic. Không restore đè main đang phát triển.
- Sáu cluster PG lịch sử được pg_controldata xác nhận shut down và không postmaster.pid; dữ liệu gốc được chuyển nguyên vào raw-preserved, có cả zip/hash. Không xóa dữ liệu PG, không khởi động hoặc ghi DB. Giá trị/retention của dữ liệu chưa được suy từ tên fixture; Owner quyết định riêng khi muốn bỏ archive/raw PG. Cache target/dist tái tạo được dọn riêng, không theo symlink hoặc đụng PG_VERSION.
- docs tiếp tục ngoài Git, .gitignore không đổi. Archive/source/evidence local cần bàn giao qua kênh nội bộ được phép; không publish raw DB, secrets, token hoặc browser profile. Không triển khai Lifecycle Tasks, scheduler, production Storage/scanner/delivery hoặc mở HOLD.

### Handoff nghiệp vụ đủ dùng khi không có reports local

- Finance runtime `/api/payroll-finance` có Instruction/Attempt/Retry/Reversal, explicit Reconciliation/Outstanding, Handover/Adjustment quote/draft/submit/approve/reject, Close readiness/exception và secure delivery/receipt. ID/money là chuỗi; strict commands bind version/key/reason/actor/route/target. Chỉ reconciled SUCCESS giảm nợ, không fake zero-net payment, overpay, bank transfer, sửa approved Run/Payslip hoặc original_due_date.
- V74 thêm payroll.view_payment/reconcile_payment/reverse_payment/view_adjustment/approve_adjustment/create_close_exception/approve_close_exception/deliver_payslip/close_period. Tám quyền đầu TEAM/DEPARTMENT/ORGANIZATION; Close chỉ ORGANIZATION. Không default grants/bindings/scope change/SELF hoặc hardcoded Role. Legacy payroll.pay/adjust/publish/view_payslip tái dùng theo action. Protected đọc/ghi cần quyền bổ sung tương ứng, cùng target; mỗi permission phải có một Role grant phủ cả source/current/target dates.
- SoD: actor không ghi phiếu của mình/SYSOWNER không vận hành; maker/editor khác approver, reconciler/reversal recorder khác original SUCCESS recorder. DB062 pin approved organization settings timezone/revision/version + Clock + SET LOCAL; Reject DRAFT stale giữ quyền/scope/Protected/SoD/version/Reason/audit, không cần fresh source chỉ để Reject. Submit/Approve vẫn exact signed quote/source/policy.
- Dev2 cần canonical Selected/Close/calculation adapter, corrected native reference allocation và delegated atomic ACK existing V51 receipt/links trong cùng transaction; Owner lock trước multi-period/subject/source locks. Dev1 chưa sửa Core/Calculation/Snapshot/Capture/Posting/comparator hoặc source Dev2. Storage/Security cần independently verified evidence/custody/correlation/recipient/artifact/expiry/enlisted lease và operational permit riêng; thiếu/đa provider503. Close/Posting giữ absolute HOLD, không coi business-ready là operational permit.
- Evidence Finance435/435/build/lint/12Chrome contract scenarios chỉ cho tree accepted; UI là isolated synthetic contract lab, không E2E production hoặc kiểm thử chung Dev2. Foundation1/1 là delta riêng, không cộng thành suite Finance436. Các evidence M04/E01/KPI giữ đúng mốc ở bảng giai đoạn.
- Authority/API/integration cần chia sẻ có version/hash: S01/S03/S08/S09/S10 V1.1; module ownership/DB baseline/backlog/HOLD checklist; M04 Contract/Lifecycle/Documents/Transitions/Integration authority và API + M04–M09/storage contracts; E01 authority; KPI Foundation/Assignment/Review/Bonus authority + M08 API/evidence/payout contracts; Finance authority + M09 API + Finance integration canonical/ACK/locking/security. Chưa đưa docs vào Git; reports chỉ bổ sung bằng chứng, không phải điều kiện để hiểu baseline và gate.

## 5. HOLD và nợ kỹ thuật

- Giữ CONTRACT-FINALIZATION, CONTRACT-LEGACY-CUTOVER, Operational Go-live, payroll_close_operational_hold, payroll_adjustment_posting_hold, scheduler/system actor và các HOLD hiện hành.
- **LIFE-03** · Đã kiểm chứng thực thi thủ công đúng ngày và bảo lưu kế hoạch đã duyệt. Chỉ mở phần Personnel Change của DB-011/031 theo S03. Giữ HOLD cho scheduler, system actor và các luồng ngoài phạm vi. Đã tích hợp qua #65 trên V57.
- **LIFE-04/05** · Đã triển khai phần tạm ngừng, trở lại và nghỉ việc được duyệt. Giữ HOLD cho scheduler, hồi tố, tác động chưa có chính sách và hủy hoặc recovery nghỉ việc đã duyệt. Xem mục 6 báo cáo LIFE-06.
- **Bảo vệ nhánh** · [Protect develop](https://github.com/TungQ25/PeopleBase/rules/29613969) buộc qua PR, giải quyết thảo luận, cập nhật theo nhánh đích và đủ 4 check CI, không cấp ngoại lệ. [Develop review approval](https://github.com/TungQ25/PeopleBase/rules/29811463) đã tắt. Owner và Dev2 có thể tự merge vào develop khi đáp ứng các điều kiện trên. Main giữ nguyên.

### Hạng mục kỹ thuật đang hoãn

| Hạng mục | Hiện trạng và bước cần xác minh trước khi hoàn tất |
|---|---|
| M04 · DB-019/035 | **CONTRACT-FINALIZATION HOLD** giữ theo yêu cầu Owner. Đã chốt thẩm quyền và chứng cứ hệ thống cho phạm vi local, chờ xác minh nguồn và khoảng hiệu lực trên luồng thực. Giữ chặn trước actual join và kỳ lương có rủi ro. **CONTRACT-LEGACY-CUTOVER HOLD** chờ chronology và kiểm chứng migration/rollback. Xem [Return to Draft & Cancel](docs/reports/M04_H03_RETURN_TO_DRAFT_CANCEL_REPORT.md). |
| IAM bootstrap V60+ | [Lab V61 → V62](docs/reports/M04_H03_RETURN_TO_DRAFT_CANCEL_REPORT.md) xác nhận nâng cấp giữ 92 liên kết. Profile LIFE-06 vẫn giới hạn V59 pristine và 214 quyền. Cần duyệt baseline theo phiên bản, kiểm chứng delta 51/92 và dry-run trước khi khởi tạo mới trên V60–V62. |
| Security · `ForgotPasswordDispatcherTests.twoWorkersQueue100ExpiryAndRecoveryAreBounded` | [CI push 4da3212](https://github.com/TungQ25/PeopleBase/actions/runs/50761380532) từng ghi nhận 99/100 sự kiện hết hạn, chạy lại PASS. Chưa rõ nguyên nhân. Cần tái hiện và xác minh riêng, giữ nguyên kiểm thử trong M04. |
| Swagger / OpenAPI | Chưa xác minh tài liệu API sinh từ ứng dụng. Đối chiếu endpoint, xác thực và lỗi với API hiện hành. |
| Postman | [Collection và environment](backend/src/test/postman/) có 50 request về xác thực, tài khoản, tổ chức và nhận việc. Chưa chạy trong CI. Cần kiểm tra trên dữ liệu mẫu và rà phần API còn thiếu. |
| Load Testing | Chưa có kết quả kiểm thử tải được xác minh. Cần thống nhất kịch bản, môi trường riêng và ngưỡng đánh giá. |
| Migration consolidation | Giữ V1–V59. Chỉ gộp sau khi Owner duyệt phương án cho DB mới và DB có lịch sử, kèm đối chiếu schema và dữ liệu. |
| Test backlog | Trên develop, 25 lớp legacy, 15 lab và 3 acceptance vẫn ngoài tập mặc định. Giữ WIP của feature gồm `FoundationPersistenceTests` và fixture riêng. Các bản untracked legacy đã được bảo toàn vào archive trước chuyển baseline; không tái nhập mặc định hoặc đổi tag để né lỗi. Cần xác minh lại 3 lớp H2 từng lỗi trên baseline cũ. CI chưa bao phủ hết trình duyệt và SQL nhiều phiên. |
| Docker Registry | CI mới build và kiểm tra image. Chưa publish. Cần xác định registry, quyền và cách gắn phiên bản. |
| CD (triển khai tự động) | Chưa triển khai. Cần xác định môi trường, phê duyệt, kiểm tra sau triển khai và cách quay lui. |
| Required checks cho [main](https://github.com/TungQ25/PeopleBase/rules/26017801) | Chưa bật. Trước khi bật phải xác minh PR vào main chạy thành công `Backend unit tests`, `Backend CI`, `Frontend CI` và `Docker images` trên cùng SHA. |

## 6. Nhật ký mốc chính

| Ngày | Owner | Kết quả |
|---|---|---|
| 10–12/12 | Dev1/Dev2 | Persistence/Auth #5/#6; Account/Schedule #18/#20; Attendance/OT #24/#25/#27. |
| 14/12 | Dev1/Dev2 | LIFE-01/02 `23fa389`; frontend reports #59. |
| 15–18/12 | Dev1 | CI V57 #60/#61; #62–64 docs/frontend/test discovery; LIFE-03 #65 `0f28ce5`, CI 237/237. |
| 16–17/12 | Dev1 | Protect develop/main; tắt Develop review approval, giữ 4 required checks. |
| 21/12 | Dev1 | LIFE-06 #69 `3d94fa5`, CI 290/290, Development V59; IAM 92 bindings, #71 `50066f6`, CI 312/312. |
| 21–24/12 | Dev1 | Contract Lookup đến Activation, commit theo bảng giai đoạn; giữ HOLD. |
| 26/12 | Dev1 | History/Expiration/Documents và merge M04 `620ef73`, 363/363; kiểm kê Dev1. |
| 28/12 | Dev1 | E01 `8fabd3f`, Foundation `dea0a7c`, Assignment `456abc5`; evidence theo bảng. |
| 30/12 | Dev1 | Review `34d707d`, Bonus `a86c783`; Owner nghiệm thu/commit Finance `d4253d1` V74 đúng54tệp/manifest/evidence435+12UI; chưa tích hợp develop/Dev2. |
| 30/12 | Dev1 · GIT-01 | Main về `feature/dev1-baseline` từ accepted d425;77WIP/Git refs đã archive+verify restore, Foundation delta PASS1/1;17worktree đóng thường, refs/source/PG được giữ; chỉ main còn đăng ký. Không push/merge develop/deploy/HOLD hoặc Lifecycle Tasks. |
| 30/12 | Dev1 | Dọn 15.633 file .class tạm cũ, giải phóng 84,37 MiB; giữ source/worktree/backup/evidence. |

Tra cứu: [AGENTS.md](AGENTS.md), [CI workflow](.github/workflows/ci-cd.yml). Các link docs nội bộ chỉ dùng khi có bản tài liệu tương ứng. Lịch sử chi tiết trước khi tinh gọn được giữ trong bản PROJECT_STATUS gốc, không yêu cầu commit báo cáo local.

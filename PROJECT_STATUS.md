# PeopleBase · Tiến độ dự án

> Mốc báo cáo: 30/12/2026. Git local đã kiểm tại bước chuẩn bị publish; remote/develop và CI giữ mốc cached/lịch sử, chưa fetch hoặc xác minh online mới. Báo cáo trong `docs/` là tài liệu nội bộ, không bắt buộc có trong bản clone. Mã giai đoạn dùng để theo dõi, không đưa vào commit message. Owner giữ mã CTR-01–10, EMP-05, KPI-01–04, FIN-01 và GIT-01; Module/Use Case ghi riêng. Không đổi lịch sử commit.

## 1. Hiện trạng và baseline

- **Dev1:** FIN-01 (H08/UI-32) Owner đã nghiệm thu LOCAL PASS độc lập và commit `d4253d1d5e0bcb99472f1aa43f7594f71cae3496`, tree `f6dc266e93c2ab4fd9e8537202b69c8eb3659ad5`, đúng54tệp V74, 435/435 automated PASS (147 unit, 25 PG, 2 migration, 15 API, 220 frontend, 26 IAM), build/lint và 12 Chrome UI contract scenarios 1440/390. Manifest `e376234792428a16c65f0b20b5bd1f6360731ded505288642a78eb1c47cbdb31`. Đã commit local; chưa tích hợp develop/Dev2 hoặc production-ready.
- **GIT-01:** Owner đã nghiệm thu, hoàn thành consolidation trên baseline Dev1 V74. Foundation delta commit `c931443e063511557dd3e4046bb0b17ebc1ef4fd` (PASS1/1 PostgreSQL); handoff commit `4e3dcb344b3627d3bee395896452c535efebd174`. Nhánh hiện hành `feature/hr-management`; giữ nguyên ancestry. 71 tệp test/fixture/lab đã archive và Owner tạm hoãn, không mở lại backlog này.
- **Dev2:** chưa có cập nhật mới trong bản trạng thái này; giữ các mốc tích hợp và nhánh đã ghi nhận bên dưới.
- **Develop:** mốc IAM #71 `50066f6`, CI 312/312; cached `da5d34a` V59 được dùng trong kiểm kê 26/12, không fetch. Không coi đây là HEAD remote hiện tại.
- **Development:** release `3d94fa5`, V59, IAM 92 liên kết; Operational Go-live HOLD. Chưa có bằng chứng production.
- **Tiếp theo:** LIFE-07 (Lifecycle Tasks) là bước dự kiến, chưa triển khai. Hiện chỉ chuẩn bị publish nhánh để Owner duyệt; chưa push/PR/merge develop/deploy.

### Nền tảng
- Một công ty, một địa điểm, ngoài phạm vi tuyển dụng. Hybrid RBAC V1.1 kết hợp cấp quản lý và vai trò bổ sung. Kiểm tra quyền cùng phạm vi trên một nguồn cấp. Bổ nhiệm và gán vai trò là hai quyết định riêng.
- Java 21, Spring Boot 4.1.0, React 19, TypeScript, Vite 8, Node 24, PostgreSQL 18.4. Baseline source Dev1 hiện V1–V74; cached develop và Development giữ V1–V59. Không suy từ branch V74 rằng DB Development đã được nâng cấp. Đã xác minh nâng V58 → V59, 214 quyền active, 12 liên kết cấp quản lý và 29 liên kết vai trò tại mốc migration. Cấu hình IAM tiếp theo qua API đạt 46 + 46 trên Development. DB từng chạy V35–V37.3 của feature cần đối chiếu lịch sử trước khi chạy, không tự reset hoặc repair.
- [CI develop #16](https://github.com/TungQ25/PeopleBase/actions/runs/49458322721) đạt **225/225 ca đã chọn** gồm 54 Java unit, 30 integration, 20 API, 103 Frontend, 18 IAM. Docker bỏ qua khi push develop, đạt trên [PR #61](https://github.com/TungQ25/PeopleBase/actions/runs/49457414274). Chưa có bằng chứng triển khai production.

## 2. Tiến độ nghiệp vụ

Trạng thái local, commit, tích hợp develop, CI và triển khai là các mốc riêng. Số ca PASS chỉ áp dụng cho candidate tương ứng, không cộng dồn. 37/37 mã Use Case đã được đối chiếu theo sơ đồ 28/10/2026, không đồng nghĩa nghiệm thu toàn bộ.

### Phạm vi đã tích hợp và phần còn thiếu

| Giai đoạn · đầu mối | Module và Use Case | Trạng thái local / develop (ghi riêng) |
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
| Quyết toán · Dev1 và Dev2 | H08, đối soát sau duyệt | Dev1 đã nghiệm thu/commit local `d4253d1` V74; Command/API/UI32 và native rollback/concurrency kiểm độc lập. Develop vẫn một phần; canonical source/corrected refs/atomic ACK Dev2 và production Storage/Security/Delivery còn chờ tích hợp/kiểm thử chung. Giữ Close/Posting và mọi HOLD. [Báo cáo](docs/reports/PAYROLL_FINANCE_UI32_REPORT.md). |
| KPI · Dev1, Dev2 nhận nguồn lương | Cá nhân E08, đánh giá M04, kỳ và tiêu chí H09, báo cáo R04 | Foundation/Assignment/Review/E08/Bonus đã được Owner nghiệm thu và commit độc lập theo bảng giai đoạn; chưa tích hợp develop. Không default grant. Production Review/Payout proof chưa tích hợp, runtime fail-closed; không sửa Dev2/Payroll/comparator hoặc mở HOLD. [Báo cáo](docs/reports/KPI_BONUS_UI30_REPORT.md). |
| Báo cáo và tác vụ · hai Dev | R01 tra cứu, R02 Dashboard, R03 lương, R04 KPI, R06 biến động, R07 yêu cầu | R03 có Summary/Breakdown, R01 có công/phép và thêm OT; giữ code Dev2. R02 có14/105 binding tĩnh theo source, chưa nghiệm thu toàn bộ runtime. R07 có Personnel + công/phép/OT inbox, chưa có E10 task execution/KPI sources. Chưa có report riêng headcount/contracts/workforce movement/KPI/Payments/Adjustments; không nhầm directory/lookup với báo cáo lịch sử. [Kiểm kê và thứ tự đề xuất](docs/reports/DEV1_BUSINESS_SCOPE_INVENTORY_2026-12-26.md). |

### Các giai đoạn Dev1 ngoài develop (mã Owner đã chốt)

| Mã | Phạm vi | Commit / migration | Evidence local theo từng mốc | Trạng thái local / develop |
|---|---|---|---|---|
| CTR-01 | H03 Lookup / E04 My Contracts | `2daad41`, `c1c5b55` | H03:246/246; E04:255/255 PASS | Committed |
| CTR-02 | Draft / Renewal | `ec18d08`, `e775bf9` / V60 | Draft:265/265; Renewal:276/276 PASS | Committed |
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
| GIT-01 | Git / Dev1 Baseline Consolidation | V74; `c931443`, `4e3dcb3` | Foundation1/1 PostgreSQL; classify và archive/bundle verified | Owner nghiệm thu hoàn thành local;17worktree đã đóng, chưa tích hợp develop/Dev2 |
| LIFE-07 | Lifecycle Tasks · E10/H14 | Chưa có implementation commit | Chưa kiểm thử | Bước tiếp theo dự kiến, chưa triển khai |

CTR-01/02 có hai lượt nghiệm thu độc lập: 246/246 H03 (11H2+19PG+24API+166Frontend+26IAM), 255/255 E04 (11+19+30+169+26), 265/265 Draft (11+19+37+172+26) và 276/276 Renewal (11+19+46+174+26). Đã đối chiếu báo cáo nghiệm thu; không phải 246 ca đỗ trên255 hoặc265 trên276, không cộng dồn hay chạy lại suite.

Các commit trên không đồng nghĩa đã tích hợp develop. Cached `origin/feature/contract-management` hiện ở `a86c783`; đây là ref local, chưa fetch/xác nhận remote mới.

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
| Dev1 `feature/hr-management` | Workspace chính: accepted Dev1 `d4253d1` V74 + Foundation `c931443` + handoff `4e3dcb3`; thêm commit status-only chuẩn bị publish | Đổi tên local từ feature/dev1-baseline, giữ ancestry; chưa tích hợp develop/Dev2 hoặc publish. |
| Dev1 `feature/contract-management` | Giữ ref `d4253d1`, tree `f6dc266e93c2ab4fd9e8537202b69c8eb3659ad5` | Accepted Finance baseline; linked worktree cũ đã đóng. |
| Dev1 `feature/database-refactor`, `feature/account-management` | Giữ refs `e84e42b`; không đổi lịch sử | 77WIP đã archive/restore-check. e84 khác integrated LIFE-05 `2da2d40` duy nhất PROJECT_STATUS, không cherry-pick lại nghiệp vụ. |
| Dev1 Contract Documents / Integration | Giữ refs `13dee49`, `620ef73`, ancestry nằm trong d425 | Hai worktree đã đóng bằng Git remove thường sau backup/evidence checks. |
| Dev2 `integration/life-06` worktree cũ | HEAD `2da2d40`,239WIP:214duplicate/22khác baseline/3deleted | Owner cho archive toàn bộ rồi đóng; raw WIP/patch giữ nguyên, không port hoặc commit các thay đổi Dev2. |
| CI/docs và các worktree Dev1 lịch sử | Tổng17linked worktree đã đóng; registry chỉ còn workspace chính | Giữ branch refs, archive detached HEAD riêng nếu chưa là tổ tiên baseline; không force-remove. Các worktree sạch CI đã kiểm không có runner/job cục bộ. |
| Dev2 Pham Van Huy | Cached refs `fix/my-attendance-layout@6bf61cd`, `fix/frontend-navigation@1cda306`, `fix/frontend-figma-alignment@15818a7` | Giữ các mốc trước, chưa fetch/xác nhận remote mới; Owner/Dev2 tiếp tục review nghiệp vụ/UI theo phạm vi riêng. |

### GIT-01 · Bảo toàn và archive

- Hoàn thành consolidation: giữ nguyên lịch sử/88refs ban đầu;17linked worktree đã đóng thường, chỉ còn workspace chính. 77WIP đã extract/đối chiếu SHA trước chuyển:4IAM duplicate không recommit,1Foundation delta đã commit/test,1PROJECT_STATUS cập nhật; **71test/fixture/lab còn lại Owner tạm hoãn, không mở lại backlog** (32Java/helper+32SQL+7browser/tooling). Không port/commit WIP Dev2.
- Archive ngoài Git ở `.tmp/git01-archives/`: `main-77/`, từng worktree/verified.json/files.zip/raw-preserved, patch/index/status, Git bundles và `RESTORE.md`. Đã verify readback ZIP/manifest và restore-check đủ77tệp; phục hồi trong worktree mới theo exact HEAD, không overlay rồi apply patch cùng tệp hoặc ghi đè main.
- Giữ nguyên6cluster PG lịch sử đã shut down/no PID trong archive/raw-preserved; chưa có quyết định bỏ dữ liệu. Cache tái tạo đã dọn riêng; không xóa PG hoặc theo symlink. docs/.gitignore không đổi; archive/raw DB/secret/evidence local không thuộc phạm vi publish. Mốc chi tiết và danh mục authority/API/integration có hash ở `shared-contract-catalog.json`, `completion-ledger.json` và `final-audit.json` trong archive.
- Cached develop da5d34a phân kỳ41/18 với accepted d425; shared V1–59 cùng blob, Dev1 thêmV60–74. Chưa hợp nhất develop/Dev2; source canonical/ACK/security và mọi HOLD vẫn độc lập với việc dọn Git. LIFE-07 chỉ là bước dự kiến.

### Handoff nghiệp vụ đủ dùng khi không có reports local

- Finance runtime `/api/payroll-finance` có Instruction/Attempt/Retry/Reversal, explicit Reconciliation/Outstanding, Handover/Adjustment quote/draft/submit/approve/reject, Close readiness/exception và secure delivery/receipt. ID/money là chuỗi; strict commands bind version/key/reason/actor/route/target. Chỉ reconciled SUCCESS giảm nợ, không fake zero-net payment, overpay, bank transfer, sửa approved Run/Payslip hoặc original_due_date.
- V74 thêm payroll.view_payment/reconcile_payment/reverse_payment/view_adjustment/approve_adjustment/create_close_exception/approve_close_exception/deliver_payslip/close_period. Tám quyền đầu TEAM/DEPARTMENT/ORGANIZATION; Close chỉ ORGANIZATION. Không default grants/bindings/scope change/SELF hoặc hardcoded Role. Legacy payroll.pay/adjust/publish/view_payslip tái dùng theo action. Protected đọc/ghi cần quyền bổ sung tương ứng, cùng target; mỗi permission phải có một Role grant phủ cả source/current/target dates.
- SoD: actor không ghi phiếu của mình/SYSOWNER không vận hành; maker/editor khác approver, reconciler/reversal recorder khác original SUCCESS recorder. DB062 pin approved organization settings timezone/revision/version + Clock + SET LOCAL; Reject DRAFT stale giữ quyền/scope/Protected/SoD/version/Reason/audit, không cần fresh source chỉ để Reject. Submit/Approve vẫn exact signed quote/source/policy.
- Dev2 cần canonical Selected/Close/calculation adapter, corrected native reference allocation và delegated atomic ACK existing V51 receipt/links trong cùng transaction; Owner lock trước multi-period/subject/source locks. Dev1 chưa sửa Core/Calculation/Snapshot/Capture/Posting/comparator hoặc source Dev2. Storage/Security cần independently verified evidence/custody/correlation/recipient/artifact/expiry/enlisted lease và operational permit riêng; thiếu/đa provider503. Close/Posting giữ absolute HOLD, không coi business-ready là operational permit.
- Evidence chỉ áp dụng cho exact tree đã nghiệm thu; Chrome Finance là isolated synthetic contract lab, không E2E production hoặc kiểm thử chung Dev2. Foundation1/1 là delta riêng, không cộng vào suite Finance. Các evidence giữ đúng mốc ở bảng giai đoạn.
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
| IAM bootstrap tới V74 | Profile LIFE-06 hiện vẫn pin pristine V59/214 quyền, rollout41→92 liên kết (46Level+46Role), không tự áp lên V74. Lab V61→V62 từng giữ92 liên kết không phải bootstrap approval V74. Source Dev1 có thêm catalog V60–74/no default grants theo authority; trước bootstrap môi trường V74 cần duyệt catalog/tuples theo phiên bản, exact grants/audit/revocation, dry-run/idempotency và rollback. Giữ guard hiện tại; không tự seed grant, activate Role hoặc đổi scope. |
| Security · `ForgotPasswordDispatcherTests.twoWorkersQueue100ExpiryAndRecoveryAreBounded` | [CI push 4da3212](https://github.com/TungQ25/PeopleBase/actions/runs/50761380532) từng ghi nhận 99/100 sự kiện hết hạn, chạy lại PASS. Chưa rõ nguyên nhân. Cần tái hiện và xác minh riêng, giữ nguyên kiểm thử trong M04. |
| Swagger / OpenAPI | Chưa xác minh tài liệu API sinh từ ứng dụng. Đối chiếu endpoint, xác thực và lỗi với API hiện hành. |
| Postman | [Collection và environment](backend/src/test/postman/) có 50 request về xác thực, tài khoản, tổ chức và nhận việc. Chưa chạy trong CI. Cần kiểm tra trên dữ liệu mẫu và rà phần API còn thiếu. |
| Load Testing | Chưa có kết quả kiểm thử tải được xác minh. Cần thống nhất kịch bản, môi trường riêng và ngưỡng đánh giá. |
| Migration consolidation | Giữ nguyên chuỗi/checksum V1–V74 của Dev1; develop/Development vẫn ở mốc V59 đã ghi nhận. Không squash/renumber/repair hoặc lấy baseline cũ V1–V30 thay thế. Mọi consolidation/bootstrap V74 hoặc nâng DB có lịch sử cần phương án Owner duyệt riêng, đối chiếu schema/data/Flyway và rollback; GIT-01 không cấp quyền đổi migration. |
| Test/fixture/lab đã archive | Foundation delta đã commit `c931443`, PASS1/1 riêng trên V74. Owner tạm hoãn71tệp còn lại, không khôi phục/mở lại trong giai đoạn này. Catalog kiểm thử lịch sử25legacy/15lab/3acceptance và3H2 từng lỗi không phải evidence mới; không tự đổi tag/quarantine để PASS. CI chưa bao phủ hết browser/SQL nhiều phiên. |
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
| 30/12 | Dev1 | Owner nghiệm thu GIT-01; tạm hoãn71tệp archive. Đổi tên local feature/dev1-baseline → feature/hr-management, giữ nguyên ancestry và commit riêng status; chưa publish hoặc triển khai LIFE-07. |
| 30/12 | Dev1 | Dọn 15.633 file .class tạm cũ, giải phóng 84,37 MiB; giữ source/worktree/backup/evidence. |

Tra cứu: [AGENTS.md](AGENTS.md), [CI workflow](.github/workflows/ci-cd.yml). Các link docs nội bộ chỉ dùng khi có bản tài liệu tương ứng. Lịch sử chi tiết trước khi tinh gọn được giữ trong bản PROJECT_STATUS gốc, không yêu cầu commit báo cáo local.

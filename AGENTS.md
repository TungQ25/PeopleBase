# Hướng dẫn Agent cho PeopleBase

## Phạm vi và context

- Xác định mục tiêu, phạm vi và hướng dẫn `AGENTS.md` áp dụng. Tận dụng context đã có. Chỉ mở tài liệu khi thiếu thông tin cần thiết để thực hiện hoặc xác minh task.
- Chỉ đọc source, configuration, caller, kiểm thử và dependency trực tiếp liên quan. Tìm theo tên file hoặc symbol rồi đọc đoạn cần thiết. Xác minh implementation hiện tại trước khi sửa hoặc tạo mới.
- Dùng [yêu cầu nghiệp vụ](docs/requirements/) để xác định hành vi mục tiêu. Dùng source, configuration và kiểm thử để xác định hành vi thực tế. Khi nguồn mâu thuẫn, ghi rõ nguồn, ảnh hưởng và quyết định còn thiếu.
- Giữ phạm vi sản phẩm một công ty, một địa điểm làm việc. Chỉ triển khai mục tiêu và chức năng thuộc task; được thay đổi các thành phần kỹ thuật cần thiết theo quy tắc tự chủ bên dưới. Tái sử dụng thành phần phù hợp, giữ convention và tránh code, abstraction, dependency hoặc tài liệu dư thừa. Mọi thay đổi kiến trúc, công nghệ, cấu hình hoặc Business Rule phải nằm trong phạm vi được giao.
- Tuân thủ điều kiện phê duyệt trong backlog đối với quyết định, cấu hình và Technical HOLD còn mở. Không tự chọn giá trị để làm luồng chạy được.

## Theo dõi tiến độ

- Đọc [PROJECT_STATUS.md](PROJECT_STATUS.md) khi bắt đầu mỗi nhiệm vụ. Kiểm tra nhánh, Git status và bằng chứng liên quan trước khi dùng lại kết luận. Chỉ mở báo cáo chi tiết khi còn thiếu thông tin.
- Sau mỗi nhiệm vụ, chỉ sửa các mục liên quan và thêm hoặc gộp một dòng nhật ký theo ngày, thành viên hoặc nhánh. Ghi kết quả, việc tiếp theo, blocker và tham chiếu commit, PR, CI hoặc báo cáo nếu có. Nếu nhiệm vụ chỉ cho phép đọc, nêu phần chờ cập nhật khi bàn giao.
- Phân biệt chưa triển khai, chưa xác minh, đang làm local, đã commit trên nhánh và đã tích hợp vào develop. Chỉ chuyển sang đã tích hợp khi xác minh commit trên develop hoặc PR đã merge đúng đích. Ghi phạm vi nghiệm thu riêng. Không suy đoán, chép báo cáo, viết lại cả file hoặc tự đổi roadmap của Owner.
- Mỗi nhánh cập nhật phần mình phụ trách, ghi rõ nhánh và mốc kiểm tra. Khi được phép merge, đối chiếu cả hai phía với develop mới nhất, giữ công việc và nhật ký của mọi thành viên, chỉ gộp mục trùng có cùng bằng chứng. Nếu trạng thái mâu thuẫn, ghi rõ điểm chờ xác minh. Không lấy nguyên một phía để ghi đè file.
- Quy định cập nhật tiến độ không cấp quyền tự stage, commit, push hoặc merge.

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

## Kiểm thử và CI/CD

- Tận dụng nền tảng CI/CD, cấu hình kiểm thử và kết quả còn hiệu lực. Viết hoặc cập nhật test tương ứng với thay đổi nghiệp vụ và rủi ro phát sinh.
- Khi phát triển, chỉ chạy cục bộ các nhóm test liên quan đến thay đổi và các dependency trực tiếp. Ưu tiên chạy theo batch. Chỉ chạy toàn bộ suite khi cần thiết. Không tự mở rộng phạm vi sang các test tồn đọng không liên quan.
- Tích hợp test mới vào nhóm CI phù hợp. Đối chiếu tên và số ca trong kết quả chạy để xác nhận CI thực sự thực thi các test mới.
- Ưu tiên đọc kết quả tổng hợp. Chỉ phân tích log chi tiết khi có lỗi.
- Không sửa assertion, vô hiệu hóa hoặc bỏ qua test chỉ để đạt PASS. Không tự ý thay đổi migration, schema hoặc chính sách RBAC để test đạt PASS.

### Tự động nhận diện test

- Chỉ đưa vào CI mặc định các test độc lập, lặp lại được trên runner với fixture đã có, không cần dữ liệu Development, thao tác tay hay dịch vụ ngoài cấu hình CI. Không sửa POM hoặc workflow để đăng ký lớp hay tệp mới. Chỉ đổi CI khi có yêu cầu về hạ tầng, runner hoặc môi trường thực thi.
- Java dùng một lớp cấp cao nhất mỗi tệp `backend/src/test/java/<package>/*Tests.java`, đúng package và tên tệp. Đặt từng `@Tag("...")` trên dòng riêng ở lớp, không gắn tag ở phương thức. Chọn đúng một nhóm bên dưới. Có thể bổ sung tag mô tả như `concurrency` cho tranh chấp, nhưng vẫn phải chọn nhóm theo môi trường.

| Nhóm | Tag bắt buộc | Cách chạy từ `backend/` |
|---|---|---|
| Unit độc lập | `unit` | `./mvnw -Punit clean test` gồm JaCoCo |
| Integration H2 | `integration` và `h2` | `./mvnw -Dgroups=h2 test` hoặc chạy cả job Backend CI |
| Integration PostgreSQL | `integration` và `postgres` | `./mvnw -Dgroups=postgres test` kèm tham số DB và fixture nâng cấp của Backend CI |
| API | `api` | `./mvnw -Dgroups=api -Dapi.test=true test` sau khi tạo DB API riêng như Backend CI |
| Ngoài CI mặc định | `acceptance`, `lab`, `e2e` hoặc `legacy` | Chuẩn bị lab theo tài liệu của test, dùng `./mvnw -Dtest=TenLopTests test` kèm điều kiện bảo vệ và tham số riêng |

- Trên Windows dùng `mvnw.cmd`. Chạy đủ integration và API theo [Backend CI](.github/workflows/ci-cd.yml) từ bước lấy V1–V6 đến dọn Compose. Giữ nguyên các URL tạm, khóa ngẫu nhiên và tham số của `-Pci-integration clean verify`. Không trỏ tới DB Development. Tag không cách ly lỗi `testCompile`.
- Node 24 nhận `frontend/tests/*.test.mjs` và `tools/iam/*.test.mjs` trực tiếp ở hai thư mục. Từ `frontend/` chạy `npm test` hoặc `node --test "../tools/iam/*.test.mjs"` theo nhóm, đặt `TZ=UTC` như CI. Browser, E2E, SQL nhiều phiên và fixture chuyên biệt dùng lab riêng. Test Node riêng đặt trong thư mục con `lab/`, `acceptance/`, `e2e/` hoặc `legacy/` dưới gốc nhóm.
- Chạy `python3 .github/scripts/verify-tests.py classify` từ gốc để kiểm tra phân loại Java. Đối chiếu báo cáo ngay sau mỗi lượt bằng script này với `unit`, `ci-integration` hoặc `node <đường-dẫn-XML>`. Nhóm trống, sai phân loại, thiếu báo cáo, lỗi hoặc skip đều chặn CI.
- Ghi lý do, fixture, bằng chứng và điều kiện đưa lại vào CI khi tách test. Không chuyển test đã được CI xác minh sang backlog để né lỗi. Không bỏ qua hoặc quarantine khi thiếu căn cứ. Chỉ đổi sang nhóm mặc định sau khi kiểm chứng trên đúng baseline và môi trường.

## Git và dữ liệu làm việc

- Kiểm tra Git status trước khi thay đổi, phân biệt thay đổi có sẵn với thay đổi của task.
- Bảo toàn công việc của developer khác, gồm file chưa track và staging. Không tự rollback hàng loạt.
- Không dùng `git clean`, `git reset --hard` hoặc force push.
- Chỉ commit, push hoặc stage khi được yêu cầu. Không tự stage toàn bộ repository.
- Khi được yêu cầu commit, chia thay đổi thành từng nhóm logic. Mỗi commit nghiệp vụ bao gồm cả test, helper và fixture tương ứng.
- Không để test chưa commit tích lũy qua nhiều giai đoạn. Nếu chưa được phép commit hoặc còn blocker, ghi rõ các file đang chờ và lý do khi bàn giao giai đoạn.
- Sau khi push, kiểm tra GitHub Actions theo đúng nhánh và commit SHA vừa đẩy. Nếu workflow không chạy hoặc chưa hoàn tất, ghi rõ trạng thái chưa xác minh.
- Giữ credential, secret, dữ liệu nhạy cảm và build artifact ngoài Git. Dùng cấu hình môi trường theo convention hiện có và che giá trị nhạy cảm khi báo cáo.

## Báo cáo và bàn giao

- Đối chiếu Git diff với phạm vi task trước khi bàn giao. Báo ngắn gọn thay đổi, hành vi đạt được, kết quả kiểm thử cục bộ và CI, lỗi, phần bị bỏ qua hoặc chưa xác minh, blocker và giới hạn còn lại.
- Nếu được yêu cầu lập báo cáo, tổng hợp các nội dung trên vào báo cáo của task hiện tại cùng các quyết định kỹ thuật quan trọng, điểm chưa thống nhất, rủi ro và công việc còn phụ thuộc.
- Chỉ kết luận hoàn thành trong phạm vi đã xác minh. Dừng khi đạt mục tiêu và tiêu chí nghiệm thu của task.

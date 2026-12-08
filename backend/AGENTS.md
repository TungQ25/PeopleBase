# Hướng dẫn cho Backend Agent

Áp dụng cùng quy tắc chung tại [AGENTS.md của repository](../AGENTS.md).

## Đọc tài liệu theo task

Bắt đầu từ [README tài liệu hiện hành](../docs/database/backend_contract/README.md) để chọn nguồn cần đọc.

1. Đọc [Database Baseline V1–V11](../docs/database/backend_contract/DATABASE_BASELINE.md), rồi Module Contract của task và dependency thực sự sử dụng.
2. Đối chiếu [migration SQL](src/main/resources/db/migration/) tương ứng để xác minh cấu trúc schema.
3. Đọc [backlog](../docs/database/backend_contract/DATABASE_REFACTOR_BACKLOG.md), Technical HOLD và quyết định Owner liên quan.
4. Với command có HOLD, dùng [HOLD Release Checklist](../docs/database/backend_contract/HOLD_RELEASE_CHECKLIST.md). [Phân công developer](../docs/database/backend_contract/TWO_DEVELOPER_MODULE_OWNERSHIP.md) hỗ trợ phối hợp review.
5. Khi đồng bộ Entity/Repository, đọc [Audit snapshot](../docs/database/backend_contract/ENTITY_REPOSITORY_AUDIT_01.md) và [Mapping TSV](../docs/database/backend_contract/ENTITY_REPOSITORY_MAPPING_01.tsv), xác minh lại source hiện tại.

Mỗi task chỉ cần tài liệu của module và dependency có liên quan.

## Stack và convention hiện có

[pom.xml](pom.xml) khai báo Java 21, Spring Boot 4.1.0, Spring Web MVC, Data JPA, Security, Validation, Flyway, PostgreSQL JDBC và Lombok. Maven Wrapper cấu hình Maven 3.9.16. Source nằm dưới [com.peoplebase.api](src/main/java/com/peoplebase/api/), tổ chức theo module và các phần dùng chung `common`, `config`.

- Entity ở package `entity`, dùng Jakarta Persistence và các annotation Lombok khi phù hợp với class hiện có. [Các mapped superclass](src/main/java/com/peoplebase/api/common/entity/) có hợp đồng ID/audit/version riêng, kiểm tính phù hợp trước khi kế thừa.
- Repository ở package `repository`, dùng Spring Data JPA, derived query, JPQL hoặc native query theo nhu cầu truy vấn thực tế. Theo dõi caller trước khi đổi query hoặc identity.
- Service ở package `service` điều phối nghiệp vụ, authorization, persistence và transaction. Các service hiện có dùng constructor injection, nhiều class dùng `@RequiredArgsConstructor`.
- Controller ở package `controller` dùng `@RestController`, DTO và `@Valid`, nhận actor qua Spring Security. Giữ định dạng request/response, HTTP status và các caller đang dùng.
- DTO ở package `dto`, có các record request/response và Jakarta Validation. Kiểm constraint input tại DTO và rule nghiệp vụ tại service, DB giữ integrity ở commit.
- [GlobalExceptionHandler](src/main/java/com/peoplebase/api/common/web/GlobalExceptionHandler.java) trả [ApiError](src/main/java/com/peoplebase/api/common/web/ApiError.java), gồm `fieldErrors`. Tái dùng exception và error contract trong `common`.
- [SecurityConfig](src/main/java/com/peoplebase/api/config/SecurityConfig.java), JWT filter và [AuthorizationService](src/main/java/com/peoplebase/api/auth/service/AuthorizationService.java) xử lý authentication/authorization.
- [PeoplebaseApiApplication](src/main/java/com/peoplebase/api/PeoplebaseApiApplication.java) giới hạn component, Entity và Repository scan theo module. Kiểm mapping và dependency trước khi mở rộng runtime scan.

## Database, Entity và Repository

- V1–V11 là baseline chính thức. Migration SQL xác định PK/FK, column, enum/check, nullable, generated expression và temporal integrity.
- Migration đã nghiệm thu chỉ được thay đổi theo task có phạm vi rõ và review dependency/checksum. Không tự thêm bảng, cột, trigger hoặc function để khớp Java cũ.
- Reset database development cần được cho phép. Không vô hiệu hóa constraint, trigger, assertion hoặc Technical HOLD để implementation hoạt động.
- Map identity, composite/shared key, enum, nullable và temporal data đúng schema. Generated column do DB sở hữu, mapping ghi phải phù hợp.
- Mỗi bảng được đánh giá theo use case. Không mặc định cần Entity hoặc CRUD Repository riêng cho mọi bảng. Business orchestration thuộc service.
- `@Version` chỉ áp dụng khi đúng cột optimistic version và semantics của schema. Phân biệt version optimistic với revision/version của nguồn nghiệp vụ.
- Bảo toàn FK, UNIQUE, CHECK, append-only history, audit, ledger, snapshot và idempotency. Giữ các HOLD ngoài phạm vi command.

## Business Logic, transaction và quyền

Ghi rõ phần DB đang thực thi và phần Backend phải xử lý, gồm actor/scope, transaction, source/version và idempotency nếu áp dụng. Theo dõi caller, trigger deferred và lỗi ở COMMIT. Service hiện có dùng `@Transactional`, các read path phù hợp dùng `readOnly = true`. Giữ atomicity và transaction boundary của command, xử lý stale version, retry và writer cạnh tranh theo source thực tế.

Hybrid RBAC lấy quyền độc lập từ Management Level và supplemental Role. Một nguồn phải có cả Permission và Scope bao phủ target. Backend thực thi kiểm quyền, Protected Target, quan hệ quản lý theo effective date, workflow step và chống tự duyệt. Đối chiếu S01 V1.1, contract Auth và V3. Không hardcode quyền hoặc bypass authorization để test đạt PASS.

Không tự triển khai nghiệp vụ ngoài task, gỡ HOLD hoặc chọn cấu hình/Business Rule đang chờ Owner. Khi task đổi command, cập nhật Module Contract và evidence liên quan theo phạm vi, cập nhật baseline/backlog nếu hợp đồng DB thay đổi. Chỉ ghi nhận release sau khi luồng hợp lệ commit, invariant được kiểm chứng và quyết định Owner liên quan đã duyệt. Việc xóa một `RAISE EXCEPTION` riêng lẻ chưa đủ để hoàn thành nghiệp vụ.

## Build và kiểm thử

Chạy từ thư mục `backend/` bằng Maven Wrapper. Windows dùng `./mvnw.cmd`, môi trường có shell tương ứng dùng `./mvnw`.

~~~powershell
./mvnw.cmd -DskipTests compile
./mvnw.cmd test
./mvnw.cmd -Dtest=TenTestThucTe test
./mvnw.cmd -DskipTests package
~~~

Thay `TenTestThucTe` bằng class test liên quan trong [src/test/java](src/test/java/com/peoplebase/api/). Chọn unit test cho logic độc lập, Spring/MockMvc integration cho service/API/security và PostgreSQL persistence/SQL regression cho mapping, constraint, lock và commit. JUnit Jupiter/AssertJ và các Spring test đã có trong project.

[Test profile](src/test/resources/application-test.properties) mặc định dùng H2 PostgreSQL mode, create-drop và tắt Flyway. Compile hoặc H2 PASS chưa đủ xác nhận mapping/SQL PostgreSQL. Các suite persistence/upgrade có property, endpoint guard và điều kiện `@EnabledIfSystemProperty` riêng, đọc header và fixture trước khi chạy. Báo rõ test skip và baseline thực sự được test, kiểm tra suite còn phù hợp V1–V11.

Với command nghiệp vụ, giữ test dương tính đến COMMIT, test âm tính dữ liệu/quyền/source/retry và test concurrency khi có giao dịch cạnh tranh. [SQL regression](src/test/sql/) chạy trên database kiểm thử riêng theo hướng dẫn baseline. Không giảm hoặc vô hiệu hóa assertion để đạt PASS.

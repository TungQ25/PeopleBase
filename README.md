# PeopleBase

**develop** [![PeopleBase CI/CD trên develop](https://github.com/TungQ25/PeopleBase/actions/workflows/ci-cd.yml/badge.svg?branch=develop&event=push)](https://github.com/TungQ25/PeopleBase/actions/workflows/ci-cd.yml?query=branch%3Adevelop+event%3Apush)

[Tiến độ dự án, phân công và việc tiếp theo](PROJECT_STATUS.md)

Modular Monolith: Spring Boot/Java 21, React/TypeScript/Vite, PostgreSQL 18.4 và Flyway.
Development chạy Backend/Frontend local; Docker chỉ chạy PostgreSQL. Production chạy cả ba service bằng Docker.

## Môi trường Development

| Công cụ | Phiên bản |
| --- | --- |
| JDK | 21 (máy kiểm thử: 21.0.11) |
| Maven | 3.9.16 qua `backend/mvnw.cmd` hoặc `backend/mvnw`; không cần cài Maven riêng |
| Node.js | 24 (máy kiểm thử: 24.19.0) |
| npm | 11 (máy kiểm thử: 11.17.0) |
| PostgreSQL | Docker image `postgres:18.4` |

Cần Git, Docker Compose hỗ trợ `--wait`, Docker đang chạy Linux containers và IDE tùy chọn.
Windows dùng Docker Desktop/WSL 2. Docker CLI phải có trong PATH. Lần đầu cần mạng tới Docker Hub, Maven Central và npm registry.
Không nâng phiên bản dependency; dùng Maven Wrapper và `npm ci` theo lockfile.
Các lệnh dưới đây dùng PowerShell; Bash dùng `./mvnw`, `npm` và `cp` tương ứng.

## Chuẩn bị và cấu hình môi trường

Từ gốc repository:

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
if (-not (Test-Path frontend/.env)) { Copy-Item frontend/.env.example frontend/.env }
```

Chỉ copy khi file đích chưa có; giữ nguyên `.env` và credential đang dùng nếu chuyển từ cấu hình trước.
Điền `POSTGRES_PASSWORD`, `APP_JWT_SECRET` và `APP_AUTH_RATE_LIMIT_SECRET`.
Hai secret phải là Base64 của ít nhất 32 byte ngẫu nhiên, độc lập với nhau và với khóa PII nếu có.
Có thể tạo từng secret bằng password manager hoặc chạy đoạn sau riêng cho mỗi secret:

```powershell
$secretBytes = New-Object byte[] 32
$generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$generator.GetBytes($secretBytes)
[Convert]::ToBase64String($secretBytes)
$generator.Dispose()
```

`.env` dùng dạng `KEY=value` không có dấu nháy bao quanh, `export`, nội suy `${...}` hoặc backslash escape; dùng password dạng chữ/số ngẫu nhiên và secret Base64 để tương thích cả Compose lẫn Java properties. Không commit hoặc in secret trong logs.

**Backend không tự phát hiện `.env`.** Profile `local` có `spring.config.import` rõ ràng, đọc `../.env` khi working directory là `backend/`, hoặc `./.env` khi là gốc repo. File được đọc như Java properties. Biến môi trường của process và tham số dòng lệnh có độ ưu tiên cao hơn; bỏ các biến cũ trong Run Configuration nếu chúng ghi đè secret mong muốn.

Profile này kết nối `jdbc:postgresql://localhost:${DB_PORT}/peoplebase`, user `peoplebase`, password lấy từ `POSTGRES_PASSWORD`. Mặc định `DB_PORT=15432`, `BACKEND_PORT=8080`, `DEV_FRONTEND_PORT=5173`, `DEV_FRONTEND_URL=http://localhost:5173`.
Cập nhật `DEV_FRONTEND_URL` theo cổng frontend để link email/CORS đúng. Vite đọc hai cổng ứng dụng từ `.env` gốc, proxy `/api` sang backend local; `frontend/.env` đặt `VITE_API_BASE_URL=/`. Secret ở gốc không được đưa vào bundle frontend.

Profile `local` để trống cả hai thuộc tính `app.bootstrap.admin.username/password`, kể cả khi `.env` còn biến bootstrap cũ. Docker development đã có Owner nên restart không bootstrap. Initial system setup trên database mới cần được cấp phép và cấu hình rõ cả hai thuộc tính này qua private runtime configuration; thiếu một thuộc tính làm startup thất bại. Default profile vẫn hỗ trợ `APP_SYSTEM_OWNER_USERNAME/PASSWORD`. Không có credential mặc định và bootstrap không reset Owner đã tồn tại.

Employee operations có CCCD cần `APP_EMPLOYEE_PII_KEY`: Base64 của **đúng 32 byte** ngẫu nhiên, riêng cho Docker và độc lập JWT/limiter. Nếu chưa có, provision qua private runtime configuration/secret manager trước khi tạo Employee, lưu bản sao phục hồi an toàn và giữ ổn định khi database còn ciphertext. Không lấy key từ Native5432, không tự thay key của dữ liệu đã mã hóa. Startup/health thành công không chứng minh prerequisite PII đã đủ.

## Default Authorization initialization — BASE-01

Flyway V20 khởi tạo một lần Approved Default Permission Matrix; developer không cần chạy IAM Rollout Tool để seed database mới. V1–V19 giữ nguyên nội dung/checksum; Schedule Catalog dùng V19, Account Reset Password giữ V12. Sau đầy đủ V1–V20: catalog68 active, 4 fixed Management Levels/12 links (8 mandatory SELF), HR_SPECIALIST active/ORG/9, HR_MANAGER active/ORG/18, CB_SPECIALIST và FINANCE inactive/ORG/0. Tổng Role Permission links27, approved links39. Scope của hai inactive future-module Roles chỉ để khởi tạo, chưa cấp quyền nghiệp vụ. Không có Account Role Grant hoặc Owner/Employee do seed tạo.

V20 chỉ thêm grants vào baseline V19 chưa seed đã chứng minh nguyên trạng V3. Database đã có approved39 giữ cấu hình, metadata và legitimate delegation; chỉ bổ sung inactive Role identities còn thiếu khi không có conflict/provenance bất thường. Partial/customized/conflicting policy không đủ bằng chứng sẽ fail closed trước ghi dữ liệu, xử lý bằng IAM reconciliation. Restart không khôi phục quyền đã thu hồi sau seed.

**BASE-01 chỉ chuẩn bị source/artifact; Docker15432 vẫn phải được kiểm tra trước deployment.** Chưa chạy Backend từ source mới trên development khi chưa review identity/V19 checksums, backup, policy preflight, secrets và kế hoạch startup trong [BASE-01 report](docs/reports/BASE-01_BASELINE_AUTHORIZATION_SEED_REPORT.md). Native5432 là historical accepted target, không đồng bộ hoặc migrate trong task này. Runtime policy tiếp tục quản trị qua UI-35/36; Account Role Grants qua UI-34; IAM Tool dành cho reconciliation có dry-run/apply/audit/rollback được duyệt.

## Chuyển từ Development containers cũ

Kiểm tra đúng Docker context và project trước khi khởi động local:

```powershell
docker context show
docker ps -a --filter label=com.docker.compose.project=peoplebase
```

Nếu còn backend/frontend container của project `peoplebase`, dừng và xóa đúng container theo ID hiển thị ở trên bằng `docker stop <ID>` rồi `docker rm <ID>`; không thêm `-v`. Không dừng PostgreSQL hoặc container của project khác.
Giải phóng cổng backend/frontend trước khi chạy local; nếu cổng bị process khác dùng, kiểm tra process hoặc đổi cổng trong `.env`.
Các volume cache Development cũ có thể giữ nguyên, không còn được cấu hình mới sử dụng.

## Chạy Development

Terminal tại gốc repo:

```powershell
docker compose config --quiet
docker compose up -d --wait --wait-timeout 120
docker compose ps
```

Compose chỉ chạy PostgreSQL. Project vẫn là `peoplebase`, volume vẫn là `peoplebase_postgres_data`, mount `/var/lib/postgresql`, PostgreSQL 18.4. Không cần `--build` cho database image có sẵn.
Database client: `localhost:15432`, database/user `peoplebase`, password trong `.env` (thay cổng theo `DB_PORT`).

Terminal Backend:

```powershell
cd backend
.\mvnw.cmd '-Dmaven.test.skip=true' '-Dspring-boot.run.profiles=local' spring-boot:run
```

Lệnh trên bỏ bước compile test khi chỉ chạy ứng dụng. Trong IntelliJ: chọn Project SDK/JRE 21, main class `com.peoplebase.api.PeoplebaseApiApplication`, working directory `$PROJECT_DIR$/backend`, Active profiles `local` (hoặc VM option `-Dspring.profiles.active=local`). Chạy/debug trực tiếp bằng IDE; không cần remote debug port. Maven Wrapper đã được pin trong repo.
DevTools restart sau khi class/resource được IDE compile; lưu Java source đơn thuần không bảo đảm compile. Dùng Build Project trong IntelliJ khi cần, hoặc dừng/chạy lại Maven. Không còn watcher riêng chạy Maven trong Docker.

Terminal Frontend:

```powershell
cd frontend
npm.cmd ci
npm.cmd run dev
```

Frontend: <http://localhost:5173>, API: <http://localhost:8080/api>, health: <http://localhost:8080/actuator/health>.
Vite HMR xử lý React/CSS. `npm ci` cần khi clone lần đầu hoặc lockfile thay đổi; không cần chạy lại mỗi lần mở terminal.
Dừng ứng dụng local bằng Ctrl+C/IDE. Dừng hoặc chạy lại database bằng `docker compose stop` / `docker compose start`.

## Kiểm thử local

```powershell
# Từ backend/; chọn class phù hợp task, không chạy persistence suites vào DB dev.
.\mvnw.cmd '-Dtest=PeoplebaseApiApplicationTests' test
# Từ frontend/
npm.cmd run lint
npm.cmd run build
node --test tests/dashboard.test.mjs tests/permissions.test.mjs tests/session.test.mjs
```

Các PostgreSQL persistence suites có guard và cần database/volume kiểm thử riêng. Không dùng `clean` hoặc chạy compiler khác đồng thời IntelliJ/Maven đang ghi cùng `target`.

## Full Docker Production

Production giữ riêng project `peoplebase-prod`, network `peoplebase-prod_default`, volume `peoplebase-prod_postgres_data`.
Có thể dùng `.env.prod` riêng; thêm `--env-file .env.prod` vào mọi lệnh tương ứng. Backend nhận biến qua `environment` của Compose, không bật profile `local` và không đọc `.env` từ filesystem trong image.

```powershell
docker compose -f compose.prod.yaml config --quiet
docker compose -f compose.prod.yaml up -d --build --wait --wait-timeout 360
docker compose -f compose.prod.yaml ps
docker compose -f compose.prod.yaml logs --tail 100
```

Frontend: <http://localhost:8081> (`PROD_FRONTEND_PORT`); `PROD_FRONTEND_URL` phải khớp khi đổi cổng.
Nginx phục vụ static assets/SPA, proxy nguyên `/api/...` tới backend và cập nhật Docker DNS sau backend recreate.
Backend dùng JAR/JRE 21, non-root; frontend build bằng Node 24 rồi chạy Nginx. Backend/database không publish host port. Giữ healthchecks, network và volume riêng; không source mount, HMR hay debug port.
Flyway migrate/validate khi startup; Hibernate giữ `ddl-auto=validate`. Không ghép `compose.yaml` và `compose.prod.yaml` bằng nhiều `-f`.
Sau sửa source Production dùng `up -d --build`; sau sửa `.env` dùng `up -d` để recreate, `restart` không cập nhật environment.

```powershell
docker compose -f compose.prod.yaml exec backend curl -fsS http://127.0.0.1:8080/actuator/health
docker compose -f compose.prod.yaml exec postgres pg_isready -U peoplebase -d peoplebase
```

## Bảo toàn dữ liệu và backup

Giữ đúng context, project name và `DB_PORT` đang dùng. PostgreSQL environment chỉ đặt password khi cluster mới được tạo; đổi `.env` không đổi password role trong volume cũ.
Restart/recreate không xóa volume. Không dùng `down -v`, volume prune, system prune hoặc reset database để sửa lỗi. Chuyển máy không tự mang dữ liệu PostgreSQL theo Git; cần backup/restore có kiểm soát.

Backup Development, tránh redirect nhị phân qua PowerShell:

```powershell
docker compose exec postgres pg_dump -U peoplebase -d peoplebase -Fc -f /tmp/peoplebase.dump
docker compose cp postgres:/tmp/peoplebase.dump ../peoplebase-backup.dump
docker compose exec postgres rm /tmp/peoplebase.dump
```

Production thêm `-f compose.prod.yaml`. Giữ dump ngoài Git và kiểm soát quyền truy cập; restore chỉ vào đích đã xác minh, không ghi đè dữ liệu đang dùng.
Nếu Flyway checksum lỗi, kiểm tra checkout/volume; không sửa migration baseline, chạy repair hoặc đổi `ddl-auto=update` để bỏ qua.
Email hiện hỗ trợ SMTP kiểm thử theo source; cấu hình này không bổ sung SMTP thật.

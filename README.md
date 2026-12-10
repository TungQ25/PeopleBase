# PeopleBase

Modular Monolith: Spring Boot/Java 21, React/TypeScript/Vite, PostgreSQL 18.4 và Flyway. Development và Production đều build, chạy và kiểm thử trong Docker. Host chỉ cần Git, Docker Desktop với Linux containers/WSL 2, Docker Compose hỗ trợ `--wait` và IDE tùy chọn; không cần JDK, Maven, Node.js hoặc PostgreSQL.

Các lệnh dùng PowerShell tại gốc repository; Bash dùng cùng lệnh Docker. Docker CLI và credential helper phải có trong `PATH`. Lần đầu cần mạng tới Docker Hub, Maven Central và npm registry.

## Chuẩn bị

```powershell
git clone https://github.com/TungQ25/PeopleBase.git
cd PeopleBase
Copy-Item .env.example .env
```

Điền password PostgreSQL riêng vào `POSTGRES_PASSWORD`; `APP_JWT_SECRET` cần base64 của ít nhất 32 byte ngẫu nhiên. Tạo JWT secret bằng password manager hoặc PowerShell:

```powershell
$bytes = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($bytes)
[Convert]::ToBase64String($bytes)
$rng.Dispose()
```

Muốn bootstrap SYSTEM_OWNER, điền cả `APP_SYSTEM_OWNER_USERNAME` và `APP_SYSTEM_OWNER_PASSWORD`; để trống cả hai nếu không bootstrap. Source chỉ tạo khi chưa có SYSTEM_OWNER. Docker không cung cấp tài khoản mặc định hoặc thay RBAC.

Compose đọc `.env`, không cần nạp vào shell. Có thể dùng `.env.prod` riêng với `--env-file .env.prod` trong mọi lệnh production để tách credential/JWT. Không commit file đã điền, không đưa secret vào source/image. Dùng `config --quiet` để tránh in secret.

## Full Docker Development

```powershell
docker compose config --quiet
docker compose up -d --build --wait --wait-timeout 360
docker compose ps
docker compose logs -f backend frontend
```

Theo `.env.example`: frontend <http://localhost:5173>, API <http://localhost:8080/api>, health <http://localhost:8080/actuator/health>. Database cho IDE/client: `localhost:15432`, database/user `peoplebase`, password trong `.env`. Cổng host 15432 tránh PostgreSQL local đang chiếm 5432 trên máy thiết lập; container vẫn dùng 5432. Có thể đổi `DB_PORT`, `BACKEND_PORT`, `DEV_FRONTEND_PORT`; cập nhật `DEV_FRONTEND_URL` nếu đổi frontend port.

Trình duyệt gọi `/api/...` cùng origin; Vite proxy tới `backend:8080`. Backend dùng `postgres:5432`. Compose bên ngoài chờ database healthy rồi backend healthy; Spring Boot Compose Integration bị tắt. Không Docker socket/Docker-in-Docker.

Source backend/frontend bind mount vào service tương ứng. `target`, Maven cache, `node_modules` Linux và npm cache dùng named volumes, không dùng artifacts Windows trên host. Container dev chạy root để ghi cache và hỗ trợ IDE; runtime Production dùng cấu hình riêng.

Frontend hỗ trợ HMR. Sửa React/CSS trong IDE, lưu và quan sát trình duyệt. Compose mặc định không polling; `.env.example` bật `VITE_USE_POLLING=true` vì kiểm thử NTFS/WSL2 trên máy này cần polling. Nếu checkout nằm trên filesystem có native file events (như WSL), đổi thành `false` để giảm CPU, rồi `docker compose up -d frontend`.

Backend kiểm tra checksum `src/main` mỗi 2 giây, chạy Maven compile khi source/resource đổi, cập nhật `.reloadtrigger` sau compile thành công để DevTools restart. Compile lỗi giữ ứng dụng cũ chạy; sửa/lưu lại để retry. Xem logs `Source changed`, `Compile complete` và lần `Started PeoplebaseApiApplication` mới. Nếu xóa/đổi tên class để lại artifact, dùng clean build khi backend đã dừng.

## IDE và debug

Có thể giữ IDE hiện tại để sửa file, dùng Docker terminal và remote debugger. IntelliJ: Remote JVM Debug tới `localhost:5005`. Để có Java language server mà không cài JDK host, dùng cấu hình VS Code Dev Container có sẵn.

VS Code: cài **Dev Containers** trên host, mở repository, chọn **Dev Containers: Reopen in Container**, rồi **PeopleBase Backend** hoặc **PeopleBase Frontend**. Hai cấu hình `.devcontainer/` tái sử dụng đúng Compose services. Backend có JDK 21/Java extension pack; frontend có TypeScript IntelliSense/ESLint. Mỗi service mở một cửa sổ. Terminal container: backend dùng `/opt/maven-wrapper/mvnw`, frontend dùng `npm`. Đóng IDE không dừng stack (`shutdownAction=none`).

Chỉ bật JDWP và publish localhost khi cần debug:

```powershell
docker compose -f compose.yaml -f compose.debug.yaml up -d backend
```

Attach IDE host tới `localhost:5005` (hoặc `DEBUG_PORT`); VS Code trong backend container dùng cổng nội bộ 5005. Java attach config: `type: java`, `request: attach`, `hostName: localhost`, `port: 5005`. Khi xong:

```powershell
docker compose up -d --force-recreate backend
```

Compose bình thường không publish debug port hoặc bật agent; không dùng overlay với Production.

## Tests và dependencies trong Docker

```powershell
docker compose exec backend /opt/maven-wrapper/mvnw -B -ntp -Dtest=PeoplebaseApiApplicationTests test
docker compose exec frontend npm run lint
docker compose exec frontend npm run build
docker compose exec frontend node --test tests/dashboard.test.mjs tests/permissions.test.mjs tests/session.test.mjs
```

Context test trên dùng H2 tự chứa. Chọn đúng class cho task; PostgreSQL suites có guard riêng, cần database/project/volume test riêng. Không chạy persistence suites vào database dev/production.

Maven cache `/root/.m2` được giữ qua restart/recreate. Sau đổi POM, restart backend để Maven resolve; đổi Wrapper/dev script cần rebuild image. Không chạy compiler/test song song watcher nếu cùng ghi `target`; clean hoặc test lớn dùng one-off khi backend đã dừng:

```powershell
docker compose stop backend
docker compose run --rm --no-deps --entrypoint sh backend -c 'find target -mindepth 1 -delete; /opt/maven-wrapper/mvnw -B -ntp test -Dtest=PeoplebaseApiApplicationTests'
docker compose up -d --build backend
```

Frontend so checksum package/lockfile với marker trong `node_modules` khi startup: đổi lockfile thì tự `npm ci`, không đổi thì dùng cache. Sau kéo lockfile mới: `docker compose restart frontend`. Thêm dependency từ container, thay `PACKAGE` bằng package thực sự được task cho phép:

```powershell
docker compose stop frontend
docker compose run --rm --no-deps --entrypoint npm frontend install PACKAGE
docker compose up -d frontend
```

Lệnh trên cập nhật package/lockfile qua bind mount. Không cài npm dependencies trên host để thay volume Linux. Package/lock không khớp làm `npm ci` thất bại; sửa bằng npm trong container.

## Full Docker Production

Bản đóng gói phục vụ demo/nền tảng triển khai, chưa deploy server thật. Có thể thêm `--env-file .env.prod`; dưới đây dùng `.env`:

```powershell
docker compose -f compose.prod.yaml config --quiet
docker compose -f compose.prod.yaml up -d --build --wait --wait-timeout 240
docker compose -f compose.prod.yaml ps
```

Frontend <http://localhost:8081> (`PROD_FRONTEND_PORT`), `PROD_FRONTEND_URL` phải khớp nếu đổi. Nginx phục vụ static assets/SPA và proxy nguyên `/api/...` tới `backend:8080`, phân giải lại Docker DNS sau backend recreate. Chỉ frontend publish localhost; backend/database chỉ có cổng nội bộ.

Backend multi-stage build bằng JDK 21/Wrapper; runtime JRE 21, app JAR và curl healthcheck, user non-root. Frontend build bằng Node 24/npm từ lockfile; runtime Nginx/static assets, không Node/node_modules. Không source bind mount, DevTools, HMR hoặc remote debug. Flyway migrate/validate khi startup, Hibernate giữ `ddl-auto=validate`.

```powershell
docker compose -f compose.prod.yaml exec backend curl -fsS http://127.0.0.1:8080/actuator/health
docker compose -f compose.prod.yaml exec postgres pg_isready -U peoplebase -d peoplebase
docker compose -f compose.prod.yaml logs --tail 100
```

## Dừng và cập nhật source

```powershell
docker compose stop
docker compose start
docker compose up -d --build --wait --wait-timeout 360
# Bỏ container/network, giữ nguyên volume:
docker compose down
docker compose up -d --wait --wait-timeout 360
```

Production dùng cùng lệnh với `-f compose.prod.yaml`. `restart` không áp dụng `.env` mới, dùng `up -d`. Trước cập nhật GitHub: `git status`, bảo toàn thay đổi, rồi `git pull --ff-only` khi working tree phù hợp. Development rebuild khi Dockerfile/Wrapper/dev script đổi, restart frontend khi lockfile đổi; Production luôn `up -d --build --wait`. `Ctrl+C` thoát theo dõi logs.

## Dữ liệu và backup

Development: project `peoplebase`, network `peoplebase_default`, database volume `peoplebase_postgres_data`. Production: `peoplebase-prod`, `peoplebase-prod_default`, `peoplebase-prod_postgres_data`. Không ghép hai file môi trường bằng nhiều `-f`; chỉ overlay debug được ghép với Development. Đổi `-p`/`COMPOSE_PROJECT_NAME` chọn volume khác: giữ tên project để dùng lại dữ liệu.

PostgreSQL 18.4 mount `/var/lib/postgresql`, cluster `/var/lib/postgresql/18/docker`. Restart/recreate giữ volume. Mật khẩu environment chỉ khởi tạo cluster mới; đổi `.env` không đổi role password trong cluster cũ. Không `down -v`, prune hoặc reset database để sửa lỗi.

```powershell
docker context show
docker compose ls --all
docker ps -a
docker volume ls
docker compose exec postgres psql -U peoplebase -d peoplebase -c "select version();"
docker compose exec postgres psql -U peoplebase -d peoplebase -c "select version, success from flyway_schema_history order by installed_rank;"
```

Ban đầu context `desktop-linux` không có PostgreSQL container/volume. File gốc chưa track đã dùng PostgreSQL 18.4/named volume; cấu hình mới giữ volume hiệu lực `peoplebase_postgres_data` theo project mặc định của repository. File `backend/compose.yaml` cũ dùng `latest`, không named volume. Không có dữ liệu Docker cũ cần chuyển tại context này; PostgreSQL local host vẫn được giữ. Nếu dữ liệu ở context/máy khác, giữ container/volume, kiểm tra image major/PGDATA và `docker inspect <container> --format '{{json .Mounts}}'`, backup trước khi chuyển. Volume ẩn danh không tự nối lại khi chuyển Compose.

Backup tránh redirect nhị phân qua PowerShell:

```powershell
docker compose exec postgres pg_dump -U peoplebase -d peoplebase -Fc -f /tmp/peoplebase.dump
docker compose cp postgres:/tmp/peoplebase.dump ../peoplebase-backup.dump
docker compose exec postgres rm /tmp/peoplebase.dump
```

Production thêm `-f compose.prod.yaml`. Giữ dump ngoài Git, kiểm soát quyền truy cập vì có thể chứa dữ liệu nhân sự. Restore chỉ vào database kiểm thử mới sau xác minh đích; không restore đè dữ liệu đang dùng.

## Xử lý lỗi

- Docker/credential helper không tìm thấy: thêm đúng thư mục `DockerDesktop/resources/bin` vào `PATH`, mở lại IDE/terminal. Daemon/permission lỗi: kiểm tra Desktop, Linux containers, context/quyền tài khoản.
- Port bị chiếm: đổi host port trong `.env`; không dừng PostgreSQL/service khác tự động. Kết nối nội bộ vẫn dùng tên service/port container.
- Backend unhealthy: xem logs compile/database/health; lần đầu tải dependencies có thể cần tăng timeout. Flyway checksum lỗi cần xác minh checkout/volume, không sửa migration hay bật `ddl-auto=update`.
- HMR không nhận file trên Windows: bật `VITE_USE_POLLING=true`, `up -d frontend`. Backend compile lỗi: sửa/lưu source để watcher retry.
- Cache cũ: restart frontend sau đổi lockfile; restart/rebuild backend khi POM/Wrapper đổi. Không dùng `target`/`node_modules` host thay cache Linux.
- DB authentication lỗi sau đổi `.env`: dùng credential khớp cluster hoặc quy trình quản trị đổi role password; giữ volume.
- Debug không mở: bật overlay và xem `Listening for transport dt_socket`; Production không có debug.
- Email: source hiện chỉ có SMTP kiểm thử loopback với địa chỉ `.test`; task không bổ sung SMTP thật.

Bằng chứng và giới hạn: [Docker setup report](docs/reports/DOCKER_SETUP_REPORT.md).

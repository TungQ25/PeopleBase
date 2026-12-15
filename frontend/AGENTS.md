# Hướng dẫn cho Frontend Agent

Áp dụng cùng quy tắc chung tại [AGENTS.md của repository](../AGENTS.md).

## Ngôn ngữ giao diện PeopleBase

Viết tiếng Việt có dấu ngay từ đầu cho mọi phân hệ mới, gồm cả điều hướng, trạng thái, thông báo, lỗi, nhãn trợ năng và chú thích. Dùng đúng [thuật ngữ dùng chung](src/locale/vi.ts) của PeopleBase V1.1. Giữ nguyên PeopleBase, Dashboard, HR, C&B, CEO và KPI. Câu riêng cho một màn hình có thể đặt tại component. Đưa nhãn dùng lại vào nhóm tương ứng trong từ điển.

Giữ mã kỹ thuật và log bằng tiếng Anh. Dùng [nhãn mã](src/locale/labels.ts) và [danh mục quyền](src/locale/permissions.ts) ở bước hiển thị. Luôn đặt giá trị gốc vào `option.value`, bộ lọc API và payload. Không dịch tên tùy chỉnh, mô tả hoặc nội dung do người dùng nhập. Định dạng số và ngày bằng `vi-VN`, giữ múi giờ gốc và giá trị biểu mẫu.

Tận dụng [thông báo lỗi](src/locale/errors.ts), HTTP status, fieldErrors và Retry-After. Giữ chi tiết lỗi chưa có bản dịch. Không dùng nội dung thông báo để suy ra nghiệp vụ. Không thay đổi quyền, logic, hợp đồng API hay dữ liệu để phục vụ bản dịch. Ưu tiên selector ổn định theo name, role và thuộc tính trợ năng. Kiểm tra dấu tiếng Việt và khả năng xuống dòng ở cả desktop và mobile.

## Stack và cấu trúc hiện có

[package.json](package.json) khai báo React/React DOM ^19.2.8, React Router DOM ^7.18.3, TypeScript ~6.0.2 và Vite ^8.2.0. Project dùng npm với [package-lock.json](package-lock.json). Kiểm lại package/lock trước khi thay dependency.

- [src/main.tsx](src/main.tsx) khởi tạo React StrictMode. [src/App.tsx](src/App.tsx) khai báo BrowserRouter, route và guard.
- [src/pages/](src/pages/) chứa màn hình. [src/components/](src/components/) chứa AppLayout, Common, Icon và các component chia sẻ.
- [AuthContext](src/context/AuthContext.tsx) quản lý session/account và refresh quyền bằng React Context/hooks. Các màn hình dùng local state/hooks cho form và dữ liệu.
- [src/api/](src/api/) chứa `client.ts`, `peoplebase.ts` và `session.ts`. Client dùng fetch, bearer token, ApiRequestError/fieldErrors và handler phiên theo token gửi request.
- [src/routes/](src/routes/) chứa guard và kiểm visibility dựa trên grant. [src/dashboard/](src/dashboard/) chứa widget catalog/selector.
- [src/types.ts](src/types.ts) định nghĩa type dữ liệu, [src/utils/](src/utils/) chứa helper đang dùng.
- Form hiện dùng state, validation HTML và `fieldErrors` từ API. Tái dùng pattern của màn hình và kiểm cả server validation khi submit.
- Styling dùng CSS trong [src/index.css](src/index.css) và [src/App.css](src/App.css), gồm token, component class và responsive breakpoint.

## Quy tắc sử dụng Figma Export

- Ưu tiên sử dụng Figma Export đã giải nén. Nếu chỉ có ZIP, giải nén một lần trước khi truy xuất.
- Mỗi UI-ID được lưu trong một thư mục độc lập, giữ nguyên cấu trúc package.
- Khi cập nhật thiết kế, thay thế package tương ứng; không trộn dữ liệu giữa các phiên export.
- Dùng package độc lập của đúng UI-ID làm tham chiếu bố cục. Đọc `AGENTS.md` trong package và `ui-index.json` để xác định cấu trúc, phạm vi và đường dẫn tài liệu. Với snapshot cũ thiếu `ui-index.json`, dùng `master-index.json` và index màn hình tương ứng để tìm UI-ID, xác định visibility và chọn wireframe trong [Figma Export](../docs/design/figma-export/).
- Ưu tiên `agent-context.md` nếu có, rồi dùng Markdown Spec và PNG Preview của wireframe liên quan. Chỉ truy xuất Structure JSON hoặc Native JSON khi các tài liệu đó thiếu thông số cần thiết. Dùng script lọc theo `nodeId` hoặc tham chiếu `nativeRef` nếu có để lấy đúng node, layout, kích thước hoặc thuộc tính. Chỉ đưa kết quả đã lọc vào context.
- Chỉ mở SVG, asset hoặc metadata được tham chiếu trực tiếp và cần cho task. Chỉ đọc manifest, checkpoint hoặc thông tin ghép part khi cần xác minh tính đầy đủ của package.
- Tái sử dụng Sidebar, Header và shared components trong AppLayout, Common và các component hiện có. Theo [DESIGN_SYSTEM.md](../docs/design/DESIGN_SYSTEM.md) về theme, layout, spacing, typography, màu sắc, component và interaction.
- Figma cung cấp tham chiếu bố cục. Xác định Business Rule, Permission, Scope, Eligibility và API từ đặc tả nghiệp vụ V1.1, Hybrid RBAC và API Contract đã xác minh. Không suy diễn các yêu cầu này hoặc trạng thái triển khai từ wireframe.

## Giao diện và visibility

Tra [UI Visibility V1.1](../docs/design/specifications/AGENT_UI_VISIBILITY_V1_1.md) khi cần kiểm visibility và [catalog Sidebar](src/routes/navigation.ts) khi làm điều hướng. Với Dashboard, chỉ đọc phần liên quan của [Guide UI-02](../docs/design/figma-export/UI-02_Dashboard/AGENT_DASHBOARD_GUIDE.md) và [Fields UI-02](../docs/design/figma-export/UI-02_Dashboard/dashboard-fields.v1.1.json). Tra ID widget và giới hạn hiển thị trong [catalog frontend](src/dashboard/widgetCatalog.json).

Bảo toàn responsive behavior, keyboard/focus, semantic label và accessibility. Xử lý loading, empty, error và success phù hợp.

UI visibility và route guard dùng grant để điều hướng và hiển thị. Dựa vào Backend để thực thi quyền và kiểm Protected Target, eligibility trên request. Không hardcode nhóm Role hoặc mở scope từ một nguồn quyền khác.

Yêu cầu truy cập theo [S01–S10 V1.1](../docs/requirements/PeopleBase_Khao_sat_du_an_V1_1_Hybrid_RBAC.zip) và [changelog](../docs/requirements/CHANGELOG_V1_1.md). Khi tài liệu khác với implementation, đối chiếu yêu cầu V1.1, source và API đã xác minh rồi báo chênh lệch.

Giữ đóng widget hoặc route khi chưa xác minh được quyền hay ý nghĩa dữ liệu. Phân biệt ghi chú thiết kế với Technical HOLD theo [hướng dẫn chung](../docs/design/specifications/README.md). Không thay dữ liệu chưa có bằng số 0.

## API integration và session

Xác minh endpoint, method, DTO/response và error contract từ controller/DTO Backend hiện tại trước khi đổi [API functions](src/api/peoplebase.ts) và type. Không suy API từ bảng Database, tự tạo endpoint hoặc giả định response. Khi Backend chưa hỗ trợ, ghi dependency/blocker. Mock data chỉ dùng đúng phạm vi được yêu cầu.

Dùng [API client](src/api/client.ts) và `VITE_API_BASE_URL` theo [.env.example](.env.example). Giữ hành vi anonymous của login/activation/reset, xử lý 401 theo đúng token của request và kiểm lại session/grant khi context thay đổi. Không làm lỗi từ phiên cũ xóa phiên mới.

## Kiểm tra theo thay đổi

Chạy từ thư mục `frontend/`, dùng dependency theo package-lock. PowerShell trên Windows dùng `npm.cmd` để gọi npm. Các shell khác dùng `npm` với cùng tham số. Các script hiện có

~~~powershell
npm.cmd run dev
npm.cmd run build
npm.cmd run lint
npm.cmd run preview
~~~

`build` chạy `tsc -b && vite build`, gồm kiểm TypeScript theo [tsconfig](tsconfig.json). Có thể kiểm type riêng bằng `npm.cmd exec -- tsc -b`. `lint` dùng [ESLint config](eslint.config.js).

Test hiện có dùng Node test runner, có import TypeScript, dùng Node 24 như hướng dẫn project

~~~powershell
node --test tests/dashboard.test.mjs tests/permissions.test.mjs tests/session.test.mjs
~~~

Với thay đổi UI, kiểm màn hình, responsive và trạng thái dữ liệu/quyền liên quan. Nêu rõ giới hạn kiểm tra end-to-end khi API hoặc dữ liệu thật chưa có.

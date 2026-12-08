# Hướng dẫn cho Frontend Agent

Áp dụng cùng quy tắc chung tại [AGENTS.md của repository](../AGENTS.md).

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

Giữ stack/pattern hiện có. Chỉ thêm dependency hoặc đổi cấu trúc khi task cần và có căn cứ.

## Thiết kế và visibility

Đọc phần cần thiết trong [Design System](../docs/design/DESIGN_SYSTEM.md), [UI Visibility V1.1](../docs/design/specifications/AGENT_UI_VISIBILITY_V1_1.md) và [Figma Export](../docs/design/figma-export/) cho màn hình đang làm. [Master index](../docs/design/figma-export/99_Master_Index_p002_part-00005/master-index.json) giúp xác định export/UI-ID thực tế.

Với Dashboard, dùng [Dashboard guide](../docs/design/specifications/AGENT_DASHBOARD_GUIDE.md), [widget registry](../docs/design/specifications/dashboard-widgets.v1.1.json), [Dashboard visibility](../docs/design/specifications/dashboard-visibility.v1.1.json) và [Sidebar visibility](../docs/design/specifications/sidebar-visibility.v1.1.json). Đối chiếu preview/spec/structure của screen và shared Sidebar/Header tương ứng. Reference group trong Figma dùng cho nội dung/layout, quyền cần grant và Backend contract đã xác minh.

Ưu tiên tái dùng AppLayout, Common và component hiện có. Giữ layout, spacing, typography, màu sắc và interaction theo Design System. Bảo toàn responsive behavior, keyboard/focus, semantic label và accessibility. Xử lý loading, empty, error, success phù hợp. Không tự thiết kế lại UI hoặc tạo component trùng chức năng ngoài yêu cầu task.

## API integration và session

Xác minh endpoint, method, DTO/response và error contract từ controller/DTO Backend hiện tại trước khi đổi [API functions](src/api/peoplebase.ts) và type. Không suy API từ bảng Database, tự tạo endpoint hoặc giả định response. Khi Backend chưa hỗ trợ, ghi dependency/blocker. Mock data chỉ dùng đúng phạm vi được yêu cầu.

Dùng [API client](src/api/client.ts) và `VITE_API_BASE_URL` theo [.env.example](.env.example). Giữ hành vi anonymous của login/activation/reset, xử lý 401 theo đúng token của request và kiểm lại session/grant khi context thay đổi. Không làm lỗi từ phiên cũ xóa phiên mới.

UI visibility và route guard dùng để điều hướng/hiển thị. Backend vẫn phải kiểm Permission+Scope cùng nguồn, Protected Target và eligibility cho request thực tế. Không coi ẩn nút là thực thi quyền, không hardcode nhóm Role hoặc mở scope từ một nguồn quyền khác.

Yêu cầu truy cập theo [S01–S10 V1.1](../docs/requirements/PeopleBase_Khao_sat_du_an_V1_1_Hybrid_RBAC.zip) và [changelog](../docs/requirements/CHANGELOG_V1_1.md). Một số phần README Frontend còn mô tả Role-only hoặc lifecycle cũ, khi khác nhau hãy đối chiếu yêu cầu V1.1, source và API đã xác minh rồi báo chênh lệch.

Widget/quyền/route chưa có binding và data contract được duyệt cần giữ HOLD theo tài liệu thiết kế. Không thay dữ liệu chưa có bằng số 0 để coi tính năng đã hoạt động.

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

Chọn test liên quan, chạy build/typecheck/lint tương ứng thay đổi. Với UI, kiểm thêm màn hình, responsive và trạng thái dữ liệu/quyền liên quan. Nếu API hoặc dữ liệu thật chưa có, báo rõ phần chưa kiểm end-to-end. Giữ Backend ngoài phạm vi khi task chỉ giao Frontend.

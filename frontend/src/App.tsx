import { lazy, Suspense } from "react";
import { BrowserRouter, Navigate, Route, Routes } from "react-router-dom";
import { LoadingState } from "./components/Common";
import { AttendancePage } from "./pages/my-attendance/AttendancePage";
import "./App.css";
import { navigationItems } from "./routes/navigation";
import { UnderDevelopmentPage } from "./pages/UnderDevelopmentPage";
import { AuthProvider } from "./context/AuthContext";
import { AppLayout } from "./components/AppLayout";
import { ProtectedRoute, PermissionRoute, NavigationRoute } from "./routes/Guards";
import { LoginPage } from "./pages/LoginPage";
import { DashboardPage } from "./pages/DashboardPage";
import { OrganizationPage } from "./pages/OrganizationPage";
import { OrganizationDetailPage } from "./pages/OrganizationDetailPage";
import { EmployeesPage } from "./pages/EmployeesPage";
import { EmployeeFormPage } from "./pages/EmployeeFormPage";
import { EmployeeDetailPage } from "./pages/EmployeeDetailPage";
import { AccountsPage } from "./pages/AccountsPage";
import { AccountDetailPage } from "./pages/AccountDetailPage";
import { ProfilePage } from "./pages/ProfilePage";
import { AccountPasswordPage } from "./pages/AccountPasswordPage";
import { AccessPage } from "./pages/AccessPage";
import { ManagementLevelsPage } from "./pages/ManagementLevelsPage";
import { NotFoundPage } from "./pages/NotFoundPage";

const MyTasksPage = lazy(() => import("./pages/my-tasks/MyTasks"));
const KPIFoundationPage = lazy(() => import("./pages/kpi-foundation/KPIFoundationPage"));
const KPIAssignmentPage = lazy(() => import("./pages/kpi-assignment/KPIAssignmentPage"));
const KPIBonusPage = lazy(() => import("./pages/kpi-bonus/KPIBonusPage"));
const MyPerformancePage = lazy(() => import("./pages/my-performance/MyPerformancePage"));
const ResignationPage = lazy(() => import("./pages/ResignationPage"));
const ContractsPage = lazy(() => import("./pages/ContractsPage"));
const MyContractsPage = lazy(() => import("./pages/MyContractsPage"));
const TemporaryInactivePage = lazy(() => import("./pages/TemporaryInactivePage"));
const PersonnelChangesPage = lazy(() => import("./pages/PersonnelChangesPage").then(m => ({ default: m.PersonnelChangesPage })));
const Approvals = lazy(() => import("./pages/leave-requests/Approvals"));
const MyPayslips = lazy(() => import("./pages/payroll/MyPayslips"));
const Reports = lazy(() => import("./pages/reports/Reports"));
const Payroll = lazy(() => import("./pages/payroll-finance/PayrollWorkspace"));
const Policies = lazy(() => import("./pages/payroll-policies/Policies"));
const Overtime = lazy(() => import("./pages/overtime/Overtime"));
const LeavePage = lazy(() => import("./pages/leave-requests/LeavePage"));
const LeaveBalances = lazy(() => import("./pages/leave-balances/LeaveBalances"));
const Management = lazy(() => import("./pages/attendance/Management").then(m => ({ default: m.Management })));
const SchedulePage = lazy(() => import("./pages/schedules/SchedulePage").then(m => ({ default: m.SchedulePage })));

function App() {
  return (
    <BrowserRouter>
      <AuthProvider>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/activate" element={<AccountPasswordPage key="activate" mode="activate" />} />
          <Route path="/forgot-password" element={<AccountPasswordPage key="request-password" mode="request" />} />
          <Route path="/reset-password" element={<AccountPasswordPage key="reset-password" mode="reset" />} />
          <Route
            element={
              <ProtectedRoute>
                <AppLayout />
              </ProtectedRoute>
            }
          >
            <Route index element={<Navigate to="/dashboard" replace />} />
            <Route path="leave-approvals" element={<NavigationRoute id="leave-approvals"><Suspense fallback={<LoadingState label="Đang tải hàng đợi…" />}><Approvals /></Suspense></NavigationRoute>} />
            <Route path="my-payslips" element={<NavigationRoute id="my-payslips"><Suspense fallback={<LoadingState label="Đang tải phiếu lương…" />}><MyPayslips /></Suspense></NavigationRoute>} />
            <Route path="reports" element={<NavigationRoute id="reports"><Suspense fallback={<LoadingState label="Đang tải báo cáo…" />}><Reports /></Suspense></NavigationRoute>} />
            <Route path="payroll" element={<NavigationRoute id="payroll-management"><Suspense fallback={<LoadingState label="Đang tải kỳ lương…" />}><Payroll /></Suspense></NavigationRoute>} />
            <Route path="payroll-policies" element={<NavigationRoute id="payroll-policies"><Suspense fallback={<LoadingState label="Đang tải chính sách…" />}><Policies /></Suspense></NavigationRoute>} />
            <Route path="overtime" element={<NavigationRoute id="overtime-management"><Suspense fallback={<LoadingState label="Đang tải tăng ca…" />}><Overtime management /></Suspense></NavigationRoute>} />
            <Route path="my-overtime" element={<NavigationRoute id="my-overtime"><Suspense fallback={<LoadingState label="Đang tải tăng ca…" />}><Overtime /></Suspense></NavigationRoute>} />
            <Route path="my-leave" element={<NavigationRoute id="my-leave"><Suspense fallback={<LoadingState label="Đang tải đơn nghỉ…" />}><LeavePage /></Suspense></NavigationRoute>} />
            <Route path="leave-balances" element={<NavigationRoute id="leave-balances"><Suspense fallback={<LoadingState label="Đang tải quỹ nghỉ…" />}><LeaveBalances /></Suspense></NavigationRoute>} />
            <Route path="attendance" element={<NavigationRoute id="attendance-management"><Suspense fallback={<LoadingState label="Đang tải chấm công…" />}><Management /></Suspense></NavigationRoute>} />
            <Route path="my-attendance" element={<NavigationRoute id="my-attendance"><AttendancePage /></NavigationRoute>} />
            <Route path="work-schedules" element={<NavigationRoute id="work-schedules"><Suspense fallback={<LoadingState label="Đang tải lịch…" />}><SchedulePage /></Suspense></NavigationRoute>} />
            <Route path="dashboard" element={<NavigationRoute id="overview"><DashboardPage /></NavigationRoute>} />
            <Route
              path="departments"
              element={<NavigationRoute id="departments"><OrganizationPage key="departments" kind="department" /></NavigationRoute>}
            />
            <Route
              path="positions"
              element={<NavigationRoute id="positions"><OrganizationPage key="positions" kind="position" /></NavigationRoute>}
            />
            <Route path="profile" element={<NavigationRoute id="profile"><ProfilePage /></NavigationRoute>} />
            <Route path="departments/:id" element={<NavigationRoute id="departments" permission="organizationDetail"><OrganizationDetailPage key="department-detail" kind="department" /></NavigationRoute>} />
            <Route path="departments/:id/teams/:teamId" element={<NavigationRoute id="departments" permission="organizationDetail"><OrganizationDetailPage key="team-detail" kind="department" /></NavigationRoute>} />
            <Route path="positions/:id" element={<NavigationRoute id="positions"><OrganizationDetailPage key="position-detail" kind="position" /></NavigationRoute>} />
            <Route path="change-password" element={<AccountPasswordPage mode="change" />} />
            <Route path="access" element={<NavigationRoute id="roles"><AccessPage /></NavigationRoute>} />
            {["new","catalog","matrix","scopes","audit",":id",":id/edit",":id/permissions"].map(path => <Route key={path} path={`access/${path}`} element={<NavigationRoute id="roles"><AccessPage /></NavigationRoute>} />)}
            <Route path="management-levels" element={<NavigationRoute id="management-levels"><ManagementLevelsPage /></NavigationRoute>} />
            <Route path="management-levels/matrix" element={<NavigationRoute id="management-levels"><ManagementLevelsPage /></NavigationRoute>} />
            <Route path="management-levels/audit" element={<NavigationRoute id="management-levels"><ManagementLevelsPage /></NavigationRoute>} />
            <Route path="management-levels/:level" element={<NavigationRoute id="management-levels"><ManagementLevelsPage /></NavigationRoute>} />
            <Route path="management-levels/:level/edit" element={<NavigationRoute id="management-levels"><ManagementLevelsPage /></NavigationRoute>} />
            <Route
              path="employees"
              element={
                <NavigationRoute id="employees">
                  <EmployeesPage />
                </NavigationRoute>
              }
            />
            <Route
              path="employees/new"
              element={
                <NavigationRoute id="employees" permission="addEmployee">
                  <EmployeeFormPage />
                </NavigationRoute>
              }
            />
            <Route
              path="employees/:id"
              element={
                <NavigationRoute id="employees">
                  <EmployeeDetailPage />
                </NavigationRoute>
              }
            />
            <Route
              path="employees/:id/edit"
              element={
                <NavigationRoute id="employees">
                  <PermissionRoute route="editEmployee"><EmployeeFormPage /></PermissionRoute>
                </NavigationRoute>
              }
            />
            <Route
              path="accounts"
              element={
                <NavigationRoute id="accounts">
                  <AccountsPage />
                </NavigationRoute>
              }
            />
            <Route path="accounts/:id" element={<NavigationRoute id="accounts"><AccountDetailPage /></NavigationRoute>} />
            <Route path="my-tasks" element={<NavigationRoute id="my-tasks">
              <Suspense fallback={<LoadingState />}><MyTasksPage /></Suspense>
            </NavigationRoute>} />
            <Route path="my-contracts" element={<NavigationRoute id="my-contracts">
              <Suspense fallback={<LoadingState />}><MyContractsPage /></Suspense>
            </NavigationRoute>} />
            <Route path="contracts/:id?" element={<NavigationRoute id="contracts">
              <Suspense fallback={<LoadingState />}><ContractsPage /></Suspense>
            </NavigationRoute>} />
            <Route path="kpi-cycles" element={<NavigationRoute id="kpi-cycles"><Suspense fallback={<LoadingState />}><KPIFoundationPage /></Suspense></NavigationRoute>} />
            <Route path="kpi-reviews" element={<NavigationRoute id="kpi-reviews"><Suspense fallback={<LoadingState />}><KPIAssignmentPage /></Suspense></NavigationRoute>} />
            <Route path="kpi-bonus" element={<NavigationRoute id="kpi-bonus"><Suspense fallback={<LoadingState />}><KPIBonusPage /></Suspense></NavigationRoute>} />
            <Route path="my-performance" element={<NavigationRoute id="my-performance"><Suspense fallback={<LoadingState />}><MyPerformancePage /></Suspense></NavigationRoute>} />
            {["my-resignation", "resignations"].map(id =>
              <Route key={id} path={id + "/:id?"} element={<NavigationRoute id={id}>
                <Suspense fallback={<LoadingState />}><ResignationPage key={id} mine={id === "my-resignation"} /></Suspense>
              </NavigationRoute>} />)}
            {["temporary-inactive", "temporary-inactive/:id"].map(path =>
              <Route key={path} path={path} element={<NavigationRoute id="temporary-inactive">
                <Suspense fallback={<LoadingState />}><TemporaryInactivePage /></Suspense>
              </NavigationRoute>} />)}
            {["personnel-changes", "personnel-changes/:id", "personnel-changes/history/:employeeId"].map(path =>
              <Route key={path} path={path} element={<NavigationRoute id="personnel-changes">
                <Suspense fallback={<LoadingState />}><PersonnelChangesPage /></Suspense>
              </NavigationRoute>} />)}
            {navigationItems.filter((item) => item.availability !== "implemented").map((item) =>
              <Route key={item.id} path={item.to.slice(1)} element={<NavigationRoute id={item.id}><UnderDevelopmentPage id={item.id} /></NavigationRoute>} />)}
            <Route path="*" element={<NotFoundPage />} />
          </Route>
          <Route path="*" element={<Navigate to="/login" replace />} />
        </Routes>
      </AuthProvider>
    </BrowserRouter>
  );
}

export default App;

import { BrowserRouter, Navigate, Route, Routes } from "react-router-dom";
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
import { lazy, Suspense } from "react";
import { LoadingState } from "./components/Common";
import { EmployeeFormPage } from "./pages/EmployeeFormPage";
import { EmployeeDetailPage } from "./pages/EmployeeDetailPage";
import { AccountsPage } from "./pages/AccountsPage";
import { AccountDetailPage } from "./pages/AccountDetailPage";
import { ProfilePage } from "./pages/ProfilePage";
import { AccountPasswordPage } from "./pages/AccountPasswordPage";
import { AccessPage } from "./pages/AccessPage";
import { ManagementLevelsPage } from "./pages/ManagementLevelsPage";
import { NotFoundPage } from "./pages/NotFoundPage";

const MyTasksPage = lazy(() => import("./pages/PersonnelChangesPage").then(m => ({ default: m.MyTasksPage })));
const PersonnelChangesPage = lazy(() => import("./pages/PersonnelChangesPage").then(m => ({ default: m.PersonnelChangesPage })));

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

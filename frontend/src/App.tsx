import { BrowserRouter, Navigate, Route, Routes } from "react-router-dom";
import "./App.css";
import { AuthProvider } from "./context/AuthContext";
import { AppLayout } from "./components/AppLayout";
import { ProtectedRoute, PermissionRoute } from "./routes/Guards";
import { LoginPage } from "./pages/LoginPage";
import { DashboardPage } from "./pages/DashboardPage";
import { OrganizationPage } from "./pages/OrganizationPage";
import { EmployeesPage } from "./pages/EmployeesPage";
import { EmployeeFormPage } from "./pages/EmployeeFormPage";
import { EmployeeDetailPage } from "./pages/EmployeeDetailPage";
import { AccountsPage } from "./pages/AccountsPage";
import { AccountDetailPage } from "./pages/AccountDetailPage";
import { ProfilePage } from "./pages/ProfilePage";
import { AccountPasswordPage } from "./pages/AccountPasswordPage";
import { AccessPage } from "./pages/AccessPage";
import { NotFoundPage } from "./pages/NotFoundPage";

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
            <Route path="dashboard" element={<DashboardPage />} />
            <Route
              path="departments"
              element={<PermissionRoute route="departments"><OrganizationPage key="departments" kind="department" /></PermissionRoute>}
            />
            <Route
              path="positions"
              element={<PermissionRoute route="positions"><OrganizationPage key="positions" kind="position" /></PermissionRoute>}
            />
            <Route path="profile" element={<ProfilePage />} />
            <Route path="change-password" element={<AccountPasswordPage mode="change" />} />
            <Route path="access" element={<PermissionRoute route="access"><AccessPage /></PermissionRoute>} />
            <Route
              path="employees"
              element={
                <PermissionRoute route="employees">
                  <EmployeesPage />
                </PermissionRoute>
              }
            />
            <Route
              path="employees/new"
              element={
                <PermissionRoute route="addEmployee">
                  <EmployeeFormPage />
                </PermissionRoute>
              }
            />
            <Route
              path="employees/:id"
              element={
                <PermissionRoute route="employees">
                  <EmployeeDetailPage />
                </PermissionRoute>
              }
            />
            <Route
              path="employees/:id/edit"
              element={
                <PermissionRoute route="employees">
                  <PermissionRoute route="editEmployee"><EmployeeFormPage /></PermissionRoute>
                </PermissionRoute>
              }
            />
            <Route
              path="accounts"
              element={
                <PermissionRoute route="accounts">
                  <AccountsPage />
                </PermissionRoute>
              }
            />
            <Route path="accounts/:id" element={<PermissionRoute route="accounts"><AccountDetailPage /></PermissionRoute>} />
            <Route path="*" element={<NotFoundPage />} />
          </Route>
          <Route path="*" element={<Navigate to="/login" replace />} />
        </Routes>
      </AuthProvider>
    </BrowserRouter>
  );
}

export default App;

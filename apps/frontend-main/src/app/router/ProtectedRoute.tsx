import { Navigate, Outlet, useLocation } from "react-router-dom";
import { useAuthStore } from "@/entities/user";
import { ROUTES } from "@/shared/config";
import { saveReturnTo } from "@/shared/lib";

export const ProtectedRoute = () => {
  const authStatus = useAuthStore((state) => state.status);
  const location = useLocation();

  if (authStatus === 'idle' || authStatus === 'loading') {
    return null;
  }

  if (authStatus !== 'authenticated') {
    if (location.pathname !== ROUTES.MAIN) {
      saveReturnTo(location.pathname + location.search + location.hash);
    }
    return <Navigate to={ROUTES.PROJECTS.RECRUITMENT} replace />;
  }

  return <Outlet />;

};

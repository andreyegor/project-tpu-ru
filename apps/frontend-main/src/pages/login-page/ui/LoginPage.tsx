import { useCallback, useEffect, useRef } from "react";
import { useNavigate } from "react-router-dom";
import { useAuthStore } from "@/entities/user";
import { AuthStatusScreen, getAuthErrorMessage, pkceService } from "@/features/auth";
import { ROUTES } from "@/shared/config";

export const LoginPage = () => {
  const navigate = useNavigate();
  const startedRef = useRef(false);
  const authError = useAuthStore((state) => state.authError);
  const setAuthError = useAuthStore((state) => state.setAuthError);

  const startLogin = useCallback(() => {
    setAuthError(null);
    pkceService.startAuth().catch((error: unknown) => {
      console.error("Не удалось начать авторизацию:", error);
      setAuthError(getAuthErrorMessage(error));
    });
  }, [setAuthError]);

  useEffect(() => {
    if (authError || startedRef.current) {
      return;
    }
    startedRef.current = true;
    startLogin();
  }, [authError, startLogin]);

  const handleRetry = () => {
    startedRef.current = true;
    startLogin();
  };

  const handleGoToCatalog = () => {
    setAuthError(null);
    void navigate(ROUTES.PROJECTS.RECRUITMENT);
  };

  if (authError) {
    return (
      <AuthStatusScreen
        mode="error"
        error={authError}
        onRetry={handleRetry}
        onGoToCatalog={handleGoToCatalog}
      />
    );
  }

  return <AuthStatusScreen mode="redirecting" />;
};

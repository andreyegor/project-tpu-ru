import { useEffect, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { useLogin } from "../api/mutations";
import { pkceService } from "./pkce";
import { clearPrivateQueries } from "./clearPrivateQueries";
import { getAuthErrorMessage, INVALID_CALLBACK_ERROR } from "./getAuthErrorMessage";
import {
  getAuthStatus,
  getSwitchableRoles,
  useAuthStatus,
  useAuthStore,
  useMe,
  usePreferencesStore,
  type OAuthExchangeParams,
} from "@/entities/user";
import { ROUTES } from "@/shared/config";
import { consumeReturnTo } from "@/shared/lib";
import { queryClient, recordAuthSuccess, resetRefreshDeadCoolOff } from "@/shared/api";

export const useAuthBootstrap = () => {
  const navigate = useNavigate();
  const status = useAuthStore((state) => state.status);
  const isLoggedOut = useAuthStore((state) => state.isLoggedOut);
  const setStatus = useAuthStore((state) => state.setStatus);
  const setAuthError = useAuthStore((state) => state.setAuthError);
  const setIsExchangingOAuth = useAuthStore((state) => state.setIsExchangingOAuth);
  const {data: userData} = useMe(status === 'authenticated')
  const setPreferredRoleType = usePreferencesStore((state) => state.setPreferredRoleType);
  const loginMutation = useLogin();
  const callbackHandledRef = useRef(false);
  const [callbackParams, setCallbackParams] =
    useState<OAuthExchangeParams | null>(null);
  const searchParams = new URLSearchParams(window.location.search);
  const hasOAuthCallback =
    searchParams.has("code") && searchParams.has("state");

  const lastVisibilityCheckRef = useRef(0);

  useEffect(() => {
    const handleRefreshed = () => {
      setStatus("authenticated");
    };

    const handleUnauthorized = () => {
      clearPrivateQueries(queryClient);
      usePreferencesStore.getState().reset();
      setStatus("unauthenticated");
    };

    const handleStorage = (event: StorageEvent) => {
      if (event.key === "auth:logout_ts" && event.newValue) {
        clearPrivateQueries(queryClient);
        usePreferencesStore.getState().reset();
        setStatus("unauthenticated");
      }
    };

    const handleVisibilityChange = () => {
      if (document.visibilityState !== "visible") return;
      if (useAuthStore.getState().status !== "authenticated") return;
      const now = Date.now();
      if (now - lastVisibilityCheckRef.current < 10_000) return;
      lastVisibilityCheckRef.current = now;

      void getAuthStatus()
        .then((res) => {
          const cachedMe = queryClient.getQueryData<{ id?: string }>(["users", "auth", "me"]);
          if (cachedMe?.id && String(res.userID) !== String(cachedMe.id)) {
            clearPrivateQueries(queryClient);
            void queryClient.invalidateQueries({ queryKey: ["users", "auth", "me"] });
          }
        })
        .catch(() => {
          clearPrivateQueries(queryClient);
          usePreferencesStore.getState().reset();
          setStatus("unauthenticated");
        });
    };

    window.addEventListener("auth:refreshed", handleRefreshed);
    window.addEventListener("auth:unauthorized", handleUnauthorized);
    window.addEventListener("storage", handleStorage);
    window.addEventListener("focus", handleVisibilityChange);
    document.addEventListener("visibilitychange", handleVisibilityChange);

    return () => {
      window.removeEventListener("auth:refreshed", handleRefreshed);
      window.removeEventListener("auth:unauthorized", handleUnauthorized);
      window.removeEventListener("storage", handleStorage);
      window.removeEventListener("focus", handleVisibilityChange);
      document.removeEventListener("visibilitychange", handleVisibilityChange);
    };
  }, [setStatus]);

  useEffect(() => {
    if (userData?.roles) {
      const preferredRole = getSwitchableRoles(userData.roles).at(0)
      if (preferredRole) setPreferredRoleType(preferredRole.type)
    }
  }, [userData, setPreferredRoleType])

  useEffect(() => {
    if (!hasOAuthCallback) {
      return;
    }

    const parsedCallback = pkceService.parseCallback(window.location.search);
    if (!parsedCallback) {
      pkceService.clear();
      setIsExchangingOAuth(false);
      setAuthError(INVALID_CALLBACK_ERROR);
      setStatus("unauthenticated");
      navigate(ROUTES.LOGIN, { replace: true });
      return;
    }

    setCallbackParams(parsedCallback);
  }, [hasOAuthCallback, navigate, setAuthError, setIsExchangingOAuth, setStatus]);

  const shouldCheckSession =
    !isLoggedOut &&
    !hasOAuthCallback &&
    (status === "idle" || status === "loading");
  const authStatusQuery = useAuthStatus(shouldCheckSession);

  useEffect(() => {
    if (status === "idle" && shouldCheckSession) {
      setStatus("loading");
    }
  }, [setStatus, shouldCheckSession, status]);

  useEffect(() => {
    if (!shouldCheckSession) {
      return;
    }

    if (authStatusQuery.isSuccess) {
      recordAuthSuccess();
      resetRefreshDeadCoolOff();
      setStatus("authenticated");
      return;
    }

    if (authStatusQuery.isError) {
      setStatus("unauthenticated");
    }
  }, [
    authStatusQuery.isError,
    authStatusQuery.isSuccess,
    setStatus,
    shouldCheckSession,
  ]);

  useEffect(() => {
    if (!callbackParams || callbackHandledRef.current) {
      return;
    }

    callbackHandledRef.current = true;
    setAuthError(null);
    setIsExchangingOAuth(true);
    setStatus("loading");

    loginMutation.mutate(callbackParams, {
      onSuccess: () => {
        setIsExchangingOAuth(false);
        setAuthError(null);
        navigate(consumeReturnTo() ?? ROUTES.MAIN, { replace: true });
      },
      onError: (error) => {
        setIsExchangingOAuth(false);
        setAuthError(getAuthErrorMessage(error));
        setStatus("unauthenticated");
        navigate(ROUTES.LOGIN, { replace: true });
      },
    });
  }, [callbackParams, loginMutation, navigate, setAuthError, setIsExchangingOAuth, setStatus]);
};

import { useAuthStore } from "@/entities/user";
import { useAuthBootstrap } from "../lib/useAuthBootstrap";
import { useProactiveTokenRefresh } from "../lib/useProactiveTokenRefresh";
import { AuthStatusScreen } from "./AuthStatusScreen";

export const AuthBootstrapper = () => {
  useAuthBootstrap();
  useProactiveTokenRefresh();

  const isExchangingOAuth = useAuthStore((state) => state.isExchangingOAuth);

  return isExchangingOAuth ? <AuthStatusScreen mode="exchanging" overlay /> : null;
};

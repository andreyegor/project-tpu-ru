import { create } from 'zustand';

export type AuthStatus = 'idle' | 'loading' | 'authenticated' | 'unauthenticated';

export interface AuthErrorInfo {
  title: string;
  description: string;
}

interface AuthState {
  status: AuthStatus;
  setStatus: (status: AuthStatus) => void;
  isLoggedOut: boolean;
  setLoggedOut: (val: boolean) => void;
  authError: AuthErrorInfo | null;
  setAuthError: (error: AuthErrorInfo | null) => void;
  isExchangingOAuth: boolean;
  setIsExchangingOAuth: (val: boolean) => void;
}

export const useAuthStore = create<AuthState>((set) => ({
  status: 'idle',
  setStatus: (status) => set({ status }),
  isLoggedOut: false,
  setLoggedOut: (val) => set({ isLoggedOut: val }),
  authError: null,
  setAuthError: (authError) => set({ authError }),
  isExchangingOAuth: false,
  setIsExchangingOAuth: (isExchangingOAuth) => set({ isExchangingOAuth }),
}));
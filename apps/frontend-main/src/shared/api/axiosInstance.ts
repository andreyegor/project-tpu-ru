import type { InternalAxiosRequestConfig } from "axios";
import axios, { AxiosError } from "axios";
import { ENDPOINTS } from "../config";
import { isTerminalRefreshFailure, refreshSession } from "./refreshSession";

export const axiosInstance = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL,
  withCredentials: true,
});

export interface FailedRequest {
  resolve: () => void;
  reject: (error: unknown) => void;
}

let isRefreshing = false;
let failedQueue: FailedRequest[] = [];

const processQueue = (error: unknown = null) => {
  failedQueue.forEach((prom) => {
    if (error) {
      prom.reject(error);
    } else {
      prom.resolve();
    }
  });
  failedQueue = [];
};

/**
 * Сессия сменилась (login-обмен, logout). Запросы, ждавшие в очереди на рефреш,
 * принадлежали прошлому пользователю — переигрывать их под новыми куками
 * нельзя: мутация, задуманная A, исполнилась бы сессией B.
 */
export const rejectAuthQueue = (): void => {
  if (failedQueue.length === 0 && !isRefreshing) {
    return;
  }
  const queue = new Error("AUTH_SESSION_REPLACED");
  processQueue(queue);
};

interface ErrorResponseData {
  code?: string;
  msg?: string;
}

const isAuthFailure = (error: AxiosError): boolean => {
  const status = error.response?.status;
  if (status === 401) {
    return true;
  }
  if (status === 403) {
    // 403 без кода — это отказ в правах, а не смерть сессии: рефрешить
    // сессию по нему нельзя (лишний POST /auth/refresh и «молча мёртвые»
    // кнопки вместо честного «недостаточно прав»). Считаем сессию
    // истёкшей только по явному коду от бэкенда.
    const data = error.response?.data as ErrorResponseData | undefined;
    return data?.code === "AUTHORIZATION_FAILED";
  }
  return false;
};

const isAuthEndpoint = (url?: string): boolean => {
  if (!url) return false;
  return (
    url.includes(ENDPOINTS.REFRESH) ||
    url.includes(ENDPOINTS.LOGIN) ||
    url.includes(ENDPOINTS.LOGOUT) ||
    url.includes(ENDPOINTS.STATUS)
  );
};

const SESSION_DEAD_COOL_OFF_MS = 30_000;

let refreshDeadUntil = 0;

export const resetRefreshDeadCoolOff = (): void => {
  refreshDeadUntil = 0;
};

const isSessionDeadCoolOff = (): boolean => Date.now() < refreshDeadUntil;

axiosInstance.interceptors.response.use(
  (response) => response,
  async (error: AxiosError) => {
    const originalRequest = error.config as
      | (InternalAxiosRequestConfig & { _retry?: boolean })
      | undefined;

    if (
      !originalRequest ||
      originalRequest._retry ||
      isAuthEndpoint(originalRequest.url)
    ) {
      return Promise.reject(error);
    }

    if (isAuthFailure(error)) {
      if (isSessionDeadCoolOff()) {
        return Promise.reject(error);
      }

      if (isRefreshing) {
        return new Promise<void>((resolve, reject) => {
          failedQueue.push({ resolve, reject });
        })
          .then(() => {
            originalRequest._retry = true;
            return axiosInstance(originalRequest);
          })
          .catch((err) => Promise.reject(err));
      }

      originalRequest._retry = true;
      isRefreshing = true;

      try {
        await refreshSession();

        refreshDeadUntil = 0;
        window.dispatchEvent(new CustomEvent("auth:refreshed"));
        processQueue(null);
        return axiosInstance(originalRequest);
      } catch (refreshError) {
        if (isTerminalRefreshFailure(refreshError)) {
          refreshDeadUntil = Date.now() + SESSION_DEAD_COOL_OFF_MS;
          processQueue(refreshError);
          window.dispatchEvent(new CustomEvent("auth:unauthorized"));
        } else {
          // Сетевая ошибка/таймаут/5xx: сессия не мертва, ре-логин не нужен.
          processQueue(refreshError);
        }
        return Promise.reject(refreshError);
      } finally {
        isRefreshing = false;
      }
    }

    return Promise.reject(error);
  },
);


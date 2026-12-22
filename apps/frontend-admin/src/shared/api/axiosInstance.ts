import type { InternalAxiosRequestConfig } from "axios";
import axios, { AxiosError } from "axios";
import { ENDPOINTS } from "..";

const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || '/dev/api'

let onUnauthorizedHandler: (() => void) | null = null;

export const setOnUnauthorizedHandler = (handler: (() => void) | null) => {
  onUnauthorizedHandler = handler;
};

export const axiosInstance = axios.create({
  baseURL: API_BASE_URL,
  withCredentials: true,
  headers: {
    'Content-Type': 'application/json'
  },
  // Повторяющиеся ключи: status=A&status=B (не status[]=A).
  // Иначе бэкенд игнорирует фильтры-массивы и отдаёт полный total.
  paramsSerializer: {
    indexes: null
  }
})

export interface FailedRequest {
  resolve: (token: string | null) => void;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  reject: (error: any) => void;
}

let isRefreshing = false;
let failedQueue: FailedRequest[] = [];

// eslint-disable-next-line @typescript-eslint/no-explicit-any
const processQueue = (error: any, token: string | null = null) => {
  failedQueue.forEach((prom) => {
    if (error) {
      prom.reject(error);
    } else {
      prom.resolve(token);
    }
  });
  failedQueue = [];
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
    const data = error.response?.data as ErrorResponseData | undefined;
    return data?.code === 'AUTHORIZATION_FAILED';
  }
  return false;
};

const isAuthEndpoint = (url?: string) => {
  if (!url) return false;
  return (
    url.includes(ENDPOINTS.LOGIN) ||
    url.includes(ENDPOINTS.LOGOUT) ||
    url.includes(ENDPOINTS.REFRESH) ||
    url.includes(ENDPOINTS.STATUS)
  );
};

axiosInstance.interceptors.response.use(
  (response) => response,
  async (error: AxiosError) => {
    const originalRequest = error.config as
      | (InternalAxiosRequestConfig & { _retry?: boolean })
      | undefined;

    if (
      originalRequest &&
      isAuthFailure(error) &&
      !originalRequest._retry &&
      !isAuthEndpoint(originalRequest.url)
    ) {
      if (isRefreshing) {
        return new Promise((resolve, reject) => {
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
        await axios.post(
          `${API_BASE_URL}${ENDPOINTS.REFRESH}`,
          {},
          { withCredentials: true },
        );

        processQueue(null);
        return axiosInstance(originalRequest);
      } catch (refreshError) {
        processQueue(refreshError, null);
        onUnauthorizedHandler?.();
        return Promise.reject(refreshError);
      } finally {
        isRefreshing = false;
      }
    }

    return Promise.reject(error);
  },
);

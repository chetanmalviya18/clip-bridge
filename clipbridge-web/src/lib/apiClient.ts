import type {
  ApiErrorPayload,
  AuthResponse,
  DeviceResponse,
  DeviceTokenResponse,
  DeviceType,
  PairingCodeResponse,
  UserSummary,
} from '../types/auth';
import { resolveApiUrl } from './config';
import type {
  ClipContentType,
  ClipPageResponse,
  ClipPushResponse,
  ClipQueryFilters,
  ClipStatus,
  ClipUploadResponse,
  LiveClipItem,
} from '../types/clip';

export class ApiError extends Error {
  readonly status: number;
  readonly validationErrors?: Record<string, string>;

  constructor(status: number, message: string, validationErrors?: Record<string, string>) {
    super(message);
    this.status = status;
    this.validationErrors = validationErrors;
  }
}

let unauthorizedHandler: (() => void) | null = null;

export function setUnauthorizedHandler(handler: (() => void) | null): void {
  unauthorizedHandler = handler;
}

async function request<T>(
  path: string,
  options: RequestInit = {},
  token?: string | null,
): Promise<T> {
  const headers = new Headers(options.headers);
  if (options.body && !(options.body instanceof FormData) && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  if (token) {
    headers.set('Authorization', `Bearer ${token}`);
  }

  const response = await fetch(resolveApiUrl(path), { ...options, headers });

  if (response.status === 204) {
    return undefined as T;
  }

  const rawText = await response.text();
  const parsed = rawText ? (JSON.parse(rawText) as ApiErrorPayload | T) : null;

  if (!response.ok) {
    if (response.status === 401 && token && unauthorizedHandler) {
      unauthorizedHandler();
    }
    const errPayload = parsed as ApiErrorPayload | null;
    throw new ApiError(
      response.status,
      errPayload?.message || `Request failed with status ${response.status}`,
      errPayload?.validationErrors,
    );
  }

  return parsed as T;
}

export function detectBrowserDeviceName(): string {
  const ua = navigator.userAgent;
  let browser = 'Browser';
  if (ua.includes('Edg/')) browser = 'Edge';
  else if (ua.includes('Chrome/')) browser = 'Chrome';
  else if (ua.includes('Firefox/')) browser = 'Firefox';
  else if (ua.includes('Safari/')) browser = 'Safari';

  let os = 'Web';
  if (ua.includes('Android')) os = 'Android';
  else if (ua.includes('iPhone') || ua.includes('iPad')) os = 'iOS';
  else if (ua.includes('Windows')) os = 'Windows';
  else if (ua.includes('Mac OS')) os = 'macOS';
  else if (ua.includes('Linux')) os = 'Linux';

  return `${browser} on ${os}`;
}

export const authApi = {
  register(payload: { email: string; password: string; fullName: string }): Promise<AuthResponse> {
    return request<AuthResponse>('/api/v1/auth/register', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  login(payload: { email: string; password: string }): Promise<AuthResponse> {
    return request<AuthResponse>('/api/v1/auth/login', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  me(token: string): Promise<UserSummary> {
    return request<UserSummary>('/api/v1/auth/me', { method: 'GET' }, token);
  },
};

export const deviceApi = {
  registerCurrent(
    token: string,
    payload: { deviceName: string; deviceType: DeviceType; deviceUuid: string },
  ): Promise<DeviceTokenResponse> {
    return request<DeviceTokenResponse>(
      '/api/v1/devices/register-current',
      {
        method: 'POST',
        body: JSON.stringify(payload),
      },
      token,
    );
  },

  generatePairingCode(token: string): Promise<PairingCodeResponse> {
    return request<PairingCodeResponse>('/api/v1/devices/pairing-code', { method: 'POST' }, token);
  },

  pairWithCode(payload: {
    pairingCode: string;
    deviceName: string;
    deviceType: DeviceType;
    deviceUuid: string;
  }): Promise<DeviceTokenResponse> {
    return request<DeviceTokenResponse>('/api/v1/devices/pair', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  listDevices(token: string): Promise<DeviceResponse[]> {
    return request<DeviceResponse[]>('/api/v1/devices', { method: 'GET' }, token);
  },

  updatePreferences(
    token: string,
    deviceUuid: string,
    payload: { autoCopyEnabled: boolean; autoOpenUrls: boolean },
  ): Promise<DeviceResponse> {
    return request<DeviceResponse>(
      `/api/v1/devices/${encodeURIComponent(deviceUuid)}/preferences`,
      {
        method: 'PATCH',
        body: JSON.stringify(payload),
      },
      token,
    );
  },

  revokeDevice(token: string, deviceUuid: string): Promise<void> {
    return request<void>(
      `/api/v1/devices/${encodeURIComponent(deviceUuid)}`,
      { method: 'DELETE' },
      token,
    );
  },
};

export const clipApi = {
  pushClip(
    token: string,
    payload: { content: string; contentType?: ClipContentType; targetDeviceUuid?: string | null },
  ): Promise<ClipPushResponse> {
    return request<ClipPushResponse>(
      '/api/v1/clips/push',
      {
        method: 'POST',
        body: JSON.stringify(payload),
      },
      token,
    );
  },

  uploadScreenshot(
    token: string,
    file: File,
    targetDeviceUuid?: string | null,
  ): Promise<ClipUploadResponse> {
    const formData = new FormData();
    formData.append('file', file);
    if (targetDeviceUuid) {
      formData.append('targetDeviceUuid', targetDeviceUuid);
    }
    return request<ClipUploadResponse>(
      '/api/v1/clips/upload',
      {
        method: 'POST',
        body: formData,
      },
      token,
    );
  },

  async fetchImageBlobUrl(token: string, imageUrl: string): Promise<string> {
    const response = await fetch(resolveApiUrl(imageUrl), {
      headers: {
        Authorization: `Bearer ${token}`,
      },
    });
    if (!response.ok) {
      throw new ApiError(response.status, 'Failed to load clip screenshot');
    }
    const blob = await response.blob();
    return URL.createObjectURL(blob);
  },

  listClips(token: string, filters: ClipQueryFilters = {}): Promise<ClipPageResponse> {
    const params = new URLSearchParams();
    if (filters.status) params.set('status', filters.status);
    if (filters.type) params.set('type', filters.type);
    if (filters.isOverdue !== undefined) params.set('isOverdue', String(filters.isOverdue));
    if (filters.isPinned !== undefined) params.set('isPinned', String(filters.isPinned));
    if (filters.q && filters.q.trim()) params.set('q', filters.q.trim());
    if (filters.page !== undefined) params.set('page', String(filters.page));
    if (filters.size !== undefined) params.set('size', String(filters.size));
    const query = params.toString();
    return request<ClipPageResponse>(
      `/api/v1/clips${query ? `?${query}` : ''}`,
      { method: 'GET' },
      token,
    );
  },

  updateStatus(token: string, clipUuid: string, status: ClipStatus): Promise<LiveClipItem> {
    return request<LiveClipItem>(
      `/api/v1/clips/${encodeURIComponent(clipUuid)}/status`,
      {
        method: 'PATCH',
        body: JSON.stringify({ status }),
      },
      token,
    );
  },

  updatePin(token: string, clipUuid: string, pinned: boolean): Promise<LiveClipItem> {
    return request<LiveClipItem>(
      `/api/v1/clips/${encodeURIComponent(clipUuid)}/pin`,
      {
        method: 'PATCH',
        body: JSON.stringify({ pinned }),
      },
      token,
    );
  },

  deleteClip(token: string, clipUuid: string): Promise<void> {
    return request<void>(
      `/api/v1/clips/${encodeURIComponent(clipUuid)}`,
      { method: 'DELETE' },
      token,
    );
  },
};

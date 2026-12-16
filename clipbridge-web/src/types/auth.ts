export type DeviceType = 'DESKTOP_AGENT' | 'WEB_PWA';

export interface UserSummary {
  id: number;
  email: string;
  fullName: string;
  createdAt: string;
}

export interface AuthResponse {
  accessToken: string;
  user: UserSummary;
}

export interface DeviceTokenResponse {
  deviceToken: string;
  deviceUuid: string;
  userId: number;
  deviceName: string;
  deviceType: DeviceType;
}

export interface PairingCodeResponse {
  pairingCode: string;
  expiresInSeconds: number;
}

export interface DeviceResponse {
  deviceUuid: string;
  deviceName: string;
  deviceType: DeviceType;
  autoCopyEnabled: boolean;
  autoOpenUrls: boolean;
  online: boolean;
  lastSeenAt: string;
  createdAt: string;
}

export interface AuthSession {
  accessToken: string | null;
  deviceToken: string;
  deviceUuid: string;
  user: UserSummary;
}

export interface ApiErrorPayload {
  timestamp?: string;
  status: number;
  error?: string;
  message: string;
  path?: string;
  validationErrors?: Record<string, string>;
}

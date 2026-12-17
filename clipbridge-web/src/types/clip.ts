export type ClipContentType = 'URL' | 'COMMAND' | 'CODE' | 'IMAGE' | 'TEXT';

export type ClipStatus = 'UNOPENED' | 'OPENED' | 'APPLIED' | 'ARCHIVED';

export interface ClipMetadata {
  title?: string;
  description?: string;
  domain?: string;
  faviconUrl?: string;
  tags?: string[];
  imageUrl?: string;
  mimeType?: string;
  sizeBytes?: number;
}

export interface LiveClipItem {
  clipUuid: string;
  userId: number;
  sourceDeviceUuid: string;
  sourceDeviceName: string;
  targetDeviceUuid: string | null;
  contentType: ClipContentType;
  rawContent: string;
  contentHash: string;
  status: ClipStatus;
  isPinned?: boolean;
  isOverdue?: boolean;
  metadata: ClipMetadata;
  createdAt: string;
}

export interface ClipUpdateEvent {
  eventType: 'ENRICHED' | 'STATUS_UPDATED' | 'PIN_UPDATED' | 'OVERDUE' | 'DELETED';
  clipUuid: string;
  userId: number;
  status?: ClipStatus;
  isPinned?: boolean;
  isOverdue?: boolean;
  metadata?: ClipMetadata;
  openedAt?: string | null;
}

export interface ClipPushResponse {
  clipUuid: string | null;
  deduplicated: boolean;
}

export interface ClipUploadResponse {
  clipUuid: string | null;
  deduplicated: boolean;
  imageUrl: string | null;
}

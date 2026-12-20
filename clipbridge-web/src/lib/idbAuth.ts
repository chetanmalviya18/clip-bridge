import type { AuthSession } from '../types/auth';
import { API_BASE_URL } from './config';

const DB_NAME = 'clipbridge-db';
const DB_VERSION = 1;
const STORE_NAME = 'auth';
const SESSION_KEY = 'session';
const DEVICE_UUID_KEY = 'device-uuid';
const API_BASE_URL_KEY = 'api-base-url';

function openDatabase(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(DB_NAME, DB_VERSION);
    request.onupgradeneeded = () => {
      const db = request.result;
      if (!db.objectStoreNames.contains(STORE_NAME)) {
        db.createObjectStore(STORE_NAME);
      }
    };
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error ?? new Error('Failed to open IndexedDB'));
  });
}

async function idbGet<T>(key: string): Promise<T | null> {
  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, 'readonly');
    const store = tx.objectStore(STORE_NAME);
    const req = store.get(key);
    req.onsuccess = () => resolve((req.result as T | undefined) ?? null);
    req.onerror = () => reject(req.error ?? new Error('IndexedDB read failed'));
    tx.oncomplete = () => db.close();
  });
}

async function idbSet<T>(key: string, value: T): Promise<void> {
  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, 'readwrite');
    const store = tx.objectStore(STORE_NAME);
    const req = store.put(value, key);
    req.onerror = () => reject(req.error ?? new Error('IndexedDB write failed'));
    tx.oncomplete = () => {
      db.close();
      resolve();
    };
    tx.onerror = () => reject(tx.error ?? new Error('IndexedDB transaction failed'));
  });
}

async function idbDelete(key: string): Promise<void> {
  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, 'readwrite');
    const store = tx.objectStore(STORE_NAME);
    const req = store.delete(key);
    req.onerror = () => reject(req.error ?? new Error('IndexedDB delete failed'));
    tx.oncomplete = () => {
      db.close();
      resolve();
    };
    tx.onerror = () => reject(tx.error ?? new Error('IndexedDB transaction failed'));
  });
}

function generateUuid(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return 'web-' + Math.random().toString(36).slice(2) + '-' + Date.now().toString(36);
}

export async function getOrCreateDeviceUuid(): Promise<string> {
  const existing = await idbGet<string>(DEVICE_UUID_KEY);
  if (existing) {
    return existing;
  }
  const created = generateUuid();
  await idbSet(DEVICE_UUID_KEY, created);
  return created;
}

export async function loadAuthSession(): Promise<AuthSession | null> {
  return idbGet<AuthSession>(SESSION_KEY);
}

export async function saveApiBaseUrl(apiBaseUrl: string = API_BASE_URL): Promise<void> {
  await idbSet(API_BASE_URL_KEY, apiBaseUrl);
}

export async function saveAuthSession(session: AuthSession): Promise<void> {
  await idbSet(SESSION_KEY, session);
  await idbSet(API_BASE_URL_KEY, API_BASE_URL);
}

export async function clearAuthSession(): Promise<void> {
  await idbDelete(SESSION_KEY);
}

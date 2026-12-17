const DB_NAME = 'clipbridge-db';
const DB_VERSION = 1;
const STORE_NAME = 'auth';
const SESSION_KEY = 'session';

self.addEventListener('install', () => {
  self.skipWaiting();
});

self.addEventListener('activate', (event) => {
  event.waitUntil(self.clients.claim());
});

function readAuthTokenFromIndexedDb() {
  return new Promise((resolve) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_NAME)) {
        db.createObjectStore(STORE_NAME);
      }
    };
    req.onsuccess = () => {
      const db = req.result;
      try {
        const tx = db.transaction(STORE_NAME, 'readonly');
        const store = tx.objectStore(STORE_NAME);
        const getReq = store.get(SESSION_KEY);
        getReq.onsuccess = () => {
          const session = getReq.result;
          resolve(session ? session.deviceToken || session.accessToken || null : null);
        };
        getReq.onerror = () => resolve(null);
        tx.oncomplete = () => db.close();
      } catch {
        db.close();
        resolve(null);
      }
    };
    req.onerror = () => resolve(null);
  });
}

function buildSharedText(formData) {
  const title = (formData.get('title') || '').toString().trim();
  const text = (formData.get('text') || '').toString().trim();
  const url = (formData.get('url') || '').toString().trim();

  if (url && !text && !title) return url;
  if (url && text.includes(url)) return text;
  return [title, text, url].filter(Boolean).join('\n');
}

async function handleShareTarget(request) {
  const token = await readAuthTokenFromIndexedDb();
  if (!token) {
    return Response.redirect('/?shared=auth', 303);
  }

  try {
    const formData = await request.formData();
    const file = formData.get('file');

    if (file && typeof file === 'object' && 'size' in file && file.size > 0) {
      const uploadBody = new FormData();
      uploadBody.append('file', file);
      const res = await fetch('/api/v1/clips/upload', {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${token}`,
        },
        body: uploadBody,
      });
      return Response.redirect(res.ok ? '/?shared=ok' : '/?shared=error', 303);
    }

    const content = buildSharedText(formData);
    if (!content) {
      return Response.redirect('/?shared=error', 303);
    }

    const res = await fetch('/api/v1/clips/push', {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${token}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({ content }),
    });
    return Response.redirect(res.ok ? '/?shared=ok' : '/?shared=error', 303);
  } catch {
    return Response.redirect('/?shared=error', 303);
  }
}

self.addEventListener('fetch', (event) => {
  const url = new URL(event.request.url);
  if (url.pathname === '/share-target' && event.request.method === 'POST') {
    event.respondWith(handleShareTarget(event.request));
  }
});

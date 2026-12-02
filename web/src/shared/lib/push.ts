import { apiRequest, apiRequestVoid } from '@/shared/lib/api-client';

/**
 * Registro de Web Push (VAPID) do PWA:
 * obtém a chave pública VAPID (`GET /api/v1/push/vapid-public-key`), inscreve
 * o `PushManager` do Service Worker e envia `endpoint`, `p256dh` e `auth` para
 * `POST /api/v1/push/subscriptions`.
 */

export type PushPermission = 'unsupported' | 'default' | 'granted' | 'denied';

interface VapidPublicKeyResponse {
  readonly enabled: boolean;
  readonly publicKey: string | null;
}

const DEBUG = import.meta.env.DEV || import.meta.env.VITE_PUSH_DEBUG === 'true';

let webPushEndpoint: string | null = null;
let permission: PushPermission = 'unsupported';

export function isPushSupported(): boolean {
  return (
    typeof window !== 'undefined' &&
    'Notification' in window &&
    'serviceWorker' in navigator &&
    'PushManager' in window
  );
}

export function readPushPermission(): PushPermission {
  return permission;
}

/** Pede permissão e registra o navegador via Web Push (VAPID), uma vez por sessão. */
export async function startPushNotifications(): Promise<PushPermission> {
  if (!isPushSupported()) {
    permission = 'unsupported';
    return permission;
  }

  const current = Notification.permission as PushPermission;
  permission = current;
  if (permission === 'default') {
    permission = (await Notification.requestPermission().catch(
      () => 'denied' as const,
    )) as PushPermission;
  }
  if (permission !== 'granted') {
    return permission;
  }

  if (webPushEndpoint) {
    return permission;
  }

  try {
    const vapid = await apiRequest<VapidPublicKeyResponse>(
      '/api/v1/push/vapid-public-key',
      { method: 'GET' },
    );
    if (!vapid.enabled || !vapid.publicKey) {
      return permission;
    }

    const swRegistration = await navigator.serviceWorker.ready;
    let subscription = await swRegistration.pushManager.getSubscription();
    if (!subscription) {
      subscription = await swRegistration.pushManager.subscribe({
        userVisibleOnly: true,
        applicationServerKey: urlBase64ToUint8Array(vapid.publicKey),
      });
    }
    const json = subscription.toJSON();
    const p256dh = json.keys?.p256dh;
    const auth = json.keys?.auth;
    if (!subscription.endpoint || !p256dh || !auth) {
      return permission;
    }

    await apiRequestVoid('/api/v1/push/subscriptions', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        channel: 'WEB_PUSH',
        endpoint: subscription.endpoint,
        p256dh,
        auth,
      }),
    });
    webPushEndpoint = subscription.endpoint;
  } catch (error) {
    if (DEBUG) {
      console.warn('[push] falha ao registrar Web Push (VAPID):', error);
    }
  }
  return permission;
}

/** Remove a inscrição de push do servidor e cancela a subscription do SW (logout). */
export async function stopPushNotifications(): Promise<void> {
  const currentEndpoint = webPushEndpoint;

  webPushEndpoint = null;
  permission = isPushSupported() ? 'default' : 'unsupported';

  if (currentEndpoint) {
    await apiRequestVoid('/api/v1/push/subscriptions', {
      method: 'DELETE',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ endpoint: currentEndpoint }),
    }).catch(() => undefined);
    if ('serviceWorker' in navigator) {
      const sw = await navigator.serviceWorker.getRegistration().catch(() => undefined);
      const sub = await sw?.pushManager.getSubscription().catch(() => undefined);
      await sub?.unsubscribe().catch(() => undefined);
    }
  }
}

export function urlBase64ToUint8Array(base64String: string): Uint8Array<ArrayBuffer> {
  const padding = '='.repeat((4 - (base64String.length % 4)) % 4);
  const base64 = (base64String + padding).replace(/-/g, '+').replace(/_/g, '/');
  const raw = atob(base64);
  const buffer = new ArrayBuffer(raw.length);
  const output = new Uint8Array(buffer);
  for (let i = 0; i < raw.length; i += 1) {
    output[i] = raw.charCodeAt(i);
  }
  return output;
}

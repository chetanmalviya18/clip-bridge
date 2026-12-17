import { Client } from '@stomp/stompjs';
import type { ClipUpdateEvent, LiveClipItem } from '../types/clip';

export type StompConnectionState = 'connecting' | 'connected' | 'disconnected';

interface ConnectClipStompOptions {
  token: string;
  onClip: (clip: LiveClipItem) => void;
  onUpdate: (update: ClipUpdateEvent) => void;
  onStateChange: (state: StompConnectionState) => void;
}

export function connectClipStomp({
  token,
  onClip,
  onUpdate,
  onStateChange,
}: ConnectClipStompOptions): () => void {
  const wsProtocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  const brokerURL = `${wsProtocol}//${window.location.host}/ws-clip`;
  let heartbeatTimer: number | null = null;

  const clearHeartbeat = () => {
    if (heartbeatTimer !== null) {
      window.clearInterval(heartbeatTimer);
      heartbeatTimer = null;
    }
  };

  onStateChange('connecting');

  const client = new Client({
    brokerURL,
    connectHeaders: {
      Authorization: `Bearer ${token}`,
    },
    reconnectDelay: 3000,
    heartbeatIncoming: 10000,
    heartbeatOutgoing: 10000,
    onConnect: () => {
      onStateChange('connected');

      client.subscribe('/user/queue/clips', (frame) => {
        try {
          const parsed = JSON.parse(frame.body) as LiveClipItem;
          onClip(parsed);
        } catch {
          // Ignore malformed STOMP frames
        }
      });

      client.subscribe('/user/queue/updates', (frame) => {
        try {
          const parsed = JSON.parse(frame.body) as ClipUpdateEvent;
          onUpdate(parsed);
        } catch {
          // Ignore malformed update frames
        }
      });

      const sendHeartbeat = () => {
        if (client.connected) {
          client.publish({ destination: '/app/device.heartbeat', body: '{}' });
        }
      };

      sendHeartbeat();
      clearHeartbeat();
      heartbeatTimer = window.setInterval(sendHeartbeat, 15000);
    },
    onWebSocketClose: () => {
      clearHeartbeat();
      onStateChange('disconnected');
    },
    onStompError: () => {
      clearHeartbeat();
      onStateChange('disconnected');
    },
  });

  client.activate();

  return () => {
    clearHeartbeat();
    void client.deactivate();
  };
}

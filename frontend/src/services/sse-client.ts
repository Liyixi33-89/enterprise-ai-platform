/**
 * SSE 订阅：fetch + ReadableStream，按 Last-Event-ID 续传。
 * 断线只影响观察连接，不代表服务端取消运行。
 */

import { LEGACY_AI_BASE } from '@/services/api-client';
import { SseParser } from '@/services/sse-parser';

export type ConnectionState =
  | 'IDLE'
  | 'CONNECTING'
  | 'LIVE'
  | 'RECONNECTING'
  | 'CLOSED'
  | 'REAUTH_REQUIRED'
  | 'FORBIDDEN'
  | 'PROTOCOL_ERROR';

export interface RunEvent {
  readonly seq: number;
  readonly event: string;
  readonly payload: Readonly<Record<string, unknown>>;
}

export interface SubscribeOptions {
  readonly path: string;
  readonly getToken: () => string | null;
  readonly onEvent: (event: RunEvent) => void;
  readonly onStateChange: (state: ConnectionState) => void;
  readonly onUnauthorized?: () => void;
}

const MAX_ATTEMPTS = 3;

export function subscribeSse(options: SubscribeOptions): () => void {
  const controller = new AbortController();
  let closed = false;

  void (async () => {
    let lastId = 0;
    let attempt = 0;
    while (!closed) {
      const token = options.getToken();
      options.onStateChange(attempt === 0 ? 'CONNECTING' : 'RECONNECTING');
      try {
        const headers: Record<string, string> = { Accept: 'text/event-stream' };
        if (token) {
          headers.Authorization = `Bearer ${token}`;
        }
        if (lastId > 0) {
          headers['Last-Event-ID'] = String(lastId);
        }
        const response = await fetch(`${LEGACY_AI_BASE}${options.path}`, {
          headers,
          signal: controller.signal,
        });
        if (response.status === 401) {
          options.onStateChange('REAUTH_REQUIRED');
          options.onUnauthorized?.();
          return;
        }
        if (response.status === 403) {
          options.onStateChange('FORBIDDEN');
          return;
        }
        if (!response.ok || !response.body) {
          throw new Error(`SSE failed: ${response.status}`);
        }

        options.onStateChange('LIVE');
        attempt = 0;
        const reader = response.body.getReader();
        const decoder = new TextDecoder('utf-8');
        const parser = new SseParser();

        for (;;) {
          const { done, value } = await reader.read();
          if (done) {
            break;
          }
          for (const frame of parser.feed(decoder.decode(value, { stream: true }))) {
            const parsed = parseFrame(frame.id, frame.event, frame.data);
            if (!parsed) {
              options.onStateChange('PROTOCOL_ERROR');
              continue;
            }
            if (parsed.seq <= lastId) {
              continue;
            }
            if (parsed.seq !== lastId + 1) {
              options.onStateChange('PROTOCOL_ERROR');
            }
            lastId = parsed.seq;
            options.onEvent(parsed);
          }
        }
        return;
      } catch (error) {
        if (controller.signal.aborted || closed) {
          return;
        }
        console.warn('SSE interrupted', error);
      }
      attempt += 1;
      if (attempt > MAX_ATTEMPTS) {
        options.onStateChange('CLOSED');
        return;
      }
      await new Promise((resolve) => setTimeout(resolve, 500 * attempt));
    }
  })();

  return () => {
    closed = true;
    controller.abort();
    options.onStateChange('CLOSED');
  };
}

function parseFrame(id: string | undefined, event: string | undefined, data: string): RunEvent | null {
  const seq = id === undefined ? Number.NaN : Number(id);
  if (!Number.isInteger(seq) || seq < 1) {
    return null;
  }
  try {
    const payload = JSON.parse(data) as Record<string, unknown>;
    return { seq, event: event ?? String(payload.eventType ?? 'message'), payload };
  } catch {
    return null;
  }
}

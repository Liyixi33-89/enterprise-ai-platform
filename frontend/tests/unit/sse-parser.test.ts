import { describe, expect, it } from 'vitest';
import { SseParser } from '@/services/sse-parser';

const enc = (text: string): Uint8Array => new TextEncoder().encode(text);

function feedBytes(parser: SseParser, chunks: Uint8Array[]) {
  const decoder = new TextDecoder('utf-8');
  const frames = [];
  for (const chunk of chunks) {
    frames.push(...parser.feed(decoder.decode(chunk, { stream: true })));
  }
  frames.push(...parser.feed(decoder.decode()));
  return frames;
}

describe('SseParser', () => {
  it('解析 id/event/data', () => {
    const frames = new SseParser().feed('id: 1\nevent: message_start\ndata: {"a":1}\n\n');
    expect(frames[0]).toMatchObject({ id: '1', event: 'message_start', data: '{"a":1}' });
  });

  it('支持 CRLF 与多行 data', () => {
    const frames = new SseParser().feed('id: 2\r\nevent: x\r\ndata: a\r\ndata: b\r\n\r\n');
    expect(frames[0]?.data).toBe('a\nb');
  });

  it('中文多字节被拆分仍能还原', () => {
    const bytes = enc('id: 3\ndata: {"text":"知识库检索"}\n\n');
    const frames = feedBytes(new SseParser(), [bytes.slice(0, 20), bytes.slice(20)]);
    expect(frames[0]?.data).toBe('{"text":"知识库检索"}');
  });

  it('忽略注释与心跳', () => {
    const frames = new SseParser().feed(': ping\n\nid: 4\ndata: {}\n\n');
    expect(frames).toHaveLength(1);
  });

  it('未结束帧先缓存', () => {
    const parser = new SseParser();
    expect(parser.feed('id: 5\ndata: {"x":')).toHaveLength(0);
    expect(parser.feed('1}\n\n')[0]?.data).toBe('{"x":1}');
  });

  it('flush 输出尾帧', () => {
    const parser = new SseParser();
    parser.feed('id: 6\ndata: {"final":true}');
    expect(parser.flush()[0]?.data).toBe('{"final":true}');
    expect(parser.flush()).toHaveLength(0);
  });
});
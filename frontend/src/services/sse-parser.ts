/**
 * SSE 帧解析。只做协议解析：不假设一个网络 chunk 等于一个事件，
 * 多字节字符分片由调用方用 TextDecoder({stream:true}) 处理。
 */

export interface SseFrame {
  readonly id?: string;
  readonly event?: string;
  readonly data: string;
}

export class SseParser {
  private buffer = '';

  feed(chunk: string): SseFrame[] {
    this.buffer += chunk;
    const frames: SseFrame[] = [];
    let separator = findSeparator(this.buffer);
    while (separator !== -1) {
      const raw = this.buffer.slice(0, separator.index);
      this.buffer = this.buffer.slice(separator.index + separator.length);
      const frame = parseBlock(raw);
      if (frame) {
        frames.push(frame);
      }
      separator = findSeparator(this.buffer);
    }
    return frames;
  }

  flush(): SseFrame[] {
    if (this.buffer.trim() === '') {
      this.buffer = '';
      return [];
    }
    const frame = parseBlock(this.buffer);
    this.buffer = '';
    return frame ? [frame] : [];
  }
}

function findSeparator(buffer: string): { index: number; length: number } | -1 {
  const lf = buffer.indexOf('\n\n');
  const crlf = buffer.indexOf('\r\n\r\n');
  if (lf === -1 && crlf === -1) {
    return -1;
  }
  if (crlf !== -1 && (lf === -1 || crlf < lf)) {
    return { index: crlf, length: 4 };
  }
  return { index: lf, length: 2 };
}

function parseBlock(block: string): SseFrame | null {
  const lines = block.split(/\r\n|\n|\r/);
  let id: string | undefined;
  let event: string | undefined;
  const dataLines: string[] = [];

  for (const line of lines) {
    if (line === '' || line.startsWith(':')) {
      continue;
    }
    const colon = line.indexOf(':');
    const field = colon === -1 ? line : line.slice(0, colon);
    let value = colon === -1 ? '' : line.slice(colon + 1);
    if (value.startsWith(' ')) {
      value = value.slice(1);
    }
    if (field === 'id') {
      id = value;
    } else if (field === 'event') {
      event = value;
    } else if (field === 'data') {
      dataLines.push(value);
    }
  }

  if (dataLines.length === 0) {
    return null;
  }
  return {
    ...(id === undefined ? {} : { id }),
    ...(event === undefined ? {} : { event }),
    data: dataLines.join('\n'),
  };
}

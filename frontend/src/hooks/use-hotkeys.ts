/**
 * 键盘快捷键 Hook（ARCH-004 §16.1 可访问性 / F0.1 键盘）。
 *
 * 用法：`useHotkeys([{ combo: 'ctrl+k', handler: () => ... }])`
 * 注意：单字符快捷键在输入框/文本域中不触发（避免抢输入）。
 */
import { useEffect, useRef } from 'react';

export interface HotkeyBinding {
  /** 形如 'ctrl+k'、'shift+?'、'escape'、'/'（小写） */
  readonly combo: string;
  readonly handler: (event: KeyboardEvent) => void;
  /** 默认：输入元素内不触发。`true` 时即使焦点在输入框也触发（如 Ctrl+K）。 */
  readonly allowInInput?: boolean;
  /** 默认 preventDefault */
  readonly preventDefault?: boolean;
}

function normalizeCombo(event: KeyboardEvent): string {
  const parts: string[] = [];
  if (event.ctrlKey || event.metaKey) parts.push('ctrl');
  if (event.altKey) parts.push('alt');
  if (event.shiftKey) parts.push('shift');
  parts.push(event.key.toLowerCase());
  return parts.join('+');
}

function isEditableTarget(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false;
  const tag = target.tagName;
  return tag === 'INPUT' || tag === 'TEXTAREA' || target.isContentEditable === true;
}

export function useHotkeys(bindings: readonly HotkeyBinding[]): void {
  const ref = useRef(bindings);
  useEffect(() => {
    ref.current = bindings;
  });

  useEffect(() => {
    function onKeyDown(event: KeyboardEvent): void {
      const combo = normalizeCombo(event);
      for (const binding of ref.current) {
        if (binding.combo.toLowerCase() !== combo) continue;
        if (!binding.allowInInput && isEditableTarget(event.target)) continue;
        if (binding.preventDefault !== false) event.preventDefault();
        binding.handler(event);
        return;
      }
    }
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, []);
}
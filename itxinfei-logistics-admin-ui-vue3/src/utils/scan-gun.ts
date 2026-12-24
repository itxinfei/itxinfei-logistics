/**
 * PC 端 USB 扫码枪（HID 键盘模式）接收工具。
 *
 * 约定：扫码枪输出可打印 ASCII 字符流并以 Enter 结尾，相邻按键间隔 < thresholdMs。
 * 两条通道共用 submit()，保证重复抑制与归一化口径一致：
 *   1. 专用扫码输入框：业务页绑定 @keyup.enter 后调用 submit()；
 *   2. 全局快速输入识别：焦点不在专用扫码框时也能接收，避免扫码内容误入其它输入框。
 *
 * 阈值 20ms 为通用起步值，须按现场扫码枪型号实测校准。
 */

export interface ScanGunOptions {
  /** 相邻字符最大间隔（毫秒），默认 20 */
  thresholdMs?: number;
  /** 判定为扫码的最短字符数，默认 6 */
  minLength?: number;
  /** 重复抑制窗口（毫秒），默认 2000 */
  duplicateWindowMs?: number;
  /** 专用扫码输入框，命中全局识别时跳过该元素（由输入框自身 Enter 处理） */
  getScanInput?: () => HTMLElement | null;
  /** 识别到新的有效扫码内容 */
  onScan: (code: string) => void;
  /** 重复扫码 */
  onDuplicate?: (code: string) => void;
  /** 内容不符合单号/手机号形态 */
  onInvalid?: (code: string) => void;
}

const INVISIBLE_CHARS = /[\u0000-\u001F\u007F-\u009F\u00A0\u200B-\u200F\u202A-\u202E\u2060-\u206F\uFEFF]/g;
const PRINTABLE_ASCII = /^[\x20-\x7E]$/;
const CODE_CHARS = /^[A-Za-z0-9._-]+$/;

/** 去首尾空白与零宽/不可见字符 */
export function normalizeScanCode(raw: string): string {
  return raw.replace(INVISIBLE_CHARS, "").trim();
}

/** 单号/手机号形态：纯字母数字（可含 . _ -），长度不小于 minLength */
export function isScanLikeCode(code: string, minLength = 6): boolean {
  return code.length >= minLength && CODE_CHARS.test(code);
}

export class ScanGunMonitor {
  private readonly thresholdMs: number;
  private readonly minLength: number;
  private readonly duplicateWindowMs: number;
  private readonly getScanInput?: () => HTMLElement | null;
  private readonly onScan: (code: string) => void;
  private readonly onDuplicate?: (code: string) => void;
  private readonly onInvalid?: (code: string) => void;

  private buffer = "";
  private lastCharAt = 0;
  private composing = false;
  private lastAcceptedCode = "";
  private lastAcceptedAt = 0;
  private attached = false;

  private readonly handleKeyDown = (event: KeyboardEvent): void => {
    // 中文输入法组合期间不判定为扫码
    if (this.composing || event.isComposing || event.keyCode === 229) return;
    // 组合键（复制/粘贴/快捷键）不参与快速字符流
    if (event.ctrlKey || event.metaKey || event.altKey) {
      this.resetBuffer();
      return;
    }

    const target = event.target as HTMLElement | null;
    const scanInput = this.getScanInput?.();
    if (scanInput && target === scanInput) {
      // 专用扫码框由 v-model 收字符、@keyup.enter 提交，避免与全局识别重复触发
      this.resetBuffer();
      return;
    }

    if (event.key === "Enter") {
      const now = performance.now();
      const isFastBurst =
        this.buffer.length >= this.minLength &&
        this.lastCharAt > 0 &&
        now - this.lastCharAt <= this.thresholdMs;
      const code = this.buffer;
      this.resetBuffer();
      if (!isFastBurst) return;

      // 若焦点在其它输入框，清掉误入的扫码字符并同步 v-model
      if (target instanceof HTMLInputElement || target instanceof HTMLTextAreaElement) {
        if (target.value.endsWith(code)) {
          target.value = target.value.slice(0, target.value.length - code.length);
          target.dispatchEvent(new Event("input", { bubbles: true }));
        }
      }
      event.preventDefault();
      event.stopPropagation();
      this.submit(code);
      return;
    }

    if (event.key.length === 1 && PRINTABLE_ASCII.test(event.key)) {
      const now = performance.now();
      if (this.buffer.length === 0 || now - this.lastCharAt <= this.thresholdMs) {
        this.buffer += event.key;
      } else {
        this.buffer = event.key;
      }
      this.lastCharAt = now;
      return;
    }

    this.resetBuffer();
  };

  private readonly handleCompositionStart = (): void => {
    this.composing = true;
    this.resetBuffer();
  };

  private readonly handleCompositionEnd = (): void => {
    this.composing = false;
    this.resetBuffer();
  };

  constructor(options: ScanGunOptions) {
    this.thresholdMs = options.thresholdMs ?? 20;
    this.minLength = options.minLength ?? 6;
    this.duplicateWindowMs = options.duplicateWindowMs ?? 2000;
    this.getScanInput = options.getScanInput;
    this.onScan = options.onScan;
    this.onDuplicate = options.onDuplicate;
    this.onInvalid = options.onInvalid;
  }

  attach(): void {
    if (this.attached) return;
    // 捕获阶段优先于页面自身的 Enter 提交逻辑
    document.addEventListener("keydown", this.handleKeyDown, true);
    document.addEventListener("compositionstart", this.handleCompositionStart, true);
    document.addEventListener("compositionend", this.handleCompositionEnd, true);
    this.attached = true;
  }

  dispose(): void {
    if (!this.attached) return;
    document.removeEventListener("keydown", this.handleKeyDown, true);
    document.removeEventListener("compositionstart", this.handleCompositionStart, true);
    document.removeEventListener("compositionend", this.handleCompositionEnd, true);
    this.resetBuffer();
    this.attached = false;
  }

  /** 统一提交入口：专用扫码框与全局识别都走这里 */
  submit(raw: string): boolean {
    const code = normalizeScanCode(raw);
    if (!code) return false;
    const now = Date.now();
    if (code === this.lastAcceptedCode && now - this.lastAcceptedAt < this.duplicateWindowMs) {
      this.onDuplicate?.(code);
      return false;
    }
    if (!isScanLikeCode(code, this.minLength)) {
      this.onInvalid?.(code);
      return false;
    }
    this.lastAcceptedCode = code;
    this.lastAcceptedAt = now;
    this.onScan(code);
    return true;
  }

  private resetBuffer(): void {
    this.buffer = "";
    this.lastCharAt = 0;
  }
}

/**
 * PC 端面单拍照识别（纯浏览器本地 OCR）。
 *
 * 资源全部走本地 public/ocr/（chi_sim best_int 量化语言包 1.7MB + SIMD LSTM wasm 核心 6.5MB），
 * 不调用云 OCR 接口、不上传面单照片、不依赖外网 CDN。
 * 识别结果只作表单预填，必须经录单员核对后提交；本模块不承诺识别率，Regex 须用真实面单校准。
 */

import { createWorker } from "tesseract.js";

export interface WaybillOcrResult {
  /** 原始识别文本，供录单员核对 */
  rawText: string;
  orderNo: string;
  senderName: string;
  senderPhone: string;
  senderAddress: string;
  receiverName: string;
  receiverPhone: string;
  receiverAddress: string;
  /** 命中的字段数（0~8），用于提示核对强度 */
  matchedFields: number;
}

const OCR_BASE = `${((import.meta as ImportMeta & { env?: { BASE_URL?: string } }).env?.BASE_URL ?? "/").replace(/\/$/, "")}/ocr`;

const CORE_FILE = `${OCR_BASE}/core/tesseract-core-simd-lstm.wasm.js`;

/** 标准 WebAssembly SIMD 特性检测（v128.const + i32x4.extract_lane） */
function supportsWasmSimd(): boolean {
  try {
    return (
      typeof WebAssembly === "object" &&
      WebAssembly.validate(
        new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 5, 1, 96, 0, 1, 123, 3, 2, 1, 0, 10, 10, 1, 8, 0, 65, 0, 253, 15, 253, 98, 11])
      )
    );
  } catch {
    return false;
  }
}

let workerPromise: ReturnType<typeof createWorker> | null = null;

async function getWorker() {
  if (!workerPromise) {
    if (!supportsWasmSimd()) {
      throw new Error("当前浏览器不支持 WebAssembly SIMD，请使用 Chrome/Edge 91+ 或 Firefox 89+ 后重试");
    }
    workerPromise = createWorker("chi_sim", 1, {
      langPath: OCR_BASE,
      corePath: CORE_FILE,
      gzip: true,
    }).catch((error) => {
      workerPromise = null;
      throw error;
    });
  }
  return workerPromise;
}

/** 识别面单图片；worker 复用，失败抛出由调用方统一提示 */
export async function recognizeWaybill(file: File): Promise<WaybillOcrResult> {
  const worker = await getWorker();
  const { data } = await worker.recognize(file);
  return parseWaybillText(data?.text ?? "");
}

/** 释放 OCR worker（页面卸载时调用） */
export async function disposeOcrWorker(): Promise<void> {
  if (!workerPromise) return;
  const worker = await workerPromise.catch(() => null);
  workerPromise = null;
  if (worker) await worker.terminate();
}

/** 全角数字/字母转半角，便于正则匹配 */
function toHalfWidth(text: string): string {
  return text.replace(/[\uFF01-\uFF5E]/g, (ch) => String.fromCharCode(ch.charCodeAt(0) - 0xfee0));
}

function pickLabeledValue(text: string, labels: string[], charClass: string, min: number, max: number): string {
  const pattern = new RegExp(`(?:${labels.join("|")})[:：\\s]*([${charClass}]{${min},${max}})`, "i");
  return text.match(pattern)?.[1]?.trim() ?? "";
}

/** 姓名只取标签后的首段汉字，剔除粘连的"电话/地址"等后续标签；取不到就留空 */
function extractName(text: string, labels: string[]): string {
  const raw = pickLabeledValue(text, labels, "\u4e00-\u9fa5\u00b7", 2, 8)
    .replace(/(?:电话|手机|地址|运单号|订单号|单号).*$/, "")
    .trim();
  return /[\u4e00-\u9fa5\u00b7]{2,8}/.test(raw) && !/(?:地址|电话|手机)/.test(raw) ? raw : "";
}

/** 按行归一化：合并汉字间的识别空格，保留换行与行边界，避免跨行误匹配 */
function normalizeOcrText(rawInput: string): string {
  return toHalfWidth(rawInput)
    .split(/\r?\n/)
    .map((line) => {
      let item = line.replace(/[ \t]+/g, " ").trim();
      for (let i = 0; i < 3; i++) {
        const merged = item.replace(/([\u4e00-\u9fa5])[ \t]+(?=[\u4e00-\u9fa5])/g, "$1");
        if (merged === item) break;
        item = merged;
      }
      return item.replace(/([\u4e00-\u9fa5])[ \t]*([:：])/g, "$1$2");
    })
    .filter(Boolean)
    .join("\n");
}

/** 解析 OCR 文本为建单字段；解析不到的字段留空，不猜测 */
export function parseWaybillText(rawInput: string): WaybillOcrResult {
  const text = normalizeOcrText(rawInput);
  if (!text) {
    return emptyResult("");
  }

  const phones = Array.from(new Set(text.match(/1[3-9]\d{9}/g) ?? []));
  const senderPhone = phones[0] ?? "";
  const receiverPhone = phones.find((p) => p !== senderPhone) ?? "";

  const labeledOrderNo = pickLabeledValue(text, ["运单号", "订单号", "单号", "编号", "NO", "No", "no"], "0-9A-Za-z", 8, 24);
  const plainOrderNo = text.match(/\b\d{12,20}\b/)?.[0] ?? "";
  const orderNo = (labeledOrderNo || plainOrderNo).replace(/[^0-9A-Za-z]/g, "");

  const senderName = extractName(text, ["寄件人", "发件人", "寄件人姓名", "发件人姓名"]);
  const receiverName = extractName(text, ["收件人", "签收人", "收件人姓名"]);

  const addressPattern = /(?:详细地址|收件地址|寄件地址|收件人地址|寄件人地址|地址)[:：\s]*([^\n；;]{6,80})/g;
  const addresses = Array.from(text.matchAll(addressPattern), (m) =>
    m[1].trim().replace(/(?:收件人|寄件人|运单号|订单号|电话).*$/, "").trim()
  ).filter(Boolean);
  const senderAddress = addresses[0] ?? "";
  const receiverAddress = addresses[1] ?? addresses[0] ?? "";

  const result: WaybillOcrResult = {
    rawText: rawInput.trim(),
    orderNo,
    senderName,
    senderPhone,
    senderAddress,
    receiverName,
    receiverPhone,
    receiverAddress,
    matchedFields: 0,
  };
  result.matchedFields = [
    result.orderNo,
    result.senderName,
    result.senderPhone,
    result.senderAddress,
    result.receiverName,
    result.receiverPhone,
    result.receiverAddress,
  ].filter(Boolean).length;
  return result;
}

function emptyResult(rawText: string): WaybillOcrResult {
  return {
    rawText,
    orderNo: "",
    senderName: "",
    senderPhone: "",
    senderAddress: "",
    receiverName: "",
    receiverPhone: "",
    receiverAddress: "",
    matchedFields: 0,
  };
}

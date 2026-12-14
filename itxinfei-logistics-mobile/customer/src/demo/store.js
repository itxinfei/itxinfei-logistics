/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://github.com/itxinfei/itxinfei-logistics
 * 描述：客户端演示数据的本机持久化层——访客各自一台浏览器一个沙箱，刷新不丢
 */

const STORAGE_KEY = 'itxinfei-logistics:demo:customer:v1';
const SCHEMA_VERSION = 1;

let memoryState = null;
let persistent = true;

function hasWindowStorage() {
  try {
    return typeof window !== 'undefined' && !!window.localStorage;
  } catch (e) {
    return false;
  }
}

/** localStorage 是否可用（隐私模式、配额满时为 false，自动降级为内存态） */
export function isPersistent() {
  return persistent && hasWindowStorage();
}

/**
 * 首次访问写入种子数据；已有数据直接返回。
 * seed 由各端 mock 提供，不含 version / savedAt。
 */
export function bootstrap(seed) {
  if (memoryState) return memoryState;

  if (hasWindowStorage()) {
    try {
      const probe = '__xf_demo_probe__';
      window.localStorage.setItem(probe, '1');
      window.localStorage.removeItem(probe);
    } catch (e) {
      persistent = false;
    }
  } else {
    persistent = false;
  }

  if (isPersistent()) {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (raw) {
      try {
        const parsed = JSON.parse(raw);
        if (parsed && parsed.version === SCHEMA_VERSION) {
          memoryState = parsed;
          return memoryState;
        }
      } catch (e) {
        // 数据损坏或版本不符：丢掉重播种子
      }
    }
  }

  memoryState = { ...seed, version: SCHEMA_VERSION, savedAt: new Date().toISOString() };
  commit();
  return memoryState;
}

/** 取当前状态（未初始化时用空种子兜底，避免调用方拿到 undefined） */
export function getState() {
  return memoryState || bootstrap({ orders: [], addresses: [], seq: 0 });
}

/** 把内存态写回浏览器；返回是否真的落盘 */
export function commit() {
  if (!memoryState) return false;
  memoryState.savedAt = new Date().toISOString();
  if (!isPersistent()) return false;
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(memoryState));
    return true;
  } catch (e) {
    persistent = false;
    return false;
  }
}

/** 清空演示数据，下次访问回到初始种子 */
export function resetDemoData() {
  memoryState = null;
  if (hasWindowStorage()) {
    try {
      window.localStorage.removeItem(STORAGE_KEY);
    } catch (e) {
      // 清不掉就算了，内存态已丢
    }
  }
}

export const DEMO_STORAGE_KEY = STORAGE_KEY;

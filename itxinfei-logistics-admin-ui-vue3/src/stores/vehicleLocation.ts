import { defineStore } from "pinia";
import { ref } from "vue";
import request from "@/utils/request";
import { wgs84ToBd09 } from "@/utils/baidu-map";

/**
 * 实时车辆位置单例 store（《89》§3.1 / §3.3.1；《134》AC-2）
 *
 * - 单例 EventSource 订阅 BFF SSE 业务帧（event: gps），短 token 经
 *   GET /api/manager/stream-manager/gps/token 换取，5 分钟过期前由重连自动重签；
 * - 按 truckId 维护最新位置 Map；500ms 窗口聚合由后端 GpsSseBroadcaster 完成；
 * - SSE 不可用/连续失败时自动切 10s 轮询 GET /api/gps/latest-batch 兜底；
 * - 两端（调度工作台 / 运输看板）共享同一连接，不重复建流。
 */
export interface VehicleLocation {
  truckId: string;
  lng?: number;
  lat?: number;
  bd09Lng?: number;
  bd09Lat?: number;
  licensePlate?: string;
  locateTime?: string;
}

interface SseGpsFrame {
  items?: Array<{
    truckId?: number | string;
    lng?: number | string;
    lat?: number | string;
    licensePlate?: string;
    locateTime?: string | null;
  }>;
}

interface LatestBatchItem {
  truckId?: number | string;
  lng?: number | string;
  lat?: number | string;
  bd09Lng?: number | string;
  bd09Lat?: number | string;
  licensePlate?: string;
  locateTime?: string | null;
}

/** 降级轮询间隔（毫秒，与《89》§3.1 一致，禁硬编码散落页面） */
const FALLBACK_POLL_MS = 10_000;
/** 连续 SSE 错误达到此次数切换轮询兜底 */
const MAX_SSE_FAILURES = 3;
/** 重连退避上限（毫秒） */
const MAX_RECONNECT_MS = 30_000;

function toNumber(value: unknown): number | undefined {
  if (value === null || value === undefined || value === "") return undefined;
  const num = Number(value);
  return Number.isFinite(num) ? num : undefined;
}

export const useVehicleLocationStore = defineStore("vehicleLocation", () => {
  const locations = ref<Record<string, VehicleLocation>>({});
  const sseConnected = ref(false);
  const fallbackMode = ref(false);
  const lastUpdatedAt = ref<number>(0);

  let eventSource: EventSource | null = null;
  let pollTimer: ReturnType<typeof setInterval> | null = null;
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  let started = false;
  let failures = 0;
  let reconnectDelay = 2000;
  let subscribedTrucks: string[] = [];
  let fallbackPollMs = FALLBACK_POLL_MS;

  function applyLocation(item: VehicleLocation) {
    const lng = item.lng;
    const lat = item.lat;
    let bd09Lng = item.bd09Lng;
    let bd09Lat = item.bd09Lat;
    if ((bd09Lng === undefined || bd09Lat === undefined) && lng !== undefined && lat !== undefined) {
      const bd = wgs84ToBd09(lng, lat);
      bd09Lng = bd.lng;
      bd09Lat = bd.lat;
    }
    locations.value = {
      ...locations.value,
      [item.truckId]: {
        truckId: item.truckId,
        lng,
        lat,
        bd09Lng,
        bd09Lat,
        licensePlate: item.licensePlate,
        locateTime: item.locateTime,
      },
    };
    lastUpdatedAt.value = Date.now();
  }

  function applyFrame(frame: SseGpsFrame) {
    for (const item of frame?.items ?? []) {
      const truckId = item.truckId === undefined || item.truckId === null ? "" : String(item.truckId);
      if (!truckId) continue;
      applyLocation({
        truckId,
        lng: toNumber(item.lng),
        lat: toNumber(item.lat),
        licensePlate: item.licensePlate,
        locateTime: item.locateTime ?? undefined,
      });
    }
  }

  function stopPoll() {
    if (pollTimer) {
      clearInterval(pollTimer);
      pollTimer = null;
    }
  }

  async function pollLatestBatch() {
    try {
      const items = await request<unknown, LatestBatchItem[]>({
        url: "/api/gps/latest-batch",
        method: "get",
        params: subscribedTrucks.length ? { truckIds: subscribedTrucks.join(",") } : undefined,
        silent: true,
      });
      for (const item of items ?? []) {
        const truckId = item.truckId === undefined || item.truckId === null ? "" : String(item.truckId);
        if (!truckId) continue;
        applyLocation({
          truckId,
          lng: toNumber(item.lng),
          lat: toNumber(item.lat),
          bd09Lng: toNumber(item.bd09Lng),
          bd09Lat: toNumber(item.bd09Lat),
          licensePlate: item.licensePlate,
          locateTime: item.locateTime ?? undefined,
        });
      }
    } catch {
      // 轮询失败保留上一帧位置，下个周期继续
    }
  }

  function startPoll() {
    if (pollTimer) return;
    fallbackMode.value = true;
    void pollLatestBatch();
    pollTimer = setInterval(() => void pollLatestBatch(), fallbackPollMs);
  }

  function closeStream() {
    if (eventSource) {
      eventSource.close();
      eventSource = null;
    }
    sseConnected.value = false;
  }

  function scheduleReconnect() {
    if (!started || reconnectTimer) return;
    reconnectTimer = setTimeout(() => {
      reconnectTimer = null;
      void connect();
    }, reconnectDelay);
    reconnectDelay = Math.min(reconnectDelay * 2, MAX_RECONNECT_MS);
  }

  async function connect() {
    if (!started) return;
    closeStream();
    try {
      const { token } = await request<unknown, { token: string; expireIn: number }>({
        url: "/api/manager/stream-manager/gps/token",
        method: "get",
        silent: true,
      });
      if (!token || !started) return;
      const params = new URLSearchParams({ token });
      if (subscribedTrucks.length) params.set("truckIds", subscribedTrucks.join(","));
      const baseUrl = import.meta.env.VITE_API_BASE ?? "";
      const source = new EventSource(`${baseUrl}/api/manager/stream-manager/gps?${params.toString()}`);
      eventSource = source;

      source.addEventListener("connected", () => {
        failures = 0;
        reconnectDelay = 2000;
        sseConnected.value = true;
        fallbackMode.value = false;
        stopPoll();
      });

      source.addEventListener("gps", (event: MessageEvent) => {
        try {
          applyFrame(JSON.parse(event.data) as SseGpsFrame);
        } catch {
          // 单帧解析失败丢弃，不影响后续帧
        }
      });

      source.onerror = () => {
        closeStream();
        failures += 1;
        if (failures >= MAX_SSE_FAILURES) {
          startPoll();
        }
        scheduleReconnect();
      };
    } catch {
      failures += 1;
      if (failures >= MAX_SSE_FAILURES) {
        startPoll();
      }
      scheduleReconnect();
    }
  }

  /** 启动订阅；truckIds 为空表示订阅全部车辆 */
  function start(truckIds: string[] = [], pollIntervalMs = FALLBACK_POLL_MS) {
    subscribedTrucks = [...new Set(truckIds.filter(Boolean))];
    fallbackPollMs = pollIntervalMs;
    if (started) {
      // 已启动则重连使订阅集合生效（幂等，不会重复注册 emitter）
      void connect();
      return;
    }
    started = true;
    void connect();
  }

  function stop() {
    started = false;
    closeStream();
    stopPoll();
    if (reconnectTimer) {
      clearTimeout(reconnectTimer);
      reconnectTimer = null;
    }
    failures = 0;
    reconnectDelay = 2000;
    fallbackMode.value = false;
  }

  function getBd09Point(truckId: string): { lng: number; lat: number } | null {
    const loc = locations.value[truckId];
    if (!loc || loc.bd09Lng === undefined || loc.bd09Lat === undefined) return null;
    return { lng: loc.bd09Lng, lat: loc.bd09Lat };
  }

  return {
    locations,
    sseConnected,
    fallbackMode,
    lastUpdatedAt,
    start,
    stop,
    getBd09Point,
  };
});

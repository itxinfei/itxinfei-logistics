import { defineStore } from "pinia";
import { ref } from "vue";
import request from "@/utils/request";
import { wgs84ToBd09 } from "@/utils/baidu-map";

/**
 * 实时推送单例 store（《89》§3.1 / §3.3.1；《134》AC-2；M3《113》§SPEC-3.2.1）
 *
 * - 单例 EventSource 订阅 BFF SSE 业务帧，短 token 经
 *   GET /api/manager/stream-manager/gps/token 换取，5 分钟过期前由重连自动重签；
 * - 帧一：{@code event: gps} —— 按 truckId 维护最新位置 Map，500ms 窗口聚合由后端
 *   GpsSseBroadcaster 完成；
 * - 帧二：{@code event: route_updated} —— 路线重算生效，供管理端页面订阅后刷新；
 * - SSE 不可用/连续失败时自动切 10s 轮询 GET /api/gps/latest-batch 兜底；
 * - 各端（调度工作台 / 运输看板 / 末端路线）共享同一连接，不重复建流
 *   （后端限制每用户并发连接数上限 3，多建流会互相挤掉）。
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

/**
 * 路线重算生效帧载荷（后端 GpsSseBroadcaster#broadcastRouteUpdated，
 * 事件类 com.itxinfei.logistics.event.RouteRecalculatedEvent）。
 */
export interface RouteUpdatedFrame {
  routePlanId?: number | string;
  planNo?: string;
  routeVersion?: number;
  oldLineId?: number | string;
  newLineId?: number | string;
  reason?: string;
  triggeredBy?: string;
}

/** 最近一次路线变更（供页面显示「排线 xxx 已改道」） */
export const lastRouteUpdated = ref<RouteUpdatedFrame | null>(null);

type RouteUpdatedHandler = (frame: RouteUpdatedFrame) => void;
const routeUpdatedHandlers = new Set<RouteUpdatedHandler>();

/**
 * 订阅路线改道帧，返回取消订阅函数。
 *
 * <p>与 gps 帧共用同一条 EventSource 连接：多建流会触发后端「每用户并发连接上限 3」，
 * 且断连重签时会把其它页面正在用的连接挤掉。</p>
 */
export function onRouteUpdated(handler: RouteUpdatedHandler): () => void {
  routeUpdatedHandlers.add(handler);
  return () => {
    routeUpdatedHandlers.delete(handler);
  };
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

      source.addEventListener("route_updated", (event: MessageEvent) => {
        try {
          const frame = JSON.parse(event.data) as RouteUpdatedFrame;
          lastRouteUpdated.value = frame;
          routeUpdatedHandlers.forEach((handler) => {
            try {
              handler(frame);
            } catch {
              // 单个订阅者异常不影响其它订阅者与连接
            }
          });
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

  /**
   * 确保连接已建立，且不打扰既有订阅车辆集合。
   *
   * <p>给不关心具体卡车范围的页面用（如末端路线页）：直接调 {@link start} 会把
   * 调度工作台已订阅的 truckIds 重置为「全部车辆」，GPS 帧量会明显变大。</p>
   */
  function ensureStartRealtime() {
    if (!started) {
      started = true;
      void connect();
    }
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
    ensureStartRealtime,
    stop,
    getBd09Point,
  };
});

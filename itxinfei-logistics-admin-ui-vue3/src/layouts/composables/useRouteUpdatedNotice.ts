import { ElMessage } from "element-plus";
import {
  onRouteUpdated,
  useVehicleLocationStore,
  type RouteUpdatedFrame,
} from "@/stores/vehicleLocation";

/** 全局改道提示的最小间隔：连续多条帧只提示一次，避免刷屏 */
const NOTICE_THROTTLE_MS = 30_000;

/**
 * 管理端全局接入 route_updated 帧（M3《113》§SPEC-3.2.1）。
 *
 * <p>挂载点在登录后的主布局（{@code layouts/index.vue}），只在有登录态时生效。
 * 帧语义是「某条干线排线已改道，新版本 N」，与当前打开哪个页面无关，
 * 因此做成全局轻提示，不去抢页面内的操作。</p>
 *
 * <p>连接复用调度工作台 / 运输看板的同一条 SSE：{@code ensureStartRealtime}
 * 只在未启动时建流，不会重置它们已订阅的车辆集合；后端限制每用户并发连接上限 3，
 * 多建流会互相挤掉。</p>
 */
export function useRouteUpdatedNotice() {
  const realtimeStore = useVehicleLocationStore();
  let lastNoticeAt = 0;

  realtimeStore.ensureStartRealtime();

  onRouteUpdated((frame: RouteUpdatedFrame) => {
    const now = Date.now();
    if (now - lastNoticeAt < NOTICE_THROTTLE_MS) {
      return;
    }
    lastNoticeAt = now;
    const plan = frame.planNo || String(frame.routePlanId ?? "-");
    ElMessage({
      type: "info",
      message: `排线 ${plan} 已改道（新版本 ${frame.routeVersion ?? "-"}），相关列表将自动刷新`,
    });
  });
}

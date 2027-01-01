/**
 * 电子围栏图层数据层（M5 可视化）
 *
 * 只做三件事：把 bounds 接口的行转成可渲染的环、按 areaId 补围栏名称、统一坐标口径。
 * 渲染与交互在 ./index.vue；本文件不含地图 SDK 依赖，便于单独验证数据形态。
 */
import AreaAPI from "@/api/area";
import ScopeAPI, { type ScopeBoundsParams, type ScopeFenceRow } from "@/api/scope";
import type { LngLat } from "@/utils/map";

/** 围栏归属方：机构 / 快递员（对应两张范围表与两个 bounds 端点） */
export type FenceSource = "agency" | "courier";

export interface FenceItem {
  /** 稳定 key（source + 行 id），用于覆盖物与数据对齐 */
  key: string;
  source: FenceSource;
  /** 归属方 id（机构 id 或快递员 id） */
  ownerId: string;
  /** 行政区域 id（dict_area.id，用于解析名称） */
  areaId: string;
  /** 展示名：优先区划名，解析不到时退化为「围栏 + areaId」 */
  name: string;
  /** 多边形环集合（WGS84，与档案坐标同口径） */
  rings: LngLat[][];
}

/** 区划名缓存：areaId → 名称。平移重复拉取时直接命中，避免每屏都打字典接口 */
const areaNameCache = new Map<string, string>();
/** 进行中的查询去重：同一 areaId 并发只发一次请求 */
const pendingAreaName = new Map<string, Promise<string>>();

async function resolveAreaName(areaId: string): Promise<string> {
  if (!areaId) {
    return "";
  }
  const cached = areaNameCache.get(areaId);
  if (cached) {
    return cached;
  }
  const pending = pendingAreaName.get(areaId);
  if (pending) {
    return pending;
  }
  const task = (async () => {
    try {
      const area = await AreaAPI.detail(Number(areaId));
      const name = area?.name || "";
      if (name) {
        areaNameCache.set(areaId, name);
      }
      return name;
    } catch {
      // 区划查不到不阻断图层：名称降级为 areaId，围栏照常渲染
      return "";
    } finally {
      pendingAreaName.delete(areaId);
    }
  })();
  pendingAreaName.set(areaId, task);
  return task;
}

/** 单环坐标规整：容忍后端返回字符串/数字两种形态，过滤无效点 */
function toRing(ring: Array<Record<string, unknown>>): LngLat[] {
  const points: LngLat[] = [];
  for (const raw of ring || []) {
    const lng = Number(raw?.lng);
    const lat = Number(raw?.lat);
    if (Number.isFinite(lng) && Number.isFinite(lat)) {
      points.push({ lng, lat });
    }
  }
  return points;
}

function rowKey(source: FenceSource, row: ScopeFenceRow): string {
  return `${source}:${row.id}`;
}

/**
 * 拉取指定来源、指定视野内的围栏。
 *
 * @param source 机构/快递员
 * @param params bbox 四参数；全空＝全部（后端既有口径，首屏用）
 */
export async function loadFences(
  source: FenceSource,
  params: ScopeBoundsParams = {}
): Promise<FenceItem[]> {
  const rows: ScopeFenceRow[] =
    source === "agency"
      ? await ScopeAPI.agencyScopeBounds(params)
      : await ScopeAPI.courierScopeBounds(params);

  const items: FenceItem[] = [];
  for (const row of rows || []) {
    const rings = (row.mutiPoints || []).map(toRing).filter((ring) => ring.length >= 3);
    if (!rings.length) {
      continue;
    }
    const areaId = row.areaId ?? "";
    items.push({
      key: rowKey(source, row),
      source,
      ownerId: source === "agency" ? row.agencyId ?? "" : row.userId ?? "",
      areaId,
      name: "",
      rings,
    });
  }

  // 名称异步补齐：先渲染后填名会让首屏 tooltip 缺名，故 await 一次合并结果
  await Promise.all(
    items.map(async (item) => {
      const name = await resolveAreaName(item.areaId);
      item.name = name || `围栏 ${item.areaId || item.key.slice(-6)}`;
    })
  );
  return items;
}

/**
 * 地图厂商抽象层（MapProvider）
 *
 * 目的：页面只依赖本接口，不感知具体地图厂商（SDK 全局对象、坐标系、覆盖物 API 均为实现细节）。
 * 现状：唯一实现 ./baidu.ts（百度 JS API GL）；后期新增高德/腾讯 = 新增一个 provider 实现 +
 * map-config 下发 vendor/ak，页面零改动（多厂商地图改造·批1，2026-10-17）。
 *
 * 约定：
 * - 页面与本接口全程只传 LngLat（{lng,lat}），厂商点对象仅在 provider 内部构造；
 * - toVendorCoord 输入恒为 WGS84（档案/机构坐标口径），输出为厂商底图坐标系（百度=BD09）；
 * - 轨迹类数据接口（bd09Lng/bd09Lat）已由后端转好，页面直接作为 LngLat 使用，不再转换；
 * - 厂商 SDK（BMapGL 等）无官方 TS 类型，实例句柄统一 any。
 */

import { BaiduMapProvider } from "./baidu";

export type LngLat = { lng: number; lat: number };

/** 厂商标识：批4 map-config 下发 vendor 后按值分发；新增厂商在此扩展联合类型 */
export type MapVendor = "baidu";

export interface CreateMapOptions {
  /** 初始中心（缺省全国视角 104.19,35.86） */
  center?: LngLat;
  /** 初始级别（缺省 5） */
  zoom?: number;
  /** 是否允许点击地图（缺省 false） */
  enableMapClick?: boolean;
  /** 是否开启滚轮缩放（缺省 false） */
  scrollWheelZoom?: boolean;
}

export interface LabeledMarkerOptions {
  /** 标签背景色（缺省品牌红由调用方传入） */
  background?: string;
  /** 标签相对偏移 [x,y]（缺省 [14,-10]） */
  offset?: [number, number];
  /** 点击回调（marker 与文字标签都会绑定） */
  onClick?: () => void;
}

export interface PolylineStyle {
  strokeColor?: string;
  strokeWeight?: number;
  strokeOpacity?: number;
}

export interface PolygonStyle {
  strokeColor?: string;
  fillColor?: string;
  strokeWeight?: number;
  strokeOpacity?: number;
  fillOpacity?: number;
}

export interface LabelStyle {
  padding?: string;
  fontSize?: string;
  color?: string;
  background?: string;
  border?: string;
  borderRadius?: string;
}

/** 页面可订阅的地图事件（厂商事件名适配在 provider 内完成） */
export type MapEventName = "zoomend" | "moveend" | "dragstart" | "dragend" | "click";

/**
 * 当前视野外接矩形（WGS84，与后端 bounds 查询入参同口径）。
 * 厂商经纬度坐标由实现内部转回 WGS84，页面不做二次换算。
 */
export interface Bounds {
  minLng: number;
  minLat: number;
  maxLng: number;
  maxLat: number;
}

export interface MapProvider {
  /** 厂商标识 */
  readonly vendor: MapVendor;
  /** 厂商底图坐标系（数据渲染边界转换的依据） */
  readonly vendorCoordSystem: "BD09" | "GCJ02";

  /** 加载厂商 SDK（ak 为空串直接 reject，由页面提示未配置） */
  load(ak: string): Promise<void>;
  /** WGS84 → 厂商底图坐标（档案/机构坐标渲染前调用） */
  toVendorCoord(lng: number, lat: number): LngLat;
  /** 厂商底图坐标 → WGS84（地图点击/覆盖物回调取点后回传业务层） */
  fromVendorCoord(lng: number, lat: number): LngLat;

  /** 创建地图实例并完成初始中心/级别/滚轮配置 */
  createMap(el: HTMLElement, opts?: CreateMapOptions): any;
  /** 构造厂商点对象（仅 provider 方法需要，页面不直接使用返回值做厂商操作） */
  point(lngLat: LngLat): any;

  /** 订阅地图事件（handler 引用须由调用方自持，供 offMapEvent 解绑） */
  onMapEvent(map: any, name: MapEventName, handler: (event: any) => void): void;
  /** 解绑地图事件 */
  offMapEvent(map: any, name: MapEventName, handler: (event: any) => void): void;
  /** 当前缩放级别 */
  getZoom(map: any): number;

  /**
   * 当前视野范围（WGS84）。
   * 用于按视野拉取围栏等覆盖物数据（bbox 粗筛，减少离屏渲染）；取不到时返回 null，调用方降级为全量。
   */
  getBounds(map: any): Bounds | null;
  /** 设置缩放级别 */
  setZoom(map: any, zoom: number): void;

  /** 平移中心点（带动画；无动画的瞬时定位用 centerAndZoom） */
  panTo(map: any, lngLat: LngLat): void;
  /** 瞬时设置中心与级别（无动画依赖，弹窗等初始化场景用；panTo 动画在容器刚就绪/后台渲染时可能不推进） */
  centerAndZoom(map: any, lngLat: LngLat, zoom?: number): void;
  /** 批量视野自适应（无有效点不动作） */
  fitViewport(map: any, points: LngLat[]): void;

  /** 创建带文字标签的可点击标注（标签与标记同绑事件） */
  createLabeledMarker(map: any, lngLat: LngLat, text: string, opts?: LabeledMarkerOptions): any;
  /** 移动标注位置 */
  moveMarker(marker: any, lngLat: LngLat): void;
  /** 显隐标注 */
  setMarkerVisible(marker: any, visible: boolean): void;
  /** 标注选中态高亮 */
  highlightMarker(marker: any, active: boolean): void;

  /** 打开信息窗（html 为内容片段） */
  openInfoWindow(map: any, lngLat: LngLat, html: string, opts?: { width?: number }): void;

  /**
   * 逆地理编码（可选能力）：WGS84 → 人类可读短地址。
   * 厂商未实现时调用方降级显示经纬度；拒绝即视为转换失败，不阻断列表主流程。
   */
  reverseGeocode?(lngLat: LngLat): Promise<string>;

  /** 画折线并加入地图，返回覆盖物句柄 */
  drawPolyline(map: any, points: LngLat[], style?: PolylineStyle): any;
  /** 更新已画折线的路径（回放分段刷新用，避免每帧重建覆盖物） */
  setPolylinePath(overlay: any, points: LngLat[]): void;
  /** 画面（电子围栏）并加入地图，返回覆盖物句柄；点数不足 3 时由实现自行降级为空覆盖物 */
  drawPolygon(map: any, points: LngLat[], style?: PolygonStyle): any;
  /** 更新面覆盖物的顶点（围栏绘制/微调实时同步） */
  setPolygonPath(overlay: any, points: LngLat[]): void;
  /**
   * 订阅/解绑覆盖物事件（hover、click）。
   * 电子围栏的悬停高亮与点击信息窗依赖此能力；不支持事件的实现直接忽略即可，调用方不报错。
   */
  onOverlayEvent(overlay: any, name: string, handler: (event: any) => void): void;
  offOverlayEvent(overlay: any, name: string, handler: (event: any) => void): void;
  /**
   * 覆盖物改样式（可选能力）：用于悬停高亮。
   * 厂商未提供对应 setter 时实现内逐项判空跳过，调用方按「高亮可能不生效」降级，不阻断图层。
   */
  setPolygonStyle?(overlay: any, style?: PolygonStyle): void;
  /** 创建普通标注并加入地图 */
  createMarker(map: any, lngLat: LngLat): any;
  /** 创建文字标签并加入地图 */
  createLabel(map: any, text: string, lngLat: LngLat, style?: LabelStyle): any;
  /** 移除覆盖物 */
  removeOverlay(map: any, overlay: any): void;
}

/**
 * 按 vendor 创建 provider 实例。
 *
 * vendor 未传或未知值时回落百度（当前唯一实现；批4 后由 map-config 的 vendor 字段驱动）。
 */
export function createMapProvider(vendor?: string): MapProvider {
  switch ((vendor || "baidu").toLowerCase()) {
    case "baidu":
      return new BaiduMapProvider();
    default:
      // 未知厂商不静默兜底，避免 AK/SDK 张冠李戴；批4 接入新厂商前先扩 MapVendor
      throw new Error(`暂不支持的地图厂商: ${vendor}`);
  }
}

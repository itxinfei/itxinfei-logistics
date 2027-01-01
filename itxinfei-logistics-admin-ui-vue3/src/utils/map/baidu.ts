/**
 * 百度地图 MapProvider 实现（JS API GL）
 *
 * 全部百度专有知识（BMapGL 全局对象、SDK URL、BD09 转换、覆盖物 API 形状）收敛在本文件，
 * 复用 ../baidu-map 既有工具（加载器/标注/视野/高亮/位移），页面不直接引用。
 */
import {
  bd09ToWgs84,
  createLabeledMarker,
  fitViewport,
  highlightMarker,
  loadBaiduMap,
  moveMarker,
  wgs84ToBd09,
} from "@/utils/baidu-map";
import type {
  Bounds,
  CreateMapOptions,
  LabelStyle,
  LabeledMarkerOptions,
  LngLat,
  MapProvider,
  PolygonStyle,
  PolylineStyle,
} from "./index";

/** 起终点等通用文字标签的缺省样式 */
const DEFAULT_LABEL_STYLE = {
  padding: "2px 6px",
  fontSize: "12px",
  color: "#fff",
  border: "none",
  borderRadius: "4px",
};

export class BaiduMapProvider implements MapProvider {
  readonly vendor = "baidu" as const;
  readonly vendorCoordSystem = "BD09" as const;

  /** BMapGL 命名空间，load() 成功后可用 */
  private ns: any = null;

  async load(ak: string): Promise<void> {
    this.ns = await loadBaiduMap(ak);
  }

  toVendorCoord(lng: number, lat: number): LngLat {
    return wgs84ToBd09(lng, lat);
  }

  fromVendorCoord(lng: number, lat: number): LngLat {
    return bd09ToWgs84(lng, lat);
  }

  point(lngLat: LngLat): any {
    return new this.ns.Point(lngLat.lng, lngLat.lat);
  }

  createMap(el: HTMLElement, opts?: CreateMapOptions): any {
    const map = new this.ns.Map(el, { enableMapClick: opts?.enableMapClick ?? false });
    map.centerAndZoom(this.point(opts?.center ?? { lng: 104.19, lat: 35.86 }), opts?.zoom ?? 5);
    if (opts?.scrollWheelZoom) {
      map.enableScrollWheelZoom(true);
    }
    return map;
  }

  panTo(map: any, lngLat: LngLat): void {
    map.panTo(this.point(lngLat));
  }

  centerAndZoom(map: any, lngLat: LngLat, zoom?: number): void {
    map.centerAndZoom(this.point(lngLat), zoom ?? map.getZoom());
  }

  fitViewport(map: any, points: LngLat[]): void {
    fitViewport(map, points);
  }

  createLabeledMarker(map: any, lngLat: LngLat, text: string, opts?: LabeledMarkerOptions): any {
    return createLabeledMarker(map, this.ns, this.point(lngLat), text, opts);
  }

  moveMarker(marker: any, lngLat: LngLat): void {
    moveMarker(marker, this.point(lngLat));
  }

  onMapEvent(map: any, name: string, handler: (event: any) => void): void {
    map.addEventListener(name, handler);
  }

  offMapEvent(map: any, name: string, handler: (event: any) => void): void {
    map.removeEventListener(name, handler);
  }

  getZoom(map: any): number {
    return map.getZoom();
  }

  /**
   * 视野外接矩形（WGS84）。GL 版 Bounds 的四个角点为 BD09，需经 fromVendorCoord 转回 WGS84，
   * 与后端 bounds 入参口径一致；取不到视野时返回 null。
   */
  getBounds(map: any): Bounds | null {
    const bounds = typeof map?.getBounds === "function" ? map.getBounds() : null;
    const sw = bounds?.getSouthWest?.();
    const ne = bounds?.getNorthEast?.();
    if (!sw || !ne) {
      return null;
    }
    const min = this.fromVendorCoord(sw.lng, sw.lat);
    const max = this.fromVendorCoord(ne.lng, ne.lat);
    return { minLng: min.lng, minLat: min.lat, maxLng: max.lng, maxLat: max.lat };
  }

  setZoom(map: any, zoom: number): void {
    map.setZoom(zoom);
  }

  /**
   * 标注显隐：Marker 与其文字标签（createLabeledMarker 内是两个独立覆盖物）必须同步，
   * 只藏 marker 会把车牌文字残留在地图上（模式切换场景实测问题）。
   */
  setMarkerVisible(marker: any, visible: boolean): void {
    if (!marker) return;
    const targets = [marker, marker.__label].filter(Boolean);
    for (const target of targets) {
      if (visible && typeof target.show === "function") {
        target.show();
      } else if (!visible && typeof target.hide === "function") {
        target.hide();
      }
    }
  }

  highlightMarker(marker: any, active: boolean): void {
    highlightMarker(marker, active);
  }

  openInfoWindow(map: any, lngLat: LngLat, html: string, opts?: { width?: number }): void {
    const infoWindow = new this.ns.InfoWindow(html, { width: opts?.width ?? 220 });
    map.openInfoWindow(infoWindow, this.point(lngLat));
  }

  drawPolyline(map: any, points: LngLat[], style?: PolylineStyle): any {
    const polyline = new this.ns.Polyline(
      points.map((p) => this.point(p)),
      {
        strokeColor: "#CC0029",
        strokeWeight: 4,
        strokeOpacity: 0.8,
        ...style,
      }
    );
    map.addOverlay(polyline);
    return polyline;
  }

  setPolylinePath(overlay: any, points: LngLat[]): void {
    if (overlay && typeof overlay.setPath === "function") {
      overlay.setPath(points.map((p) => this.point(p)));
    }
  }

  drawPolygon(map: any, points: LngLat[], style?: PolygonStyle): any {
    if (!points || points.length < 3) {
      return null;
    }
    const polygon = new this.ns.Polygon(
      points.map((p) => this.point(p)),
      {
        strokeColor: "#CC0029",
        fillColor: "#CC0029",
        strokeWeight: 2,
        strokeOpacity: 0.8,
        fillOpacity: 0.15,
        ...style,
      }
    );
    map.addOverlay(polygon);
    return polygon;
  }

  setPolygonPath(overlay: any, points: LngLat[]): void {
    if (overlay && typeof overlay.setPath === "function") {
      overlay.setPath(points.map((p) => this.point(p)));
    }
  }

  /** 覆盖物事件（hover/click）：GL 版 Overlay 支持 addEventListener，缺失时静默跳过 */
  onOverlayEvent(overlay: any, name: string, handler: (event: any) => void): void {
    if (overlay && typeof overlay.addEventListener === "function") {
      overlay.addEventListener(name, handler);
    }
  }

  offOverlayEvent(overlay: any, name: string, handler: (event: any) => void): void {
    if (overlay && typeof overlay.removeEventListener === "function") {
      overlay.removeEventListener(name, handler);
    }
  }

  /**
   * 改面覆盖物样式：GL 版 Polygon 的 setter 逐项判空调用，老版本缺某项就跳过那一项，
   * 全部缺失则整个高亮降级为无效果（图层本身不受影响）。
   */
  setPolygonStyle(overlay: any, style?: PolygonStyle): void {
    if (!overlay || !style) return;
    const { strokeColor, fillColor, strokeWeight, strokeOpacity, fillOpacity } = style;
    if (strokeColor && typeof overlay.setStrokeColor === "function") overlay.setStrokeColor(strokeColor);
    if (fillColor && typeof overlay.setFillColor === "function") overlay.setFillColor(fillColor);
    if (strokeWeight != null && typeof overlay.setStrokeWeight === "function") overlay.setStrokeWeight(strokeWeight);
    if (strokeOpacity != null && typeof overlay.setStrokeOpacity === "function") overlay.setStrokeOpacity(strokeOpacity);
    if (fillOpacity != null && typeof overlay.setFillOpacity === "function") overlay.setFillOpacity(fillOpacity);
  }

  createMarker(map: any, lngLat: LngLat): any {
    const marker = new this.ns.Marker(this.point(lngLat));
    map.addOverlay(marker);
    return marker;
  }

  createLabel(map: any, text: string, lngLat: LngLat, style?: LabelStyle): any {
    const label = new this.ns.Label(text, {
      position: this.point(lngLat),
      offset: new this.ns.Size(14, -10),
    });
    label.setStyle({ ...DEFAULT_LABEL_STYLE, ...style });
    map.addOverlay(label);
    return label;
  }

  removeOverlay(map: any, overlay: any): void {
    if (overlay) {
      map.removeOverlay(overlay);
    }
  }

  /**
   * 逆地理编码：GL 版回调结构为 { point, address, addressComponents, surroundingPois }，
   * 没有 status/result 字段（与 3.0 版不同），成功与否只看 address 是否非空。
   */
  reverseGeocode(lngLat: LngLat): Promise<string> {
    const bd = this.toVendorCoord(lngLat.lng, lngLat.lat);
    const geocoder = new this.ns.Geocoder();
    return new Promise((resolve, reject) => {
      // 网络异常时 getLocation 可能不回调，永挂的 promise 会让列表回填串行卡死，加超时兜底
      const timer = setTimeout(() => reject(new Error("逆地理编码超时")), 10000);
      geocoder.getLocation(this.point(bd), (rs: any) => {
        clearTimeout(timer);
        const address: string = rs?.address || rs?.result?.formatted_address || "";
        if (address) {
          resolve(address);
        } else {
          reject(new Error("逆地理编码无结果"));
        }
      });
    });
  }
}

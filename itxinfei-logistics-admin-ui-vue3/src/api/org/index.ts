import type { OptionItem } from "@/api/common";
import request from "@/utils/request";

const ORG_BASE_URL = "/api/auth/org";

/** 组织类型：1分公司 2一级转运中心 3二级转运中心 4网点 5自提点（VLG-02） */
export type OrgType = 1 | 2 | 3 | 4 | 5;

/** 组织类型下拉/文案统一口径（与后端 OrgType 枚举一致；与 system/org、transport-line-type 共用） */
export const ORG_TYPE_OPTIONS: { value: OrgType; label: string }[] = [
  { value: 1, label: "分公司" },
  { value: 2, label: "一级转运中心" },
  { value: 3, label: "二级转运中心" },
  { value: 4, label: "网点" },
  { value: 5, label: "自提点" },
];

/** 组织类型文案 */
export function orgTypeLabel(type?: number): string {
  if (type === null || type === undefined) return "-";
  return ORG_TYPE_OPTIONS.find((item) => item.value === type)?.label ?? "-";
}

/** 组织类型标签配色 */
export const ORG_TAG_TYPE: Record<OrgType, "primary" | "success" | "warning" | "info" | "danger"> = {
  1: "primary",
  2: "success",
  3: "warning",
  4: "info",
  5: "danger",
};

/** 取组织类型标签配色，未知类型回落 info */
export function orgTagType(type: OrgType): "primary" | "success" | "warning" | "info" | "danger" {
  return ORG_TAG_TYPE[type] ?? "info";
}

/** 网点 = 组织类型 4网点 / 5自提点（K1 村级末端载体，承载库存/容量/弱网/经营性质） */
export function isOutlet(type?: OrgType): boolean {
  return type === 4 || type === 5;
}

/** 经营性质（K1《107》§SPEC-3.4 / 《07》§11.10，后端枚举 OrgBizMode） */
export type OrgBizMode = 1 | 2 | 3 | 4 | 5;

/** 经营性质下拉/文案统一口径（与后端 OrgBizMode 枚举一致；自营/加盟/合作自提点/自提柜/快递代收点） */
export const ORG_BIZ_MODE_OPTIONS: { value: OrgBizMode; label: string }[] = [
  { value: 1, label: "自营网点" },
  { value: 2, label: "加盟网点" },
  { value: 3, label: "合作自提点" },
  { value: 4, label: "自提柜" },
  { value: 5, label: "快递代收点" },
];

/** 经营性质文案 */
export function bizModeLabel(mode?: number): string {
  if (mode === null || mode === undefined) return "-";
  return ORG_BIZ_MODE_OPTIONS.find((item) => item.value === mode)?.label ?? "-";
}

/** 行政层级文案（K1《107》P1-1.b 方案A：1县 2镇 3村，由后端沿上级网点派生，前端只读展示、不手填） */
export function levelLabel(level?: number): string {
  if (level === null || level === undefined) return "待派生";
  const map: Record<number, string> = { 1: "县级", 2: "镇级", 3: "村级" };
  return map[level] ?? "-";
}

/** 行政层级标签配色：县=primary 镇=success 村/未知=info */
export function orgLevelTagType(level?: number): "primary" | "success" | "info" {
  if (level === 1) return "primary";
  if (level === 2) return "success";
  return "info";
}

/** 弱网模式（后端 CoreOrg.weaknet：0=4G正常 1=弱网适配） */
export type OrgWeaknet = 0 | 1;

/**
 * 爆仓判定（与后端 OutletAlertService 同口径）：容量>0 且 使用率(向下取整) ≥ alert_threshold。
 * 非网点、容量为空或 ≤0 一律不计爆仓。
 */
export function isOutletOverload(row: Pick<OrgNode, "orgType" | "capacity" | "currentStock" | "alertThreshold">): boolean {
  if (!isOutlet(row.orgType)) return false;
  const cap = row.capacity ?? 0;
  if (cap <= 0) return false;
  const used = Math.floor(((row.currentStock ?? 0) / cap) * 100);
  const threshold = row.alertThreshold ?? 80;
  return used >= threshold;
}

/** 组织节点（树形） */
export interface OrgNode {
  id: number;
  tenantId?: number;
  name: string;
  abbreviation?: string;
  parentId: number;
  orgType: OrgType;
  provinceId?: number;
  cityId?: number;
  countyId?: number;
  /** 归属村（dict_area.id，level=4；仅自提点使用） */
  villageId?: number;
  address?: string;
  contractNumber?: string;
  managerId?: number;
  treePath?: string;
  sortValue?: number;
  /** 状态：0停用 1启用（对齐后端 CoreOrg Integer，见 CommonStatus） */
  status: number;
  /** 简介（后端字段名 description） */
  description?: string;
  latitude?: number;
  longitude?: number;
  businessHours?: string;
  // ===== K1 村级网点扩展（《107》§SPEC-3.1，sys_org 新列；/api/auth/org/tree 返 CoreOrg 已带）=====
  /** 行政层级 1县 2镇 3村（dev 现网多为建表默认 3，层级真源仍靠 parentId/treePath，勿单凭 level 判级） */
  level?: number;
  /** 经营性质 1自营 2加盟 3合作自提点 4自提柜 5快递代收点（OrgBizMode） */
  bizMode?: OrgBizMode;
  /** 最大包裹容量 */
  capacity?: number;
  /** 当前包裹数（入库+1/出库-1 冗余字段） */
  currentStock?: number;
  /** 库存预警百分比，默认 80 */
  alertThreshold?: number;
  /** 服务半径 km，空则按层级默认 */
  serviceRadiusKm?: number;
  /** 0=4G正常 1=弱网适配 */
  weaknet?: OrgWeaknet;
  /** 网点联系人（电话沿用 contractNumber） */
  contactName?: string;
  children?: OrgNode[];
  createTime?: string;
}

/** 组织表单提交体 */
export type OrgForm = Partial<OrgNode> & {
  name: string;
  parentId: number;
  orgType: OrgType;
};

/** 组织树 → 通用下拉选项树（{value,label,children}，供 el-tree-select/el-cascader 用） */
export function orgTreeToOptions(nodes: OrgNode[]): OptionItem[] {
  return (nodes ?? []).map((n) => ({
    value: String(n.id),
    label: n.name,
    children: n.children?.length ? orgTreeToOptions(n.children) : undefined,
  }));
}

const OrgAPI = {
  /** 组织树 */
  getTree() {
    return request<unknown, OrgNode[]>({ url: `${ORG_BASE_URL}/tree`, method: "get" });
  },
  /** 组织下拉选项树（对应上游模板的 /api/v1/depts/options） */
  async getOptions(): Promise<OptionItem[]> {
    const tree = await this.getTree();
    return orgTreeToOptions(tree);
  },
  /** 新增组织，返回新组织ID */
  create(data: OrgForm) {
    return request<unknown, number>({ url: `${ORG_BASE_URL}`, method: "post", data });
  },
  /** 修改组织 */
  update(data: OrgForm) {
    return request({ url: `${ORG_BASE_URL}`, method: "put", data });
  },
  /** 删除组织（存在下级时后端拒绝） */
  remove(id: number) {
    return request({ url: `${ORG_BASE_URL}`, method: "delete", params: { id } });
  },
};

export default OrgAPI;

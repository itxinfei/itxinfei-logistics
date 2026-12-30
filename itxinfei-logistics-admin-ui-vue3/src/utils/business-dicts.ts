/**
 * 业务字典选项助手（Q-X56：前端下拉改读字典接口，枚举保留为内部码值来源）
 *
 * 口径（《86》§7.3 第 4 项 / G-2，2026-12-26 拍板 Q-X56 选①）：
 * - 三组字典种子：complaint_status / complaint_reason_type / fault_direction；
 * - 字典 value 与 Java 枚举名一一对应，禁两套码；
 * - 页面优先取字典文案，字典未预载 / 请求失败时回落本地枚举常量，功能不中断。
 *
 * 说明：
 * - complaint_status 的库内值是数字（exc_complaint_order.status 1..6），
 *   字典 value 存枚举名（SUBMITTED…），此处按 ComplaintStatus 枚举做名称→数字换算；
 * - SLA 场景（complaint_scene）暂无字典种子，沿用本地常量。
 */

import { computed, type ComputedRef } from "vue";
import { useDictStore } from "@/stores";
import {
  COMPLAINT_SCENE_OPTIONS,
  COMPLAINT_STATUS_LABELS,
  COMPLAINT_TYPE_OPTIONS,
  ComplaintStatus,
  RESPONSIBLE_PARTY_OPTIONS,
  type ComplaintScene,
  type ComplaintType,
  type ResponsibleParty,
} from "@/api/complaint";

/** 客服工单状态字典编码 */
export const COMPLAINT_STATUS_DICT_CODE = "complaint_status";
/** 投诉原因类型字典编码 */
export const COMPLAINT_REASON_TYPE_DICT_CODE = "complaint_reason_type";
/** 定责方向字典编码（EXC-01 理赔同口径复用） */
export const FAULT_DIRECTION_DICT_CODE = "fault_direction";

export interface DictOption<T extends string | number = string> {
  value: T;
  label: string;
}

const store = () => useDictStore();

const items = (code: string) => store().getDictItems(code);

const optionsFromDict = <T extends string>(
  code: string,
  fallback: DictOption<T>[],
  toValue: (raw: string) => T | undefined,
): DictOption<T>[] => {
  const list = items(code);
  if (!list.length) return fallback;
  const mapped = list
    .map((item) => {
      const value = toValue(String(item.value));
      return value === undefined ? undefined : { value, label: item.label };
    })
    .filter((item): item is DictOption<T> => item !== undefined);
  return mapped.length ? mapped : fallback;
};

/**
 * 定责方向字典（EXC-01 与客服工单同一份 fault_direction，禁止各页再硬编码）
 */
export function useFaultDirectionDict() {
  const partyOptions = computed<DictOption<ResponsibleParty>[]>(() =>
    optionsFromDict(FAULT_DIRECTION_DICT_CODE, RESPONSIBLE_PARTY_OPTIONS, (raw) => raw as ResponsibleParty),
  );

  const partyLabel = (party?: string | null): string => {
    if (!party) return "-";
    return (
      items(FAULT_DIRECTION_DICT_CODE).find((item) => String(item.value) === party)?.label ??
      RESPONSIBLE_PARTY_OPTIONS.find((o) => o.value === party)?.label ??
      party
    );
  };

  return { partyOptions, partyLabel };
}

/**
 * 客服工单字典集：状态下拉（数字值）、原因类型、责任方、SLA 场景
 */
export function useComplaintDicts() {
  /** 状态选项：字典 value=枚举名 → 展示 value=数字（与库内 status 一致） */
  const statusOptions = computed<DictOption<number>[]>(() => {
    const list = items(COMPLAINT_STATUS_DICT_CODE);
    if (!list.length) {
      return Object.entries(COMPLAINT_STATUS_LABELS).map(([value, label]) => ({
        value: Number(value),
        label,
      }));
    }
    const mapped = list
      .map((item) => {
        const raw = String(item.value);
        const num = ComplaintStatus[raw as keyof typeof ComplaintStatus];
        return typeof num === "number" ? { value: num, label: item.label } : undefined;
      })
      .filter((item): item is DictOption<number> => item !== undefined);
    return mapped.length
      ? mapped
      : Object.entries(COMPLAINT_STATUS_LABELS).map(([value, label]) => ({
          value: Number(value),
          label,
        }));
  });

  const typeOptions = computed<DictOption<ComplaintType>[]>(() =>
    optionsFromDict(COMPLAINT_REASON_TYPE_DICT_CODE, COMPLAINT_TYPE_OPTIONS, (raw) => raw as ComplaintType),
  );

  const partyOptions = computed<DictOption<ResponsibleParty>[]>(() =>
    optionsFromDict(
      FAULT_DIRECTION_DICT_CODE,
      RESPONSIBLE_PARTY_OPTIONS,
      (raw) => raw as ResponsibleParty,
    ),
  );

  /** SLA 场景暂无字典种子，保持本地枚举常量（口径见文件头） */
  const sceneOptions: ComputedRef<DictOption<ComplaintScene>[]> = computed(() => COMPLAINT_SCENE_OPTIONS);

  const statusLabel = (status?: number | null): string => {
    if (status === null || status === undefined) return "-";
    return (
      statusOptions.value.find((o) => o.value === status)?.label ??
      COMPLAINT_STATUS_LABELS[status] ??
      String(status)
    );
  };

  const typeLabel = (type?: string | null): string => {
    if (!type) return "-";
    return (
      typeOptions.value.find((o) => o.value === type)?.label ??
      COMPLAINT_TYPE_OPTIONS.find((o) => o.value === type)?.label ??
      type
    );
  };

  const partyLabel = (party?: string | null): string => {
    if (!party) return "-";
    return (
      partyOptions.value.find((o) => o.value === party)?.label ??
      RESPONSIBLE_PARTY_OPTIONS.find((o) => o.value === party)?.label ??
      party
    );
  };

  const sceneLabel = (scene?: string | null): string =>
    COMPLAINT_SCENE_OPTIONS.find((o) => o.value === scene)?.label ?? (scene || "默认");

  /** 三组字典是否已就绪（未就绪时下拉展示回落常量，不阻塞渲染） */
  const dictReady = computed(
    () =>
      items(COMPLAINT_STATUS_DICT_CODE).length > 0 &&
      items(COMPLAINT_REASON_TYPE_DICT_CODE).length > 0 &&
      items(FAULT_DIRECTION_DICT_CODE).length > 0,
  );

  return {
    statusOptions,
    typeOptions,
    partyOptions,
    sceneOptions,
    statusLabel,
    typeLabel,
    partyLabel,
    sceneLabel,
    dictReady,
  };
}

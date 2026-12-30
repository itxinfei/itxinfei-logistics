import { useSettingsStore } from "@/stores";
import { maskPhone } from "@/utils/sensitive";

/**
 * 列表/详情里的手机号展示口径
 *
 * 后台默认明文（用户拍板：管理端不脱敏，方便客服回访与调度联系）；
 * 「项目配置」抽屉打开「手机号脱敏展示」后按 138****1234 打码，仅影响本机显示，不改接口数据。
 * 编辑表单不使用本函数，避免把打码串写回业务表。
 *
 * @param value 原始手机号（或含号码的文本）
 * @returns 空值统一返回 "-"
 */
export function displayPhone(value?: string | null): string {
  if (value === null || value === undefined || value === "") {
    return "-";
  }
  let masked = false;
  try {
    masked = useSettingsStore().maskMobile;
  } catch {
    // pinia 未就绪（单测/非组件上下文）时按默认明文
    masked = false;
  }
  return masked ? maskPhone(value) : String(value);
}

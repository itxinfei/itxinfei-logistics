/**
 * 个人信息展示脱敏工具（证件号与对外场景）
 *
 * 口径（2026-12-21 调整）：内部后台的业务页（订单、调度、派送、运输、司机、承运商等）
 * 手机号与详细地址按业务需要明文展示，不再统一打码；证件号（身份证/驾驶证/许可证等）
 * 仍按 CMP-01③ 打码，明文走独立权限的 reveal 入口。
 *
 * 本模块保留给：证件号类打码、对外页面（分享页/客户端由后端固定脱敏）、
 * 以及将来需要按角色或场景受控打码的调用点。改动前先确认真实业务需要。
 */

/**
 * 详细地址展示脱敏（R6-4「面单地址」）
 *
 * 口径（用户拍板）：省市区已有独立字段不受影响，详细地址保留前 6 字便于辨认大致位置，
 * 其余以省略号 + 圆点遮掩；过短地址（≤8 字）整段打码，避免前缀即全文。
 *
 * @param value 原始详细地址
 * @returns 脱敏后的文本；空值统一返回 "-"
 */
export function maskAddress(value?: string | null): string {
  if (value === null || value === undefined || value === "") {
    return "-";
  }
  const text = String(value);
  if (text.length <= 8) {
    return DOTS;
  }
  return `${text.slice(0, 6)}…${DOTS}`;
}

/**
 * 邮箱展示脱敏
 *
 * 口径：保留 @ 后域名，用户名最多保留前 2 位；用户名过短（≤2）只留首位，
 * 无 @ 或空值不做猜测性处理（返回 "-"），保持全站一致。
 */
export function maskEmail(value?: string | null): string {
  if (value === null || value === undefined || value === "") {
    return "-";
  }
  const text = String(value);
  const [name, domain] = text.split("@");
  if (!domain) {
    return text;
  }
  if (name.length <= 2) {
    return `${name[0] || ""}***@${domain}`;
  }
  return `${name.slice(0, 2)}***@${domain}`;
}

/** 遮掩用圆点串（与后端 SensitiveMasker.DOT 口径一致） */
const DOTS = "********";

/** 11 位手机号（1[3-9] 开头），保留前 3 后 4；固话等非手机号原样返回 */
const MOBILE_RE = /(?<![0-9])(1[3-9]\d)\d{4}(\d{4})(?![0-9])/;

/** 全局形态单独构造：带 g 的正则 test() 会推进 lastIndex，不能与上面混用 */
const MOBILE_RE_GLOBAL = new RegExp(MOBILE_RE.source, "g");

/**
 * 手机号展示脱敏
 *
 * @param value 原始值（可能含多个号码的文本）
 * @returns 脱敏后的文本；空值统一返回 "-"，与 formatNumber 口径一致
 */
export function maskPhone(value?: string | null): string {
  if (value === null || value === undefined || value === "") {
    return "-";
  }
  const text = String(value);
  if (!MOBILE_RE.test(text)) {
    // 非 11 位手机号（如固话）不做猜测性打码，保持原值
    return text;
  }
  return text.replace(MOBILE_RE_GLOBAL, "$1****$2");
}

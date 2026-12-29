/**
 * 大数安全 JSON 解析。
 *
 * 背景：后端 Jackson 仅把 BigInteger/BigDecimal 注册为字符串序列化
 * （WebManagerApplication#jsonMapperBuilderCustomizer），Long 主键仍按 JSON
 * number 输出。超过 Number.MAX_SAFE_INTEGER（2^53-1）的 ID（如演示数据
 * 9911000000000023）经默认 JSON.parse 会被舍入，导致列表显示与回传 ID 错误。
 *
 * 策略：词法扫描 JSON 文本——字符串字面量（含转义）原样复制；仅把「绝对值超过
 * 安全整数范围的整数 token」加引号变成字符串，其余 token 与 JSON.parse 完全一致。
 * 不做整段正则替换，避免误伤备注/原因等文本字段里的长数字。
 *
 * 根因修复（后端为 Long 注册 ToStringSerializer 并做双形态回归）已登记 99 台账技术债。
 */

const SAFE_INTEGER = BigInt(Number.MAX_SAFE_INTEGER);

/** 把 JSON 文本中超出 JS 安全整数范围的整数字面量转为字符串后再解析。 */
export function parseJsonBigIds(text: string): unknown {
  let out = "";
  let i = 0;
  const len = text.length;

  while (i < len) {
    const ch = text[i];

    // 字符串字面量：整体复制，跳过转义字符，避免误改文本中的数字
    if (ch === '"') {
      let j = i + 1;
      while (j < len) {
        const c = text[j];
        if (c === "\\") {
          j += 2;
          continue;
        }
        if (c === '"') {
          j += 1;
          break;
        }
        j += 1;
      }
      out += text.slice(i, j);
      i = j;
      continue;
    }

    // 数字 token（JSON number 文法：-?int(.frac)?(eExp)?）
    if (ch === "-" || (ch >= "0" && ch <= "9")) {
      let j = i + 1;
      while (j < len) {
        const c = text[j];
        if (
          (c >= "0" && c <= "9") ||
          c === "." ||
          c === "e" ||
          c === "E" ||
          c === "+" ||
          c === "-"
        ) {
          j += 1;
        } else {
          break;
        }
      }
      const token = text.slice(i, j);
      if (/^-?\d+$/.test(token)) {
        const big = BigInt(token);
        if (big > SAFE_INTEGER || big < -SAFE_INTEGER) {
          out += `"${token}"`;
        } else {
          out += token;
        }
      } else {
        // 小数/指数：金额等本就是字符串（BigDecimal 序列化），保持原样
        out += token;
      }
      i = j;
      continue;
    }

    out += ch;
    i += 1;
  }

  return JSON.parse(out);
}

/**
 * axios transformResponse 适配：行为对齐 axios 默认（字符串尝试 JSON 解析，
 * 解析失败原样返回），仅把 JSON.parse 替换为大数安全版本。
 * ArrayBuffer/Blob 等非字符串响应（验证码图片、文件下载）原样透传。
 */
export function bigIntSafeTransformResponse(data: unknown): unknown {
  if (typeof data !== "string") {
    return data;
  }
  try {
    return parseJsonBigIds(data);
  } catch {
    return data;
  }
}

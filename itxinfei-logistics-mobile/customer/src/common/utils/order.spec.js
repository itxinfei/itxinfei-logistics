import { describe, it, expect } from 'vitest';
import { ORDER_STATUS_MAP, statusInfo, displayStatus } from './order';
import { ORDER_STATUS_MAP as VIEW_MAP, orderStatusView } from '../constants';

/**
 * UI-007 同源守卫：状态文案只允许有一处定义（../constants.ts）。
 * 本测试一旦失败，说明 order.js 又写回了独立状态表或与真源漂移。
 */
describe('order 状态映射同源（UI-007）', () => {
  it('细状态表用例数与真源一致（12 个紧凑状态）', () => {
    expect(Object.keys(ORDER_STATUS_MAP)).toHaveLength(12);
    expect(Object.keys(ORDER_STATUS_MAP).sort()).toEqual(Object.keys(VIEW_MAP).sort());
  });

  it('每个状态的 label 与真源 text 逐条相等（不再出现第二份文案）', () => {
    for (const code of Object.keys(VIEW_MAP)) {
      expect(ORDER_STATUS_MAP[code].label).toBe(VIEW_MAP[code].text);
      expect(ORDER_STATUS_MAP[code].type).toBe(VIEW_MAP[code].type);
    }
  });

  it('7=网点出库归客户③运输中档，11=拒收单独成档', () => {
    expect(statusInfo(7)).toMatchObject({ label: '运输中', level: 3 });
    expect(statusInfo(11)).toMatchObject({ level: 6, type: 'error' });
  });

  it('未知/空状态回落「未知」，不抛错', () => {
    expect(statusInfo(null)).toEqual({ label: '未知', type: 'info', level: 0 });
    expect(statusInfo(99)).toEqual({ label: '未知', type: 'info', level: 0 });
    expect(orderStatusView(undefined).text).toBe('未知');
  });

  it('customerStatus 只覆盖文案，颜色仍跟随底层状态（终态不被刷成橙）', () => {
    expect(displayStatus({ status: 10, customerStatus: '待自取' })).toEqual({
      label: '待自取',
      type: 'success',
    });
    expect(displayStatus({ status: 1 })).toMatchObject({ label: '待取件', type: 'warning' });
  });
});

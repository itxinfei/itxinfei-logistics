/* ============================================
   心飞物流TMS 移动端 · 网络层统一封装
   规范来源：docs/需求文档/19-客户小程序开发任务卡.md P0-1
   - 统一走网关（H5: /prod-api 经容器 nginx 反代；小程序/App 后续换完整域名）
   - 请求头 token（非 Authorization）
   - code===0 成功；401 清 token 跳登录（无 refreshToken，禁止静默刷新）
   ============================================ */

import { isDemo, resolveDemo, DEMO_MISS } from '../../demo/mock.js';
import { TOKEN_KEY } from '../config';

// 网关前缀：
// - H5 产物可能挂在 /app/customer/ 这类子路径（单体版 / 演示站），此时以 / 开头的地址会被
//   当成"当前目录相对地址"，请求会打到 /app/customer/prod-api/... 而 404，故补成 origin 绝对地址；
// - 小程序 / App 没有 window，保持 VITE_API_BASE（构建时注入完整域名）或默认值不变。
const API_BASE_RAW = (import.meta.env && import.meta.env.VITE_API_BASE) || '/prod-api';
const BASE_URL =
  typeof window !== 'undefined' && API_BASE_RAW.startsWith('/')
    ? window.location.origin + API_BASE_RAW
    : API_BASE_RAW;

/**
 * 统一请求
 * @param {Object} options { url, method, data, header, loading }
 * @returns {Promise<any>} 成功返回 res.data（业务数据）
 */
/** 401 统一处理：清登录态跳登录（无 refreshToken，禁止静默刷新） */
export function handle401() {
  uni.removeStorageSync(TOKEN_KEY);
  uni.removeStorageSync('userInfo');
  uni.reLaunch({ url: '/pages/customer/login/index' });
}

export function request(options) {
  // 演示模式：不落网络，按路径直接返回本地假数据（构建产物零后端依赖）
  // 不挂 setTimeout：定时器一旦被宿主节流，Promise 会永久 pending，页面停在"正在获取"
  if (isDemo()) {
    const mockLoading = !!(options && options.loading);
    if (mockLoading) uni.showLoading({ title: '加载中...' });
    let mock = DEMO_MISS;
    try {
      mock = resolveDemo(options.url, options.method || 'GET', options.data || {});
    } catch (e) {
      // 假数据层自身异常也不外泄，按"未命中"降级，页面拿到空对象继续渲染
      mock = DEMO_MISS;
    }
    if (mockLoading) uni.hideLoading();
    if (mock !== DEMO_MISS && mock && mock.success === false) {
      // 演示层同样还原失败语义：假数据用 { success:false, msg } 表达业务失败，
      // 不在这里 reject 的话页面 catch 永远收不到错误（会把取件码校验失败显示成成功）
      const msg = mock.msg || '请求失败，请稍后重试';
      uni.showToast({ title: msg, icon: 'none', duration: 2500 });
      return Promise.reject(mock);
    }
    return Promise.resolve(mock === DEMO_MISS ? {} : mock);
  }
  return new Promise((resolve, reject) => {
    const token = uni.getStorageSync(TOKEN_KEY) || '';
    // loading 参数：调用方传 { loading: true } 时统一提示（finally 兜底关闭）
    const loading = !!(options && options.loading);
    if (loading) uni.showLoading({ title: '加载中...' });
    const hideLoading = () => { if (loading) uni.hideLoading(); };
    uni.request({
      url: BASE_URL + options.url,
      method: options.method || 'GET',
      data: options.data || {},
      timeout: 15000,
      header: {
        'token': token,
        'Content-Type': 'application/json',
        ...(options.header || {})
      },
      success: (res) => {
        const body = res.data;
        // 401：清登录态跳登录
        if (res.statusCode === 401 || (body && body.code === 401)) {
          handle401();
          hideLoading();
          reject(body || { code: 401, msg: '登录已过期' });
          return;
        }
        if (body && body.code === 0) {
          resolve(body.data !== undefined ? body.data : body);
        } else {
          const msg = (body && body.msg) || '请求失败，请稍后重试';
          uni.showToast({ title: msg, icon: 'none', duration: 2500 });
          hideLoading();
          reject(body || { code: -1, msg });
        }
      },
      fail: (err) => {
        hideLoading();
        uni.showToast({ title: '网络异常，请重试', icon: 'none' });
        // network 标记：供离线队列判定「网络层失败」用，避免依赖 toast 文案
        reject(Object.assign(err || {}, { network: true }));
      }
    });
  });
}

export { BASE_URL };

/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://github.com/itxinfei/itxinfei-logistics
 * 描述：演示层空桩——真实构建用 vite 插件指向本文件，产物不含任何假数据与水印文案
 */

export const isDemo = () => false;

export const DEMO_MISS = Symbol('demo-miss');

export const DEMO_USER = null;

export const DEMO_ATTACHMENT = {};

export function demoCaptcha() {
  return { src: '' };
}

export function checkDemoCaptcha() {
  return false;
}

export function resolveDemo() {
  return DEMO_MISS;
}

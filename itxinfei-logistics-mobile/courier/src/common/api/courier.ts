// 快递员端接口封装：路径常量化，页面禁止硬编码接口路径
// 修改点：driver 复制本文件后把 BASE_URL 前缀改为 /web-driver 并替换接口。
import {
  BASE_URL,
  NETTY_BASE,
  AUTH_BASE,
  CAPTCHA_URL,
  LOGIN_URL,
  TOKEN_KEY,
  TOKEN_HEADER,
  TENANT_CODE,
} from '../config'
import { get, post, put, handle401 } from '../request'
import { isDemo, demoCaptcha, checkDemoCaptcha, DEMO_ATTACHMENT } from '../../demo/mock.js'
import { enqueueOffline, type OfflineItem } from '../utils/offline'
import { trimQueue } from '../utils/flushQueue'

// 写操作离线兜底（DRV-04）：仅网络层失败（request 封装带 network 标记）入队；
// 业务错误码（如库存不足/状态不允许）与 401 不入队，避免恢复后重复提交垃圾。
function withOfflineQueue<T>(p: Promise<T>, item: Omit<OfflineItem, 'ts'>): Promise<T> {
  return p.catch((e: any) => {
    const networkErr = e?.network === true || String(e?.message || '') === '网络连接失败'
    if (networkErr && typeof e?.code === 'undefined') {
      enqueueOffline(item)
      trimQueue()
    }
    throw e
  })
}
// 签收二态 / 异常类型常量（定义在 constants.ts，便于页面从本模块统一引入）
export { DELIVERED_SIGN, DELIVERED_REJECT, COURIER_EXCEPTION_TYPES } from '../constants'

// ============ 鉴权（三端共用 itxinfei-logistics-auth）============
export function captchaSrc(key: string): string {
  // 演示模式不请求验证码接口，给本地生成的随机图，登录时必须手动输入图上字符
  if (isDemo()) return demoCaptcha(key).src
  return CAPTCHA_URL + '?key=' + key
}
export function loginApi(data: {
  account: string
  password: string
  key: string
  code: string
  tenantCode?: string
}) {
  // 演示模式先校验手输验证码，输错不进入登录流程
  if (isDemo() && !checkDemoCaptcha(data.code)) {
    return Promise.reject(new Error('验证码错误'))
  }
  // 企业编码为登录必填项（后端 LoginParamDTO 校验），统一在此注入
  return post(LOGIN_URL, { ...data, tenantCode: TENANT_CODE })
}

// ============ 首页 / 个人 ============
// 各状态计数（query: taskType,status,keyword,date）
export function courierCount(params: any) {
  return get(BASE_URL + '/courier/count', params)
}
export function userProfile() {
  return get(BASE_URL + '/user/profile')
}

// ============ 取派任务 ============
// 任务分页：pagesize 全小写；返回 data.{items,counts}；可选 lng/lat/sort=distance（DIS-01 距离与排序）
export function pickupDispatchPage(params: any) {
  return get(BASE_URL + '/courier/pickupDispatch', params)
}
// 抢单池（DIS-01 / D-56）：只返回本网点「待人工分配」任务；快递员身份与网点取登录态，前端不传
export function grabPool(params?: any) {
  return get(BASE_URL + '/courier/grabPool', params)
}
// 抢单（DIS-01 / D-56）：并发冲突/已指派由后端返回业务错误码，请求层统一提示
export function grabTask(id: string) {
  return post(BASE_URL + '/courier/grab/' + encodeURIComponent(id))
}
export function taskDetail(id: string) {
  return get(BASE_URL + '/courier/detail', { id })
}
export function taskRoute(id: string) {
  return get(BASE_URL + '/courier/route', { id })
}
// ============ 末端路线（《109》§4.3 / M3 缺口 6）============
// 今日末端路线：后端按 route_seq 升序返回剩余取派件停靠点，seq=null 表示未排线（由后端排在最后）；
// courierId 取登录态，前端不传参；dispatch 不可用时后端回 503，页面走失败态重试。
export interface TerminalRoutePoint {
  /** 取派件任务id */
  taskId: number
  /** 关联订单id */
  orderId: number
  /** 1 取件 / 2 派件 */
  taskType: number
  /** 任务状态（1待执行 2进行中 3待确认…） */
  status?: number
  /** 末端顺序号，null=未排线 */
  seq?: number | null
  orgId?: number
  orgName?: string
  /** 网点坐标口径随 sys_org，未维护为 null */
  lng?: string | null
  lat?: string | null
}
export function terminalRouteToday(): Promise<TerminalRoutePoint[]> {
  return get(BASE_URL + '/courier/terminal-route/today')
}
// 联系客户取号（PI-02）：详情里的收寄件人号码已脱敏，拨号前按次取真号；
// 后端强制归属校验并记审计日志（谁/何时/哪个订单/哪一方），越权返回 403
export function contactPhone(id: string, type: 'sender' | 'receiver') {
  return get(BASE_URL + '/courier/contact-phone', { id, type })
}
// 运费试算（courier 版 MailingSaveDTO：必填 orderNumber，无地址字段）
export function totalPrice(data: any) {
  return post(BASE_URL + '/courier/totalPrice', data)
}

// ============ 附件上传（multipart，业务标识 bizType=courier）============
// 统一返回 { id, url }（id 即可匿名访问的 view URL 字符串，file-server 无元数据/无独立附件 id）；
// 异常上报 attachmentIds 取该值。照片/签名禁 base64 直塞业务请求体
export function attachmentUpload(
  filePath: string,
  bizType = 'courier'
): Promise<{ id: string; url: string }> {
  // 演示模式：不上传，直接返回本地占位图（照片 / 签名展示用）
  if (isDemo()) return Promise.resolve({ ...DEMO_ATTACHMENT })
  const token = uni.getStorageSync(TOKEN_KEY)
  const header: Record<string, string> = {}
  if (token) header[TOKEN_HEADER] = token
  return new Promise((resolve, reject) => {
    uni.uploadFile({
      url: BASE_URL + '/attachment/upload',
      filePath,
      name: 'file',
      // web-courier BFF 只取 file、bizType 服务端硬编码 "courier"，formData 当前不被消费；
      // 仍按 file-server 真实入参名 bizType 传递，兼容日后直传
      formData: { bizType },
      header,
      success: (res) => {
        // token 过期：清 token 回登录页（与 request 封装一致；文件上传不走 request 封装）
        if (res.statusCode === 401) {
          handle401()
          reject(new Error('登录已过期'))
          return
        }
        try {
          const body = JSON.parse(res.data)
          if (body.code === 401) {
            handle401()
            reject(new Error('登录已过期'))
            return
          }
          if (body.code === 0 || body.code === undefined) {
            // file-server 为无元数据纯文件存储，data 直接是可匿名访问的 view URL（无独立附件 id）。
            // 统一规整为 { id, url }：id 取该 URL——异常上报 attachmentIds 非空校验/凭证留痕用的就是它，
            // 签收等场景亦以此 URL 作为凭证值。兼容后端日后返回对象的形态。
            const d = body.data
            const url = typeof d === 'string' ? d : d?.url || ''
            resolve({ id: url, url })
          } else {
            uni.showToast({ title: body.msg || '上传失败', icon: 'none' })
            reject(new Error(body.msg || '上传失败'))
          }
        } catch (e) {
          reject(new Error('上传响应解析失败'))
        }
      },
      fail: () => {
        uni.showToast({ title: '上传失败', icon: 'none' })
        reject(new Error('上传失败'))
      },
    })
  })
}

// ============ 派送签收 / 拒收（路径 status：仅 "1" 签收 / "0" 拒收）============
// 签收凭证（B2）：signPictures=现场照片URL数组(≤3，已烧录时间/GPS水印)、
// signSignature=手写签名图URL（签收必填）、signRemark=签收备注/拒收原因（拒收必填）
// FEAT-010：signLng/signLat(GCJ-02)/signTime 为选填结构化追溯字段，与图片水印同源、由服务端落库
export interface DeliveredBody {
  signPictures?: string[]
  signSignature?: string
  signRemark?: string
  signLng?: string
  signLat?: string
  signTime?: string
  /** C20 部分签收：计划件数（整单），留空=全签 */
  planQuantity?: number
  /** C20 部分签收：实收件数，< planQuantity 判部分签收 */
  receivedCount?: number
  /** C20 部分签收原因（实收<计划时必填） */
  partialReason?: string
}
export function delivered(tranOrderId: string, status: string, data?: DeliveredBody) {
  const url = BASE_URL + '/courier/delivered/' + tranOrderId + '/' + status
  return withOfflineQueue(put(url, data), {
    id: 'delivered_' + tranOrderId + '_' + status,
    url,
    method: 'PUT',
    data,
  })
}
// ============ 电子面单（A-5 /《104》）============
// orderId = oms_order.id（任务详情里的 orderNumber 字段即此值，命名沿历史口径）
// 面单由签收成功事件自动生成；此处只做「查看/打印」，生成失败不影响签收
export function waybillDetail(orderId: string) {
  return get(BASE_URL + '/waybill/' + orderId)
}
export function waybillPrint(orderId: string) {
  return post(BASE_URL + '/waybill/' + orderId + '/print', {})
}
// 入库
export function warehousing(tranOrderId: string) {
  const url = BASE_URL + '/courier/warehousing/' + tranOrderId
  return withOfflineQueue(put(url), {
    id: 'warehousing_' + tranOrderId,
    url,
    method: 'PUT',
  })
}
// 入自提点（VLG-03）：自提点自取件送达自提点后标记；pickupOrgId 为后端 @RequestParam，须拼在 URL query 上
export function pickupArrive(tranOrderId: string, pickupOrgId: string) {
  const url =
    BASE_URL +
    '/courier/pickup-arrive/' +
    tranOrderId +
    '?pickupOrgId=' +
    encodeURIComponent(pickupOrgId || '')
  return withOfflineQueue(put(url), {
    id: 'pickupArrive_' + tranOrderId + '_' + (pickupOrgId || ''),
    url,
    method: 'PUT',
  })
}
// 交接
export function handover(tranOrderId: string) {
  const url = BASE_URL + '/courier/handover/' + tranOrderId
  return withOfflineQueue(put(url), {
    id: 'handover_' + tranOrderId,
    url,
    method: 'PUT',
  })
}

// ============ 揽收（P0-4 收寄验视）============
// 后端在写入前硬校验：inspected 必须为 1、inspectResult 不能为空且不能是 2（拒收）。
// 结论要等后端明确回执，故不进离线队列（离线排队会把「被拒」延迟成假成功）。
export interface PickupCollectBody {
  /** 任务对应的订单 id（= 详情里的 orderNumber，后端按它做订单-任务绑定校验） */
  orderNumber: string
  /** 固定 1，表示已完成开箱验视 */
  inspected: 1
  /** 1 通过 / 3 需开箱复核；2 拒收不允许揽收，走拒收流程 */
  inspectResult: 1 | 3
  /** 开箱所见实际内件品名 */
  innerGoods?: string
  /** 实测重量（kg） */
  actualWeight?: number | string
}
export function pickupCollect(id: string, data: PickupCollectBody) {
  return put(BASE_URL + '/courier/detail/' + id, data)
}

// ============ 身份证核验（POST 非 GET，form/query：orderNumber,code）============
export function verifyIdCard(params: { orderNumber: string; code: string }) {
  return post(BASE_URL + '/courier/verifyIdCard', params)
}

// ============ 轨迹（免鉴权 /netty-service，只认 businessId+type，无 orderId）============
export function traceLatest(businessId: string, type = 'courier') {
  return get(NETTY_BASE + '/trace/latest', { businessId, type })
}
export function traceReplay(businessId: string, type = 'courier') {
  return get(NETTY_BASE + '/trace/replay', { businessId, type })
}

// ============ 异常上报（三要素：exceptionType + attachmentIds(>=1) + remark）============
export function exceptionReport(data: any) {
  // 幂等键取客户端生成的 id（若有）；否则按任务+类型生成稳定键，重复补传不会建两条异常
  const bizId = data && (data.id || data.exceptionId)
  const key = bizId || (data && data.transportOrderId ? data.transportOrderId + '_' + data.exceptionType : '')
  return withOfflineQueue(post(BASE_URL + '/courier/exception/report', data), {
    id: 'exceptionReport_' + (key || Date.now()),
    url: BASE_URL + '/courier/exception/report',
    method: 'POST',
    data,
  })
}

// ============ 基础数据 ============
export function areaSimple(parentId: number) {
  return get(BASE_URL + '/common/area/simple', { parentId })
}
export function goodsTypeAll() {
  return get(BASE_URL + '/goodsType/all')
}

// 司机端接口封装：路径常量化，页面禁止硬编码接口路径
// 修改点：由 courier.ts 镜像改写为本端（/web-driver）业务接口。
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
import { enqueueOffline } from '../utils/offline'
import { trimQueue } from '../utils/flushQueue'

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

// ============ 货物 / 司机作业单 ============
// 待提货分页：pagesize 全小写；返回 data.{items,counts}
export function cargoWait(params: any) {
  return get(BASE_URL + '/business/cargo/wait', params)
}
// 在途（单对象 CargoTranTaskDTO，非列表）
export function cargoOnTheWay() {
  return get(BASE_URL + '/business/cargo/onTheWay')
}
// 历史分页
export function cargoHistory(params: any) {
  return get(BASE_URL + '/business/cargo/history', params)
}
// 司机作业单详情（id 是 DriverJobId）
export function cargoDetail(id: string) {
  return get(BASE_URL + '/business/cargo/detail', { id })
}
// 关联订单列表（id 是 DriverJobId）
export function cargoOrders(id: string, keyword?: string) {
  return get(BASE_URL + '/business/cargo/orders', { id, ...(keyword ? { keyword } : {}) })
}

// ============ 附件上传（multipart，业务标识 bizType=driver）============
// 统一返回 { id, url }（id 即可匿名访问的 view URL 字符串，file-server 无元数据/无独立附件 id）；
// 提货/送达照片字段（cargoPickUpPicture/deliverPicture）与异常 attachmentIds 均取该值。禁 base64 直塞请求体
export function attachmentUpload(
  filePath: string,
  bizType = 'driver'
): Promise<{ id: string; url: string }> {
  // 演示模式：不上传，直接返回本地占位图（提货 / 送达 / 异常照片展示用）
  if (isDemo()) return Promise.resolve({ ...DEMO_ATTACHMENT })
  const token = uni.getStorageSync(TOKEN_KEY)
  const header: Record<string, string> = {}
  if (token) header[TOKEN_HEADER] = token
  return new Promise((resolve, reject) => {
    uni.uploadFile({
      url: BASE_URL + '/attachment/upload',
      filePath,
      name: 'file',
      // web-driver BFF 只取 file、bizType 服务端硬编码 "driver"，formData 当前不被消费；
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
            // file-server 为无元数据纯文件存储，data 直接是 view URL 字符串；规整为 { id, url }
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

// ============ 提货 / 送达（不传 status，经纬度由定位取得）============
// 提货：body 仅含 id（DriverJobId）+ 提货照片
export function cargoPickUp(data: { id: string; cargoPickUpPicture?: string }) {
  return put(BASE_URL + '/business/cargo/pickUp', data)
}
// 送达：body 含 id + 经纬度 + 签收照片
export function cargoFinish(data: {
  id: string
  deliverLatitude: number
  deliverLongitude: number
  deliverPicture?: string
}) {
  return put(BASE_URL + '/business/cargo/finish', data)
}

// ============ 车辆 / 用户 ============
// 车辆信息（id 是车辆 id）
export function carInfo(id: string) {
  return get(BASE_URL + '/business/car/info', { id })
}
// 个人资料
export function userProfile() {
  return get(BASE_URL + '/user/profile')
}

// ============ 证照到期提醒（CMP-01，仅返回本人未处理项）============
// 字段与 base 侧 LicenseReminderDto 对齐：licenseType/dueDate/level/remainingDays/...
export interface LicenseReminderItem {
  id: string
  sourceType: number
  licenseType: string
  ownerId: string
  dueDate: string
  level: number
  status: number
  remainingDays: number
}
export function licenseReminderMy(): Promise<LicenseReminderItem[]> {
  // ownerId 由后端从登录态取，前端不传；返回 data 为数组（空数组也算正常）
  return get(BASE_URL + '/license-reminder/my')
}
// 换证申请（Q-X40）：提交受理凭证/审批单号 → 该提醒进入「换证在途」临时态
// 只能操作本人名下提醒：ownerIdCheck 由 BFF 取登录态，前端不传
export function licenseRenewApply(id: string, voucher: string) {
  return put(BASE_URL + `/license-reminder/my/${id}/renew-apply`, { voucher })
}

// ============ 异常上报（三要素：exceptionType + attachmentIds(>=1) + remark）============
// reporterId 由 token 取，前端不传；transportTaskId 可选
export function exceptionReport(data: {
  exceptionType: string
  attachmentIds: string[]
  remark: string
  transportTaskId?: string
  longitude?: number
  latitude?: number
}) {
  return post(BASE_URL + '/business/cargo/exception/report', data)
}

// ============ 轨迹（免鉴权 /netty-service，只认 businessId+type，无 orderId）============
export function traceLatest(businessId: string, type = 'truck') {
  return get(NETTY_BASE + '/trace/latest', { businessId, type })
}
export function traceReplay(businessId: string, type = 'truck') {
  return get(NETTY_BASE + '/trace/replay', { businessId, type })
}

// ============ 后台定位上报（免鉴权，无网入离线队列）============
// body：businessId,name,phone,licensePlate,type,lng,lat,currentTime,team,transportTaskId,coordSystem,source
// source 统一 'MOBILE'，coordSystem 统一 'WGS84'
export function locationPush(data: any) {
  // 演示模式不真发定位，直接成功，避免落进离线队列反复重试
  if (isDemo()) return Promise.resolve({ success: true })
  const token = uni.getStorageSync(TOKEN_KEY)
  const header: Record<string, string> = { 'content-type': 'application/json' }
  if (token) header[TOKEN_HEADER] = token
  return new Promise<any>((resolve, reject) => {
    uni.request({
      url: NETTY_BASE + '/netty/push',
      method: 'POST',
      data,
      header,
      // 定位上报失败静默入离线队列，避免频繁弹窗；仅 HTTP 2xx 判成功（DRV-04）
      success: (res: any) => {
        if (res.statusCode >= 200 && res.statusCode < 300) {
          resolve(res.data)
          return
        }
        if (res.statusCode === 401) {
          handle401()
        }
        enqueueOffline({
          id: 'loc_' + Date.now() + '_' + Math.floor(Math.random() * 10000),
          url: NETTY_BASE + '/netty/push',
          method: 'POST',
          data,
        })
        trimQueue()
        reject(new Error('定位上报失败，已加入离线队列'))
      },
      fail: () => {
        enqueueOffline({
          id: 'loc_' + Date.now() + '_' + Math.floor(Math.random() * 10000),
          url: NETTY_BASE + '/netty/push',
          method: 'POST',
          data,
        })
        trimQueue()
        reject(new Error('定位上报失败，已加入离线队列'))
      },
    })
  })
}

// ============ 基础数据 ============
export function areaSimple(parentId: number) {
  return get(BASE_URL + '/common/area/simple', { parentId })
}

// ============ 我的绩效（《79》卡 F ④，只读本人月度快照）============
// 不传 driverId：后端一律按登录态取本人，参数里给了也不认
export interface MyKpi {
  month: string | null
  driverId: number | string
  collected: boolean
  scorecard: {
    statMonth: string
    driverName?: string | null
    jobCount: number
    completedCount: number
    onTimeCount: number
    lateCount: number
    onTimeRate: number | null
    avgDelayMinutes: number | null
    exceptionCount: number
    claimAmount: number
    complaintCount?: number
    sigmaFlag: number
    sigmaZ: number | null
  } | null
  scopeNote: string
}
export function myKpi(month?: string): Promise<MyKpi> {
  return get(BASE_URL + '/kpi/my', month ? { month } : {})
}

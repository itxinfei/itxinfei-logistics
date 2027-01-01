import request from "@/utils/request";

/**
 * 定时调度任务（DSP-06）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager 的 ManagerScheduleJobController（薄转发至 dispatch）：
 * - GET    /schedule/page           机构任务树
 * - GET    /schedule/{id}           任务详情
 * - GET    /schedule/dispatch/{id}  按机构查任务
 * - POST   /schedule/dispatch       新增或修改机构任务
 * - PUT    /schedule                修改任务
 * - DELETE /schedule                批量删除
 * - PUT    /schedule/run/{id}       立即执行
 * - PUT    /schedule/pause/{id}     暂停
 * - PUT    /schedule/resume/{id}    恢复
 */
const BASE_URL = "/api/manager/schedule";

/** 机构任务树节点（OrgJobTreeDTO：机构节点 + 可选任务字段） */
export interface ScheduleOrgJobRow {
  id: string;
  name?: string;
  orgType?: number;
  children?: ScheduleOrgJobRow[];
  /** 定时任务ID（disp_schedule_job.id），未配置时为空 */
  jobId?: string;
  params?: string;
  cronExpression?: string;
  /** 任务状态：0 暂停 / 1 正常 */
  jobStatus?: number;
  remark?: string;
}

/** 任务表单（对应 ScheduleJobDTO 常用字段） */
export interface ScheduleJobForm {
  id?: string;
  businessId: string;
  cronExpression: string;
  params?: string;
  remark?: string;
}

const ScheduleAPI = {
  page(params?: Record<string, unknown>) {
    return request<unknown, ScheduleOrgJobRow[]>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  info(id: string) {
    return request<unknown, ScheduleJobForm>({
      url: `${BASE_URL}/${id}`,
      method: "get",
    });
  },

  dispatchInfo(orgId: string) {
    return request<unknown, ScheduleJobForm>({
      url: `${BASE_URL}/dispatch/${orgId}`,
      method: "get",
    });
  },

  saveOrUpdate(data: ScheduleJobForm) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/dispatch`,
      method: "post",
      data,
    });
  },

  update(data: ScheduleJobForm) {
    return request<unknown, unknown>({
      url: `${BASE_URL}`,
      method: "put",
      data,
    });
  },

  remove(ids: string[]) {
    return request<unknown, unknown>({
      url: `${BASE_URL}`,
      method: "delete",
      data: ids,
    });
  },

  run(id: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/run/${id}`,
      method: "put",
    });
  },

  pause(id: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/pause/${id}`,
      method: "put",
    });
  },

  resume(id: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/resume/${id}`,
      method: "put",
    });
  },
};

export default ScheduleAPI;

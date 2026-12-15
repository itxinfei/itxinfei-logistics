<template>
  <view class="agreement-page">
    <!-- 演示模板提示：正式上线前须由运营/法务补全主体、联系方式、备案并审核 -->
    <view class="agreement-banner">
      <text class="agreement-banner__title">演示版协议模板</text>
      <text class="agreement-banner__desc">
        本页为心飞物流 TMS 快递员端演示环境的协议交互模板，用于演示登录合规流程；正式上线前须由运营/法务补充运营主体、联系方式、备案号并完成审核。演示环境数据为模拟，不产生真实派单、签收与结算。
      </text>
    </view>

    <view class="agreement-card">
      <view class="agreement-doc__head">
        <text class="agreement-doc__title">{{ doc.title }}</text>
        <text class="agreement-doc__updated">更新日期：2026-12-09（演示模板） · 生效日期：正式发布之日</text>
      </view>

      <view v-for="(sec, i) in doc.sections" :key="i" class="agreement-section">
        <text class="agreement-section__h">{{ sec.h }}</text>
        <text v-for="(p, j) in sec.p" :key="j" class="agreement-section__p">{{ p }}</text>
      </view>
    </view>

    <view class="agreement-footer">
      <u-button type="primary" shape="circle" text="返回登录" @click="goBack" />
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { safeReLaunch } from '@/common/nav.js'

const type = ref<'user' | 'privacy'>('user')
onLoad((options) => {
  type.value = options && options.type === 'privacy' ? 'privacy' : 'user'
})

const USER_DOC = {
  title: '心飞物流快递员端用户协议（演示模板）',
  sections: [
    {
      h: '一、协议的接受与变更',
      p: [
        '您注册、登录或使用心飞物流快递员端（以下简称“本服务”），即视为已阅读并同意本协议。本协议为演示环境模板，正式条款以应用内发布的版本为准。',
        '我们可能根据法律法规与业务调整更新本协议，重大变更将在应用内提示并重新征得您的同意。',
      ],
    },
    {
      h: '二、服务内容',
      p: [
        '本服务为快递员提供取派任务接收、扫码接单、电子签收、入库与交接、异常上报、路由轨迹与绩效统计等快递配送协同功能，具体以实际开通范围为准。',
        '演示环境中的任务、运单、签收与绩效数据均为模拟数据，不构成真实派单、配送、签收或结算。',
      ],
    },
    {
      h: '三、账号与安全',
      p: [
        '您应使用真实工号与身份信息注册并妥善保管账号、密码与验证码；账号仅限本人使用，不得转借、出租或售卖。',
        '如发现账号被盗用或异常登录，请立即联系所属网点或平台管理员。',
      ],
    },
    {
      h: '四、配送行为规范',
      p: [
        '您应按任务要求及时取件、派送与签收，如实扫描运单、上传签收凭证与异常照片，不得虚假签收、伪造轨迹、刷单或违规截留快件。',
        '不得利用本服务从事违法违规活动或侵犯客户隐私；违反规范的，平台有权采取警告、停派、封号等措施，并依法追究责任。',
      ],
    },
    {
      h: '五、任务、签收与结算',
      p: [
        '任务分配、签收状态、异常处理与绩效结算以系统记录及正式合作/劳动协议为准；演示环境不发生真实结算。',
        '因您操作不当、虚假签收或未按规范上传凭证造成的损失，按正式协议与法律规定处理。',
      ],
    },
    {
      h: '六、知识产权',
      p: [
        '本服务的软件、界面、商标、标识与数据等知识产权归心飞物流或相应权利人所有，未经许可不得复制、传播或商用。',
      ],
    },
    {
      h: '七、免责与责任限制',
      p: [
        '因不可抗力、客户原因、基础运营商或合作方原因导致的延误或异常，按法律规定及正式协议处理；演示环境不提供真实配送与结算保障。',
      ],
    },
    {
      h: '八、法律适用与争议解决',
      p: [
        '本协议适用中华人民共和国法律。争议优先协商解决；协商不成的，按正式协议约定的管辖方式处理。',
      ],
    },
    {
      h: '九、联系我们',
      p: [
        '运营主体、客服与申诉渠道、联系地址将在正式发布时补充；演示阶段暂以“心飞物流”品牌名义展示。',
      ],
    },
  ],
}

const PRIVACY_DOC = {
  title: '心飞物流快递员端隐私政策（演示模板）',
  sections: [
    {
      h: '一、引言与适用范围',
      p: [
        '本政策说明快递员端如何收集、使用、存储、共享与保护您的个人信息。演示环境以交互演示为目的，默认不向真实生产后端传输敏感个人信息（具体以演示适配器实现为准）。',
      ],
    },
    {
      h: '二、我们收集的信息',
      p: [
        '账号与身份信息：账号/工号、姓名、手机号、所属网点、登录密码（加密存储）与验证码。',
        '配送作业信息：取派任务、运单号、扫码记录、电子签收记录、入库/交接记录、异常上报与签收/面单照片。',
        '位置与轨迹信息：为任务调度、路由轨迹与考勤，在您授权后收集粗略或精确位置信息。',
        '设备与日志信息：设备型号、操作系统、IP 地址、应用版本、操作与崩溃日志，用于安全风控与故障排查。',
      ],
    },
    {
      h: '三、信息使用目的',
      p: [
        '用于登录认证、任务分配与取派签收、轨迹与异常处理、绩效统计与结算、安全风控及客服申诉。',
        '位置、相机、存储等权限仅在对应功能使用时按需申请，您可在系统设置中关闭；关闭后相关功能可能无法使用，但不影响其他功能。',
      ],
    },
    {
      h: '四、共享、委托处理与公开披露',
      p: [
        '仅在配送履约、网点管理、结算与安全所必需的范围内，向所属网点、承运商及支付、短信、地图等合作方共享最小必要信息，并要求其保密。',
        '演示环境不实际对外共享或传输真实个人信息；除法律法规要求或您同意外，不会公开披露您的个人信息。',
      ],
    },
    {
      h: '五、存储与安全保护',
      p: [
        '个人信息采用加密传输、访问控制与操作审计等措施保护，保存期限以实现配送、结算与合规目的所必需为限，超期后删除或匿名化。',
      ],
    },
    {
      h: '六、您的权利',
      p: [
        '您有权查询、更正、删除个人信息，撤回授权同意，注销账号并获取个人信息副本；可通过所属网点、客服或应用内设置行使。',
      ],
    },
    {
      h: '七、未成年人保护',
      p: [
        '本服务面向成年快递从业人员。若发现误收集未成年人信息，将尽快删除。',
      ],
    },
    {
      h: '八、政策更新',
      p: [
        '涉及收集范围、使用目的或共享对象等重大变更时，我们将在应用内显著提示并重新征得您的同意。',
      ],
    },
    {
      h: '九、联系我们',
      p: [
        '个人信息保护负责人、客服与申诉邮箱、电话及地址将在正式发布时补充；演示阶段暂以“心飞物流”品牌名义展示。',
      ],
    },
  ],
}

const doc = computed(() => (type.value === 'privacy' ? PRIVACY_DOC : USER_DOC))

const goBack = () => {
  uni.navigateBack({
    fail: () => safeReLaunch('/pages/courier/login/index'),
  })
}
</script>

<style lang="scss" scoped>
.agreement-page {
  min-height: 100vh;
  background: var(--c-bg);
  padding: var(--s-4);
  padding-bottom: calc(var(--s-10) + env(safe-area-inset-bottom));
  box-sizing: border-box;
}
.agreement-banner {
  background: var(--c-primary-light);
  border: 1rpx solid var(--c-primary);
  border-radius: var(--r-md);
  padding: var(--s-4);
  margin-bottom: var(--s-4);
  display: flex;
  flex-direction: column;
  gap: var(--s-2);
}
.agreement-banner__title {
  font-size: var(--f-aux);
  font-weight: var(--fw-semibold);
  color: var(--c-primary);
}
.agreement-banner__desc {
  font-size: var(--f-tip);
  line-height: var(--lh-body);
  color: var(--c-text-2);
}
.agreement-card {
  /* DESIGN.md §5：描边与阴影二选一，文档卡按 .card 口径留描边、不叠阴影 */
  background: var(--c-surface);
  border: 1rpx solid var(--c-border);
  border-radius: var(--r-lg);
  padding: var(--s-6) var(--s-5);
}
.agreement-doc__head {
  display: flex;
  flex-direction: column;
  gap: var(--s-2);
  padding-bottom: var(--s-4);
  border-bottom: 1rpx solid var(--c-border);
}
.agreement-doc__title {
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  line-height: var(--lh-tight);
  color: var(--c-text-1);
}
.agreement-doc__updated {
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
.agreement-section {
  padding-top: var(--s-5);
  display: flex;
  flex-direction: column;
  gap: var(--s-2);
}
.agreement-section__h {
  font-size: var(--f-body);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
}
.agreement-section__p {
  font-size: var(--f-aux);
  line-height: var(--lh-body);
  color: var(--c-text-2);
}
.agreement-footer {
  margin-top: var(--s-6);
}
</style>

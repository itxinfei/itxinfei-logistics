<template>
  <view class="agreement-page">
    <!-- 演示模板提示：正式上线前须由运营/法务补全主体、联系方式、备案并审核 -->
    <view class="agreement-banner">
      <text class="agreement-banner__title">演示版协议模板</text>
      <text class="agreement-banner__desc">
        本页为心飞物流 TMS 司机端演示环境的协议交互模板，用于演示登录合规流程；正式上线前须由运营/法务补充运营主体、联系方式、备案号并完成审核。演示环境数据为模拟，不产生真实运输、定位与视频推流。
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
  title: '心飞物流司机端用户协议（演示模板）',
  sections: [
    {
      h: '一、协议的接受与变更',
      p: [
        '您注册、登录或使用心飞物流司机端（以下简称“本服务”），即视为已阅读并同意本协议。本协议为演示环境模板，正式条款以应用内发布的版本为准。',
        '我们可能根据法律法规与业务调整更新本协议，重大变更将在应用内提示并重新征得您的同意。',
      ],
    },
    {
      h: '二、服务内容',
      p: [
        '本服务为货运司机提供提货、在途、送达任务接收，扫码接单、实时轨迹、车辆信息登记、视频推流与异常上报等运输协同功能，具体以实际开通范围为准。',
        '演示环境中的任务、轨迹、车辆与视频数据均为模拟数据，不构成真实运输调度、定位追踪或视频传输。',
      ],
    },
    {
      h: '三、账号与安全',
      p: [
        '您应使用真实身份、驾驶证与从业资格信息注册并妥善保管账号、密码与验证码；账号仅限本人使用，不得转借、出租或售卖。',
        '如发现账号被盗用或异常登录，请立即联系所属车队或平台管理员。',
      ],
    },
    {
      h: '四、运输行为规范',
      p: [
        '您应按任务要求安全、及时完成提货与送达，如实上报在途状态、位置与异常，不得虚假打卡、伪造轨迹、违规超载或从事与任务无关的运输活动。',
        '不得利用本服务从事违法违规活动；违反规范的，平台有权采取警告、停派、封号等措施，并依法追究责任。',
      ],
    },
    {
      h: '五、任务、运输与结算',
      p: [
        '任务分配、运输状态、异常处理与运费结算以系统记录及正式运输/劳动协议为准；演示环境不发生真实结算。',
        '因您违规操作、虚假上报或未按规范执行造成的损失，按正式协议与法律规定处理。',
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
        '因不可抗力、交通管制、货主或承运商原因、车辆故障等导致的延误或损失，按法律规定及正式协议处理；演示环境不提供真实运输保障。',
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
  title: '心飞物流司机端隐私政策（演示模板）',
  sections: [
    {
      h: '一、引言与适用范围',
      p: [
        '本政策说明司机端如何收集、使用、存储、共享与保护您的个人信息。演示环境以交互演示为目的，默认不向真实生产后端传输敏感个人信息（具体以演示适配器实现为准）。',
      ],
    },
    {
      h: '二、我们收集的信息',
      p: [
        '账号与身份信息：账号/工号、姓名、手机号、所属车队、登录密码（加密存储）与验证码。',
        '资质与车辆信息：驾驶证、从业资格、车牌号、车型与车辆登记信息（仅在您主动录入时收集）。',
        '运输作业信息：提货/送达任务、运单号、扫码记录、在途状态、异常上报与现场照片。',
        '位置与轨迹信息：为运输调度、在途跟踪与安全管理，在您授权后收集粗略或精确位置及行驶轨迹。',
        '音视频信息：在您主动开启视频推流时采集车内/路况画面与声音，用于运输过程留痕与异常处理。',
        '设备与日志信息：设备型号、操作系统、IP 地址、应用版本、操作与崩溃日志。',
      ],
    },
    {
      h: '三、信息使用目的',
      p: [
        '用于登录认证、任务调度与提货送达、在途轨迹与安全监控、异常处理、运费结算与风控审计。',
        '位置、相机、麦克风、存储等权限仅在对应功能使用时按需申请，您可在系统设置中关闭；关闭后相关功能可能无法使用，但不影响其他功能。',
      ],
    },
    {
      h: '四、共享、委托处理与公开披露',
      p: [
        '仅在运输履约、车队管理、结算与安全所必需的范围内，向货主、承运商、车队及地图、视频、支付等合作方共享最小必要信息，并要求其保密。',
        '演示环境不实际对外共享或传输真实个人信息；除法律法规要求或您同意外，不会公开披露您的个人信息。',
      ],
    },
    {
      h: '五、存储与安全保护',
      p: [
        '个人信息与运输轨迹、视频采用加密传输、访问控制与操作审计等措施保护，保存期限以实现运输、结算与合规目的所必需为限，超期后删除或匿名化。',
      ],
    },
    {
      h: '六、您的权利',
      p: [
        '您有权查询、更正、删除个人信息，撤回授权同意，注销账号并获取个人信息副本；可通过所属车队、客服或应用内设置行使。',
      ],
    },
    {
      h: '七、未成年人保护',
      p: [
        '本服务面向成年货运司机。若发现误收集未成年人信息，将尽快删除。',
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
    fail: () => safeReLaunch('/pages/driver/login/index'),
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

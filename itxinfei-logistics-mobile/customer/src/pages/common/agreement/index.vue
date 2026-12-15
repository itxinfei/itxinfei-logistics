<template>
  <view class="agreement-page">
    <!-- 演示模板提示：正式上线前须由运营/法务补全主体、联系方式、备案并审核 -->
    <view class="agreement-banner">
      <text class="agreement-banner__title">演示版协议模板</text>
      <text class="agreement-banner__desc">
        本页为心飞物流 TMS 客户端演示环境的协议交互模板，用于演示登录合规流程；正式上线前须由运营/法务补充运营主体、联系方式、备案号并完成审核。演示环境数据为模拟，不产生真实寄递、扣费与赔付。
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

<script setup>
import { ref, computed } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import { safeReLaunch } from '../../../common/nav.js';

const type = ref('user');
onLoad((options) => {
  type.value = options && options.type === 'privacy' ? 'privacy' : 'user';
});

const USER_DOC = {
  title: '心飞物流客户端用户协议（演示模板）',
  sections: [
    {
      h: '一、协议的接受与变更',
      p: [
        '您注册、登录或使用心飞物流客户端（以下简称“本服务”），即视为已阅读并同意本协议。本协议为演示环境模板，正式条款以应用内发布的版本为准。',
        '我们可能根据法律法规与业务调整更新本协议，重大变更将在应用内提示并重新征得您的同意。',
      ],
    },
    {
      h: '二、服务内容',
      p: [
        '本服务为寄件客户提供在线下单、地址簿管理、运费查询、运单跟踪、网点查询、电子签收与轨迹查询等快递物流协同功能，具体服务以实际开通范围及下单页面为准。',
        '演示环境中的运单、运费、轨迹与签收数据均为模拟数据，不构成真实寄递、交易、扣费或赔付。',
      ],
    },
    {
      h: '三、账号与安全',
      p: [
        '您应使用真实信息注册并妥善保管账号、密码与短信验证码；因您主动泄露、转借账号或遭受他人攻击导致的损失，按法律规定与平台规则处理。',
        '如发现账号被盗用或存在异常登录，请立即通过客服渠道联系我们。',
      ],
    },
    {
      h: '四、用户行为规范',
      p: [
        '您不得利用本服务从事违法违规活动，不得寄递法律法规禁止寄递的物品，不得实施刷单、虚假下单、干扰系统运行、侵犯他人隐私或知识产权等行为。',
        '违反上述规范的，我们有权视情节采取警告、限制功能、暂停或终止服务等措施。',
      ],
    },
    {
      h: '五、订单、费用与赔付',
      p: [
        '下单前请仔细核对收寄件人信息、物品名称、数量、重量与运费；运费、时效、保价与赔付标准以正式下单页及运单条款为准。',
        '演示环境不发生真实支付与物流履约，相关页面仅用于产品演示。',
      ],
    },
    {
      h: '六、知识产权',
      p: [
        '本服务的软件、界面设计、商标、标识、文案与数据等知识产权归心飞物流或相应权利人所有，未经书面许可，不得复制、传播、修改或用于商业用途。',
      ],
    },
    {
      h: '七、免责与责任限制',
      p: [
        '因不可抗力、基础运营商或物流合作方原因、您自身填写信息错误等导致的延误或损失，按法律规定及正式运单约定处理。',
        '演示环境不提供真实物流服务保障，亦不承担真实货损、延误与赔付责任。',
      ],
    },
    {
      h: '八、法律适用与争议解决',
      p: [
        '本协议的订立、效力与解释适用中华人民共和国法律。争议双方应优先友好协商；协商不成的，按正式协议约定的管辖方式解决。',
      ],
    },
    {
      h: '九、联系我们',
      p: [
        '运营主体名称、客服电话、客服邮箱与联系地址将在正式发布时补充；演示阶段暂以“心飞物流”品牌名义展示，不代表已完成主体资质与备案。',
      ],
    },
  ],
};

const PRIVACY_DOC = {
  title: '心飞物流客户端隐私政策（演示模板）',
  sections: [
    {
      h: '一、引言与适用范围',
      p: [
        '本政策说明心飞物流客户端如何收集、使用、存储、共享与保护您的个人信息。演示环境以产品交互演示为目的，默认不向真实生产后端传输敏感个人信息（具体以演示适配器实现为准）。',
        '请您在使用本服务前仔细阅读并充分理解本政策。',
      ],
    },
    {
      h: '二、我们收集的信息',
      p: [
        '账号与身份信息：手机号或账号、登录密码（加密存储）、短信验证码，以及您主动授权的昵称、头像等。',
        '寄件与地址信息：收寄件人姓名、联系电话、收寄地址、物品信息、运单号、运费与支付状态（演示环境为模拟数据）。',
        '位置与轨迹信息：为完成下单、网点查询、运单轨迹与配送调度，在您授权后收集粗略或精确位置信息。',
        '设备与日志信息：设备型号、操作系统、IP 地址、应用版本、操作日志与崩溃日志，用于安全风控与故障排查。',
      ],
    },
    {
      h: '三、信息使用目的',
      p: [
        '用于登录认证与账号安全、寄件下单与运单履约、轨迹查询与客服异常处理、安全风控与反欺诈，以及改进产品体验。',
        '我们不会将您的个人信息用于与上述目的无关的用途；如需变更使用目的，将再次征得您的同意。',
      ],
    },
    {
      h: '四、共享、委托处理与公开披露',
      p: [
        '仅在物流履约所必需的范围内，向快递员、网点、承运商以及支付、短信、地图等合作方共享最小必要信息，并通过协议要求其保密与安全保护。',
        '演示环境不实际对外共享或传输真实个人信息。除法律法规要求或您主动同意外，我们不会公开披露您的个人信息。',
      ],
    },
    {
      h: '五、存储与安全保护',
      p: [
        '个人信息存储于安全服务器，采用加密传输、访问控制、操作审计等措施保护；保存期限以实现收集目的所必需为限，超期后将删除或匿名化处理。',
        '如发生个人信息安全事件，我们将按法律法规要求及时告知并采取补救措施。',
      ],
    },
    {
      h: '六、您的权利',
      p: [
        '您有权查询、更正、删除自己的个人信息，撤回已作出的授权同意，注销账号，并获取个人信息副本。',
        '您可通过应用内设置或客服渠道行使上述权利；演示环境的具体入口以实际版本为准。',
      ],
    },
    {
      h: '七、未成年人保护',
      p: [
        '本服务主要面向成年人。若我们发现在未取得监护人同意的情况下收集了未成年人个人信息，将尽快删除相关信息。',
      ],
    },
    {
      h: '八、政策更新',
      p: [
        '本政策可能适时更新；涉及收集范围、使用目的、共享对象等重大变更时，我们将在应用内显著提示并重新征得您的同意。',
      ],
    },
    {
      h: '九、联系我们',
      p: [
        '个人信息保护负责人、客服邮箱、客服电话与联系地址将在正式发布时补充。演示阶段暂以“心飞物流”品牌名义展示。',
      ],
    },
  ],
};

const doc = computed(() => (type.value === 'privacy' ? PRIVACY_DOC : USER_DOC));

const goBack = () => {
  uni.navigateBack({
    fail: () => safeReLaunch('/pages/customer/login/index'),
  });
};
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

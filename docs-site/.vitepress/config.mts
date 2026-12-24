import { defineConfig } from 'vitepress'
import { withMermaid } from 'vitepress-plugin-mermaid'

export default withMermaid(defineConfig({
  lang: 'zh-CN',
  title: '心飞物流 TMS',
  description: '心飞物流 TMS 开发文档：架构设计、领域模型、二次开发与部署',

  // 站点挂在 GitHub Pages 项目站点子路径，Cloudflare Pages 侧由 docs/_redirects 抹平前缀
  base: '/itxinfei-logistics/guide/',

  // 构建产物直接落到 docs/guide，随 docs 一起发布
  outDir: '../docs/guide',

  head: [
    ['link', { rel: 'icon', href: '/itxinfei-logistics/guide/favicon.ico' }],
    ['meta', { name: 'theme-color', content: '#FF0033' }],
    ['meta', { property: 'og:title', content: '心飞物流 TMS 开发文档' }],
    ['meta', { property: 'og:description', content: '从寄件下单到签收结算的全链路运输管理系统：架构、领域模型、二次开发与部署' }]
  ],

  themeConfig: {
    logo: '/logo-mark.png',

    nav: [
      { text: '首页', link: '/' },
      { text: '指南', link: '/guide/what-is' },
      { text: '架构', link: '/design/architecture' },
      { text: '二次开发', link: '/guide/development' },
      {
        text: '在线演示',
        link: 'https://itxinfei-logistics.pages.dev/demo/admin/'
      },
      {
        text: '仓库',
        items: [
          { text: 'GitHub（微服务版）', link: 'https://github.com/itxinfei/itxinfei-logistics' },
          { text: 'Gitee（微服务版）', link: 'https://gitee.com/itxinfei/itxinfei-logistics' },
          { text: 'GitHub（单体版）', link: 'https://github.com/itxinfei/itxinfei-logistics-monolith' },
          { text: 'Gitee（单体版）', link: 'https://gitee.com/itxinfei/itxinfei-logistics-monolith' }
        ]
      }
    ],

    sidebar: {
      '/guide/': [
        {
          text: '开始',
          items: [
            { text: '这是什么', link: '/guide/what-is' },
            { text: '功能全景', link: '/guide/features' },
            { text: '快速开始', link: '/guide/quick-start' }
          ]
        },
        {
          text: '使用指南 · 按角色',
          items: [
            { text: '管理员篇', link: '/guide/use/admin' },
            { text: '调度员篇', link: '/guide/use/dispatcher' },
            { text: '车队长篇', link: '/guide/use/fleet' },
            { text: '客服与理赔篇', link: '/guide/use/cs' },
            { text: '财务篇', link: '/guide/use/finance' },
            { text: '快递员篇', link: '/guide/use/courier' },
            { text: '司机篇', link: '/guide/use/driver' },
            { text: '客户篇', link: '/guide/use/customer' }
          ]
        },
        {
          text: '使用指南 · 按场景',
          items: [
            { text: '审批中心篇', link: '/guide/use/approval' },
            { text: '报价与费率篇', link: '/guide/use/quotation-rate-card' },
            { text: '客户运费账单篇', link: '/guide/use/freight-bill' },
            { text: '电子发票篇', link: '/guide/use/invoice' },
            { text: '承运商应付篇', link: '/guide/use/carrier-payable' },
            { text: '订单中心篇', link: '/guide/use/order' },
            { text: '场站作业篇', link: '/guide/use/station' },
            { text: '取派件任务篇', link: '/guide/use/pickup-dispatch' },
            { text: 'EMS 对接篇', link: '/guide/use/ems' },
            { text: '在途监控篇', link: '/guide/use/track' },
            { text: '基础档案篇', link: '/guide/use/archive' },
            { text: '报表中心篇', link: '/guide/use/report' }
          ]
        },
        {
          text: '使用',
          items: [
            { text: '项目功能说明书', link: '/guide/manual' },
            { text: 'API 与鉴权', link: '/guide/api' },
            { text: '部署', link: '/guide/deploy' },
            { text: '常见问题', link: '/guide/faq' }
          ]
        }
      ],
      '/design/': [
        {
          text: '设计文档',
          items: [
            { text: '架构设计', link: '/design/architecture' },
            { text: '服务划分', link: '/design/modules' },
            { text: '领域模型', link: '/design/domain-model' },
            { text: '数据库设计', link: '/design/database' },
            { text: '核心链路', link: '/design/flows' }
          ]
        },
        {
          text: '开发',
          items: [
            { text: '二次开发指南', link: '/guide/development' },
            { text: '工程约定', link: '/design/conventions' }
          ]
        }
      ]
    },

    search: {
      provider: 'local',
      options: {
        translations: {
          button: { buttonText: '搜索文档', buttonAriaLabel: '搜索文档' },
          modal: {
            noResultsText: '没有找到结果',
            resetButtonTitle: '清除条件',
            footer: { selectText: '选择', navigateText: '切换', closeText: '关闭' }
          }
        }
      }
    },

    socialLinks: [
      { icon: 'github', link: 'https://github.com/itxinfei/itxinfei-logistics' }
    ],

    outline: { level: [2, 3], label: '本页目录' },
    docFooter: { prev: '上一篇', next: '下一篇' },
    lastUpdated: { text: '最后更新' },
    returnToTopLabel: '回到顶部',
    sidebarMenuLabel: '目录',
    darkModeSwitchLabel: '主题',

    footer: {
      message: '心飞物流 TMS · AGPL-3.0 与商业许可双许可',
      copyright: 'Copyright © 2026 心飞（itxinfei）'
    }
  },

  mermaid: {
    theme: 'neutral'
  }
}))

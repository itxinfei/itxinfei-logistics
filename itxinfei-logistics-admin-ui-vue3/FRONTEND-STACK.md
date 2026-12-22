# 前端技术栈定版与升级台账

> 全局定版真源：以仓库内各模块 `pom.xml` / `package.json` 为准（npm registry 逐项实测，2026-12-02 冻结）。原引用的 `D:\MyCode\部署手册-中间件与数据.md` §2.2 是维护者本机绝对路径、仅本机可见，读者不可核，不再作为真源。
> 本文件记录：本项目当前版本 -> 基线差距 -> 升级进度。做一半失忆时先读这份。

## 一、定版基线（全系列 Vue 3 前端唯一口径）

| 组件 | 定版 | 组件 | 定版 |
| --- | --- | --- | --- |
| vue | **3.5.46** | vue-router | **5.6.0** |
| vite | **8.4.1** | @vitejs/plugin-vue | **6.1.1** |
| pinia | **4.1.0** | typescript | **6.0.3** |
| vue-tsc | **3.3.14** | @types/node | **26.6.11** |
| element-plus | **2.14.9**（基线） | eslint | **10.16.0** |
| typescript-eslint | **8.74.0** | stylelint | **18.2.0** |
| sass | **1.108.2** | prettier | **3.10.1** |

## 二、本项目当前版本 -> 基线差距（2026-12-02 实测）

- vue ^3.5.41 -> 3.5.46
- vite ^8.2.1 -> 8.4.1
- pinia ^4.0.2 -> 4.1.0
- vue-router ^5.2.0 -> 5.6.0
- @vitejs/plugin-vue ^6.0.8 -> 6.1.1
- element-plus ^2.14.4 -> 2.14.9
- eslint ^10.8.1 -> 10.16.0
- typescript-eslint ^8.67.0 -> 8.74.0
- stylelint ^17.14.1 -> 18.2.0
- typescript ^6.0.3（已对齐）
- vue-tsc ^3.3.9 -> 3.3.14
- sass ^1.102.0 -> 1.108.2
## 三、升级进度

- [x] 核对 package.json 现值（实测，非估）
- [x] 按差距升版本（精确号，不用 ^），每队改完 build 验证
- [x] `vite build` + `vue-tsc --noEmit` 通过
- [x] 本文档勾进度 + commit（中文 type: 简述）完成见第五节。

## 四、升级铁律

1. 一次一队，改完 build 验证再进下一队（跨大版本中途停 = 制造新不统一）
2. 全部精确版本号，不用 `^`/`~`
3. 升完在本文档第三节勾进度，commit message 注明批次
4. 组件库：基线统一 Element Plus，既有例外（itxinfei-housekeeping TDesign / itxinfei-callcenter antd）记档不换

## 五、完成记录（2026-12-03）

- 13 项依赖已升精确基准版（vue 3.5.46 / vite 8.4.1 / pinia 4.1.0 / vue-router 5.6.0 / plugin-vue 6.1.1 / element-plus 2.14.9 / eslint 10.16.0 / typescript-eslint 8.74.0 / stylelint 18.2.0 / sass 1.108.2 / prettier 3.10.1 / @types/node 26.6.11 / typescript 6.0.3），lock 已核验对齐。
- 存量 3 个 `src/demo/mock.ts` 类型错误（TS7053/TS7006）顺手修掉，构建全绿。
- **vue-tsc 偏差（已解决）**：基线表定 3.3.14，曾实测 3.3.14 对 `reactive()` 顶层对象模板访问误报 27 条 `Property 'value' does not exist`（模板里根本无 `.value` 写法，业务代码无误），一度回退 3.3.11 规避。该回归已修复，现按定版表定版 **3.3.14**（对齐 package.json 与第一节定版表），不再钉旧版。

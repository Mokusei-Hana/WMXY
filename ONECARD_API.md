# 完美校园 · 校园一卡通（YKT_Interface）完整接口分析

分析对象：`https://server.59wanmei.com/YKT_Interface/v2/`（完美校园一卡通 H5 v2）
分析方式：静态还原公开前端源码（`index.html`、`libs/m-1c3191bd89.min.js`、`libs/init-8e5ec19219.min.js`、`tpl/global.tpl.html`）
结论：**余额、卡状态、多卡 `userAppCfgId`、消费流水、未领补助、充值订单记录与状态查询、月度消费统计全部可直接走 `YKT_Interface` 明文接口，无需 3DES/AES 加密，直接复用登录后拿到的 `sessionId` 作为 `token`。**

---

## 1. 通用协议封装

### 1.1 接口端点

| 端点 | 用途 |
|---|---|
| `POST https://server.59wanmei.com/YKT_Interface/xyk` | 绝大多数一卡通业务（余额、流水、多卡、补助、充值记录、挂失等） |
| `POST https://server.59wanmei.com/YKT_Interface/consume` | 月度消费统计（`DSJ_CONSUME_STAT` / `DSJ_CONSUME_STAT_DETAIL`） |
| `POST https://server.59wanmei.com/YKT_Interface/qc` | 银行圈存签约与圈存（`XYK_SIGN_BANK` / `XYK_QC`） |

### 1.2 请求格式

- `Content-Type: application/x-www-form-urlencoded`
- 表单字段：
  - `token`：完美校园登录会话 `sessionId`（与 `WMXYClient.sessionId` 一致）
  - `method`：业务方法名（见下文）
  - `param`：业务参数 JSON 字符串（无参数时为 `{}`）
  - `userAppCfgId`：可选，多卡账号切换卡片时传入（来自 `WX_MULTI_CARDS` 返回项的 `id`，与原生充值 `SY_CZ002` 中的 `userappcfg_id` 对应）

### 1.3 通用响应格式

- `/xyk` 端点：
  ```json
  {
    "code_": 0,
    "message_": "操作成功",
    "body": "{...JSON字符串或对象...}"
  }
  ```
  当 `code_ === 0` 时，解析 `body`（若为字符串先 `JSON.parse`，若无 `body` 则直接用外层对象）。大部分 `XYK_*` 接口在 `body` 内以 `_result == 1` 表示成功，失败提示在 `_message`。
- `/consume` 端点：
  ```json
  {
    "result": true,
    "code": "...",
    "message": "...",
    "data": "{...JSON字符串或对象...}"
  }
  ```

---

## 2. 核心只读接口（推荐首批接入 DormHome）

### 2.1 校园卡基本信息与实时余额（`XYK_BASE_INFO`）

- 端点：`POST /YKT_Interface/xyk`
- `method`：`XYK_BASE_INFO`
- `param`：`{}`
- 响应 `body` 关键字段：

| 字段 | 说明 |
|---|---|
| `_result` | `1` 表示成功，失败原因在 `_message` |
| `mainFare` | 主钱包余额（元，数值或数字字符串） |
| `subsidyFare` | 补助钱包余额（元）；总余额 = `Number(mainFare) + Number(subsidyFare)` |
| `outid` | 学号 / 校园卡号 |
| `name` | 持卡人姓名 |
| `status` | 卡状态码：`1` 正常、`3` 挂失、`4` 冻结、`5` 灰色、`6` 停用、`99` 未发卡 |
| `nouseDate` | 卡片有效期（可能为空） |
| `dpcode` | 部门/校区代码（调 `DSJ_CONSUME_STAT` 时需要） |
| `customerid` | 学校 ID |

> 特殊学校逻辑：前端代码对 `customerCode === "2888"` 单独将 `mainFare` 作为主余额展示、`subsidyFare` 单独显示为“补助金额”，其余学校均显示 `mainFare + subsidyFare`。

### 2.2 完美校园基础信息（`WX_BASE_INFO`）

- 端点：`POST /YKT_Interface/xyk`
- `method`：`WX_BASE_INFO`
- `param`：`{}`
- 响应 `data` 关键字段：`customerName`（学校名称）、`customerCode`（学校编码）、`customerId`、`userId`、`userAccount`（手机号）、`sex`、`virtualCard`（是否虚拟卡模式）。

### 2.3 多卡列表 / 获取 `userAppCfgId`（`WX_MULTI_CARDS`）

> 补齐 `ONECARD_ANALYSIS_BRIEF.md` 中缺失的 `userappcfg_id` 来源。

- 端点：`POST /YKT_Interface/xyk`
- `method`：`WX_MULTI_CARDS`
- `param`：`{}`
- 响应关键字段：
  - `moreCard`：布尔值，是否有多张卡
  - `data`：卡片数组，每项含 `id`（即 `userAppCfgId` / `userappcfg_id`）、`cardName`、`default`（是否默认卡）

### 2.4 消费流水查询（`XYK_TRADE_DETAIL`）

- 端点：`POST /YKT_Interface/xyk`
- `method`：`XYK_TRADE_DETAIL`
- `param`：
  ```json
  {
    "beginDate": "2026-12-01",
    "endDate": "2026-12-31",
    "beginIndex": 0,
    "count": 20
  }
  ```
- 响应 `body`：`_result == 1` 时，`data` 为交易记录数组（当 `_message == "数据获取失败"` 时前端视为空列表）。
- 每条记录关键字段：

| 字段 | 说明 |
|---|---|
| `accdscrp` | 交易类型描述（优先显示） |
| `description` | 备用交易描述（当 `accdscrp` 为空时显示） |
| `termName` | 消费终端 / 食堂窗口 / 商户名称（建议 `.trim()`） |
| `opfare` | 交易金额字符串；若无 `flag` 字段，以 `-` 或 `+-` 开头视为支出（`flag = 1`），否则视为收入/充值（`flag = 0`） |
| `flag` | 可选，`1` 为支出（显示 `-`），`0` 为收入（显示 `+`） |
| `opdt` | 支付/入账时间 |
| `businessopdt` | 可选，实际交易发生时间 |
| `type` | `0`/`1`/`2` 为“校园卡”，`10`/`11`/`12` 为“虚拟卡” |

### 2.5 未领补助 / 待领款查询（`XYK_CLAIM`）

- 端点：`POST /YKT_Interface/xyk`
- `method`：`XYK_CLAIM`
- `param`：
  ```json
  {
    "beginIndex": 0,
    "count": 100,
    "beginDate": "2025-12-04",
    "endDate": "2026-12-04"
  }
  ```
- 响应 `body`：`_result == 1` 时，`data` 为数组；筛选 `status == 1` 的项累加 `opfare` 即为未领款总额，每项含 `description`、`opfare`、`opdt`、`status`。

### 2.6 第三方充值记录 & 订单状态查询（`WX_PAY_LIST` / `WX_PAY_INFO`）

> 补齐 `ONECARD_ANALYSIS_BRIEF.md` 中缺失的“订单状态查询”接口。

1. **充值记录列表（`WX_PAY_LIST`）**
   - `param`：`{"curpageindex": 0, "pagesize": 20, "type": "4", "grup": "yes"}`
   - 响应：`data.total`（本页数量）、`data.result`（按月份字符串分组的对象，每条含 `business_no`、`payunit_name`、`opfare`、`opdt`、`record_status_desc`）。
2. **单笔订单状态与进度时间线（`WX_PAY_INFO`）**
   - `param`：`{"business_no": "<充值订单号>", "type": "4"}`
   - 响应：`data.code == "success"` 时，`data.result` 含 `record_status_desc`、`opfare`、`opdt`、`out_id`、`payunit_name`、`business_no`、`order_no`、`records_tatus`、`stauts_List[]`（每步含 `status`、`desc`、`status_time`）。

### 2.7 月度消费统计（`DSJ_CONSUME_STAT` / `DSJ_CONSUME_STAT_DETAIL`）

- 端点：`POST /YKT_Interface/consume`
- **月度汇总（`DSJ_CONSUME_STAT`）**：
  - `param`：`{"month": "202611", "outid": "<学号>", "dpcode": "<来自 XYK_BASE_INFO>"}`
  - 响应 `data`：`total_consume`（月消费）、`total_save`（月充值）、`details[]`（分类数组：`acccode`、`dscrp`、`total_money`）。
- **分类明细（`DSJ_CONSUME_STAT_DETAIL`）**：
  - `param`：`{"month": "202611", "acccode": "...", "dscrp": "...", "pageIndex": 0, "pageSize": 20}`
  - 响应 `data`：数组，每项含 `term_name`、`money`、`date_time`。

---

## 3. 其余已发现方法备忘

| Method | 端点 | 用途 | 备注 |
|---|---|---|---|
| `XYK_BALANCE` | `/xyk` | 资产/钱包细分余额 | 模板字段：`lastFareDate`、`balance`、`cardoddfare`、`onlineoddfare`、`cardsuboddfare`、`onlinesuboddfare`、`fzfare` |
| `WX_ACCESS_MODULE` | `/xyk` | 查询学校开通的一卡通功能模块 | 返回 `sn` 列表 |
| `WX_ecardFaceInfoUseWithDefault` | `/xyk` | 校园卡卡面皮肤图片 | `param: {"userId": ...}`，返回 `data.goodsPic` |
| `XYK_CARD_LIB_SYNC_BY_CUSTOMERID` | `/xyk` | 卡库同步记录 | 需 `sdate`、`edate`、`dpcode`、`custid` |
| `XYK_TRADE_DETAIL_BY_CODE` | `/xyk` | 卡库同步单笔明细 | 需 `mid`、`customercode`、`custid` |
| `XYK_LOST_CARD` | `/xyk` | 校园卡挂失（不可逆，需去卡务中心解挂） | 高危写操作，不建议接入 |
| `XYK_MODIFY_PASSWORD` | `/xyk` | 修改 6 位查询密码 | 高危写操作，不建议接入 |
| `XYK_GET_AUTO_BANK` / `XYK_SET_AUTO_BANK` | `/xyk` | 银行自动圈存配置 | 视学校开通情况 |

---

## 4. 与原生充值（`SY_CZ002`）的关系

1. **只读能力（余额 + 卡状态 + 消费流水 + 未领补助 + 充值记录 + 月度消费统计）已 100% 闭环**，完全通过 `YKT_Interface` 实现，且**不需要 `appKey` / 3DES 加密**，现有 `WMXYClient.sessionId` 即可直接调用。
2. **原生充值下单（`SY_CZ002`）**：现在可以通过 `WX_MULTI_CARDS` 拿到准确的 `userappcfg_id`，但仍需注意两点：
   - 支付渠道列表（微信/银联等 `gateway_id`）及 `SY_CZ002` 下单成功响应体仍未真机实测；
   - 客户端拉起支付宝/微信支付需要额外集成支付 SDK 或解析跳转协议。
   - 建议先将 `DormHomeAndroid` 的**只读一卡通（余额 + 卡状态 + 消费流水 + 充值记录）**落地并实测通过，再按需决定是否补做充值下单。

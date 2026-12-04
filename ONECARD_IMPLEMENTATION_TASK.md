# 任务文档：DormHome（Android & iOS）校园一卡通模块接入

> 本文档用于新会话直接开展开发。所有涉及的一卡通只读接口已通过 [wanxiao_card.py](wanxiao_card.py) 真机账号实测通过，完整协议细节见 [ONECARD_API.md](ONECARD_API.md)。

---

## 1. 任务目标与范围

在 **Android 客户端（`DormHomeAndroid/`）** 与 **iOS 客户端（`DormHome/`）** 中同步落地完整的**只读「校园一卡通」模块**，取代现有的「即将接入」占位页，并与现有的门禁（`WMXYClient`）、智能水电（`SWAEClient`）保持架构与视觉一致。

### 本期实现范围（✅ 全部已实测可用）
1. **卡面信息与实时余额**：学校名称、持卡人姓名、学号/卡号、卡状态（正常/挂失/冻结/停用等）、有效期、主钱包余额、补助钱包余额、总余额。
2. **多卡支持与切换**：拉取 `WX_MULTI_CARDS`，多卡账号支持在卡面切换当前卡（传递 `userAppCfgId`）。
3. **未领补助 / 待领款提醒**：拉取近一年 `XYK_CLAIM`，汇总 `status == 1` 的未领款总额与笔数，在卡面/详情中展示。
4. **钱包资产细分（可选展开/卡片展示）**：调用 `XYK_BALANCE`，若有返回则展示卡主钱包、线上主钱包、卡补助、线上补助、冻结金额与最后同步时间（兼容部分学校返回空/精简字段时优雅隐藏）。
5. **按月消费流水 + 本地月度收支汇总**：
   - 调用 `XYK_TRADE_DETAIL` 按月分页查询（支持切换最近 6 个月、下拉刷新、触底加载更多）；
   - **本地基于当月已加载流水计算「本月支出 / 本月收入（含充值）」汇总**（替代已下线的 `/consume` 接口）。
6. **首页 / 生活页 / 设置页联动**：
   - 移除 `CAMPUS_CARD` / `.campusCard` 的 `即将接入` 徽章；
   - 首页与生活页的「校园一卡通」瓷砖展示真实余额与卡状态（未登录显示「未登录」，演示模式显示模拟余额与模拟流水）；
   - 本地缓存上次成功拉取的一卡通概览（余额、卡号、更新时间），冷启动先显缓存再静默刷新。

### 明确不做（❌ 实测不可用或高危）
- `WX_PAY_LIST` / `WX_PAY_INFO`：实测网关报 `code_=800113006`（服务端下游验签失败），**暂不接入**（消费流水本身已含充值入账项）。
- `DSJ_CONSUME_STAT`（`/YKT_Interface/consume`）：实测返回 **HTTP 404**（服务端已下线），**改用客户端本地流水汇总**。
- `XYK_LOST_CARD`（挂失）、`XYK_MODIFY_PASSWORD`（改密）：高危不可逆操作，**不接入**。
- `SY_CZ002`（原生充值下单）：暂缓，本期聚焦只读体验。

---

## 2. 后端协议速览（详细见 [ONECARD_API.md](ONECARD_API.md)）

- **唯一端点**：`POST https://server.59wanmei.com/YKT_Interface/xyk`
- **认证方式**：直接复用登录后的 `sessionId` 作为表单字段 `token`，**无需 3DES / AES 加密**。
- **请求头**：
  - `Content-Type: application/x-www-form-urlencoded; charset=UTF-8`
  - `User-Agent`: 与现有 `WMXYClient` 的 `UA_WEB` 一致
  - `Referer: https://server.59wanmei.com/YKT_Interface/v2/index.html?token=<sessionId>`
  - `Origin: https://server.59wanmei.com`
- **表单参数**：
  - `token`: `<sessionId>`
  - `method`: 业务方法名
  - `param`: JSON 字符串（无参传 `{}`）
  - `userAppCfgId`: 可选，切换多卡时传入
- **响应解包规则**：
  1. 外层 JSON 检查 `code_ == 0`；否则视为网关错误（若 `message_` 含未登录/失效/过期等关键字，抛会话过期错误，触发 ViewModel 自动续期重试）。
  2. 若外层 `body` 为非空 JSON 字符串，先 `JSON.parse(body)` 得到业务对象；若 `body` 为对象直接取用；若无 `body` 则直接使用外层对象。
  3. 对 `XYK_*` 接口，检查 `_result == 1`（注意：`XYK_TRADE_DETAIL` 在无记录时部分学校会返回 `_result != 1` 且 `_message == "数据获取失败"`，应视为空列表而非弹窗报错）。

### 6 个已实测 `method` 速查

| `method` | `param` 示例 | 关键字段 |
|---|---|---|
| `WX_BASE_INFO` | `{}` | `data.customerName`, `data.customerCode`, `data.userId`, `data.virtualCard` |
| `XYK_BASE_INFO` | `{}` | `mainFare`, `subsidyFare`, `outid`, `name`, `status`（`1`正常/`3`挂失/`4`冻结/`5`灰色/`6`停用/`99`未发卡）, `nouseDate`, `dpcode`, `customerid` |
| `WX_MULTI_CARDS` | `{}` | `moreCard`, `data[].{id, cardName, default}` |
| `XYK_TRADE_DETAIL` | `{"beginDate":"YYYY-MM-DD","endDate":"YYYY-MM-DD","beginIndex":0,"count":20}` | `data[].{accdscrp, description, termName, opfare, flag, opdt, businessopdt, type}` |
| `XYK_CLAIM` | `{"beginIndex":0,"count":100,"beginDate":"YYYY-MM-DD","endDate":"YYYY-MM-DD"}` | `data[].{description, opfare, opdt, status}`（`status == 1` 为未领） |
| `XYK_BALANCE` | `{}` | 兼容解析 `lastFareDate`, `balance`, `cardoddfare`, `onlineoddfare`, `cardsuboddfare`, `onlinesuboddfare`, `fzfare` |

> 金额正负规则（`XYK_TRADE_DETAIL`）：若 `flag` 存在，`flag == 1` 为支出（`-`）、`0` 为收入（`+`）；若 `flag` 缺失，`opfare` 以 `-` 或 `+-` 开头视为支出，否则为收入；展示金额时去除前导 `+/-` 号并格式化为两位小数。

---

## 3. Android 端（`DormHomeAndroid/`）改造清单

### 3.1 新增网络与模型层
- **新增** `DormHomeAndroid/app/src/main/java/com/sakiyui/dormhome/core/network/OneCardModels.kt`
  - `OneCardStatus` 枚举（映射 `1/3/4/5/6/99/未知` 及对应显示文案与语义色）
  - `OneCardInfo`（学校名、姓名、学号/卡号、`mainFare`、`subsidyFare`、`totalBalance`、状态、有效期、`virtualCard`、`customerCode`、`userAppCfgId`）
  - `OneCardAccount`（多卡列表项：`id`、`cardName`、`isDefault`）
  - `OneCardWalletBreakdown`（资产细分，字段均 nullable 兼容不同学校）
  - `OneCardTradeItem`（标题、终端名、金额 `Double`、是否支出 `isExpense`、交易时间、支付时间、卡类型文案）
  - `OneCardUnclaimedSummary`（未领总额、未领笔数、明细列表）
  - `OneCardSnapshot`（汇总概览 + 缓存时间戳）
  - `OneCardError`（`InvalidSession`、`Server(msg)`、`Network(msg)`、`InvalidResponse(msg)`）
- **新增** `DormHomeAndroid/app/src/main/java/com/sakiyui/dormhome/core/network/OneCardClient.kt`
  - 复用 `SharedHttpClient.base`
  - 提供方法：`fetchWxBaseInfo(token)`、`fetchCardInfo(token, cardId)`、`fetchMultiCards(token)`、`fetchTrades(token, beginDate, endDate, beginIndex, count, cardId)`、`fetchUnclaimed(token, cardId)`、`fetchWalletBreakdown(token, cardId)`、`fetchOverview(token, cardId)`（并发组合拉取概览，非核心接口如 `XYK_CLAIM` / `XYK_BALANCE` / `WX_MULTI_CARDS` 失败时降级容错，不阻断余额展示）。

### 3.2 模块注册、存储与状态管理
- **修改** `DormHomeAndroid/app/src/main/java/com/sakiyui/dormhome/core/modules/DormServiceModule.kt`
  - `ServiceModuleKind.CAMPUS_CARD`：`badge = null`（移除 `"即将接入"`）。
  - 可评估是否把 `ServiceModuleKind.CAMPUS_CARD.id` 加入 `defaultEnabledIds`（或保留用户自选开关，建议保持用户自定义，不强制覆盖已有配置，新安装可默认开启）。
- **修改** `DormHomeAndroid/app/src/main/java/com/sakiyui/dormhome/core/storage/DormStore.kt`
  - 在 `PersistedState` 中持久化最近一次成功拉取的 `oneCardSnapshot`（或卡余额、卡号、学校名、卡状态、选中 `userAppCfgId`、更新时间），退出登录时一并清理。
- **修改** `DormHomeAndroid/app/src/main/java/com/sakiyui/dormhome/core/viewmodel/DormAppViewModel.kt`
  - 引入 `OneCardClient`；
  - 在 `AppUiState` 新增一卡通状态：`isLoadingCard`、`isLoadingTrades`、`isLoadingMoreTrades`、`cardError`、`selectedCardId`、`multiCards`、`cardOverview`、`selectedMonth`（默认当月 `YearMonth`）、`trades`、`hasMoreTrades`；
  - 实现 `refreshOneCard(silent)`、`switchOneCard(cardId)`、`loadTrades(yearMonth, reset)`、`loadMoreTrades()`；
  - 遇 `OneCardError.InvalidSession` 时复用现有 `WMXYClient` 自动续期逻辑刷新 `sessionId` 后重试一次；
  - 更新首页/生活页瓷砖文案计算逻辑（替换目前写死的 `"未接入"`）：
    - 演示模式：显示模拟余额 + `"演示数据"`
    - 已登录有数据：显示 `¥xx.xx` + 状态（如 `"正常 · 2 分钟前"` 或 `"待领 ¥xx.xx"`）
    - 已登录加载中/无数据：显示 `"—"` + `"轻触刷新"`
    - 未登录：显示 `"—"` + `"未登录"`
  - 登录成功或启动恢复登录态后，若用户已启用 `campusCard` 模块，自动静默刷新一次余额。

### 3.3 UI 改造（Compose · Material 3 Expressive）
- **新增或重构** `CampusCardScreen`（可将原 `UtilitiesScreens.kt` 末尾的占位拆分到独立文件 `DormHomeAndroid/app/src/main/java/com/sakiyui/dormhome/ui/screens/CampusCardScreen.kt`，保持代码整洁）
- **修改** `DormHomeAndroid/app/src/main/java/com/sakiyui/dormhome/ui/DormHomeRoot.kt`：向 `CampusCardScreen` 传入 `persisted`、`ui`、`viewModel`。
- **界面构成**：
  1. **顶栏**：标题「校园一卡通」+ 右侧刷新按钮（带加载旋转状态）。
  2. **渐变校园卡主卡片**：
     - 顶部：学校名 + 卡状态胶囊（正常绿 / 挂失红 / 冻结橙）+ 多卡切换下拉菜单（仅 `multiCards.size > 1` 显示）；
     - 中部：大号等宽余额 `¥xx.xx`；若有补助余额或未领款，显示清晰胶囊提示（如 `含补助 ¥x.xx` / `待领款 ¥x.xx`）；
     - 底部：姓名 · 学号/卡号 + 有效期 + NFC 图标。
  3. **钱包细分折叠/信息条**（仅 `walletBreakdown` 有有效数据时展示）：卡主钱包、线上钱包、冻结金额、最后同步时间。
  4. **月度收支概览 + 月份选择器**：
     - 横向胶囊切换最近 6 个月；
     - 基于当前月流水本地计算并展示「当月支出」与「当月收入」。
  5. **消费流水列表**：
     - 每行显示：类型/描述 + 终端名（如食堂窗口）、时间、卡类型标签、红/绿金额（支出 `-¥xx.xx`，收入 `+¥xx.xx`）；
     - 底部「加载更多」按钮或触底自动分页；
     - 完善的未登录引导态、空记录态、错误重试态与演示模式模拟数据。

### 3.4 Android 单元测试
- **新增** `DormHomeAndroid/app/src/test/java/com/sakiyui/dormhome/OneCardClientTest.kt`
  - 覆盖外层 `body` 字符串/对象双格式解包、`code_ != 0` 错误与会话失效识别、`XYK_TRADE_DETAIL` 正负号与 `flag` 兼容解析、`数据获取失败` 视为空列表、`XYK_CLAIM` 未领款筛选累加、`customerCode == "2888"` 余额规则。

---

## 4. iOS 端（`DormHome/`）改造清单

> 注意：Xcode 工程使用 `PBXFileSystemSynchronizedRootGroup`，在 `DormHome/DormHome/` 下新增 `.swift` 文件会自动纳入编译，**无需手动编辑 `project.pbxproj`**。严格遵循零第三方依赖与 [DESIGN_SPEC.md](DESIGN_SPEC.md) 的 Apple Home × iOS 26 Liquid Glass 规范。

### 4.1 新增网络与模型层
- **新增** `DormHome/DormHome/Core/Network/OneCardModels.swift`（与 Android `OneCardModels.kt` 字段与解析逻辑完全对齐，`Codable` + `Sendable`）
- **新增** `DormHome/DormHome/Core/Network/OneCardClient.swift`（`actor` 或 `struct` + `URLSession`，实现与 Android 对等的 6 个接口方法及表单编码/双层 JSON 解包）

### 4.2 模块注册、存储与状态管理
- **修改** `DormHome/DormHome/Core/Modules/DormServiceModule.swift`
  - `.campusCard`：`badge: nil`（移除 `"即将接入"`）。
- **修改** `DormHome/DormHome/Core/Storage/DormStore.swift`
  - 持久化一卡通快照与选中的 `userAppCfgId`，退出登录时清理。
- **修改** `DormHome/DormHome/Core/AppModel/DormAppModel.swift`
  - 接入 `OneCardClient`，新增与 Android 对称的状态属性与 `refreshOneCard` / `switchOneCard` / `loadOneCardTrades` / `loadMoreOneCardTrades` 方法；
  - 遇 `InvalidSession` 自动复用现有 `WMXYClient` 续期机制重试；
  - 更新首页/生活页 `ServiceTileView` 的校园卡数值与副标题展示。

### 4.3 UI 改造（SwiftUI · Liquid Glass）
- **新增** `DormHome/DormHome/Features/CampusCard/CampusCardView.swift`（或改造现有占位视图）
- **检查并更新** `HomeView.swift`、`MainTabView.swift`、`UtilitiesView.swift` 中的 `.campusCard` 导航路由，指向真实 `CampusCardView`。
- **界面构成**（与 Android 功能 100% 对等，遵循 `DESIGN_SPEC.md`）：
  - 顶部导航栏带刷新按钮；
  - 紫色渐变/液态玻璃质感校园卡主卡片（`.monospacedDigit()` 余额、卡状态胶囊、多卡 `Menu` 切换、待领补助提示）；
  - 钱包细分卡片（有数据时显示）；
  - 最近 6 个月横向切换 + 本地月度收支统计卡片；
  - 消费流水列表（支持下拉 `.refreshable` 与分页加载、演示模式模拟数据、空态/错误态/未登录引导）。

---

## 5. 开发约束与注意事项

1. **零敏感信息泄露**：不要在代码、测试或日志中硬编码任何个人手机号、学号、姓名、`sessionId` 或 `userAppCfgId`。
2. **字段容错**：不同高校一卡通前置机返回的字段类型不完全统一（例如 `mainFare` 可能是数字 `12.5` 也可能是字符串 `"12.50"`，`status` 可能是整数 `1` 也可能是字符串 `"1"`），两端解析时均需兼容 String / Number 互转，避免反序列化崩溃。
3. **不破坏现有功能**：保持门禁（`WMXYClient`）和水电（`SWAEClient`）逻辑与已有测试全部通过；同时检查 git 中已存在的 `WMXYClient.kt` / `WMXYClientTest.kt` 修改，不要误还原。

---

## 6. 验证与验收标准

- **Android**：
  - 在 `DormHomeAndroid/` 下执行 `./gradlew testDebugUnitTest` 全部通过（含新增 `OneCardClientTest`）；
  - 执行 `./gradlew assembleDebug` 编译生成 APK 无报错。
- **iOS**：
  - 静态核对所有新增与修改的 `.swift` 文件：类型定义、Sendable/MainActor 隔离、导入声明、路由跳转与 `DESIGN_SPEC.md` 规范一致（若在 macOS 环境可运行 `xcodebuild` 验证）。
- **文档同步**：
  - 完成后更新 [README.md](README.md) 中的核心能力列表（补充校园一卡通余额与流水查询）。

---

## 7. 新会话开场指令（可直接复制）

> 请阅读 `ONECARD_IMPLEMENTATION_TASK.md` 和 `ONECARD_API.md`，按文档清单完整实现 Android（`DormHomeAndroid`）与 iOS（`DormHome`）的校园一卡通模块，并完成 Android 单元测试与 Debug 构建验证。

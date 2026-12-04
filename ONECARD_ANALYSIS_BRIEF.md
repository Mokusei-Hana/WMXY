# 完美校园 · 校园卡（一卡通）模块逆向分析摘要

> 本文件用于交给其他分析工具/模型继续研究。文中账号、姓名、手机号、设备号、`userid`、`userappcfg_id` 等个人值均已隐去或替换为占位。
> 分析对象为本人账号、本人校园卡，仅用于协议研究与个人自动化。

## 一、目标与结论

- 目标 App：完美校园 `com.newcapec.mobile.ncp`，版本 **5.8.37**（versionCode `1050837101`）
- APK：76.6MB，**360 企业加固**（`com.stub.StubApp` + `assets/libjiagu_vip*.so` + `assets/.jgapp`）
- 静态反编译只能看到壳类，业务 dex 在运行时解密
- 已用 BlackDex 在 MuMu 12（Android 12，arm64 转译）脱壳，得到 13 个有效 dex，约 83MB
- **校园卡充值是原生模块，不是 H5**；所有业务共用 `servicenew.action`，靠 `service` 字段区分
- 字符串受 360 字符串加密保护：dex 内为 `StubApp.getString2(整数编号)`，值由 native `interface14(int)` 运行时解密。因此 `SY_CZ002` 这类常量**只能动态获取**，静态 dex 中不存在

## 二、关键类结构（脱壳后确认存在）

校园卡业务包 `com.wanxiao.ecard`：

- `business/EcardRechargeBusiness`
  - `getThirdWayList()` 支付渠道列表
  - `pay(String, ThirdPayWay, OnPayFailureListener)` 第三方支付下单
  - `pay(String, BankPayWay, String, OnBankPayListener)` 银行卡支付
  - `getBankList()` / `getBankToken()` / `getBankChargeWays(String)` / `bankPay(...)`
- `business/EcardChargeMoneyBusiness.getChargeMoneyData()` 可选/推荐充值金额
- `business/RechargeTipBusiness`、`ChargePageBannerBusiness`、`ChargeCompleteGuideBusiness`
- `model.ChargeMoneyReqData` / `ChargeMoneyResult`
  - 字段：`rechargeMoney`、`rechargeMoneyList`、`recommendMoney`、`quotaMoney`、`schoolName`、`cardName`、`isCashDesk`
- `model.ChargeOrderResult`（订单，含 `ExDataInfo`）
- `model.OneKeyPayCreateOrderReqData`（一键充值下单）
- `model/GetOrderAmountProcessInfoResult`

通用请求实体包 `com.wanxiao.rest.entities.ecard`：

- `ThirdChargeReqData` 充值下单
  - 字段：`opfare`、`gateway_id`、`gateway_type`、`type`、`idType`、`isPrepay`、`popupflag`、`userappcfg_id`、`ver`、`wx_return_url`
- `ThirdGetWaysReqData` 渠道列表
  - 字段：`idType`、`type`、`userappcfg_id`、`ver`
- `ThirdPayWay`
  - 字段：`gateway_id`、`gateway_type`、`gateway_name`、`gateway_icon`、`extendedInfo`、`isPrepay`、`isGateway_disable`、`popupflag`
- `ThirdOrderStatusReqData` / `ThirdGetStatusReqData` / `ThirdRefreshStatusReqData` 订单状态
- `EcardReqData`（`command`、`param`、`subAppId`、`userappcfg_id`）
- `S01034Response`、`Sycz007Response`、`ThirdWayOrderInfo`、`OrderStatus`、`PayResult`

基类 `com.wanxiao.rest.entities.BaseLoginServiceRequest` 字段：

```
appcode, customerid, data, deviceId, name, nfcEnable, qudao,
requestMethod, screenHeight, screenWidth, service, serviceData,
systemType, telphoneinfo, telphonemodel, userid, versioncode, versionname
```

网络层：

```
com.wanxiao.net.NetRequestProcess.request(method, json, listener)
```

`requestMethod` 实际值为 `service_iface46/servicenew.action`。

收银台 SDK `net.newcapec.pay`：

- 页面：`PayMainActivity`、`PayNewActivity`、`PayNoViewActivity`、`WalletPassWordInputActivity`、`SendVerCodeActivity`
- 支付实现 `paymethod/*`：
  `AliPay`、`WXPay`、`WXSdkCallMiniPay`、`UPPay`、`SccbaPay`（银联）、`CCBDragonPay`、`ICBCPay`、`CiticPay`、`SPDBPay`、`ABCPay`、`CMBPay`、`MHBAPay`、`WmxyWalletPay`（完美校园钱包）、`WapPay`、`VirtualCardPay`

## 三、接口端点与加密

```
POST https://app.17wanxiao.com/campus/service_iface46/servicenew.action
```

请求封装（与门禁接口一致）：

1. 登录得到 `session`（UUID）和 24 字节 3DES 密钥
2. 业务 JSON 用 3DES-CBC 加密（IV 固定 `66666666`）+ Base64，放入 `data`
3. 请求体：`{"session":"<UUID>","data":"<3DES Base64>"}`
4. 请求头 `campusSign` = 该 JSON 字符串的 SHA-256 小写十六进制

其他相关基类：`BaseMobileReq`、`BaseSessionReq`、`LoginAfterNetRequestImpl`、`LoginBeforeNetRequestImpl`。

## 四、已实测的充值下单请求（运行时内存取明文，个人值已隐去）

`service` / `serviceData` = **`SY_CZ002`**（CZ 应为“充值”）

```json
{
  "appcode": "M002",
  "customerid": 2502,
  "service": "SY_CZ002",
  "serviceData": "SY_CZ002",
  "requestMethod": "service_iface46/servicenew.action",
  "data": {
    "ver": 2,
    "idType": 0,
    "popupflag": true,
    "gateway_type": "0107",
    "gateway_id": "90107",
    "opfare": "10",
    "type": "4",
    "isPrepay": false,
    "userappcfg_id": "<卡绑定配置ID>"
  },
  "dataValue": { "与 data 相同": true },
  "opfare": "10",
  "gateway_id": "90107",
  "gateway_type": "0107",
  "type": "4",
  "idType": 0,
  "isPrepay": false,
  "popupflag": true,
  "ver": 2,
  "userappcfg_id": "<卡绑定配置ID>",
  "userid": "<用户ID>",
  "deviceId": "<固定设备号>",
  "qudao": "xiaomi",
  "nfcEnable": false,
  "systemType": "android",
  "screenWidth": 1440,
  "screenHeight": 2560,
  "telphonemodel": "2206122SC",
  "versioncode": "1050837101",
  "versionname": "5.8.37"
}
```

字段含义：

| 字段 | 说明 |
|---|---|
| `opfare` | 充值金额（元，字符串） |
| `gateway_id` / `gateway_type` | 支付渠道；支付宝实测 `90107` / `0107` |
| `type` | 渠道/卡类型，实测 `"4"` |
| `idType` | 证件类型，实测 `0` |
| `isPrepay` | 是否预支付，实测 `false` |
| `popupflag` | 支付后弹结果窗，实测 `true` |
| `userappcfg_id` | 用户-校园卡绑定配置 ID，每账号/卡不同，需从卡信息接口获取 |
| `ver` | 接口版本，`2` |

充值结果弹窗另有服务名：**`SY106`**，附带 `positionSign: "appChargeResultPop"`。

## 五、实测结果

在模拟器中用本人账号登录，进入「校园卡 → 充值 → 10 元 → 支付宝 → 确认支付」，抓到上述 `SY_CZ002` 明文请求。

服务端返回：**「接收到的JSON数据为空」**，未产生订单、未扣款。

推测原因：

- 模拟器会话/设备风控不通过
- `userappcfg_id` 与当前卡不匹配
- 请求缺少真实环境下的附加字段

**尚未完成真实到账验证。**

## 六、相关 H5 / 其他域名（内存中确认）

- `https://server.59wanmei.com/YKT_Interface/`（一卡通 H5 SPA，返回 200，可公开访问）
- `https://wmxy.59wanmei.com/campusServerSubApp/`（充值运营位图片等静态资源）
- `https://saas.17wanxiao.com/cardStyle/focusCenter.html`
- `https://open.17wanxiao.com/api/authorize?...redirect_uri=https://payadapter...`
- `https://app.17wanxiao.com/campus/service_iface46/servicenew.action`

## 七、静态字符串中出现的交易码（未逐一验证映射）

```
S01004, S01018, S01021, S01024-S01029, S01034, S01035,
S03001-S03007, S04002, Sycz007, TSM01005-TSM01099
```

`S01034Response`、`Sycz007Response` 存在于 `com.wanxiao.rest.entities.ecard`，但代码里未直接引用这些字符串，**它们与充值/余额/挂失的对应关系还未确认**，不要当成结论。

## 八、尚未拿到的部分

1. 支付渠道列表接口的 `service` 名（支付宝/微信完整 `gateway_id`、`gateway_type` 列表）
2. 微信、银联等渠道的具体 `gateway_id`
3. 订单状态查询/支付回调的 `service` 名与响应结构
4. `userappcfg_id` 的来源接口（卡信息查询）
5. 服务端返回的完整响应字段（本次只拿到“JSON 为空”的错误）
6. iOS 端是否有差异（没有 IPA 样本）

## 九、分析环境与限制

- 设备：MuMu 12，Android 12，x86_64 + arm64 转译，已 root
- 工具：BlackDex 64 脱壳；运行时内存取证（`/proc/<pid>/mem` 分区域 dump + 关键字检索）
- frida 不可用：x86_64 server 无法注入 arm64 进程；arm64 server 在 MuMu 转译层 SIGSEGV
- 仅用于本人账号、本人校园卡的研究；接口为私有协议，可能随时变更或触发风控

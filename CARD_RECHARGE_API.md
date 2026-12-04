# 完美校园 · 校园卡充值接口分析

分析对象：`WMXY.apk`（完美校园 5.8.37，包名 `com.newcapec.mobile.ncp`）
分析方式：BlackDex 脱壳 + 运行时进程内存取证（未登录第三方账号进行付款）
结论：**可以提取，充值是原生接口，不是 H5。**

---

## 1. 接口端点

```
POST https://app.17wanxiao.com/campus/service_iface46/servicenew.action
```

和门禁/水电一样，所有业务共用 `servicenew.action`，靠请求体里的 `service` 字段区分。

---

## 2. 请求封装

与 `wanxiao_door.py` 里的 `_post_signed()` 完全一致：

1. 登录后拿到 `session`（UUID）和 24 字节 3DES 密钥；
2. 业务 JSON 用 3DES-CBC（IV 固定 `66666666`）加密 + Base64，放入 `data`；
3. 最终请求体为：

```json
{"session": "<登录会话 UUID>", "data": "<3DES(Base64) 密文>"}
```

4. 请求头 `campusSign` = 上面这个 JSON 字符串的 SHA-256 小写十六进制。

---

## 3. 充值下单（已实测抓到明文）

`service` / `serviceData` 均为 **`SY_CZ002`**（CZ = 充值）。

明文（已隐去姓名、手机号、设备号和 card 绑定 ID）：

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
    "userappcfg_id": 69545290
  },

  "dataValue": { "...与 data 相同..." },

  "opfare": "10",
  "gateway_id": "90107",
  "gateway_type": "0107",
  "type": "4",
  "idType": 0,
  "isPrepay": false,
  "popupflag": true,
  "ver": 2,
  "userappcfg_id": 69545290,
  "userid": 53043628,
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

字段说明：

| 字段 | 含义 | 备注 |
|---|---|---|
| `service` / `serviceData` | 业务服务名 | 充值固定 `SY_CZ002` |
| `opfare` | 充值金额（元，字符串） | 例：`"10"` |
| `gateway_id` | 支付渠道 ID | 支付宝为 `90107`（实测选中支付宝时） |
| `gateway_type` | 渠道类型 | 支付宝 `0107` |
| `type` | 卡类型/渠道类型 | 实测 `"4"` |
| `idType` | 证件类型 | 实测 `0` |
| `isPrepay` | 是否预支付 | 实测 `false` |
| `popupflag` | 支付后是否弹结果窗 | 实测 `true` |
| `userappcfg_id` | 用户-校园卡绑定配置 ID | 每个账号/卡不同，登录后从卡信息接口获取 |
| `ver` | 接口版本 | `2` |

> `gateway_id` / `gateway_type` 与支付渠道一一对应，微信、银联等渠道的值需在支付方式列表里逐项读取（本次只取了支付宝）。

---

## 4. 充值结果弹窗配置

支付完成后 App 会请求：

```json
{
  "service": "SY106",
  "serviceData": "SY106",
  "positionSign": "appChargeResultPop",
  "requestMethod": "service_iface46/servicenew.action",
  "...": "其余为公共登录字段"
}
```

用于拉取「充值成功」页的运营位/弹窗内容。

---

## 5. 代码层证据（脱壳后）

| 类 | 作用 |
|---|---|
| `com.wanxiao.ecard.business.EcardRechargeBusiness` | `getThirdWayList` / `pay` / `bankPay` / `getBankToken` / `getBankChargeWays` |
| `com.wanxiao.ecard.business.EcardChargeMoneyBusiness` | `getChargeMoneyData`（可选金额、推荐金额） |
| `com.wanxiao.ecard.model.ChargeMoneyResult` | 金额项：`rechargeMoney` / `rechargeMoneyList` / `recommendMoney` / `quotaMoney` |
| `com.wanxiao.rest.entities.ecard.ThirdChargeReqData` | 下单请求（`opfare` / `gateway_id` / `gateway_type` / `isPrepay` / `popupflag`） |
| `com.wanxiao.rest.entities.ecard.ThirdPayWay` | 支付渠道（`gateway_id` / `gateway_type` / `gateway_name` / `extendedInfo`） |
| `net.newcapec.pay.PayMainActivity` | 新开普收银台 |
| `net.newcapec.pay.paymethod.*` | 支付宝、微信、银联、建行、工行、中信、浦发、农行、完美校园钱包等 |

APK 本身是 360 加固（`com.stub.StubApp` + `libjiagu_vip`），字符串由 native `interface14` 按编号解密，**静态反编译拿不到 `SY_CZ002` 这类常量**，只能脱壳后动态取。

---

## 6. 实测记录

- 在模拟器内用本人账号登录，进入「校园卡 → 充值 → 输入 10 元 → 选择支付宝」；
- 点击「确认支付」后，从进程内存取到上述 `SY_CZ002` 明文请求；
- 服务端返回 `接收到的JSON数据为空`，未产生实际扣款/订单支付；
- 说明：设备/会话环境与真机不一致时，服务端会拒绝下单，正式调用需使用真实登录会话与固定 `deviceId`。

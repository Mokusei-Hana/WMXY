# -*- coding: utf-8 -*-
"""
完美校园 · 校园一卡通（YKT_Interface）交互式调试与查询脚本

用法:
    python wanxiao_card.py                  # 启动交互式菜单（优先复用 .wanxiao_state.json）
    python wanxiao_card.py --token <TOKEN>  # 直接使用已有 session_id
    python wanxiao_card.py --raw            # 默认同时打印接口原始 JSON
"""
import argparse
import calendar
import datetime
import getpass
import json
import os
import sys
import time

import requests
import urllib3

from wanxiao_door import STATE_FILE, UA_WEB, WanxiaoDoor

urllib3.disable_warnings(urllib3.exceptions.InsecureRequestWarning)

YKT_BASE = "https://server.59wanmei.com/YKT_Interface"

CARD_STATUS_MAP = {
    "1": "正常",
    "3": "挂失",
    "4": "冻结",
    "5": "灰色",
    "6": "停用",
    "99": "未发卡",
}


class OneCardClient:
    def __init__(self, token: str, timeout: int = 20):
        self.token = token
        self.timeout = timeout
        self.user_app_cfg_id: str | None = None
        self.http = requests.Session()
        self.http.verify = False

    def _headers(self) -> dict:
        return {
            "Content-Type": "application/x-www-form-urlencoded",
            "User-Agent": UA_WEB,
            "Referer": f"{YKT_BASE}/v2/index.html?token={self.token}",
            "Origin": "https://server.59wanmei.com",
        }

    def call_xyk(self, method: str, param: dict | None = None, with_card_id: bool = True) -> dict:
        form = {
            "token": self.token,
            "method": method,
            "param": json.dumps(param or {}, ensure_ascii=False),
        }
        if with_card_id and self.user_app_cfg_id:
            form["userAppCfgId"] = self.user_app_cfg_id

        r = self.http.post(f"{YKT_BASE}/xyk", data=form, headers=self._headers(), timeout=self.timeout)
        r.raise_for_status()
        outer = r.json()
        if outer.get("code_") != 0:
            raise RuntimeError(f"网关返回错误 (code_={outer.get('code_')}): {outer.get('message_') or outer}")

        body = outer.get("body")
        if isinstance(body, str) and body.strip():
            try:
                return json.loads(body)
            except json.JSONDecodeError:
                return {"_raw_body": body, "_outer": outer}
        if isinstance(body, dict):
            return body
        return outer

    def call_consume(self, method: str, param: dict | None = None) -> dict:
        form = {
            "token": self.token,
            "method": method,
            "param": json.dumps(param or {}, ensure_ascii=False),
        }
        if self.user_app_cfg_id:
            form["userAppCfgId"] = self.user_app_cfg_id

        r = self.http.post(f"{YKT_BASE}/consume", data=form, headers=self._headers(), timeout=self.timeout)
        r.raise_for_status()
        outer = r.json()
        if not outer.get("result"):
            raise RuntimeError(f"统计接口错误 ({outer.get('code')}): {outer.get('message') or outer}")
        data = outer.get("data")
        if isinstance(data, str) and data.strip():
            return json.loads(data)
        return data if data is not None else outer


def load_cached_state() -> dict:
    try:
        with open(STATE_FILE, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return {}


def probe_token(token: str) -> dict | None:
    try:
        client = OneCardClient(token)
        res = client.call_xyk("WX_BASE_INFO", {}, with_card_id=False)
        if isinstance(res, dict) and (res.get("data") or res.get("customerName")):
            return res
    except Exception:
        return None
    return None


def login_interactive() -> str:
    st = load_cached_state()
    cached_session = st.get("session_id")
    if cached_session:
        print("[*] 检测到本地 .wanxiao_state.json，正在校验缓存登录态...")
        info = probe_token(cached_session)
        if info:
            d = info.get("data") or info
            print(f"[+] 复用缓存登录态成功（学校: {d.get('customerName', '未知')}）")
            return cached_session
        print("[-] 缓存 session_id 已失效。")

    # 尝试使用缓存的官方 token (type=3) 自动续期
    if st.get("login_token") and st.get("user_id") and st.get("phone"):
        print("[*] 尝试用缓存的长期 login_token 自动续期...")
        try:
            door = WanxiaoDoor(st["phone"])
            door.exchange_secret()
            res = door.login_token(st["user_id"], st["login_token"])
            if res.get("result_") and door.session_id:
                new_token, new_uid = door._extract_auth_token(res)
                door._save_state({
                    "phone": st["phone"],
                    "session_id": door.session_id,
                    "session_ts": time.time(),
                    "login_token": new_token or st["login_token"],
                    "user_id": new_uid or str(st["user_id"]),
                })
                print("[+] 自动续期成功！")
                return door.session_id
        except Exception as e:
            print(f"[-] 自动续期失败: {e}")

    print("\n请选择登录方式:")
    print("  1. 手机号 + 密码登录")
    print("  2. 手机号 + 短信验证码登录（新设备推荐）")
    print("  3. 手动输入已有 session_id / token")
    choice = input("请选择 [1/2/3] (默认 1): ").strip() or "1"

    if choice == "3":
        token = input("请输入 session_id / token: ").strip()
        if not token:
            sys.exit("未输入 token，退出。")
        return token

    default_phone = st.get("phone", "")
    prompt_phone = f"手机号 [{default_phone}]: " if default_phone else "手机号: "
    phone = input(prompt_phone).strip() or default_phone
    if not phone:
        sys.exit("未输入手机号，退出。")

    door = WanxiaoDoor(phone)
    door.exchange_secret()

    if choice == "2":
        door.send_sms()
        print("[+] 短信验证码已发送，请查收。")
        code = input("请输入短信验证码: ").strip()
        res = door.login_sms(code)
    else:
        password = getpass.getpass("密码（输入不回显）: ")
        res = door.login_password(password)
        if str(res.get("code_")) == "5" and "新设备" in str(res.get("message_", "")):
            print("[!] 触发新设备风控，自动切换为短信验证码登录...")
            door.exchange_secret()
            door.send_sms()
            code = input("请输入短信验证码: ").strip()
            res = door.login_sms(code)

    if not res.get("result_") or not door.session_id:
        sys.exit(f"登录失败: {res.get('message_') or res}")

    token, user_id = door._extract_auth_token(res)
    patch = {
        "phone": phone,
        "session_id": door.session_id,
        "session_ts": time.time(),
    }
    if token:
        patch["login_token"] = token
    if user_id:
        patch["user_id"] = user_id
    door._save_state(patch)
    print("[+] 登录成功，会话已保存到 .wanxiao_state.json")
    return door.session_id


def month_range(ym: str | None = None) -> tuple[str, str]:
    now = datetime.date.today()
    if not ym:
        year, month = now.year, now.month
    else:
        parts = ym.replace("/", "-").split("-")
        year, month = int(parts[0]), int(parts[1])
    last_day = calendar.monthrange(year, month)[1]
    return f"{year:04d}-{month:02d}-01", f"{year:04d}-{month:02d}-{last_day:02d}"


def dump_raw(data, enabled: bool):
    if enabled:
        print("\n--- 原始 JSON ---")
        print(json.dumps(data, ensure_ascii=False, indent=2))
        print("-----------------")


def main():
    ap = argparse.ArgumentParser(description="完美校园 一卡通交互式调试工具")
    ap.add_argument("--token", help="直接使用已有 session_id / token")
    ap.add_argument("--raw", action="store_true", help="默认打印原始 JSON 响应")
    args = ap.parse_args()

    token = args.token or login_interactive()
    client = OneCardClient(token)
    show_raw = args.raw
    cached_base: dict = {}

    while True:
        card_tag = f" [当前卡 userAppCfgId={client.user_app_cfg_id}]" if client.user_app_cfg_id else ""
        raw_tag = "开" if show_raw else "关"
        print(f"\n================ 校园一卡通调试菜单{card_tag} ================")
        print("  1. 查询余额 & 卡状态 (XYK_BASE_INFO + WX_BASE_INFO)")
        print("  2. 查询消费流水 (XYK_TRADE_DETAIL)")
        print("  3. 查询多卡列表 / 切换卡片 (WX_MULTI_CARDS)")
        print("  4. 查询未领补助 / 待领款 (XYK_CLAIM)")
        print("  5. 查询充值记录 & 订单进度 (WX_PAY_LIST / WX_PAY_INFO)")
        print("  6. 查询月度消费统计 (DSJ_CONSUME_STAT)")
        print("  7. 查询钱包资产细分 (XYK_BALANCE)")
        print("  8. 自定义调用任意 method")
        print(f"  9. 切换打印原始 JSON（当前: {raw_tag}）")
        print("  0. 退出")

        cmd = input("\n请输入序号: ").strip()
        if cmd == "0":
            print("已退出。")
            break

        try:
            if cmd == "1":
                wx = client.call_xyk("WX_BASE_INFO", {})
                card = client.call_xyk("XYK_BASE_INFO", {})
                cached_base = card if isinstance(card, dict) else {}
                wx_data = wx.get("data") or wx
                main_fare = float(card.get("mainFare") or 0)
                sub_fare = float(card.get("subsidyFare") or 0)
                status = CARD_STATUS_MAP.get(str(card.get("status", "")), f"未知({card.get('status')})")
                print(f"\n学校: {wx_data.get('customerName', '-')}")
                print(f"姓名: {card.get('name', '-')}  学号/卡号: {card.get('outid', '-')}")
                print(f"状态: {status}  有效期: {card.get('nouseDate') or '-'}")
                print(f"主钱包: ¥{main_fare:.2f}  补助: ¥{sub_fare:.2f}  合计余额: ¥{main_fare + sub_fare:.2f}")
                dump_raw({"WX_BASE_INFO": wx, "XYK_BASE_INFO": card}, show_raw)

            elif cmd == "2":
                ym = input("查询月份 YYYY-MM（直接回车默认本月）: ").strip()
                begin_date, end_date = month_range(ym or None)
                count_str = input("查询条数（默认 20）: ").strip()
                count = int(count_str) if count_str.isdigit() else 20
                res = client.call_xyk("XYK_TRADE_DETAIL", {
                    "beginDate": begin_date,
                    "endDate": end_date,
                    "beginIndex": 0,
                    "count": count,
                })
                items = res.get("data") or []
                print(f"\n[{begin_date} ~ {end_date}] 共 {len(items)} 条流水:")
                for i, it in enumerate(items, 1):
                    title = (it.get("accdscrp") or it.get("description") or "").strip()
                    term = (it.get("termName") or "").strip()
                    opfare = str(it.get("opfare") or "")
                    flag = it.get("flag")
                    if flag is None:
                        sign = "-" if (opfare.startswith("-") or opfare.startswith("+-")) else "+"
                    else:
                        sign = "-" if int(flag) == 1 else "+"
                    amount = opfare.replace("-", "").replace("+", "")
                    when = it.get("businessopdt") or it.get("opdt") or ""
                    print(f"  {i:2d}. {when:<19} | {sign}¥{amount:<8} | {title} {f'({term})' if term else ''}")
                dump_raw(res, show_raw)

            elif cmd == "3":
                res = client.call_xyk("WX_MULTI_CARDS", {}, with_card_id=False)
                cards = res.get("data") or []
                print(f"\n多卡模式: {res.get('moreCard')}，共 {len(cards)} 张卡:")
                for idx, c in enumerate(cards, 1):
                    mark = " (默认)" if c.get("default") else ""
                    print(f"  {idx}. id={c.get('id')}  名称={c.get('cardName')}{mark}")
                if cards:
                    pick = input("输入编号切换当前卡片（直接回车跳过）: ").strip()
                    if pick.isdigit() and 1 <= int(pick) <= len(cards):
                        client.user_app_cfg_id = str(cards[int(pick) - 1].get("id"))
                        print(f"[+] 已切换 userAppCfgId = {client.user_app_cfg_id}")
                dump_raw(res, show_raw)

            elif cmd == "4":
                today = datetime.date.today()
                begin_date = (today - datetime.timedelta(days=365)).strftime("%Y-%m-%d")
                end_date = today.strftime("%Y-%m-%d")
                res = client.call_xyk("XYK_CLAIM", {
                    "beginIndex": 0,
                    "count": 100,
                    "beginDate": begin_date,
                    "endDate": end_date,
                })
                items = res.get("data") or []
                unclaimed = [x for x in items if str(x.get("status")) == "1"]
                total = sum(float(x.get("opfare") or 0) for x in unclaimed)
                print(f"\n近一年记录 {len(items)} 条，未领 {len(unclaimed)} 条，未领总额: ¥{total:.2f}")
                for it in unclaimed[:20]:
                    print(f"  - {it.get('opdt')} | ¥{it.get('opfare')} | {it.get('description')}")
                dump_raw(res, show_raw)

            elif cmd == "5":
                res = client.call_xyk("WX_PAY_LIST", {
                    "curpageindex": 0,
                    "pagesize": 20,
                    "type": "4",
                    "grup": "yes",
                })
                data = res.get("data") or {}
                grouped = data.get("result") or {}
                orders = []
                for month, lst in sorted(grouped.items(), reverse=True):
                    print(f"\n[{month}]")
                    for it in lst:
                        orders.append(it)
                        print(f"  {len(orders):2d}. {it.get('opdt')} | ¥{it.get('opfare')} | {it.get('payunit_name')} | {it.get('record_status_desc')} | 单号={it.get('business_no')}")
                if not orders:
                    print("\n暂无充值记录。")
                dump_raw(res, show_raw)

                if orders:
                    pick = input("输入编号查看单笔订单进度（直接回车跳过）: ").strip()
                    if pick.isdigit() and 1 <= int(pick) <= len(orders):
                        bno = orders[int(pick) - 1].get("business_no")
                        detail = client.call_xyk("WX_PAY_INFO", {"business_no": bno, "type": "4"})
                        info = (detail.get("data") or {}).get("result") or detail
                        print(f"\n订单 {bno}: {info.get('record_status_desc')}  ¥{info.get('opfare')}  方式={info.get('payunit_name')}")
                        for step in info.get("stauts_List") or []:
                            print(f"  - [{step.get('status')}] {step.get('desc')} ({step.get('status_time') or '-'})")
                        dump_raw(detail, show_raw)

            elif cmd == "6":
                if not cached_base.get("outid"):
                    cached_base = client.call_xyk("XYK_BASE_INFO", {})
                default_ym = (datetime.date.today().replace(day=1) - datetime.timedelta(days=1)).strftime("%Y%m")
                ym = input(f"查询月份 YYYYMM（默认上月 {default_ym}）: ").strip() or default_ym
                res = client.call_consume("DSJ_CONSUME_STAT", {
                    "month": ym.replace("-", ""),
                    "outid": cached_base.get("outid", ""),
                    "dpcode": cached_base.get("dpcode", ""),
                })
                print(f"\n[{ym}] 月消费: ¥{res.get('total_consume')}  月充值: ¥{res.get('total_save')}")
                for d in res.get("details") or []:
                    print(f"  - {d.get('dscrp')}: ¥{d.get('total_money')}")
                dump_raw(res, show_raw)

            elif cmd == "7":
                res = client.call_xyk("XYK_BALANCE", {})
                print("\n钱包资产细分:")
                print(json.dumps(res, ensure_ascii=False, indent=2))

            elif cmd == "8":
                method = input("输入 method（如 WX_ACCESS_MODULE / XYK_BASE_INFO）: ").strip()
                raw_param = input("输入 param JSON（默认 {}）: ").strip() or "{}"
                param = json.loads(raw_param)
                res = client.call_xyk(method, param)
                print(json.dumps(res, ensure_ascii=False, indent=2))

            elif cmd == "9":
                show_raw = not show_raw
                print(f"[+] 原始 JSON 打印已{'开启' if show_raw else '关闭'}")

            else:
                print("无效序号，请重新输入。")

        except Exception as e:
            print(f"[!] 调用失败: {e}")


if __name__ == "__main__":
    main()

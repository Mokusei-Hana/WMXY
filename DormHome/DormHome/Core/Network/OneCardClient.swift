import Foundation
import CoreFoundation

struct OneCardClient: Sendable {
    struct WxBaseInfo: Sendable {
        var schoolName: String?
        var customerCode: String?
        var customerId: String?
        var userId: String?
        var virtualCard = false
    }

    private static let origin = "https://server.59wanmei.com"
    private static let endpoint = URL(string: "\(origin)/YKT_Interface/xyk")!
    // Same WebView user agent as WMXYClient.
    private static let userAgent = "Mozilla/5.0 (Linux; Android 12; 2206122SC Build/V417IR; wv) AppleWebKit/537.36 "
        + "(KHTML, like Gecko) Version/4.0 Chrome/110.0.5481.154 Mobile Safari/537.36 "
        + "Wanxiao/5.8.9 Wmxy/5.8.37"
    private static let formCharacters = CharacterSet(charactersIn:
        "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._*"
    )
    private static let expiredMessage = "登录会话已过期，请重新登录"
    private static let claimPageSize = 100
    private static let maxClaimPages = 10

    func fetchWxBaseInfo(token: String) async throws -> WxBaseInfo {
        let body = try await request(token: token, method: "WX_BASE_INFO")
        let data = body["data"] as? [String: Any] ?? body
        return WxBaseInfo(schoolName: data.text("customerName"), customerCode: data.text("customerCode"),
                          customerId: data.text("customerId"), userId: data.text("userId"),
                          virtualCard: data.boolean("virtualCard"))
    }

    func fetchCardInfo(token: String, wxBase: WxBaseInfo? = nil, cardId: String? = nil) async throws -> OneCardInfo {
        let body = try await request(token: token, method: "XYK_BASE_INFO", cardId: cardId)
        return parseCardInfo(body, wxBase: wxBase, cardId: cardId)
    }

    func fetchMultiCards(token: String) async throws -> [OneCardAccount] {
        let body = try await request(token: token, method: "WX_MULTI_CARDS")
        return body.rows.compactMap { row in
            guard let id = row.text("id") else { return nil }
            return OneCardAccount(id: id, cardName: row.text("cardName") ?? "校园卡", isDefault: row.boolean("default"))
        }
    }

    func fetchTrades(
        token: String, beginDate: String, endDate: String, beginIndex: Int = 0, count: Int = 20, cardId: String? = nil
    ) async throws -> [OneCardTradeItem] {
        let body = try await request(token: token, method: "XYK_TRADE_DETAIL", parameters: [
            "beginDate": beginDate, "endDate": endDate, "beginIndex": beginIndex, "count": count
        ], cardId: cardId)
        return body.rows.enumerated().map { index, row in
            let fare = row.text("opfare") ?? ""
            let payTime = row.text("opdt") ?? ""
            let cardTypeLabel: String
            switch row.integer("type") {
            case 0, 1, 2: cardTypeLabel = "校园卡"
            case 10, 11, 12: cardTypeLabel = "虚拟卡"
            default: cardTypeLabel = ""
            }
            let digits = fare.drop(while: { $0 == "+" || $0 == "-" })
            let amount = Double(digits) ?? 0
            return OneCardTradeItem(
                id: "trade-\(beginIndex + index)",
                title: row.text("accdscrp") ?? row.text("description") ?? "一卡通交易",
                terminalName: row.text("termName") ?? "",
                amount: amount.isFinite ? abs(amount) : 0,
                isExpense: row.integer("flag").map { $0 == 1 } ?? (fare.hasPrefix("-") || fare.hasPrefix("+-")),
                tradeTime: row.text("businessopdt") ?? payTime,
                payTime: payTime,
                cardTypeLabel: cardTypeLabel
            )
        }
    }

    func fetchUnclaimed(token: String, cardId: String? = nil) async throws -> OneCardUnclaimedSummary {
        let calendar = Calendar(identifier: .gregorian)
        let now = Date()
        let yearAgo = calendar.date(byAdding: .year, value: -1, to: now) ?? now
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.calendar = calendar
        formatter.dateFormat = "yyyy-MM-dd"
        let beginDate = formatter.string(from: yearAgo)
        let endDate = formatter.string(from: now)
        var items: [OneCardClaimItem] = []
        var beginIndex = 0
        for _ in 0..<Self.maxClaimPages {
            let body = try await request(token: token, method: "XYK_CLAIM", parameters: [
                "beginDate": beginDate, "endDate": endDate, "beginIndex": beginIndex, "count": Self.claimPageSize
            ], cardId: cardId)
            let rows = body["data"] as? [Any] ?? []
            for (index, element) in rows.enumerated() {
                guard let row = element as? [String: Any], row.integer("status") == 1 else { continue }
                items.append(OneCardClaimItem(id: "claim-\(beginIndex + index)", description: row.text("description") ?? "",
                                              amount: row.number("opfare") ?? 0, dateText: row.text("opdt") ?? "", status: 1))
            }
            beginIndex += rows.count
            if rows.count != Self.claimPageSize { break }
        }
        return OneCardUnclaimedSummary(totalAmount: items.reduce(0) { $0 + $1.amount }, count: items.count, items: items)
    }

    func fetchWalletBreakdown(token: String, cardId: String? = nil) async throws -> OneCardWalletBreakdown? {
        let body = try await request(token: token, method: "XYK_BALANCE", cardId: cardId)
        let data = body["data"] as? [String: Any] ?? body
        let breakdown = OneCardWalletBreakdown(
            lastFareDate: data.text("lastFareDate"), balance: data.number("balance"),
            cardMainFare: data.number("cardoddfare"), onlineMainFare: data.number("onlineoddfare"),
            cardSubsidyFare: data.number("cardsuboddfare"), onlineSubsidyFare: data.number("onlinesuboddfare"),
            frozenFare: data.number("fzfare")
        )
        return breakdown.hasAnyValue ? breakdown : nil
    }

    func fetchOverview(
        token: String, cardId: String? = nil, fallbackCustomerCode: String? = nil
    ) async throws -> OneCardSnapshot {
        async let wxBase = optional { try await fetchWxBaseInfo(token: token) }
        async let accounts = optional { try await fetchMultiCards(token: token) }
        async let claims = optional { try await fetchUnclaimed(token: token, cardId: cardId) }
        async let wallet = optional { try await fetchWalletBreakdown(token: token, cardId: cardId) }
        let body = try await request(token: token, method: "XYK_BASE_INFO", cardId: cardId)
        let (metadata, cards, unclaimed, breakdown) = try await (wxBase, accounts, claims, wallet)
        return OneCardSnapshot(
            info: parseCardInfo(body, wxBase: metadata, cardId: cardId, fallbackCustomerCode: fallbackCustomerCode),
            multiCards: cards ?? [],
            unclaimed: unclaimed ?? OneCardUnclaimedSummary(totalAmount: 0, count: 0),
            walletBreakdown: breakdown ?? nil
        )
    }

    private func optional<T: Sendable>(_ operation: @Sendable () async throws -> T) async throws -> T? {
        do {
            return try await operation()
        } catch let error as OneCardError {
            if case .invalidSession = error { throw error }
            return nil
        }
    }

    private func parseCardInfo(
        _ body: [String: Any], wxBase: WxBaseInfo?, cardId: String?, fallbackCustomerCode: String? = nil
    ) -> OneCardInfo {
        let mainFare = body.number("mainFare") ?? 0
        let subsidyFare = body.number("subsidyFare") ?? 0
        let customerCode = body.text("customerCode") ?? wxBase?.customerCode ?? fallbackCustomerCode
        return OneCardInfo(
            schoolName: body.text("customerName") ?? wxBase?.schoolName ?? "校园一卡通",
            holderName: body.text("name") ?? "", outid: body.text("outid") ?? "",
            mainFare: mainFare, subsidyFare: subsidyFare,
            totalBalance: customerCode == "2888" ? mainFare : mainFare + subsidyFare,
            status: .from(code: body.integer("status")), expiryDate: body.text("nouseDate"),
            virtualCard: wxBase?.virtualCard ?? body.boolean("virtualCard"), customerCode: customerCode,
            dpcode: body.text("dpcode"), customerId: body.text("customerid") ?? wxBase?.customerId,
            userAppCfgId: cardId ?? body.text("userAppCfgId")
        )
    }

    private func request(
        token: String, method: String, parameters: [String: Any] = [:], cardId: String? = nil
    ) async throws -> [String: Any] {
        let json = try JSONSerialization.data(withJSONObject: parameters)
        var fields = [("token", token), ("method", method), ("param", String(decoding: json, as: UTF8.self))]
        if let cardId { fields.append(("userAppCfgId", cardId)) }
        let form = fields.map { "\($0.0)=\(Self.encodeFormValue($0.1))" }.joined(separator: "&")

        var referer = URLComponents(string: "\(Self.origin)/YKT_Interface/v2/index.html")!
        referer.percentEncodedQuery = "token=\(token.addingPercentEncoding(withAllowedCharacters: Self.formCharacters) ?? "")"
        var request = URLRequest(url: Self.endpoint, timeoutInterval: 30)
        request.httpMethod = "POST"
        request.httpBody = Data(form.utf8)
        request.setValue("application/x-www-form-urlencoded; charset=UTF-8", forHTTPHeaderField: "Content-Type")
        request.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue(referer.string, forHTTPHeaderField: "Referer")
        request.setValue(Self.origin, forHTTPHeaderField: "Origin")
        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await URLSession.shared.data(for: request)
        } catch {
            try Task.checkCancellation()
            throw OneCardError.network("无法连接一卡通服务，请检查网络")
        }
        guard let http = response as? HTTPURLResponse else {
            throw OneCardError.invalidResponse("一卡通响应格式错误")
        }
        if http.statusCode == 401 { throw OneCardError.invalidSession(Self.expiredMessage) }
        guard (200...299).contains(http.statusCode) else {
            throw OneCardError.server("一卡通服务请求失败（HTTP \(http.statusCode)）")
        }
        return try unpackResponse(data, method: method)
    }

    private func unpackResponse(_ data: Data, method: String) throws -> [String: Any] {
        let outer = try parseObject(data)
        guard let code = outer.integer("code_") else {
            throw OneCardError.invalidResponse("一卡通响应缺少网关状态")
        }
        guard code == 0 else { throw responseError(outer.text("message_") ?? "一卡通网关请求失败（\(code)）") }

        let body: [String: Any]
        switch outer["body"] {
        case nil, is NSNull: body = outer
        case let object as [String: Any]: body = object
        case let text as String:
            body = text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? outer : try parseObject(Data(text.utf8))
        default: throw OneCardError.invalidResponse("一卡通业务响应格式错误")
        }
        if method.hasPrefix("XYK_"), body.integer("_result") != 1 {
            let message = body.text("_message") ?? "一卡通请求失败"
            if method == "XYK_TRADE_DETAIL", message == "数据获取失败" { return [:] }
            throw responseError(message)
        }
        return body
    }

    private func parseObject(_ data: Data) throws -> [String: Any] {
        guard let object = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            throw OneCardError.invalidResponse("一卡通响应 JSON 格式错误")
        }
        return object
    }

    private func responseError(_ message: String) -> OneCardError {
        if ["未登录", "失效", "过期", "session", "token"].contains(where: { message.localizedCaseInsensitiveContains($0) }) {
            return .invalidSession(Self.expiredMessage)
        }
        return .server(message)
    }

    private static func encodeFormValue(_ value: String) -> String {
        (value.addingPercentEncoding(withAllowedCharacters: formCharacters) ?? "").replacingOccurrences(of: "%20", with: "+")
    }
}

private extension Dictionary where Key == String, Value == Any {
    var rows: [[String: Any]] { (self["data"] as? [Any] ?? []).compactMap { $0 as? [String: Any] } }

    func text(_ key: String) -> String? {
        if let value = self[key] as? String {
            let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.isEmpty ? nil : trimmed
        }
        if let number = self[key] as? NSNumber, CFGetTypeID(number) != CFBooleanGetTypeID() {
            return number.stringValue
        }
        return nil
    }

    func integer(_ key: String) -> Int? { number(key).flatMap { Int(exactly: $0) } }

    func number(_ key: String) -> Double? {
        guard let value = text(key).flatMap(Double.init), value.isFinite else { return nil }
        return value
    }

    func boolean(_ key: String) -> Bool {
        if let number = self[key] as? NSNumber, CFGetTypeID(number) == CFBooleanGetTypeID() {
            return number.boolValue
        }
        return text(key) == "1" || text(key)?.lowercased() == "true"
    }
}

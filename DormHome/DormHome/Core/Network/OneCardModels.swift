import Foundation

enum OneCardStatus: Int, Codable, Sendable, Equatable {
    case normal = 1
    case lost = 3
    case frozen = 4
    case gray = 5
    case disabled = 6
    case notIssued = 99
    case unknown = -1

    var label: String {
        switch self {
        case .normal: "正常"
        case .lost: "挂失"
        case .frozen: "冻结"
        case .gray: "灰色"
        case .disabled: "停用"
        case .notIssued: "未发卡"
        case .unknown: "未知"
        }
    }

    var isHealthy: Bool { self == .normal }

    static func from(code: Int?) -> OneCardStatus {
        code.flatMap(OneCardStatus.init(rawValue:)) ?? .unknown
    }
}

struct OneCardInfo: Codable, Sendable, Equatable {
    let schoolName: String
    let holderName: String
    let outid: String
    let mainFare: Double
    let subsidyFare: Double
    let totalBalance: Double
    let status: OneCardStatus
    var expiryDate: String?
    var virtualCard = false
    var customerCode: String?
    var dpcode: String?
    var customerId: String?
    var userAppCfgId: String?
}

struct OneCardAccount: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let cardName: String
    var isDefault = false
}

struct OneCardWalletBreakdown: Codable, Sendable, Equatable {
    var lastFareDate: String?
    var balance: Double?
    var cardMainFare: Double?
    var onlineMainFare: Double?
    var cardSubsidyFare: Double?
    var onlineSubsidyFare: Double?
    var frozenFare: Double?

    var hasAnyValue: Bool {
        lastFareDate != nil || balance != nil || cardMainFare != nil ||
            onlineMainFare != nil || cardSubsidyFare != nil || onlineSubsidyFare != nil || frozenFare != nil
    }
}

struct OneCardTradeItem: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let title: String
    let terminalName: String
    let amount: Double
    let isExpense: Bool
    let tradeTime: String
    let payTime: String
    let cardTypeLabel: String

    static func demoList(for month: OneCardYearMonth) -> [OneCardTradeItem] {
        func entry(
            _ day: Int, _ time: String, _ title: String, _ terminal: String, _ amount: Double, expense: Bool = true
        ) -> OneCardTradeItem {
            let dateTime = "\(month.id)-\(String(format: "%02d", day)) \(time)"
            return OneCardTradeItem(id: "demo-\(dateTime)", title: title, terminalName: terminal, amount: amount,
                                    isExpense: expense, tradeTime: dateTime, payTime: dateTime, cardTypeLabel: "校园卡")
        }
        return [
            entry(5, "18:20", "食堂消费", "第二食堂 · 香锅窗口", 18.00),
            entry(4, "12:11", "食堂消费", "第一食堂 · 自选餐", 12.50),
            entry(3, "20:03", "超市消费", "校园超市", 8.50),
            entry(2, "09:05", "校园卡充值", "线上充值", 100.00, expense: false),
            entry(1, "07:42", "食堂消费", "第一食堂 · 早餐窗口", 5.50)
        ]
    }
}

struct OneCardClaimItem: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let description: String
    let amount: Double
    let dateText: String
    let status: Int
}

struct OneCardUnclaimedSummary: Codable, Sendable, Equatable {
    let totalAmount: Double
    let count: Int
    var items: [OneCardClaimItem] = []
}

struct OneCardSnapshot: Codable, Sendable, Equatable {
    let info: OneCardInfo
    var multiCards: [OneCardAccount] = []
    var unclaimed = OneCardUnclaimedSummary(totalAmount: 0, count: 0)
    var walletBreakdown: OneCardWalletBreakdown?
    var updatedAt = Date()

    static let demo = OneCardSnapshot(
        info: OneCardInfo(schoolName: "示例大学", holderName: "演示用户", outid: "DEMO",
                          mainFare: 113.50, subsidyFare: 15.00, totalBalance: 128.50, status: .normal),
        unclaimed: OneCardUnclaimedSummary(totalAmount: 20.00, count: 1),
        walletBreakdown: OneCardWalletBreakdown(balance: 128.50, cardMainFare: 113.50, cardSubsidyFare: 15.00)
    )
}

struct OneCardYearMonth: Hashable, Sendable, Identifiable {
    let year: Int
    let month: Int

    var id: String { String(format: "%04d-%02d", year, month) }
    var shortTitle: String { "\(month)月" }
    var beginDateString: String { "\(id)-01" }
    var endDateString: String {
        let calendar = Calendar(identifier: .gregorian)
        let date = calendar.date(from: DateComponents(year: year, month: month, day: 1))
        let days = date.flatMap { calendar.range(of: .day, in: .month, for: $0) }?.count ?? 31
        return "\(id)-\(days)"
    }

    static var current: OneCardYearMonth {
        let calendar = Calendar(identifier: .gregorian)
        let now = Date()
        return OneCardYearMonth(year: calendar.component(.year, from: now), month: calendar.component(.month, from: now))
    }

    static func recentMonths(count: Int = 6) -> [OneCardYearMonth] {
        guard count > 0 else { return [] }
        let calendar = Calendar(identifier: .gregorian)
        let now = Date()
        return (0..<count).compactMap { offset in
            guard let date = calendar.date(byAdding: .month, value: -offset, to: now) else { return nil }
            let parts = calendar.dateComponents([.year, .month], from: date)
            guard let year = parts.year, let month = parts.month else { return nil }
            return OneCardYearMonth(year: year, month: month)
        }
    }
}

enum OneCardError: LocalizedError, Sendable {
    case invalidSession(String)
    case server(String)
    case network(String)
    case invalidResponse(String)

    var errorDescription: String? {
        switch self {
        case let .invalidSession(message), let .server(message), let .network(message), let .invalidResponse(message):
            message
        }
    }
}

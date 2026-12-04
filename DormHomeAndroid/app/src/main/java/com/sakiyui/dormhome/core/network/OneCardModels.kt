package com.sakiyui.dormhome.core.network

import kotlinx.serialization.Serializable
import java.time.YearMonth

@Serializable
enum class OneCardStatus(val code: Int, val label: String) {
    NORMAL(1, "正常"),
    LOST(3, "挂失"),
    FROZEN(4, "冻结"),
    GRAY(5, "灰色"),
    DISABLED(6, "停用"),
    NOT_ISSUED(99, "未发卡"),
    UNKNOWN(-1, "未知");

    val isHealthy: Boolean get() = this == NORMAL

    companion object {
        fun fromCode(code: Int?): OneCardStatus = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

@Serializable
data class OneCardInfo(
    val schoolName: String,
    val holderName: String,
    val outid: String,
    val mainFare: Double,
    val subsidyFare: Double,
    val totalBalance: Double,
    val status: OneCardStatus,
    val expiryDate: String? = null,
    val virtualCard: Boolean = false,
    val customerCode: String? = null,
    val dpcode: String? = null,
    val customerId: String? = null,
    val userAppCfgId: String? = null
)

@Serializable
data class OneCardAccount(val id: String, val cardName: String, val isDefault: Boolean = false)

@Serializable
data class OneCardWalletBreakdown(
    val lastFareDate: String? = null,
    val balance: Double? = null,
    val cardMainFare: Double? = null,
    val onlineMainFare: Double? = null,
    val cardSubsidyFare: Double? = null,
    val onlineSubsidyFare: Double? = null,
    val frozenFare: Double? = null
) {
    val hasAnyValue: Boolean
        get() = lastFareDate != null || balance != null || cardMainFare != null ||
            onlineMainFare != null || cardSubsidyFare != null || onlineSubsidyFare != null || frozenFare != null
}

@Serializable
data class OneCardTradeItem(
    val id: String,
    val title: String,
    val terminalName: String,
    val amount: Double,
    val isExpense: Boolean,
    val tradeTime: String,
    val payTime: String,
    val cardTypeLabel: String
) {
    companion object {
        fun demoList(yearMonth: YearMonth): List<OneCardTradeItem> {
            fun entry(day: Int, time: String, title: String, terminal: String, amount: Double, expense: Boolean = true): OneCardTradeItem {
                val dateTime = "${yearMonth.atDay(day)} $time"
                return OneCardTradeItem("demo-$dateTime", title, terminal, amount, expense, dateTime, dateTime, "校园卡")
            }

            return listOf(
                entry(5, "18:20", "食堂消费", "第二食堂 · 香锅窗口", 18.00),
                entry(4, "12:11", "食堂消费", "第一食堂 · 自选餐", 12.50),
                entry(3, "20:03", "超市消费", "校园超市", 8.50),
                entry(2, "09:05", "校园卡充值", "线上充值", 100.00, expense = false),
                entry(1, "07:42", "食堂消费", "第一食堂 · 早餐窗口", 5.50)
            )
        }
    }
}

@Serializable
data class OneCardClaimItem(val id: String, val description: String, val amount: Double, val dateText: String, val status: Int)

@Serializable
data class OneCardUnclaimedSummary(val totalAmount: Double, val count: Int, val items: List<OneCardClaimItem> = emptyList())

@Serializable
data class OneCardSnapshot(
    val info: OneCardInfo,
    val multiCards: List<OneCardAccount> = emptyList(),
    val unclaimed: OneCardUnclaimedSummary = OneCardUnclaimedSummary(0.0, 0),
    val walletBreakdown: OneCardWalletBreakdown? = null,
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    companion object {
        val demo = OneCardSnapshot(
            info = OneCardInfo("示例大学", "演示用户", "DEMO", 113.50, 15.00, 128.50, OneCardStatus.NORMAL),
            unclaimed = OneCardUnclaimedSummary(20.00, 1),
            walletBreakdown = OneCardWalletBreakdown(balance = 128.50, cardMainFare = 113.50, cardSubsidyFare = 15.00)
        )
    }
}

sealed class OneCardError(message: String) : Exception(message) {
    class InvalidSession(message: String = "登录会话已过期，请重新登录") : OneCardError(message)
    class Server(message: String) : OneCardError(message)
    class Network(message: String) : OneCardError(message)
    class InvalidResponse(message: String) : OneCardError(message)
}

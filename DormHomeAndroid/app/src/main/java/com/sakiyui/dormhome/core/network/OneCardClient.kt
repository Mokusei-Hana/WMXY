package com.sakiyui.dormhome.core.network

import com.sakiyui.dormhome.core.network.SharedHttpClient.executeCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.time.LocalDate
import kotlin.math.abs

class OneCardClient {
    data class WxBaseInfo(
        val schoolName: String? = null,
        val customerCode: String? = null,
        val customerId: String? = null,
        val userId: String? = null,
        val virtualCard: Boolean = false
    )

    suspend fun fetchWxBaseInfo(token: String): WxBaseInfo {
        val body = request(token, "WX_BASE_INFO")
        val data = body["data"] as? JsonObject ?: body
        return WxBaseInfo(data.text("customerName"), data.text("customerCode"),
            data.text("customerId"), data.text("userId"), data.boolean("virtualCard"))
    }

    suspend fun fetchCardInfo(token: String, wxBase: WxBaseInfo? = null, cardId: String? = null): OneCardInfo =
        parseCardInfo(request(token, "XYK_BASE_INFO", cardId = cardId), wxBase, cardId)

    suspend fun fetchMultiCards(token: String): List<OneCardAccount> =
        request(token, "WX_MULTI_CARDS").rows().mapNotNull { row ->
            val id = row.text("id") ?: return@mapNotNull null
            OneCardAccount(id, row.text("cardName") ?: "校园卡", row.boolean("default"))
        }

    suspend fun fetchTrades(
        token: String,
        beginDate: String,
        endDate: String,
        beginIndex: Int = 0,
        count: Int = 20,
        cardId: String? = null
    ): List<OneCardTradeItem> = parseTrades(
        request(token, "XYK_TRADE_DETAIL", dateRange(beginDate, endDate, beginIndex, count), cardId),
        beginIndex
    )

    suspend fun fetchUnclaimed(token: String, cardId: String? = null): OneCardUnclaimedSummary {
        val today = LocalDate.now()
        val beginDate = today.minusYears(1).toString()
        val endDate = today.toString()
        return fetchClaimPages { beginIndex, count ->
            request(token, "XYK_CLAIM", dateRange(beginDate, endDate, beginIndex, count), cardId)
        }
    }

    suspend fun fetchWalletBreakdown(token: String, cardId: String? = null): OneCardWalletBreakdown? {
        val body = request(token, "XYK_BALANCE", cardId = cardId)
        val data = body["data"] as? JsonObject ?: body
        return OneCardWalletBreakdown(
            lastFareDate = data.text("lastFareDate"),
            balance = data.number("balance"),
            cardMainFare = data.number("cardoddfare"),
            onlineMainFare = data.number("onlineoddfare"),
            cardSubsidyFare = data.number("cardsuboddfare"),
            onlineSubsidyFare = data.number("onlinesuboddfare"),
            frozenFare = data.number("fzfare")
        ).takeIf { it.hasAnyValue }
    }

    suspend fun fetchOverview(
        token: String,
        cardId: String? = null,
        fallbackCustomerCode: String? = null
    ): OneCardSnapshot = coroutineScope {
        val wxBase = async { optional { fetchWxBaseInfo(token) } }
        val card = async { request(token, "XYK_BASE_INFO", cardId = cardId) }
        val accounts = async { optional { fetchMultiCards(token) }.orEmpty() }
        val claims = async { optional { fetchUnclaimed(token, cardId) } }
        val wallet = async { optional { fetchWalletBreakdown(token, cardId) } }
        OneCardSnapshot(
            info = parseCardInfo(card.await(), wxBase.await(), cardId, fallbackCustomerCode),
            multiCards = accounts.await(),
            unclaimed = claims.await() ?: OneCardUnclaimedSummary(0.0, 0),
            walletBreakdown = wallet.await()
        )
    }

    private suspend fun <T> optional(operation: suspend () -> T): T? = try {
        operation()
    } catch (error: OneCardError) {
        if (error is OneCardError.InvalidSession) throw error
        null
    }

    private suspend fun request(
        token: String,
        method: String,
        param: JsonObject = JsonObject(emptyMap()),
        cardId: String? = null
    ): JsonObject = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
            .add("token", token)
            .add("method", method)
            .add("param", param.toString())
            .apply { if (cardId != null) add("userAppCfgId", cardId) }
            .build()
        val referer = "$ORIGIN/YKT_Interface/v2/index.html".toHttpUrl()
            .newBuilder().addQueryParameter("token", token).build()
        val request = Request.Builder()
            .url("$ORIGIN/YKT_Interface/xyk")
            .header("User-Agent", UA_WEB)
            .header("Referer", referer.toString())
            .header("Origin", ORIGIN)
            .post(object : RequestBody() {
                override fun contentType() = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()
                override fun contentLength() = form.contentLength()
                override fun writeTo(sink: BufferedSink) = form.writeTo(sink)
            })
            .build()
        try {
            SharedHttpClient.base.executeCancellable(request).use { response ->
                if (response.code == 401) throw OneCardError.InvalidSession()
                if (!response.isSuccessful) throw OneCardError.Server("一卡通服务请求失败（HTTP ${response.code}）")
                val raw = response.body?.string() ?: throw OneCardError.InvalidResponse("一卡通响应为空")
                unpackResponse(raw, method)
            }
        } catch (_: IOException) {
            throw OneCardError.Network("无法连接一卡通服务，请检查网络")
        }
    }

    companion object {
        private const val ORIGIN = "https://server.59wanmei.com"
        private const val CLAIM_PAGE_SIZE = 100
        private const val MAX_CLAIM_PAGES = 10
        // Same WebView user agent as WMXYClient.UA_WEB.
        private const val UA_WEB =
            "Mozilla/5.0 (Linux; Android 12; 2206122SC Build/V417IR; wv) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Version/4.0 Chrome/110.0.5481.154 Mobile Safari/537.36 " +
                "Wanxiao/5.8.9 Wmxy/5.8.37"

        internal fun unpackResponse(raw: String, method: String): JsonObject {
            val outer = parseObject(raw)
            val code = outer.integer("code_")
                ?: throw OneCardError.InvalidResponse("一卡通响应缺少网关状态")
            if (code != 0) throw responseError(outer.text("message_") ?: "一卡通网关请求失败（$code）")

            val body = when (val value = outer["body"]) {
                null, JsonNull -> outer
                is JsonObject -> value
                is JsonPrimitive -> if (value.isString) {
                    value.content.takeIf { it.isNotBlank() }?.let(::parseObject) ?: outer
                } else throw OneCardError.InvalidResponse("一卡通业务响应格式错误")
                else -> throw OneCardError.InvalidResponse("一卡通业务响应格式错误")
            }
            if (method.startsWith("XYK_") && body.integer("_result") != 1) {
                val message = body.text("_message") ?: "一卡通请求失败"
                if (method == "XYK_TRADE_DETAIL" && message == "数据获取失败") {
                    return JsonObject(emptyMap())
                }
                throw responseError(message)
            }
            return body
        }

        internal fun parseCardInfo(
            body: JsonObject,
            wxBase: WxBaseInfo? = null,
            cardId: String? = null,
            fallbackCustomerCode: String? = null
        ): OneCardInfo {
            val mainFare = body.number("mainFare") ?: 0.0
            val subsidyFare = body.number("subsidyFare") ?: 0.0
            val customerCode = body.text("customerCode") ?: wxBase?.customerCode ?: fallbackCustomerCode
            return OneCardInfo(
                schoolName = body.text("customerName") ?: wxBase?.schoolName ?: "校园一卡通",
                holderName = body.text("name").orEmpty(),
                outid = body.text("outid").orEmpty(),
                mainFare = mainFare,
                subsidyFare = subsidyFare,
                totalBalance = if (customerCode == "2888") mainFare else mainFare + subsidyFare,
                status = OneCardStatus.fromCode(body.integer("status")),
                expiryDate = body.text("nouseDate"),
                virtualCard = wxBase?.virtualCard ?: body.boolean("virtualCard"),
                customerCode = customerCode,
                dpcode = body.text("dpcode"),
                customerId = body.text("customerid") ?: wxBase?.customerId,
                userAppCfgId = cardId ?: body.text("userAppCfgId")
            )
        }

        internal fun parseTrades(body: JsonObject, beginIndex: Int = 0): List<OneCardTradeItem> =
            body.rows().mapIndexed { index, row ->
                val fare = row.text("opfare").orEmpty()
                val payTime = row.text("opdt").orEmpty()
                OneCardTradeItem(
                    id = "trade-${beginIndex + index}",
                    title = row.text("accdscrp") ?: row.text("description") ?: "一卡通交易",
                    terminalName = row.text("termName").orEmpty(),
                    amount = abs(fare.trimStart('+', '-').toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0),
                    isExpense = row.integer("flag")?.let { it == 1 }
                        ?: (fare.startsWith("-") || fare.startsWith("+-")),
                    tradeTime = row.text("businessopdt") ?: payTime,
                    payTime = payTime,
                    cardTypeLabel = when (row.integer("type")) {
                        0, 1, 2 -> "校园卡"
                        10, 11, 12 -> "虚拟卡"
                        else -> ""
                    }
                )
            }

        internal suspend fun fetchClaimPages(
            fetchPage: suspend (beginIndex: Int, count: Int) -> JsonObject
        ): OneCardUnclaimedSummary {
            val items = mutableListOf<OneCardClaimItem>()
            var beginIndex = 0
            for (page in 0 until MAX_CLAIM_PAGES) {
                val rows = (fetchPage(beginIndex, CLAIM_PAGE_SIZE)["data"] as? JsonArray).orEmpty()
                rows.forEachIndexed { index, element ->
                    val row = element as? JsonObject ?: return@forEachIndexed
                    if (row.integer("status") == 1) {
                        items.add(OneCardClaimItem("claim-${beginIndex + index}", row.text("description").orEmpty(),
                            row.number("opfare") ?: 0.0, row.text("opdt").orEmpty(), 1))
                    }
                }
                beginIndex += rows.size
                if (rows.size != CLAIM_PAGE_SIZE) break
            }
            return OneCardUnclaimedSummary(items.sumOf { it.amount }, items.size, items)
        }

        private fun parseObject(raw: String): JsonObject =
            try {
                Json.parseToJsonElement(raw) as? JsonObject
                    ?: throw OneCardError.InvalidResponse("一卡通响应不是 JSON 对象")
            } catch (_: IllegalArgumentException) {
                throw OneCardError.InvalidResponse("一卡通响应 JSON 格式错误")
            }

        private fun responseError(message: String): OneCardError =
            if (listOf("未登录", "失效", "过期", "session", "token").any { message.contains(it, ignoreCase = true) }) {
                OneCardError.InvalidSession()
            } else {
                OneCardError.Server(message)
            }

        private fun dateRange(beginDate: String, endDate: String, beginIndex: Int, count: Int) = buildJsonObject {
            put("beginDate", beginDate)
            put("endDate", endDate)
            put("beginIndex", beginIndex)
            put("count", count)
        }

        private fun JsonObject.rows(): List<JsonObject> = (get("data") as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        private fun JsonObject.text(key: String): String? =
            (get(key) as? JsonPrimitive)?.takeUnless { it == JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() }
        private fun JsonObject.integer(key: String): Int? =
            number(key)?.let { value -> value.toInt().takeIf { it.toDouble() == value } }
        private fun JsonObject.number(key: String): Double? = text(key)?.toDoubleOrNull()?.takeIf { it.isFinite() }
        private fun JsonObject.boolean(key: String): Boolean =
            text(key)?.let { it == "1" || it.equals("true", ignoreCase = true) } == true
    }
}

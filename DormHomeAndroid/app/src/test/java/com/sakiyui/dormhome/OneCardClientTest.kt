package com.sakiyui.dormhome

import com.sakiyui.dormhome.core.network.OneCardClient
import com.sakiyui.dormhome.core.network.OneCardError
import com.sakiyui.dormhome.core.network.OneCardStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OneCardClientTest {
    @Test
    fun unpacksStringObjectAndUnwrappedBusinessBodies() {
        val objectBody = OneCardClient.unpackResponse("""{"code_":0,"body":{"_result":1}}""", "XYK_BASE_INFO")
        val stringBody = OneCardClient.unpackResponse("""{"code_":"0","body":"{\"_result\":1}"}""", "XYK_BASE_INFO")
        val unwrapped = OneCardClient.unpackResponse("""{"code_":0,"_result":1}""", "XYK_BASE_INFO")
        assertEquals(objectBody, stringBody)
        assertEquals(objectBody["_result"], unwrapped["_result"])
    }

    @Test
    fun classifiesGatewayAndBusinessErrors() {
        val error = assertThrows(OneCardError.Server::class.java) {
            OneCardClient.unpackResponse("""{"code_":500,"message_":"服务暂不可用"}""", "WX_BASE_INFO")
        }
        assertEquals("服务暂不可用", error.message)

        for (message in listOf("用户未登录", "会话失效", "会话过期", "SESSION expired", "Token invalid")) {
            assertThrows(OneCardError.InvalidSession::class.java) {
                OneCardClient.unpackResponse("""{"code_":1,"message_":"$message"}""", "WX_BASE_INFO")
            }
        }
        assertThrows(OneCardError.InvalidSession::class.java) {
            parseBody("XYK_BASE_INFO", """{"_result":0,"_message":"会话已过期"}""")
        }
    }

    @Test
    fun parsesTradeDirectionAndStripsLeadingSigns() {
        val trades = OneCardClient.parseTrades(parseBody("XYK_TRADE_DETAIL", """
            {"_result":"1","data":[
                {"opfare":"+12.50","flag":"1","type":10},
                {"opfare":-12.5,"flag":0.0,"type":"2"},
                {"opfare":"-2","type":12},
                {"opfare":"+-3.75"},
                {"opfare":"+4.25"},
                {"opfare":5.0}
            ]}
        """))
        assertEquals(listOf(true, false, true, true, false, false), trades.map { it.isExpense })
        assertEquals(listOf(12.5, 12.5, 2.0, 3.75, 4.25, 5.0), trades.map { it.amount })
        assertEquals(listOf("虚拟卡", "校园卡", "虚拟卡", "", "", ""), trades.map { it.cardTypeLabel })
    }

    @Test
    fun treatsOnlyTheKnownTradeFailureAsAnEmptyPage() {
        val empty = parseBody("XYK_TRADE_DETAIL", """{"_result":0,"_message":"数据获取失败"}""")
        assertTrue(OneCardClient.parseTrades(empty).isEmpty())
        assertThrows(OneCardError.Server::class.java) {
            parseBody("XYK_TRADE_DETAIL", """{"_result":0,"_message":"服务维护中"}""")
        }
    }

    @Test
    fun totalsOnlyUnclaimedEntries() = runBlocking {
        val claims = OneCardClient.fetchClaimPages { _, _ -> parseBody("XYK_CLAIM", """
            {"_result":1,"data":[
                {"status":"1","opfare":"12.50","description":"餐费补助"},
                {"status":1,"opfare":7.5},
                {"status":2,"opfare":100},
                {"opfare":"99.00"}
            ]}
        """) }
        assertEquals(2, claims.count)
        assertEquals(20.0, claims.totalAmount, 0.0)
        assertEquals(listOf(1, 1), claims.items.map { it.status })
    }

    @Test
    fun advancesClaimPagesByRawRowCount() = runBlocking {
        val offsets = mutableListOf<Int>()
        val firstPage = (List(98) { """{"status":2}""" } +
            listOf("null", """{"status":"1","opfare":"12.50"}""")).joinToString(",")
        val claims = OneCardClient.fetchClaimPages { offset, count ->
            offsets.add(offset)
            assertEquals(100, count)
            val rows = if (offset == 0) firstPage else """{"status":1,"opfare":7.5}"""
            parseBody("XYK_CLAIM", """{"_result":1,"data":[$rows]}""")
        }
        assertEquals(listOf(0, 100), offsets)
        assertEquals(2, claims.count)
        assertEquals(20.0, claims.totalAmount, 0.0)
        assertEquals(listOf("claim-99", "claim-100"), claims.items.map { it.id })
    }

    @Test
    fun appliesSchoolBalanceRuleWithMixedFieldTypes() {
        val card = parseBody("XYK_BASE_INFO", """{"_result":1,"mainFare":"12.50","subsidyFare":2.5,"status":"1"}""")
        val special = OneCardClient.parseCardInfo(card, OneCardClient.WxBaseInfo(customerCode = "2888"))
        val regular = OneCardClient.parseCardInfo(card, OneCardClient.WxBaseInfo(customerCode = "1000"))
        assertEquals(12.5, special.totalBalance, 0.0)
        assertEquals(15.0, regular.totalBalance, 0.0)
        assertEquals(OneCardStatus.NORMAL, regular.status)

        val mixed = OneCardClient.parseCardInfo(parseBody("XYK_BASE_INFO",
            """{"_result":"1","mainFare":12.5,"subsidyFare":"2.50","status":1}"""))
        assertEquals(15.0, mixed.totalBalance, 0.0)
        assertEquals(OneCardStatus.NORMAL, mixed.status)
    }

    @Test
    fun usesCachedSchoolCodeOnlyWhenCurrentResponseHasNoCode() {
        val card = parseBody("XYK_BASE_INFO", """{"_result":1,"mainFare":12.5,"subsidyFare":2.5}""")
        val cached = OneCardClient.parseCardInfo(card, fallbackCustomerCode = "2888")
        assertEquals("2888", cached.customerCode)
        assertEquals(12.5, cached.totalBalance, 0.0)

        val wxBase = OneCardClient.WxBaseInfo(customerCode = "1000")
        val current = OneCardClient.parseCardInfo(card, wxBase, fallbackCustomerCode = "2888")
        assertEquals(15.0, current.totalBalance, 0.0)

        val cardWithCode = parseBody("XYK_BASE_INFO",
            """{"_result":1,"mainFare":12.5,"subsidyFare":2.5,"customerCode":1000}""")
        assertEquals(15.0, OneCardClient.parseCardInfo(cardWithCode, fallbackCustomerCode = "2888").totalBalance, 0.0)
    }

    private fun parseBody(method: String, body: String) =
        OneCardClient.unpackResponse("""{"code_":0,"body":$body}""", method)
}

package com.sakiyui.dormhome

import com.sakiyui.dormhome.core.crypto.WMXYCrypto
import com.sakiyui.dormhome.core.network.WMXYClient
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WMXYClientTest {

    @Test
    fun extractParamsFromFragmentPreservesPlusSlashEqualsAndEncodedAmpersand() {
        val url = (
            "https://xqh5.17wanxiao.com/keychainService2019/accessH5New/index.html" +
                "#/?foo=1&params=abc%2Bdef+ghi%2Fjkl%3D%3D%26tail&bar=2"
            ).toHttpUrl()

        val extracted = WMXYClient.extractParams(url)
        assertEquals("abc+def+ghi/jkl==&tail", extracted)
    }

    @Test
    fun extractParamsFromQueryPreservesPlusSlashEqualsAndEncodedAmpersand() {
        val url = (
            "https://xqh5.17wanxiao.com/keychainService2019/accessH5New/index.html" +
                "?foo=1&params=abc%2Bdef+ghi%2Fjkl%3D%3D%26tail&bar=2"
            ).toHttpUrl()

        val extracted = WMXYClient.extractParams(url)
        assertEquals("abc+def+ghi/jkl==&tail", extracted)
    }

    @Test
    fun extractParamsRoundTripsWithStrictPercentEncode() {
        val rawBase64 = "AbC1+2/3+4/5==&x=1"
        val encoded = WMXYCrypto.strictPercentEncode(rawBase64)

        val fragmentUrl = (
            "https://xqh5.17wanxiao.com/keychainService2019/accessH5New/index.html" +
                "#/?params=$encoded&customerCode=2502"
            ).toHttpUrl()
        val queryUrl = (
            "https://xqh5.17wanxiao.com/keychainService2019/accessH5New/index.html" +
                "?params=$encoded&customerCode=2502"
            ).toHttpUrl()

        val fromFragment = WMXYClient.extractParams(fragmentUrl)
        val fromQuery = WMXYClient.extractParams(queryUrl)

        assertEquals(rawBase64, fromFragment)
        assertEquals(rawBase64, fromQuery)

        val reEncoded = WMXYCrypto.strictPercentEncode(fromFragment!!)
        assertEquals(encoded, reEncoded)
        assertTrue(reEncoded.contains("%2B"))
        assertFalse(reEncoded.contains("%20"))
    }

    @Test
    fun extractParamsHandlesMissingOrEmptyCases() {
        assertNull(WMXYClient.extractParams(null))
        assertNull(WMXYClient.extractParams("https://xqh5.17wanxiao.com/index.html".toHttpUrl()))
        assertNull(WMXYClient.extractParams("https://xqh5.17wanxiao.com/index.html#/?other=1".toHttpUrl()))

        val fallbackUrl = (
            "https://xqh5.17wanxiao.com/index.html?params=#/?params=ok%2Bval"
            ).toHttpUrl()
        assertEquals("ok+val", WMXYClient.extractParams(fallbackUrl))
    }

    @Test
    fun percentDecodeRfc3986HandlesUtf8AndMalformedSequences() {
        assertEquals("中文+测试", WMXYClient.percentDecodeRfc3986("%E4%B8%AD%E6%96%87+%E6%B5%8B%E8%AF%95"))
        assertEquals("abc%ZZ%2", WMXYClient.percentDecodeRfc3986("abc%ZZ%2"))
    }
}

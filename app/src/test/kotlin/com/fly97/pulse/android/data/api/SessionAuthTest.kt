package com.fly97.pulse.android.data.api

import com.fly97.pulse.android.ui.viewmodels.LoginViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 会话与地址派生逻辑：与服务端 internal/auth 的 CSRF 派生、sameOrigin 对齐。
 */
class SessionAuthTest {

    @Test
    fun `csrf derivation matches server algorithm`() {
        // 服务端 fmtHex(sha256("pulse-csrf:" + token)) 的已知向量。
        assertEquals(
            "936362409f7806bda462f9a035a1a869dcffe4e712504b6b3cac93cc09b538bc",
            PulseApi.deriveCsrfToken("sess_test_token"),
        )
        // 派生结果稳定且为 64 位小写 hex。
        val csrf = PulseApi.deriveCsrfToken("another_token")
        assertEquals(64, csrf.length)
        assertTrue(csrf.matches(Regex("[0-9a-f]{64}")))
        assertEquals(csrf, PulseApi.deriveCsrfToken("another_token"))
    }

    @Test
    fun `originOf extracts scheme and authority`() {
        assertEquals("https://pulse.example.com", PulseApi.originOf("https://pulse.example.com/api/v1"))
        assertEquals("http://localhost:8080", PulseApi.originOf("http://localhost:8080/"))
    }

    @Test
    fun `originOf rejects urls without host`() {
        try {
            PulseApi.originOf("https://")
            org.junit.Assert.fail("缺少主机应抛异常")
        } catch (e: IllegalArgumentException) {
            // 预期
        }
    }

    @Test
    fun `oidc start url requests a mobile handoff code`() {
        assertEquals(
            "https://pulse.fly97.fun:8443/api/v1/auth/login?redirect=%2Fapi%2Fv1%2Fsession&handoff=android",
            LoginViewModel.oidcStartUrl("https://pulse.fly97.fun:8443", "/api/v1/auth/login"),
        )
    }

    @Test
    fun `handoff code parsed only from the pulse auth callback`() {
        assertEquals(
            "mh_abc123",
            LoginViewModel.codeFromHandoffUri("pulse://auth/callback?code=mh_abc123"),
        )
        assertEquals(
            "mh_x",
            LoginViewModel.codeFromHandoffUri("pulse://auth/callback?foo=1&code=mh_x"),
        )
        assertNull(LoginViewModel.codeFromHandoffUri("pulse://auth/callback?code="))
        assertNull(LoginViewModel.codeFromHandoffUri("pulse://auth/callback"))
        assertNull(LoginViewModel.codeFromHandoffUri("pulse://other/callback?code=mh_x"))
        assertNull(LoginViewModel.codeFromHandoffUri("pulse://auth/other?code=mh_x"))
        assertNull(LoginViewModel.codeFromHandoffUri("https://auth/callback?code=mh_x"))
        assertNull(LoginViewModel.codeFromHandoffUri(""))
        assertNull(LoginViewModel.codeFromHandoffUri(null))
        assertNull(LoginViewModel.codeFromHandoffUri("not a url"))
    }

    @Test
    fun `normalizeServerUrl adds https and strips trailing slash`() {
        assertEquals("https://pulse.example.com", LoginViewModel.normalizeServerUrl("pulse.example.com"))
        assertEquals("https://pulse.example.com", LoginViewModel.normalizeServerUrl(" https://pulse.example.com/ "))
        assertEquals("http://10.0.0.2:8080", LoginViewModel.normalizeServerUrl("http://10.0.0.2:8080"))
    }

    @Test
    fun `normalizeServerUrl rejects unsafe or malformed input`() {
        // 禁止地址内嵌凭证
        assertNull(LoginViewModel.normalizeServerUrl("https://user:pass@pulse.example.com"))
        // 禁止非 http(s) 协议
        assertNull(LoginViewModel.normalizeServerUrl("ftp://pulse.example.com"))
        // 查询串/片段会破坏 Origin 推导
        assertNull(LoginViewModel.normalizeServerUrl("https://pulse.example.com/?x=1"))
        assertNull(LoginViewModel.normalizeServerUrl("https://pulse.example.com/#frag"))
        // 空与残缺输入
        assertNull(LoginViewModel.normalizeServerUrl(""))
        assertNull(LoginViewModel.normalizeServerUrl("   "))
        assertNull(LoginViewModel.normalizeServerUrl("https://"))
    }

}

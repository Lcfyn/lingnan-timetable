package com.lingnan.timetable

import com.lingnan.timetable.core.ZfSessionPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZfSessionPolicyTest {
    @Test
    fun recognizesExpiredJsonWithoutBusinessFields() {
        assertTrue(ZfSessionPolicy.isExpiredBody("""{"message":"用户未登录","status":"0"}"""))
        assertTrue(ZfSessionPolicy.isExpiredBody("""{"message":"登录已过期，请重新登录"}"""))
        assertTrue(ZfSessionPolicy.isExpiredBody("""{"msg":"会话超时"}"""))
        assertTrue(ZfSessionPolicy.isExpiredBody("""{"error":"unauthorized"}"""))
        assertTrue(ZfSessionPolicy.isExpiredBody("""{"status":901}"""))
        assertTrue(ZfSessionPolicy.isExpiredBody("""{"code":"401"}"""))
        assertTrue(ZfSessionPolicy.isExpiredBody("请先登录"))
    }

    @Test
    fun doesNotMisclassifyNormalDataOrOrdinaryErrors() {
        assertFalse(ZfSessionPolicy.isExpiredBody("""{"kbList":[],"xsxx":{}}"""))
        assertFalse(ZfSessionPolicy.isExpiredBody("""{"kbList":[{"kcmc":"高等数学"}],"message":"未登录"}"""))
        assertFalse(ZfSessionPolicy.isExpiredBody("""{"items":[],"message":"请重新登录"}"""))
        assertFalse(ZfSessionPolicy.isExpiredBody("""{"items":[{"xh":"202400000001"}]}"""))
        assertFalse(ZfSessionPolicy.isExpiredBody("""{"message":"请求失败","status":500}"""))
        assertFalse(ZfSessionPolicy.isExpiredBody("""{"message":"参数错误"}"""))
        assertFalse(ZfSessionPolicy.isExpiredBody("""{"message":"登录失败次数过多"}"""))
        assertFalse(ZfSessionPolicy.isExpiredBody("""<html><title>用户登录</title><body>请登录</body></html>"""))
        assertFalse(ZfSessionPolicy.isExpiredBody(""))
        assertFalse(ZfSessionPolicy.isExpiredBody("   "))
    }
}

package com.lingnan.timetable.core

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * 识别教务系统在登录态过期时返回的“伪成功”响应。
 *
 * 正方对普通页面通常返回登录表单/跳转，但对带 X-Requested-With 的列表接口，
 * 可能仍返回 HTTP 200 的 JSON，例如只有 message/status 字段而没有任何业务数据。
 * 这类响应在解析层看起来像“接口缺少 kbList/items”，实际上只需重新单点登录。
 */
object ZfSessionPolicy {
    private val ZH_HINTS = listOf(
        "未登录",
        "未登陆",
        "没有登录",
        "登录过期",
        "登录已过期",
        "登录超时",
        "登录失效",
        "登录状态失效",
        "登录状态已失效",
        "请登录",
        "请先登录",
        "重新登录",
        "重新登陆",
        "会话过期",
        "会话超时",
        "会话失效",
        "未授权",
        "认证失败",
        "身份认证失败",
        "访问被拒绝",
    )

    private val EN_HINTS = listOf(
        "not logged",
        "not login",
        "login required",
        "login expired",
        "login timeout",
        "session expired",
        "session timeout",
        "unauthorized",
        "authentication required",
    )

    private val MESSAGE_KEYS = listOf("message", "msg", "errmsg", "error", "errorMessage", "error_message")
    private val STATUS_KEYS = listOf("status", "code", "errcode", "statusCode")
    private val EXPIRED_STATUS_CODES = setOf("901", "401")

    /** 文本里是否出现明确的登录/会话失效提示。 */
    fun containsAuthHint(text: String): Boolean {
        val normalized = text.trim().lowercase()
        if (normalized.isEmpty()) return false
        if (ZH_HINTS.any { normalized.contains(it) }) return true
        return EN_HINTS.any { normalized.contains(it) }
    }

    /**
     * 判断一个预期返回业务 JSON 的接口是否实际返回了登录失效提示。
     *
     * 只检查缺少业务数据的对象：正常的课表（kbList 数组）或列表（items 数组）
     * 永远不算过期，避免把 message 字段里的普通提示误判为掉线。
     */
    fun isExpiredBody(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        val obj = if (trimmed.startsWith("{")) {
            runCatching { JsonParser.parseString(trimmed).asJsonObject }.getOrNull()
        } else {
            null
        } ?: return !trimmed.startsWith("<") && trimmed.length <= 600 && containsAuthHint(trimmed)

        if (obj.has("kbList") && obj.get("kbList").isJsonArray) return false
        if (obj.has("items") && obj.get("items").isJsonArray) return false

        val messages = MESSAGE_KEYS.mapNotNull { primitiveText(obj, it) }
        if (messages.any { containsAuthHint(it) }) return true
        val statuses = STATUS_KEYS.mapNotNull { primitiveText(obj, it) }
        if (statuses.any { it.trim() in EXPIRED_STATUS_CODES }) return true
        return false
    }

    private fun primitiveText(obj: JsonObject, key: String): String? {
        val value = obj.get(key) ?: return null
        if (!value.isJsonPrimitive) return null
        val primitive = value.asJsonPrimitive
        return when {
            primitive.isString -> primitive.asString
            primitive.isNumber -> primitive.asNumber.toString()
            primitive.isBoolean -> primitive.asBoolean.toString()
            else -> null
        }
    }
}

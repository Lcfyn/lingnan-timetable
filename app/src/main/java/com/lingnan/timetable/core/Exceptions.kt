package com.lingnan.timetable.core

/** 用户可以直接理解的错误。message 会显示在界面中。 */
open class AppException(message: String) : Exception(message)

class ApiException(message: String) : AppException(message)

/** 学校会话已失效，需要重新走统一身份认证。 */
class SessionExpiredException(message: String = "登录状态已失效，请重新登录。") : AppException(message)

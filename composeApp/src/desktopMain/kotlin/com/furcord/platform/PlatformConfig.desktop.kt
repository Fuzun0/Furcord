package com.furcord.platform

actual object PlatformConfig {
    actual fun get(key: String): String? = System.getProperty("furcord.$key")
}

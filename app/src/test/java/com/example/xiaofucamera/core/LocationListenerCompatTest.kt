package com.example.xiaofucamera.core

import android.location.Location
import java.io.File
import java.lang.reflect.Modifier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.8.9（R45）回归闸门：Android 10 关定位崩溃（`AbstractMethodError onProviderDisabled`）。
 *
 * 事故：0.8.8 首趟 12-17 16:27:12 / 16:31:33 两次 `AbstractMethodError: abstract method
 * "void android.location.LocationListener.onProviderDisabled(java.lang.String)"`——
 * API 29 的 `LocationListener` 里 onStatusChanged / onProviderEnabled / onProviderDisabled
 * 仍是抽象方法，只覆写 onLocationChanged 的匿名对象一关定位就崩。
 *
 * 本测试钉三件事：
 * 1. [LocationListenerCompat] 自己把三个回调实现成**非抽象**方法；
 * 2. 只覆写 onLocationChanged 的子类收到 onProviderDisabled/onProviderEnabled 不炸；
 * 3. 主源码里不再出现绕过 compat 的直接 `object : LocationListener`。
 */
class LocationListenerCompatTest {

    private class Probe : LocationListenerCompat() {
        var lastLon: Double? = null
        override fun onLocationChanged(location: Location) {
            lastLon = location.longitude
        }
    }

    @Test
    fun `三个Android10抽象回调由基类实现且非抽象`() {
        val clazz = LocationListenerCompat::class.java
        val signatures = listOf(
            arrayOf<Class<*>>(String::class.java),
            arrayOf<Class<*>>(String::class.java),
            arrayOf<Class<*>>(String::class.java, Int::class.javaPrimitiveType!!, android.os.Bundle::class.java)
        )
        val names = listOf("onProviderDisabled", "onProviderEnabled", "onStatusChanged")
        names.forEachIndexed { i, name ->
            val m = clazz.getDeclaredMethod(name, *signatures[i])
            assertFalse("$name 必须是具体实现（不能是抽象）", Modifier.isAbstract(m.modifiers))
        }
    }

    @Test
    fun `只覆写onLocationChanged的子类收到provider回调不抛异常`() {
        val p = Probe()
        // 0.8.8 的崩点就是这三条系统回调（此处不抛 AbstractMethodError 即通过）
        p.onProviderDisabled("gps")
        p.onProviderEnabled("gps")
        @Suppress("DEPRECATION")
        p.onStatusChanged("gps", 0, null)
        assertTrue("兼容回调不得改变业务字段", p.lastLon == null)
    }

    @Test
    fun `主源码不再直接实现LocationListener`() {
        val candidates = listOf(
            File("src/main/java/com/example/xiaofucamera"),
            File("app/src/main/java/com/example/xiaofucamera")
        )
        val root = candidates.firstOrNull { it.isDirectory }
            ?: error("找不到主源码目录，测试工作目录异常：${File("").absolutePath}")
        val offenders = mutableListOf<String>()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            // 允许注释里出现字面量示例；只查真实代码行（去掉 // 与 * 注释行）
            val code = f.readLines()
                .filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
                .joinToString("\n")
            val bad = Regex("""object\s*:\s*(android\.location\.)?LocationListener\b(?!Compat)""")
                .findAll(code).count()
            if (bad > 0) offenders += f.name
        }
        assertTrue("以下文件直接 object : LocationListener，必须改用 LocationListenerCompat：$offenders", offenders.isEmpty())
    }
}

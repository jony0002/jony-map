package com.example.xiaofucamera.core

import android.location.Location
import android.location.LocationListener
import android.os.Bundle

/**
 * `LocationListener` 兼容基类（0.8.9 / R45，修 Android 10 关定位崩溃）。
 *
 * ## 事故（0.8.8 首趟实测，`tem/d95/`）
 *
 * 本机 HUAWEI LYA-AL00 是 **Android 10（API 29）**。API 29 的
 * [LocationListener] 里 `onStatusChanged` / `onProviderEnabled` /
 * `onProviderDisabled` 仍是**抽象方法**（带默认空实现是 API 30 才有的）：
 * 只实现 `onLocationChanged` 的匿名对象在用户关闭定位开关时，系统的
 * `LocationManager$ListenerTransport` 回调 `onProviderDisabled` 直接抛
 * `AbstractMethodError: abstract method "void android.location.LocationListener.onProviderDisabled(java.lang.String)"`
 * 崩主线程（12-17 16:27:12、16:31:33 两次）。
 *
 * 因此**全仓所有** `LocationListener` 必须继承本类（或在旧接口上显式实现全部
 * 抽象方法），只覆写 [onLocationChanged]；⛔ 不许再直接实现 `android.location.LocationListener`。
 */
abstract class LocationListenerCompat : LocationListener {

    /** 唯一需要业务实现的方法。 */
    abstract override fun onLocationChanged(location: Location)

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    override fun onProviderEnabled(provider: String) = Unit

    override fun onProviderDisabled(provider: String) = Unit
}

package com.example.xiaofucamera.core.log

import android.util.Log

/**
 * 0.8.13（R51）：AR 渲染关键量化行的统一出口——**同一文本**同时写 logcat 与 FieldLog。
 *
 * 为什么要有这个对象：12-18 d102 实测，手机端 `logcat -f /sdcard/...` 在拔线约 45s 后
 * 停写（`logcat_p3_1105.txt` 止于 11:08:06.443，系统回收了 shell 进程），而 T1/T2 判读
 * 要的 `平均=` / `AR 环投影` 只走了 logcat → 快转段（11:10–11:11）一条量化行都没有，
 * T1/T2 只能记「证据不足」。FieldLog 落在 app 自己的 files/logs 下，回来 `adb pull`
 * 即可，不依赖 USB 常连，也不依赖 logcat 缓冲存活。
 *
 * 规则（R51 拍板）：
 * - 两路必须是**同一个字符串**（同源，调用方拼好一次传入，不二次拼装、不各自格式化）；
 * - logcat 写失败（异常等）**不得**影响 FieldLog 落盘——先 logcat、后 FieldLog，各自兜底；
 * - 不新增文案、不改 2s 节流、不动门参数/记录制（只是把原来只写 logcat 的关键行改走这里）。
 */
object RenderKeyLog {

    const val TAG = "XC_Render"

    /** 测试注入点；默认写真实 logcat（`Log.i`）。 */
    internal var logcatSink: (tag: String, message: String) -> Unit = { tag, message ->
        Log.i(tag, message)
    }

    /** 测试注入点；默认写真实 FieldLog。 */
    internal var fieldSink: (tag: String, message: String) -> Unit = { tag, message ->
        FieldLog.write(tag, message)
    }

    /**
     * 关键渲染行双写：同一 [message] → logcat + FieldLog，tag 固定 `XC_Render`。
     *
     * 顺序固定先 logcat 后 FieldLog：logcat 侧任何异常都吃掉，FieldLog 这一路照写
     * （客户端现场"拔线后 logcat 没了"正是要靠这一路留下证据）。
     */
    fun i(message: String) {
        runCatching { logcatSink(TAG, message) }
        runCatching { fieldSink(TAG, message) }
    }

    /** 仅测试：恢复默认 sink。 */
    internal fun resetForTest() {
        logcatSink = { tag, message -> Log.i(tag, message) }
        fieldSink = { tag, message -> FieldLog.write(tag, message) }
    }
}

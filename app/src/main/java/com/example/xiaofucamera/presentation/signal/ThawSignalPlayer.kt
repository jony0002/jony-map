package com.example.xiaofucamera.presentation.signal

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

/**
 * 解冻信号的**执行端**（v0.5.7 / R1）。
 *
 * ## 为什么必须有这个类
 *
 * 12-10 取证查实：指令里写着"听到「解冻」提示音后 3 秒内点原点"，
 * 而全仓 `ToneGenerator / MediaPlayer / SoundPool` **零命中**——
 * 那句话在指导一个不存在的功能。现场"来不及"的主因（C 段中位 5.5s）
 * 不是手慢，是**根本不知道什么时候开始计时**。
 *
 * 现在解冻那一刻三样一起出：大字（引导条）+ 振动 + 一声短提示。
 * 三样都要有，理由不同：
 * - 大字：看得见，但人可能正低头看脚下；
 * - 振动：在手里，最快，且不吵人；
 * - 提示音：手机可能在口袋里/夹在臂包里。
 *
 * ⛔ 只在自检段（⑥ / P1）里响：正常外业每 2 秒一次解冻会变成噪音。
 * 调用方判断 `TestModeRecorder.shouldSignalThaw()`，本类不自己判断。
 */
object ThawSignalPlayer {

    private const val TAG = "XC_Signal"

    /** 振动时长（毫秒）：够明显，又不至于让人手麻。 */
    private const val VIBRATE_MILLIS = 220L

    /** 提示音时长（毫秒）。 */
    private const val BEEP_MILLIS = 180

    private val main = Handler(Looper.getMainLooper())

    /**
     * 响一次。
     *
     * @param context 任意 Context（内部只用 getSystemService，不持有引用）
     */
    fun fire(context: Context) {
        vibrate(context)
        beep()
    }

    private fun vibrate(context: Context) {
        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                    ?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator == null || !vibrator.hasVibrator()) {
                Log.w(TAG, "解冻信号：本机没有振动器，只出提示音")
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(VIBRATE_MILLIS, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(VIBRATE_MILLIS)
            }
        } catch (e: Exception) {
            // 振动失败不能连累提示音：这条链是"至少让人知道解冻了"
            Log.w(TAG, "解冻信号：振动失败 ${e.javaClass.simpleName}")
        }
    }

    private fun beep() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP2, BEEP_MILLIS)
            // 用完即释放：ToneGenerator 持有音频资源，长期留着会占着音频焦点
            main.postDelayed({
                try {
                    tg.release()
                } catch (e: Exception) {
                    Log.w(TAG, "解冻信号：释放 ToneGenerator 失败 ${e.javaClass.simpleName}")
                }
            }, BEEP_MILLIS + 300L)
        } catch (e: Exception) {
            Log.w(TAG, "解冻信号：提示音失败 ${e.javaClass.simpleName}")
        }
    }
}

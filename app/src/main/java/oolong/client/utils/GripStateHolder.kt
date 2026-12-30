package oolong.client.utils

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.hihonor.smartgripkit.SmartGripEventManager

/**
 * 荣耀 AI 随心握：跨组件共享的握持状态（荣耀机型专用）。
 *
 * 状态值：GRIP_UNKNOWN=0 / GRIP_LEFT=1 / GRIP_RIGHT=2，为唯一真源，Compose 侧只读取它贴底栏/侧栏。
 *
 * 对齐 IT之家等荣耀合作应用的接入方式：
 *   - 尽早注册、进程内常驻单个监听实例（官方 FAQ 建议同一进程只注册一个监听）；
 *   - 不一次性锁定支持状态，权限或系统握持服务延迟就绪时后续重试；
 *   - 冷启动先恢复上一次握姿作为兜底，收到系统回调后立即校正，避免首屏不跟手。
 */
object GripStateHolder {
    const val GRIP_UNKNOWN = 0
    const val GRIP_LEFT = 1
    const val GRIP_RIGHT = 2

    private const val PREFS_NAME = "smart_grip_state"
    private const val KEY_LAST_STATE = "last_state"

    /** 最近一次查询到的支持状态，取值同 SmartGripEventManager 的 SMART_GRIP_* 常量，-1 为未查询。 */
    @Volatile
    var supportState: Int = -1
        private set

    @Volatile
    var currentState: Int = GRIP_UNKNOWN
        private set

    private val observers = LinkedHashSet<(Int) -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var smartGripListener: com.hihonor.smartgripkit.SmartGripEventListener? = null
    private var registered = false
    private var restored = false

    /**
     * 尽早调用（MainActivity.onCreate）并按需在 onResume / 延迟重试中调用。
     * 每次重新查询支持状态，支持时确保监听器已注册；权限被打开或系统服务就绪后自动生效。
     */
    fun register(context: Context) {
        val app = context.applicationContext
        if (!restored) {
            restored = true
            val saved = try {
                app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_LAST_STATE, GRIP_UNKNOWN)
            } catch (t: Throwable) {
                GRIP_UNKNOWN
            }
            if (saved == GRIP_LEFT || saved == GRIP_RIGHT) {
                currentState = saved
                Log.i(TAG, "restored last grip state=$saved")
            }
        }
        val support = try {
            SmartGripEventManager.getSmartGripSupportState(app)
        } catch (t: Throwable) {
            Log.i(TAG, "SmartGrip unavailable: ${t.javaClass.simpleName}")
            return
        }
        supportState = support
        if (support != SmartGripEventManager.SMART_GRIP_SUPPORT) {
            Log.i(TAG, "SmartGrip not ready: ${supportName(support)}")
            unregister(app)
            return
        }
        if (smartGripListener == null) {
            smartGripListener = object : com.hihonor.smartgripkit.SmartGripEventListener() {
                override fun onSmartGripEventChanged(state: Int) {
                    val mapped = when (state) {
                        SmartGripEventManager.GRIP_STATE_LEFT_HAND -> GRIP_LEFT
                        SmartGripEventManager.GRIP_STATE_RIGHT_HAND -> GRIP_RIGHT
                        else -> GRIP_UNKNOWN
                    }
                    setState(mapped, app)
                    Log.i(TAG, "smartgrip state=$mapped (raw=$state)")
                }
            }
        }
        if (registered) return
        val ok = try {
            SmartGripEventManager.registerSmartGripMotionListener(app, smartGripListener)
        } catch (t: Throwable) {
            Log.e(TAG, "registerSmartGripMotionListener failed", t)
            false
        }
        registered = ok
        Log.i(TAG, "SmartGrip registered=$ok")
    }

    /** 支持状态不可用时解注册官方监听器；权限恢复后由 register 重新建立。 */
    fun unregister(context: Context) {
        if (!registered) return
        try {
            SmartGripEventManager.unregisterSmartGripMotionListener(
                context.applicationContext, smartGripListener
            )
        } catch (t: Throwable) {
            Log.e(TAG, "unregisterSmartGripMotionListener failed", t)
        }
        registered = false
    }

    private fun setState(state: Int, context: Context) {
        if (state == currentState) return
        currentState = state
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putInt(KEY_LAST_STATE, state).apply()
        } catch (t: Throwable) {
            Log.w(TAG, "save grip state failed: ${t.javaClass.simpleName}")
        }
        mainHandler.post { observers.forEach { it(state) } }
    }

    fun addObserver(observer: (Int) -> Unit) {
        observers.add(observer)
        observer(currentState)
    }

    fun removeObserver(observer: (Int) -> Unit) {
        observers.remove(observer)
    }

    private fun supportName(state: Int): String = when (state) {
        SmartGripEventManager.SMART_GRIP_SUPPORT -> "SUPPORT"
        SmartGripEventManager.SMART_GRIP_NOT_SUPPORT -> "NOT_SUPPORT"
        SmartGripEventManager.SMART_GRIP_SETTING_OFF -> "SETTING_OFF"
        SmartGripEventManager.SMART_GRIP_NO_PERMISSION -> "NO_PERMISSION(设备动作与方向权限禁止)"
        SmartGripEventManager.SMART_GRIP_REGISTER_FAILED_OTHER -> "REGISTER_FAILED_OTHER"
        else -> "UNKNOWN($state)"
    }

    private const val TAG = "GripStateHolder"
}

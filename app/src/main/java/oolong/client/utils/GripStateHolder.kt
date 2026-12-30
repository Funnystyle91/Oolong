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
 * 严格对齐官方输入法（ImeService）的接入方式：
 *   - register   （MainActivity.onCreate）：查询支持状态，支持时构建并注册一个官方监听器；
 *   - unregister （MainActivity.onDestroy）：解注册该监听器。
 * 期间不随 onPause 解注册，不做延迟重试，也不持久化握姿。
 */
object GripStateHolder {
    const val GRIP_UNKNOWN = 0
    const val GRIP_LEFT = 1
    const val GRIP_RIGHT = 2

    @Volatile
    var currentState: Int = GRIP_UNKNOWN
        private set

    private val observers = LinkedHashSet<(Int) -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var smartGripListener: com.hihonor.smartgripkit.SmartGripEventListener? = null

    /** 对齐官方 ImeService.onCreate：先查支持状态，支持时构建监听器并注册一次。 */
    fun register(context: Context): Boolean {
        if (smartGripListener != null) return true
        val app = context.applicationContext
        val support = try {
            SmartGripEventManager.getSmartGripSupportState(app)
        } catch (t: Throwable) {
            Log.i(TAG, "SmartGrip unavailable: ${t.javaClass.simpleName}")
            return false
        }
        if (support != SmartGripEventManager.SMART_GRIP_SUPPORT) {
            Log.i(TAG, "SmartGrip off, supportState=$support")
            return false
        }
        val listener = object : com.hihonor.smartgripkit.SmartGripEventListener() {
            override fun onSmartGripEventChanged(state: Int) {
                val mapped = when (state) {
                    SmartGripEventManager.GRIP_STATE_LEFT_HAND -> GRIP_LEFT
                    SmartGripEventManager.GRIP_STATE_RIGHT_HAND -> GRIP_RIGHT
                    else -> GRIP_UNKNOWN
                }
                setState(mapped)
                Log.i(TAG, "smartgrip state=$mapped")
            }
        }
        val ok = try {
            SmartGripEventManager.registerSmartGripMotionListener(app, listener)
        } catch (t: Throwable) {
            Log.e(TAG, "registerSmartGripMotionListener failed", t)
            false
        }
        if (ok) smartGripListener = listener
        Log.i(TAG, "SmartGrip registered=$ok")
        return ok
    }

    /** 对齐官方 ImeService.onDestroy：解注册官方监听器。 */
    fun unregister(context: Context) {
        val listener = smartGripListener ?: return
        smartGripListener = null
        try {
            SmartGripEventManager.unregisterSmartGripMotionListener(
                context.applicationContext, listener
            )
        } catch (t: Throwable) {
            Log.e(TAG, "unregisterSmartGripMotionListener failed", t)
        }
    }

    private fun setState(state: Int) {
        if (state == currentState) return
        currentState = state
        mainHandler.post { observers.forEach { it(state) } }
    }

    fun addObserver(observer: (Int) -> Unit) {
        observers.add(observer)
        observer(currentState)
    }

    fun removeObserver(observer: (Int) -> Unit) {
        observers.remove(observer)
    }

    private const val TAG = "GripStateHolder"
}

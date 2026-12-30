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
 * 对齐官方输入法（ImeService）的接入方式，同时保持 Activity 生命周期注册/解注册语义：
 *   - firstInit  （Activity.onCreate）：仅构建官方监听器。
 *   - register   （Activity.onCreate / onResume）：每次重新查询支持状态（官方输入法的
 *     isSupportedDevice），支持时注册；不因首启时权限或系统握持服务尚未就绪而永久放弃。
 *   - unregister （Activity.onPause）：解注册官方监听器。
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

    @Volatile
    private var registered = false

    /** 进程内首次调用（MainActivity.onCreate）：构建官方监听器，不在此查询支持状态或注册。 */
    fun firstInit(context: Context) {
        if (smartGripListener != null) return
        smartGripListener = object : com.hihonor.smartgripkit.SmartGripEventListener() {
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
        Log.i(TAG, "SmartGrip listener built")
    }

    /** 对齐官方输入法 isSupportedDevice()：每次注册前重新查询，不把首启状态一次性锁死。 */
    private fun isSupportedDevice(context: Context): Boolean {
        val support = try {
            SmartGripEventManager.getSmartGripSupportState(context.applicationContext)
        } catch (t: Throwable) {
            Log.i(TAG, "SmartGrip unavailable: ${t.javaClass.simpleName}")
            return false
        }
        if (support != SmartGripEventManager.SMART_GRIP_SUPPORT) {
            Log.i(TAG, "SmartGrip off, supportState=$support")
            return false
        }
        return true
    }

    /**
     * 跟随 Activity 生命周期（onCreate / onResume 调）：支持时注册官方监听器。
     * 返回是否注册成功，供调用方在权限或系统服务延迟就绪时稍后重试。
     */
    fun register(context: Context): Boolean {
        val listener = smartGripListener ?: return false
        if (!isSupportedDevice(context)) return false
        val ok = try {
            SmartGripEventManager.registerSmartGripMotionListener(
                context.applicationContext, listener
            )
        } catch (t: Throwable) {
            Log.e(TAG, "registerSmartGripMotionListener failed", t)
            false
        }
        registered = ok
        Log.i(TAG, "SmartGrip registered=$ok")
        return ok
    }

    /** 跟随 Activity 生命周期（onPause 调）：解注册官方监听器。 */
    fun unregister(context: Context) {
        if (!registered) return
        registered = false
        try {
            SmartGripEventManager.unregisterSmartGripMotionListener(
                context.applicationContext, smartGripListener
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

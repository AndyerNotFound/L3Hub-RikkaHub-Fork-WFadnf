package me.rerere.rikkahub.ui.activity

/**
 * 音量键的滚动接管点。
 *
 * <p>原来这张注册表挂在 [me.rerere.rikkahub.RouteActivity] 上，聊天列表直接
 * {@code LocalContext.current as? RouteActivity} 拿它。会话页搬进独立窗口之后，
 * 那个强转拿到 null —— 功能会静默失效，而且不会报错，最难发现的那种。
 *
 * <p>所以提到进程级：谁在窗口里按下音量键，就转给最后一个登记的处理者。
 * 「最后一个」是刻意的 —— 同屏可能有两个聊天列表（横屏三栏的中列与右侧栏），
 * 最近获得焦点的那一个才该响应。
 *
 * <p>不做线程同步：登记与派发都在主线程（组合期的 DisposableEffect 与
 * Activity#dispatchKeyEvent），加锁只是噪音。
 */
object VolumeKeyDispatch {

    private val handlers = mutableListOf<(isVolumeUp: Boolean) -> Boolean>()

    /** 登记一个处理者。返回 true 表示这一下被它吃掉了。 */
    fun add(handler: (isVolumeUp: Boolean) -> Boolean) {
        handlers.add(handler)
    }

    fun remove(handler: (isVolumeUp: Boolean) -> Boolean) {
        handlers.remove(handler)
    }

    /**
     * 派发一次音量键。
     *
     * @return true 表示被某个处理者吃掉，调用方不该再交给系统（否则会真的调音量）
     */
    fun dispatch(isVolumeUp: Boolean): Boolean =
        handlers.lastOrNull()?.invoke(isVolumeUp) == true
}

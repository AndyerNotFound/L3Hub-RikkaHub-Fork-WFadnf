package me.rerere.ai.agent

import kotlinx.coroutines.CompletableDeferred
import kotlin.coroutines.cancellation.CancellationException

/** 发件箱里的两条通道：主代理和子代理。两条通道共用同一个并行上限。 */
enum class AgentLane {
    /** 用户直接打开的会话 */
    PRIMARY,

    /** 子代理会话（含孙代理） */
    CHILD,
}

/**
 * 一次工具执行在发件箱里的排队凭证。
 *
 * [awaitStart] 返回只说明「轮到它了」，不说明执行完成；执行完必须调用 [finish]，
 * 否则名额不会归还，后面的调用会一直排队。
 */
interface ToolTicket {
    /** 等到发件箱允许开始；排队期间被取消会把自己从队列里摘掉 */
    suspend fun awaitStart()

    /** 归还名额；重复调用无效 */
    suspend fun finish()

    /** 放弃这次调用：还在排队就摘掉，已经拿到名额就归还 */
    suspend fun cancel()
}

/**
 * 全 APP 共用的工具发件箱。
 *
 * 调用按进入顺序从前往后开始：不管来自哪条通道，先提交的先拿到名额，后面的不插队。
 * 只读工具可以同时占多个名额；有副作用的工具独占执行，开始前会等所有在跑的工具结束，
 * 这样即使上限调到 12，写操作也不会和别的调用交错。
 *
 * 等待型调用（等子代理、等后台命令）传 `counts = false`：它不占并行名额，也不挡住写操作。
 * 否则上限调到 1 时，「等」这件事本身就会把名额占死，被等的代理永远排不进来。
 */
class ToolOutbox(
    private val maxParallel: () -> Int,
) {
    private val lock = Any()
    private val primary = ArrayDeque<Waiter>()
    private val child = ArrayDeque<Waiter>()
    private var nextSeq = 0L
    private var running = 0
    private var exclusiveRunning = false

    /** 当前占着并行名额的工具数 */
    val runningCount: Int
        get() = synchronized(lock) { running }

    /** 还在排队的调用数 */
    val queuedCount: Int
        get() = synchronized(lock) { primary.size + child.size }

    /** 子代理通道里还在排队的调用数 */
    val queuedChildCount: Int
        get() = synchronized(lock) { child.size }

    /**
     * 把一个调用放进对应通道的队尾。
     *
     * 这个函数不挂起，调用方按顺序 submit 就能得到确定的先来后到；
     * 真正等待名额在 [ToolTicket.awaitStart]。
     */
    fun submit(
        readOnly: Boolean,
        lane: AgentLane = AgentLane.PRIMARY,
        counts: Boolean = true,
    ): ToolTicket {
        val ticket = Ticket()
        synchronized(lock) {
            val waiter = Waiter(readOnly, lane, nextSeq++, counts)
            ticket.waiter = waiter
            queueOf(lane).addLast(waiter)
        }
        return ticket
    }

    /** 排队、执行、归还一次做完 */
    suspend fun <T> run(
        readOnly: Boolean,
        lane: AgentLane = AgentLane.PRIMARY,
        block: suspend () -> T,
    ): T {
        val ticket = submit(readOnly, lane)
        try {
            ticket.awaitStart()
            return block()
        } finally {
            ticket.finish()
        }
    }

    private fun queueOf(lane: AgentLane): ArrayDeque<Waiter> =
        if (lane == AgentLane.CHILD) child else primary

    /** 持锁时只决定放行谁，完成 Deferred 留到锁外：等待方可能立刻回头调用 finish */
    private fun pump() {
        val admitted = synchronized(lock) {
            val ready = mutableListOf<Waiter>()
            while (true) {
                if (exclusiveRunning) break
                val limit = maxParallel().coerceAtLeast(1)
                val next = pickLocked() ?: break
                val fits = when {
                    // 等待型调用不占名额，也不和写操作互相阻挡
                    !next.counts -> true
                    next.readOnly -> running < limit
                    // 写操作独占：必须没有任何正在跑的调用
                    else -> running == 0
                }
                if (!fits) break
                queueOf(next.lane).removeFirst()
                if (next.counts) running++
                if (!next.readOnly) exclusiveRunning = true
                next.active = true
                ready += next
            }
            ready
        }
        admitted.forEach { it.admitted.complete(Unit) }
    }

    /** 两条通道的队首按全局序号比较，先提交的先放行 */
    private fun pickLocked(): Waiter? {
        val primaryHead = primary.firstOrNull()
        val childHead = child.firstOrNull()
        return when {
            primaryHead == null -> childHead
            childHead == null -> primaryHead
            primaryHead.seq <= childHead.seq -> primaryHead
            else -> childHead
        }
    }

    private fun releaseLocked(waiter: Waiter) {
        if (waiter.counts) running = (running - 1).coerceAtLeast(0)
        if (!waiter.readOnly) exclusiveRunning = false
    }

    private class Waiter(
        val readOnly: Boolean,
        val lane: AgentLane,
        val seq: Long,
        /** false 表示等待型调用：不占并行名额 */
        val counts: Boolean,
    ) {
        val admitted = CompletableDeferred<Unit>()

        @Volatile
        var active = false
    }

    private inner class Ticket : ToolTicket {
        @Volatile
        var waiter: Waiter? = null

        override suspend fun awaitStart() {
            pump()
            val target = checkNotNull(waiter)
            try {
                target.admitted.await()
            } catch (e: CancellationException) {
                cancel(target)
                throw e
            }
        }

        override suspend fun finish() {
            val target = waiter ?: return
            synchronized(lock) {
                if (target.active) {
                    target.active = false
                    releaseLocked(target)
                } else {
                    // 还在排队就摘掉，避免留下一个永远等不到的名额
                    queueOf(target.lane).remove(target)
                }
            }
            pump()
        }

        override suspend fun cancel() {
            waiter?.let { cancel(it) }
        }

        private fun cancel(target: Waiter) {
            synchronized(lock) {
                if (queueOf(target.lane).remove(target)) {
                    // 还在排队，没有占用名额
                } else if (target.active) {
                    target.active = false
                    releaseLocked(target)
                }
            }
            pump()
        }
    }
}

/**
 * 一次模型请求的并发闸门，也就是「同时运行的代理数」。
 *
 * 只包住「请求模型」这一段，不包工具执行：父代理在等子代理结果时不会一直占着名额，
 * 1..4 的上限也就不会因为嵌套等待而卡死。
 */
interface StepLimiter {
    suspend fun <T> withPermit(block: suspend () -> T): T
}

/** 按固定上限排队；上限在每次放行时重新读取，改设置当轮生效。 */
class StepGate(
    private val maxPermits: () -> Int,
) : StepLimiter {
    private class Entry {
        val admitted = CompletableDeferred<Unit>()

        @Volatile
        var active = false
    }

    private val lock = Any()
    private val queue = ArrayDeque<Entry>()
    private var active = 0

    /** 当前正在请求模型的代理数 */
    val activeCount: Int
        get() = synchronized(lock) { active }

    /** 还在等名额的代理数 */
    val queuedCount: Int
        get() = synchronized(lock) { queue.size }

    override suspend fun <T> withPermit(block: suspend () -> T): T {
        val entry = Entry()
        synchronized(lock) {
            queue.addLast(entry)
        }
        pump()
        try {
            entry.admitted.await()
        } catch (e: CancellationException) {
            synchronized(lock) {
                if (queue.remove(entry)) {
                    // 没占名额
                } else if (entry.active) {
                    entry.active = false
                    active = (active - 1).coerceAtLeast(0)
                }
            }
            pump()
            throw e
        }
        try {
            return block()
        } finally {
            synchronized(lock) {
                entry.active = false
                active = (active - 1).coerceAtLeast(0)
            }
            pump()
        }
    }

    private fun pump() {
        val admitted = synchronized(lock) {
            val ready = mutableListOf<Entry>()
            val limit = maxPermits().coerceAtLeast(1)
            while (active < limit) {
                val next = queue.removeFirstOrNull() ?: break
                next.active = true
                active++
                ready += next
            }
            ready
        }
        admitted.forEach { it.admitted.complete(Unit) }
    }
}

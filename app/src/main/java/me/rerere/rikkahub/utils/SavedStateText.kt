package me.rerere.rikkahub.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable

/**
 * 只有在上限内才写进 saved state 的文本。
 *
 * `rememberSaveable { mutableStateOf("") }` 用在输入框上很方便，但它把**整段正文**
 * 原样塞进 saved state 的 Bundle；用户往里粘一篇长文，切后台就是
 * `TransactionTooLargeException`（见 [SavedStateBudget] 那段注释与前科清单）。
 *
 * 这里不是干脆不存：正常大小的草稿（一篇 48KB 的记忆文件、几百字的技能说明）
 * 照旧在进程重建后回来，只是**超限的那一份**不入包——`save` 返回 null 表示这条不存，
 * Compose 会保留进程内的值，重建后落回初始值。也就是说：
 * 了不起是「这篇超长正文重建后要重贴一次」，而不是「整个 App 的状态全丢」。
 */
class CappedStringSaver(private val maxChars: Int) : Saver<String, String> {
    override fun SaverScope.save(value: String): String? = value.takeIf { it.length <= maxChars }

    override fun restore(value: String): String = value
}

/**
 * 默认上限 24,000 字（UTF-16 装进 Parcel 约 48KB）。
 *
 * 挑这个数的依据：[MemoryFile.MAX_BYTES] 是 48KB，记忆文件正文的长度上界就在这儿；
 * 正常长度的技能说明、输入草稿都远在下面。四条满额也才 192KB，离
 * [SavedStateBudget.DEFAULT_LIMIT_BYTES] 还远。
 */
const val DEFAULT_SAVED_TEXT_MAX_CHARS = 24_000

/**
 * [rememberSaveable] 的文本版：超出 [maxChars] 就不存。
 *
 * 签名跟着 [rememberSaveable] 走——前面的 vararg 是输入键（换会话就重置），
 * 惯用法和原来一模一样，只是把 `mutableStateOf("")` 换成了它。
 */
@Composable
fun rememberSaveableText(
    vararg inputs: Any?,
    maxChars: Int = DEFAULT_SAVED_TEXT_MAX_CHARS,
    initial: String = "",
): MutableState<String> = rememberSaveable(
    *inputs,
    stateSaver = CappedStringSaver(maxChars),
) {
    mutableStateOf(initial)
}

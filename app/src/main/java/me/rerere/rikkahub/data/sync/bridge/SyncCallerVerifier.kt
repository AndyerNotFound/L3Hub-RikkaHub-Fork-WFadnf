package me.rerere.rikkahub.data.sync.bridge

import android.content.Context
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.Process
import android.util.Log
import java.security.MessageDigest

private const val TAG = "SyncCallerVerifier"

/**
 * 校验跨进程调用方到底是不是自家的构建。
 *
 * 只比包名不够：包名在设备上唯一，但**没装**的那个通道可以被第三方应用拿去当自己的
 * applicationId——装上之后它就是 `com.rikkahub.l3hub.wfadnf.debug`，包名检查完全通过，
 * 于是能导出整库（含 DataStore 里的明文 Key）或覆写数据。
 *
 * 所以包名之后还要过签名：正式版、Canary 与数据中心共用 Secrets 里的同一把 release key，
 * 直接 `checkSignatures` 即可；Nightly 用仓库里的 `keystore/l3hub-debug.jks`，签名不同，
 * 用证书指纹白名单兜底。改包名的空壳两个都过不了。
 */
internal object SyncCallerVerifier {
    /**
     * 仓库内 `keystore/l3hub-debug.jks`（alias `androiddebugkey`）的证书 SHA-256。
     *
     * 这份 keystore 是提交进仓库的固定调试密钥，指纹对所有人一致，不构成秘密；
     * 它的作用是让 Nightly 能在 release key 之外被单独认出来。换 keystore 时必须同步这里，
     * 否则 Nightly 与正式版之间的同步会直接失败（[isSignedByUs] 两个分支都不成立）。
     */
    private const val DEBUG_CERT_SHA256 =
        "AA:15:7D:3D:39:9C:FD:B3:CC:FF:B9:F7:EB:6B:9B:11:98:50:1D:35:03:14:0C:5D:D7:8C:FF:95:B9:4A:70:76"

    private val trustedCertDigests: Set<String> by lazy {
        setOf(normalizeFingerprint(DEBUG_CERT_SHA256))
    }

    /**
     * 调用方必须是自家构建。
     *
     * 顺序是「UID → 包名 → 签名」：UID 由 Binder 给出无法伪造，包名全设备唯一，
     * 签名才是真正拦住同名空壳的那一道。
     */
    fun requireTrusted(context: Context) {
        if (Binder.getCallingUid() == Process.myUid()) return

        val packages = callerPackages(context)
        // 同 UID 的包必须全部在允许列表里：只要有一个不在，说明这个 UID 下混进了别的东西
        if (packages.isEmpty() || packages.any { it !in SyncBridge.TRUSTED_CALLERS }) {
            throw SecurityException("Version sync is limited to L3Hub builds")
        }
        if (packages.any { !isSignedByUs(context, it) }) {
            Log.w(TAG, "Rejected caller with an untrusted signature: $packages")
            throw SecurityException("Version sync requires a trusted signature")
        }
    }

    private fun callerPackages(context: Context): List<String> =
        runCatching {
            context.packageManager.getPackagesForUid(Binder.getCallingUid())?.toList().orEmpty()
        }.getOrDefault(emptyList())

    /**
     * 同签名直接放行（正式版 / Canary / 数据中心），否则比对证书指纹（Nightly）。
     *
     * `checkSignatures` 从 API 26 就有，不必依赖 API 28 的 `hasSigningCertificate`；
     * 指纹一律自己算，两条路径的口径就能保持一致。
     */
    private fun isSignedByUs(context: Context, packageName: String): Boolean {
        val pm = context.packageManager
        val sameSignature = runCatching {
            pm.checkSignatures(context.packageName, packageName) == PackageManager.SIGNATURE_MATCH
        }.getOrDefault(false)
        if (sameSignature) return true

        val digests = signingCertDigests(context, packageName)
        if (digests.isEmpty()) {
            Log.w(TAG, "No signing certificate readable for $packageName")
            return false
        }
        return digests.any { it in trustedCertDigests }
    }

    /** 调用方全部签名证书的 SHA-256；取不到时返回空集合，调用方按不可信处理 */
    private fun signingCertDigests(context: Context, packageName: String): Set<String> {
        val signatures = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES,
                )
                info.signingInfo?.apkContentsSigners.orEmpty()
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
                    .signatures
                    .orEmpty()
            }
        }.onFailure { Log.w(TAG, "Cannot read signatures of $packageName", it) }
            .getOrDefault(emptyArray())

        return signatures.mapNotNullTo(LinkedHashSet()) { signature ->
            runCatching { sha256(signature.toByteArray()) }.getOrNull()
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            "%02X".format(it)
        }

    /** 统一成不带冒号的大写十六进制，避免配置写法与计算结果对不上 */
    internal fun normalizeFingerprint(fingerprint: String): String =
        fingerprint.replace(":", "").trim().uppercase()

    /** 给单测用：白名单里目前只有仓库内那份 debug 证书 */
    internal val trustedFingerprintsForTest: Set<String> get() = trustedCertDigests
}

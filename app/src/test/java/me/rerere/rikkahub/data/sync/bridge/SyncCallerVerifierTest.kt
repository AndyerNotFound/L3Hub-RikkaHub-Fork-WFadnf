package me.rerere.rikkahub.data.sync.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 指纹比对是这套鉴权里唯一能脱开 Android 跑的部分：`checkSignatures` 与
 * `getPackageInfo(GET_SIGNING_CERTIFICATES)` 都要真实 PackageManager。
 *
 * 这里钉住的是格式归一：`keytool -list -v` 输出的带冒号小写指纹，必须能和
 * `MessageDigest` 算出的无分隔十六进制对上，否则旧 Nightly 和本地 debug 无法迁移。
 */
class SyncCallerVerifierTest {
    @Test
    fun `keytool style fingerprints normalize to bare uppercase hex`() {
        val fromKeytool = "AA:15:7D:3D:39:9C:FD:B3:CC:FF:B9:F7:EB:6B:9B:11:98:50:1D:35:03:14:0C:5D:D7:8C:FF:95:B9:4A:70:76"
        val expected = "AA157D3D399CFDB3CCFFB9F7EB6B9B1198501D3503140C5DD78CFF95B94A7076"
        assertEquals(expected, SyncCallerVerifier.normalizeFingerprint(fromKeytool))
    }

    @Test
    fun `lowercase and stray whitespace still normalize`() {
        assertEquals(
            "AA157D3D399CFDB3CCFFB9F7EB6B9B1198501D3503140C5DD78CFF95B94A7076",
            SyncCallerVerifier.normalizeFingerprint(
                "  aa:15:7d:3d:39:9c:fd:b3:cc:ff:b9:f7:eb:6b:9b:11:98:50:1d:35:03:14:0c:5d:d7:8c:ff:95:b9:4a:70:76  ",
            ),
        )
    }

    @Test
    fun `the whitelist carries the repository debug certificate`() {
        val trusted = SyncCallerVerifier.trustedFingerprintsForTest
        assertEquals(1, trusted.size)
        // 仓库里的 keystore/l3hub-debug.jks 换成别的时候，这条会先失败，
        // 而不是等到旧 Nightly 同步不上才发现
        assertTrue(
            trusted.contains("AA157D3D399CFDB3CCFFB9F7EB6B9B1198501D3503140C5DD78CFF95B94A7076"),
        )
    }

    @Test
    fun `an unrelated certificate is not in the whitelist`() {
        val foreign = SyncCallerVerifier.normalizeFingerprint(
            "00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF",
        )
        assertFalse(SyncCallerVerifier.trustedFingerprintsForTest.contains(foreign))
    }
}

package me.rerere.rikkahub.data.ai.tools.local

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalToolOptionInitializationTest {
    @Test
    fun `initializing the default tool before the catalog does not leave a null entry`() {
        val optionType = LocalToolOption::class.java
        val optionName = optionType.name
        // Recreate cold startup regardless of which option other JVM tests have already used.
        val loader = object : ClassLoader(optionType.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                if (name != optionName && !name.startsWith("$optionName\$")) {
                    return super.loadClass(name, resolve)
                }
                return synchronized(getClassLoadingLock(name)) {
                    val type = findLoadedClass(name) ?: run {
                        val path = "${name.replace('.', '/')}.class"
                        val bytes = checkNotNull(parent.getResourceAsStream(path)) { "Missing $path" }
                            .use { it.readBytes() }
                        defineClass(name, bytes, 0, bytes.size)
                    }
                    if (resolve) resolveClass(type)
                    type
                }
            }
        }

        // Assistant's default localTools references TimeInfo before the chat opens the catalog.
        val timeInfo = Class.forName(LocalToolOption.TimeInfo::class.java.name, true, loader)
            .getField("INSTANCE").get(null)
        val option = Class.forName(optionName, true, loader)
        val companion = option.getField("Companion").get(null)
        val all = companion.javaClass.getMethod("getAll").invoke(companion) as List<*>

        assertFalse("The local tool catalog contains a null singleton", all.contains(null))
        assertTrue("The local tool catalog must retain TimeInfo", all.any { it === timeInfo })
    }
}

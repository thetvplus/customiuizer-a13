package tv.withaibuild.customiuizer.mods

import android.provider.Settings
import com.android.server.audio.AudioService
import java.net.URLClassLoader

/** Reload the two mutable fixtures per test. Share Android parameter types with the hooks. */
class ChildFirstClassLoader(parent: ClassLoader) : URLClassLoader(arrayOf(
    AudioService::class.java.protectionDomain!!.codeSource.location,
    Settings::class.java.protectionDomain!!.codeSource.location,
), parent) {
    @Synchronized override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (!name.startsWith("com.android.server.audio.AudioService") && !name.startsWith("android.provider.Settings")) {
            return super.loadClass(name, resolve)
        }
        val type = findLoadedClass(name) ?: findClass(name)
        if (resolve) resolveClass(type)
        return type
    }
}

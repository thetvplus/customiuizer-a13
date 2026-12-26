package tv.withaibuild.customiuizer.subs

import tv.withaibuild.customiuizer.utils.AppData
import tv.withaibuild.customiuizer.utils.ReflectionFatality
import tv.withaibuild.customiuizer.utils.SettingsDiagnostics

/** MIUI uses a different parameter order for the two per-user setters. */
internal class SecuritySelection(private val service: Any, private val privacy: Boolean) {
    private val read = service.javaClass.getDeclaredMethod(
        if (privacy) "isPrivacyApp" else "getApplicationAccessControlEnabledAsUser",
        String::class.java, Int::class.javaPrimitiveType
    ).apply { isAccessible = true }
    private val write = if (privacy) {
        service.javaClass.getDeclaredMethod("setPrivacyApp", String::class.java, Integer.TYPE, java.lang.Boolean.TYPE)
    } else {
        service.javaClass.getDeclaredMethod("setApplicationAccessControlEnabledForUser", String::class.java, java.lang.Boolean.TYPE, Integer.TYPE)
    }.apply { isAccessible = true }
    private var reported = false

    fun checked(app: AppData): Boolean? = try {
        read.invoke(service, app.pkgName, app.user) as Boolean
    } catch (error: Throwable) {
        ReflectionFatality.rethrowIfFatal(error)
        if (!reported) {
            reported = true
            SettingsDiagnostics.failure(if (privacy) "privacy.readChecked" else "applock.readChecked", error)
        }
        null
    }

    fun toggle(app: AppData): Boolean? {
        val current = checked(app) ?: return null
        if (privacy) write.invoke(service, app.pkgName, app.user, !current)
        else write.invoke(service, app.pkgName, !current, app.user)
        return checked(app)
    }
}

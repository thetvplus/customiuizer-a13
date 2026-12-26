package tv.withaibuild.customiuizer.mods.utils

import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.CustomMethodUnhooker
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import java.lang.reflect.Method

/** Resolve all host members first. Register the callback that activates the feature last. */
internal fun installHookGroup(hooks: List<Pair<Method, MethodHook>>) {
    val installed = ArrayList<CustomMethodUnhooker>(hooks.size)
    try {
        for ((method, callback) in hooks) {
            installed.add(ModuleHelper.hookMethod(method, callback) ?: error("Cannot install $method"))
        }
    } catch (failure: Throwable) {
        RuntimeFatality.throwIfFatal(failure)
        for (index in installed.indices.reversed()) ModuleHelper.guarded { installed[index].unhook() }
        throw failure
    }
}

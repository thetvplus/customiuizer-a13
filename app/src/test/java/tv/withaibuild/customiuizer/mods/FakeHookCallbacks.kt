package tv.withaibuild.customiuizer.mods

import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.Callback

internal fun fakeBeforeCallback(thisObject: Any?, args: List<Any?> = emptyList()) =
    Callback(FakeChain(null, thisObject, args, null, null))

internal fun fakeAfterCallback(thisObject: Any?, args: List<Any?> = emptyList(), result: Any? = null) =
    fakeBeforeCallback(thisObject, args).apply { this.result = result }

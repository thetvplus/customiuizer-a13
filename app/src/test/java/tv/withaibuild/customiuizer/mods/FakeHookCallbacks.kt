package tv.withaibuild.customiuizer.mods

import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback

internal fun fakeBeforeCallback(thisObject: Any?, args: List<Any?> = emptyList()) =
    BeforeHookCallback(FakeChain(null, thisObject, args, null, null))

internal fun fakeAfterCallback(thisObject: Any?, args: List<Any?> = emptyList(), result: Any? = null) =
    AfterHookCallback(fakeBeforeCallback(thisObject, args), result, null)

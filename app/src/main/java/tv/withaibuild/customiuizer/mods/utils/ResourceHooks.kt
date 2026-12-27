package tv.withaibuild.customiuizer.mods.utils

import android.content.res.Resources
import android.util.SparseArray
import android.util.SparseIntArray
import androidx.core.util.isEmpty
import androidx.core.util.size
import io.github.libxposed.api.XposedInterface.Chain
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook

class ResourceHooks {
    private enum class InstallState { UNINSTALLED, INSTALLING, INSTALLED, PARTIAL_FAILED }
    private enum class ReplacementType { ID, DENSITY, OBJECT, STRING }
    private class Replacement(val type: ReplacementType, val value: Any?)

    // SystemUI and its plugin can assign the same numeric ID to unrelated resources.
    private class Resolved(res: Resources, val entry: Replacement) : WeakReference<Resources>(res)

    internal fun interface StringTransform {
        fun apply(original: String): String
    }

    private enum class Getter(val method: String) {
        INTEGER("getInteger"), LAYOUT("getLayout"), FRACTION("getFraction"), BOOLEAN("getBoolean"),
        DIMENSION("getDimension"), OFFSET("getDimensionPixelOffset"), SIZE("getDimensionPixelSize"),
        TEXT("getText"), STRING("getString"), DRAWABLE("getDrawableForDensity"),
        INT_ARRAY("getIntArray"), STRING_ARRAY("getStringArray"), TEXT_ARRAY("getTextArray"),
        ANIMATION("getAnimation")
    }

    private val installState = AtomicReference(InstallState.UNINSTALLED)
    private var installedMask = 0
    @Volatile private var fakes = SparseIntArray()
    private val unresolved = ConcurrentHashMap<String, Replacement>()
    private val active = AtomicReference(SparseArray<Resolved>())

    private fun interceptResource(getter: Getter, chain: Chain): Any? {
        val ids = fakes
        if (ids.isEmpty() && unresolved.isEmpty()) return chain.proceed()
        val id = chain.getArg(0) as Int
        val fake = ids[id]
        if (fake != 0) moduleValue(getter, fake, chain)?.let { return it }
        if (unresolved.isEmpty()) return chain.proceed()
        val res = chain.thisObject as? Resources ?: return chain.proceed()
        val current = active.get()
        val cached = current[id]
        val entry = if (cached?.get() === res) cached.entry else resolve(res, id, current) ?: return chain.proceed()
        val value = when (entry.type) {
            ReplacementType.OBJECT -> entry.value
            ReplacementType.STRING -> {
                val original = chain.proceed()
                if (original !is String) return original
                return try {
                    (entry.value as StringTransform).apply(original)
                } catch (t: Throwable) {
                    logNonFatal(t)
                    original
                }
            }
            ReplacementType.DENSITY -> try {
                (entry.value as Float) * res.displayMetrics.density
            } catch (t: Throwable) {
                logNonFatal(t)
                null
            }
            ReplacementType.ID -> moduleValue(getter, entry.value as Int, chain)
        } ?: return chain.proceed()
        return if (value is Float && (getter == Getter.OFFSET || getter == Getter.SIZE)) value.toInt() else value
    }

    private fun resolve(res: Resources, id: Int, current: SparseArray<Resolved>): Replacement? {
        val entry = try {
            val pkg = res.getResourcePackageName(id)
            val type = res.getResourceTypeName(id)
            val name = res.getResourceEntryName(id)
            unresolved["$pkg:$type/$name"] ?: unresolved["*:$type/$name"] ?: return null
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            return null
        }
        val copy = current.clone()
        if (copy.size >= MAX_ACTIVE && copy[id] == null) copy.removeAt(0)
        copy.put(id, Resolved(res, entry))
        // A replacement registered during lookup invalidates this cache generation.
        active.compareAndSet(current, copy)
        return entry
    }

    private fun moduleValue(getter: Getter, id: Int, chain: Chain): Any? {
        if (id == 0) return null
        return try {
            val context = ModuleHelper.findContext() ?: return null
            val res = ModuleHelper.getModuleRes(context)
            when (getter) {
                Getter.INTEGER -> res.getInteger(id)
                Getter.LAYOUT -> res.getLayout(id)
                Getter.FRACTION -> res.getFraction(id, chain.getArg(1) as Int, chain.getArg(2) as Int)
                Getter.BOOLEAN -> res.getBoolean(id)
                Getter.DIMENSION -> res.getDimension(id)
                Getter.OFFSET -> res.getDimensionPixelOffset(id)
                Getter.SIZE -> res.getDimensionPixelSize(id)
                Getter.TEXT -> res.getText(id)
                Getter.STRING -> res.getString(id)
                Getter.DRAWABLE -> res.getDrawableForDensity(id, chain.getArg(1) as Int, chain.getArg(2) as Resources.Theme?)
                Getter.INT_ARRAY -> res.getIntArray(id)
                Getter.STRING_ARRAY -> res.getStringArray(id)
                Getter.TEXT_ARRAY -> res.getTextArray(id)
                Getter.ANIMATION -> res.getAnimation(id)
            }
        } catch (t: Throwable) {
            logNonFatal(t)
            null
        }
    }

    private fun applyHooks() {
        while (true) {
            val current = installState.get()
            if (current == InstallState.INSTALLED || current == InstallState.INSTALLING) return
            if (installState.compareAndSet(current, InstallState.INSTALLING)) break
        }
        // Only the installer writes this mask. Retry just the failed getters next time.
        try {
            val owner = Resources::class.java
            val int = Integer.TYPE
            for (getter in Getter.entries) {
                val bit = 1 shl getter.ordinal
                if (installedMask and bit != 0) continue
                try {
                    val hook = object : MethodHook() {
                        override fun intercept(chain: Chain) = interceptResource(getter, chain)
                    }
                    val installed = when (getter) {
                        Getter.FRACTION -> ModuleHelper.findAndHookMethod(owner, getter.method, int, int, int, hook)
                        Getter.DRAWABLE -> ModuleHelper.findAndHookMethod(owner, getter.method, int, int, Resources.Theme::class.java, hook)
                        else -> ModuleHelper.findAndHookMethod(owner, getter.method, int, hook)
                    }
                    if (installed != null) installedMask = installedMask or bit
                } catch (t: Throwable) {
                    logNonFatal(t)
                }
            }
        } finally {
            val complete = installedMask == (1 shl Getter.entries.size) - 1
            installState.set(if (complete) InstallState.INSTALLED else InstallState.PARTIAL_FAILED)
        }
    }

    fun addResource(resName: String, resId: Int): Int {
        return try {
            applyHooks()
            val id = getFakeResId(resName)
            synchronized(this) {
                if (fakes[id] != resId) fakes = fakes.clone().apply { put(id, resId) }
            }
            id
        } catch (t: Throwable) {
            logNonFatal(t)
            0
        }
    }

    fun setResReplacement(pkg: String, type: String, name: String, replacementResId: Int) =
        replace(pkg, type, name, ReplacementType.ID, replacementResId)

    fun setDensityReplacement(pkg: String, type: String, name: String, replacementResValue: Float) =
        replace(pkg, type, name, ReplacementType.DENSITY, replacementResValue)

    fun setObjectReplacement(pkg: String, type: String, name: String, replacementResValue: Any?) =
        replace(pkg, type, name, ReplacementType.OBJECT, replacementResValue)

    internal fun transformString(pkg: String, name: String, transform: StringTransform) =
        replace(pkg, "string", name, ReplacementType.STRING, transform)

    private fun replace(pkg: String, type: String, name: String, kind: ReplacementType, value: Any?) {
        try {
            applyHooks()
            unresolved["$pkg:$type/$name"] = Replacement(kind, value)
            active.set(SparseArray())
        } catch (t: Throwable) {
            logNonFatal(t)
        }
    }

    companion object {
        private const val MAX_ACTIVE = 256

        @JvmStatic
        fun getFakeResId(resourceName: String) = 0x7e00f000 or (resourceName.hashCode() and 0x00ffffff)

        @JvmStatic
        private fun logNonFatal(t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            try {
                XposedHelpers.log(t)
            } catch (ex: Throwable) {
                RuntimeFatality.throwIfFatal(ex)
            }
        }
    }
}

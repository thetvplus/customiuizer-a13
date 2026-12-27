package tv.withaibuild.customiuizer.mods.utils

import android.app.Application
import android.content.res.FakeResources
import android.content.res.Resources
import android.util.SparseArray
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.mods.FakeChain
import tv.withaibuild.customiuizer.mods.invokeRecordedRomHook
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.runConcurrently
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ResourceHooksTest {
    private val hooks = ResourceHooks()
    private val resources = Resources.getSystem()
    private val getters = listOf(
        "getInteger", "getLayout", "getBoolean", "getDimension", "getDimensionPixelOffset",
        "getDimensionPixelSize", "getText", "getString", "getIntArray", "getStringArray",
        "getTextArray", "getAnimation"
    ).map { Resources::class.java.getMethod(it, Integer.TYPE) } + listOf(
        Resources::class.java.getMethod("getFraction", Integer.TYPE, Integer.TYPE, Integer.TYPE),
        Resources::class.java.getMethod("getDrawableForDensity", Integer.TYPE, Integer.TYPE, Resources.Theme::class.java)
    )

    @Before fun setUp() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
    }

    @After fun tearDown() {
        XposedHelpers.moduleInst = null
        FakeXposedInterface.reset()
    }

    private fun assertInstalledOnce(except: String? = null) {
        val expected = getters.filterNot { it.name == except }
        val actual = FakeXposedInterface.recordedHooks.map { it.executable }
        assertEquals(expected.toSet(), actual.toSet())
        assertEquals("duplicate hooks", expected.size, actual.size)
    }

    @Test fun fakeIdsAreStableAndDifferentNamesStayDistinct() {
        val id = hooks.addResource("foo", 123)
        assertEquals(ResourceHooks.getFakeResId("foo"), id)
        assertEquals(id, hooks.addResource("foo", 456))
        assertNotEquals(id, hooks.addResource("bar", 123))
        assertInstalledOnce()
    }

    @Test fun concurrentlyAddedResourceIdsResolveToTheirOwnValues() {
        val ids = listOf(android.R.string.ok, android.R.string.cancel, android.R.string.copy, android.R.string.paste)
        val previous = modulePackageContext
        modulePackageContext = RuntimeEnvironment.getApplication()
        try {
            val names = List(32) { "label$it" }
            runConcurrently(4) { worker ->
                for (index in names.indices step 4) {
                    assertNotEquals(0, hooks.addResource(names[index + worker], ids[worker]))
                }
            }
            for ((index, name) in names.withIndex()) {
                val fakeId = ResourceHooks.getFakeResId(name)
                assertEquals(name, resources.getString(ids[index % 4]),
                    invokeRecordedRomHook(resources, "getString", listOf(fakeId)) { null })
            }
        } finally {
            modulePackageContext = previous
        }
    }

    @Test fun nextReplacementRetriesOnlyTheFailedGetter() {
        FakeXposedInterface.failHook("getString")
        hooks.setObjectReplacement("pkg", "string", "label", "one")
        assertInstalledOnce(except = "getString")
        FakeXposedInterface.hookFailure = null
        hooks.setObjectReplacement("pkg", "string", "label", "two")
        assertInstalledOnce()
    }

    @Test fun fatalInstallFailureEscapesAndReleasesTheInstaller() {
        val failure = OutOfMemoryError("synthetic installation failure")
        FakeXposedInterface.failHook("getDimension", RuntimeException(failure))
        assertSame(failure, assertThrows(OutOfMemoryError::class.java) {
            hooks.setDensityReplacement("pkg", "dimen", "size", 4f)
        })
        FakeXposedInterface.hookFailure = null
        hooks.setDensityReplacement("pkg", "dimen", "size", 5f)
        assertInstalledOnce()
    }

    @Test fun concurrentRegistrationsInstallEachExactOverloadOnce() {
        runConcurrently(4) { index ->
            hooks.setObjectReplacement("pkg", "string", "label$index", index)
        }
        assertInstalledOnce()
    }

    @Test fun replacingACachedStringTakesEffectAndZeroIdRestoresTheOriginal() {
        val id = android.R.string.ok
        val name = resources.getResourceEntryName(id)
        val original = resources.getString(id)
        fun read() = invokeRecordedRomHook(resources, "getString", listOf(id))
        hooks.setObjectReplacement("android", "string", name, "one")
        assertEquals("one", read())
        hooks.setObjectReplacement("android", "string", name, "two")
        assertEquals("two", read())
        hooks.setResReplacement("android", "string", name, 0)
        assertEquals(original, read())
    }

    @Test fun cacheMissCannotPublishAnOldValueAfterAReplacement() {
        val id = android.R.string.ok
        val name = resources.getResourceEntryName(id)
        hooks.setObjectReplacement("android", "string", name, "old")

        // Invalidate just after the reader resolved "old" and before it publishes its copy.
        val field = ResourceHooks::class.java.getDeclaredField("active").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val cache = field.get(hooks) as AtomicReference<SparseArray<Any>>
        cache.set(object : SparseArray<Any>() {
            override fun clone(): SparseArray<Any> {
                hooks.setObjectReplacement("android", "string", name, "new")
                return SparseArray()
            }
        })
        invokeRecordedRomHook(resources, "getString", listOf(id))
        assertEquals("new", invokeRecordedRomHook(resources, "getString", listOf(id)))
    }

    @Test fun pluginWidthNeverReplacesAnUnrelatedSystemUiDimensionWithTheSameId() {
        val id = 0x7f0701e5
        fun table(pkg: String, name: String) = object : FakeResources() {
            override fun getResourcePackageName(id: Int) = pkg
            override fun getResourceTypeName(id: Int) = "dimen"
            override fun getResourceEntryName(id: Int) = name
        }
        val plugin = table("miui.systemui.plugin", "miui_volume_content_width_expanded")
        val system = table("com.android.systemui", "conversation_single_line_face_pile_avatar_size")
        hooks.setDensityReplacement("miui.systemui.plugin", "dimen", "miui_volume_content_width_expanded", 260f)
        val getter = FakeXposedInterface.findHook(Resources::class.java.name, "getDimension")!!
        fun dimension(res: Resources) = getter.hook.intercept(FakeChain(getter.executable, res, listOf(id), 32f, null))
        assertEquals(260f * plugin.displayMetrics.density, dimension(plugin))
        assertEquals(32f, dimension(system))
        hooks.setObjectReplacement("com.android.systemui", "dimen", "conversation_single_line_face_pile_avatar_size", 44f)
        repeat(2) {
            assertEquals(44f, dimension(system))
            assertEquals(260f * plugin.displayMetrics.density, dimension(plugin))
        }
    }

    @Test fun replacingACachedDimensionKeepsTheNativeReturnTypes() {
        val id = android.R.dimen.app_icon_size
        val name = resources.getResourceEntryName(id)
        for (dp in listOf(5.5f, 8.5f)) {
            hooks.setDensityReplacement("android", "dimen", name, dp)
            val px = resources.displayMetrics.density * dp
            assertEquals(px, invokeRecordedRomHook(resources, "getDimension", listOf(id)))
            assertEquals(px.toInt(), invokeRecordedRomHook(resources, "getDimensionPixelSize", listOf(id)))
            assertEquals(px.toInt(), invokeRecordedRomHook(resources, "getDimensionPixelOffset", listOf(id)))
        }
    }
}

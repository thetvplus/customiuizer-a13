package tv.withaibuild.customiuizer

import android.content.ContentProvider
import tv.withaibuild.customiuizer.subs.ShortcutSelector
import org.junit.Assert.*
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [33], application = android.app.Application::class)
class B1_2_MigrationInteropTest {

    @Test
    fun `PrefsProvider is a ContentProvider with public static AUTHORITY`() {
        val clazz = PrefsProvider::class.java
        assertTrue(ContentProvider::class.java.isAssignableFrom(clazz))

        val authorityField = clazz.getField("AUTHORITY")
        assertTrue(java.lang.reflect.Modifier.isPublic(authorityField.modifiers))
        assertTrue(java.lang.reflect.Modifier.isStatic(authorityField.modifiers))
        assertTrue(java.lang.reflect.Modifier.isFinal(authorityField.modifiers))

        val authority = authorityField.get(null) as String
        assertEquals(BuildConfig.APPLICATION_ID + ".provider.sharedprefs", authority)

        val constructor = clazz.getDeclaredConstructor()
        assertTrue(java.lang.reflect.Modifier.isPublic(constructor.modifiers))
    }

    @Test
    fun `ShortcutSelector can be constructed and extends SubFragmentWithSearch`() {
        val clazz = ShortcutSelector::class.java
        assertTrue(SubFragmentWithSearch::class.java.isAssignableFrom(clazz))

        val constructor = clazz.getDeclaredConstructor()
        assertTrue(java.lang.reflect.Modifier.isPublic(constructor.modifiers))
        val instance = constructor.newInstance()
        assertNotNull(instance)

        val onActivityResult = clazz.getDeclaredMethod(
            "onActivityResult",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            android.content.Intent::class.java
        )
        assertNotNull(onActivityResult)
    }
}

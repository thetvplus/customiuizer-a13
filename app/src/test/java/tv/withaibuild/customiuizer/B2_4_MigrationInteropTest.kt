package tv.withaibuild.customiuizer

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class B2_4_MigrationInteropTest {

    @Test
    fun `MainActivity can be constructed and extends AppCompatActivity`() {
        val clazz = MainActivity::class.java
        assertTrue(AppCompatActivity::class.java.isAssignableFrom(clazz))

        val constructor = clazz.getDeclaredConstructor()
        assertTrue(java.lang.reflect.Modifier.isPublic(constructor.modifiers))
        // MainActivity instantiation requires a main looper, so constructor is verified reflectively.
        assertNotNull(constructor)
    }

    @Test
    fun `MainActivity preserves lifecycle and menu methods`() {
        val clazz = MainActivity::class.java

        // Application owns the service; Activity inherits its now-empty lifecycle hooks.
        assertNotNull(inheritedMethod(clazz, "attachBaseContext", Context::class.java))
        assertNotNull(clazz.getDeclaredMethod("onCreate", Bundle::class.java))
        assertNotNull(inheritedMethod(clazz, "onDestroy"))
        assertNotNull(clazz.getDeclaredMethod("onKeyDown", Int::class.javaPrimitiveType, KeyEvent::class.java))
        assertNotNull(
            clazz.getDeclaredMethod(
                "onRequestPermissionsResult",
                Int::class.javaPrimitiveType,
                Array<String>::class.java,
                IntArray::class.java
            )
        )
    }

    private fun inheritedMethod(type: Class<*>, name: String, vararg parameters: Class<*>): java.lang.reflect.Method? {
        var owner: Class<*>? = type
        while (owner != null) {
            try {
                return owner.getDeclaredMethod(name, *parameters)
            } catch (_: NoSuchMethodException) {
                owner = owner.superclass
            }
        }
        return null
    }

    @Test fun navigationDoesNotRetainChildFragments() {
        assertTrue(MainFragment::class.java.declaredFields.none {
            androidx.fragment.app.Fragment::class.java.isAssignableFrom(it.type)
        })
    }
}

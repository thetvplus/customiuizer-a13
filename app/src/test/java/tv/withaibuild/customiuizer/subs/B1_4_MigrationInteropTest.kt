package tv.withaibuild.customiuizer.subs

import android.content.Intent
import tv.withaibuild.customiuizer.SubFragment
import org.junit.Assert.*
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [33], application = android.app.Application::class)
class B1_4_MigrationInteropTest {

    @Test
    fun `System can be constructed and extends SubFragment`() {
        val clazz = System::class.java
        assertTrue(SubFragment::class.java.isAssignableFrom(clazz))

        val constructor = clazz.getDeclaredConstructor()
        assertTrue(java.lang.reflect.Modifier.isPublic(constructor.modifiers))
        assertNotNull(constructor.newInstance())
    }

    @Test
    fun `System preserves lifecycle methods`() {
        val clazz = System::class.java

        val onCreatePreferences = clazz.getDeclaredMethod(
            "onCreatePreferences",
            android.os.Bundle::class.java,
            String::class.java
        )
        assertNotNull(onCreatePreferences)

        val onCreate = clazz.getDeclaredMethod(
            "onCreate",
            android.os.Bundle::class.java
        )
        assertNotNull(onCreate)

        val onViewCreated = clazz.getDeclaredMethod(
            "onViewCreated", android.view.View::class.java,
            android.os.Bundle::class.java
        )
        assertNotNull(onViewCreated)

        val onActivityResult = clazz.getDeclaredMethod(
            "onActivityResult",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Intent::class.java
        )
        assertNotNull(onActivityResult)

        val checkUSBPermission = clazz.getDeclaredMethod("checkUSBPermission")
        assertNotNull(checkUSBPermission)

        val checkAnimationPermission = clazz.getDeclaredMethod("checkAnimationPermission")
        assertNotNull(checkAnimationPermission)
    }
}

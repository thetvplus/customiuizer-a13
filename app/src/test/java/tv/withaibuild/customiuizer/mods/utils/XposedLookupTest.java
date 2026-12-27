package tv.withaibuild.customiuizer.mods.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class XposedLookupTest {
    static class Parent {
        private void update(CharSequence value) {}
    }

    static class View extends Parent {
        View(int value) {}
        void update(Object value) {}
        void update(int value) {}
    }

    @Test
    public void exactSuperclassMatchPrecedesAssignableOverload() throws Exception {
        assertEquals(Parent.class.getDeclaredMethod("update", CharSequence.class),
                XposedHelpers.findMethodBestMatch(View.class, "update", CharSequence.class));
        assertEquals(View.class.getDeclaredMethod("update", Object.class),
                XposedHelpers.findMethodBestMatch(View.class, "update", String.class));
    }

    @Test
    public void cachedBoxingDoesNotTurnIntoAnExactMatch() {
        var constructor = XposedHelpers.findConstructorBestMatch(View.class, Integer.class);
        assertSame(int.class, constructor.getParameterTypes()[0]);
        assertThrows(NoSuchMethodError.class, () -> XposedHelpers.findConstructorExact(View.class, Integer.class));
        assertSame(constructor, XposedHelpers.findConstructorBestMatch(View.class, Integer.class));

        var method = XposedHelpers.findMethodBestMatch(View.class, "update", Integer.class);
        assertSame(int.class, method.getParameterTypes()[0]);
        assertThrows(NoSuchMethodError.class, () -> XposedHelpers.findMethodExact(View.class, "update", Integer.class));
        assertSame(method, XposedHelpers.findMethodBestMatch(View.class, "update", Integer.class));
    }
}

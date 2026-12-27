package tv.withaibuild.customiuizer.mods.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;

import org.junit.Test;

import tv.withaibuild.customiuizer.mods.FakeChain;

public class HookerClassHelperTest {
    private static final Method EXECUTABLE;

    static {
        try {
            EXECUTABLE = HookerClassHelperTest.class.getDeclaredMethod("target");
        } catch (NoSuchMethodException e) {
            throw new AssertionError(e);
        }
    }

    private static void target() {}

    private static FakeChain host(Throwable failure) {
        return new FakeChain(EXECUTABLE, null, Collections.emptyList(), "host-result", failure);
    }

    @Test
    public void inheritedAfterSeesTheSameInvocationAndCanRecoverSkippedFailure() throws Throwable {
        FakeChain chain = host(null);
        Throwable failure = new IllegalArgumentException("skip");
        class Recover extends HookerClassHelper.MethodHook {
            Object invocation;
            boolean recovered;

            @Override protected void after(HookerClassHelper.AfterHookCallback callback) {
                recovered = invocation == callback && callback.isSkipped() && callback.getThrowable() == failure;
                callback.setResult("recovered");
            }
        }
        Recover hook = new Recover() {
            @Override protected void before(HookerClassHelper.BeforeHookCallback callback) {
                invocation = callback;
                callback.throwAndSkip(failure);
            }
        };
        assertEquals("recovered", hook.intercept(chain));
        assertTrue(hook.recovered);
        assertEquals(0, chain.proceedCount);
    }

    @Test
    public void ordinaryBeforeFailureIsIsolated() throws Throwable {
        FakeChain chain = host(null);
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void before(HookerClassHelper.BeforeHookCallback callback) {
                throw new IllegalStateException("before");
            }
        };

        assertEquals("host-result", hook.intercept(chain));
        assertEquals(1, chain.proceedCount);
    }

    @Test
    public void beforeOutOfMemoryIsRethrownBeforeProceed() {
        FakeChain chain = host(null);
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void before(HookerClassHelper.BeforeHookCallback callback) {
                throw new OutOfMemoryError("before oom");
            }
        };

        assertThrows(OutOfMemoryError.class, () -> hook.intercept(chain));
        assertEquals(0, chain.proceedCount);
    }

    @Test
    public void wrappedBeforeOutOfMemoryIsUnwrappedBeforeProceed() {
        FakeChain chain = host(null);
        OutOfMemoryError failure = new OutOfMemoryError("wrapped before oom");
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void before(HookerClassHelper.BeforeHookCallback callback)
                throws Throwable {
                throw new InvocationTargetException(failure);
            }
        };

        OutOfMemoryError thrown = assertThrows(OutOfMemoryError.class, () -> hook.intercept(chain));
        assertSame(failure, thrown);
        assertEquals(0, chain.proceedCount);
    }

    @Test
    public void beforeThreadDeathIsRethrownBeforeProceed() {
        FakeChain chain = host(null);
        ThreadDeath failure = new ThreadDeath();
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void before(HookerClassHelper.BeforeHookCallback callback) {
                throw failure;
            }
        };

        ThreadDeath thrown = assertThrows(ThreadDeath.class, () -> hook.intercept(chain));
        assertSame(failure, thrown);
        assertEquals(0, chain.proceedCount);
    }

    @Test
    public void wrappedBeforeThreadDeathIsUnwrappedBeforeProceed() {
        FakeChain chain = host(null);
        ThreadDeath failure = new ThreadDeath();
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void before(HookerClassHelper.BeforeHookCallback callback)
                throws Throwable {
                throw new InvocationTargetException(failure);
            }
        };

        ThreadDeath thrown = assertThrows(ThreadDeath.class, () -> hook.intercept(chain));
        assertSame(failure, thrown);
        assertEquals(0, chain.proceedCount);
    }

    @Test
    public void beforeInternalErrorIsRethrownBeforeProceed() {
        FakeChain chain = host(null);
        InternalError failure = new InternalError("before internal");
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void before(HookerClassHelper.BeforeHookCallback callback) {
                throw failure;
            }
        };

        InternalError thrown = assertThrows(InternalError.class, () -> hook.intercept(chain));
        assertSame(failure, thrown);
        assertEquals(0, chain.proceedCount);
    }

    @Test
    public void wrappedBeforeInternalErrorIsUnwrappedBeforeProceed() {
        FakeChain chain = host(null);
        InternalError failure = new InternalError("wrapped before internal");
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void before(HookerClassHelper.BeforeHookCallback callback)
                throws Throwable {
                throw new InvocationTargetException(failure);
            }
        };

        InternalError thrown = assertThrows(InternalError.class, () -> hook.intercept(chain));
        assertSame(failure, thrown);
        assertEquals(0, chain.proceedCount);
    }

    @Test
    public void wrappedOrdinaryBeforeFailureRemainsIsolated() throws Throwable {
        FakeChain chain = host(null);
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void before(HookerClassHelper.BeforeHookCallback callback)
                throws Throwable {
                throw new InvocationTargetException(new IllegalStateException("ordinary"));
            }
        };

        assertEquals("host-result", hook.intercept(chain));
        assertEquals(1, chain.proceedCount);
    }

    @Test
    public void assertionErrorBeforeRemainsIsolated() throws Throwable {
        FakeChain chain = host(null);
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void before(HookerClassHelper.BeforeHookCallback callback) {
                throw new AssertionError("before assertion");
            }
        };

        assertEquals("host-result", hook.intercept(chain));
        assertEquals(1, chain.proceedCount);
    }

    @Test
    public void ordinaryAfterFailureKeepsHostResult() throws Throwable {
        FakeChain chain = host(null);
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void after(HookerClassHelper.AfterHookCallback callback) {
                throw new IllegalStateException("after");
            }
        };

        assertEquals("host-result", hook.intercept(chain));
        assertEquals(1, chain.proceedCount);
    }

    @Test
    public void afterOutOfMemoryIsRethrown() {
        FakeChain chain = host(null);
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void after(HookerClassHelper.AfterHookCallback callback) {
                throw new OutOfMemoryError("after oom");
            }
        };

        assertThrows(OutOfMemoryError.class, () -> hook.intercept(chain));
        assertEquals(1, chain.proceedCount);
    }

    @Test
    public void afterThreadDeathIsRethrown() {
        FakeChain chain = host(null);
        ThreadDeath failure = new ThreadDeath();
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void after(HookerClassHelper.AfterHookCallback callback) {
                throw failure;
            }
        };

        ThreadDeath thrown = assertThrows(ThreadDeath.class, () -> hook.intercept(chain));
        assertSame(failure, thrown);
        assertEquals(1, chain.proceedCount);
    }

    @Test
    public void wrappedAfterThreadDeathIsRethrown() {
        FakeChain chain = host(null);
        ThreadDeath failure = new ThreadDeath();
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void after(HookerClassHelper.AfterHookCallback callback)
                throws Throwable {
                throw new InvocationTargetException(failure);
            }
        };

        ThreadDeath thrown = assertThrows(ThreadDeath.class, () -> hook.intercept(chain));
        assertSame(failure, thrown);
        assertEquals(1, chain.proceedCount);
    }

    @Test
    public void afterInternalErrorIsRethrown() {
        FakeChain chain = host(null);
        InternalError failure = new InternalError("after internal");
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void after(HookerClassHelper.AfterHookCallback callback) {
                throw failure;
            }
        };

        InternalError thrown = assertThrows(InternalError.class, () -> hook.intercept(chain));
        assertSame(failure, thrown);
        assertEquals(1, chain.proceedCount);
    }

    @Test
    public void wrappedAfterInternalErrorIsRethrown() {
        FakeChain chain = host(null);
        InternalError failure = new InternalError("wrapped after internal");
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void after(HookerClassHelper.AfterHookCallback callback)
                throws Throwable {
                throw new InvocationTargetException(failure);
            }
        };

        InternalError thrown = assertThrows(InternalError.class, () -> hook.intercept(chain));
        assertSame(failure, thrown);
        assertEquals(1, chain.proceedCount);
    }

    @Test
    public void hostOutOfMemorySkipsAfterAndIsRethrown() {
        FakeChain chain = host(new OutOfMemoryError("host oom"));
        final boolean[] afterCalled = {false};
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void after(HookerClassHelper.AfterHookCallback callback) {
                afterCalled[0] = true;
                callback.setResult("masked");
            }
        };

        assertThrows(OutOfMemoryError.class, () -> hook.intercept(chain));
        assertEquals(1, chain.proceedCount);
        assertFalse(afterCalled[0]);
    }

    @Test
    public void hostThreadDeathSkipsAfterAndIsRethrown() {
        ThreadDeath failure = new ThreadDeath();
        FakeChain chain = host(failure);
        final boolean[] afterCalled = {false};
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void after(HookerClassHelper.AfterHookCallback callback) {
                afterCalled[0] = true;
                callback.setResult("masked");
            }
        };

        ThreadDeath thrown = assertThrows(ThreadDeath.class, () -> hook.intercept(chain));
        assertSame(failure, thrown);
        assertEquals(1, chain.proceedCount);
        assertFalse(afterCalled[0]);
    }

    @Test
    public void wrappedHostThreadDeathSkipsAfterAndIsRethrown() {
        ThreadDeath failure = new ThreadDeath();
        FakeChain chain = host(new InvocationTargetException(failure));
        final boolean[] afterCalled = {false};
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void after(HookerClassHelper.AfterHookCallback callback) {
                afterCalled[0] = true;
                callback.setResult("masked");
            }
        };

        ThreadDeath thrown = assertThrows(ThreadDeath.class, () -> hook.intercept(chain));
        assertSame(failure, thrown);
        assertEquals(1, chain.proceedCount);
        assertFalse(afterCalled[0]);
    }

    @Test
    public void hostInternalErrorSkipsAfterAndIsRethrown() {
        InternalError failure = new InternalError("host internal");
        FakeChain chain = host(failure);
        final boolean[] afterCalled = {false};
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void after(HookerClassHelper.AfterHookCallback callback) {
                afterCalled[0] = true;
                callback.setResult("masked");
            }
        };

        InternalError thrown = assertThrows(InternalError.class, () -> hook.intercept(chain));
        assertSame(failure, thrown);
        assertEquals(1, chain.proceedCount);
        assertFalse(afterCalled[0]);
    }

    @Test
    public void wrappedHostInternalErrorSkipsAfterAndIsRethrown() {
        InternalError failure = new InternalError("wrapped host internal");
        FakeChain chain = host(new InvocationTargetException(failure));
        final boolean[] afterCalled = {false};
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void after(HookerClassHelper.AfterHookCallback callback) {
                afterCalled[0] = true;
                callback.setResult("masked");
            }
        };

        InternalError thrown = assertThrows(InternalError.class, () -> hook.intercept(chain));
        assertSame(failure, thrown);
        assertEquals(1, chain.proceedCount);
        assertFalse(afterCalled[0]);
    }

    @Test
    public void ordinaryHostThrowableStillRunsAfter() throws Throwable {
        FakeChain chain = host(new IllegalStateException("host ordinary"));
        final boolean[] afterCalled = {false};
        HookerClassHelper.MethodHook hook = new HookerClassHelper.MethodHook() {
            @Override protected void after(HookerClassHelper.AfterHookCallback callback) {
                afterCalled[0] = true;
                callback.setResult("replaced");
            }
        };

        assertEquals("replaced", hook.intercept(chain));
        assertEquals(1, chain.proceedCount);
        assertTrue(afterCalled[0]);
    }
}

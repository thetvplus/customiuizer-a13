package tv.withaibuild.customiuizer.mods;

import java.lang.reflect.Executable;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import io.github.libxposed.api.XposedInterface;

public class FakeChain implements XposedInterface.Chain {

    private final Executable executable;
    private final Object thisObject;
    private final List<Object> args;
    private final Object result;
    private final Throwable failure;

    public int proceedCount;
    public Object[] proceedArgs = null;

    public FakeChain(Executable executable, Object thisObject, List<Object> args, Object result, Throwable failure) {
        this.executable = executable != null ? executable : FakeChain.class.getDeclaredConstructors()[0];
        this.thisObject = thisObject;
        this.args = args != null ? args : Collections.emptyList();
        this.result = result;
        this.failure = failure;
    }

    @Override
    public Executable getExecutable() {
        return executable;
    }

    @Override
    public Object getThisObject() {
        return thisObject;
    }

    @Override
    public List<Object> getArgs() {
        return args;
    }

    @Override
    public Object getArg(int index) {
        return args.get(index);
    }

    @Override
    public Object proceed() throws Throwable {
        return proceedWith(thisObject);
    }

    @Override
    public Object proceed(Object[] args) throws Throwable {
        return proceedWith(thisObject, args);
    }

    @Override
    public Object proceedWith(Object receiver) throws Throwable {
        return proceedWith(receiver, null);
    }

    @Override
    public Object proceedWith(Object receiver, Object[] forwarded) throws Throwable {
        proceedCount++;
        proceedArgs = forwarded;
        return callHost(receiver, forwarded == null ? args : Arrays.asList(forwarded));
    }

    protected Object callHost(Object receiver, List<Object> actual) throws Throwable {
        if (failure != null) throw failure;
        return result;
    }
}

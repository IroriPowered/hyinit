package local.hyinit.ownership;

import com.google.gson.InstanceCreator;
import java.lang.reflect.Type;

public final class EarlyCreator implements InstanceCreator<Object> {
    @java.lang.Override
    public Object createInstance(Type type) {
        return new Object();
    }
}

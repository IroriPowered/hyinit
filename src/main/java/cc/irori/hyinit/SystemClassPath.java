package cc.irori.hyinit;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;

final class SystemClassPath {

    private static final String APPEND_METHOD = "appendToClassPathForInstrumentation";

    private SystemClassPath() {}

    static boolean append(ClassLoader loader, Path jar) {
        try {
            Method method = findAppendMethod(loader.getClass());
            if (method == null) {
                return false;
            }
            method.setAccessible(true);
            method.invoke(loader, jar.toAbsolutePath().toString());
            return true;
        } catch (Throwable t) {
            Throwable failure = t instanceof InvocationTargetException e ? e.getCause() : t;
            if (failure instanceof VirtualMachineError error) {
                throw error;
            }
            return false;
        }
    }

    private static Method findAppendMethod(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredMethod(APPEND_METHOD, String.class);
            } catch (NoSuchMethodException e) {
            }
        }
        return null;
    }
}

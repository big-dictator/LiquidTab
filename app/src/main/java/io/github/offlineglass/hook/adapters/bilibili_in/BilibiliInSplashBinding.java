package io.github.offlineglass.hook.adapters.bilibili_in;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** The preload task and the home Activity both read the same enum-backed flags. */
record BilibiliInSplashBinding(Method reader, Object brand, Object splash) {
    static BilibiliInSplashBinding resolve(Class<?> keys, Class<?> lazyValue)
            throws ReflectiveOperationException {
        if (!keys.isEnum() || !lazyValue.isInterface()) {
            throw new NoSuchMethodException("Expected performance enum and lazy value interface");
        }
        Method reader = null;
        Method key = null;
        for (Method method : keys.getDeclaredMethods()) {
            if (Modifier.isStatic(method.getModifiers()) || method.isSynthetic()) continue;
            if (method.getReturnType() == String.class && method.getParameterCount() == 0 &&
                    !method.getName().equals("toString")) {
                if (key != null) throw new NoSuchMethodException("Ambiguous performance key getter");
                key = method;
            }
            if (method.getReturnType() != boolean.class || method.getParameterCount() != 1 ||
                    method.getParameterTypes()[0] != lazyValue) continue;
            if (reader != null) throw new NoSuchMethodException("Ambiguous performance flag reader");
            reader = method;
        }
        if (reader == null || key == null) throw new NoSuchMethodException("Missing lazy flag reader or key getter");
        key.setAccessible(true);
        Object brand = null, splash = null;
        for (Object entry : keys.getEnumConstants()) {
            Object value = key.invoke(entry);
            if ("infra.brand.splash.disable".equals(value)) {
                if (brand != null) throw new NoSuchFieldException("Duplicate brand splash flag");
                brand = entry;
            } else if ("infra.splash.disable".equals(value)) {
                if (splash != null) throw new NoSuchFieldException("Duplicate splash flag");
                splash = entry;
            }
        }
        if (brand == null || splash == null) throw new NoSuchFieldException("Missing splash disable flags");
        return new BilibiliInSplashBinding(reader, brand, splash);
    }

    boolean matches(Object receiver) {
        return receiver == brand || receiver == splash;
    }
}

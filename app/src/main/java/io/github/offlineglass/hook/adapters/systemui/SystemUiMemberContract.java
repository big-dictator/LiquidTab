package io.github.offlineglass.hook.adapters.systemui;

import java.lang.reflect.Method;

/** Semantic boundary plus assignable types; internal widget subtype names are irrelevant. */
public final class SystemUiMemberContract {
    private SystemUiMemberContract() {}
    /** The listener may be moved or stripped of InnerClasses metadata by the OEM. */
    public static Class<?> artworkListener(Class<?> manager, Class<?> drawable) {
        Method add = unique(manager, "addArtListener", void.class, Object.class);
        Class<?> listener = add.getParameterTypes()[0];
        if (!listener.isInterface()) throw new IllegalStateException("Invalid artwork listener");
        Method remove = unique(manager, "removeArtListener", void.class, listener);
        Method loaded = unique(listener, "onMediaDataLoaded", void.class, String.class, drawable);
        if (remove.getParameterTypes()[0] != listener || loaded.getParameterTypes()[1] != drawable
                || java.lang.reflect.Modifier.isStatic(add.getModifiers())
                || java.lang.reflect.Modifier.isStatic(remove.getModifiers())
                || java.lang.reflect.Modifier.isStatic(loaded.getModifiers()))
            throw new IllegalStateException("Mismatched artwork subscription");
        return listener;
    }

    public static Method unique(Class<?> owner, String semantic, Class<?> result, Class<?>... parameters) {
        Method found = null;
        for (Method method : owner.getDeclaredMethods()) {
            if (!method.getName().equals(semantic) || !result.isAssignableFrom(method.getReturnType())) continue;
            Class<?>[] actual = method.getParameterTypes();
            if (actual.length != parameters.length) continue;
            boolean match = true;
            for (int i = 0; i < actual.length; i++) match &= parameters[i].isAssignableFrom(actual[i]);
            if (!match) continue;
            if (found != null) throw new IllegalStateException("Ambiguous semantic contract: " + semantic);
            found = method;
        }
        if (found == null) throw new IllegalStateException("Missing semantic contract: " + semantic);
        return found;
    }
}

package io.github.offlineglass.hook.adapters.bilibili;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;

/** Per strip, only field plans survive a search. The result Fragment owns the
 * current controller even when older controllers still point at the same views. */
final class BilibiliSearchFilterOwner {
    private final Class<?> popupType;
    private final HashMap<Class<?>, Path[]> plans = new HashMap<>();

    BilibiliSearchFilterOwner(Class<?> popupType) { this.popupType = popupType; }

    private static final class Path {
        final Field controller, popup, callback, back;
        final Field[] icons, strips;
        Path(Field controller, Field popup, Field[] icons, Field[] strips, Field callback, Field back) {
            this.controller = controller;
            this.popup = popup;
            this.icons = icons;
            this.strips = strips;
            this.callback = callback;
            this.back = back;
            Field.setAccessible(new Field[]{controller, popup, callback, back}, true);
            Field.setAccessible(icons, true);
            Field.setAccessible(strips, true);
        }

        static boolean holds(Field[] fields, Object owner, Object value) throws IllegalAccessException {
            for (Field field : fields) if (field.get(owner) == value) return true;
            return false;
        }
    }

    private static final Field[] NONE = new Field[0];
    private static Field[] fields(Class<?> type, ClassLoader loader, int limit) {
        if (type.getClassLoader() != loader || type.isArray() || type.isEnum() || type.isInterface()) return NONE;
        try {
            Field[] fs = type.getDeclaredFields();
            return fs.length <= limit ? fs : NONE;
        } catch (LinkageError | SecurityException ignored) { return NONE; }
    }

    private static boolean member(Field f) {
        return !Modifier.isStatic(f.getModifiers()) && !f.getType().isPrimitive() && f.getType() != Object.class;
    }

    private Path[] discover(Class<?> fragment, Object image, Object strip) {
        ClassLoader loader = fragment.getClassLoader();
        ArrayList<Path> paths = new ArrayList<>();
        for (Field controller : fields(fragment, loader, 96)) {
            if (!member(controller)) continue;
            Class<?> type = controller.getType();
            Field[] members = fields(type, loader, 48);
            ArrayList<Field> icons = new ArrayList<>(), strips = new ArrayList<>();
            for (Field f : members) {
                if (!member(f)) continue;
                if (f.getType().isInstance(image) && !f.getType().isInstance(strip)) icons.add(f);
                if (f.getType().isInstance(strip) && !f.getType().isInstance(image)) strips.add(f);
            }
            if (icons.isEmpty() || strips.isEmpty()) continue;
            for (Field popup : members) {
                if (!member(popup) || !popupType.isAssignableFrom(popup.getType())) continue;
                for (Field action : fields(popup.getType(), loader, 48)) {
                    if (!member(action)) continue;
                    for (Field back : fields(action.getType(), loader, 32)) {
                        if (!member(back) || back.getType() != type) continue;
                        paths.add(new Path(controller, popup, icons.toArray(NONE), strips.toArray(NONE), action, back));
                    }
                }
            }
        }
        return paths.toArray(new Path[0]);
    }

    Object current(Object fragment, Object image, Object strip) {
        if (fragment == null) return null;
        try {
            Class<?> type = fragment.getClass();
            Path[] paths = plans.get(type);
            if (paths == null) {
                paths = discover(type, image, strip);
                if (plans.size() >= 32) plans.clear();
                plans.put(type, paths);
            }
            Object found = null;
            for (Path path : paths) {
                Object owner = path.controller.get(fragment);
                if (owner == null || !Path.holds(path.icons, owner, image) ||
                        !Path.holds(path.strips, owner, strip)) continue;
                Object window = path.popup.get(owner);
                if (window == null) continue;
                Object listener = path.callback.get(window);
                if (listener == null || path.back.get(listener) != owner) continue;
                if (found != null && found != window) throw new IllegalStateException("Ambiguous filter windows");
                found = window;
            }
            return found;
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Filter fields inaccessible", e);
        }
    }
}

package io.github.offlineglass.hook.adapters.bilibili;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Shared by the full and optimized AndroidX GridLayoutManager implementations. */
final class BilibiliGridAccess {
    private final Method orientation, columns, defaults;
    private final Class<?> paramsBase;
    private Class<?> probed;
    private Spans access;

    BilibiliGridAccess(Class<?> grid, Class<?> paramsBase) throws ReflectiveOperationException {
        this.paramsBase = paramsBase;
        orientation = grid.getMethod("getOrientation");
        defaults = grid.getMethod("generateDefaultLayoutParams");
        Method count;
        try {
            count = grid.getMethod("getSpanCount");
        } catch (NoSuchMethodException optimized) {
            // In vertical mode AndroidX returns the grid width without reading
            // the recycler or state. Never invoke this contract for horizontal grids.
            count = null;
            for (Method m : grid.getDeclaredMethods()) {
                if (!m.getName().equals("getColumnCountForAccessibility") ||
                        m.getParameterCount() != 2 || m.getReturnType() != int.class ||
                        Modifier.isStatic(m.getModifiers()) || m.getParameterTypes()[0].isPrimitive() ||
                        m.getParameterTypes()[1].isPrimitive()) continue;
                if (count != null) throw new NoSuchMethodException("Ambiguous grid column reader");
                count = m;
            }
            if (count == null) throw optimized;
        }
        columns = count;
    }

    Spans verticalPair(Object manager) throws ReflectiveOperationException {
        if ((int) orientation.invoke(manager) != 1) return null;
        int count = (int) (columns.getParameterCount() == 0
                ? columns.invoke(manager) : columns.invoke(manager, null, null));
        if (count != 2) return null;
        if (probed != manager.getClass()) {
            access = null;
            probed = manager.getClass();
            Object sample = defaults.invoke(manager);
            if (paramsBase.isInstance(sample)) access = Spans.bind(sample);
        }
        return access;
    }

    static final class Spans {
        private final Class<?> type;
        private final Method index, size;
        private final Field first, width;

        private Spans(Class<?> type, Method index, Method size, Field first, Field width) {
            this.type = type;
            this.index = index;
            this.size = size;
            this.first = first;
            this.width = width;
        }

        static Spans bind(Object sample) throws ReflectiveOperationException {
            Class<?> type = sample.getClass();
            try {
                Method index = type.getMethod("getSpanIndex");
                Method size = type.getMethod("getSpanSize");
                if (index.getReturnType() != int.class || size.getReturnType() != int.class ||
                        (int) index.invoke(sample) != -1 || (int) size.invoke(sample) != 0) return null;
                return new Spans(type, index, size, null, null);
            } catch (NoSuchMethodException optimized) {
                // Probe a fresh, unassigned grid item. Never mutate an attached
                // item or infer its column from recycled screen coordinates.
                Field first = null, width = null;
                for (Field f : type.getDeclaredFields()) {
                    if (f.getType() != int.class || Modifier.isStatic(f.getModifiers()) ||
                            Modifier.isFinal(f.getModifiers())) continue;
                    f.setAccessible(true);
                    int value = f.getInt(sample);
                    if (value == -1 && first == null) first = f;
                    else if (value == 0 && width == null) width = f;
                    else return null;
                }
                return first == null || width == null ? null : new Spans(type, null, null, first, width);
            }
        }

        // 0 and 1 are single columns, 2 is a full-width row.
        int slot(Object params) throws ReflectiveOperationException {
            if (!type.isInstance(params)) return -1;
            int i = index != null ? (int) index.invoke(params) : first.getInt(params);
            int n = size != null ? (int) size.invoke(params) : width.getInt(params);
            if (n == 2 && i == 0) return 2;
            return n == 1 && (i == 0 || i == 1) ? i : -1;
        }
    }
}

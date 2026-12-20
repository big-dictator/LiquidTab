package io.github.offlineglass.hook.adapters.wechat;

/** A split-aware context loader may delegate to the defining loader. A same-name
 * class from another loader cannot own hooks on the live Android object. */
final class WeChatUiLoader {
    private WeChatUiLoader() {}

    static boolean canLoad(ClassLoader loader, String name, Class<?> expected) {
        try {
            return expected.isAssignableFrom(Class.forName(name, false, loader));
        } catch (ClassNotFoundException | LinkageError | SecurityException ignored) {
            return false;
        }
    }

    static ClassLoader resolve(Class<?> owner, ClassLoader context) {
        ClassLoader defining = owner.getClassLoader();
        if (context != null && context != defining) {
            try {
                if (Class.forName(owner.getName(), false, context) == owner) return context;
            } catch (ClassNotFoundException | LinkageError | SecurityException ignored) {
                // The Activity itself remains authoritative.
            }
        }
        return defining;
    }

    // A loader that can see *a* LauncherUI may still return old definitions for
    // the views. Require a single loader to reproduce the whole live hierarchy.
    static ClassLoader resolveNavigation(Class<?> activity, Class<?> tab, Class<?> pager,
                                         ClassLoader viewContext, ClassLoader activityContext,
                                         ClassLoader applicationContext) {
        ClassLoader[] loaders = {viewContext, activityContext, applicationContext, tab.getClassLoader(),
                                 pager.getClassLoader(), activity.getClassLoader()};
        ClassLoader best = null;
        for (ClassLoader loader : loaders) {
            if (loader == null || loader == best) continue;
            try {
                // Context wrappers can retain the base loader while the application
                // uses a delegate-last child for only a few page classes.
                if (best != null && !descendsFrom(loader, best)) continue;
                if (Class.forName(activity.getName(), false, loader) == activity &&
                    Class.forName(tab.getName(), false, loader) == tab &&
                    Class.forName(pager.getName(), false, loader) == pager) best = loader;
            } catch (ClassNotFoundException | LinkageError | SecurityException ignored) {
                // A partial or stale split is not authoritative.
            }
        }
        return best;
    }

    private static boolean descendsFrom(ClassLoader child, ClassLoader parent) {
        for (int i = 0; i < 8 && child != null; i++) {
            child = child.getParent();
            if (child == parent) return true;
        }
        return false;
    }
}

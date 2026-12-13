package io.github.offlineglass.hook.adapters.bilibili;

/** No implementation class names, screen dimensions or per-tab assumptions. */
final class BilibiliMainEdgePolicy {
    interface Children<T> {
        int count(T parent);
        int id(T parent, int index);
    }

    static <T> boolean uniqueChild(T parent, int id, Children<T> children) {
        int n = children.count(parent);
        if (id <= 0 || n > 32) return false;
        boolean found = false;
        for (int i = 0; i < n; i++) {
            if (children.id(parent, i) != id) continue;
            if (found) return false;
            found = true;
        }
        return found;
    }

    static boolean gesture(int mode, int navigation, int tappable) {
        return navigation > 0 && (mode == 2 || (mode < 0 && tappable == 0));
    }
}

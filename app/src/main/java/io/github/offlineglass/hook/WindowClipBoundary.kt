package io.github.offlineglass.hook

import android.view.View

// Window decorations own their outline even in fullscreen. Never save or
// restore their clip flags: the system may change them during a resize.
internal fun View.isWindowClipBoundary(): Boolean =
    id == android.R.id.content || parent !is View || this === rootView

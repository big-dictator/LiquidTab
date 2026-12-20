package io.github.offlineglass.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.material3.MaterialTheme
import io.github.offlineglass.ui.ManagerMaterialText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import io.github.offlineglass.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive

@Composable
internal fun WarmAppIcons(installedPackages: Set<String>) {
    val context = LocalContext.current.applicationContext
    LaunchedEffect(installedPackages) {
        io.github.offlineglass.targets.AppCatalog.uiTargets.forEach { target ->
            kotlin.coroutines.coroutineContext.ensureActive()
            if (target.packageName in installedPackages) AppIconCache.load(context, target.packageName)
        }
    }
}

internal val appIconInset = (68.dp - 48.dp) / 2

@Composable
fun AppIcon(packageName: String, displayName: String, modifier: Modifier = Modifier) {
    // Use the alpha of the actual HyperOS artwork, excluding its transparent padding.
    val mask = ImageBitmap.imageResource(R.drawable.ic_xiaomi_hyperos)
    val icon = modifier.size(48.dp).graphicsLayer {
        compositingStrategy = CompositingStrategy.Offscreen
    }.drawWithContent {
        drawContent()
        drawImage(mask, srcOffset = IntOffset(4, 4), srcSize = IntSize(184, 184),
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            blendMode = BlendMode.DstIn)
    }
    if (packageName == HyperOsApps.route) {
        Image(
            painter = painterResource(R.drawable.ic_xiaomi_hyperos),
            contentDescription = displayName,
            // The bundled 192 px artwork has a 4 px transparent border.
            modifier = modifier.size(48.dp).scale(192f / 184f),
        )
        return
    }
    val context = LocalContext.current
    var bitmap by remember(packageName) { mutableStateOf(AppIconCache.get(packageName)) }
    LaunchedEffect(packageName) {
        if (bitmap == null) {
            bitmap = AppIconCache.load(context.applicationContext, packageName)
        }
    }
    val staticImage = remember(bitmap) { bitmap?.asImageBitmap() }
    if (staticImage != null) {
        Image(
            bitmap = staticImage,
            contentDescription = displayName,
            modifier = icon,
        )
    } else {
        Box(
            modifier = icon
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(displayName.take(1), fontSize = 20.sp, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

fun isPackageInstalled(context: android.content.Context, packageName: String): Boolean =
    runCatching { context.packageManager.getApplicationInfo(packageName, 0) }.isSuccess

private object AppIconCache {
    private val iconDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val cache = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun get(packageName: String): Bitmap? = synchronized(cache) { cache.get(packageName) }

    suspend fun load(context: android.content.Context, packageName: String): Bitmap? =
        withContext(iconDispatcher) {
        get(packageName)?.let { return@withContext it }
        runCatching {
            val cacheDir = File(context.cacheDir, "static-app-icons-unmasked").apply { mkdirs() }
            val file = File(cacheDir, "$packageName.png")
            if (file.isFile) {
                android.graphics.BitmapFactory.decodeFile(file.absolutePath)?.let { return@runCatching it }
            }
            val bitmap = context.packageManager.getApplicationIcon(packageName).toBitmap(144)
            runCatching {
                val temporary = File(cacheDir, "$packageName.tmp")
                FileOutputStream(temporary).use { output ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                    // Disposable icon cache, not user data. Forcing a storage
                    // flush per icon competes with cold page loading needlessly.
                }
                if (!temporary.renameTo(file)) temporary.delete()
            }
            bitmap
        }.getOrNull()?.also { bitmap ->
            // Schedule texture preparation on the loader, not the first scroll
            // frame that happens to expose this icon.
            bitmap.prepareToDraw()
            synchronized(cache) { cache.put(packageName, bitmap) }
        }
    }
}

private fun Drawable.toBitmap(size: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    setBounds(0, 0, size, size)
    if (this is android.graphics.drawable.AdaptiveIconDrawable) {
        // Keep Android's overscan but skip its device-dependent outer mask.
        val extra = (size * android.graphics.drawable.AdaptiveIconDrawable.getExtraInsetFraction()).roundToInt()
        for (layer in listOfNotNull(background, foreground)) {
            layer.setBounds(-extra, -extra, size + extra, size + extra)
            layer.draw(canvas)
        }
    } else draw(canvas)
    return bitmap
}

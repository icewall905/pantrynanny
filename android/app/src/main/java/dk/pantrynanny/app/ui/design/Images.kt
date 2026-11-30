package dk.pantrynanny.app.ui.design

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ImageNotSupported
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.map.Mapper
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.crossfade
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * The app-wide Coil loader (installed by `PantryApp` as the singleton). Images are fetched with a
 * plain OkHttp client WITHOUT the API's auth interceptor (media and the offer image proxy are
 * public, and the token must never reach other hosts). Server-relative URLs such as
 * `/api/media/x.webp` or `/api/offers/image?...` are resolved against [serverUrl].
 */
fun pantryImageLoader(context: PlatformContext, serverUrl: () -> String): ImageLoader {
    val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    return ImageLoader.Builder(context)
        .components {
            add(ServerRelativeMapper(serverUrl))
            add(OkHttpNetworkFetcherFactory(callFactory = { client }))
        }
        .crossfade(true)
        .build()
}

/** "/api/..." -> "<server>/api/..."; absolute URLs and other data pass through. */
private class ServerRelativeMapper(private val serverUrl: () -> String) : Mapper<String, String> {
    override fun map(data: String, options: Options): String? {
        if (!data.startsWith("/") || data.startsWith("//")) return null
        val base = serverUrl().trimEnd('/')
        return if (base.isEmpty()) null else base + data
    }
}

/**
 * A product / offer picture on a white tile (catalogue cut-outs are shot on white).
 * [trim] crops the baked-in white margin so the product fills the tile; [fallback] (an emoji)
 * shows when there is no URL.
 */
@Composable
fun OfferImage(
    url: String?,
    modifier: Modifier = Modifier,
    padding: Dp = 0.dp,
    fallback: String = "🛍️",
    trim: Boolean = true,
) {
    val context = LocalContext.current
    val request = remember(url, trim) {
        url?.takeIf { it.isNotBlank() }?.let {
            ImageRequest.Builder(context).data(it).apply { if (trim) transformations(TrimWhiteBorder()) }.build()
        }
    }
    Box(modifier.background(Color.White), contentAlignment = Alignment.Center) {
        if (request == null) {
            Text(fallback, fontSize = 22.sp)
        } else {
            SubcomposeAsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(padding),
                error = { Icon(Icons.Outlined.ImageNotSupported, null, tint = Color.LightGray) },
            )
        }
    }
}

/**
 * Store logo (or a rounded square in [color] with the store's initial) plus the name.
 * [color] comes from the caller's store colour helper.
 */
@Composable
fun StoreBadge(
    name: String,
    color: Color,
    modifier: Modifier = Modifier,
    logo: String? = null,
    size: Dp = 20.dp,
    showName: Boolean = true,
    bold: Boolean = true,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (logo != null) {
            OfferImage(logo, Modifier.size(size).clip(RoundedCornerShape(size / 4)), padding = 1.dp, fallback = "", trim = false)
        } else {
            Box(
                Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(color),
                contentAlignment = Alignment.Center,
            ) {
                Text(name.take(1).uppercase(), color = Color.White, fontSize = (size.value * 0.55f).sp, fontWeight = FontWeight.Bold)
            }
        }
        if (showName) {
            Text(
                name,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Crops the near-white margin most catalogue cut-outs carry. Pure-white pictures, or ones with
 * no margin, come back unchanged.
 */
class TrimWhiteBorder(private val threshold: Int = 245, private val keep: Float = 0.02f) : Transformation() {
    override val cacheKey = "trimWhite-$threshold-$keep"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width
        val h = input.height
        if (w < 16 || h < 16) return input
        val row = IntArray(w)
        val col = IntArray(h)

        fun isBlank(px: Int): Boolean {
            if ((px ushr 24) < 16) return true // transparent counts as background
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            return r >= threshold && g >= threshold && b >= threshold
        }

        fun rowBlank(y: Int): Boolean {
            input.getPixels(row, 0, w, 0, y, w, 1)
            return row.all(::isBlank)
        }

        fun colBlank(x: Int): Boolean {
            input.getPixels(col, 0, 1, x, 0, 1, h)
            return col.all(::isBlank)
        }

        var top = 0
        while (top < h && rowBlank(top)) top++
        if (top == h) return input
        var bottom = h - 1
        while (bottom > top && rowBlank(bottom)) bottom--
        var left = 0
        while (left < w && colBlank(left)) left++
        var right = w - 1
        while (right > left && colBlank(right)) right--

        val pad = (maxOf(w, h) * keep).toInt()
        left = (left - pad).coerceAtLeast(0)
        top = (top - pad).coerceAtLeast(0)
        right = (right + pad).coerceAtMost(w - 1)
        bottom = (bottom + pad).coerceAtMost(h - 1)
        val cw = right - left + 1
        val ch = bottom - top + 1
        if (cw >= w * 0.97f && ch >= h * 0.97f) return input
        return Bitmap.createBitmap(input, left, top, cw, ch)
    }
}

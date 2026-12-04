package com.monitool.app.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

/** A picture chosen for the background. [icon] = small app icon that needs to be blown up and blurred. */
data class BgImage(val key: String, val bitmap: Bitmap, val icon: Boolean)

/**
 * Full-screen background: the skin's own animated scene, or a photo (custom / PC wallpaper / game art)
 * with adjustable blur and darkening. Changes crossfade.
 */
@Composable
fun BackgroundLayer(image: BgImage?, skin: Skin, blur: Float, dim: Float) {
    Crossfade(image, animationSpec = tween(900), label = "bg") { img ->
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (img == null) {
                SkinBackground(skin)
            } else {
                val bmp = remember(img.key) { img.bitmap.asImageBitmap() }
                val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                if (img.icon) {
                    // app icon: huge blurred colour wash + the icon itself, faint, in the middle
                    Image(bmp, null, Modifier.fillMaxSize().then(if (canBlur) Modifier.blur(60.dp) else Modifier.alpha(0.6f)),
                        contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Color(0x66000000)))
                    Image(bmp, null, Modifier.align(Alignment.Center).size(220.dp).alpha(0.22f))
                } else {
                    Image(bmp, null,
                        Modifier.fillMaxSize().then(if (canBlur && blur > 0.01f) Modifier.blur((blur * 30).dp) else Modifier),
                        contentScale = ContentScale.Crop)
                }
                Box(Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Black.copy(alpha = dim * 0.8f), Color.Black.copy(alpha = dim))),
                ))
            }
        }
    }
}

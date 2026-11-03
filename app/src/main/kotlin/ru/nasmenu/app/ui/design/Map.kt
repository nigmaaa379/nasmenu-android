package ru.nasmenu.app.ui.design

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import ru.nasmenu.app.BuildConfig
import ru.nasmenu.app.R
import ru.nasmenu.app.ui.theme.Theme
import java.io.File

/** В тестах и превью карта заменяется заглушкой (без сети и фоновых потоков osmdroid). */
val LocalStaticMaps = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Карта OpenStreetMap (osmdroid): кэш плиток в cache-папке приложения, User-Agent — имя пакета. */
object MapSupport {
    @Volatile private var configured = false

    fun configure(context: Context) {
        if (configured) return
        synchronized(this) {
            if (configured) return
            val config = Configuration.getInstance()
            config.userAgentValue = context.packageName
            val base = File(context.cacheDir, "osmdroid")
            config.osmdroidBasePath = base
            config.osmdroidTileCache = File(base, "tiles")
            configured = true
        }
    }
}

/**
 * Источник плиток по шаблону `https://…/{z}/{x}/{y}.png?key=…` (MapTiler, Яндекс и др.).
 * Публичные плитки OpenStreetMap не рассчитаны на нагрузку приложений, поэтому для выпуска
 * задаётся свой провайдер через `NASMENU_MAP_TILE_URL`; без него — OpenStreetMap.
 */
class TemplateTileSource(private val template: String, attribution: String) :
    OnlineTileSourceBase("nasmenu-tiles", 1, 19, 256, ".png", arrayOf(template), attribution) {
    override fun getTileURLString(pMapTileIndex: Long): String = template
        .replace("{z}", MapTileIndex.getZoom(pMapTileIndex).toString())
        .replace("{x}", MapTileIndex.getX(pMapTileIndex).toString())
        .replace("{y}", MapTileIndex.getY(pMapTileIndex).toString())

    companion object {
        fun fromBuildConfig(): ITileSource {
            val template = BuildConfig.MAP_TILE_URL
            val valid = template.startsWith("https://") && listOf("{z}", "{x}", "{y}").all { it in template }
            return if (valid) TemplateTileSource(template, BuildConfig.MAP_ATTRIBUTION) else TileSourceFactory.MAPNIK
        }
    }
}

/**
 * Карта с меткой. В режиме просмотра ([onPick] == null) карта неподвижна, как превью в iOS;
 * в режиме выбора нажатие ставит метку, жесты карты не перехватываются прокруткой экрана.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun PinMap(
    lat: Double,
    lon: Double,
    modifier: Modifier = Modifier,
    height: Dp = 180.dp,
    zoom: Double = 16.0,
    borderColor: Color = Theme.colors.ink.copy(alpha = 0.35f),
    description: String = "Карта",
    onPick: ((Double, Double) -> Unit)? = null,
    recenterKey: Any? = null,
) {
    val shape = RoundedCornerShape(8.dp)
    val sized = modifier
        .fillMaxWidth()
        .height(height)
        .clip(shape)
        .border(BorderStroke(1.5.dp, borderColor), shape)
        .semantics { contentDescription = description }
    if (LocalInspectionMode.current || LocalStaticMaps.current) {
        androidx.compose.foundation.layout.Box(sized.background(Theme.colors.ink.copy(alpha = 0.08f)))
        return
    }
    val context = LocalContext.current
    val pick by rememberUpdatedState(onPick)
    val holder = remember { MapHolder() }
    AndroidView(
        modifier = sized,
        factory = { ctx ->
            MapSupport.configure(ctx)
            MapView(ctx).apply {
                setTileSource(TemplateTileSource.fromBuildConfig())
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                isTilesScaledToDpi = true
                setMultiTouchControls(onPick != null)
                controller.setZoom(zoom)
                controller.setCenter(GeoPoint(lat, lon))
                val marker = Marker(this).apply {
                    position = GeoPoint(lat, lon)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    icon = ContextCompat.getDrawable(ctx, R.drawable.ic_map_pin)
                    setInfoWindow(null)
                    setOnMarkerClickListener { _, _ -> true }
                }
                overlays.add(marker)
                // Подпись правообладателя данных карты (требование OpenStreetMap и коммерческих провайдеров).
                overlays.add(CopyrightOverlay(ctx).apply { setTextSize(9) })
                if (onPick != null) {
                    overlays.add(0, MapEventsOverlay(object : MapEventsReceiver {
                        override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                            pick?.invoke(p.latitude, p.longitude)
                            return true
                        }
                        override fun longPressHelper(p: GeoPoint): Boolean = false
                    }))
                    setOnTouchListener { v, event ->
                        if (event.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
                        false
                    }
                } else {
                    setOnTouchListener { _, _ -> true }
                }
                holder.marker = marker
                holder.map = this
            }
        },
        update = { map ->
            val point = GeoPoint(lat, lon)
            holder.marker?.position = point
            if (onPick == null || holder.lastRecenter != recenterKey) {
                holder.lastRecenter = recenterKey
                map.controller.setCenter(point)
            }
            map.invalidate()
        },
    )
    DisposableEffect(context) {
        onDispose { holder.map?.onDetach() }
    }
}

private class MapHolder {
    var map: MapView? = null
    var marker: Marker? = null
    var lastRecenter: Any? = Unit
}


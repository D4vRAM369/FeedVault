package com.d4vram.feedvault.ui.marea

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.d4vram.feedvault.FeedVaultApp
import com.d4vram.feedvault.MainActivity
import com.d4vram.feedvault.R
import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.data.PostWithMedia
import com.d4vram.feedvault.model.Markdown
import com.d4vram.feedvault.ui.format.displayName
import com.d4vram.feedvault.ui.format.formatDate
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Widget de Marea (D-079), con RemoteViews: lo que trae Android, sin librerías. Estrecho (2×2) enseña cuántos posts
 * quedan por ver hoy; ancho (4×2) el siguiente post sin ver de la marea de hoy. Tocarlo abre Marea en ese post.
 * Con «Widget discreto» siempre el número: nada de contenido en la pantalla de inicio.
 */
class MareaWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = renderAsync(context, ids)

    /** Al estirarlo o encogerlo: puede pasar de número a post o al revés. */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        renderAsync(context, intArrayOf(id))

    /** Flechas ‹ ›: mueven este widget un post atrás o adelante y lo repintan, sin abrir la app. */
    override fun onReceive(context: Context, intent: Intent) {
        val step = when (intent.action) {
            ACTION_PREV -> -1
            ACTION_NEXT -> 1
            else -> return super.onReceive(context, intent)
        }
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        val prefs = offsets(context)
        prefs.edit().putInt(id.toString(), prefs.getInt(id.toString(), 0) + step).apply()
        renderAsync(context, intArrayOf(id))
    }

    private fun renderAsync(context: Context, ids: IntArray) {
        // goAsync: leer la base de datos fuera del hilo principal sin que Android dé el receptor por terminado.
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                render(context, ids)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** A partir de este ancho (dp) cabe el post: 4 celdas miden ~250 dp, 3 ~180. */
        private const val WIDE_DP = 200

        private const val ACTION_PREV = "com.d4vram.feedvault.widget.PREV"
        private const val ACTION_NEXT = "com.d4vram.feedvault.widget.NEXT"

        /**
         * Cuántos posts ha avanzado cada widget con las flechas, desde el primero sin ver. Archivo aparte de los ajustes:
         * es estado de pantalla, no una preferencia. ponytail: no se borra al quitar un widget (unos bytes por widget).
         */
        private fun offsets(context: Context) = context.getSharedPreferences("marea_widget", Context.MODE_PRIVATE)

        /**
         * Repinta todos los widgets colocados al salir de la app (lo visto, aplazado o soltado cambia la marea) y los
         * vuelve al primer post sin ver.
         */
        fun refresh(context: Context) {
            val component = ComponentName(context, MareaWidget::class.java)
            val ids = AppWidgetManager.getInstance(context).getAppWidgetIds(component)
            if (ids.isEmpty()) return
            offsets(context).edit().clear().apply()
            context.sendBroadcast(
                Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setComponent(component).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids),
            )
        }

        /** El post de la marea de hoy que toca enseñar: el primero que aún no se ha visto hoy. */
        internal fun nextIndex(items: List<PostWithMedia>, startOfToday: Long): Int =
            items.indexOfFirst { (it.post.lastSeenAt ?: 0L) < startOfToday }

        /** Posición tras mover [offset] posts desde [start] en una lista de [size], dando la vuelta por los dos lados. */
        internal fun wrap(start: Int, offset: Int, size: Int): Int = ((start + offset) % size + size) % size

        private suspend fun render(context: Context, ids: IntArray) {
            val container = (context.applicationContext as FeedVaultApp).container
            val settings = container.settings
            val zone = ZoneId.systemDefault()
            val day = LocalDate.now(zone)
            val startOfToday = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val library = container.postDao.observeLibrary().first()
            // La misma marea que la pantalla: si aún no se ha sorteado hoy, se sortea y se guarda (Marea la leerá igual).
            val todayIds = settings.mareaFor(day)
                ?: MareaPicker.pick(library.map { it.post }, day, zone, settings.mareaConfig.value).also { settings.setMarea(day, it) }
            val byId = library.associateBy { it.post.id }
            val items = todayIds.mapNotNull(byId::get).filterNot { MareaPicker.isSnoozed(it.post, startOfToday) }
            // Con todo visto se empieza por el primero: si el ancho pasara al número parecería el modo discreto.
            val first = nextIndex(items, startOfToday).takeIf { it >= 0 } ?: 0
            val left = items.count { (it.post.lastSeenAt ?: 0L) < startOfToday }

            val manager = AppWidgetManager.getInstance(context)
            val discreet = settings.widgetDiscreet.value
            ids.forEach { id ->
                val index = if (items.isEmpty()) 0 else wrap(first, offsets(context).getInt(id.toString(), 0), items.size)
                val shown = items.getOrNull(index)
                // Código por widget: dos widgets con distinto post no comparten el mismo PendingIntent.
                val open = PendingIntent.getActivity(
                    context, id, MainActivity.openMareaAt(context, shown?.post?.id),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                fun RemoteViews.clickable() = apply { setOnClickPendingIntent(R.id.widget_root, open) }
                val smallViews = small(context, left, items.size).clickable()
                fun mediumViews(lines: Int = 3) = medium(context, shown!!, index + 1, items.size, lines).clickable().apply {
                    setOnClickPendingIntent(R.id.widget_prev, arrow(context, id, ACTION_PREV))
                    setOnClickPendingIntent(R.id.widget_next, arrow(context, id, ACTION_NEXT))
                }
                val views = when {
                    shown == null || discreet -> smallViews
                    // Android 12+: se le dan los dos diseños y el sistema pone el que cabe en el tamaño real.
                    // Antes se elegía con OPTION_APPWIDGET_MIN_WIDTH y en un Pixel el widget ancho salía con el número.
                    // Estirado hacia abajo, más líneas de texto: con 3 fijas un widget de 4×4 quedaba medio vacío.
                    Build.VERSION.SDK_INT >= 31 -> RemoteViews(
                        mapOf(
                            SizeF(110f, 110f) to smallViews,
                            SizeF(WIDE_DP.toFloat(), 110f) to mediumViews(3),
                            SizeF(WIDE_DP.toFloat(), 180f) to mediumViews(6),
                            SizeF(WIDE_DP.toFloat(), 250f) to mediumViews(10),
                        ),
                    )
                    manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) >= WIDE_DP -> mediumViews()
                    else -> smallViews
                }
                manager.updateAppWidget(id, views)
            }
        }

        /** Aviso al propio widget para la flecha ‹ o ›; código distinto por widget y dirección. */
        private fun arrow(context: Context, id: Int, action: String): PendingIntent = PendingIntent.getBroadcast(
            context, id * 2 + if (action == ACTION_NEXT) 1 else 0,
            Intent(context, MareaWidget::class.java).setAction(action).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun small(context: Context, left: Int, total: Int): RemoteViews {
            val res = context.resources
            return RemoteViews(context.packageName, R.layout.widget_marea_small).apply {
                setTextViewText(R.id.widget_count, (if (left > 0) left else total).toString())
                setTextViewText(
                    R.id.widget_count_label,
                    when {
                        total == 0 -> res.getString(R.string.marea_empty_title)
                        left > 0 -> res.getQuantityString(R.plurals.widget_left, left)
                        else -> res.getQuantityString(R.plurals.widget_seen, total)
                    },
                )
                capText(context, R.id.widget_brand to 11f, R.id.widget_count to 44f, R.id.widget_count_label to 12f)
            }
        }

        private fun medium(context: Context, item: PostWithMedia, position: Int, total: Int, lines: Int): RemoteViews {
            val post = item.post
            // Como en Marea (PostUi.excerpt): primero el texto; el título solo si no hay texto.
            val excerpt = post.text?.takeIf { it.isNotBlank() }?.let(Markdown::plain)
                ?: post.title?.takeIf { it.isNotBlank() }
                ?: post.canonicalUrl
            val author = post.authorName?.takeIf { it.isNotBlank() } ?: post.authorHandle?.takeIf { it.isNotBlank() }
            val cover = item.media.firstOrNull { it.type == MediaType.IMAGE && it.localPath != null }
                ?.let { (context.applicationContext as FeedVaultApp).container.vaultRepository.mediaFile(it.localPath!!) }
                ?.let(::decodeCover)
            return RemoteViews(context.packageName, R.layout.widget_marea_medium).apply {
                setTextViewText(R.id.widget_brand, context.getString(R.string.widget_brand_position, position, total))
                // Párrafos juntos: en tan poco sitio, cada salto de línea dejaba una línea medio vacía.
                setTextViewText(R.id.widget_excerpt, excerpt.replace(Regex("\\s+"), " "))
                setInt(R.id.widget_excerpt, "setMaxLines", lines)
                setTextViewText(
                    R.id.widget_meta,
                    listOfNotNull(post.network.displayName(), author, formatDate(post.savedAt)).joinToString(" · "),
                )
                // Siempre las dos órdenes: el launcher aplica la actualización sobre la vista que ya tiene, y sin el
                // GONE (y la foto vacía) se quedaba la portada del post anterior en uno sin foto.
                setImageViewBitmap(R.id.widget_cover, cover)
                setViewVisibility(R.id.widget_cover, if (cover != null) View.VISIBLE else View.GONE)
                capText(context, R.id.widget_brand to 11f, R.id.widget_excerpt to 15f, R.id.widget_meta to 11f)
            }
        }

        /**
         * Tamaños en sp con tope de escala ×1,3 (como `cappedScale` en la app): con la letra del sistema al máximo,
         * el texto del widget se salía de su caja.
         */
        private fun RemoteViews.capText(context: Context, vararg sizes: Pair<Int, Float>) {
            val scale = context.resources.configuration.fontScale.coerceAtMost(1.3f)
            sizes.forEach { (id, sp) -> setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, sp * scale) }
        }

        /**
         * Portada reducida a unos 256 px y con las esquinas redondeadas (RemoteViews no recorta antes de Android 12).
         * Si el archivo falta o no se lee, null: el widget sale solo con texto.
         */
        private fun decodeCover(file: File): Bitmap? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 256) sample *= 2
            val src = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            // Recorte centrado a 4:5 (la caja del widget es más alta que ancha) y esquinas de 14 px por cada 96.
            val w = src.width
            val h = minOf(src.height, w * 5 / 4)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(android.graphics.Matrix().apply { setTranslate(0f, -(src.height - h) / 2f) })
                }
            }
            val radius = w * 14f / 96f
            Canvas(out).drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), radius, radius, paint)
            out
        }.getOrNull()
    }
}

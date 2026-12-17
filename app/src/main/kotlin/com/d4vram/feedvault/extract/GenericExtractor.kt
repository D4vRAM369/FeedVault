package com.d4vram.feedvault.extract

import com.d4vram.feedvault.data.MediaType
import com.d4vram.feedvault.model.Network
import com.d4vram.feedvault.model.fromCanonicalUrl
import java.time.OffsetDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Para cualquier URL: etiquetas OpenGraph y, si no bastan, los párrafos de la página. */
class GenericExtractor(private val client: OkHttpClient) : Extractor {
    override val network = Network.WEB
    override fun canHandle(url: String) = true

    override suspend fun extract(url: String): ExtractedPost = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            // Reto anti-bots (Cloudflare «Just a moment…», Vercel «Security Checkpoint»): no es un error que se arregle reintentando ni un contenido
            // que guardar. Post vacío → PARCIAL con su enlace, sin el texto del reto.
            if (isChallenge(response)) return@use ExtractedPost(Network.fromCanonicalUrl(url), null, null, null, null, null, emptyList(), complete = false, antibot = true)
            if (!response.isSuccessful) throw ExtractionException("HTTP ${response.code}")
            val finalUrl = response.request.url.toString()
            val contentType = response.body.contentType()
            // La red se deduce de la URL pedida: un X que cae aquí sigue siendo X.
            val network = Network.fromCanonicalUrl(url)
            val post = when (contentType?.type) {
                "image" -> direct(network, if (contentType.subtype == "gif") MediaType.GIF else MediaType.IMAGE, finalUrl)
                "video" -> direct(network, MediaType.VIDEO, finalUrl)
                null, "text" -> fromHtml(network, parse(response.body, finalUrl))
                else -> if (contentType.subtype == "xhtml+xml") fromHtml(network, parse(response.body, finalUrl))
                        else throw ExtractionException("Unsupported content type: ${contentType.type}/${contentType.subtype}")
            }
            post.copy(resolvedUrl = finalUrl)
        }
    }

    private fun direct(network: Network, type: MediaType, url: String) =
        ExtractedPost(network, null, null, null, null, null, listOf(ExtractedMedia(type, url)))

    /** Lee como mucho MAX_HTML_BYTES: una página gigante no puede tumbar la app. */
    private fun parse(body: ResponseBody, baseUrl: String): Document {
        val source = body.source()
        source.request(Http.MAX_HTML_BYTES.toLong())
        val bytes = source.buffer.readByteArray(minOf(source.buffer.size, Http.MAX_HTML_BYTES.toLong()))
        return Jsoup.parse(bytes.inputStream(), body.contentType()?.charset()?.name(), baseUrl)
    }

    private fun fromHtml(network: Network, doc: Document): ExtractedPost {
        doc.select(QuoraPageParser.HIDDEN).remove() // un aviso oculto (Quora: «Algo ha fallado») no es el texto del post
        val description = doc.meta("og:description")
        // Solo webs: si cae aquí una red social, su og:description es el post y la página no es un artículo.
        val article = if (network == Network.WEB) ArticleContent.find(doc)?.also(ArticleContent::dropLinkBoxes) else null
        val articleText = article?.let(HtmlMarkdown::convert)?.takeIf { it.length > (description?.length ?: 0) }
        val text = (articleText ?: if (description != null && description.length >= 200) description else {
            val paragraphs = (doc.selectFirst("article") ?: doc.body()).select("p")
                .map { it.textWithBreaks() }.filter { it.isNotEmpty() }.joinToString("\n\n")
            // ponytail: el más largo gana; una heurística de «contenido principal» (Readability) si se queda corto.
            if (paragraphs.length > (description?.length ?: 0)) paragraphs else description
        })?.takeUnless(::isPlaceholder)
        val bodyImages = if (articleText != null) ArticleContent.images(article) else emptyList()
        val images = (doc.select("meta[property=og:image]").map { it.absUrl("content") } + bodyImages)
            .filter { it.toHttpUrlOrNull() != null } // fuera data:, ftp:, javascript:…
            .distinct().take(MAX_IMAGES).map { ExtractedMedia(MediaType.IMAGE, it) }
        return ExtractedPost(
            network = network,
            title = (doc.meta("og:title") ?: doc.title().takeIf { it.isNotBlank() })?.takeUnless(::isErrorTitle),
            text = text,
            authorName = doc.meta("author"),
            authorHandle = null,
            publishedAt = doc.meta("article:published_time")?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() },
            media = images,
            // Lo que se ve es un aviso de error o de login, no el post: falta el contenido.
            complete = text != null || images.isNotEmpty(),
        )
    }

    private fun isChallenge(response: okhttp3.Response) =
        // Cloudflare marca su reto con cf-mitigated; Vercel («Security Checkpoint», un 429 que nunca pasa) con x-vercel-mitigated.
        response.header("cf-mitigated") == "challenge" || response.header("x-vercel-mitigated") == "challenge" || (response.code in setOf(403, 503) && response.header("Server").equals("cloudflare", ignoreCase = true))

    /** Texto de una página de error o de «activa JavaScript» que algunas webs sirven en vez del contenido. */
    private fun isPlaceholder(text: String): Boolean = text.length < 300 && PLACEHOLDERS.any { text.contains(it, ignoreCase = true) }

    private fun Document.meta(key: String): String? =
        selectFirst("meta[property=$key], meta[name=$key]")?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
}

// ponytail: tope fijo; una galería de 200 fotos no puede llenar el móvil por un enlace.
private const val MAX_IMAGES = 20

/**
 * El bloque principal de un artículo, en local (Readability en pequeño, R1): quita menús, pies, cookies, comentarios y
 * relacionados; luego usa `articleBody` o el `<article>` con más texto; si no, el contenedor cuyos `<p>` suman más; y `<main>`
 * solo al final (suele llevar también tarjetas de relacionados).
 */
internal object ArticleContent {
    private const val JUNK = "script, style, noscript, template, nav, header, footer, aside, form, iframe, " +
        "[role=navigation], [role=banner], [role=contentinfo], [role=complementary], [role=button], [aria-hidden=true], " +
        "[itemtype*=BreadcrumbList], [aria-label*=breadcrumb]"
    // Una palabra de la clase o del id (separada por - o _): «main-nav» sí, «canvas» no.
    private val JUNK_NAME = Regex("""(^|[-_])(nav|navbar|menu|header|footer|sidebar|widgets?|comments?|related|share|sharing|social|cookies?|consent|newsletter|subscribe|promo|ads?|advert\w*|breadcrumbs?|authors?|byline|avatar|metadata)([-_]|$)""")
    private const val EXPLICIT = "[itemprop=articleBody], article"
    private const val MAIN = "main, [role=main]"
    private const val MIN_TEXT = 200
    // El enlace del titular: dentro del h1–h4, envolviéndolo, o un enlace vacío que tapa la tarjeta con el título en
    // aria-label (Blogger).
    private const val HEADLINE = "h1 a[href], h2 a[href], h3 a[href], h4 a[href], a[href]:has(h1, h2, h3, h4), a[href][aria-label]"
    // Tarjeta sin <article>: una clase que acaba en la palabra «card» («adb-card» sí; «adb-card__title», su interior, no).
    private val CARD_NAME = Regex("""(^|[-_])cards?$""")

    fun find(doc: Document): Element? {
        val body = doc.body() ?: return null
        body.select(JUNK).remove()
        // Un nombre de basura que abarca más de la mitad del texto no es un menú sino el envoltorio de todo (Blogger: «widget Blog»).
        val bodyLength = body.text().length
        body.select("[class], [id]").filter { it.isJunkByName() && it.text().length * 2 <= bodyLength }.forEach { it.remove() }
        // Portada (Xataka, Blogger): tres o más tarjetas, la mayoría con un titular enlazado y ninguna con más de la mitad del
        // texto (si una la tiene, es el artículo y las demás, relacionados). Lo que vale es la lista de titulares.
        val cards = body.select("article").ifEmpty { body.select("[class]").filter { el -> el.classNames().any { CARD_NAME.containsMatchIn(it) } } }
        val pageLength = body.text().length
        if (cards.size >= 3 && cards.count { it.selectFirst(HEADLINE) != null } * 2 > cards.size && cards.none { it.text().length * 2 > pageLength }) {
            headlines(cards)?.let { return it }
        }
        // Tres o más <article> son tarjetas de una lista (posturas, resultados), no «el» artículo: decide la puntuación.
        val explicit = body.select(EXPLICIT).let { all -> if (all.count { it.normalName() == "article" } >= 3) all.filterNot { it.normalName() == "article" } else all }
        explicit.maxByOrNull { it.text().length }?.takeIf { it.text().length >= MIN_TEXT }?.let { return it }
        // ponytail: puntuación simple por longitud de los <p> (padre entero, abuelo la mitad), como Readability en pequeño.
        val scores = HashMap<Element, Int>()
        for (p in body.select("p")) {
            val len = weight(p).takeIf { it > 0 } ?: continue
            p.parent()?.let { scores.merge(it, len, Int::plus) }
            p.parent()?.parent()?.let { scores.merge(it, len / 2, Int::plus) }
        }
        // Artículo repartido en apartados (Wikipedia móvil: un <section> por título, cada uno con su envoltorio): se sube
        // al ancestro mientras sume al menos un 20 % más de texto útil.
        var top = scores.maxByOrNull { it.value }?.key
        var topWeight = top?.let(::contentWeight) ?: 0
        for (ancestor in top?.parents().orEmpty()) {
            if (ancestor === body) break
            val w = contentWeight(ancestor)
            if (w >= topWeight * 6 / 5) { top = ancestor; topWeight = w }
        }
        return top?.takeIf { it.text().length >= MIN_TEXT }
            ?: body.select(MAIN).maxByOrNull { it.text().length }?.takeIf { it.text().length >= MIN_TEXT }
            // Página sin ningún párrafo útil (danluu.com: solo una lista de enlaces): la página entera es el contenido.
            ?: body.takeIf { scores.isEmpty() && it.text().length >= MIN_TEXT }
    }

    /**
     * Una lista con el titular enlazado de cada tarjeta, sin repetidos y sin miniaturas: «- [Titular](url) — resumen». El
     * resumen es el primer párrafo útil de la tarjeta, si lo hay (Blogger lo trae; Xataka no). Las tarjetas sin titular
     * (autores) no entran.
     */
    private fun headlines(cards: List<Element>): Element? {
        val items = cards.mapNotNull { card ->
            val link = card.selectFirst(HEADLINE) ?: return@mapNotNull null
            val title = link.text().ifBlank { link.attr("aria-label") }.trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val teaser = card.select("p").firstOrNull { weight(it) > 0 && it.text().trim() != title }?.text()?.trim()
            Triple(link.absUrl("href"), title, teaser) // URL absoluta ya aquí: el enlace nuevo no tiene documento con el que resolverla
        }.distinctBy { it.first }
        if (items.size < 3) return null
        val list = Element("div").appendElement("ul")
        for ((url, title, teaser) in items) {
            val li = list.appendElement("li")
            li.appendElement("a").attr("href", url).text(title)
            teaser?.let { li.appendText(" — $it") }
        }
        return list.parent()
    }

    /**
     * Dentro del artículo elegido, quita las cajas de «relacionados» que van entre párrafos (Xataka: «En Xataka → otro
     * artículo», con su miniatura): bloques sin ningún párrafo útil y con casi todo el texto en enlaces. Las listas y los
     * párrafos no se tocan (una lista de enlaces puede ser contenido); una portada (lista de titulares) no tiene esos bloques.
     */
    fun dropLinkBoxes(article: Element) {
        if (contentWeight(article) == 0) return // la página entera es una lista de enlaces (danluu): eso es el contenido
        // <figure> nunca: es la foto o el vídeo del propio artículo, aunque su pie sea un enlace («Imagen | Unsplash»).
        article.select("div, section, aside").filter { box ->
            val text = box.text().length
            val linked = box.select("a").sumOf { it.text().length }
            box !== article && text in 1..400 && contentWeight(box) == 0 && linked * 5 >= text * 4 // 80 % o más, enlaces
        }.forEach { it.remove() }
    }

    /** Texto útil de un párrafo: 0 si es corto o casi todo enlace (tarjetas de «relacionados», menús sueltos). */
    private fun weight(p: Element): Int {
        val len = p.text().length
        if (len < 25) return 0
        val linked = p.select("a").sumOf { it.text().length }
        return if (linked * 2 > len) 0 else len
    }

    private fun contentWeight(el: Element) = el.select("p").sumOf(::weight)

    /** Imágenes del cuerpo (también las de carga diferida en `data-src`), sin píxeles de seguimiento. */
    fun images(article: Element): List<String> = article.select("img").filter { img ->
        listOf("width", "height").none { img.attr(it).toIntOrNull()?.let { size -> size < 100 } == true }
    }.map { img -> img.absUrl("data-src").ifBlank { img.absUrl("src") } }

    private fun Element.isJunkByName(): Boolean {
        if (normalName() in setOf("html", "body", "main", "article") || selectFirst("$EXPLICIT, $MAIN") != null) return false
        return (classNames() + id()).any { JUNK_NAME.containsMatchIn(it.lowercase()) }
    }
}

// ponytail: lista fija de avisos vistos de verdad; se añade uno cuando aparezca otro.
private val PLACEHOLDERS = listOf(
    "Something went wrong. Wait a moment and try again.", // Quora
    "JavaScript is not available.",
    "Please enable JavaScript",
    "You need to enable JavaScript to run this app.",
    "Enable JavaScript and cookies to continue", // Cloudflare
    "Verifying you are human", // Cloudflare
    "Checking your browser", // Cloudflare
)

/** Títulos de páginas de reto o de error que no son el post (y no deben quedar como título guardado). */
internal fun isErrorTitle(title: String): Boolean = title.trim().trimEnd('.', '…').lowercase() in ERROR_TITLES

private val ERROR_TITLES = setOf("just a moment", "attention required! | cloudflare", "access denied", "403 forbidden", "please wait")

package com.d4vram.feedvault.save

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class) // org.json es de Android
class TransferFormatTest {
    private val sample = TransferFile(
        categories = listOf(TransferCategory("GTA VI", 0xFF336699.toInt(), "gamepad"), TransferCategory("Recetas", 0xFF993300.toInt(), null)),
        posts = listOf(
            TransferPost(
                url = "https://x.com/rockstar/status/1", network = "X", title = "Trailer, \"2\"", text = "línea 1\nlínea 2 🎮",
                author = "Rockstar", handle = "@rockstar", publishedAt = 1_700_000_000_000, savedAt = 1_700_000_100_000,
                category = "GTA VI", tags = listOf("trailer", "hype"), favorite = true, note = "ver; luego", flair = null,
            ),
            TransferPost(
                url = "https://www.reddit.com/r/food/comments/abc/x/", network = null, title = null, text = null, author = null,
                handle = null, publishedAt = null, savedAt = null, category = null, tags = emptyList(), favorite = false, note = null, flair = null,
            ),
        ),
        createdAt = 1_700_000_200_000,
    )

    @Test fun json_roundTrip() = assertEquals(sample, TransferFormat.fromJson(TransferFormat.toJson(sample, "1.5.0")))

    @Test fun json_newerFormat_throws() {
        val json = TransferFormat.toJson(sample, "1.5.0").replace("\"format\": 1", "\"format\": 2")
        val e = assertThrows(BackupException::class.java) { TransferFormat.fromJson(json) }
        assertTrue(e.message!!.contains("newer"))
    }

    @Test fun json_notFeedVault_throws() {
        assertThrows(BackupException::class.java) { TransferFormat.fromJson("{\"hello\": 1}") }
    }

    @Test fun csv_roundTrip_quotesCommasNewlinesEmoji() {
        val back = TransferFormat.fromCsv(TransferFormat.toCsv(sample))
        // CSV no lleva icono ni flair ni createdAt; lo demás, igual.
        assertEquals(sample.posts, back.posts)
        assertEquals(sample.categories.filter { c -> sample.posts.any { it.category == c.name } }.map { it.copy(icon = null) }, back.categories)
    }

    @Test fun csv_formulaInjection_neutralizedAndRoundTrips() {
        val evil = sample.copy(posts = listOf(sample.posts[0].copy(title = "=HYPERLINK(\"http://x\")", text = "+1", note = "@SUM(A1)", author = "-2")))
        val csv = TransferFormat.toCsv(evil)
        assertTrue(csv.contains("'=HYPERLINK"))
        assertTrue(!csv.contains(",=") && !csv.contains(",+1") && !csv.contains(",-2"))
        assertEquals(evil.posts, TransferFormat.fromCsv(csv).posts)
    }

    @Test fun csv_spanishExcelBooleans() {
        assertTrue(TransferFormat.fromCsv("url,favorite\nhttps://a.com/1,VERDADERO\n").posts.single().favorite)
    }

    @Test fun csv_hasBomAndExactHeader() {
        val csv = TransferFormat.toCsv(sample)
        assertTrue(csv.startsWith("\uFEFFurl,network,title,text,author,handle,published_at,saved_at,category,category_color,tags,favorite,note\r\n"))
    }

    @Test fun csv_bomAndCrlf_semicolonDelimiter_parsed() {
        // Excel en español exporta con «;».
        val csv = "\uFEFFurl;title;category\r\nhttps://a.com/1;Uno;GTA VI\r\nhttps://a.com/2;\"Dos; con punto y coma\";\r\n"
        val f = TransferFormat.fromCsv(csv)
        assertEquals(listOf("https://a.com/1", "https://a.com/2"), f.posts.map { it.url })
        assertEquals("Dos; con punto y coma", f.posts[1].title)
        assertEquals(listOf("GTA VI"), f.categories.map { it.name })
        assertEquals(null, f.categories[0].colorArgb)
    }

    @Test fun csv_reorderedAndMissingColumns() {
        val f = TransferFormat.fromCsv("title,URL,unknown\nHola,https://a.com/1,zzz\n")
        assertEquals("https://a.com/1", f.posts.single().url)
        assertEquals("Hola", f.posts.single().title)
    }

    @Test fun csv_rowsWithoutUrl_skipped() {
        val f = TransferFormat.fromCsv("url,title\n,sin url\nhttps://a.com/1,ok\n\n")
        assertEquals(listOf("https://a.com/1"), f.posts.map { it.url })
        assertEquals(1, f.skipped)
    }

    @Test fun csv_noUrlColumn_throws() {
        assertThrows(BackupException::class.java) { TransferFormat.fromCsv("title,text\na,b\n") }
    }

    @Test fun read_detectsJsonOrCsv() {
        assertEquals(sample, TransferFormat.read(("\uFEFF  " + TransferFormat.toJson(sample, "1")).toByteArray()))
        assertEquals(2, TransferFormat.read(TransferFormat.toCsv(sample).toByteArray()).posts.size)
    }
}

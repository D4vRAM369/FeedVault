package com.d4vram.feedvault.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PostUiTest {
    @Test fun subreddit_comes_from_the_post_url() {
        assertEquals("r/askspain", PostUi.subreddit("https://reddit.com/r/askspain/comments/abc123"))
        assertEquals("r/InteligenciArtificial", PostUi.subreddit("https://www.reddit.com/r/InteligenciArtificial/comments/def456/programaci%C3%B3n_con_ia"))
        assertEquals("r/es", PostUi.subreddit("https://old.reddit.com/r/es"))
    }

    @Test fun links_without_a_subreddit_have_none() {
        assertNull(PostUi.subreddit("https://redd.it/abc123"))
        assertNull(PostUi.subreddit("https://reddit.com/user/someone/comments/abc"))
        assertNull(PostUi.subreddit("https://notreddit.com/r/fake/comments/1"))
    }
}

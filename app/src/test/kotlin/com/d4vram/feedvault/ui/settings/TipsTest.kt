package com.d4vram.feedvault.ui.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TipsTest {
    @Test fun only_instagram_stories_get_the_story_tip() {
        assertTrue(isInstagramStory("https://instagram.com/stories/instagram/3456789012345678901"))
        assertFalse(isInstagramStory("https://instagram.com/reel/DAbCdEfGhIj"))
        assertFalse(isInstagramStory("https://tiktok.com/@a/story/1"))
        assertFalse(isInstagramStory("local:abc"))
    }
}

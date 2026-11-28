package com.gamut.spot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioImportLinkTest {
    @Test fun acceptsSingleVideoLinks() {
        assertEquals("aqz-KE-bpKQ", linkedYoutubeVideoId("https://www.youtube.com/watch?si=abc&v=aqz-KE-bpKQ"))
        assertEquals("aqz-KE-bpKQ", linkedYoutubeVideoId("https://youtu.be/aqz-KE-bpKQ?t=42"))
        assertEquals("aqz-KE-bpKQ", linkedYoutubeVideoId("https://youtube.com/shorts/aqz-KE-bpKQ"))
        assertEquals("aqz-KE-bpKQ", linkedYoutubeVideoId("https://music.youtube.com/watch?v=aqz-KE-bpKQ"))
    }

    @Test fun rejectsNonVideoLinksAndOtherHosts() {
        assertNull(linkedYoutubeVideoId("https://youtube.com/playlist?list=abc"))
        assertNull(linkedYoutubeVideoId("https://youtube.com.example.org/watch?v=aqz-KE-bpKQ"))
        assertNull(linkedYoutubeVideoId("https://elsewhere.com@youtu.be/aqz-KE-bpKQ"))
        assertNull(linkedYoutubeVideoId("https://youtu.be/invalid"))
    }
}

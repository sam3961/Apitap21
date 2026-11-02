package com.apitap.app.views.fragments.checkinTv;

import org.junit.Test;
import static org.junit.Assert.*;

public class StreamSourceTest {
    @Test public void youtubeLinksUseEmbeddedPlayer() {
        for (String url : new String[] {
                "https://www.youtube.com/watch?v=P49LZN6JNvM&feature=share",
                "https://youtu.be/P49LZN6JNvM?t=5",
                "https://youtube.com/live/P49LZN6JNvM",
                "https://youtube.com/shorts/P49LZN6JNvM",
                "https://www.youtube-nocookie.com/embed/P49LZN6JNvM"}) {
            StreamSource source = StreamSource.parse(url);
            assertEquals(StreamSource.Type.YOUTUBE, source.type);
            assertEquals("P49LZN6JNvM", source.value);
        }
    }

    @Test public void vimeoPreservesUnlistedHash() {
        for (String url : new String[] {"https://vimeo.com/123456/987654",
                "https://player.vimeo.com/video/123456?h=987654"}) {
            StreamSource source = StreamSource.parse(url);
            assertEquals(StreamSource.Type.VIMEO, source.type);
            assertEquals("https://player.vimeo.com/video/123456?h=987654", source.value);
        }
    }

    @Test public void mediaUrlsRemainNative() {
        for (String url : new String[] {"https://samplelib.com/mp4/sample-5s.mp4",
                "https://encoder.example/live.m3u8?token=example",
                "https://player.vimeo.com/external/example.hd.mp4?token=example"}) {
            StreamSource source = StreamSource.parse(url);
            assertEquals(StreamSource.Type.DIRECT, source.type);
            assertEquals(url, source.value);
        }
    }

    @Test public void invalidProviderUrlsAndUnsupportedSchemesFail() {
        for (String url : new String[] {null, "", "javascript:alert(1)",
                "file:///tmp/video.mp4", "rtsp://encoder/live", "https://youtube.com/watch?v=bad",
                "https://vimeo.com/not-a-video", "https://vimeo.com/123?h=%22%3E"}) {
            assertThrows(IllegalArgumentException.class, () -> StreamSource.parse(url));
        }
    }
}

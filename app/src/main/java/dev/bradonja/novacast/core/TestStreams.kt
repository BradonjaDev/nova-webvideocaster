package dev.bradonja.novacast.core

/** Freely accessible streams published for player testing. They prove the cast path without any website. */
object TestStreams {
    val MP4 = CastableMedia(
        id = "test-mp4", title = "Testvideo · Big Buck Bunny (MP4)", type = StreamType.MP4, mimeType = "video/mp4",
        url = "https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4",
    )
    val HLS = CastableMedia(
        id = "test-hls", title = "Teststream · Angel One (HLS)", type = StreamType.HLS, mimeType = "application/x-mpegURL",
        url = "https://storage.googleapis.com/shaka-demo-assets/angel-one-hls/hls.m3u8",
    )
}

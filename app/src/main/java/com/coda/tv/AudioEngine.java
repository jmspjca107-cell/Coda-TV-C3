package com.coda.tv;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import java.util.LinkedHashMap;
import java.util.Map;

final class AudioEngine {
    interface Listener {
        void onPlaybackChanged();
        void onPlaybackEnded();
        void onPlaybackError(String message);
    }

    private final Context appContext;
    private final ExoPlayer player;
    private final Listener listener;
    private Models.Track currentTrack;
    private Models.ResolvedStream currentStream;

    @OptIn(markerClass = UnstableApi.class)
    AudioEngine(Context context, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.listener = listener;
        DefaultHttpDataSource.Factory httpFactory = createHttpFactory(null);
        DefaultDataSource.Factory dataSourceFactory = new DefaultDataSource.Factory(appContext, httpFactory);
        player = new ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(new DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(), false)
            .setHandleAudioBecomingNoisy(false)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build();

        player.addListener(new Player.Listener() {
            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                listener.onPlaybackChanged();
            }

            @Override
            public void onPlaybackStateChanged(int playbackState) {
                listener.onPlaybackChanged();
                if (playbackState == Player.STATE_ENDED) {
                    listener.onPlaybackEnded();
                }
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                String msg = error.getMessage();
                listener.onPlaybackError(msg == null || msg.isEmpty() ? "音频解码或连接失败" : msg);
            }
        });
    }

    @OptIn(markerClass = UnstableApi.class)
    private DefaultHttpDataSource.Factory createHttpFactory(Map<String, String> extraHeaders) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Accept", "*/*");
        if (extraHeaders != null) headers.putAll(extraHeaders);
        return new DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124 Safari/537.36")
            .setDefaultRequestProperties(headers)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(18_000)
            .setAllowCrossProtocolRedirects(true);
    }

    @OptIn(markerClass = UnstableApi.class)
    void play(Models.Track track, Models.ResolvedStream stream, long startPositionMs) {
        currentTrack = track;
        currentStream = stream;
        Uri uri = track.isLocal() ? track.localUri : Uri.parse(stream.url);
        MediaMetadata.Builder metadata = new MediaMetadata.Builder()
            .setTitle(track.name)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC);
        if (!track.coverUrl.isEmpty()) {
            metadata.setArtworkUri(Uri.parse(track.coverUrl));
        }
        MediaItem item = new MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(metadata.build())
            .build();

        if (track.isLocal()) {
            player.setMediaItem(item);
        } else {
            DefaultDataSource.Factory dsFactory = new DefaultDataSource.Factory(
                appContext,
                createHttpFactory(stream.headers)
            );
            DefaultMediaSourceFactory msFactory = new DefaultMediaSourceFactory(dsFactory);
            player.setMediaSource(msFactory.createMediaSource(item));
        }
        player.prepare();
        if (startPositionMs > 0) {
            player.seekTo(startPositionMs);
        }
        player.play();
        listener.onPlaybackChanged();
    }

    void toggle() {
        if (player.isPlaying()) {
            player.pause();
        } else {
            if (player.getPlaybackState() == Player.STATE_IDLE && currentTrack != null && currentStream != null) {
                play(currentTrack, currentStream, position());
                return;
            }
            player.play();
        }
    }

    void pause() {
        player.pause();
    }

    void seekBy(long deltaMs) {
        long dur = duration();
        long target = Math.max(0, position() + deltaMs);
        if (dur > 0) target = Math.min(dur, target);
        player.seekTo(target);
    }

    void seekTo(long positionMs) {
        player.seekTo(Math.max(0, positionMs));
    }

    boolean isPlaying() {
        return player.isPlaying();
    }

    boolean isBuffering() {
        return player.getPlaybackState() == Player.STATE_BUFFERING;
    }

    long position() {
        return Math.max(0, player.getCurrentPosition());
    }

    long duration() {
        long d = player.getDuration();
        if (d != C.TIME_UNSET && d > 0) return d;
        return currentTrack != null ? currentTrack.durationMs : 0;
    }

    Models.Track currentTrack() {
        return currentTrack;
    }

    Models.ResolvedStream currentStream() {
        return currentStream;
    }

    void release() {
        player.release();
    }
}

package com.josephhtang.music;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.session.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import java.util.*;

public class MusicService extends Service {
    static class Song {
        final long id; final String title, artist;
        Song(long id, String title, String artist) { this.id = id; this.title = title; this.artist = artist; }
        @Override public String toString() { return title + "\n" + artist; }
    }
    class LocalBinder extends Binder { MusicService get() { return MusicService.this; } }

    private MediaPlayer player;
    private MediaSession session;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private List<Song> queue = new ArrayList<>();
    private int index = -1;
    private boolean ready, wantPlay;
    boolean shuffle, repeat;

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { pause(); }
    };

    @Override public void onCreate() {
        super.onCreate();
        audio = getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setOnAudioFocusChangeListener(f -> { if (f < 0) pause(); }).build();
        session = new MediaSession(this, "music");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resume(); }
            @Override public void onPause() { pause(); }
            @Override public void onSkipToNext() { next(); }
            @Override public void onSkipToPrevious() { previous(); }
        });
        session.setActive(true);
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("music", "Music", NotificationManager.IMPORTANCE_LOW));
        registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    }

    @Override public IBinder onBind(Intent i) { return new LocalBinder(); }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        String a = i == null ? null : i.getAction();
        if ("prev".equals(a)) previous();
        else if ("toggle".equals(a)) toggle();
        else if ("next".equals(a)) next();
        return START_NOT_STICKY;
    }

    void play(List<Song> songs, int i) { queue = new ArrayList<>(songs); load(i); }

    private void load(int i) {
        if (queue.isEmpty()) return;
        index = (i + queue.size()) % queue.size();
        if (player != null) player.release();
        ready = false;
        wantPlay = true;
        player = new MediaPlayer();
        try {
            player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            Uri uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, current().id);
            player.setDataSource(this, uri);
            player.setOnPreparedListener(p -> { ready = true; if (wantPlay) resume(); });
            player.setOnCompletionListener(p -> { if (repeat) load(index); else next(); });
            player.setOnErrorListener((p, w, e) -> { ready = false; wantPlay = false; notifyNow(); return true; });
            player.prepareAsync();
        } catch (Exception e) { wantPlay = false; }
        notifyNow();
    }

    void resume() {
        wantPlay = true;
        if (ready && audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) player.start();
        notifyNow();
    }

    void pause() {
        wantPlay = false;
        if (ready && player.isPlaying()) player.pause();
        if (index >= 0) notifyNow();
    }

    void toggle() { if (isPlaying()) pause(); else if (ready) resume(); else load(Math.max(index, 0)); }
    void next() {
        int n = queue.size();
        if (shuffle && n > 1) load(index + 1 + new Random().nextInt(n - 1));
        else load(index + 1);
    }
    void previous() { load(index - 1); }
    boolean isPlaying() { return ready && player.isPlaying(); }
    int position() { return ready ? player.getCurrentPosition() : 0; }
    int duration() { return ready ? player.getDuration() : 0; }
    void seek(int ms) { if (ready) player.seekTo(ms); }
    Song current() { return index < 0 ? null : queue.get(index); }

    private Notification.Action action(int icon, String name) {
        PendingIntent p = PendingIntent.getService(this, name.hashCode(),
            new Intent(this, MusicService.class).setAction(name), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(icon, name, p).build();
    }

    private void notifyNow() {
        Song s = current();
        boolean playing = isPlaying();
        session.setPlaybackState(new PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
            .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, position(), 1f).build());
        session.setMetadata(new MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, s.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, s.artist).build());
        Notification n = new Notification.Builder(this, "music")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(s.title).setContentText(s.artist)
            .setContentIntent(PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
            .addAction(action(android.R.drawable.ic_media_previous, "prev"))
            .addAction(action(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play, "toggle"))
            .addAction(action(android.R.drawable.ic_media_next, "next"))
            .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken())
                .setShowActionsInCompactView(0, 1, 2))
            .build();
        startForeground(1, n);
    }

    @Override public void onDestroy() {
        unregisterReceiver(noisy);
        if (player != null) player.release();
        audio.abandonAudioFocusRequest(focus);
        session.release();
        super.onDestroy();
    }
}

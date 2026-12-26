package com.josephhtang.music;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.os.*;
import android.provider.MediaStore;
import android.text.*;
import android.view.Gravity;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity {
    private final List<MusicService.Song> all = new ArrayList<>(), shown = new ArrayList<>();
    private ArrayAdapter<MusicService.Song> adapter;
    private MusicService service;
    private TextView now, time;
    private SeekBar seek;
    private Button playButton;
    private EditText search;
    private boolean dragging;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            service = ((MusicService.LocalBinder) b).get();
        }
        @Override public void onServiceDisconnected(ComponentName n) { service = null; }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (service != null && service.current() != null) {
                now.setText(service.current().title);
                playButton.setText(service.isPlaying() ? "⏸" : "▶");
                if (!dragging) {
                    seek.setMax(service.duration());
                    seek.setProgress(service.position());
                }
                time.setText(clock(service.position()) + " / " + clock(service.duration()));
            }
            handler.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(18, 18, 28));
        root.setFitsSystemWindows(true);
        root.setPadding(32, 32, 32, 16);

        root.addView(text("🎵 Joseph Music", 24));
        search = new EditText(this);
        search.setHint("သီချင်းရှာရန်");
        search.setSingleLine();
        root.addView(search);

        ListView list = new ListView(this);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, shown);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            if (service == null) return;
            startForegroundService(new Intent(this, MusicService.class));
            service.play(shown, i);
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        now = text("သီချင်းရွေးပါ", 16);
        now.setSingleLine();
        root.addView(now);
        seek = new SeekBar(this);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {}
            @Override public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (service != null) service.seek(s.getProgress());
            }
        });
        root.addView(seek);
        time = text("0:00 / 0:00", 12);
        root.addView(time);

        LinearLayout row = new LinearLayout(this);
        button(row, "🔀", v -> {
            if (service == null) return;
            service.shuffle = !service.shuffle;
            toast(service.shuffle ? "Shuffle ဖွင့်" : "Shuffle ပိတ်");
        });
        button(row, "⏮", v -> { if (active()) service.previous(); });
        playButton = button(row, "▶", v -> { if (active()) service.toggle(); });
        button(row, "⏭", v -> { if (active()) service.next(); });
        button(row, "🔁", v -> {
            if (service == null) return;
            service.repeat = !service.repeat;
            toast(service.repeat ? "Repeat ဖွင့်" : "Repeat ပိတ်");
        });
        root.addView(row);

        TextView credit = text("powered by joseph htang", 12);
        credit.setGravity(Gravity.END);
        credit.setTextColor(Color.LTGRAY);
        root.addView(credit, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) { filter(); }
            @Override public void afterTextChanged(Editable e) {}
        });
        bindService(new Intent(this, MusicService.class), connection, BIND_AUTO_CREATE);

        if (checkSelfPermission(audioPermission()) == PackageManager.PERMISSION_GRANTED) loadSongs();
        else if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(new String[]{audioPermission(), Manifest.permission.POST_NOTIFICATIONS}, 1);
        else requestPermissions(new String[]{audioPermission()}, 1);
        handler.post(tick);
    }

    private String audioPermission() {
        return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO
            : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (checkSelfPermission(audioPermission()) == PackageManager.PERMISSION_GRANTED) loadSongs();
        else toast("သီချင်းဖတ်ခွင့် ပေးရန်လိုပါတယ်");
    }

    private void loadSongs() {
        all.clear();
        String[] cols = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST};
        try (Cursor c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols,
                MediaStore.Audio.Media.IS_MUSIC + " != 0", null, MediaStore.Audio.Media.TITLE)) {
            while (c != null && c.moveToNext())
                all.add(new MusicService.Song(c.getLong(0), c.getString(1), c.getString(2)));
        }
        filter();
        if (all.isEmpty()) toast("ဖုန်းထဲမှာ သီချင်းမတွေ့ပါ");
    }

    private void filter() {
        String q = search.getText().toString().toLowerCase();
        shown.clear();
        for (MusicService.Song s : all)
            if (s.toString().toLowerCase().contains(q)) shown.add(s);
        adapter.notifyDataSetChanged();
    }

    private boolean active() { return service != null && service.current() != null; }
    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(Color.WHITE);
        return t;
    }
    private Button button(LinearLayout row, String label, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label); b.setOnClickListener(l);
        row.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        return b;
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    private String clock(int ms) { return String.format(Locale.US, "%d:%02d", ms / 60000, ms / 1000 % 60); }

    @Override protected void onDestroy() {
        handler.removeCallbacks(tick);
        unbindService(connection);
        super.onDestroy();
    }
}

package com.glasscenter.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.WindowManager;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The app's own screen recorder: Samsung's can't be started by another app. The video goes to the gallery, with sound
 * from the microphone if that was allowed. A tap on the control or on the notification's button stops it.
 */
public class RecordService extends Service {
    static volatile boolean on;
    static final String STOP = "com.glasscenter.app.STOP_RECORDING";

    private MediaProjection projection;
    private MediaRecorder recorder;
    private VirtualDisplay display;
    private ParcelFileDescriptor file;
    private Uri video;
    private boolean started;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i == null || STOP.equals(i.getAction())) { finishUp(); stopSelf(); return START_NOT_STICKY; }
        if (on) return START_NOT_STICKY;
        boolean sound = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        try {
            NotificationManager n = getSystemService(NotificationManager.class);
            n.createNotificationChannel(new NotificationChannel("record", "Screen recording", NotificationManager.IMPORTANCE_LOW));
            PendingIntent stop = PendingIntent.getService(this, 0, new Intent(this, RecordService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
            Notification note = new Notification.Builder(this, "record").setSmallIcon(R.drawable.ic_record).setContentTitle("Recording the screen")
                .setContentIntent(stop).addAction(new Notification.Action.Builder(null, "Stop", stop).build()).setOngoing(true).setUsesChronometer(true).build();
            if (Build.VERSION.SDK_INT >= 29)
                startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION | (sound && Build.VERSION.SDK_INT >= 30 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : 0));
            else startForeground(1, note);

            projection = getSystemService(MediaProjectionManager.class).getMediaProjection(i.getIntExtra("result", 0), i.getParcelableExtra("data"));
            projection.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { finishUp(); stopSelf(); }
            }, new Handler(Looper.getMainLooper()));

            Rect s = getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
            float k = Math.min(1, 1080f / Math.min(s.width(), s.height()));
            int w = Math.round(s.width() * k) / 2 * 2, h = Math.round(s.height() * k) / 2 * 2;

            ContentValues v = new ContentValues();
            v.put(MediaStore.Video.Media.DISPLAY_NAME, "Screen " + new SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(new Date()) + ".mp4");
            v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            v.put(MediaStore.Video.Media.RELATIVE_PATH, "DCIM/Screen recordings");
            v.put(MediaStore.Video.Media.IS_PENDING, 1);
            video = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
            file = getContentResolver().openFileDescriptor(video, "w");

            recorder = new MediaRecorder();
            if (sound) recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            if (sound) { recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); recorder.setAudioEncodingBitRate(128000); recorder.setAudioSamplingRate(44100); }
            recorder.setVideoSize(w, h); recorder.setVideoFrameRate(60); recorder.setVideoEncodingBitRate(12_000_000);
            recorder.setOutputFile(file.getFileDescriptor());
            recorder.prepare();
            display = projection.createVirtualDisplay("glass-record", w, h, getResources().getConfiguration().densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, recorder.getSurface(), null, null);
            recorder.start();
            started = on = true;
        } catch (Exception e) {
            Toast.makeText(this, "Recording didn't start: " + e.getMessage(), Toast.LENGTH_LONG).show();
            finishUp(); stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void finishUp() {
        on = false;
        boolean kept = false;
        if (recorder != null) {
            if (started) try { recorder.stop(); kept = true; } catch (RuntimeException ignored) { } // stopped before the first frame
            recorder.release(); recorder = null;
        }
        started = false;
        if (display != null) { display.release(); display = null; }
        if (projection != null) { MediaProjection p = projection; projection = null; p.stop(); }
        try { if (file != null) file.close(); } catch (Exception ignored) { }
        file = null;
        if (video != null) {
            if (kept) {
                ContentValues v = new ContentValues(); v.put(MediaStore.Video.Media.IS_PENDING, 0);
                getContentResolver().update(video, v, null, null);
                Toast.makeText(this, "Recording saved to your gallery", Toast.LENGTH_SHORT).show();
            } else getContentResolver().delete(video, null, null);
            video = null;
        }
        stopForeground(true);
    }

    @Override public void onDestroy() { finishUp(); super.onDestroy(); }
}

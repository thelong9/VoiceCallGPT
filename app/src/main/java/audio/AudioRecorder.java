package audio;

import android.Manifest;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Base64;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresPermission;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

public class AudioRecorder {
    private static final String TAG = "AudioRecorder";

    public interface ChunkSender {
        void onBase64Chunk(String b64NoPrefix);
    }

    private static final int SAMPLE_RATE = 16000; // Hz
    private static final int CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO;
    private static final int AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT;

    private final Context context;
    private final ChunkSender sender;

    private AudioRecord record;
    private volatile boolean isRecording = false;
    private Thread worker;

    // tổng byte đã ghi trong session hiện tại
    private int totalBytesRecorded = 0;
    public AudioRecorder(Context ctx, ChunkSender sender) {
        this.context = ctx.getApplicationContext();
        this.sender = sender;
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    public void start() {
        if (isRecording) return;

        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT);
        if (minBuf == AudioRecord.ERROR || minBuf == AudioRecord.ERROR_BAD_VALUE) {
            minBuf = SAMPLE_RATE; // safe fallback
        }

        record = new AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                minBuf
        );

        try {
            record.startRecording();
        } catch (IllegalStateException e) {
            Log.e(TAG, "startRecording failed", e);
            return;
        }

        isRecording = true;
        worker = new Thread(() -> {
            byte[] buf = new byte[3200]; // ~100ms at 16k/16-bit/mono
            while (isRecording && record != null) {
                int read = record.read(buf, 0, buf.length);
                if (read > 0 && sender != null) {
                    String b64 = Base64.encodeToString(buf, 0, read, Base64.NO_WRAP);
                    sender.onBase64Chunk(b64);
                }
            }
        }, "MicStreamer");
        worker.start();
    }

    public void stop(@Nullable Runnable onStopped) {
        isRecording = false;
        if (worker != null) {
            new Thread(() -> {
                try { worker.join(); } catch (InterruptedException ignored) {}
                worker = null;

                if (record != null) {
                    try { record.stop(); } catch (Exception ignored) {}
                    try { record.release(); } catch (Exception ignored) {}
                    record = null;
                }

                if (onStopped != null) onStopped.run();
            }).start();
        }
    }
    // Trả về tổng thời lượng audio đã ghi (ms)
    public int getBufferedDurationMs() {
        int totalSamples = totalBytesRecorded / 2; // 16-bit mono => 2 bytes/sample
        return totalSamples * 1000 / SAMPLE_RATE;
    }

}

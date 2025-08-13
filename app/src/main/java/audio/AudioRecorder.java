package audio;

import android.Manifest;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Base64;
import android.util.Log;

import androidx.annotation.RequiresPermission;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

public class AudioRecorder {
    private static final String TAG = "AudioRecorder";
    private FileOutputStream fos;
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

        try {
            File outFile = new File(context.getFilesDir(), "test_audio.pcm");
            fos = new FileOutputStream(outFile);
            Log.d(TAG, "Recording to file: " + outFile.getAbsolutePath());
        } catch (IOException e) {
            Log.e(TAG, "Failed to open output file", e);
        }


        isRecording = true;
        worker = new Thread(() -> {
            byte[] buf = new byte[3200]; // ~100ms at 16k/16-bit/mono
            while (isRecording && record != null) {
                int read = record.read(buf, 0, buf.length);
                if (read > 0) {
                    String b64 = Base64.encodeToString(buf, 0, read, Base64.NO_WRAP);
                    if (sender != null) sender.onBase64Chunk(b64);

                    // Ghi thẳng PCM xuống file để debug
                    if (fos != null) {
                        try {
                            fos.write(buf, 0, read);
                        } catch (IOException e) {
                            Log.e(TAG, "File write error", e);
                        }
                    }
                }
            }
        }, "MicStreamer");
        worker.start();
    }

    public void stop() {
        isRecording = false;
        if (worker != null) {
            try { worker.join(200); } catch (InterruptedException ignored) {}
            worker = null;
        }
        if (record != null) {
            try { record.stop(); } catch (Exception ignored) {}
            try { record.release(); } catch (Exception ignored) {}
            record = null;
        }
        if (fos != null) {
            try { fos.close(); } catch (IOException ignored) {}
            fos = null;
        }
    }
}

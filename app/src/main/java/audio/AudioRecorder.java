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


public class

AudioRecorder {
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

    public AudioRecorder(Context ctx, ChunkSender sender) {
        this.context = ctx.getApplicationContext();
        this.sender = sender;
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    public void start() {
        if (isRecording) return; // Nếu đang ghi âm rồi thì không bắt đầu lại

        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT);
        // Hỏi hệ thống xem cần buffer bao nhiêu để ghi âm mượt mà

        if (minBuf == AudioRecord.ERROR || minBuf == AudioRecord.ERROR_BAD_VALUE) {
            minBuf = SAMPLE_RATE; // safe fallback
        }

        // Khởi tạo đối tượng ghi âm
        record = new AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                minBuf
        );

        try {
            // Bật chế độ ghi âm và chuyển dữ liệu âm thanh vào buffer nội bộ
            record.startRecording();
        } catch (IllegalStateException e) { // Lỗi nếu micro bận hoặc chưa được permission
            Log.e(TAG, "startRecording failed", e);
            return;
        }

        isRecording = true;
        worker = new Thread(() -> {
            // âm thanh được chia thành nhiều chunk cứ mỗi 0.1s (100ms)
            // từ đó tạo nên mảng buffer âm thanh thô với độ dài 3200 tương ứng với 3200 bytes
            byte[] buf = new byte[3200];
            while (isRecording && record != null) { // Nếu như vẫn đang ghi âm
                int read = record.read(buf, 0, buf.length); // Đọc dữ liệu từ buffer nội bộ
                if (read > 0 && sender != null) {
                    String b64 = Base64.encodeToString(buf, 0, read, Base64.NO_WRAP);
                    // Chuyển bit nhị phân thành dạng chuỗi ký tự base64

                    sender.onBase64Chunk(b64); // Gửi chuỗi ký tự đi để xử lý tiếp
                }
            }
        }, "MicStreamer");
        worker.start();
        // Tạo luồng mới và bắt đẩu ghi âm
    }

    public void stop(@Nullable Runnable onStopped) {
        isRecording = false;
        if (worker != null) { // Nếu vẫn đang ghi âm
            new Thread(() -> { // Tạo 1 thread mới để xử lý dừng an toàn
                try { worker.join(); } catch (InterruptedException ignored) {} // worker chờ cho thread kết thúc
                worker = null; // giải phóng worker

                if (record != null) { // nếu record(AudioRecord) vẫn đang ghi âm
                    try { record.stop(); } catch (Exception ignored) {} // dừng ghi âm
                    try { record.release(); } catch (Exception ignored) {} //
                    record = null; // giải phóng object record
                }

                if (onStopped != null) onStopped.run();
                // Nếu mà biến/hàm(lambda) onStopped khác null thì gọi hàm run() để thực thi
            }).start(); // bắt đầu thực thi thread này
        }
    }

}

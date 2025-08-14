package vn.cmcati.voicecallgpt.screens.mainscreen;

import android.Manifest;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.text.method.ScrollingMovementMethod;
import android.util.Log;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;

import vn.cmcati.voicecallgpt.R;
import audio.AudioRecorder;
import WebSocket.WebSocketClient;

public class MainActivity extends AppCompatActivity implements WebSocketClient.UiCallback {

    private static final String TAG = "MainActivity";

    private static final String REALTIME_URL = "wss://api.openai.com/v1/realtime?model=gpt-4o-realtime-preview";
    private static final String API_KEY = "***REMOVED***";

    private ImageButton micBtn;
    private TextView tvRecordedText;
    private TextView tvBotAnswer;

    private WebSocketClient wsClient;
    private AudioRecorder recorder;

    private AudioTrack track;
    private boolean recording = false;
    private String lastUserText = "";

    private final ActivityResultLauncher<String> micPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) startStreaming();
            });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        micBtn = findViewById(R.id.btnMic);
        tvRecordedText = findViewById(R.id.tvRecordedText);
        tvBotAnswer = findViewById(R.id.tvBotAnswer);

        tvRecordedText.setMovementMethod(new ScrollingMovementMethod());

        wsClient = new WebSocketClient(REALTIME_URL, API_KEY, this);
        wsClient.connect();

        recorder = new AudioRecorder(this, b64 -> {
            // debug log để chắc chắn chunk được gửi
            Log.d(TAG, "sendAppend chunk len=" + (b64 == null ? 0 : b64.length()));
            wsClient.sendAppend(b64);
        });

        micBtn.setOnClickListener(v -> toggleMic());
    }

    private void toggleMic() {
        if (track == null) ensureTrack();

        if (!recording) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO);
                return;
            }
            startStreaming();
        } else {
            stopStreamingAndAskForResponse();
        }
    }

    private void startStreaming() {
        lastUserText = "";
        if (!wsClient.isConnected()) wsClient.connect();

        // reset UI
        runOnUiThread(() -> {
            tvBotAnswer.setText(""); // Xóa câu trả lời cũ
            tvRecordedText.setText(""); // Xóa câu hỏi cũ
        });

        recording = true;
        micBtn.setImageResource(R.drawable.icon_stop);
        recorder.start();
    }

    private void stopStreamingAndAskForResponse() {
        if (recorder == null || wsClient == null) return;

        // Dừng ghi âm, callback khi thực sự dừng xong
        recorder.stop(() -> {
            // kiểm tra buffer đã đủ 100ms chưa
            int durationMs = recorder.getBufferedDurationMs();
            if (durationMs < 100) {
                Log.w(TAG, "Audio buffer too short: " + durationMs + "ms, skipping commit.");
                runOnUiThread(() -> tvRecordedText.setText("(Giọng nói quá ngắn, vui lòng nói dài hơn)"));
            } else {
                wsClient.sendCommit();
                wsClient.sendResponseCreate();
            }

            // Cập nhật UI
            runOnUiThread(() -> {
                tvRecordedText.setText(lastUserText.isEmpty() ? "Bấm vào mic để đặt câu hỏi!" : lastUserText);
                micBtn.setImageResource(R.drawable.icon_mic);
            });

            recording = false;
        });
    }


    private void ensureTrack() {
        if (track != null) return;
        int sr = 16000;
        int minBuf = AudioTrack.getMinBufferSize(sr,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        track = new AudioTrack(
                AudioManager.STREAM_MUSIC,
                sr,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                Math.max(minBuf, sr * 2),
                AudioTrack.MODE_STREAM
        );
        track.play();
    }

    private void releaseTrack() {
        if (track != null) {
            try { track.stop(); } catch (Exception ignored) {}
            try { track.release(); } catch (Exception ignored) {}
            track = null;
        }
    }

    // ---- UiCallback implementation ----
    @Override
    public void onUserTextDelta(String delta) {
        // update transcript as it arrives
        lastUserText = lastUserText + delta;
        runOnUiThread(() -> tvRecordedText.setText(lastUserText));
        Log.d(TAG, "onUserTextDelta: " + delta);
    }

    @Override
    public void onBotTextDelta(String delta) {
        runOnUiThread(() -> tvBotAnswer.append(delta));
        Log.d(TAG, "onBotTextDelta: " + delta);
    }

    @Override
    public void onBotTextCompleted() {
        runOnUiThread(() -> tvBotAnswer.append("\n"));
        Log.d(TAG, "onBotTextCompleted");
    }

    @Override
    public void onAudioDelta(byte[] pcm16) {
        if (pcm16 == null || pcm16.length == 0) {
            Log.d(TAG, "onAudioDelta empty");
            return;
        }
        ensureTrack();
        try {
            track.write(pcm16, 0, pcm16.length);
        } catch (Exception e) {
            Log.e(TAG, "track.write failed", e);
        }
    }

    @Override
    public void onResponseCompleted() {
        // bot done — enable mic for next turn if you want
        runOnUiThread(() -> {
            micBtn.setImageResource(R.drawable.icon_mic);
        });
        Log.d(TAG, "onResponseCompleted");
    }

    @Override
    public void onConnectionStateChanged(boolean connected) {
        Log.d(TAG, "WS connected=" + connected);
    }

    @Override
    public void onError(String message, Throwable t) {
        Log.e(TAG, message, t);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        if (recorder != null) {
            // Dừng ghi âm và đợi thread hoàn tất
            recorder.stop(() -> {
                // Sau khi worker kết thúc, có thể release AudioTrack
                releaseTrack();
            });
        } else {
            releaseTrack();
        }

        if (wsClient != null) wsClient.disconnect();
    }

}

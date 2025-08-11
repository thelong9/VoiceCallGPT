package vn.cmcati.voicecallgpt.screens.mainscreen;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import java.io.File;

import audio.AudioRecorder;
import vn.cmcati.voicecallgpt.R;

public class MainActivity extends AppCompatActivity implements AudioRecorder.AudioRecorderCallback {

    private TextView tvRecordedText, tvBotGreeting;
    private ImageButton btnMic, btnSend;
    private AudioRecorder audioRecorder;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        // Ánh xạ view từ layout
        tvRecordedText = findViewById(R.id.tvRecordedText);
        tvBotGreeting = findViewById(R.id.tvBotGreeting);
        btnMic = findViewById(R.id.btnMic);
        btnSend = findViewById(R.id.btnSend);

        // Khởi tạo AudioRecorder
        audioRecorder = new AudioRecorder(this, this);

        // Xử lý nhấn nút Mic
        btnMic.setOnClickListener(v -> audioRecorder.startRecording());
    }

    @Override
    public void onTextRecognized(String text, File savedFile) {
        // Khi AudioRecorder nhận diện xong text
        tvRecordedText.setText(text);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        audioRecorder.handleActivityResult(requestCode, resultCode, data);
    }
}
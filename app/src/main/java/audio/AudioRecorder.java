package audio;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.speech.RecognizerIntent;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;

public class AudioRecorder {

    public static final int REQUEST_CODE_SPEECH_INPUT = 1;

    private Activity activity;
    private AudioRecorderCallback callback;

    public interface AudioRecorderCallback {
        void onTextRecognized(String text, File savedFile);
    }

    public AudioRecorder(Activity activity, AudioRecorderCallback callback) {
        this.activity = activity;
        this.callback = callback;
    }

    public void startRecording() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault());
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "Hi Speak Something");

        try {
            activity.startActivityForResult(intent, REQUEST_CODE_SPEECH_INPUT);
        } catch (Exception e) {
            Toast.makeText(activity, " " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    public void handleActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        if (requestCode == REQUEST_CODE_SPEECH_INPUT && resultCode == Activity.RESULT_OK && data != null) {
            ArrayList<String> result = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (result != null && !result.isEmpty()) {
                String recognizedText = result.get(0);

                // Lưu vào file tạm trong cache
                File savedFile = saveTextToCache(activity, recognizedText);

                // Gọi callback trả về text + file
                if (callback != null) {
                    callback.onTextRecognized(recognizedText, savedFile);
                }
            }
        }
    }

    private File saveTextToCache(Context context, String text) {
        File cacheDir = context.getCacheDir();
        File textFile = new File(cacheDir, "voice_content.txt");

        try (FileOutputStream fos = new FileOutputStream(textFile)) {
            fos.write(text.getBytes());
            fos.flush();
        } catch (IOException e) {
            Log.e("AudioRecorder", "Error saving text to cache", e);
        }

        return textFile;
    }
}

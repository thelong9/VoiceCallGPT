package WebSocket;

import android.util.Base64;
import android.util.Log;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.TimeUnit;

import okhttp3.Headers;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

public class WebSocketClient extends WebSocketListener {
    public interface UiCallback {
        void onUserTextDelta(String delta);
        void onBotTextDelta(String delta);
        void onBotTextCompleted();
        void onAudioDelta(byte[] pcm16);
        void onResponseCompleted();
        void onConnectionStateChanged(boolean connected);
        void onError(String message, Throwable t);
    }

    private boolean connected = false;
    private static final String TAG = "WSClient";

    private final OkHttpClient client;
    private final String url;
    private final String apiKey;
    private final UiCallback uiCallback;

    private WebSocket ws;

    public WebSocketClient(String url, String apiKey, UiCallback uiCallback) {
        this.url = url;
        this.apiKey = apiKey;
        this.uiCallback = uiCallback;
        this.client = new OkHttpClient.Builder()
                .readTimeout(0, TimeUnit.MILLISECONDS) // keep streaming
                .build();
    }

    public void connect() {
        if (ws != null) return;
        Request req = new Request.Builder()
                .url(url)
                .header("Authorization", "Bearer " + apiKey)
                .header("OpenAI-Beta", "realtime=v1")
                .build();
        ws = client.newWebSocket(req, this);
    }

    public boolean isConnected() {
        return connected;
    }

    public void disconnect() {
        if (ws != null) {
            try { ws.close(1000, "bye"); } catch (Exception ignored) {}
            ws = null;
        }
    }

    // ---- Outgoing ----
    public void sendAppend(String audioBase64NoPrefix) {
        if (!isConnected()) return;
        try {
            JSONObject o = new JSONObject();
            o.put("type", "input_audio_buffer.append");
            o.put("audio", audioBase64NoPrefix);
            ws.send(o.toString());
        } catch (JSONException e) {
            if (uiCallback != null) uiCallback.onError("sendAppend JSON error", e);
        }
    }

    public void sendCommit() {
        if (!isConnected()) return;
        try {
            JSONObject o = new JSONObject();
            o.put("type", "input_audio_buffer.commit");
            ws.send(o.toString());
        } catch (JSONException e) {
            if (uiCallback != null) uiCallback.onError("sendCommit JSON error", e);
        }
    }

    public void sendResponseCreate() {
        if (!isConnected()) return;
        try {
            JSONObject response = new JSONObject();
            response.put("modalities", new JSONArray().put("text").put("audio"));
            response.put("instructions", "Hãy nghe và phiên âm giọng nói của tôi, sau đó trả lời hoàn toàn bằng tiếng Việt, ngắn gọn, dễ hiểu.");

            JSONObject o = new JSONObject();
            o.put("type", "response.create");
            o.put("response", response);

            ws.send(o.toString());
        } catch (JSONException e) {
            if (uiCallback != null) uiCallback.onError("sendResponseCreate JSON error", e);
        }
    }

    // ---- Incoming ----
    @Override
    public void onOpen(@NonNull WebSocket webSocket, @NonNull Response response) {
        connected = true;
        Log.d(TAG, "WS opened");
        if (uiCallback != null) uiCallback.onConnectionStateChanged(true);
    }

    @Override
    public void onMessage(@NonNull WebSocket webSocket, @NonNull String text) {
        Log.d(TAG, "WS recv: " + text);
        try {
            JSONObject obj = new JSONObject(text);
            String type = obj.optString("type", "");

            switch (type) {
//                // --- User audio transcription ---
//                case "response.input_audio_transcription.delta":
//                case "response.audio_transcript.delta": {
//                    String delta = obj.optString("delta", "");
//                    if (uiCallback != null) uiCallback.onUserTextDelta(delta);
//                    break;
//                }
//                case "response.audio_transcript.done": {
//                    String transcript = obj.optString("transcript", "");
//                    if (uiCallback != null) uiCallback.onUserTextDelta(transcript);
//                    break;
//                }

                // --- Bot text streaming ---
                case "response.output_text.delta":
                case "text.delta": {
                    String delta = obj.optString("delta", obj.optString("text", ""));
                    if (uiCallback != null) uiCallback.onBotTextDelta(delta);
                    break;
                }

                // --- Bot audio streaming ---
                case "response.audio.delta":
                case "audio.delta": {
                    String b64 = obj.optString("audio", obj.optString("delta", null));
                    if (b64 != null && !b64.isEmpty() && uiCallback != null) {
                        byte[] pcm = Base64.decode(b64, Base64.NO_WRAP);
                        uiCallback.onAudioDelta(pcm);
                    }
                    break;
                }

                // --- Bot content part (text + audio) ---
                case "response.content_part.done": {
                    JSONObject part = obj.optJSONObject("part");
                    if (part != null) {
                        // text
                        String textPart = part.optString("transcript", "");
                        if (!textPart.isEmpty() && uiCallback != null) uiCallback.onBotTextDelta(textPart);

                        // audio
                        String b64 = part.optString("audio", "");
                        if (!b64.isEmpty() && uiCallback != null) {
                            byte[] pcm = Base64.decode(b64, Base64.NO_WRAP);
                            uiCallback.onAudioDelta(pcm);
                        }
                    }
                    break;
                }

                // --- Bot finished audio ---
                case "response.audio.done":
                    // audio playback hoàn tất, có thể log hoặc reset trạng thái
                    break;

                // --- Entire response completed ---
                case "response.completed":
                case "response.done": {
                    if (uiCallback != null) uiCallback.onResponseCompleted();
                    break;
                }

                default:
                    Log.v(TAG, "Unhandled WS type: " + type);
            }

        } catch (JSONException e) {
            Log.e(TAG, "onMessage parse error", e);
            if (uiCallback != null) uiCallback.onError("onMessage parse error", e);
        }
    }


    @Override
    public void onFailure(@NonNull WebSocket webSocket, @NonNull Throwable t, Response response) {
        Log.e(TAG, "WS failure", t);
        connected = false;
        if (uiCallback != null) uiCallback.onError("WS failure", t);
        ws = null;
        if (uiCallback != null) uiCallback.onConnectionStateChanged(false);
    }

    @Override
    public void onClosed(@NonNull WebSocket webSocket, int code, @NonNull String reason) {
        connected = false;
        Log.d(TAG, "WS closed: " + code + ", " + reason);
        ws = null;
        if (uiCallback != null) uiCallback.onConnectionStateChanged(false);
    }
}

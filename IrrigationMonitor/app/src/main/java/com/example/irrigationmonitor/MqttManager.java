package com.example.irrigationmonitor;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.hivemq.client.mqtt.MqttClient;
import com.hivemq.client.mqtt.datatypes.MqttQos;
import com.hivemq.client.mqtt.mqtt3.Mqtt3AsyncClient;
import com.hivemq.client.mqtt.mqtt3.message.publish.Mqtt3Publish;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public class MqttManager {

    private static final String TAG         = "MqttManager";
    static final String BROKER_HOST         = "broker.hivemq.com";
    private static final int BROKER_PORT    = 1883;
    private static final String CLIENT_ID   = "android-riego-" + UUID.randomUUID();

    public static final String TOPIC_DATA       = "riego/proyecto123/esp32/data";
    public static final String TOPIC_STATUS     = "riego/proyecto123/esp32/status";
    public static final String TOPIC_BOMBA_EVT  = "riego/proyecto123/esp32/bomba";
    public static final String TOPIC_CMD_BOMBA  = "riego/proyecto123/app/comando/bomba";
    public static final String TOPIC_CMD_MODO   = "riego/proyecto123/app/comando/modo";
    public static final String TOPIC_CMD_UMBRAL = "riego/proyecto123/app/comando/umbral";

    public interface Listener {
        void onConnected();
        void onDisconnected();
        void onError(String message);
        void onMessage(String topic, String payload);
    }

    private Mqtt3AsyncClient client;
    private Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public void setListener(Listener l) {
        this.listener = l;
    }

    public void connect() {
        client = MqttClient.builder()
                .useMqttVersion3()
                .serverHost(BROKER_HOST)
                .serverPort(BROKER_PORT)
                .identifier(CLIENT_ID)
                .automaticReconnectWithDefaultConfig()
                .addConnectedListener(ctx -> {
                    Log.d(TAG, "Conectado a " + BROKER_HOST);
                    subscribeAll();
                    post(() -> { if (listener != null) listener.onConnected(); });
                })
                .addDisconnectedListener(ctx -> {
                    Log.d(TAG, "Desconectado: " + ctx.getCause().getMessage());
                    post(() -> { if (listener != null) listener.onDisconnected(); });
                })
                .buildAsync();

        client.connectWith()
                .willPublish()
                    .topic(TOPIC_STATUS)
                    .payload("offline".getBytes(StandardCharsets.UTF_8))
                    .retain(true)
                    .qos(MqttQos.AT_LEAST_ONCE)
                    .applyWillPublish()
                .send()
                .whenComplete((connAck, ex) -> {
                    if (ex != null) {
                        Log.e(TAG, "Error de conexión", ex);
                        post(() -> { if (listener != null) listener.onError(ex.getMessage()); });
                    }
                });
    }

    private void subscribeAll() {
        String[] topics = { TOPIC_DATA, TOPIC_STATUS, TOPIC_BOMBA_EVT };
        for (String t : topics) {
            client.subscribeWith()
                    .topicFilter(t)
                    .qos(MqttQos.AT_LEAST_ONCE)
                    .callback(this::onPublish)
                    .send()
                    .whenComplete((subAck, ex) -> {
                        if (ex != null) Log.e(TAG, "Suscripción fallida: " + t, ex);
                        else Log.d(TAG, "Suscrito a: " + t);
                    });
        }
    }

    private void onPublish(Mqtt3Publish pub) {
        String topic   = pub.getTopic().toString();
        String payload = toUtf8(pub.getPayload().orElse(null));
        Log.d(TAG, "RX " + topic + " = " + payload);
        post(() -> { if (listener != null) listener.onMessage(topic, payload); });
    }

    public void publish(String topic, String payload) {
        if (client == null) return;
        client.publishWith()
                .topic(topic)
                .payload(payload.getBytes(StandardCharsets.UTF_8))
                .qos(MqttQos.AT_LEAST_ONCE)
                .send()
                .whenComplete((pub, ex) -> {
                    if (ex != null) Log.e(TAG, "Publish fallido: " + topic, ex);
                });
    }

    public void disconnect() {
        if (client != null) client.disconnect();
    }

    private void post(Runnable r) {
        mainHandler.post(r);
    }

    private static String toUtf8(ByteBuffer bb) {
        if (bb == null) return "";
        byte[] bytes = new byte[bb.remaining()];
        bb.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}

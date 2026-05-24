package com.example.irrigationmonitor;

import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;

public class MainActivity extends AppCompatActivity implements MqttManager.Listener {

    private static final String TAG = "MainActivity";

    private TextView tvEstado;
    private TextView tvHumSuelo, tvTemp, tvHumAire, tvLuz;
    private TextView tvBombaEstado, tvModoActual, tvUmbralActual;
    private Switch swBomba;
    private RadioGroup rgModo;
    private RadioButton rbAuto, rbManual;
    private EditText etUmbral;
    private Button btnEnviarUmbral;

    private MqttManager mqtt;
    private final Gson gson = new Gson();

    private boolean updatingFromServer = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        setupListeners();

        mqtt = new MqttManager();
        mqtt.setListener(this);
        mqtt.connect();
    }

    private void bindViews() {
        tvEstado        = findViewById(R.id.tvEstado);
        tvHumSuelo      = findViewById(R.id.tvHumSuelo);
        tvTemp          = findViewById(R.id.tvTemp);
        tvHumAire       = findViewById(R.id.tvHumAire);
        tvLuz           = findViewById(R.id.tvLuz);
        tvBombaEstado   = findViewById(R.id.tvBombaEstado);
        tvModoActual    = findViewById(R.id.tvModoActual);
        tvUmbralActual  = findViewById(R.id.tvUmbralActual);
        swBomba         = findViewById(R.id.swBomba);
        rgModo          = findViewById(R.id.rgModo);
        rbAuto          = findViewById(R.id.rbAuto);
        rbManual        = findViewById(R.id.rbManual);
        etUmbral        = findViewById(R.id.etUmbral);
        btnEnviarUmbral = findViewById(R.id.btnEnviarUmbral);

        swBomba.setEnabled(false);
    }

    private void setupListeners() {
        swBomba.setOnCheckedChangeListener((btn, isChecked) -> {
            if (updatingFromServer) return;
            String payload = isChecked ? "ON" : "OFF";
            mqtt.publish(MqttManager.TOPIC_CMD_BOMBA, payload);
            Toast.makeText(this, "Bomba → " + payload, Toast.LENGTH_SHORT).show();
        });

        rgModo.setOnCheckedChangeListener((group, checkedId) -> {
            if (updatingFromServer) return;
            if (checkedId == R.id.rbManual) {
                swBomba.setEnabled(true);
                mqtt.publish(MqttManager.TOPIC_CMD_MODO, "manual");
                Toast.makeText(this, "Modo → manual", Toast.LENGTH_SHORT).show();
            } else {
                swBomba.setEnabled(false);
                mqtt.publish(MqttManager.TOPIC_CMD_MODO, "auto");
                Toast.makeText(this, "Modo → auto", Toast.LENGTH_SHORT).show();
            }
        });

        btnEnviarUmbral.setOnClickListener(v -> {
            String txt = etUmbral.getText().toString().trim();
            if (txt.isEmpty()) {
                Toast.makeText(this, "Ingresa un umbral 0-100", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                int u = Integer.parseInt(txt);
                if (u < 0 || u > 100) {
                    Toast.makeText(this, "Umbral fuera de rango (0-100)", Toast.LENGTH_SHORT).show();
                    return;
                }
                mqtt.publish(MqttManager.TOPIC_CMD_UMBRAL, String.valueOf(u));
                Toast.makeText(this, "Umbral → " + u + " %", Toast.LENGTH_SHORT).show();
            } catch (NumberFormatException e) {
                Toast.makeText(this, "Número inválido", Toast.LENGTH_SHORT).show();
            }
        });
    }

    // ── Callbacks MQTT ──────────────────────────────────────────────────────────

    @Override
    public void onConnected() {
        tvEstado.setText("Estado: MQTT conectado (esperando ESP32…)");
    }

    @Override
    public void onDisconnected() {
        tvEstado.setText("Estado: MQTT desconectado");
    }

    @Override
    public void onError(String message) {
        Log.e(TAG, "Error MQTT: " + message);
        Toast.makeText(this, "MQTT: " + message, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onMessage(String topic, String payload) {
        Log.d(TAG, "RX " + topic + " = " + payload);
        switch (topic) {
            case MqttManager.TOPIC_DATA:
                handleData(payload);
                break;
            case MqttManager.TOPIC_STATUS:
                handleStatus(payload);
                break;
        }
    }

    private void handleStatus(String payload) {
        if ("online".equalsIgnoreCase(payload)) {
            tvEstado.setText("Estado: ESP32 ONLINE");
        } else {
            tvEstado.setText("Estado: ESP32 OFFLINE");
        }
    }

    private void handleData(String payload) {
        try {
            SensorData d = gson.fromJson(payload, SensorData.class);
            if (d == null) return;

            tvHumSuelo.setText(String.format("%.1f %%", d.humedadSuelo));
            tvTemp.setText(String.format("%.1f °C", d.temperatura));
            tvHumAire.setText(String.format("%.1f %%", d.humedadAire));
            tvLuz.setText(String.format("%.1f %%", d.nivelLuz));
            tvBombaEstado.setText("Bomba: " + (d.bomba ? "ON" : "OFF"));
            tvModoActual.setText("Modo actual: " + (d.modo != null ? d.modo : "?"));
            tvUmbralActual.setText("Umbral actual: " + d.umbral + " %");

            updatingFromServer = true;
            try {
                if ("manual".equalsIgnoreCase(d.modo)) {
                    if (!rbManual.isChecked()) rbManual.setChecked(true);
                    swBomba.setEnabled(true);
                } else {
                    if (!rbAuto.isChecked()) rbAuto.setChecked(true);
                    swBomba.setEnabled(false);
                }
                if (swBomba.isChecked() != d.bomba) swBomba.setChecked(d.bomba);
            } finally {
                updatingFromServer = false;
            }

        } catch (JsonSyntaxException e) {
            Log.e(TAG, "JSON malformado: " + payload, e);
        }
    }

    @Override
    protected void onDestroy() {
        if (mqtt != null) mqtt.disconnect();
        super.onDestroy();
    }
}

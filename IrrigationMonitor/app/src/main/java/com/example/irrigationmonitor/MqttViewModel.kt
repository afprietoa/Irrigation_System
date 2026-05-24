package com.example.irrigationmonitor

import android.util.Log
import androidx.lifecycle.ViewModel
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class MqttViewModel : ViewModel(), MqttManager.Listener {

    private val TAG = "MqttViewModel"
    private val gson = Gson()
    private val mqtt = MqttManager()

    private val _sensorData = MutableStateFlow<SensorData?>(null)
    val sensorData: StateFlow<SensorData?> = _sensorData.asStateFlow()

    private val _esp32Online = MutableStateFlow(false)
    val esp32Online: StateFlow<Boolean> = _esp32Online.asStateFlow()

    private val _mqttConnected = MutableStateFlow(false)
    val mqttConnected: StateFlow<Boolean> = _mqttConnected.asStateFlow()

    private val _lastUpdate = MutableStateFlow(0L)
    val lastUpdate: StateFlow<Long> = _lastUpdate.asStateFlow()

    private val _tempHistory = MutableStateFlow<List<Float>>(emptyList())
    val tempHistory: StateFlow<List<Float>> = _tempHistory.asStateFlow()

    private val _humHistory = MutableStateFlow<List<Float>>(emptyList())
    val humHistory: StateFlow<List<Float>> = _humHistory.asStateFlow()

    private val _pumpOnTicks = MutableStateFlow(0)
    val pumpOnTicks: StateFlow<Int> = _pumpOnTicks.asStateFlow()

    private val _pumpOffTicks = MutableStateFlow(0)
    val pumpOffTicks: StateFlow<Int> = _pumpOffTicks.asStateFlow()

    init {
        mqtt.setListener(this)
        mqtt.connect()
    }

    fun setBomba(on: Boolean)  = mqtt.publish(MqttManager.TOPIC_CMD_BOMBA,  if (on) "ON" else "OFF")
    fun setModo(auto: Boolean) = mqtt.publish(MqttManager.TOPIC_CMD_MODO,   if (auto) "auto" else "manual")
    fun setUmbral(value: Int)  = mqtt.publish(MqttManager.TOPIC_CMD_UMBRAL, value.toString())

    override fun onConnected()            { _mqttConnected.value = true  }
    override fun onDisconnected()         { _mqttConnected.value = false }
    override fun onError(message: String) { Log.e(TAG, "MQTT: $message") }

    override fun onMessage(topic: String, payload: String) {
        when (topic) {
            MqttManager.TOPIC_DATA   -> parseData(payload)
            MqttManager.TOPIC_STATUS -> _esp32Online.value = payload.equals("online", ignoreCase = true)
        }
    }

    private fun parseData(payload: String) {
        try {
            val d = gson.fromJson(payload, SensorData::class.java) ?: return
            _sensorData.value = d
            _lastUpdate.value  = System.currentTimeMillis()
            _tempHistory.value = (_tempHistory.value + d.temperatura).takeLast(20)
            _humHistory.value  = (_humHistory.value  + d.humedadSuelo).takeLast(20)
            if (d.bomba) _pumpOnTicks.value++ else _pumpOffTicks.value++
        } catch (e: Exception) {
            Log.e(TAG, "Parse error", e)
        }
    }

    override fun onCleared() {
        mqtt.disconnect()
        super.onCleared()
    }
}

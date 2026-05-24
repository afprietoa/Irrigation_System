package com.example.irrigationmonitor;

import com.google.gson.annotations.SerializedName;

public class SensorData {
    @SerializedName("humedad_suelo")
    public float humedadSuelo;

    @SerializedName("temperatura")
    public float temperatura;

    @SerializedName("humedad_aire")
    public float humedadAire;

    @SerializedName("nivel_luz")
    public float nivelLuz;

    @SerializedName("bomba")
    public boolean bomba;

    @SerializedName("modo")
    public String modo;

    @SerializedName("umbral")
    public int umbral;
}

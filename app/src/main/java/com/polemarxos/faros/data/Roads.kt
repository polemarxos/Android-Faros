package com.polemarxos.faros.data

/** Snow at one grid point (Open-Meteo): snow on the ground now and new snow expected in the next 24 h. */
data class SnowCell(val lat: Double, val lon: Double, val depthCm: Double, val next24Cm: Double)

/** A live video stream of a mountain or ski resort (list kept up to date every hour in cams/live.json). */
/** A live stream. [youtube] = video id of an embeddable YouTube stream (plays inside Faros); otherwise [url] is the owner's page. */
data class LiveCam(val name: String, val nameEl: String, val lat: Double, val lon: Double, val url: String, val live: Boolean,
                   val youtube: String? = null, val channel: String = "", val place: String = "")

/** A public webcam (Windy Webcams). The image link expires after ~10 minutes, so it is fetched fresh when shown. */
data class Webcam(val id: String, val title: String, val city: String, val lat: Double, val lon: Double, val updated: Long)

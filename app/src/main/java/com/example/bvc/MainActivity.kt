package com.example.bvc

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import io.livekit.android.LiveKit
import io.livekit.android.room.Room
import io.livekit.android.room.track.RemoteAudioTrack
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private val me = "Steve"
    private lateinit var room: Room
    private lateinit var info: TextView
    private lateinit var ip: EditText
    private lateinit var connect: Button
    private var micOn = true

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) join() else info.text = "Izin mikrofon ditolak"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        room = LiveKit.create(applicationContext)
        ip = EditText(this).apply { hint = "IP PC, contoh 192.168.1.10" }
        info = TextView(this).apply { text = "Belum terhubung"; textSize = 18f }
        connect = Button(this).apply { text = "Masuk sebagai $me" }
        val mute = Button(this).apply { text = "Mute mik" }

        connect.setOnClickListener {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) join()
            else askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
        mute.setOnClickListener {
            lifecycleScope.launch {
                micOn = !micOn
                room.localParticipant.setMicrophoneEnabled(micOn)
                mute.text = if (micOn) "Mute mik" else "Unmute mik"
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 160, 48, 48)
            listOf(ip, connect, mute, info).forEach { addView(it) }
        })
    }

    private suspend fun get(url: String): JSONObject = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection().apply { connectTimeout = 3000; readTimeout = 3000 }
        JSONObject(c.getInputStream().bufferedReader().use { it.readText() })
    }

    private fun join() {
        val host = ip.text.toString().trim()
        connect.isEnabled = false
        lifecycleScope.launch {
            try {
                val token = get("http://$host:3000/token?name=$me").getString("token")
                room.connect("ws://$host:7880", token)
                room.localParticipant.setMicrophoneEnabled(micOn)
            } catch (e: Exception) {
                info.text = "Gagal: ${e.message}"
                room.disconnect()
                connect.isEnabled = true
                return@launch
            }
            while (true) {
                updateVolumes(host)
                delay(300)
            }
        }
    }

    private suspend fun updateVolumes(host: String) {
        // Jika data jarak gagal diambil, semua suara dibisukan
        val list = try {
            get("http://$host:3000/nearby").getJSONObject("tes").getJSONObject("players").getJSONArray(me)
        } catch (e: Exception) {
            null
        }
        val volumes = mutableMapOf<String, Double>()
        if (list != null) for (i in 0 until list.length()) {
            val p = list.getJSONObject(i)
            volumes[p.getString("name")] = p.getDouble("volume")
        }
        val lines = room.remoteParticipants.values.map { participant ->
            val name = participant.identity?.value ?: "?"
            val volume = volumes[name] ?: 0.0
            participant.audioTrackPublications.forEach { (_, track) ->
                (track as? RemoteAudioTrack)?.setVolume(volume)
            }
            "$name: volume $volume"
        }
        info.text = if (lines.isEmpty()) "Menunggu pemain lain" else lines.joinToString("\n")
    }

    override fun onDestroy() {
        room.disconnect()
        room.release()
        super.onDestroy()
    }
}

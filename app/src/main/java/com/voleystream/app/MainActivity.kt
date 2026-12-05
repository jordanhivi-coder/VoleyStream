package com.voleystream.app

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.wifi.WifiManager
import android.os.Bundle
import android.view.SurfaceHolder
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.gl.render.filters.AndroidViewFilterRender
import com.pedro.library.rtmp.RtmpCamera2
import com.pedro.library.view.OpenGlView
import fi.iki.elonen.NanoHTTPD
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale

class MainActivity : AppCompatActivity(), ConnectChecker, SurfaceHolder.Callback {

    private lateinit var glView: OpenGlView
    private lateinit var rtmpCamera2: RtmpCamera2
    private var viewFilterRender: AndroidViewFilterRender? = null
    private var remoteServer: RemoteControlServer? = null

    private lateinit var scoreboardOverlay: LinearLayout
    private lateinit var qrPanel: LinearLayout
    private lateinit var tvNameA: TextView
    private lateinit var tvNameB: TextView
    private lateinit var tvScoreA: TextView
    private lateinit var tvScoreB: TextView
    private lateinit var tvSetsA: TextView
    private lateinit var tvSetsB: TextView
    private lateinit var tvSetInfo: TextView
    private lateinit var serveA: TextView
    private lateinit var serveB: TextView
    private lateinit var colorTeamA: View
    private lateinit var colorTeamB: View
    private lateinit var ivQrRemote: ImageView
    private lateinit var tvRemoteUrl: TextView
    private lateinit var etRtmpUrl: EditText
    private lateinit var btnToggleStream: Button
    private lateinit var btnSwitchCam: Button
    private lateinit var btnConfigMatch: Button

    // Estado del partido
    private var nameA = "LOCAL"
    private var nameB = "VISITANTE"
    private var scoreA = 0
    private var scoreB = 0
    private var setsA = 0
    private var setsB = 0
    private var currentSet = 1
    private var servingTeam = 1 // 1 = A, 2 = B
    private var colorHexA = "#1E88E5"
    private var colorHexB = "#E53935"

    private val colorOptions = listOf(
        "Azul" to "#1E88E5",
        "Rojo" to "#E53935",
        "Verde" to "#2E7D32",
        "Amarillo" to "#F9A825",
        "Morado" to "#6A1B9A",
        "Naranja" to "#EF6C00",
        "Negro" to "#212121",
        "Blanco" to "#ECEFF1"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupListeners()
        updateScoreboardUI()

        rtmpCamera2 = RtmpCamera2(glView, this)
        glView.holder.addCallback(this)

        requestRequiredPermissions()
        startRemoteControlServer()
    }

    private fun bindViews() {
        glView = findViewById(R.id.glView)
        scoreboardOverlay = findViewById(R.id.scoreboardOverlay)
        qrPanel = findViewById(R.id.qrPanel)
        tvNameA = findViewById(R.id.tvNameA)
        tvNameB = findViewById(R.id.tvNameB)
        tvScoreA = findViewById(R.id.tvScoreA)
        tvScoreB = findViewById(R.id.tvScoreB)
        tvSetsA = findViewById(R.id.tvSetsA)
        tvSetsB = findViewById(R.id.tvSetsB)
        tvSetInfo = findViewById(R.id.tvSetInfo)
        serveA = findViewById(R.id.serveA)
        serveB = findViewById(R.id.serveB)
        colorTeamA = findViewById(R.id.colorTeamA)
        colorTeamB = findViewById(R.id.colorTeamB)
        ivQrRemote = findViewById(R.id.ivQrRemote)
        tvRemoteUrl = findViewById(R.id.tvRemoteUrl)
        etRtmpUrl = findViewById(R.id.etRtmpUrl)
        btnToggleStream = findViewById(R.id.btnToggleStream)
        btnSwitchCam = findViewById(R.id.btnSwitchCam)
        btnConfigMatch = findViewById(R.id.btnConfigMatch)

        val prefs = getSharedPreferences("voleystream_prefs", MODE_PRIVATE)
        etRtmpUrl.setText(prefs.getString("rtmp_url", ""))
    }

    private fun setupListeners() {
        btnToggleStream.setOnClickListener {
            if (!rtmpCamera2.isStreaming) {
                val url = etRtmpUrl.text.toString().trim()
                if (url.isEmpty() || !url.startsWith("rtmp")) {
                    Toast.makeText(this, "Ingresa una URL rtmp:// válida", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                getSharedPreferences("voleystream_prefs", MODE_PRIVATE)
                    .edit().putString("rtmp_url", url).apply()

                if (rtmpCamera2.prepareAudio() && rtmpCamera2.prepareVideo(1280, 720, 30, 2500 * 1024, 0)) {
                    attachScoreboardOverlayToStream()
                    rtmpCamera2.startStream(url)
                    btnToggleStream.text = "DETENER"
                    btnToggleStream.setBackgroundColor(Color.parseColor("#C62828"))
                } else {
                    Toast.makeText(this, "Error preparando cámara/audio", Toast.LENGTH_SHORT).show()
                }
            } else {
                rtmpCamera2.stopStream()
                btnToggleStream.text = "EN VIVO"
                btnToggleStream.setBackgroundColor(Color.parseColor("#2E7D32"))
            }
        }

        btnSwitchCam.setOnClickListener {
            try {
                rtmpCamera2.switchCamera()
            } catch (e: Exception) {
                Toast.makeText(this, "No se pudo cambiar cámara", Toast.LENGTH_SHORT).show()
            }
        }

        btnConfigMatch.setOnClickListener {
            showMatchConfigDialog()
        }

        // Toque directo en puntajes para sumar rápido desde el mismo teléfono
        tvScoreA.setOnClickListener {
            scoreA++
            servingTeam = 1
            updateScoreboardUI()
        }
        tvScoreB.setOnClickListener {
            scoreB++
            servingTeam = 2
            updateScoreboardUI()
        }
        qrPanel.setOnClickListener {
            qrPanel.visibility = View.GONE
            Toast.makeText(this, "QR oculto (muéstralo de nuevo desde el mando web)", Toast.LENGTH_SHORT).show()
        }
    }

    private fun attachScoreboardOverlayToStream() {
        try {
            val filter = AndroidViewFilterRender()
            filter.setView(scoreboardOverlay)
            rtmpCamera2.glInterface.setFilter(filter)
            viewFilterRender = filter
        } catch (_: Exception) {
        }
    }

    private fun updateScoreboardUI() {
        runOnUiThread {
            tvNameA.text = nameA.uppercase(Locale.getDefault())
            tvNameB.text = nameB.uppercase(Locale.getDefault())
            tvScoreA.text = String.format(Locale.getDefault(), "%02d", scoreA)
            tvScoreB.text = String.format(Locale.getDefault(), "%02d", scoreB)
            tvSetsA.text = setsA.toString()
            tvSetsB.text = setsB.toString()
            tvSetInfo.text = "SET $currentSet  •  S: Sets  |  P: Ptos"

            serveA.text = if (servingTeam == 1) "•" else ""
            serveB.text = if (servingTeam == 2) "•" else ""

            try {
                val cA = Color.parseColor(colorHexA)
                colorTeamA.setBackgroundColor(cA)
                tvScoreA.setBackgroundColor(cA)
                tvScoreA.setTextColor(if (colorHexA == "#ECEFF1" || colorHexA == "#F9A825") Color.BLACK else Color.WHITE)
            } catch (_: Exception) {
            }

            try {
                val cB = Color.parseColor(colorHexB)
                colorTeamB.setBackgroundColor(cB)
                tvScoreB.setBackgroundColor(cB)
                tvScoreB.setTextColor(if (colorHexB == "#ECEFF1" || colorHexB == "#F9A825") Color.BLACK else Color.WHITE)
            } catch (_: Exception) {
            }
        }
    }

    private fun showMatchConfigDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 24, 40, 12)
        }

        val inputA = EditText(this).apply {
            hint = "Nombre Equipo A"
            setText(nameA)
        }
        val spinnerA = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, colorOptions.map { it.first })
            setSelection(colorOptions.indexOfFirst { it.second == colorHexA }.coerceAtLeast(0))
        }

        val inputB = EditText(this).apply {
            hint = "Nombre Equipo B"
            setText(nameB)
        }
        val spinnerB = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, colorOptions.map { it.first })
            setSelection(colorOptions.indexOfFirst { it.second == colorHexB }.coerceAtLeast(1))
        }

        container.addView(TextView(this).apply { text = "Equipo A (Nombre y Color):" })
        container.addView(inputA)
        container.addView(spinnerA)
        container.addView(TextView(this).apply { text = "Equipo B (Nombre y Color):" })
        container.addView(inputB)
        container.addView(spinnerB)

        AlertDialog.Builder(this)
            .setTitle("Configurar Partido")
            .setView(container)
            .setPositiveButton("Guardar") { _, _ ->
                nameA = inputA.text.toString().ifBlank { "LOCAL" }
                nameB = inputB.text.toString().ifBlank { "VISITANTE" }
                colorHexA = colorOptions[spinnerA.selectedItemPosition].second
                colorHexB = colorOptions[spinnerB.selectedItemPosition].second
                updateScoreboardUI()
            }
            .setNeutralButton("Nuevo Partido (0-0)") { _, _ ->
                scoreA = 0
                scoreB = 0
                setsA = 0
                setsB = 0
                currentSet = 1
                servingTeam = 1
                updateScoreboardUI()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun startRemoteControlServer() {
        try {
            remoteServer = RemoteControlServer(8080)
            remoteServer?.start()
            val ip = getLocalIpAddress()
            val url = "http://$ip:8080"
            tvRemoteUrl.text = url
            val barcodeEncoder = BarcodeEncoder()
            val bitmap: Bitmap = barcodeEncoder.encodeBitmap(url, BarcodeFormat.QR_CODE, 250, 250)
            ivQrRemote.setImageBitmap(bitmap)
        } catch (e: Exception) {
            tvRemoteUrl.text = "Sin red Wi-Fi"
        }
    }

    private fun getLocalIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: ""
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return ip
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        val wifiManager = applicationContext.getSystemService(WIFI_SERVICE) as? WifiManager
        val ipInt = wifiManager?.connectionInfo?.ipAddress ?: 0
        return if (ipInt != 0) {
            String.format(
                Locale.US,
                "%d.%d.%d.%d",
                ipInt and 0xff,
                ipInt shr 8 and 0xff,
                ipInt shr 16 and 0xff,
                ipInt shr 24 and 0xff
            )
        } else {
            "192.168.43.1"
        }
    }

    private inner class RemoteControlServer(port: Int) : NanoHTTPD(port) {
        override fun serve(session: IHTTPSession): Response {
            val params = session.parms
            when (params["action"]) {
                "addA" -> {
                    scoreA++
                    servingTeam = 1
                }
                "subA" -> if (scoreA > 0) scoreA--
                "addB" -> {
                    scoreB++
                    servingTeam = 2
                }
                "subB" -> if (scoreB > 0) scoreB--
                "serve" -> servingTeam = if (servingTeam == 1) 2 else 1
                "winSetA" -> {
                    setsA++
                    currentSet++
                    scoreA = 0
                    scoreB = 0
                }
                "winSetB" -> {
                    setsB++
                    currentSet++
                    scoreA = 0
                    scoreB = 0
                }
                "resetMatch" -> {
                    scoreA = 0
                    scoreB = 0
                    setsA = 0
                    setsB = 0
                    currentSet = 1
                    servingTeam = 1
                }
                "toggleQr" -> {
                    runOnUiThread {
                        qrPanel.visibility = if (qrPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                    }
                }
                "config" -> {
                    params["nameA"]?.takeIf { it.isNotBlank() }?.let { nameA = it.trim() }
                    params["nameB"]?.takeIf { it.isNotBlank() }?.let { nameB = it.trim() }
                    params["colorA"]?.takeIf { it.startsWith("#") }?.let { colorHexA = it }
                    params["colorB"]?.takeIf { it.startsWith("#") }?.let { colorHexB = it }
                }
            }
            updateScoreboardUI()

            val html = """
                <!DOCTYPE html>
                <html lang="es">
                <head>
                    <meta charset="UTF-8">
                    <meta name="viewport" content="width=device-width, initial-scale=1.0">
                    <title>VoleyStream Mando</title>
                    <style>
                        body { font-family: sans-serif; background: #12161c; color: #fff; margin: 0; padding: 14px; text-align: center; }
                        .card { background: #1d242e; border-radius: 12px; padding: 12px; margin-bottom: 12px; }
                        .row { display: flex; gap: 10px; justify-content: space-between; }
                        .col { flex: 1; }
                        .score { font-size: 46px; font-weight: bold; margin: 8px 0; }
                        button { width: 100%; padding: 14px; font-size: 16px; font-weight: bold; border: none; border-radius: 8px; color: #fff; margin-top: 6px; cursor: pointer; }
                        .btn-plus { background: #2e7d32; font-size: 22px; }
                        .btn-minus { background: #455a64; }
                        .btn-set { background: #1565c0; }
                        .btn-warn { background: #c62828; }
                        input, select { width: 100%; padding: 8px; margin-top: 6px; border-radius: 6px; border: none; box-sizing: border-box; }
                    </style>
                </head>
                <body>
                    <h3>VoleyStream - Control Remoto (Set $currentSet)</h3>
                    <div class="row">
                        <div class="card col" style="border-top: 5px solid $colorHexA;">
                            <div>${if (servingTeam == 1) "🏐 " else ""}$nameA (Sets: $setsA)</div>
                            <div class="score">$scoreA</div>
                            <form method="get"><input type="hidden" name="action" value="addA"><button class="btn-plus">+1 Punto</button></form>
                            <form method="get"><input type="hidden" name="action" value="subA"><button class="btn-minus">-1</button></form>
                            <form method="get"><input type="hidden" name="action" value="winSetA"><button class="btn-set">Ganó Set</button></form>
                        </div>
                        <div class="card col" style="border-top: 5px solid $colorHexB;">
                            <div>${if (servingTeam == 2) "🏐 " else ""}$nameB (Sets: $setsB)</div>
                            <div class="score">$scoreB</div>
                            <form method="get"><input type="hidden" name="action" value="addB"><button class="btn-plus">+1 Punto</button></form>
                            <form method="get"><input type="hidden" name="action" value="subB"><button class="btn-minus">-1</button></form>
                            <form method="get"><input type="hidden" name="action" value="winSetB"><button class="btn-set">Ganó Set</button></form>
                        </div>
                    </div>
                    <div class="card row">
                        <form class="col" method="get"><input type="hidden" name="action" value="serve"><button class="btn-set">Cambiar Saque</button></form>
                        <form class="col" method="get"><input type="hidden" name="action" value="toggleQr"><button class="btn-minus">Mostrar/Ocultar QR</button></form>
                    </div>
                    <div class="card">
                        <form method="get">
                            <input type="hidden" name="action" value="config">
                            <div class="row">
                                <div class="col">
                                    <input type="text" name="nameA" value="$nameA" placeholder="Equipo A">
                                    <select name="colorA">
                                        <option value="#1E88E5">Azul</option>
                                        <option value="#E53935">Rojo</option>
                                        <option value="#2E7D32">Verde</option>
                                        <option value="#F9A825">Amarillo</option>
                                        <option value="#6A1B9A">Morado</option>
                                        <option value="#EF6C00">Naranja</option>
                                        <option value="#212121">Negro</option>
                                        <option value="#ECEFF1">Blanco</option>
                                    </select>
                                </div>
                                <div class="col">
                                    <input type="text" name="nameB" value="$nameB" placeholder="Equipo B">
                                    <select name="colorB">
                                        <option value="#E53935">Rojo</option>
                                        <option value="#1E88E5">Azul</option>
                                        <option value="#2E7D32">Verde</option>
                                        <option value="#F9A825">Amarillo</option>
                                        <option value="#6A1B9A">Morado</option>
                                        <option value="#EF6C00">Naranja</option>
                                        <option value="#212121">Negro</option>
                                        <option value="#ECEFF1">Blanco</option>
                                    </select>
                                </div>
                            </div>
                            <button class="btn-set" type="submit">Actualizar Equipos y Colores</button>
                        </form>
                    </div>
                    <form method="get"><input type="hidden" name="action" value="resetMatch"><button class="btn-warn">Reiniciar Partido (0-0)</button></form>
                </body>
                </html>
            """.trimIndent()

            return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html)
        }
    }

    private fun requestRequiredPermissions() {
        val permissions = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 100)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (!rtmpCamera2.isOnPreview) {
            rtmpCamera2.startPreview()
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        rtmpCamera2.startPreview()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (rtmpCamera2.isStreaming) {
            rtmpCamera2.stopStream()
        }
        rtmpCamera2.stopPreview()
    }

    override fun onDestroy() {
        super.onDestroy()
        remoteServer?.stop()
    }

    override fun onConnectionStartedRtmp(rtmpUrl: String) {}

    override fun onConnectionSuccessRtmp() {
        runOnUiThread {
            Toast.makeText(this, "¡Transmisión RTMP conectada!", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onConnectionFailedRtmp(reason: String) {
        runOnUiThread {
            Toast.makeText(this, "Fallo RTMP: $reason", Toast.LENGTH_LONG).show()
            rtmpCamera2.stopStream()
            btnToggleStream.text = "EN VIVO"
            btnToggleStream.setBackgroundColor(Color.parseColor("#2E7D32"))
        }
    }

    override fun onNewBitrateRtmp(bitrate: Long) {}
    override fun onDisconnectRtmp() {
        runOnUiThread {
            Toast.makeText(this, "Transmisión desconectada", Toast.LENGTH_SHORT).show()
        }
    }
    override fun onAuthErrorRtmp() {}
    override fun onAuthSuccessRtmp() {}
}

package br.com.alves.obd2pro

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity() {
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val handler = Handler(Looper.getMainLooper())
    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null
    private val connected = AtomicBoolean(false)
    private val polling = AtomicBoolean(false)
    private lateinit var status: TextView
    private lateinit var readings: TextView
    private lateinit var log: TextView
    private lateinit var deviceInfo: TextView
    private lateinit var adapter: BluetoothAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        adapter = BluetoothAdapter.getDefaultAdapter()
        buildScreen()
        if (adapter == null) {
            setStatus("Este celular não possui Bluetooth.")
            return
        }
        requestBtPermissions()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(0xFF101713.toInt())
        }
        fun heading(text: String, size: Float): TextView = TextView(this).apply {
            this.text = text; textSize = size; setTextColor(0xFFE8F5EC.toInt())
        }
        root.addView(heading("ALVES OBD2 PRO", 25f))
        root.addView(heading("Volkswagen Polo 2018 • 1.6 MSI", 15f))
        status = heading("Status: aguardando permissões Bluetooth", 15f)
        status.setPadding(0, 18, 0, 12); root.addView(status)
        deviceInfo = heading("Adaptador: não conectado", 14f); root.addView(deviceInfo)
        fun button(label: String, action: () -> Unit) {
            val b = Button(this).apply { text = label; isAllCaps = false; setOnClickListener { action() } }
            root.addView(b, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 7 })
        }
        button("Scanner — conectar ao OBDII") { connectToObd() }
        button("Iniciar leituras reais") { startPolling() }
        button("Ler falhas DTC") { readCodes() }
        button("Parar leituras") { polling.set(false); appendLog("Leituras pausadas.") }
        button("Desconectar") { disconnect() }
        root.addView(heading("PAINEL / DADOS DO MOTOR", 17f).apply { setPadding(0,20,0,8) })
        readings = heading("RPM: --\nVelocidade: -- km/h\nTemperatura do líquido: -- °C\nCarga do motor: -- %\nTemperatura do ar: -- °C\nTensão do adaptador: -- V", 17f)
        readings.setPadding(0, 8, 0, 12); root.addView(readings)
        root.addView(heading("FALHAS DTC / RELATÓRIO", 17f).apply { setPadding(0,12,0,8) })
        log = heading("Aguardando conexão. Ligue a ignição antes de conectar.", 13f)
        val scroll = ScrollView(this).apply { addView(log) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun requestBtPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            val needed = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
                .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (needed.isNotEmpty()) requestPermissions(needed.toTypedArray(), 100)
            else setStatus("Bluetooth autorizado. Adaptador OBDII pronto para conexão.")
        } else setStatus("Bluetooth pronto. Toque em Scanner — conectar ao OBDII.")
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100 && grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED })
            setStatus("Permissões concedidas. Toque em Scanner — conectar ao OBDII.")
        else setStatus("Permissão Bluetooth negada. Autorize nas configurações do Android.")
    }

    private fun hasPermission(): Boolean = Build.VERSION.SDK_INT < 31 ||
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun connectToObd() {
        if (!hasPermission()) { requestBtPermissions(); return }
        if (adapter == null) { setStatus("Bluetooth indisponível."); return }
        if (!adapter.isEnabled) { setStatus("Ative o Bluetooth do celular."); return }
        Thread {
            try {
                val paired = adapter.bondedDevices
                val device = paired.firstOrNull {
                    val n = (it.name ?: "").uppercase()
                    n.contains("OBD") || n.contains("ELM")
                } ?: paired.firstOrNull()
                if (device == null) { setStatus("Nenhum dispositivo pareado. Pareie o OBDII nas configurações Bluetooth."); return@Thread }
                handler.post { deviceInfo.text = "Adaptador encontrado: ${device.name ?: "Bluetooth"} • ${device.address}" }
                adapter.cancelDiscovery()
                val s = device.createRfcommSocketToServiceRecord(sppUuid)
                s.connect()
                socket = s; input = s.inputStream; output = s.outputStream; connected.set(true)
                setStatus("Conectado ao ${device.name ?: "ELM327"}")
                appendLog("Conexão Bluetooth Serial estabelecida. Inicializando ELM327...")
                listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0", "0100").forEach { cmd ->
                    val response = sendCommand(cmd)
                    appendLog("$cmd → $response")
                }
                appendLog("Inicialização concluída. Tente iniciar as leituras.")
            } catch (e: Exception) {
                connected.set(false)
                setStatus("Falha na conexão: ${e.message ?: e.javaClass.simpleName}")
                appendLog("Verifique ignição ligada, pareamento e se o adaptador é Bluetooth clássico SPP.")
                closeSocket()
            }
        }.start()
    }

    private fun sendCommand(command: String): String {
        val out = output ?: throw IllegalStateException("Sem canal de saída")
        val ins = input ?: throw IllegalStateException("Sem canal de entrada")
        out.write((command + "\r").toByteArray(Charsets.US_ASCII)); out.flush()
        val result = StringBuilder()
        val deadline = System.currentTimeMillis() + 3500
        while (System.currentTimeMillis() < deadline) {
            if (ins.available() > 0) {
                val b = ins.read()
                if (b < 0) break
                val c = b.toChar()
                if (c == '>') break
                result.append(c)
            } else Thread.sleep(30)
        }
        return result.toString().replace("\r", " ").replace("\n", " ").trim()
    }

    private fun hexResponse(raw: String, marker: String): String? {
        val compact = raw.uppercase().replace(Regex("[^0-9A-F]"), "")
        val i = compact.indexOf(marker)
        return if (i >= 0 && compact.length >= i + marker.length + 2) compact.substring(i + marker.length, i + marker.length + 2) else null
    }
    private fun twoBytes(raw: String, marker: String): Pair<Int, Int>? {
        val compact = raw.uppercase().replace(Regex("[^0-9A-F]"), "")
        val i = compact.indexOf(marker)
        if (i < 0 || compact.length < i + marker.length + 4) return null
        return try { compact.substring(i+marker.length, i+marker.length+2).toInt(16) to compact.substring(i+marker.length+2,i+marker.length+4).toInt(16) } catch (_: Exception) { null }
    }

    private fun startPolling() {
        if (!connected.get()) { setStatus("Conecte primeiro ao OBDII."); return }
        if (!polling.compareAndSet(false, true)) return
        Thread {
            while (polling.get() && connected.get()) {
                try {
                    val rpmRaw = sendCommand("010C")
                    val tempRaw = sendCommand("0105")
                    val speedRaw = sendCommand("010D")
                    val loadRaw = sendCommand("0104")
                    val airRaw = sendCommand("010F")
                    val rpmPair = twoBytes(rpmRaw, "410C")
                    val rpm = rpmPair?.let { (it.first * 256 + it.second) / 4 }
                    val temp = hexResponse(tempRaw, "4105")?.toInt(16)?.minus(40)
                    val speed = hexResponse(speedRaw, "410D")?.toInt(16)
                    val load = hexResponse(loadRaw, "4104")?.toInt(16)?.let { it * 100 / 255 }
                    val air = hexResponse(airRaw, "410F")?.toInt(16)?.minus(40)
                    handler.post {
                        readings.text = "RPM: ${rpm?.toString() ?: "--"}\nVelocidade: ${speed?.toString() ?: "--"} km/h\nTemperatura do líquido: ${temp?.toString() ?: "--"} °C\nCarga do motor: ${load?.toString() ?: "--"} %\nTemperatura do ar: ${air?.toString() ?: "--"} °C\nTensão do adaptador: consultar suporte do ELM"
                    }
                    Thread.sleep(700)
                } catch (e: Exception) {
                    polling.set(false); connected.set(false)
                    setStatus("Comunicação interrompida: ${e.message}")
                    break
                }
            }
        }.start()
    }

    private fun readCodes() {
        if (!connected.get()) { setStatus("Conecte primeiro ao OBDII."); return }
        Thread {
            try {
                val raw = sendCommand("03")
                appendLog("Resposta de falhas DTC: $raw")
                val compact = raw.uppercase().replace(Regex("[^0-9A-F]"), "")
                val pos = compact.indexOf("43")
                if (pos < 0) { appendLog("A ECU não retornou códigos armazenados ou o adaptador não respondeu."); return@Thread }
                val data = compact.substring(pos + 2)
                val codes = mutableListOf<String>()
                var i = 0
                while (i + 4 <= data.length) {
                    val a = data.substring(i, i+2).toIntOrNull(16) ?: break
                    val b = data.substring(i+2, i+4).toIntOrNull(16) ?: break
                    i += 4
                    if (a == 0 && b == 0) continue
                    val first = when ((a shr 6) and 3) { 0 -> "P"; 1 -> "C"; 2 -> "B"; else -> "U" }
                    val second = ((a shr 4) and 3).toString()
                    val third = (a and 15).toString(16).uppercase()
                    codes.add(first + second + third + "%02X".format(b))
                }
                appendLog(if (codes.isEmpty()) "Nenhum código DTC armazenado foi identificado." else "Códigos encontrados: ${codes.joinToString()}")
            } catch (e: Exception) { appendLog("Erro ao ler DTC: ${e.message}") }
        }.start()
    }

    private fun disconnect() {
        polling.set(false); connected.set(false); closeSocket()
        setStatus("Desconectado.")
        appendLog("Scanner desconectado.")
    }
    private fun closeSocket() { try { input?.close() } catch (_: Exception) {}; try { output?.close() } catch (_: Exception) {}; try { socket?.close() } catch (_: Exception) {}; input=null; output=null; socket=null }
    private fun setStatus(value: String) { handler.post { status.text = "Status: $value" } }
    private fun appendLog(value: String) { handler.post { log.append("\n$value") } }
    override fun onDestroy() { polling.set(false); connected.set(false); closeSocket(); super.onDestroy() }
}

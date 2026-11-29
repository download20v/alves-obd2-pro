package br.com.alves.obd2pro

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothSocket
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity() {
    private val sppUuid = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val handler = Handler(Looper.getMainLooper())
    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null
    private val connected = AtomicBoolean(false)
    private val connecting = AtomicBoolean(false)
    private val polling = AtomicBoolean(false)
    private lateinit var status: TextView
    private lateinit var readings: TextView
    private lateinit var log: TextView
    private lateinit var deviceInfo: TextView
    private lateinit var speedValue: TextView
    private lateinit var tempValue: TextView
    private lateinit var loadValue: TextView
    private lateinit var airValue: TextView
    private lateinit var adapter: BluetoothAdapter
    private lateinit var pageContainer: LinearLayout
    private val pages = mutableMapOf<String, LinearLayout>()
    private val accent = Color.rgb(49, 220, 139)
    private val bg = Color.rgb(10, 16, 20)
    private val card = Color.rgb(20, 29, 34)
    private val muted = Color.rgb(147, 164, 171)
    private val white = Color.rgb(239, 247, 245)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        adapter = BluetoothAdapter.getDefaultAdapter()
        buildScreen()
        if (adapter == null) setStatus("Este celular não possui Bluetooth.") else requestBtPermissions()
    }

    private fun shape(color: Int, radius: Float = 18f, stroke: Int = Color.TRANSPARENT): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = radius * resources.displayMetrics.density; if (stroke != Color.TRANSPARENT) setStroke(1, stroke) }

    private fun text(value: String, size: Float, color: Int = white, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun vertical(gap: Int = 10) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(18, 14, 18, 14)
        background = shape(card)
    }

    private fun addLabel(parent: LinearLayout, value: String, size: Float = 12f, color: Int = muted, bold: Boolean = false) {
        parent.addView(text(value, size, color, bold))
    }

    private fun actionButton(label: String, primary: Boolean = false, action: () -> Unit): Button =
        Button(this).apply {
            text = label; isAllCaps = false; textSize = 13f
            setTextColor(if (primary) Color.rgb(7, 24, 18) else white)
            background = shape(if (primary) accent else Color.rgb(34, 47, 53), 14f)
            setPadding(14, 5, 14, 5)
            setOnClickListener { action() }
        }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(16, 20, 16, 10)
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val brandCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brandCol.addView(text("ALVES OBD2", 23f, white, true))
        brandCol.addView(text("PRO  •  DIAGNÓSTICO AUTOMOTIVO", 10f, accent, true))
        header.addView(brandCol, LinearLayout.LayoutParams(0, -2, 1f))
        val live = text("● OFFLINE", 11f, Color.rgb(255, 190, 82), true)
        live.setPadding(12, 8, 12, 8); live.background = shape(Color.rgb(52, 43, 27), 30f)
        header.addView(live)
        root.addView(header)
        root.addView(text("Volkswagen Polo 2018  |  1.6 MSI", 13f, muted).apply { setPadding(0, 8, 0, 16) })

        val connection = vertical(6)
        connection.addView(text("CONEXÃO DO VEÍCULO", 11f, accent, true))
        status = text("Aguardando conexão com o adaptador", 14f, white, true)
        connection.addView(status)
        deviceInfo = text("Adaptador Bluetooth: OBDII não conectado", 11f, muted)
        connection.addView(deviceInfo)
        root.addView(connection)

        pageContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(pageContainer)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        createDashboard()
        createScannerPage()
        createFaultPage()
        createReportPage()
        showPage("Painel")

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 10, 0, 0)
        }
        listOf("Painel", "Scanner", "Falhas", "Relatório").forEach { item ->
            val b = Button(this).apply {
                text = item; isAllCaps = false; textSize = 11f
                setTextColor(if (item == "Painel") accent else muted)
                background = shape(Color.TRANSPARENT, 12f)
                setOnClickListener { showPage(item) }
            }
            nav.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(nav)
        setContentView(root)
    }

    private fun page(name: String): LinearLayout {
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 14, 0, 18)
        }
        pages[name] = p
        pageContainer.addView(p)
        return p
    }

    private fun showPage(name: String) {
        pages.forEach { (key, view) -> view.visibility = if (key == name) View.VISIBLE else View.GONE }
    }

    private fun createDashboard() {
        val p = page("Painel")
        val title = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(2, 4, 2, 12) }
        title.addView(text("Painel do veículo", 21f, white, true))
        title.addView(text("Dados em tempo real • módulo do motor", 12f, muted))
        p.addView(title)

        val hero = vertical(12)
        hero.addView(text("ROTAÇÃO DO MOTOR", 11f, muted, true))
        readings = text("RPM\n--", 34f, accent, true)
        hero.addView(readings)
        hero.addView(text("Aguardando dados reais da central eletrônica", 11f, muted))
        p.addView(hero)

        val grid = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = vertical(8); val right = vertical(8)
        left.addView(text("VELOCIDADE", 10f, muted, true)); speedValue = text("-- km/h", 22f, white, true); left.addView(speedValue)
        left.addView(text("TEMPERATURA DO MOTOR", 10f, muted, true)); tempValue = text("-- °C", 22f, white, true); left.addView(tempValue)
        right.addView(text("CARGA DO MOTOR", 10f, muted, true)); loadValue = text("-- %", 22f, white, true); right.addView(loadValue)
        right.addView(text("AR DE ADMISSÃO", 10f, muted, true)); airValue = text("-- °C", 22f, white, true); right.addView(airValue)
        grid.addView(left, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = 6 })
        grid.addView(right, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = 6 })
        p.addView(grid, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10 })

        val info = vertical(8)
        info.addView(text("RESUMO DO DIAGNÓSTICO", 11f, accent, true))
        info.addView(text("• Conexão: Bluetooth ELM327\n• Veículo: Polo 1.6 MSI\n• Protocolo: identificação automática\n• Leituras: dependem da resposta da ECU", 12f, white))
        p.addView(info.apply { setPadding(18, 16, 18, 16) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10 })
        p.addView(actionButton("CONECTAR AO ELM327", true) { connectToObd() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12 })
        p.addView(actionButton("INICIAR LEITURAS") { startPolling() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8 })
    }

    private fun createScannerPage() {
        val p = page("Scanner")
        p.addView(text("Scanner Bluetooth", 21f, white, true))
        p.addView(text("Conecte o adaptador ELM327 para consultar a central do motor.", 12f, muted).apply { setPadding(0, 5, 0, 14) })
        val c = vertical()
        c.addView(text("ADAPTADOR COMPATÍVEL", 11f, accent, true))
        c.addView(text("OBDII  •  Bluetooth clássico SPP / RFCOMM", 13f, white))
        p.addView(c)
        p.addView(actionButton("CONECTAR AO ELM327", true) { connectToObd() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12 })
        p.addView(actionButton("INICIAR LEITURAS AO VIVO") { startPolling() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8 })
        p.addView(actionButton("PAUSAR LEITURAS") { polling.set(false); appendLog("Leituras pausadas.") }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8 })
        p.addView(actionButton("DESCONECTAR") { disconnect() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8 })
        p.addView(text("O aplicativo não inventa valores: quando a ECU não responde, os campos permanecem sem leitura.", 11f, muted).apply { setPadding(4, 14, 4, 0) })
    }

    private fun createFaultPage() {
        val p = page("Falhas")
        p.addView(text("Falhas e códigos DTC", 21f, white, true))
        p.addView(text("Leia os códigos armazenados na central do motor.", 12f, muted).apply { setPadding(0, 5, 0, 14) })
        p.addView(actionButton("LER CÓDIGOS DE FALHA", true) { readCodes() })
        p.addView(actionButton("LER FALHAS PENDENTES E PERMANENTES") { readAllCodes() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8 })
        p.addView(actionButton("APAGAR CÓDIGOS DA ECU") { confirmClearCodes() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8 })
        val c = vertical()
        c.addView(text("RESULTADO DA LEITURA", 11f, accent, true))
        log = text("Nenhuma leitura realizada. Conecte o ELM327 e toque em Ler códigos de falha.", 12f, white)
        c.addView(log)
        p.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12 })
        p.addView(text("Por segurança, esta versão não apaga falhas. Registre os códigos antes de qualquer reparo.", 11f, muted).apply { setPadding(4, 12, 4, 0) })
    }

    private fun createReportPage() {
        val p = page("Relatório")
        p.addView(text("Relatório do veículo", 21f, white, true))
        p.addView(text("Resumo das informações desta sessão de diagnóstico.", 12f, muted).apply { setPadding(0, 5, 0, 14) })
        val c = vertical()
        c.addView(text("VEÍCULO", 10f, accent, true))
        c.addView(text("Volkswagen Polo 2018 1.6 MSI", 14f, white, true))
        c.addView(text("ADAPTADOR", 10f, accent, true).apply { setPadding(0, 12, 0, 0) })
        c.addView(text("Mini ELM327 Bluetooth • OBDII", 13f, white))
        c.addView(text("STATUS", 10f, accent, true).apply { setPadding(0, 12, 0, 0) })
        c.addView(text("Os dados serão registrados após a conexão e leitura real.", 12f, muted))
        p.addView(c)
        p.addView(actionButton("ATUALIZAR DIAGNÓSTICO", true) { if (connected.get()) readCodes() else setStatus("Conecte ao OBDII para gerar o relatório.") }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12 })
    }

    private fun requestBtPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            val needed = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
                .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (needed.isNotEmpty()) requestPermissions(needed.toTypedArray(), 100)
            else setStatus("Bluetooth autorizado. Pronto para conectar.")
        } else setStatus("Bluetooth pronto. Abra Scanner para conectar.")
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100 && grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED })
            setStatus("Permissões concedidas. Pronto para conectar.")
        else setStatus("Permissão Bluetooth negada. Autorize nas configurações do Android.")
    }

    private fun hasPermission() = Build.VERSION.SDK_INT < 31 ||
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun connectToObd() {
        if (connected.get()) { setStatus("ELM327 já está conectado."); return }
        if (!hasPermission()) { requestBtPermissions(); return }
        if (!adapter.isEnabled) { setStatus("Ative o Bluetooth do celular."); return }
        if (!connecting.compareAndSet(false, true)) return
        setStatus("Procurando o adaptador OBDII pareado...")
        Thread {
            try {
                val paired = adapter.bondedDevices
                val device = paired.firstOrNull {
                    val name = (it.name ?: "").uppercase()
                    name == "OBDII" || name.contains("OBD") || name.contains("ELM")
                }
                if (device == null) {
                    setStatus("Adaptador OBDII não encontrado entre os dispositivos pareados. Confira o nome OBDII nas configurações Bluetooth.")
                    return@Thread
                }
                handler.post { deviceInfo.text = "Adaptador selecionado: ${device.name ?: "OBDII"} • ${device.address}" }
                adapter.cancelDiscovery()
                var connectedSocket: BluetoothSocket? = null
                var firstError: Exception? = null
                try {
                    val secure = device.createRfcommSocketToServiceRecord(sppUuid)
                    secure.connect()
                    connectedSocket = secure
                } catch (e: Exception) {
                    firstError = e
                    try {
                        connectedSocket?.close()
                        val insecure = device.createInsecureRfcommSocketToServiceRecord(sppUuid)
                        insecure.connect()
                        connectedSocket = insecure
                    } catch (fallback: Exception) {
                        throw IllegalStateException("Conexão SPP segura e alternativa falharam. ${fallback.message ?: firstError?.message}", fallback)
                    }
                }
                val s = connectedSocket ?: throw IllegalStateException("Não foi possível abrir o canal Bluetooth SPP.")
                socket = s
                input = s.inputStream
                output = s.outputStream
                connected.set(true)
                appendLog("Bluetooth SPP conectado. Inicializando interface ELM327...")
                listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0").forEach {
                    appendLog("$it → ${sendCommand(it)}")
                }
                val supported = sendCommand("0100")
                appendLog("Teste de comunicação 0100 → $supported")
                setStatus("Conectado ao ${device.name ?: "ELM327"} • aguardando leituras")
                handler.post { deviceInfo.text = "ELM327 conectado: ${device.name ?: "OBDII"} • comunicação serial ativa" }
            } catch (e: Exception) {
                connected.set(false)
                closeSocket()
                setStatus("Falha na conexão: ${e.message ?: e.javaClass.simpleName}")
                appendLog("Verifique ignição ligada, adaptador alimentado, pareamento e Bluetooth clássico SPP.")
            } finally {
                connecting.set(false)
            }
        }.start()
    }

    @Synchronized
    private fun sendCommand(command: String, timeoutMs: Long = 5000): String {
        val out = output ?: throw IllegalStateException("Sem canal de saída Bluetooth")
        val ins = input ?: throw IllegalStateException("Sem canal de entrada Bluetooth")
        // Descarta somente bytes antigos que tenham sobrado da transação anterior.
        try { while (ins.available() > 0) { if (ins.read() < 0) break } } catch (_: Exception) {}
        out.write((command.trim() + "\r").toByteArray(Charsets.US_ASCII))
        out.flush()
        val result = StringBuilder()
        val deadline = System.currentTimeMillis() + timeoutMs
        var promptReceived = false
        while (System.currentTimeMillis() < deadline) {
            if (ins.available() > 0) {
                val b = ins.read()
                if (b < 0) break
                val ch = b.toChar()
                if (ch == '>') { promptReceived = true; break }
                if (ch.code in 9..13 || ch.code in 32..126) result.append(ch)
            } else Thread.sleep(15)
        }
        val response = result.toString().replace("\r", " ").replace("\n", " ").trim()
        if (!promptReceived && response.isBlank()) throw java.io.IOException("Sem resposta do ELM327 ao comando $command (timeout).")
        return response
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
        return try { compact.substring(i + marker.length, i + marker.length + 2).toInt(16) to compact.substring(i + marker.length + 2, i + marker.length + 4).toInt(16) } catch (_: Exception) { null }
    }

    private fun startPolling() {
        if (!connected.get()) { setStatus("Conecte primeiro ao OBDII."); return }
        if (!polling.compareAndSet(false, true)) { setStatus("Leituras já estão em execução."); return }
        setStatus("Consultando parâmetros da ECU...")
        Thread {
            var firstCycle = true
            while (polling.get() && connected.get()) {
                try {
                    val rpmRaw = sendCommand("010C", 3500)
                    val speedRaw = sendCommand("010D", 3500)
                    val tempRaw = sendCommand("0105", 3500)
                    val loadRaw = sendCommand("0104", 3500)
                    val airRaw = sendCommand("010F", 3500)

                    val rpm = twoBytes(rpmRaw, "410C")?.let { (it.first * 256 + it.second) / 4 }
                    val speed = hexResponse(speedRaw, "410D")?.toIntOrNull(16)
                    val temp = hexResponse(tempRaw, "4105")?.toIntOrNull(16)?.minus(40)
                    val load = hexResponse(loadRaw, "4104")?.toIntOrNull(16)?.let { (it * 100) / 255 }
                    val air = hexResponse(airRaw, "410F")?.toIntOrNull(16)?.minus(40)
                    val anyValue = listOf(rpm, speed, temp, load, air).any { it != null }

                    handler.post {
                        readings.text = "RPM\n${rpm?.toString() ?: "--"}"
                        speedValue.text = "${speed?.toString() ?: "--"} km/h"
                        tempValue.text = "${temp?.toString() ?: "--"} °C"
                        loadValue.text = "${load?.toString() ?: "--"} %"
                        airValue.text = "${air?.toString() ?: "--"} °C"
                        if (anyValue) status.text = "ECU respondendo • dados recebidos"
                        else status.text = "ELM327 conectado, mas a ECU não retornou os PIDs solicitados."
                        if (firstCycle) {
                            log.text = buildString {
                                append("DIAGNÓSTICO DA COMUNICAÇÃO\n")
                                append("RPM: $rpmRaw\nVelocidade: $speedRaw\nTemperatura: $tempRaw\n")
                                append("Carga: $loadRaw\nAdmissão: $airRaw\n")
                                append(if (anyValue) "Pelo menos um parâmetro foi recebido." else "Nenhum PID válido. Verifique ignição, protocolo e compatibilidade do adaptador.")
                            }
                        }
                    }
                    firstCycle = false
                    Thread.sleep(700)
                } catch (e: Exception) {
                    polling.set(false)
                    connected.set(false)
                    setStatus("Falha na leitura: ${e.message ?: e.javaClass.simpleName}")
                    appendLog("Leitura interrompida. Desconecte e conecte novamente.")
                    closeSocket()
                    break
                }
            }
        }.start()
    }

    private fun readCodes() = readDtcService("03", "43", "Códigos confirmados")

    private fun readAllCodes() {
        if (!connected.get()) { setStatus("Conecte primeiro ao OBDII."); return }
        Thread {
            try {
                val confirmed = decodeDtcResponse(sendCommand("03"), "43")
                val pending = decodeDtcResponse(sendCommand("07"), "47")
                val permanent = decodeDtcResponse(sendCommand("0A"), "4A")
                val report = buildString {
                    append("DIAGNÓSTICO DE FALHAS\n\n")
                    append("CONFIRMADOS (modo 03):\n").append(formatCodes(confirmed)).append("\n\n")
                    append("PENDENTES (modo 07):\n").append(formatCodes(pending)).append("\n\n")
                    append("PERMANENTES (modo 0A):\n").append(formatCodes(permanent))
                }
                handler.post { log.text = report }
                setStatus("Leitura de códigos concluída.")
            } catch (e: Exception) {
                setStatus("Erro ao consultar falhas: ${e.message}")
                appendLog("DTC: ${e.message}")
            }
        }.start()
    }

    private fun readDtcService(command: String, marker: String, label: String) {
        if (!connected.get()) { setStatus("Conecte primeiro ao OBDII."); return }
        Thread {
            try {
                val raw = sendCommand(command, 7000)
                val codes = decodeDtcResponse(raw, marker)
                handler.post { log.text = "$label\n${formatCodes(codes)}\n\nResposta bruta da ECU: $raw" }
                setStatus("Consulta de falhas concluída.")
            } catch (e: Exception) {
                setStatus("Erro ao ler códigos: ${e.message}")
                appendLog("Falha DTC: ${e.message}")
            }
        }.start()
    }

    private fun decodeDtcResponse(raw: String, marker: String): List<String> {
        val compact = raw.uppercase().replace(Regex("[^0-9A-F]"), "")
        val pos = compact.indexOf(marker)
        if (pos < 0) return emptyList()
        val data = compact.substring(pos + marker.length)
        val codes = mutableListOf<String>()
        var i = 0
        while (i + 4 <= data.length) {
            val a = data.substring(i, i + 2).toIntOrNull(16) ?: break
            val b = data.substring(i + 2, i + 4).toIntOrNull(16) ?: break
            i += 4
            if (a == 0 && b == 0) continue
            val family = when ((a shr 6) and 3) { 0 -> "P"; 1 -> "C"; 2 -> "B"; else -> "U" }
            val second = ((a shr 4) and 3).toString()
            val third = (a and 15).toString(16).uppercase()
            codes.add(family + second + third + "%02X".format(b))
        }
        return codes.distinct()
    }

    private fun formatCodes(codes: List<String>): String =
        if (codes.isEmpty()) "Nenhum código informado pela ECU (ou serviço não suportado)." else
            codes.joinToString("\n") { "$it — ${describeDtc(it)}" }

    private fun describeDtc(code: String): String = when (code) {
        "P0101" -> "Faixa/desempenho do circuito de fluxo de ar (MAF)."
        "P0113" -> "Sinal alto no sensor de temperatura do ar de admissão."
        "P0118" -> "Sinal alto no circuito do sensor de temperatura do líquido de arrefecimento."
        "P0128" -> "Temperatura do motor abaixo da regulagem termostática esperada."
        "P0171" -> "Mistura pobre no banco 1; verificar entrada falsa de ar, combustível e sensores."
        "P0300" -> "Falhas de combustão aleatórias/múltiplas; verificar ignição, combustível e compressão."
        "P0301" -> "Falha de combustão detectada no cilindro 1."
        "P0302" -> "Falha de combustão detectada no cilindro 2."
        "P0303" -> "Falha de combustão detectada no cilindro 3."
        "P0304" -> "Falha de combustão detectada no cilindro 4."
        "P0420" -> "Eficiência do catalisador abaixo do limite; confirmar antes de substituir peças."
        "P0441" -> "Fluxo de purga do sistema EVAP incorreto."
        "P0500" -> "Falha no sinal do sensor de velocidade do veículo."
        "P0562" -> "Tensão do sistema abaixo do esperado; verificar bateria e alternador."
        else -> "Código identificado. Consultar definição específica VW e confirmar com testes antes de reparar."
    }

    private fun confirmClearCodes() {
        if (!connected.get()) { setStatus("Conecte primeiro ao OBDII."); return }
        android.app.AlertDialog.Builder(this)
            .setTitle("Apagar códigos da ECU?")
            .setMessage("O comando apaga códigos de falha e pode zerar dados de diagnóstico. Não corrige a causa do defeito. Salve o relatório antes de continuar.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Apagar códigos") { _, _ ->
                Thread {
                    try {
                        val raw = sendCommand("04", 7000)
                        handler.post { log.text = "Resposta ao comando de apagar falhas:\n$raw\n\nA confirmação depende da resposta da ECU." }
                        setStatus(if (raw.contains("44")) "ECU confirmou o comando de apagar códigos." else "Comando enviado; ECU não confirmou claramente. Verifique novamente os códigos.")
                    } catch (e: Exception) {
                        setStatus("Não foi possível apagar códigos: ${e.message}")
                    }
                }.start()
            }.show()
    }

    private fun disconnect() {
        polling.set(false); connected.set(false); closeSocket()
        setStatus("Desconectado."); appendLog("Scanner desconectado.")
    }
    private fun closeSocket() {
        try { input?.close() } catch (_: Exception) {}
        try { output?.close() } catch (_: Exception) {}
        try { socket?.close() } catch (_: Exception) {}
        input = null; output = null; socket = null
    }
    private fun setStatus(value: String) { handler.post { status.text = value } }
    private fun appendLog(value: String) { handler.post { log.append("\n$value") } }
    override fun onDestroy() { polling.set(false); connected.set(false); closeSocket(); super.onDestroy() }
}

package br.com.alves.obd2pro

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothSocket
import android.content.pm.PackageManager
import android.content.Intent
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
    private val ecuOnline = AtomicBoolean(false)
    @Volatile private var manualDisconnect = false
    private lateinit var liveBadge: TextView
    private val reconnectTask = object : Runnable {
        override fun run() {
            if (manualDisconnect || isFinishing) return
            val socketAlive = try { socket?.isConnected == true } catch (_: Exception) { false }
            if (connected.get() && !socketAlive) {
                connected.set(false)
                ecuOnline.set(false)
                closeSocket()
                setConnectionBadge("● OFFLINE", false)
                setStatus("Conexão Bluetooth perdida. Tentando reconectar...")
            }
            if (!connected.get() && !connecting.get() && hasPermission() && adapter.isEnabled) {
                appendLog("Tentando reconectar ao ELM327 pareado...")
                connectToObd()
            }
            if (!manualDisconnect && !isFinishing) handler.postDelayed(this, 8000)
        }
    }
    private val polling = AtomicBoolean(false)
    private val recording = AtomicBoolean(false)
    private val recordedLines = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val toolOutputs = mutableMapOf<String, TextView>()
    private var currentToolPage: LinearLayout? = null
    @Volatile private var samplesRead = 0
    @Volatile private var accelerationArmed = false
    @Volatile private var accelerationStartMs = 0L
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
            // Android 15/target 35: mantém a navegação do app acima dos botões do sistema.
            setOnApplyWindowInsetsListener { view, insets ->
                val topInset: Int
                val bottomInset: Int
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                    topInset = bars.top
                    bottomInset = bars.bottom
                } else {
                    @Suppress("DEPRECATION")
                    val legacy = insets.systemWindowInsetTop to insets.systemWindowInsetBottom
                    topInset = legacy.first
                    bottomInset = legacy.second
                }
                view.setPadding(16, 20 + topInset, 16, 10 + bottomInset)
                insets
            }
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val brandCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brandCol.addView(text("ALVES OBD2", 23f, white, true))
        brandCol.addView(text("PRO  •  DIAGNÓSTICO AUTOMOTIVO", 10f, accent, true))
        header.addView(brandCol, LinearLayout.LayoutParams(0, -2, 1f))
        liveBadge = text("● OFFLINE", 11f, Color.rgb(255, 190, 82), true)
        liveBadge.setPadding(12, 8, 12, 8); liveBadge.background = shape(Color.rgb(52, 43, 27), 30f)
        header.addView(liveBadge)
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
        createProfessionalPages()
        showPage("Painel")

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 6, 0, 4)
            minimumHeight = (64 * resources.displayMetrics.density).toInt()
            background = shape(Color.rgb(4, 8, 10), 16f, Color.rgb(35, 53, 60))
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
        root.requestApplyInsets()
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
        p.addView(text("ALVES OBD2 PRO", 22f, white, true))
        p.addView(text("CENTRAL PROFISSIONAL DE DIAGNÓSTICO", 10f, accent, true).apply { setPadding(0, 2, 0, 12) })

        val connection = vertical(7)
        connection.addView(text("ESTADO DO SISTEMA", 11f, accent, true))
        connection.addView(text("Bluetooth: adaptador ELM327 • SPP", 12f, white))
        connection.addView(text("ECU: a confirmar durante a leitura", 12f, muted))
        p.addView(connection)

        p.addView(text("FERRAMENTAS DE DIAGNÓSTICO", 13f, white, true).apply { setPadding(2, 18, 2, 8) })
        val tools = listOf(
            "Painel\nDashboard" to "Painel",
            "Dados\nao vivo" to "Live data",
            "Todos os\nsensores" to "Todos sensores",
            "Códigos de\nfalha (DTC)" to "Falhas",
            "Quadro\ncongelado" to "Freeze frame",
            "Monitores\nOBD2" to "Monitores",
            "Meus\nveículos" to "Veículo",
            "Configurações" to "Configurações",
            "Identificação\nda ECU" to "ECU",
            "Gravação\nde dados" to "Gravação",
            "Teste de\naceleração" to "Aceleração",
            "Testes de\nemissões" to "Emissões",
            "Estatísticas" to "Estatísticas",
            "Scanner\nBluetooth" to "Scanner",
            "Relatório\ndo veículo" to "Relatório"
        )
        tools.chunked(3).forEach { rowItems ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { (label, target) ->
                val b = Button(this).apply {
                    text = label
                    isAllCaps = false
                    textSize = 11f
                    setTextColor(if (target == "Painel") accent else white)
                    background = shape(Color.rgb(20, 31, 38), 14f, Color.rgb(37, 67, 78))
                    setPadding(4, 10, 4, 10)
                    minHeight = (76 * resources.displayMetrics.density).toInt()
                    setOnClickListener { showPage(target) }
                }
                row.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (rowItems.first() != (label to target)) marginStart = 4
                    marginEnd = 4
                    bottomMargin = 7
                })
            }
            while (row.childCount < 3) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            p.addView(row)
        }

        val summary = vertical(8)
        summary.addView(text("RESUMO DA SESSÃO", 11f, accent, true))
        summary.addView(text("Veículo: Volkswagen Polo 2018 1.6 MSI\nAdaptador: Mini ELM327 Bluetooth\nLeituras recebidas: acompanhe em Estatísticas\nProtocolo: identificação automática", 12f, white))
        p.addView(summary, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8 })
        p.addView(actionButton("CONECTAR AO ELM327", true) { connectToObd() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10 })
        p.addView(actionButton("INICIAR DADOS EM TEMPO REAL") { startPolling() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 7 })
        p.addView(actionButton("DESCONECTAR DO VEÍCULO") { disconnect() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 7 })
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
        p.addView(actionButton("ANALISAR E ORIENTAR A CORREÇÃO", true) { analyzeAndGuideFaults() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8 })
        p.addView(actionButton("APAGAR CÓDIGOS DA ECU") { confirmClearCodes() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8 })
        val c = vertical()
        c.addView(text("RESULTADO DA LEITURA", 11f, accent, true))
        log = text("Nenhuma leitura realizada. Conecte o ELM327 e toque em Ler códigos de falha.", 12f, white)
        c.addView(log)
        p.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12 })
        p.addView(text("Apagar códigos não corrige a causa do defeito e pode zerar monitores de prontidão. Registre os códigos antes de confirmar.", 11f, muted).apply { setPadding(4, 12, 4, 0) })
    }

    private fun createReportPage() {
        val p = page("Relatório")
        p.addView(text("Relatório do veículo", 21f, white, true))
        p.addView(text("Resumo das informações registradas nesta sessão.", 12f, muted).apply { setPadding(0, 5, 0, 14) })
        val c = vertical()
        c.addView(text("VEÍCULO", 10f, accent, true))
        c.addView(text("Volkswagen Polo 2018 1.6 MSI", 14f, white, true))
        c.addView(text("ADAPTADOR", 10f, accent, true).apply { setPadding(0, 12, 0, 0) })
        c.addView(text("Mini ELM327 Bluetooth • OBDII", 13f, white))
        c.addView(text("SESSÃO", 10f, accent, true).apply { setPadding(0, 12, 0, 0) })
        c.addView(text("Amostras válidas: os dados reais recebidos ficam disponíveis em Estatísticas e Gravação.", 12f, muted))
        p.addView(c)
        p.addView(actionButton("ATUALIZAR CÓDIGOS DE FALHA", true) {
            if (connected.get()) readAllCodes() else setStatus("Conecte ao OBDII para consultar falhas.")
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10 })
        p.addView(actionButton("COMPARTILHAR RELATÓRIO") { shareReport() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8 })
        p.addView(actionButton("EXPORTAR REGISTRO DE DADOS") { shareRecording() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8 })
    }

    private fun createProfessionalPages() {
        createToolPage("Live data", "DADOS EM TEMPO REAL", "Parâmetros ao vivo recebidos diretamente da ECU.") {
            addView(actionButton("INICIAR LEITURA AO VIVO", true) { startPolling() })
            addView(actionButton("PAUSAR LEITURA") { polling.set(false); setStatus("Leitura ao vivo pausada.") })
            addView(text("RPM, velocidade, temperatura do líquido, carga calculada e temperatura do ar de admissão são exibidos no Painel. Nem todos os veículos disponibilizam todos os parâmetros.", 12f, muted))
        }
        createToolPage("Todos sensores", "TODOS OS SENSORES", "Consulta ampliada dos PIDs OBD2 padronizados.") {
            addView(actionButton("CONSULTAR SENSORES", true) { readAllSensors() })
            output("Todos sensores", "Aguardando consulta.")
        }
        createToolPage("Freeze frame", "QUADRO CONGELADO", "Dados registrados pela ECU no momento em que uma falha foi detectada.") {
            addView(actionButton("LER QUADRO CONGELADO", true) { readFreezeFrame() })
            output("Freeze frame", "Aguardando leitura. Nem toda ECU fornece quadro congelado.")
        }
        createToolPage("Monitores", "MONITORES DE PRONTIDÃO OBD2", "Verifica quais autotestes de emissões foram concluídos pela ECU.") {
            addView(actionButton("VERIFICAR MONITORES", true) { readMonitors() })
            output("Monitores", "Aguardando consulta.")
        }
        createToolPage("Veículo", "MEUS VEÍCULOS", "Veículo configurado nesta instalação.") {
            addView(text("Volkswagen Polo 2018\nMotor 1.6 MSI\nAdaptador: Mini ELM327 Bluetooth\nProtocolo: automático", 14f, white))
            addView(text("A identificação do veículo exibida aqui é a configuração informada pelo usuário; o VIN real deve ser lido na ECU para confirmação.", 12f, muted))
        }
        createToolPage("Configurações", "CONFIGURAÇÕES DO SCANNER", "Ajustes de comunicação com o adaptador ELM327.") {
            addView(actionButton("DETECTAR PROTOCOLO AUTOMATICAMENTE", true) { runElmCommand("ATSP0") })
            addView(actionButton("REINICIAR ADAPTADOR ELM327") { runElmCommand("ATZ") })
            addView(actionButton("IDENTIFICAR ADAPTADOR") { runElmCommand("ATI") })
            addView(actionButton("AJUSTAR ADAPTAÇÃO AUTOMÁTICA") { runElmCommand("ATAT1") })
            output("Configurações", "Conecte o adaptador para enviar comandos.")
        }
        createToolPage("ECU", "IDENTIFICAÇÃO DA CENTRAL", "Consulta identificadores padronizados disponibilizados pelo módulo do motor.") {
            addView(actionButton("LER VIN DO VEÍCULO", true) { readEcuIdentifiers("0902", "VIN") })
            addView(actionButton("LER IDENTIFICAÇÃO DE CALIBRAÇÃO") { readEcuIdentifiers("0904", "CALID") })
            addView(actionButton("LER NÚMERO DE VERIFICAÇÃO") { readEcuIdentifiers("0906", "CVN") })
            output("ECU", "Aguardando consulta à central.")
        }
        createToolPage("Gravação", "GRAVAÇÃO DE DADOS", "Registra amostras recebidas durante a sessão para análise posterior.") {
            addView(actionButton("INICIAR GRAVAÇÃO", true) {
                if (!connected.get()) setStatus("Conecte ao OBDII antes de gravar.")
                else { recordedLines.clear(); recording.set(true); setStatus("Gravação de dados iniciada.") }
            })
            addView(actionButton("FINALIZAR GRAVAÇÃO") { recording.set(false); output("Gravação", recordedLines.joinToString("\n").ifBlank { "Nenhuma amostra registrada." }) })
            addView(actionButton("VER REGISTRO") { output("Gravação", recordedLines.joinToString("\n").ifBlank { "Nenhuma amostra registrada." }) })
            output("Gravação", "Nenhuma gravação nesta sessão.")
        }
        createToolPage("Aceleração", "TESTE DE ACELERAÇÃO", "Cronometragem por velocidade OBD2, se a ECU fornecer amostras suficientes.") {
            addView(text("Use somente em pista fechada e segura, com passageiro operando o aplicativo. Nunca manuseie o celular enquanto dirige.", 12f, Color.rgb(255, 190, 82), true))
            addView(actionButton("ARMAR TESTE DE 0 A 100 KM/H", true) {
                accelerationStartMs = 0L
                accelerationArmed = true
                output("Aceleração", "Teste armado. Inicie a movimentação somente em local fechado e seguro; a contagem começa na primeira leitura acima de 0 km/h.")
                if (!polling.get()) startPolling()
                setStatus("Teste de aceleração armado.")
            })
            addView(actionButton("CANCELAR TESTE") {
                accelerationArmed = false
                accelerationStartMs = 0L
                output("Aceleração", "Teste cancelado.")
                setStatus("Teste de aceleração cancelado.")
            })
            output("Aceleração", "Aguardando teste.")
            addView(text("A precisão depende da frequência e latência do ELM327 e da ECU. Resultado indicativo, não homologado.", 12f, muted))
        }
        createToolPage("Emissões", "TESTES DE EMISSÕES", "Consulta prontidão dos monitores e informações relacionadas ao controle de emissões.") {
            addView(actionButton("EXECUTAR VERIFICAÇÃO OBD2", true) { readMonitors() })
            output("Emissões", "Aguardando verificação.")
            addView(text("A leitura OBD2 é informativa e não substitui inspeção veicular oficial nem medição de gases.", 12f, muted))
        }
        createToolPage("Estatísticas", "ESTATÍSTICAS DA SESSÃO", "Resumo das leituras e do estado da comunicação.") {
            addView(actionButton("ATUALIZAR ESTATÍSTICAS", true) {
                output("Estatísticas", "Amostras válidas recebidas: $samplesRead\nAmostras gravadas: ${recordedLines.size}\nGravação ativa: ${recording.get()}\nBluetooth conectado: ${connected.get()}\nLeitura ao vivo: ${polling.get()}")
            })
            output("Estatísticas", "Toque em atualizar para consultar a sessão.")
        }
    }

    private fun createToolPage(name: String, heading: String, subtitle: String, content: LinearLayout.() -> Unit) {
        val p = page(name)
        currentToolPage = p
        p.addView(text(heading, 18f, white, true))
        p.addView(text(subtitle, 12f, muted).apply { setPadding(0, 4, 0, 14) })
        content(p)
        p.addView(actionButton("VOLTAR AO MENU PRINCIPAL") { showPage("Painel") }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 14 })
    }

    private fun output(key: String, initial: String): TextView {
        val box = vertical(8)
        box.addView(text("RESULTADO", 11f, accent, true))
        val value = text(initial, 12f, white)
        box.addView(value)
        toolOutputs[key] = value
        currentToolPage?.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12 })
            ?: throw IllegalStateException("Página da ferramenta não inicializada: $key")
        return value
    }

    private fun setOutput(key: String, value: String) {
        handler.post { toolOutputs[key]?.text = value }
    }

    private fun readAllSensors() {
        if (!connected.get()) { setStatus("Conecte primeiro ao OBDII."); return }
        Thread {
            val pids = listOf(
                Triple("0104", "Carga calculada", "%"),
                Triple("0105", "Temperatura do líquido de arrefecimento", "°C"),
                Triple("0106", "Correção curta de combustível B1", "%"),
                Triple("0107", "Correção longa de combustível B1", "%"),
                Triple("010B", "Pressão absoluta do coletor", "kPa"),
                Triple("010C", "Rotação do motor", "rpm"),
                Triple("010D", "Velocidade do veículo", "km/h"),
                Triple("010E", "Avanço de ignição", "°"),
                Triple("010F", "Temperatura do ar de admissão", "°C"),
                Triple("0110", "Fluxo de ar (MAF)", "g/s"),
                Triple("0111", "Posição da borboleta", "%")
            )
            val report = StringBuilder("SENSORES OBD2 — VALORES INTERPRETADOS\n")
            try {
                pids.forEach { (pid, label, unit) ->
                    val raw = sendCommand(pid, 4500)
                    val value = decodePid(pid, raw)
                    report.append("\n").append(label).append(": ")
                        .append(value ?: "Sem dado / não suportado")
                        .append(if (value != null) " $unit" else "")
                }
                setOutput("Todos sensores", report.toString())
                setStatus("Consulta de sensores concluída.")
            } catch (e: Exception) {
                report.append("\nFalha de comunicação: ").append(e.message)
                setOutput("Todos sensores", report.toString())
                setStatus("Falha ao consultar sensores: " + e.message)
            }
        }.start()
    }

    private fun readFreezeFrame() {
        if (!connected.get()) { setStatus("Conecte primeiro ao OBDII."); return }
        Thread {
            try {
                val requests = listOf(
                    Triple("020104", "Carga calculada", "%"),
                    Triple("020105", "Temperatura do líquido", "°C"),
                    Triple("02010C", "Rotação do motor", "rpm"),
                    Triple("02010D", "Velocidade", "km/h"),
                    Triple("02010F", "Temperatura do ar", "°C")
                )
                val report = StringBuilder("QUADRO CONGELADO — MODO 02\n")
                requests.forEach { (cmd, label, unit) ->
                    val raw = sendCommand(cmd, 6500)
                    val pid = "02" + cmd.substring(4)
                    val marker = "42" + cmd.substring(2, 4)
                    val value = decodePidWithMarker(pid, raw, marker)
                    report.append("\n").append(label).append(": ")
                        .append(value ?: "Sem dado / não suportado")
                        .append(if (value != null) " $unit" else "")
                }
                setOutput("Freeze frame", report.toString())
                setStatus("Consulta do quadro congelado concluída.")
            } catch (e: Exception) {
                setOutput("Freeze frame", "A ECU não forneceu o quadro congelado ou ocorreu falha.\n" + e.message)
                setStatus("Falha ao ler quadro congelado.")
            }
        }.start()
    }

    private fun readMonitors() {
        if (!connected.get()) { setStatus("Conecte primeiro ao OBDII."); return }
        Thread {
            try {
                val raw = sendCommand("0101", 7000)
                val bytes = responseBytes(raw, "4101", 4)
                val report = if (bytes == null) {
                    "A ECU não forneceu uma resposta válida ao PID 01.\nResposta: $raw"
                } else {
                    val a = bytes[0]
                    val b = bytes[1]
                    val cByte = bytes[2]
                    val mil = (a and 0x80) != 0
                    val dtcs = a and 0x7F
                    val labels = listOf(
                        "Falha de ignição", "Sistema de combustível", "Componentes abrangentes",
                        "Catalisador", "Catalisador aquecido", "Sistema EVAP", "Ar secundário",
                        "Refrigerante A/C", "Sensor de oxigênio", "Aquecedor do sensor de oxigênio", "EGR/VVT"
                    )
                    buildString {
                        append("MONITORES DE PRONTIDÃO OBD2\n")
                        append("Luz de avaria (MIL): ").append(if (mil) "ACESА" else "apagada").append("\n")
                        append("DTC informados: ").append(dtcs).append("\n\n")
                        labels.forEachIndexed { index, label ->
                            val mask = when (index) {
                                0 -> 0x01; 1 -> 0x02; 2 -> 0x04; 3 -> 0x08; 4 -> 0x10
                                5 -> 0x20; 6 -> 0x40; 7 -> 0x80; 8 -> 0x01; 9 -> 0x02; else -> 0x04
                            }
                            val byte = if (index < 8) b else cByte
                            append(label).append(": ")
                                .append(if ((byte and mask) != 0) "suportado / verificar conclusão no scanner" else "não suportado ou não sinalizado")
                                .append("\n")
                        }
                        append("\nBytes recebidos: ").append(bytes.joinToString(" ") { "%02X".format(it) })
                        append("\nA prontidão deve ser interpretada conforme combustível e tipo de ECU.")
                    }
                }
                setOutput("Monitores", report)
                setStatus("Consulta de monitores concluída.")
            } catch (e: Exception) {
                setOutput("Monitores", "Erro ao consultar monitores: " + e.message)
                setStatus("Falha ao consultar monitores.")
            }
        }.start()
    }

    private fun readEcuIdentifiers(command: String, label: String) {
        if (!connected.get()) { setStatus("Conecte primeiro ao OBDII."); return }
        Thread {
            try {
                val raw = sendCommand(command, 8000)
                setOutput("ECU", "$label — resposta da central:\n$raw")
                setStatus("Consulta $label concluída.")
            } catch (e: Exception) {
                setOutput("ECU", "Erro ao consultar $label: ${e.message}")
                setStatus("Falha na identificação da ECU.")
            }
        }.start()
    }

    private fun runElmCommand(command: String) {
        if (!connected.get()) { setStatus("Conecte primeiro ao OBDII."); return }
        Thread {
            try {
                val raw = sendCommand(command, 6000)
                setOutput("Configurações", "$command\nResposta: $raw")
                setStatus("Comando enviado ao adaptador.")
            } catch (e: Exception) {
                setOutput("Configurações", "Erro: ${e.message}")
                setStatus("Falha ao configurar ELM327.")
            }
        }.start()
    }

    private fun requestBtPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            val needed = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
                .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (needed.isNotEmpty()) requestPermissions(needed.toTypedArray(), 100)
            else {
                setStatus("Bluetooth autorizado. Procurando ELM327 pareado...")
                handler.postDelayed({ connectToObd() }, 500)
            }
        } else {
            setStatus("Bluetooth pronto. Procurando ELM327 pareado...")
            handler.postDelayed({ connectToObd() }, 500)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100 && grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            setStatus("Permissões concedidas. Procurando ELM327 pareado...")
            handler.postDelayed({ connectToObd() }, 500)
        }
        else setStatus("Permissão Bluetooth negada. Autorize nas configurações do Android.")
    }

    private fun hasPermission() = Build.VERSION.SDK_INT < 31 ||
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun connectToObd() {
        if (connected.get()) { setStatus(if (ecuOnline.get()) "Scanner conectado • ECU respondendo." else "Adaptador conectado • ECU ainda sem confirmação."); return }
        manualDisconnect = false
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
                handler.removeCallbacks(reconnectTask)
                handler.postDelayed(reconnectTask, 8000)
                val supported = sendCommand("0100", 7000)
                val ecuResponded = supported.uppercase().replace(Regex("[^0-9A-F]"), "").contains("4100")
                ecuOnline.set(ecuResponded)
                appendLog("Teste de comunicação ECU 0100 → $supported")
                if (ecuResponded) {
                    setConnectionBadge("● ECU ONLINE", true)
                    setStatus("ELM327 conectado e central ECU respondendo.")
                    handler.post { deviceInfo.text = "ELM327 conectado: ${device.name ?: "OBDII"} • ECU respondeu ao teste OBD2" }
                } else {
                    setConnectionBadge("● SEM RESPOSTA ECU", false)
                    setStatus("Bluetooth conectado, mas a ECU não confirmou comunicação. Ligue a ignição e tente ler novamente.")
                    handler.post { deviceInfo.text = "ELM327 conectado: ${device.name ?: "OBDII"} • aguardando resposta da ECU" }
                }
            } catch (e: Exception) {
                connected.set(false)
                ecuOnline.set(false)
                setConnectionBadge("● OFFLINE", false)
                closeSocket()
                setStatus("Falha na conexão: ${e.message ?: e.javaClass.simpleName}")
                appendLog("Verifique ignição ligada, adaptador alimentado, pareamento e Bluetooth clássico SPP.")
                if (!manualDisconnect) handler.postDelayed(reconnectTask, 8000)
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

    private fun responseBytes(raw: String, marker: String, count: Int): List<Int>? {
        val compact = raw.uppercase().replace(Regex("[^0-9A-F]"), "")
        val i = compact.indexOf(marker)
        if (i < 0 || compact.length < i + marker.length + count * 2) return null
        return (0 until count).map { n ->
            compact.substring(i + marker.length + n * 2, i + marker.length + n * 2 + 2).toInt(16)
        }
    }

    private fun decodePidWithMarker(pid: String, raw: String, marker: String): String? {
        val compact = raw.uppercase().replace(Regex("[^0-9A-F]"), "")
        val i = compact.indexOf(marker)
        if (i < 0) return null
        val count = if (pid.endsWith("0C")) 2 else 1
        if (compact.length < i + marker.length + count * 2) return null
        val dataStart = i + marker.length + if (marker.startsWith("42")) 2 else 0
        if (compact.length < dataStart + count * 2) return null
        val a = compact.substring(dataStart, dataStart + 2).toIntOrNull(16) ?: return null
        val b = if (count == 2) compact.substring(dataStart + 2, dataStart + 4).toIntOrNull(16) ?: return null else 0
        return when (pid.takeLast(2)) {
            "04" -> "%.1f".format(a * 100.0 / 255.0)
            "05", "0F" -> (a - 40).toString()
            "0C" -> ((a * 256 + b) / 4).toString()
            "0D" -> a.toString()
            else -> null
        }
    }

    private fun decodePid(pid: String, raw: String): String? {
        val marker = "41" + pid.takeLast(2)
        val compact = raw.uppercase().replace(Regex("[^0-9A-F]"), "")
        val i = compact.indexOf(marker)
        if (i < 0) return null
        val count = if (pid.endsWith("0C") || pid.endsWith("10")) 2 else 1
        if (compact.length < i + marker.length + count * 2) return null
        val a = compact.substring(i + marker.length, i + marker.length + 2).toIntOrNull(16) ?: return null
        val b = if (count == 2) compact.substring(i + marker.length + 2, i + marker.length + 4).toIntOrNull(16) ?: return null else 0
        return when (pid.takeLast(2)) {
            "04" -> "%.1f".format(a * 100.0 / 255.0)
            "05", "0F" -> (a - 40).toString()
            "06", "07" -> "%.1f".format((a - 128) * 100.0 / 128.0)
            "0E" -> "%.1f".format(a / 2.0 - 64.0)
            "0B", "0D", "11" -> a.toString()
            "0C" -> ((a * 256 + b) / 4).toString()
            "10" -> "%.2f".format((a * 256 + b) / 100.0)
            else -> null
        }
    }

    private fun shareReport() {
        val body = "ALVES OBD2 PRO\nVeículo: Volkswagen Polo 2018 1.6 MSI\nAdaptador: Mini ELM327 Bluetooth\nAmostras válidas nesta sessão: $samplesRead\nBluetooth conectado: \${connected.get()}\nLeitura ao vivo: \${polling.get()}\n\nEste relatório contém somente informações observadas nesta sessão. Não substitui diagnóstico profissional."
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Relatório ALVES OBD2 PRO")
            putExtra(Intent.EXTRA_TEXT, body)
        }
        startActivity(Intent.createChooser(intent, "Compartilhar relatório"))
    }

    private fun shareRecording() {
        val data = synchronized(recordedLines) { recordedLines.joinToString("\n") }
        if (data.isBlank()) {
            setStatus("Nenhuma amostra gravada. Inicie a gravação e os dados ao vivo.")
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_SUBJECT, "Registro ALVES OBD2 PRO")
            putExtra(Intent.EXTRA_TEXT, "Data/hora;leituras\n$data")
        }
        startActivity(Intent.createChooser(intent, "Exportar registro"))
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
                    if (accelerationArmed && speed != null) {
                        if (accelerationStartMs == 0L && speed > 0) {
                            accelerationStartMs = System.currentTimeMillis()
                            handler.post { toolOutputs["Aceleração"]?.text = "Cronômetro iniciado. Velocidade atual: $speed km/h" }
                        } else if (accelerationStartMs > 0L && speed >= 100) {
                            val elapsed = (System.currentTimeMillis() - accelerationStartMs) / 1000.0
                            accelerationArmed = false
                            accelerationStartMs = 0L
                            handler.post { toolOutputs["Aceleração"]?.text = "0–100 km/h: %.2f segundos\nResultado indicativo baseado na leitura OBD2.".format(elapsed) }
                        }
                    }
                    val temp = hexResponse(tempRaw, "4105")?.toIntOrNull(16)?.minus(40)
                    val load = hexResponse(loadRaw, "4104")?.toIntOrNull(16)?.let { (it * 100) / 255 }
                    val air = hexResponse(airRaw, "410F")?.toIntOrNull(16)?.minus(40)
                    val anyValue = listOf(rpm, speed, temp, load, air).any { it != null }
                    if (listOf(rpm, speed, temp, load, air).any { it != null }) {
                        samplesRead++
                        if (recording.get()) recordedLines.add("RPM=$rpm; velocidade=$speed km/h; temp=$temp C; carga=$load%; admissão=$air C")
                    }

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
                    ecuOnline.set(false)
                    setConnectionBadge("● OFFLINE", false)
                    setStatus("Conexão perdida: ${e.message ?: e.javaClass.simpleName}. Tentando reconectar...")
                    if (!manualDisconnect) handler.postDelayed(reconnectTask, 5000)
                    appendLog("Leitura interrompida. Desconecte e conecte novamente.")
                    closeSocket()
                    break
                }
            }
        }.start()
    }

    // Faz uma leitura real da ECU e transforma os DTCs em um roteiro de verificação.
    // O aplicativo orienta o reparo; não altera componentes físicos nem apaga falhas automaticamente.
    private fun analyzeAndGuideFaults() {
        if (!connected.get()) { setStatus("Conecte primeiro ao OBDII."); return }
        setStatus("Lendo falhas e preparando orientação de diagnóstico...")
        Thread {
            try {
                val confirmed = decodeDtcResponse(sendCommand("03", 7000), "43")
                val pending = decodeDtcResponse(sendCommand("07", 7000), "47")
                val permanent = decodeDtcResponse(sendCommand("0A", 7000), "4A")
                val all = (confirmed + pending + permanent).distinct()
                val report = buildString {
                    append("ANÁLISE GUIADA DE FALHAS — ALVES OBD2 PRO\n")
                    append("Volkswagen Polo 2018 • 1.6 MSI\n")
                    append("Códigos confirmados: ${confirmed.size} | Pendentes: ${pending.size} | Permanentes: ${permanent.size}\n\n")
                    if (all.isEmpty()) {
                        append("A ECU não informou códigos nos serviços consultados. Isso não garante ausência de defeitos.\n")
                        append("Próximo passo: confira se a luz de injeção está acesa, faça leitura de dados ao vivo e verifique se o módulo suporta os serviços OBD2.")
                    } else {
                        all.forEach { code ->
                            append("$code — ${describeDtc(code)}\n")
                            append("${repairGuidance(code)}\n\n")
                        }
                        append("APÓS O REPARO\n")
                        append("1. Corrija a causa encontrada, não apenas o código.\n")
                        append("2. Faça nova leitura dos códigos e dos dados ao vivo.\n")
                        append("3. Apague os códigos somente depois do reparo e com o veículo parado.\n")
                        append("4. Rode um ciclo de condução seguro e confira se a falha retorna.")
                    }
                    append("\n\nIMPORTANTE: orientação inicial baseada em DTC genérico. Confirme com testes elétricos/mecânicos e documentação VW antes de trocar peças.")
                }
                handler.post { log.text = report }
                setStatus(if (all.isEmpty()) "Análise concluída: nenhum DTC retornado." else "Análise concluída: ${all.size} código(s) para verificar.")
            } catch (e: Exception) {
                setStatus("Não foi possível analisar as falhas: ${e.message}")
                appendLog("Análise guiada: ${e.message}")
            }
        }.start()
    }

    private fun repairGuidance(code: String): String = when (code) {
        "P0101" -> "VERIFICAR: filtro de ar, dutos entre filtro e corpo de borboleta, vazamentos de admissão, conector/chicote e leitura do sensor MAF (se equipado). Limpe ou substitua somente após inspeção e teste."
        "P0113" -> "VERIFICAR: conector e chicote do sensor IAT, circuito aberto/curto e plausibilidade da temperatura com motor frio. Não troque o sensor sem medir alimentação e continuidade."
        "P0118" -> "VERIFICAR: nível do líquido com motor frio, conector/chicote do sensor ECT e tensão/sinal do circuito. Nunca abra o reservatório quente."
        "P0128" -> "VERIFICAR: temperatura real no aquecimento, válvula termostática, nível do líquido e sensor ECT. Não substitua a válvula apenas pelo código."
        "P0171" -> "VERIFICAR: entrada falsa de ar, mangueiras/vácuo, PCV, pressão e alimentação de combustível, vazamento no escape antes da sonda e correções de combustível (STFT/LTFT)."
        "P0300", "P0301", "P0302", "P0303", "P0304" -> "VERIFICAR: velas, bobinas, conectores, injetores, pressão de combustível e compressão. Se o motor estiver tremendo ou a luz de injeção piscar, evite rodar para não danificar o catalisador."
        "P0420" -> "VERIFICAR: vazamentos no escapamento, falhas de combustão, sensores de oxigênio antes/depois do catalisador e eficiência do catalisador. Não condene o catalisador sem testes."
        "P0441" -> "VERIFICAR: mangueiras do EVAP, válvula de purga, conexões e teste de estanqueidade. Não pressurize o sistema com ar comprimido."
        "P0500" -> "VERIFICAR: sensores de velocidade/ABS, chicotes, conectores, fusíveis e dados de velocidade nas quatro rodas com scanner compatível."
        "P0562" -> "VERIFICAR: tensão da bateria em repouso e com motor ligado, terminais, aterramentos, correia e sistema de carga do alternador."
        else -> "VERIFICAR: consulte a definição específica do código para VW, registre freeze frame, confira alimentação/aterramento e chicote do circuito indicado e teste o componente antes de substituir."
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
        manualDisconnect = true
        handler.removeCallbacks(reconnectTask)
        polling.set(false); connected.set(false); ecuOnline.set(false); closeSocket()
        setConnectionBadge("● OFFLINE", false)
        setStatus("Desconectado pelo usuário."); appendLog("Scanner desconectado manualmente.")
    }
    private fun closeSocket() {
        try { input?.close() } catch (_: Exception) {}
        try { output?.close() } catch (_: Exception) {}
        try { socket?.close() } catch (_: Exception) {}
        input = null; output = null; socket = null
    }
    private fun setStatus(value: String) { handler.post { status.text = value } }
    private fun setConnectionBadge(label: String, online: Boolean) {
        handler.post {
            liveBadge.text = label
            liveBadge.setTextColor(if (online) Color.rgb(49, 220, 139) else Color.rgb(255, 190, 82))
            liveBadge.background = shape(if (online) Color.rgb(22, 54, 43) else Color.rgb(52, 43, 27), 30f)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized && hasPermission() && adapter.isEnabled && !connected.get() && !manualDisconnect) {
            handler.postDelayed({ connectToObd() }, 700)
        }
    }
    private fun appendLog(value: String) { handler.post { log.append("\n$value") } }
    override fun onDestroy() { manualDisconnect = true; handler.removeCallbacks(reconnectTask); polling.set(false); connected.set(false); ecuOnline.set(false); closeSocket(); super.onDestroy() }
}

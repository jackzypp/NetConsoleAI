package com.netconsole.ai

import android.bluetooth.*
import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.nio.charset.Charset
import java.util.UUID

enum class ConnectionState { Disconnected, Connecting, Connected }

data class ConsoleMessage(
    val id: Long,
    val sender: String,
    val content: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class CommandGroup(
    val id: String,
    val name: String,
    val commands: List<CommandItem>
)

data class CommandItem(
    val title: String,
    val command: String,
    val description: String
)

data class DiagnosticResult(
    val isAnomaly: Boolean,
    val summary: String,
    val rootCause: String,
    val recommendedActions: List<String>
)

data class CidrResult(
    val networkAddress: String,
    val broadcastAddress: String,
    val usableHosts: Long,
    val subnetMask: String
)

class BluetoothConsoleManager(private val context: Context) {

    private val bluetoothManager: BluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager.adapter

    private var rfcommSocket: BluetoothSocket? = null
    private var bleGatt: BluetoothGatt? = null
    private var bleTxCharacteristic: BluetoothGattCharacteristic? = null

    private val _connectionState = MutableStateFlow(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState

    private val _consoleOutput = MutableStateFlow<List<ConsoleMessage>>(emptyList())
    val consoleOutput: StateFlow<List<ConsoleMessage>> = _consoleOutput

    private val handler = Handler(Looper.getMainLooper())

    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        val RX_SERVICE_UUID: UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
        val RX_CHAR_UUID: UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E")
        val TX_CHAR_UUID: UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E")
        val CCC_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")
    }

    fun bondedDevices(): List<BluetoothDevice> =
        try { bluetoothAdapter?.bondedDevices?.toList() ?: emptyList() } catch (e: SecurityException) { emptyList() }

    fun connectSPP(device: BluetoothDevice) {
        if (bluetoothAdapter?.isEnabled == false) return
        _connectionState.value = ConnectionState.Connecting
        Thread {
            try {
                rfcommSocket = device.createRfcommSocketToServiceRecord(SPP_UUID)
                rfcommSocket?.connect()
                _connectionState.value = ConnectionState.Connected
                appendOutput("System", "已成功通过 SPP 建立串口连接: ${device.name}")
                listenToInputStream()
            } catch (e: Exception) {
                closeConnection()
                handler.post { appendOutput("System", "SPP 连接失败: ${e.localizedMessage}") }
            }
        }.start()
    }

    fun connectBLE(device: BluetoothDevice) {
        if (bluetoothAdapter?.isEnabled == false) return
        _connectionState.value = ConnectionState.Connecting
        device.connectGatt(context, false, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    bleGatt = gatt
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    _connectionState.value = ConnectionState.Disconnected
                }
            }
            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    val service = gatt.getService(RX_SERVICE_UUID)
                    bleTxCharacteristic = service?.getCharacteristic(TX_CHAR_UUID)
                    val rxChar = service?.getCharacteristic(RX_CHAR_UUID)
                    if (rxChar != null) {
                        gatt.setCharacteristicNotification(rxChar, true)
                        rxChar.getDescriptor(CCC_UUID)?.let { desc ->
                            @Suppress("DEPRECATION")
                            desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            @Suppress("DEPRECATION")
                            gatt.writeDescriptor(desc)
                        }
                    }
                    _connectionState.value = ConnectionState.Connected
                    appendOutput("System", "BLE UART 服务加载成功")
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                if (characteristic.uuid == RX_CHAR_UUID) {
                    val data = characteristic.getStringValue(0)
                    if (!data.isNullOrBlank()) {
                        appendOutput("Device", sanitizeAnsi(data))
                    }
                }
            }
        })
    }

    fun sendCommand(command: String) {
        val formattedCommand = command.trimEnd() + "\r\n"
        appendOutput("Local", command)
        if (_connectionState.value != ConnectionState.Connected) {
            appendOutput("System", "错误：当前未建立蓝牙连接")
            return
        }
        if (rfcommSocket != null && rfcommSocket!!.isConnected) {
            Thread {
                try {
                    rfcommSocket!!.outputStream.write(formattedCommand.toByteArray(Charsets.UTF_8))
                    rfcommSocket!!.outputStream.flush()
                } catch (e: IOException) {
                    appendOutput("System", "指令发送失败: ${e.localizedMessage}")
                }
            }.start()
        } else if (bleTxCharacteristic != null) {
            @Suppress("DEPRECATION")
            bleTxCharacteristic?.value = formattedCommand.toByteArray(Charsets.UTF_8)
            bleTxCharacteristic?.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            @Suppress("DEPRECATION")
            bleGatt?.writeCharacteristic(bleTxCharacteristic)
        }
    }

    private fun listenToInputStream() {
        val inputStream = rfcommSocket?.inputStream ?: return
        val buffer = ByteArray(1024)
        try {
            while (true) {
                val bytes = inputStream.read(buffer)
                if (bytes > 0) {
                    val rawStr = String(buffer, 0, bytes, Charset.defaultCharset())
                    appendOutput("Device", sanitizeAnsi(rawStr))
                } else if (bytes < 0) break
            }
        } catch (e: IOException) {
            _connectionState.value = ConnectionState.Disconnected
        }
    }

    private fun sanitizeAnsi(input: String): String {
        val ansiRegex = "\u001B\\[[;\\d]*m|\u001B\\[[0-9;]*[a-zA-Z]".toRegex()
        return input.replace(ansiRegex, "")
    }

    fun appendOutput(sender: String, content: String) {
        val msg = ConsoleMessage(id = System.nanoTime(), sender = sender, content = content)
        _consoleOutput.value = (_consoleOutput.value + msg).takeLast(500)
    }

    fun closeConnection() {
        try {
            rfcommSocket?.close()
            bleGatt?.close()
        } catch (e: Exception) {
        }
        rfcommSocket = null
        bleGatt = null
        bleTxCharacteristic = null
        _connectionState.value = ConnectionState.Disconnected
    }
}

object VendorCommandCatalog {
    val allCatalogs = listOf(
        CommandGroup("cisco", "Cisco IOS / IOS-XE", listOf(
            CommandItem("查看接口状态", "show ip interface brief", "显示所有接口IP及UP/DOWN状态"),
            CommandItem("查看路由表", "show ip route", "查看动态与静态路由表"),
            CommandItem("查看 VLAN", "show vlan brief", "查看二层VLAN划分"),
            CommandItem("查看 OSPF 邻居", "show ip ospf neighbor", "检查OSPF邻接关系状态"),
            CommandItem("清除错包计数", "clear counters", "清空接口错包及流量计数器"),
            CommandItem("保存配置", "write memory", "保存当前生效配置到NVRAM")
        )),
        CommandGroup("huawei", "Huawei VRP", listOf(
            CommandItem("查看接口简表", "display interface brief", "物理及协议接口状态汇总"),
            CommandItem("查看 IP 路由", "display ip routing-table", "查看全局IP路由表"),
            CommandItem("查看 VLAN 信息", "display vlan summary", "查看VLAN资源及成员"),
            CommandItem("查看 OSPF 邻居", "display ospf peer brief", "检查OSPF邻居建立情况"),
            CommandItem("保存配置", "save", "保存配置到闪存")
        )),
        CommandGroup("h3c", "H3C Comware", listOf(
            CommandItem("查看接口简表", "display interface brief", "接口状态快速检查"),
            CommandItem("查看路由表", "display ip routing-table", "IP路由表查看"),
            CommandItem("查看 OSPF 邻居", "display ospf peer brief", "OSPF邻居状态"),
            CommandItem("保存配置", "save force", "强制保存当前配置")
        )),
        CommandGroup("ruijie", "Ruijie RGOS", listOf(
            CommandItem("查看接口状态", "show interface status", "接口链路状态汇总"),
            CommandItem("查看 IP 路由", "show ip route", "路由表查询"),
            CommandItem("保存配置", "write", "保存当前配置")
        ))
    )
}

object NetworkTools {
    fun calculateCidr(ip: String, prefix: Int): CidrResult? {
        return try {
            val addressBytes = InetAddress.getByName(ip).address
            if (addressBytes.size != 4 || prefix !in 0..32) return null
            var mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
            val ipInt = ipToInt(ip)
            val netInt = ipInt and mask
            val broadInt = (netInt or (mask.inv())) and 0xFFFFFFFFL
            CidrResult(
                networkAddress = intToIp(netInt),
                broadcastAddress = intToIp(broadInt),
                usableHosts = if (prefix >= 31) 0L else (1L shl (32 - prefix)) - 2L,
                subnetMask = intToIp(mask)
            )
        } catch (e: Exception) {
            null
        }
    }
    private fun ipToInt(ip: String): Long {
        return InetAddress.getByName(ip).address.fold(0L) { acc, byte ->
            (acc shl 8) or (byte.toLong() and 0xFF)
        }
    }
    private fun intToIp(ip: Long): String {
        return "${(ip shr 24) and 0xFF}.${(ip shr 16) and 0xFF}.${(ip shr 8) and 0xFF}.${ip and 0xFF}"
    }
    fun testTcpPort(host: String, port: Int, timeoutMs: Int = 3000): Boolean {
        return try {
            java.net.Socket().use { socket ->
                socket.connect(java.net.InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (e: IOException) {
            false
        }
    }
}

class AiDiagnosticEngine {
    fun analyzeOffline(consoleLogs: List<String>): DiagnosticResult? {
        val mergedLog = consoleLogs.joinToString("\n")
        if (mergedLog.contains("err-disabled", ignoreCase = true)) {
            return DiagnosticResult(
                isAnomaly = true,
                summary = "检测到接口处于 err-disabled 状态",
                rootCause = "端口安全违例、BPDU Guard 触发或 EtherChannel 配置不匹配导致系统自动关闭端口。",
                recommendedActions = listOf("shutdown", "no shutdown", "errdisable recovery cause bpduguard", "errdisable recovery interval 30")
            )
        }
        if (mergedLog.contains("line protocol is DOWN", ignoreCase = true)) {
            return DiagnosticResult(
                isAnomaly = true,
                summary = "物理层 UP 但数据链路层 DOWN",
                rootCause = "双工模式不匹配、封装协议（HDLC/PPP）不一致或两端 VLAN 划分错误。",
                recommendedActions = listOf("duplex full", "speed 1000", "display this interface")
            )
        }
        if (mergedLog.contains("ExStart/EXCHANGE", ignoreCase = true) || mergedLog.contains("MTU", ignoreCase = true)) {
            return DiagnosticResult(
                isAnomaly = true,
                summary = "OSPF 邻接关系在 ExStart 阶段卡住",
                rootCause = "通常由两端接口 MTU 不一致引起，导致 DD 报文无法交互。",
                recommendedActions = listOf("ip ospf mtu-ignore", "mtu 1500")
            )
        }
        return null
    }

    suspend fun analyzeOnline(
        apiEndpoint: String,
        apiKey: String,
        modelName: String,
        recentLogs: String
    ): DiagnosticResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext DiagnosticResult(
                false, "未配置 API Key", "请在设置中输入在线 AI 的 API Key。", emptyList()
            )
        }
        val client = OkHttpClient()
        val json = JSONObject().apply {
            put("model", modelName)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", "你是一个资深网络工程师。请分析用户提供的交换机/路由器控制台日志，指出可能存在的网络故障，并直接给出可执行的修复 CLI 指令。")
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", "控制台日志如下：\n$recentLogs")
                })
            })
        }
        val request = Request.Builder()
            .url(apiEndpoint.trimEnd('/') + "/v1/chat/completions")
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(json.toString().toRequestBody("application/json".toMediaType()))
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw Exception("API 请求失败: ${response.code}")
                val responseBody = response.body?.string() ?: ""
                val jsonObject = JSONObject(responseBody)
                val choices = jsonObject.getJSONArray("choices")
                val content = choices.getJSONObject(0).getJSONObject("message").getString("content")
                DiagnosticResult(
                    isAnomaly = true,
                    summary = "在线 AI 分析完成",
                    rootCause = content,
                    recommendedActions = emptyList()
                )
            }
        } catch (e: Exception) {
            DiagnosticResult(
                false, "在线分析异常", e.localizedMessage ?: "未知错误", emptyList()
            )
        }
    }
}

class MainViewModel(
    private val btManager: BluetoothConsoleManager
) {
    private val aiEngine = AiDiagnosticEngine()
    private val _aiDiagnosticResult = MutableStateFlow<DiagnosticResult?>(null)
    val aiDiagnosticResult: StateFlow<DiagnosticResult?> = _aiDiagnosticResult
    val consoleOutput = btManager.consoleOutput
    val connectionState = btManager.connectionState
    val catalogs = VendorCommandCatalog.allCatalogs

    fun sendCommand(cmd: String) {
        btManager.sendCommand(cmd)
    }

    fun runOfflineDiagnostics() {
        val recentLogs = consoleOutput.value.takeLast(20).map { it.content }
        val result = aiEngine.analyzeOffline(recentLogs)
        if (result != null) {
            _aiDiagnosticResult.value = result
            btManager.appendOutput("AI System", result.summary + "\n" + result.rootCause +
                "\n建议指令:\n" + result.recommendedActions.joinToString("\n"))
        } else {
            btManager.appendOutput("AI System", "离线规则未匹配到常见故障特征，建议使用在线 AI 进行深度分析。")
        }
    }

    fun close() {
        btManager.closeConnection()
    }
}

package com.netconsole.ai

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : Activity() {

    private lateinit var btManager: BluetoothConsoleManager
    private lateinit var viewModel: MainViewModel
    private lateinit var outputView: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var statusView: TextView
    private lateinit var statusDot: View
    private val scope = CoroutineScope(Dispatchers.Main + Job())

    private val colorBg = Color.parseColor("#0B1220")
    private val colorCard = Color.parseColor("#0E1626")
    private val colorCardBorder = Color.parseColor("#1E2E4A")
    private val colorPrimary = Color.parseColor("#2563EB")
    private val colorPrimaryPressed = Color.parseColor("#1D4ED8")
    private val colorTool = Color.parseColor("#1B2942")
    private val colorToolPressed = Color.parseColor("#24365A")
    private val colorToolBorder = Color.parseColor("#2A3D5F")
    private val colorDangerBg = Color.parseColor("#2A1618")
    private val colorDangerBorder = Color.parseColor("#B5443C")
    private val colorDangerText = Color.parseColor("#FF8A7A")
    private val colorTextPrimary = Color.parseColor("#EAF1FB")
    private val colorTextSecondary = Color.parseColor("#8FA3BF")
    private val colorConsoleText = Color.parseColor("#8FE3AE")
    private val colorDotDisconnected = Color.parseColor("#8A94A6")
    private val colorDotConnecting = Color.parseColor("#F5C542")
    private val colorDotConnected = Color.parseColor("#34D399")

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun rounded(fill: Int, stroke: Int? = null, radiusDp: Int = 12): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun buttonBackground(fill: Int, pressed: Int, stroke: Int? = null): StateListDrawable =
        StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), rounded(pressed, stroke))
            addState(intArrayOf(), rounded(fill, stroke))
        }

    private fun makeButton(
        label: String,
        fill: Int,
        pressed: Int,
        textColor: Int,
        stroke: Int? = null,
        onClick: () -> Unit
    ): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(textColor)
        background = buttonBackground(fill, pressed, stroke)
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(4), 0, dp(4), 0)
        setOnClickListener { onClick() }
    }

    private fun buttonRow(buttons: List<Button>): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            buttons.forEachIndexed { index, button ->
                val params = LinearLayout.LayoutParams(0, dp(48), 1f)
                if (index < buttons.lastIndex) params.marginEnd = dp(8)
                addView(button, params)
            }
        }

    private fun setStatus(state: ConnectionState) {
        val (label, dotColor) = when (state) {
            ConnectionState.Connected -> "已连接" to colorDotConnected
            ConnectionState.Connecting -> "连接中…" to colorDotConnecting
            ConnectionState.Disconnected -> "未连接" to colorDotDisconnected
        }
        statusView.text = label
        statusView.setTextColor(dotColor)
        statusDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(dotColor)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        btManager = BluetoothConsoleManager(this)
        viewModel = MainViewModel(btManager)

        window.statusBarColor = colorBg
        window.navigationBarColor = colorBg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colorBg)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusDot = View(this)
        statusRow.addView(statusDot, LinearLayout.LayoutParams(dp(10), dp(10)).apply {
            marginEnd = dp(8)
        })
        statusRow.addView(TextView(this).apply {
            text = "NetConsole AI"
            textSize = 19f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(colorTextPrimary)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        statusView = TextView(this).apply {
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            background = rounded(colorTool, colorToolBorder, radiusDp = 999)
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        statusRow.addView(statusView)
        root.addView(statusRow)
        setStatus(ConnectionState.Disconnected)

        root.addView(TextView(this).apply {
            text = "蓝牙串口 / BLE 网络控制台"
            textSize = 13f
            setTextColor(colorTextSecondary)
            setPadding(dp(18), dp(4), 0, dp(14))
        })

        val btnRow = buttonRow(listOf(
            makeButton("连接蓝牙(SPP)", colorPrimary, colorPrimaryPressed, Color.WHITE) {
                pickDevice(ble = false)
            },
            makeButton("连接BLE", colorPrimary, colorPrimaryPressed, Color.WHITE) {
                pickDevice(ble = true)
            },
            makeButton("断开", colorDangerBg, colorDangerBg, colorDangerText, colorDangerBorder) {
                btManager.closeConnection()
            }
        ))
        root.addView(btnRow)

        val btnRow2 = buttonRow(listOf(
            makeButton("常用指令", colorTool, colorToolPressed, colorTextPrimary, colorToolBorder) {
                pickCommand()
            },
            makeButton("AI离线排障", colorTool, colorToolPressed, colorTextPrimary, colorToolBorder) {
                viewModel.runOfflineDiagnostics()
            },
            makeButton("CIDR计算", colorTool, colorToolPressed, colorTextPrimary, colorToolBorder) {
                cidrDialog()
            }
        )).apply {
            setPadding(0, dp(10), 0, dp(14))
        }
        root.addView(btnRow2)

        outputView = TextView(this).apply {
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(colorConsoleText)
            setLineSpacing(0f, 1.35f)
            setTextIsSelectable(true)
        }
        scrollView = ScrollView(this).apply {
            background = rounded(colorCard, colorCardBorder, radiusDp = 16)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            isFillViewport = true
        }
        scrollView.addView(outputView, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scrollView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        val input = EditText(this).apply {
            hint = "输入命令，如 show ip interface brief"
            textSize = 14f
            typeface = Typeface.MONOSPACE
            setTextColor(colorTextPrimary)
            setHintTextColor(colorTextSecondary)
            background = rounded(colorCard, colorCardBorder, radiusDp = 12)
            setPadding(dp(14), 0, dp(14), 0)
            setSingleLine(true)
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, dp(50), 1f).apply {
            marginEnd = dp(8)
        })
        inputRow.addView(
            makeButton("发送", colorPrimary, colorPrimaryPressed, Color.WHITE) {
                val cmd = input.text.toString().trim()
                if (cmd.isNotEmpty()) { viewModel.sendCommand(cmd); input.setText("") }
            },
            LinearLayout.LayoutParams(dp(84), dp(50))
        )
        root.addView(inputRow)
        setContentView(root)

        requestBtPermissions()
        btManager.appendOutput("System", "NetConsole AI 已启动。先在系统蓝牙里配对串口/BLE设备，再点连接。")

        scope.launch {
            viewModel.consoleOutput.collect { msgs ->
                outputView.text = msgs.joinToString("\n") { "[${it.sender}] ${it.content}" }
                scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
            }
        }
        scope.launch {
            viewModel.connectionState.collect { st -> setStatus(st) }
        }
    }

    private fun requestBtPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            val perms = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
            if (perms.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
                requestPermissions(perms, 1)
            }
        }
    }

    private fun pickDevice(ble: Boolean) {
        requestBtPermissions()
        val devices = btManager.bondedDevices()
        if (devices.isEmpty()) {
            btManager.appendOutput("System", "没有已配对蓝牙设备，请先到系统设置配对。")
            return
        }
        val names = devices.map { "${it.name ?: "未知"} (${it.address})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(if (ble) "选择 BLE 设备" else "选择 SPP 设备")
            .setItems(names) { _, which ->
                if (ble) btManager.connectBLE(devices[which]) else btManager.connectSPP(devices[which])
            }
            .show()
    }

    private fun pickCommand() {
        val groups = viewModel.catalogs
        AlertDialog.Builder(this)
            .setTitle("选择厂商")
            .setItems(groups.map { it.name }.toTypedArray()) { _, gi ->
                val cmds = groups[gi].commands
                AlertDialog.Builder(this)
                    .setTitle(groups[gi].name)
                    .setItems(cmds.map { "${it.title}: ${it.command}" }.toTypedArray()) { _, ci ->
                        viewModel.sendCommand(cmds[ci].command)
                    }
                    .show()
            }
            .show()
    }

    private fun cidrDialog() {
        val input = EditText(this).apply { hint = "如 192.168.1.10/24" }
        AlertDialog.Builder(this)
            .setTitle("CIDR 计算")
            .setView(input)
            .setPositiveButton("计算") { _, _ ->
                val parts = input.text.toString().trim().split("/")
                val r = if (parts.size == 2) NetworkTools.calculateCidr(parts[0], parts[1].toIntOrNull() ?: -1) else null
                btManager.appendOutput("CIDR", r?.let {
                    "网络 ${it.networkAddress} 广播 ${it.broadcastAddress} 掩码 ${it.subnetMask} 可用主机 ${it.usableHosts}"
                } ?: "输入格式错误，例 192.168.1.10/24")
            }
            .setNegativeButton("取消", null)
            .show()
    }

    override fun onDestroy() {
        viewModel.close()
        super.onDestroy()
    }
}

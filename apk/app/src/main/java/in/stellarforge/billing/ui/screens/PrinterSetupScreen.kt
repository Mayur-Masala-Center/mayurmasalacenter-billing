package `in`.stellarforge.billing.ui.screens

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import `in`.stellarforge.billing.data.model.Bill
import `in`.stellarforge.billing.printer.BluetoothPrinterManager
import `in`.stellarforge.billing.printer.ConnectionStatus
import `in`.stellarforge.billing.printer.PrintState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrinterSetupScreen(
    onBack: () -> Unit,
    printerManager: BluetoothPrinterManager? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var hasPermission by remember { mutableStateOf(checkBluetoothPermission(context)) }
    var selectedMac by remember { mutableStateOf(printerManager?.getSavedPrinterMac()) }
    var paperWidth by remember { mutableStateOf(printerManager?.getSavedPaperWidth()?.toString() ?: "80") }
    var useThermer by remember { mutableStateOf(printerManager?.isThermerEnabled() ?: false) }
    var isPersistent by remember { mutableStateOf(printerManager?.isPersistentEnabled() ?: true) }
    val isThermerInstalled = remember { printerManager?.isThermerInstalled() ?: false }
    val defaultPrintStateFlow = remember { kotlinx.coroutines.flow.MutableStateFlow<PrintState>(PrintState.Idle) }
    val printState by (printerManager?.printState ?: defaultPrintStateFlow).collectAsState()
    val defaultConnectionFlow = remember { kotlinx.coroutines.flow.MutableStateFlow<ConnectionStatus>(ConnectionStatus.Disconnected) }
    val connectionStatus by (printerManager?.connectionStatus ?: defaultConnectionFlow).collectAsState()

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { perms ->
        hasPermission = perms.values.all { it }
    }

    Scaffold(
        containerColor = Color(0xFF0D1117),
        topBar = {
            TopAppBar(
                title = { Text("Printer Setup", color = Color.White, fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF161B22))
            )
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {

            // Persistent Connection Status Card
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF161B22))) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Persistent Connection (Keep-Alive)", fontWeight = FontWeight.SemiBold, color = Color.White)
                                Spacer(Modifier.height(4.dp))
                                val (statusText, statusColor) = when (connectionStatus) {
                                    is ConnectionStatus.Connected -> "🟢 Connected & Active" to Color(0xFF00C9A7)
                                    is ConnectionStatus.Connecting -> "⏳ Connecting..." to Color(0xFFE3B341)
                                    is ConnectionStatus.Disconnected -> "🔴 Disconnected" to Color(0xFFFF6B6B)
                                }
                                Text(statusText, color = statusColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(2.dp))
                                Text("Sends keep-alive pings so DCode printer never sleeps", color = Color(0xFF8B949E), fontSize = 11.sp)
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (connectionStatus is ConnectionStatus.Connected) {
                                    OutlinedButton(
                                        onClick = { printerManager?.disconnect() },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(36.dp)
                                    ) { Text("Disconnect", color = Color(0xFFFF6B6B), fontSize = 12.sp) }
                                } else {
                                    Button(
                                        onClick = { printerManager?.reconnect() },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C9A7)),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        modifier = Modifier.height(36.dp)
                                    ) { Text("Connect", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                }
                            }
                        }
                    }
                }
            }

            if (!hasPermission) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF161B22))) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Bluetooth Permission Required", fontWeight = FontWeight.SemiBold, color = Color.White)
                            Spacer(Modifier.height(8.dp))
                            Text("This app needs Bluetooth permission to discover and connect to your thermal printer directly without third-party bridges.", color = Color(0xFF8B949E), fontSize = 13.sp)
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
                                    } else {
                                        arrayOf(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN)
                                    }
                                    permLauncher.launch(perms)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C9A7))
                            ) { Text("Grant Permission", color = Color.Black) }
                        }
                    }
                }
            } else {
                val pairedDevices = printerManager?.getPairedPrinters() ?: emptyList()

                item { Text("Paired Bluetooth Thermal Printers", fontWeight = FontWeight.SemiBold, color = Color.White) }

                if (pairedDevices.isEmpty()) {
                    item { Text("No paired devices found. Pair your printer in phone's Android Bluetooth Settings first.", color = Color(0xFF8B949E), fontSize = 13.sp) }
                } else {
                    items(pairedDevices) { device ->
                        val name = try { device.name ?: "Unknown Printer" } catch (e: SecurityException) { "Unknown Printer" }
                        val mac = try { device.address } catch (e: SecurityException) { "" }
                        val isSelected = mac == selectedMac
                        Card(colors = CardDefaults.cardColors(containerColor = if (isSelected) Color(0xFF00C9A7).copy(alpha = 0.1f) else Color(0xFF161B22))) {
                            Row(modifier = Modifier.padding(16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(name, color = Color.White, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal)
                                    Text(mac, color = Color(0xFF8B949E), fontSize = 12.sp)
                                }
                                if (isSelected) {
                                    Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF00C9A7))
                                } else {
                                    OutlinedButton(onClick = {
                                        selectedMac = mac
                                        printerManager?.savePrinterMac(mac)
                                    }) { Text("Select", color = Color(0xFF00C9A7)) }
                                }
                            }
                        }
                    }
                }

                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF161B22))) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Use Thermer App", fontWeight = FontWeight.SemiBold, color = Color.White)
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        if (isThermerInstalled) "Thermer (Bluetooth Print) is detected on your phone"
                                        else "Print via Thermer (mate.bluetoothprint) companion app",
                                        color = if (isThermerInstalled) Color(0xFF00C9A7) else Color(0xFF8B949E),
                                        fontSize = 12.sp
                                    )
                                }
                                Switch(
                                    checked = useThermer,
                                    onCheckedChange = {
                                        useThermer = it
                                        printerManager?.setThermerEnabled(it)
                                    },
                                    colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF00C9A7))
                                )
                            }
                        }
                    }
                }

                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF161B22))) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Thermal Paper Width", fontWeight = FontWeight.SemiBold, color = Color.White)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                listOf("58", "80").forEach { w ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(
                                            selected = paperWidth == w,
                                            onClick = {
                                                paperWidth = w
                                                context.getSharedPreferences("printer_prefs", Context.MODE_PRIVATE)
                                                    .edit().putString("paper_width", w).apply()
                                            },
                                            colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF00C9A7))
                                        )
                                        Text("${w}mm (3-inch)" .takeIf { w == "80" } ?: "58mm (2-inch)", color = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                coroutineScope.launch {
                                    printerManager?.testPrint(forceDirect = true)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C9A7)),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) { Text("🖨️ Direct Bluetooth Test Print", color = Color.Black, fontWeight = FontWeight.Bold) }

                        OutlinedButton(
                            onClick = {
                                coroutineScope.launch {
                                    // Generate a sample test bill
                                    val dummyBill = Bill(
                                        id = "test-print-sample",
                                        billNo = 999999,
                                        customerName = "Sample Customer",
                                        totalAmount = 100.0,
                                        paymentMode = "cash",
                                        status = "final",
                                        createdAt = System.currentTimeMillis()
                                    )
                                    printerManager?.printViaThermer(dummyBill)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF00C9A7))
                        ) {
                            Text("📱 Test Print via Thermer App", color = Color(0xFF00C9A7), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

private fun checkBluetoothPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH) == PackageManager.PERMISSION_GRANTED
    }
}

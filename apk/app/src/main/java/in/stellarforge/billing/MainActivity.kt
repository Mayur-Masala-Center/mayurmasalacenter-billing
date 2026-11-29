package `in`.stellarforge.billing

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import `in`.stellarforge.billing.auth.AuthState
import `in`.stellarforge.billing.printer.BluetoothPrinterManager
import `in`.stellarforge.billing.sync.SyncScheduler
import `in`.stellarforge.billing.ui.components.BottomNavBar
import `in`.stellarforge.billing.ui.navigation.BillingNavGraph
import `in`.stellarforge.billing.ui.theme.StellarForgeBillingTheme
import `in`.stellarforge.billing.ui.viewmodels.AuthViewModel
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val authViewModel: AuthViewModel by viewModels()
    @Inject lateinit var printerManager: BluetoothPrinterManager

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Auto-sync when network becomes available (handles offline → online transition)
        registerNetworkCallback()

        setContent {
            StellarForgeBillingTheme {
                val authState by authViewModel.authState.collectAsState()
                val navController = rememberNavController()

                val currentUser = (authState as? AuthState.Authenticated)?.user

                Scaffold(
                    bottomBar = { BottomNavBar(navController, currentUser) }
                ) { innerPadding ->
                    BillingNavGraph(
                        navController = navController,
                        authState = authState,
                        printerManager = printerManager,
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }

    private fun registerNetworkCallback() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // Network just became available — push any pending outbox entries immediately
                SyncScheduler.enqueueImmediate(applicationContext)
            }
        }
        cm.registerNetworkCallback(request, cb)
        networkCallback = cb
    }

    override fun onDestroy() {
        super.onDestroy()
        networkCallback?.let {
            getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it)
        }
    }
}

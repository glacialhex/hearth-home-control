package com.glacialhex.hearth.ui

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import com.glacialhex.hearth.link.BluetoothAccess

/**
 * Asks for the Bluetooth permissions. Android stops showing its dialog after two
 * refusals; then this opens the app's page in system settings instead.
 */
@Composable
fun rememberBluetoothPermission(onGranted: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val asked = remember { booleanArrayOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        when {
            BluetoothAccess.canScan(context) -> onGranted()
            // Refused without a dialog: only system settings can change it now.
            asked[0] && activity != null && !canAskAgain(activity) -> openAppSettings(context)
        }
        asked[0] = true
    }
    return {
        if (BluetoothAccess.canScan(context)) onGranted() else launcher.launch(BluetoothAccess.scanPermissions)
    }
}

private fun canAskAgain(activity: Activity) =
    BluetoothAccess.scanPermissions.any { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }

private fun openAppSettings(context: Context) = context.startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
)

@Composable
fun AllowBluetoothButton(onGranted: () -> Unit) {
    Button(rememberBluetoothPermission(onGranted)) { Text("Allow Bluetooth") }
}

@Composable
fun EnableBluetoothButton(onEnabled: () -> Unit) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) onEnabled()
    }
    Button({
        // Android's own "turn on Bluetooth?" dialog needs the permission first.
        if (BluetoothAccess.canConnect(context)) launcher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        else open(context, Settings.ACTION_BLUETOOTH_SETTINGS)
    }) { Text("Turn on Bluetooth") }
}

@Composable
fun LocationSettingsButton() {
    val context = LocalContext.current
    Button({ open(context, Settings.ACTION_LOCATION_SOURCE_SETTINGS) }) { Text("Open location settings") }
}

fun openBluetoothSettings(context: Context) = open(context, Settings.ACTION_BLUETOOTH_SETTINGS)

private fun open(context: Context, action: String) {
    try {
        context.startActivity(Intent(action))
    } catch (_: ActivityNotFoundException) {
        // A device without this settings page has nothing to turn on.
    }
}

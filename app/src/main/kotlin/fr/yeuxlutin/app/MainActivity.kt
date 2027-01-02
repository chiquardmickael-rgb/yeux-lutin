package fr.yeuxlutin.app

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {
    private val modele: Modele by viewModels()

    /** Ce que l'utilisateur voulait faire avant la question du système. */
    private var ensuite: (() -> Unit)? = null

    private val permissions = registerForActivityResult(RequestMultiplePermissions()) {
        if (autorise()) avecBluetooth(ensuite ?: modele::connecte)
        else modele.signale("Sans l’autorisation « Appareils à proximité », le téléphone ne peut pas joindre la figurine. Tu peux l’accorder dans Paramètres > Applications.")
    }

    private val allumage = registerForActivityResult(StartActivityForResult()) {
        if (modele.lutin.bluetoothActif) (ensuite ?: modele::connecte)()
        else modele.signale("Le Bluetooth du téléphone est éteint.")
    }

    // Le sélecteur du système : l'application ne voit que les photos choisies.
    private val galerie = registerForActivityResult(PickMultipleVisualMedia(Protocole.MAX_PHOTOS)) { modele.choisitPhotos(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ThemeLutin {
                Ecran(
                    modele = modele,
                    avecBluetooth = ::avecBluetooth,
                    ouvreGalerie = { galerie.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
                )
            }
        }
        if (savedInstanceState == null && !modele.parInternet && autorise() && modele.lutin.bluetoothActif) modele.connecte()
    }

    private fun autorise() = listOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT).all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun avecBluetooth(action: () -> Unit) {
        ensuite = action
        when {
            !autorise() -> permissions.launch(arrayOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT))
            !modele.lutin.bluetoothActif -> allumage.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            else -> action()
        }
    }
}

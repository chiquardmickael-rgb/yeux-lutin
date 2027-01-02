package fr.yeuxlutin.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlin.coroutines.resume

/** Panne à montrer telle quelle à l'utilisateur. */
open class Panne(message: String) : Exception(message)

/** Résultat annoncé par la figurine. */
class PhotoAbimee : Panne("Les images ne sont pas bien arrivées. Réessaie.")
class Refus : Panne("La figurine a refusé cette demande.")
class Attente : Panne("La figurine n’a pas encore fini.")

fun verifie(resultat: Int) {
    when (resultat) {
        0 -> Unit
        2 -> throw PhotoAbimee()
        3 -> throw Panne("La mémoire de la figurine est pleine ou abîmée.")
        4 -> throw Attente()
        else -> throw Refus()
    }
}

/** Liaison Bluetooth avec la figurine. Les appels se suivent : un seul échange à la fois. */
@SuppressLint("MissingPermission") // La permission est contrôlée par MainActivity avant tout appel.
class Lutin(private val contexte: Context) : Voie {
    private val manager = contexte.getSystemService(BluetoothManager::class.java)
    private val verrou = Mutex()
    private val etatRelie = MutableStateFlow(false)
    val relie: StateFlow<Boolean> = etatRelie

    private var gatt: BluetoothGatt? = null
    private var mtu = 23

    // Réponse attendue du système Bluetooth, puis réponses envoyées par la figurine.
    @Volatile private var attente: CompletableDeferred<ByteArray>? = null
    private val reponses = Channel<ByteArray>(Channel.UNLIMITED)

    val bluetoothActif get() = manager?.adapter?.isEnabled == true

    private val rappels = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, etat: Int) {
            if (etat == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                fini(status)
            } else if (g === gatt || gatt == null) {
                etatRelie.value = false
                g.close()
                if (g === gatt) gatt = null
                attente?.completeExceptionally(Panne("La liaison avec la figurine s’est coupée."))
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, valeur: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = valeur
            fini(BluetoothGatt.GATT_SUCCESS)
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = fini(status)
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = fini(status)
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = fini(status)
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, valeur: ByteArray, status: Int) = fini(status, valeur)

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, valeur: ByteArray) {
            reponses.trySend(valeur)
        }

        private fun fini(status: Int, valeur: ByteArray = ByteArray(0)) {
            val a = attente ?: return
            if (status == BluetoothGatt.GATT_SUCCESS) a.complete(valeur)
            else a.completeExceptionally(Panne("Le Bluetooth a refusé l’échange (code $status)."))
        }
    }

    /** Lance une opération Bluetooth et attend son résultat. */
    private suspend fun attends(delai: Long = 6000, lance: () -> Boolean): ByteArray {
        val a = CompletableDeferred<ByteArray>()
        attente = a
        try {
            if (!lance()) throw Panne("Le Bluetooth du téléphone est occupé. Réessaie.")
            return withTimeout(delai) { a.await() }
        } catch (_: TimeoutCancellationException) {
            throw Panne("La figurine ne répond pas.")
        } finally {
            attente = null
        }
    }

    /** Première fois : Android demande le code à 6 chiffres affiché sur la figurine. */
    private suspend fun associe(appareil: BluetoothDevice, demandeCode: () -> Unit) {
        if (appareil.bondState == BluetoothDevice.BOND_BONDED) return
        demandeCode()
        if (!appareil.createBond()) throw Panne("Le téléphone n’a pas pu lancer l’association. Réessaie.")
        var commence = false
        repeat(300) {
            delay(300)
            when (appareil.bondState) {
                BluetoothDevice.BOND_BONDED -> return
                BluetoothDevice.BOND_BONDING -> commence = true
                else -> if (commence || gatt == null) throw Panne("Association refusée. Débranche et rebranche la figurine, puis recopie le code qu’elle affiche.")
            }
        }
        throw Panne("Association trop longue. Débranche et rebranche la figurine, puis réessaie.")
    }

    suspend fun connecte(demandeCode: () -> Unit) = verrou.withLock {
        if (etatRelie.value) return@withLock
        if (!bluetoothActif) throw Panne("Le Bluetooth du téléphone est éteint.")
        val appareil = cherche()
        try {
            attends(10_000) {
                gatt = appareil.connectGatt(contexte, false, rappels, BluetoothDevice.TRANSPORT_LE)
                gatt != null
            }
            val g = gatt ?: throw Panne("La liaison avec la figurine s’est coupée.")
            associe(appareil, demandeCode)
            attends { g.requestMtu(517) }
            attends(10_000) { g.discoverServices() }
            g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
            // Lecture réservée au téléphone associé : elle prouve que la liaison est chiffrée.
            val etat = try {
                attends(20_000) { g.readCharacteristic(caracteristique(Protocole.ETAT)) }
            } catch (_: Panne) {
                throw Panne("La figurine ne reconnaît plus ce téléphone. Dans les réglages Bluetooth d’Android, oublie « Lutin », rebranche la figurine, puis réessaie.")
            }
            if (Protocole.litEtat(etat) == null) throw Panne("Téléverse d’abord le nouveau programme sur la carte de la figurine.")
            val reponse = caracteristique(Protocole.REPONSE)
            g.setCharacteristicNotification(reponse, true)
            val abonnement = reponse.getDescriptor(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"))
                ?: throw Panne("Le programme de la figurine n’est pas à jour.")
            attends { g.writeDescriptor(abonnement, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS }
            etatRelie.value = true
            demande(Protocole.regleHeure(LocalDateTime.now()))
            demande(Protocole.fuseau(ZoneId.systemDefault(), Instant.now()))
        } catch (e: Exception) {
            ferme()
            throw e
        }
    }

    private suspend fun cherche(): BluetoothDevice {
        val scanner = manager?.adapter?.bluetoothLeScanner ?: throw Panne("Le Bluetooth du téléphone est éteint.")
        val filtre = ScanFilter.Builder().setServiceUuid(ParcelUuid(Protocole.SERVICE)).build()
        val reglage = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        try {
            return withTimeout(12_000) {
                suspendCancellableCoroutine { suite ->
                    val rappel = object : ScanCallback() {
                        override fun onScanResult(type: Int, resultat: ScanResult) {
                            scanner.stopScan(this)
                            if (suite.isActive) suite.resume(resultat.device)
                        }

                        override fun onScanFailed(code: Int) {
                            if (suite.isActive) suite.resumeWith(Result.failure(Panne("La recherche Bluetooth a échoué (code $code).")))
                        }
                    }
                    suite.invokeOnCancellation { if (bluetoothActif) scanner.stopScan(rappel) }
                    scanner.startScan(listOf(filtre), reglage, rappel)
                }
            }
        } catch (_: TimeoutCancellationException) {
            throw Panne("Figurine introuvable. Vérifie qu’elle est branchée et proche du téléphone.")
        }
    }

    private fun caracteristique(id: UUID) = gatt?.getService(Protocole.SERVICE)?.getCharacteristic(id)
        ?: throw Panne("La liaison avec la figurine s’est coupée.")

    private suspend fun ecris(id: UUID, valeur: ByteArray, type: Int) {
        val c = caracteristique(id)
        repeat(20) {
            var occupe = false
            try {
                attends {
                    val code = gatt?.writeCharacteristic(c, valeur, type)
                    occupe = code == BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY
                    code == BluetoothStatusCodes.SUCCESS
                }
                return
            } catch (e: Panne) {
                if (!occupe) throw e
            }
            delay(15)
        }
        throw Panne("Le Bluetooth du téléphone est occupé. Réessaie.")
    }

    /** Envoie un ordre et attend l'accord de la figurine. */
    private suspend fun demande(o: ByteArray): ByteArray {
        while (reponses.tryReceive().isSuccess) Unit
        ecris(Protocole.ORDRE, o, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
        val r = try {
            withTimeout(12_000) {
                var recue: ByteArray
                do recue = reponses.receive() while (recue.size < 3 || recue[0] != o[0])
                recue
            }
        } catch (_: TimeoutCancellationException) {
            throw Panne("La figurine ne répond pas.")
        }
        verifie(r[2].toInt())
        return r.copyOfRange(3, r.size)
    }

    suspend fun etat(): Protocole.Etat? = verrou.withLock {
        val c = caracteristique(Protocole.ETAT)
        Protocole.litEtat(attends { gatt?.readCharacteristic(c) == true })
    }

    override suspend fun ordre(o: ByteArray) = verrou.withLock { demande(o) }

    /** Envoie l'album. L'ancien reste affiché tant que le nouveau n'est pas complet. */
    override suspend fun photos(photos: List<ByteArray>, avance: (Float) -> Unit) = verrou.withLock {
        val total = photos.sumOf { it.size }.toFloat()
        var envoyes = 0
        demande(Protocole.album(photos.size))
        photos.forEachIndexed { numero, jpeg ->
            var essai = 1
            while (true) {
                ecris(Protocole.ORDRE, Protocole.photo(jpeg), BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                val morceau = (mtu - 3).coerceIn(20, 500)
                for (debut in jpeg.indices step morceau) {
                    val fin = minOf(debut + morceau, jpeg.size)
                    ecris(Protocole.DONNEES, jpeg.copyOfRange(debut, fin), BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
                    avance((envoyes + fin) / total)
                }
                try {
                    demande(Protocole.photoFin(numero))
                    break
                } catch (_: PhotoAbimee) {
                    // Un morceau s'est perdu : on renvoie cette photo.
                    if (essai++ >= 3) throw Panne("La photo ${numero + 1} n’est pas bien arrivée. Rapproche le téléphone et réessaie.")
                }
            }
            envoyes += jpeg.size
        }
        demande(Protocole.albumFin())
        Unit
    }

    fun ferme() {
        etatRelie.value = false
        gatt?.let {
            it.disconnect()
            it.close()
        }
        gatt = null
    }
}

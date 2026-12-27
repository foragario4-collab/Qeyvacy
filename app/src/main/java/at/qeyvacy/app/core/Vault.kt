/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Verwendet die Module "database" und "crypto" aus KeePassDX (Kunzisoft, GPL v3)
 * zum Lesen und Schreiben von KeePass-Dateien (.kdbx).
 */
package at.qeyvacy.app.core

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.kunzisoft.keepass.database.crypto.EncryptionAlgorithm
import com.kunzisoft.keepass.database.crypto.kdf.KdfFactory
import com.kunzisoft.keepass.database.crypto.kdf.Limits
import com.kunzisoft.keepass.database.element.Entry
import com.kunzisoft.keepass.database.element.Group
import com.kunzisoft.keepass.database.element.MasterCredential
import com.kunzisoft.keepass.database.element.node.NodeIdUUID
import com.kunzisoft.keepass.database.exception.HeaderHmacMismatchException
import com.kunzisoft.keepass.database.exception.InvalidCredentialsDatabaseException
import com.kunzisoft.keepass.database.exception.KDFMemoryDatabaseException
import com.kunzisoft.keepass.hardware.HardwareKey
import com.kunzisoft.keepass.model.DatabaseInfo
import com.kunzisoft.keepass.model.EntryInfo
import com.kunzisoft.keepass.otp.OtpElement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.min
import kotlin.system.measureTimeMillis

/** Leichte Ansicht eines Eintrags für Listen (ohne Passwort im Klartext). */
data class EntryItem(
    val id: UUID,
    val title: String,
    val username: String,
    val url: String,
    val host: String?,
    val color: Int?,
    val hasPasskey: Boolean,
    val passkeyRp: String?,
    val hasOtp: Boolean,
    val strengthScore: Int,
    val reused: Boolean,
    val hasPassword: Boolean,
    val webHosts: List<String>,
    val appIds: List<Pair<String, String?>>,
    val lastModified: Long
) {
    val letter: String
        get() = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
}

sealed class VaultState {
    /** Noch keine Tresor-Datei gewählt. */
    data object NoFile : VaultState()
    data object Locked : VaultState()
    data object Unlocked : VaultState()
}

class VaultException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class GroupRef(val id: UUID, val name: String)

object Vault {

    private const val ROOT_NAME = "Passwörter"
    private const val RECYCLE_BIN_NAME = "Papierkorb"
    private const val TARGET_UNLOCK_MS = 1500L
    private val ARGON2_MEMORY: ULong = 268_435_456uL // 256 MiB
    private val ARGON2_MIN_ITERATIONS: ULong = 3uL

    private lateinit var appContext: Context
    private val mutex = Mutex()
    private var database: DatabaseInfo? = null
    /** Aktuell geöffnete Datei: [INTERNAL] (in der App) oder eine content://-Adresse. */
    private var target: String? = null

    private val _state = MutableStateFlow<VaultState>(VaultState.NoFile)
    val state: StateFlow<VaultState> = _state.asStateFlow()

    private val _entries = MutableStateFlow<List<EntryItem>>(emptyList())
    val entries: StateFlow<List<EntryItem>> = _entries.asStateFlow()

    /** Zeitpunkt der letzten Aktivität (für die automatische Sperre). */
    @Volatile
    var lastActivity: Long = 0L
        private set

    val isUnlocked: Boolean get() = _state.value == VaultState.Unlocked

    fun init(context: Context) {
        appContext = context.applicationContext
        VaultMirror.init(appContext)
        _state.value = if (Prefs.fileUri(appContext) != null) VaultState.Locked else VaultState.NoFile
    }

    fun appContextOrNull(): Context? = if (::appContext.isInitialized) appContext else null

    fun touch() {
        // Laufzeituhr statt Uhrzeit: Zurückstellen der Uhr verlängert die Sperrzeit nicht (Audit M1)
        lastActivity = android.os.SystemClock.elapsedRealtime()
    }

    /** Kennzeichen für den Tresor im privaten App-Speicher. */
    const val INTERNAL = "internal"

    private fun vaultDir(): File = File(appContext.filesDir, "vault").apply { mkdirs() }
    private fun internalFile(): File = File(vaultDir(), "tresor.kdbx")

    /** Liegt der Tresor sicher im privaten Speicher der App? */
    fun isInternal(): Boolean = Prefs.fileUri(appContext) == INTERNAL

    fun fileName(): String =
        if (isInternal()) "Tresor.kdbx" else Prefs.fileName(appContext) ?: "Tresor.kdbx"

    private fun backupFile(): File = File(vaultDir(), "tresor.kdbx.bak")

    private fun looksComplete(file: File): Boolean = try {
        file.length() > 256L && looksLikeKeePass(file)
    } catch (_: Exception) {
        false
    }

    /** Ist der Tresor beschädigt oder leer, wird die letzte gute Sicherheitskopie zurückgeholt. */
    private fun restoreIfBroken() {
        val file = internalFile()
        if (!looksComplete(file) && looksComplete(backupFile())) backupFile().copyTo(file, overwrite = true)
    }

    private fun openInput(t: String): InputStream =
        if (t == INTERNAL) FileInputStream(internalFile())
        else appContext.contentResolver.openInputStream(Uri.parse(t))
            ?: throw VaultException("Die Tresor-Datei kann nicht geöffnet werden.")

    /** Schreibt den Tresor; in der App zuerst in eine Zwischendatei, dann austauschen (mit Sicherheitskopie). */
    private fun saveTo(db: DatabaseInfo, t: String, credential: MasterCredential?) {
        val cache = File(appContext.cacheDir, "save.tmp")
        if (t == INTERNAL) {
            val tmp = File(vaultDir(), "tresor.kdbx.tmp")
            // Ohne geladenen Inhalt würde eine leere Datei entstehen
            if (db.rootGroup == null) throw VaultException("Der Tresor ist gesperrt.")
            db.saveData(
                cacheFile = cache,
                databaseOutputStream = { FileOutputStream(tmp) },
                masterCredential = credential,
                challengeResponseRetriever = noHardwareKey,
                limits = limits()
            )
            replaceInternal(tmp)
            VaultMirror.syncSoon(appContext, internalFile())
        } else {
            db.saveData(
                cacheFile = cache,
                databaseOutputStream = { openOutput(Uri.parse(t)) },
                masterCredential = credential,
                challengeResponseRetriever = noHardwareKey,
                limits = limits()
            )
        }
    }

    private fun replaceInternal(newFile: File) {
        val file = internalFile()
        // Neuen Stand erst prüfen und fest auf den Speicher schreiben, dann austauschen
        if (!looksComplete(newFile)) {
            newFile.delete()
            throw VaultException("Speichern fehlgeschlagen. Der bisherige Tresor bleibt unverändert.")
        }
        java.io.RandomAccessFile(newFile, "rw").use { it.fd.sync() }
        // Eine gute Sicherheitskopie nie durch eine kaputte Datei ersetzen
        if (looksComplete(file)) {
            val bakTmp = File(vaultDir(), "tresor.kdbx.bak.tmp")
            file.copyTo(bakTmp, overwrite = true)
            bakTmp.renameTo(backupFile())
        }
        if (!newFile.renameTo(file)) {
            newFile.copyTo(file, overwrite = true)
            newFile.delete()
        }
    }

    /** Prüft die KeePass-Kennung am Dateianfang (KDBX 3/4 und alte KDB). */
    private fun looksLikeKeePass(file: File): Boolean {
        val head = ByteArray(8)
        val n = FileInputStream(file).use { it.read(head) }
        if (n < 8) return false
        val sig1 = (head[0].toInt() and 0xFF) or ((head[1].toInt() and 0xFF) shl 8) or
                ((head[2].toInt() and 0xFF) shl 16) or ((head[3].toInt() and 0xFF) shl 24)
        return sig1 == 0x9AA2D903.toInt()
    }

    /**
     * Kopiert eine .kdbx-Datei in den privaten Speicher der App. Die Originaldatei bleibt unverändert.
     * Ein vorhandener Tresor in der App wird ersetzt (eine Sicherheitskopie bleibt intern erhalten).
     */
    suspend fun importFile(uri: Uri) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val tmp = File(vaultDir(), "import.tmp")
            try {
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw VaultException("Die Datei kann nicht gelesen werden.")
                copyLimited(input, tmp)
                if (!looksLikeKeePass(tmp)) throw VaultException("Das ist keine KeePass-Datei (.kdbx).")
                closeInternal()
                val hash = VaultMirror.hash(FileInputStream(tmp))
                // Alte Verknüpfung zuerst lösen: der neue Tresor darf nicht in die Datei des alten
                VaultMirror.unlink(appContext)
                replaceInternal(tmp)
                val name = displayName(uri)
                Prefs.setFile(appContext, INTERNAL, name)
                // Änderungen ab jetzt auch in diese Datei schreiben (falls Android das erlaubt)
                VaultMirror.link(appContext, uri, name, hash)
                lock()
                _state.value = VaultState.Locked
            } catch (e: Exception) {
                tmp.delete()
                throw mapError(e)
            }
        }
    }

    /**
     * Kopiert eine bisher extern verknüpfte Datei in die App und arbeitet ab dann nur noch mit der Kopie.
     * Die externe Datei bleibt als alte Sicherung liegen.
     */
    private fun adoptIntoApp(t: String) {
        if (t == INTERNAL) return
        val tmp = File(vaultDir(), "import.tmp")
        try {
            copyLimited(openInput(t), tmp)
            if (!looksLikeKeePass(tmp)) throw VaultException("Das ist keine KeePass-Datei (.kdbx).")
            replaceInternal(tmp)
            Prefs.setFile(appContext, INTERNAL, "Tresor.kdbx")
            if (database != null) target = INTERNAL
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    /** Kopiert höchstens [MAX_IMPORT_BYTES] und nur, wenn genug Speicher frei bleibt (Audit N1). */
    private fun copyLimited(input: InputStream, target: File) {
        input.use { inp ->
            FileOutputStream(target).use { out ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_IMPORT_BYTES) throw VaultException("Die Datei ist zu groß (über 200 MB).")
                    if (total % (8L * 1024 * 1024) < n && target.parentFile!!.usableSpace < 50L * 1024 * 1024) {
                        throw VaultException("Zu wenig freier Speicher auf dem Handy.")
                    }
                    out.write(buf, 0, n)
                }
            }
        }
    }

    private const val MAX_IMPORT_BYTES = 200L * 1024 * 1024

    /** Übernimmt eine bisher extern verknüpfte Datei in die App. */
    suspend fun moveIntoApp() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val t = target ?: Prefs.fileUri(appContext) ?: throw VaultException("Keine Tresor-Datei.")
            try {
                adoptIntoApp(t)
            } catch (e: Exception) {
                throw mapError(e)
            }
        }
    }

    /** Die Datei hat ein anderes Master-Passwort als der Tresor – [mergeAndLink] damit nochmal aufrufen. */
    class OtherPasswordException : Exception()

    /**
     * Führt die gewählte Datei mit dem Tresor zusammen und hält sie ab dann aktuell:
     * Einträge aus der Datei kommen in die App, danach wird der gemeinsame Stand in die Datei geschrieben.
     * [uri] null = die schon verknüpfte Datei (wurde woanders geändert). Gibt die Anzahl neuer Einträge zurück.
     */
    suspend fun mergeAndLink(uri: Uri?, password: CharArray? = null): Int = withContext(Dispatchers.IO) {
        var added = 0
        mutex.withLock {
            val db = database ?: throw VaultException("Der Tresor ist gesperrt.")
            if (!isInternal() || target != INTERNAL) throw VaultException("Bitte den Tresor zuerst in die App übernehmen.")
            val file = uri ?: Prefs.mirrorUri(appContext)?.let { Uri.parse(it) } ?: throw VaultException("Keine Datei gewählt.")
            if (password != null) UnlockGuard.blockedMessage(appContext)?.let { throw VaultException(it) }
            val generation = lockCount.get()
            val tmp = File(vaultDir(), "merge.tmp")
            val credential = password?.let { MasterCredential(it) }
            try {
                copyLimited(
                    appContext.contentResolver.openInputStream(file) ?: throw VaultException("Die Datei kann nicht gelesen werden."),
                    tmp
                )
                val hash = VaultMirror.hash(FileInputStream(tmp))
                // Leere Datei = gerade neu angelegt, dann gibt es nichts zusammenzuführen
                if (tmp.length() > 0L) {
                    if (!looksLikeKeePass(tmp)) throw VaultException("Das ist keine KeePass-Datei (.kdbx).")
                    val before = _entries.value.map { it.id }.toSet()
                    try {
                        FileInputStream(tmp).use { stream ->
                            db.mergeData(stream, credential, noHardwareKey, limits(), null)
                        }
                        // Zwischendurch gesperrt: nichts halb Fertiges speichern
                        if (lockCount.get() != generation) throw VaultException("Der Tresor wurde gesperrt.")
                        saveTo(db, INTERNAL, null)
                    } catch (e: Exception) {
                        val wrong = e is InvalidCredentialsDatabaseException || e is HeaderHmacMismatchException
                        // Beim falschen Passwort wurde noch nichts verändert; sonst halben Stand verwerfen
                        if (wrong && password != null) UnlockGuard.recordFailure(appContext)
                        if (wrong) throw if (password == null) OtherPasswordException() else VaultException("Falsches Master-Passwort.")
                        lock()
                        throw VaultException("Zusammenführen fehlgeschlagen. Es wurde nichts geändert, bitte neu entsperren.", e)
                    }
                    refreshInternal()
                    touch()
                    added = _entries.value.count { it.id !in before }
                }
                if (uri != null && Prefs.mirrorUri(appContext) != uri.toString()) VaultMirror.unlink(appContext)
                if (!VaultMirror.link(appContext, file, displayName(file), hash)) {
                    throw VaultException("Android erlaubt hier kein dauerhaftes Speichern. Bitte einen anderen Ort wählen.")
                }
            } catch (e: OtherPasswordException) {
                throw e
            } catch (e: Exception) {
                throw mapError(e)
            } finally {
                credential?.clear()
                tmp.delete()
            }
        }
        if (VaultMirror.sync(appContext, internalFile(), force = false) != VaultMirror.State.OK) {
            throw VaultException("In diese Datei kann nicht geschrieben werden. In der App ist alles gespeichert.")
        }
        added
    }

    fun unlinkFile() = VaultMirror.unlink(appContext)

    /** Nach einem Fehler nochmal versuchen. Fremde Änderungen werden nicht überschrieben. */
    suspend fun syncFile(): VaultMirror.State = VaultMirror.sync(appContext, internalFile(), force = false)

    /** Speichert eine Sicherungskopie (verschlüsselte .kdbx-Datei) an einem frei gewählten Ort. */
    suspend fun exportTo(uri: Uri) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val t = target ?: Prefs.fileUri(appContext) ?: throw VaultException("Kein Tresor vorhanden.")
            try {
                val out = openOutput(uri) ?: throw VaultException("Sicherung kann nicht gespeichert werden.")
                out.use { o -> openInput(t).use { it.copyTo(o) } }
                Prefs.setLastBackup(appContext, System.currentTimeMillis())
            } catch (e: Exception) {
                throw mapError(e)
            }
        }
    }

    // ------------------------------------------------------------------
    // Datei öffnen / anlegen / sperren
    // ------------------------------------------------------------------

    /** Merkt sich eine neue Tresor-Datei (vom System-Dateiauswahldialog). */
    fun rememberFile(uri: Uri) {
        try {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            try {
                appContext.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            }
        }
        Prefs.setFile(appContext, uri.toString(), displayName(uri))
        lock()
        _state.value = VaultState.Locked
    }

    private fun displayName(uri: Uri): String {
        try {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val name = c.getString(0)
                        if (!name.isNullOrBlank()) return name
                    }
                }
        } catch (_: Exception) {
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "Tresor.kdbx"
    }

    /** Legt einen neuen, leeren Tresor im privaten App-Speicher an (starke Argon2id-Werte). */
    suspend fun create(password: CharArray) = withContext(Dispatchers.IO) {
        val generation = lockCount.get()
        mutex.withLock {
            if (password.isEmpty()) throw VaultException("Bitte ein Master-Passwort eingeben.")
            closeInternal()
            val db = DatabaseInfo()
            val credential = MasterCredential(password)
            try {
                db.createData("Tresor", ROOT_NAME, null)
                db.encryptionAlgorithm = EncryptionAlgorithm.ChaCha20
                val engine = KdfFactory.argon2idKdf
                db.kdfEngine = engine
                engine.parameters = engine.defaultParameters
                engine.randomize()
                configureStrongArgon2(engine)
                db.checkVersion()
                VaultMirror.unlink(appContext)
                saveTo(db, INTERNAL, credential)
                db.loaded = true
                database = db
                target = INTERNAL
                Prefs.setFile(appContext, INTERNAL, "Tresor.kdbx")
                touch()
                publishUnlocked(generation, db)
            } catch (e: Exception) {
                db.clearAndClose(binaryDir())
                throw mapError(e)
            } finally {
                credential.clear()
            }
        }
    }

    /** Meldet „offen“ – außer es wurde inzwischen gesperrt (z. B. Bildschirm aus während des Entsperrens). */
    private fun publishUnlocked(generation: Int, db: DatabaseInfo): Boolean {
        lockPending = false
        if (lockCount.get() == generation) {
            refreshInternal()
            _state.value = VaultState.Unlocked
            if (lockCount.get() == generation) return true
        }
        lockPending = true
        _entries.value = emptyList()
        _state.value = VaultState.Locked
        wipe(db)
        return false
    }

    /** Hohe Argon2id-Werte: 256 MiB Speicher, alle Kerne, Durchläufe für ca. 1,5 s. */
    private fun configureStrongArgon2(engine: com.kunzisoft.keepass.database.crypto.kdf.KdfEngine) {
        val cores = Runtime.getRuntime().availableProcessors().toLong()
        engine.setParallelism(cores.coerceIn(engine.minParallelism, min(engine.maxParallelism, 8L)))
        val safeMemory = safeMemory(0.75f)
        val memory = min(ARGON2_MEMORY, safeMemory).coerceIn(engine.minMemoryUsage, engine.maxMemoryUsage)
        engine.setMemoryUsage(memory)
        // Zeitmessung mit 2 Durchläufen, dann hochrechnen
        engine.setKeyRounds(2uL)
        val sample = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val time = measureTimeMillis { engine.transform(sample) }.coerceAtLeast(1L)
        val rounds = (2.0 * TARGET_UNLOCK_MS / time).toULong()
            .coerceIn(ARGON2_MIN_ITERATIONS, 40uL)
        engine.setKeyRounds(rounds)
    }

    /**
     * Öffnet den Tresor mit dem Master-Passwort.
     * Leeres Feld: zuerst ohne Passwort (wie KeePassXC „kein Passwort“), dann mit leerem Passwort.
     */
    suspend fun open(password: CharArray) = withContext(Dispatchers.IO) {
        val generation = lockCount.get()
        mutex.withLock {
            val t = Prefs.fileUri(appContext)
                ?: throw VaultException("Keine Tresor-Datei gewählt.")
            UnlockGuard.blockedMessage(appContext)?.let { throw VaultException(it) }
            closeInternal()
            if (t == INTERNAL) restoreIfBroken()
            val attempts: List<CharArray?> = if (password.isEmpty()) listOf(null, CharArray(0)) else listOf(password)
            var lastError: Exception? = null
            for ((index, attempt) in attempts.withIndex()) {
                val db = DatabaseInfo()
                val credential = MasterCredential(attempt)
                try {
                    val input = openInput(t)
                    input.use { stream ->
                        db.loadData(
                            databaseStream = stream,
                            masterCredential = credential,
                            challengeResponseRetriever = noHardwareKey,
                            readOnly = false,
                            allowUserVerification = true,
                            cacheDirectory = binaryDir(),
                            limits = limits(),
                            fixDuplicateUUID = true,
                            progressTaskUpdater = null
                        )
                    }
                    database = db
                    target = t
                    // Alte, extern verknüpfte Datei automatisch in die App übernehmen
                    if (t != INTERNAL) {
                        try {
                            adoptIntoApp(t)
                        } catch (_: Exception) {
                        }
                    }
                    touch()
                    UnlockGuard.reset(appContext)
                    if (!publishUnlocked(generation, db)) return@withLock
                    if (target == INTERNAL) VaultMirror.syncSoon(appContext, internalFile())
                    return@withLock
                } catch (e: Exception) {
                    db.clearAndClose(binaryDir())
                    val mapped = mapError(e)
                    lastError = mapped
                    val wrongPassword = e is InvalidCredentialsDatabaseException || e is HeaderHmacMismatchException
                    // Nur bei falschem Passwort die zweite Variante probieren
                    if (wrongPassword && index == attempts.lastIndex) UnlockGuard.recordFailure(appContext)
                    if (!wrongPassword || index == attempts.lastIndex) throw mapped
                } finally {
                    credential.clear()
                }
            }
            throw lastError ?: VaultException("Entsperren fehlgeschlagen.")
        }
    }

    /** Sperrt sofort: Daten aus dem Speicher löschen. */
    fun lock() {
        // Ein gerade laufendes Entsperren darf danach nicht mehr „offen“ melden
        lockCount.incrementAndGet()
        val db = database
        lockPending = true
        _entries.value = emptyList()
        // Nie mitten im Speichern oder Zusammenführen löschen: sonst würde ein leerer Tresor geschrieben (Audit 4).
        // Nach außen ist sofort gesperrt; der Speicher wird geleert, sobald der Schreibvorgang fertig ist.
        if (mutex.tryLock()) {
            try {
                wipe(db)
            } finally {
                mutex.unlock()
            }
        } else {
            scope.launch { mutex.withLock { wipe(db) } }
        }
        onLock?.invoke()
        if (_state.value == VaultState.Unlocked) {
            _state.value = VaultState.Locked
            SecureClipboard.clearNow(appContext)
        }
    }

    /** Nur mit gehaltenem [mutex] aufrufen. */
    private fun wipe(db: DatabaseInfo?) {
        if (db == null) return
        if (database === db) {
            database = null
            target = null
        }
        try {
            db.clearAndClose(binaryDir())
        } catch (_: Exception) {
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lockCount = java.util.concurrent.atomic.AtomicInteger()

    /** Gesperrt, aber ein Schreibvorgang läuft noch: Einträge gibt es ab sofort nicht mehr heraus. */
    @Volatile
    private var lockPending = false

    /** Zusätzliches Aufräumen beim Sperren (z. B. gemerktes Passwort der Oberfläche). */
    @Volatile
    var onLock: (() -> Unit)? = null

    /** Der geöffnete Tresor für Lesezugriffe; null, sobald gesperrt wurde. */
    private fun openDatabase(): DatabaseInfo? = if (lockPending) null else database

    /** Prüft das Master-Passwort gegen den geöffneten Tresor (ohne neu zu entschlüsseln). */
    fun verifyPassword(password: CharArray): Boolean {
        if (UnlockGuard.remainingMs(appContext) > 0L) return false
        val ok = if (password.isEmpty()) {
            verifyCredential(null) || verifyCredential(CharArray(0))
        } else verifyCredential(password)
        if (ok) UnlockGuard.reset(appContext) else UnlockGuard.recordFailure(appContext)
        return ok
    }

    private fun verifyCredential(password: CharArray?): Boolean {
        val db = openDatabase() ?: return false
        val credential = MasterCredential(password)
        return try {
            val key = credential.toMasterKey(
                encoding = db.passwordEncoding,
                transformSeed = db.transformSeed,
                challengeResponseRetriever = noHardwareKey
            )
            val ok = MessageDigest.isEqual(key, db.masterKey)
            key.fill(0)
            ok
        } catch (_: Exception) {
            false
        } finally {
            credential.clear()
        }
    }

    fun forgetFile() {
        if (isInternal()) return
        lock()
        Prefs.setFile(appContext, null, null)
        BiometricKey.disable(appContext)
        _state.value = VaultState.NoFile
    }

    private fun closeInternal() {
        try {
            database?.clearAndClose(binaryDir())
        } catch (_: Exception) {
        }
        database = null
    }

    private fun rememberFileQuiet(uri: Uri) {
        try {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: SecurityException) {
        }
    }

    // ------------------------------------------------------------------
    // Einträge
    // ------------------------------------------------------------------

    fun entryInfo(id: UUID, raw: Boolean = false): EntryInfo? {
        val db = openDatabase() ?: return null
        return try {
            db.getEntryInfoById(NodeIdUUID(id), raw)
        } catch (_: Exception) {
            null
        }
    }

    /** Aktueller 2FA-Code eines Eintrags. */
    fun otpElement(id: UUID): OtpElement? {
        val info = entryInfo(id) ?: return null
        val model = info.otpModel ?: return null
        return OtpElement(model)
    }

    fun groupName(): String = openDatabase()?.rootGroup?.title ?: ROOT_NAME

    /** Alle Gruppen (ohne Papierkorb), Untergruppen mit Pfad. */
    fun groups(): List<GroupRef> {
        val db = openDatabase() ?: return emptyList()
        val root = db.rootGroup ?: return emptyList()
        val list = mutableListOf<GroupRef>()
        val templatesId = db.templatesGroup?.nodeIdKDBX?.id
        fun walk(group: Group, path: String) {
            if (db.isRecycleBinEnabled && db.groupIsInRecycleBin(group)) return
            if (templatesId != null && group.nodeIdKDBX.id == templatesId) return
            list.add(GroupRef(group.nodeIdKDBX.id, path))
            group.getChildGroups().forEach { child ->
                walk(child, if (group.nodeIdKDBX.id == root.nodeIdKDBX.id) child.title else "$path / ${child.title}")
            }
        }
        walk(root, root.title.ifBlank { ROOT_NAME })
        return list
    }

    /** Gruppe, in der ein Eintrag liegt. */
    fun groupOf(entryId: UUID): GroupRef? {
        val db = openDatabase() ?: return null
        val parent = db.getEntryById(NodeIdUUID(entryId))?.parent ?: return null
        val id = parent.nodeIdKDBX.id
        return groups().find { it.id == id } ?: GroupRef(id, parent.title)
    }

    /** Speichert einen neuen oder geänderten Eintrag und schreibt die Datei. */
    suspend fun saveEntry(info: EntryInfo, isNew: Boolean, groupId: UUID? = null): UUID = withContext(Dispatchers.IO) {
        mutex.withLock {
            val db = openDatabase() ?: throw VaultException("Der Tresor ist gesperrt.")
            val targetGroup = groupId?.let { db.getGroupById(NodeIdUUID(it)) }
            val resultId: UUID
            if (isNew) {
                val parent = targetGroup ?: db.rootGroup ?: throw VaultException("Tresor ohne Hauptgruppe.")
                val entry = db.createEntry(info) ?: throw VaultException("Eintrag kann nicht angelegt werden.")
                db.addEntryTo(entry, parent)
                resultId = entry.nodeId.id
                try {
                    saveInternal(db)
                } catch (e: Exception) {
                    db.removeEntryFrom(entry, parent)
                    throw e
                }
            } else {
                val oldEntry = db.getEntryById(info.nodeId)
                    ?: throw VaultException("Eintrag nicht gefunden.")
                resultId = info.nodeId.id
                // Wie in KeePassDX: Kopie ändern, alte Version in den Verlauf legen
                val newEntry = db.updateEntry(Entry(oldEntry), info)
                newEntry.addParentFrom(oldEntry)
                newEntry.clearHistory()
                oldEntry.getHistory().forEach { newEntry.addEntryToHistory(it) }
                newEntry.touch(modified = true, touchParents = true)
                newEntry.addEntryToHistory(Entry(oldEntry, copyHistory = false))
                db.removeOldestEntryHistory(newEntry, db.attachmentPool)
                db.updateEntry(newEntry)
                val oldParent = oldEntry.parent
                if (targetGroup != null && oldParent != null &&
                    targetGroup.nodeIdKDBX.id != oldParent.nodeIdKDBX.id
                ) {
                    db.getEntryById(info.nodeId)?.let { db.moveEntryTo(it, targetGroup) }
                }
                try {
                    saveInternal(db)
                } catch (e: Exception) {
                    db.updateEntry(oldEntry)
                    throw e
                }
            }
            refreshInternal()
            resultId
        }
    }

    /** Löscht einen Eintrag (in den Papierkorb, wie bei KeePass üblich). */
    suspend fun deleteEntry(id: UUID) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val db = openDatabase() ?: throw VaultException("Der Tresor ist gesperrt.")
            val entry = db.getEntryById(NodeIdUUID(id)) ?: return@withLock
            if (db.canRecycle(entry)) {
                db.recycle(entry, RECYCLE_BIN_NAME)
            } else {
                db.deleteEntry(entry)
            }
            saveInternal(db)
            refreshInternal()
        }
    }

    private fun saveInternal(db: DatabaseInfo) {
        val t = target ?: throw VaultException("Keine Tresor-Datei.")
        try {
            saveTo(db, t, null)
        } catch (e: Exception) {
            throw mapError(e)
        }
    }

    private fun openOutput(uri: Uri) = try {
        appContext.contentResolver.openOutputStream(uri, "rwt")
    } catch (_: Exception) {
        appContext.contentResolver.openOutputStream(uri, "wt")
    }

    private fun refreshInternal() {
        val db = openDatabase() ?: run {
            _entries.value = emptyList()
            return
        }
        val root = db.rootGroup ?: run {
            _entries.value = emptyList()
            return
        }
        val infos = mutableListOf<EntryInfo>()
        // Vorlagen-Gruppe (z. B. aus KeePassDX: E-Mail, Bank, WLAN …) nicht als Einträge zeigen
        val templatesId = db.templatesGroup?.nodeIdKDBX?.id
        fun walk(group: Group) {
            if (db.isRecycleBinEnabled && db.groupIsInRecycleBin(group)) return
            if (templatesId != null && group.nodeIdKDBX.id == templatesId) return
            group.getChildEntries().forEach { entry ->
                try {
                    infos.add(db.getEntryInfoFrom(entry))
                } catch (_: Exception) {
                }
            }
            group.getChildGroups().forEach { walk(it) }
        }
        walk(root)

        // Mehrfach verwendete Passwörter erkennen (nur über Hashes)
        val hashes = infos.map { info ->
            if (info.password.isEmpty()) null else sha256(info.password)
        }
        val counts = hashes.filterNotNull().groupingBy { it }.eachCount()

        _entries.value = infos.mapIndexed { i, info ->
            val origin = info.appOrigin
            val webHosts = buildList {
                Origins.hostOf(info.url)?.let { add(it) }
                origin?.webOrigins?.forEach { w -> Origins.hostOf(w.origin)?.let { add(it) } }
            }.distinct()
            EntryItem(
                id = info.nodeId.id,
                title = info.title.ifBlank { Origins.hostOf(info.url) ?: "Ohne Titel" },
                username = info.username,
                url = info.url,
                host = Origins.hostOf(info.url),
                color = info.backgroundColor,
                hasPasskey = info.passkey != null,
                passkeyRp = info.passkey?.relyingParty,
                hasOtp = info.otpModel != null,
                strengthScore = if (info.password.isEmpty()) 4 else PasswordTools.strength(String(info.password)).score,
                reused = hashes[i]?.let { (counts[it] ?: 0) > 1 } ?: false,
                hasPassword = info.password.isNotEmpty(),
                webHosts = webHosts,
                appIds = origin?.androidOrigins?.map { it.packageName to it.fingerprint } ?: emptyList(),
                lastModified = try {
                    info.lastModificationTime.instant.millis
                } catch (_: Exception) {
                    0L
                }
            )
        }.sortedBy { it.title.lowercase() }
    }

    // ------------------------------------------------------------------
    // Hilfen
    // ------------------------------------------------------------------

    private val noHardwareKey: (HardwareKey, ByteArray?) -> ByteArray = { _, _ ->
        throw IOException("Hardware-Schlüssel werden nicht unterstützt.")
    }

    private fun binaryDir(): File = File(appContext.filesDir, "binaries").apply { mkdirs() }

    private fun safeMemory(ratio: Float): ULong {
        val info = ActivityManager.MemoryInfo()
        (appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.getMemoryInfo(info)
        return (info.availMem * ratio.coerceIn(0f, 1f)).toULong()
    }

    private fun limits(): Limits = Limits(
        isMemorySufficient = { wanted, type ->
            wanted <= type.maxMemory && wanted <= safeMemory(type.ratioAvailableMemory)
        },
        parallelism = Runtime.getRuntime().availableProcessors().toLong()
    )

    private fun sha256(chars: CharArray): String {
        val bytes = String(chars).toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        bytes.fill(0)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun mapError(e: Exception): Exception = when (e) {
        is VaultException -> e
        is InvalidCredentialsDatabaseException, is HeaderHmacMismatchException ->
            VaultException("Falsches Master-Passwort.", e)
        is KDFMemoryDatabaseException ->
            VaultException("Zu wenig freier Speicher zum Entsperren.", e)
        is SecurityException ->
            VaultException("Kein Zugriff auf die Tresor-Datei. Bitte die Datei neu auswählen.", e)
        is java.io.FileNotFoundException ->
            VaultException("Tresor-Datei nicht gefunden.", e)
        else -> VaultException(
            e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Unbekannter Fehler (${e.javaClass.simpleName}).",
            e
        )
    }
}

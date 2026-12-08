package com.agustin.videoboostao

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume

/**
 * Envoltorio de Shizuku para el modo full-auto. Todas las llamadas al SDK van
 * envueltas en try/catch: si Shizuku no está instalado/activo, el binder no
 * existe y los métodos lanzan; la app debe seguir funcionando sin Shizuku.
 */
object ShizukuManager {

    private const val TAG = "VideoBoostAO"

    private const val PERMISSION_REQUEST_CODE = 4210

    /** Espera máxima a que Shizuku levante el [UserService]. El primer arranque
     *  del proceso shell tarda bastante más que los siguientes. */
    private const val BIND_TIMEOUT_MS = 10_000L

    /** Espera máxima al diálogo de permiso de Shizuku. Es generosa porque la
     *  contesta una persona, pero tiene que existir: si Shizuku muere con el
     *  diálogo abierto (o lo reinician, que en Shizuku pasa en cada arranque
     *  del teléfono) el resultado no llega nunca, y sin tope la UI se queda en
     *  "Concediendo…" para siempre. */
    private const val PERMISSION_TIMEOUT_MS = 120_000L

    /** Etiqueta del [UserService] de un disparo. Shizuku indexa las conexiones
     *  y los procesos por esta etiqueta, así que tiene que ser distinta de la
     *  que usa [BankWatchService]: ver [oneShotArgs]. */
    private const val ONE_SHOT_TAG = "uds_oneshot"

    /** Un bind de un disparo a la vez: comparten etiqueta y proceso, y el
     *  `remove = true` con que termina uno mataría el servicio del otro. */
    private val shellMutex = Mutex()

    /** Shizuku instalado y su servicio corriendo (binder vivo). */
    fun isAvailable(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    /** Disponible y con permiso concedido a esta app. */
    fun hasPermission(): Boolean = try {
        isAvailable() &&
            !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    /**
     * Pide el permiso de Shizuku; devuelve el resultado por callback.
     *
     * Devuelve además la función que da de baja el listener, porque la lista de
     * listeners del SDK es estática: si el resultado no llega nunca, quien
     * espera tiene que poder soltarlo o la Activity queda retenida.
     */
    fun requestPermission(onResult: (Boolean) -> Unit): () -> Unit {
        val noop: () -> Unit = {}
        if (!isAvailable()) {
            onResult(false)
            return noop
        }
        if (hasPermission()) {
            onResult(true)
            return noop
        }
        val listener = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                if (requestCode == PERMISSION_REQUEST_CODE) {
                    Shizuku.removeRequestPermissionResultListener(this)
                    onResult(grantResult == PackageManager.PERMISSION_GRANTED)
                }
            }
        }
        val remove: () -> Unit = {
            try {
                Shizuku.removeRequestPermissionResultListener(listener)
            } catch (_: Throwable) {
            }
        }
        return try {
            Shizuku.addRequestPermissionResultListener(listener)
            Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
            remove
        } catch (_: Throwable) {
            remove()
            onResult(false)
            noop
        }
    }

    /** [requestPermission] como función suspendida, para encadenarla con lo que
     *  necesita el permiso. Si ya estaba concedido vuelve al instante, sin
     *  diálogo. Suelta el listener si se cancela o si expira. */
    suspend fun awaitPermission(): Boolean = withTimeoutOrNull(PERMISSION_TIMEOUT_MS) {
        suspendCancellableCoroutine<Boolean> { cont ->
            val remove = requestPermission { granted -> if (cont.isActive) cont.resume(granted) }
            cont.invokeOnCancellation { remove() }
        }
    } ?: false.also { Log.w(TAG, "Shizuku: sin respuesta al pedido de permiso") }

    /**
     * Levanta el [UserService], corre [block] con el shell y lo suelta.
     * Devuelve null si no hay permiso o si Shizuku no contesta a tiempo.
     *
     * Es para operaciones puntuales desde la UI (conceder los permisos del modo
     * bajo demanda). Usa su propio [ONE_SHOT_TAG], y eso NO es cosmético: el
     * `unbindUserService(..., remove = true)` de acá abajo no desconecta a
     * quien llama, le dice al servidor de Shizuku que **mate el UserService**
     * de esa etiqueta. Con la etiqueta compartida, soltar este shell tiraba
     * también el de [BankWatchService], que se queda con `shell = null` en
     * plena sesión de app sensible y sin nada que lo vuelva a bindear: la
     * reactivación local falla y el servicio de accesibilidad no vuelve.
     *
     * Todo corre en IO: `bindUserService` y `unbindUserService` son
     * transacciones de binder que hacen arrancar y matar un proceso del lado
     * del servidor, y el llamador es la UI.
     *
     * Una conexión NUEVA por llamada, a propósito. El SDK entrega
     * `onServiceConnected` / `onServiceDisconnected` en el hilo principal, y
     * pueden llegar tarde: la muerte del binder de una concesión que ya
     * terminó cae cuando la llamada siguiente ya está esperando. Con una
     * conexión compartida ese aviso rezagado resolvía la llamada equivocada.
     * Acá cada conexión solo conoce su propia continuación, y una vez resuelta
     * o cancelada `isActive` la deja muda.
     *
     * Límites conocidos: [BIND_TIMEOUT_MS] cubre solo el bind, no [block], y
     * [shellMutex] sigue tomado mientras [block] corre (unos segundos de
     * sondeo en [InitialEnable]). Hoy hay un único llamador, así que no hay
     * nadie haciendo cola; un segundo llamador tendría que contar con eso.
     */
    suspend fun <T> withShell(context: Context, block: suspend (PrivilegedShell) -> T): T? =
        withContext(Dispatchers.IO) {
            if (!hasPermission()) return@withContext null
            val args = oneShotArgs(context)
            shellMutex.withLock {
                var conn: ServiceConnection? = null
                try {
                    val binder = withTimeoutOrNull(BIND_TIMEOUT_MS) {
                        suspendCancellableCoroutine<IBinder?> { cont ->
                            val c = object : ServiceConnection {
                                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                                    if (cont.isActive) cont.resume(service)
                                }

                                override fun onServiceDisconnected(name: ComponentName?) {
                                    if (cont.isActive) cont.resume(null)
                                }
                            }
                            conn = c
                            try {
                                Shizuku.bindUserService(args, c)
                            } catch (_: Throwable) {
                                if (cont.isActive) cont.resume(null)
                            }
                        }
                    }
                    if (binder == null || !binder.pingBinder()) {
                        Log.w(TAG, "Shizuku: el UserService no respondió a tiempo")
                        return@withLock null
                    }
                    block(ShizukuPrivilegedShell(IUserService.Stub.asInterface(binder)))
                } finally {
                    conn?.let { release(args, it) }
                }
            }
        }

    /**
     * Suelta un bind de un disparo, en dos pasos que hacen cosas distintas.
     *
     * `remove = true` le pide al servidor que mate el proceso del servicio,
     * pero no toca el registro estático de conexiones del SDK: esa entrada solo
     * se limpia cuando muere un binder, y si el bind falló nunca hubo binder
     * que muriera. `remove = false` es el que saca nuestra conexión de ese
     * registro. Sin el segundo paso, cada intento fallido deja colgada una
     * conexión (y lo que ella retenga) hasta que el proceso de la app muera.
     */
    private fun release(args: Shizuku.UserServiceArgs, conn: ServiceConnection) {
        try {
            Shizuku.unbindUserService(args, conn, true)
        } catch (_: Throwable) {
        }
        try {
            Shizuku.unbindUserService(args, conn, false)
        } catch (_: Throwable) {
        }
    }

    /** Args para levantar el [UserService] como proceso shell. */
    fun userServiceArgs(context: Context): Shizuku.UserServiceArgs =
        baseArgs(context, "shizuku_uds")

    /** Variante de un disparo, con etiqueta y proceso propios (ver [withShell]). */
    private fun oneShotArgs(context: Context): Shizuku.UserServiceArgs =
        baseArgs(context, ONE_SHOT_TAG).tag(ONE_SHOT_TAG)

    private fun baseArgs(context: Context, suffix: String): Shizuku.UserServiceArgs =
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, UserService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix(suffix)
            .debuggable(false)
            // v2: [IUserService] ganó grantSecureSettings/revokeSecureSettings.
            // Sin subir la versión, Shizuku reutiliza el proceso cacheado creado
            // contra la interfaz vieja y esas transacciones fallan.
            .version(2)
}

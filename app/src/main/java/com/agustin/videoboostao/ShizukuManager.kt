package com.agustin.videoboostao

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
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

    private const val PERMISSION_REQUEST_CODE = 4210

    /** Espera máxima a que Shizuku levante el [UserService]. El primer arranque
     *  del proceso shell tarda bastante más que los siguientes. */
    private const val BIND_TIMEOUT_MS = 10_000L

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

    /** Pide el permiso de Shizuku; devuelve el resultado por callback. */
    fun requestPermission(onResult: (Boolean) -> Unit) {
        if (!isAvailable()) {
            onResult(false)
            return
        }
        if (hasPermission()) {
            onResult(true)
            return
        }
        val listener = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                if (requestCode == PERMISSION_REQUEST_CODE) {
                    Shizuku.removeRequestPermissionResultListener(this)
                    onResult(grantResult == PackageManager.PERMISSION_GRANTED)
                }
            }
        }
        try {
            Shizuku.addRequestPermissionResultListener(listener)
            Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
        } catch (_: Throwable) {
            Shizuku.removeRequestPermissionResultListener(listener)
            onResult(false)
        }
    }

    /** [requestPermission] como función suspendida, para encadenarla con lo que
     *  necesita el permiso. Si ya estaba concedido vuelve al instante, sin
     *  diálogo. */
    suspend fun awaitPermission(): Boolean = suspendCancellableCoroutine { cont ->
        requestPermission { granted -> if (cont.isActive) cont.resume(granted) }
    }

    /**
     * Levanta el [UserService], corre [block] con el shell en IO y lo suelta.
     * Devuelve null si no hay permiso o si Shizuku no contesta a tiempo.
     *
     * Es para operaciones puntuales desde la UI (conceder los permisos del modo
     * bajo demanda). [BankWatchService] tiene su propia conexión, que vive lo
     * que dura la sesión de la app sensible.
     */
    suspend fun <T> withShell(context: Context, block: suspend (PrivilegedShell) -> T): T? {
        if (!hasPermission()) return null
        val args = userServiceArgs(context)
        var conn: ServiceConnection? = null
        try {
            val binder = withTimeoutOrNull(BIND_TIMEOUT_MS) {
                suspendCancellableCoroutine<IBinder?> { cont ->
                    val c = object : ServiceConnection {
                        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                            if (cont.isActive) cont.resume(service)
                        }

                        override fun onServiceDisconnected(name: ComponentName?) {}
                    }
                    conn = c
                    try {
                        Shizuku.bindUserService(args, c)
                    } catch (_: Throwable) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
            if (binder == null || !binder.pingBinder()) return null
            val shell = ShizukuPrivilegedShell(IUserService.Stub.asInterface(binder))
            return withContext(Dispatchers.IO) { block(shell) }
        } finally {
            conn?.let { c ->
                try {
                    Shizuku.unbindUserService(args, c, true)
                } catch (_: Throwable) {
                }
            }
        }
    }

    /** Args para levantar el [UserService] como proceso shell. */
    fun userServiceArgs(context: Context): Shizuku.UserServiceArgs =
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, UserService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix("shizuku_uds")
            .debuggable(false)
            // v2: [IUserService] ganó grantSecureSettings/revokeSecureSettings.
            // Sin subir la versión, Shizuku reutiliza el proceso cacheado creado
            // contra la interfaz vieja y esas transacciones fallan.
            .version(2)
}

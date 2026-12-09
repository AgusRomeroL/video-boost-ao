package com.agustin.videoboostao

import android.content.Context
import android.util.Log

/**
 * Prueba de la app de cámara elegida: ¿expone de verdad la fila de Video Boost?
 *
 * Existe porque un selector de app de cámara que se queda callado no sirve de
 * nada: con una Pixel Camera parcheada no hay forma de prometer que vaya a
 * funcionar, así que la app tiene que poder decirlo en vez de dejar al usuario
 * grabando sin Video Boost y sin saber por qué.
 *
 * Quién hace qué:
 * - La pantalla ([MainActivity]) comprueba primero que el servicio pueda correr
 *   ([preflight]), guarda la solicitud y abre la app elegida. Lanzar la cámara
 *   para esperar un resultado que nunca va a llegar sería el mismo silencio.
 * - [VideoBoostService] la ejecuta en la siguiente sesión de cámara, con los
 *   MISMOS ayudantes que usa para activar (`readMode`, el botón de entrada al
 *   panel, `findVideoBoostOnButton`). Es lo que hace que un resultado positivo
 *   valga: si la prueba usara su propia búsqueda, podría encontrar la fila y el
 *   servicio no. Lo único que no hace es el click.
 * - El desenlace vuelve acá, a las preferencias, porque la UI puede estar en
 *   segundo plano (o muerta) mientras la cámara está delante.
 *
 * El plazo es de reloj de pared y lo evalúan los dos lados: el servicio ignora
 * una solicitud vencida y la pantalla la cuenta como [Result.TIMEOUT].
 */
object CameraProbe {

    private const val TAG = "VideoBoostAO"

    /** Plazo en modo siempre activo: el servicio ya está enlazado, así que solo
     *  hay que esperar a que la cámara abra el visor. */
    private const val TIMEOUT_ALWAYS_MS = 20_000L

    /**
     * Plazo en modo bajo demanda. Mucho más largo porque la cadena es larga: el
     * vigilante sondea el primer plano cada 3 s, escribe la lista de servicios
     * de accesibilidad y el sistema todavía tiene que enlazar el servicio
     * ([AccessibilityGuard.BIND_GRACE_MS]).
     */
    private const val TIMEOUT_ON_DEMAND_MS = 45_000L

    /** Desenlace de la prueba. Cada uno tiene su frase en la UI: "no funcionó"
     *  a secas no le dice al usuario si tiene que cambiar de app, cambiar de
     *  modo o reintentar. */
    enum class Result {
        /** Fila encontrada y Video Boost ya estaba activo. */
        FOUND_ALREADY_ON,

        /** Fila encontrada y apagada: es exactamente lo que el servicio activa. */
        FOUND,

        /** El panel de ajustes se abrió pero no tiene fila de Video Boost. Es la
         *  respuesta de un teléfono no Pro o de un mod sin la función. */
        NO_ROW,

        /** Ni rastro del botón que abre el panel de ajustes: la interfaz de esta
         *  app no es la de Pixel Camera. */
        NO_PANEL,

        /** No se pudo confirmar el modo video, así que no hay nada que concluir
         *  sobre la fila. */
        NO_VIDEO_MODE,

        /** Venció el plazo sin que el servicio llegara a mirar nada. */
        TIMEOUT,
    }

    /** Lo que falta para poder probar, o [Preflight.READY]. */
    enum class Preflight { READY, PAUSED, SERVICE_OFF, NOT_INSTALLED, CANNOT_LAUNCH }

    /** Estado que mira la pantalla. [pending] = la prueba sigue viva. */
    data class State(
        val pkg: String,
        val result: Result?,
        val relaxedIds: Boolean,
        val pending: Boolean,
    )

    /**
     * ¿Se puede probar ahora mismo? El servicio de accesibilidad es el único que
     * puede leer la jerarquía de la cámara, así que sin él no hay prueba posible.
     * En bajo demanda no hace falta que esté encendido: lo encenderá el
     * vigilante en cuanto la cámara pase a primer plano, que es justo lo que la
     * prueba provoca.
     */
    fun preflight(context: Context, pkg: String): Preflight = when {
        !CameraApps.isInstalled(context, pkg) -> Preflight.NOT_INSTALLED
        !Prefs.featureEnabled(context) -> Preflight.PAUSED
        CameraApps.launchIntent(context, pkg) == null -> Preflight.CANNOT_LAUNCH
        Capabilities.onDemandMode(context) -> Preflight.READY
        AccessibilityGuard.isRunning() -> Preflight.READY
        else -> Preflight.SERVICE_OFF
    }

    /**
     * Pide la prueba y abre la app elegida. Devuelve false si no se pudo abrir
     * (y entonces no deja ninguna solicitud viva, para que la pantalla no quede
     * mostrando una prueba en curso que nadie va a ejecutar).
     */
    fun start(context: Context, pkg: String): Boolean {
        val intent = CameraApps.launchIntent(context, pkg) ?: return false
        val timeout =
            if (Capabilities.onDemandMode(context)) TIMEOUT_ON_DEMAND_MS else TIMEOUT_ALWAYS_MS
        Prefs.setProbeRequest(context, pkg, System.currentTimeMillis() + timeout)
        return try {
            context.startActivity(intent)
            Log.i(TAG, "Prueba de app de cámara pedida para $pkg")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Prueba de app de cámara: no se pudo abrir $pkg", t)
            Prefs.clearProbe(context)
            false
        }
    }

    /** ¿Hay una prueba viva para este paquete? La mira el servicio en cada
     *  intento: una vencida no se ejecuta, porque la pantalla ya la contó como
     *  fallida y actuar tarde contradiría lo que el usuario leyó. */
    fun pendingFor(context: Context, pkg: String): Boolean =
        Prefs.probePackage(context) == pkg &&
            Prefs.probeOutcome(context).isEmpty() &&
            System.currentTimeMillis() < Prefs.probeDeadlineAt(context)

    /** El servicio guarda el desenlace. */
    fun report(context: Context, pkg: String, result: Result, relaxedIds: Boolean) {
        Prefs.setProbeResult(context, pkg, result.name, relaxedIds)
    }

    /** Estado para la pantalla, con el vencimiento ya resuelto: una solicitud
     *  sin desenlace pasado su plazo es [Result.TIMEOUT] y se deja escrita, así
     *  que la respuesta sobrevive aunque el sistema haya matado la UI. */
    fun state(context: Context): State? {
        val pkg = Prefs.probePackage(context).takeIf { it.isNotEmpty() } ?: return null
        val stored = Prefs.probeOutcome(context)
        if (stored.isEmpty()) {
            if (System.currentTimeMillis() < Prefs.probeDeadlineAt(context)) {
                return State(pkg, result = null, relaxedIds = false, pending = true)
            }
            Prefs.setProbeResult(context, pkg, Result.TIMEOUT.name, relaxedIds = false)
            return State(pkg, Result.TIMEOUT, relaxedIds = false, pending = false)
        }
        val result = runCatching { Result.valueOf(stored) }.getOrNull()
        return State(pkg, result, Prefs.probeRelaxedIds(context), pending = false)
    }

    fun clear(context: Context) = Prefs.clearProbe(context)
}

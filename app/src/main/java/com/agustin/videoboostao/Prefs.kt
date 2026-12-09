package com.agustin.videoboostao

import android.content.Context
import android.content.SharedPreferences

/**
 * Preferencias de la app. `featureEnabled` es el interruptor maestro: permite
 * pausar la automatización sin deshabilitar el servicio de accesibilidad
 * (evita re-pasar por el flujo de "ajustes restringidos" al reactivar).
 */
object Prefs {

    private const val FILE = "vb_prefs"
    private const val KEY_FEATURE_ENABLED = "feature_enabled"
    private const val KEY_AUTO_DISABLE_BANKS = "auto_disable_banks"
    private const val KEY_DISABLED_BY_BANK = "disabled_by_bank"
    private const val KEY_SERVICE_EVER_ENABLED = "service_ever_enabled"
    private const val KEY_SENSITIVE_USER_APPS = "sensitive_user_apps"
    private const val KEY_SENSITIVE_EXCLUDED_APPS = "sensitive_excluded_apps"
    private const val KEY_FULL_AUTO_SHIZUKU = "full_auto_shizuku"
    private const val KEY_FULL_AUTO_ADB = "full_auto_adb"
    private const val KEY_ADB_PAIRED = "adb_paired"
    private const val KEY_USAGE_SELF_GRANTED = "usage_access_self_granted"
    private const val KEY_SECURE_SELF_GRANTED = "secure_settings_self_granted"
    private const val KEY_REENABLE_DELAY_MIN = "reenable_delay_min"
    private const val KEY_ACTIVATION_MODE = "activation_mode"
    private const val KEY_ONDEMAND_LINGER_SEC = "ondemand_linger_sec"
    private const val KEY_NOTIF_SERVICE_OFF = "notif_service_off"
    private const val KEY_NOTIF_CLOSED = "notif_closed"
    private const val KEY_NOTIF_REENABLED = "notif_reenabled"
    private const val KEY_NOTIF_ACTIVATED = "notif_activated"
    private const val KEY_NOTIF_SILENCE_ALL = "notif_silence_all"
    private const val KEY_BOOST_VIDEO = "boost_in_video"
    private const val KEY_BOOST_MAGIC_CAPTURE = "boost_in_magic_capture"
    private const val KEY_MAGIC_CAPTURE_SEEN = "magic_capture_seen"
    private const val KEY_MODE_CONFIRM_READS = "mode_confirm_reads"
    private const val KEY_CAMERA_PACKAGE = "camera_package"
    private const val KEY_PROBE_PACKAGE = "probe_package"
    private const val KEY_PROBE_DEADLINE = "probe_deadline_at"
    private const val KEY_PROBE_OUTCOME = "probe_outcome"
    private const val KEY_PROBE_RELAXED = "probe_relaxed_ids"

    /** Tope del deslizador de la UI y del acumulado de esperas. */
    const val MAX_REENABLE_DELAY_MIN = 10

    /** Gracia por defecto y tope del deslizador del modo bajo demanda. */
    const val DEFAULT_LINGER_SEC = 15
    const val MAX_LINGER_SEC = 60

    /** Lecturas seguidas del mismo modo antes de actuar, y tope del deslizador.
     *
     *  Tres por defecto, unos 300 ms de modo sostenido. Dos (150 ms) no alcanza
     *  para lo que se reportó: para que Video Boost termine encendido hacen
     *  falta 300-700 ms de interfaz de video (abrir el panel, encontrar la
     *  fila, tocarla, verificarla), así que el modo que hay que descartar duró
     *  más que un parpadeo de 150 ms. Uno es la conducta histórica. */
    const val DEFAULT_MODE_CONFIRM_READS = 3
    const val MAX_MODE_CONFIRM_READS = 5

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun featureEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FEATURE_ENABLED, true)

    fun setFeatureEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FEATURE_ENABLED, enabled).apply()
    }

    /** Apagar el servicio solo al detectar una app bancaria (default: sí). */
    fun autoDisableForBanks(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_DISABLE_BANKS, true)

    fun setAutoDisableForBanks(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_DISABLE_BANKS, enabled).apply()
    }

    /** Marca que el último apagado fue por una app bancaria (para el mensaje de la UI). */
    fun disabledByBank(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DISABLED_BY_BANK, false)

    fun setDisabledByBank(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_DISABLED_BY_BANK, value).apply()
    }

    /**
     * ¿El servicio de accesibilidad llegó a correr alguna vez? Lo marca el
     * propio servicio al enlazarse, así que equivale a "el usuario ya dio el
     * permiso en Ajustes".
     *
     * [AccessibilityGuard.repairIfNeeded] lo exige antes de volver a meterse en
     * `enabled_accessibility_services`: tener `WRITE_SECURE_SETTINGS` no es
     * permiso para encenderle a nadie un servicio que nunca activó.
     */
    fun serviceEverEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SERVICE_EVER_ENABLED, false)

    fun setServiceEverEnabled(context: Context) {
        if (serviceEverEnabled(context)) return
        prefs(context).edit().putBoolean(KEY_SERVICE_EVER_ENABLED, true).apply()
    }

    /** Packages que el usuario marcó como "app sensible" (además de la lista integrada). */
    fun sensitiveUserApps(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_SENSITIVE_USER_APPS, emptySet()) ?: emptySet()

    fun setSensitiveUserApps(context: Context, apps: Set<String>) {
        prefs(context).edit().putStringSet(KEY_SENSITIVE_USER_APPS, apps).apply()
    }

    /**
     * Packages pre-marcados (lista integrada o prefijo) que el usuario apagó
     * explícitamente: son la excepción que gana sobre la marca por defecto.
     */
    fun sensitiveExcludedApps(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_SENSITIVE_EXCLUDED_APPS, emptySet()) ?: emptySet()

    fun setSensitiveExcludedApps(context: Context, apps: Set<String>) {
        prefs(context).edit().putStringSet(KEY_SENSITIVE_EXCLUDED_APPS, apps).apply()
    }

    /**
     * Modo full-auto: con Shizuku, re-activar el servicio solo al cerrarse la
     * app sensible (default: no; requiere que el usuario lo active y conceda
     * el permiso de Shizuku).
     */
    fun fullAutoShizuku(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FULL_AUTO_SHIZUKU, false)

    fun setFullAutoShizuku(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FULL_AUTO_SHIZUKU, enabled).apply()
    }

    /**
     * Modo full-auto vía ADB inalámbrico embebido (alternativa a Shizuku, sin
     * app externa). Como Shizuku: default no; requiere emparejar el dispositivo.
     */
    fun fullAutoAdb(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FULL_AUTO_ADB, false)

    fun setFullAutoAdb(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FULL_AUTO_ADB, enabled).apply()
    }

    /** El dispositivo ya se emparejó por ADB (la clave RSA es la fuente de
     *  verdad; esto es solo un flag barato para la UI). */
    fun adbPaired(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ADB_PAIRED, false)

    fun setAdbPaired(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_ADB_PAIRED, value).apply()
    }

    /**
     * El "Acceso de uso" lo concedió la propia app (vía shell privilegiado), no
     * el usuario a mano. Solo entonces se revoca al apagar el full-auto: un
     * permiso que el usuario dio por su cuenta no es nuestro para quitarlo.
     */
    fun usageAccessSelfGranted(context: Context): Boolean =
        prefs(context).getBoolean(KEY_USAGE_SELF_GRANTED, false)

    /**
     * `commit()` y no `apply()`: esto se escribe desde [BankWatchService] justo
     * antes de que el servicio se pare, y con el servicio de accesibilidad
     * apagado el proceso es candidato a morir enseguida. Un `apply()` puede
     * quedarse sin volcar a disco, y perder la marca significa dejar el permiso
     * concedido para siempre. Es una escritura rara y fuera del camino caliente.
     */
    fun setUsageAccessSelfGranted(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_USAGE_SELF_GRANTED, value).commit()
    }

    /**
     * `WRITE_SECURE_SETTINGS` lo concedió la app y no el usuario por su cuenta.
     * Solo informativo: a diferencia del "Acceso de uso", este NO se revoca solo
     * (ver [PrivilegedShell.revokeSecureSettings]). `commit()` por el mismo
     * motivo que [setUsageAccessSelfGranted]: se escribe desde un servicio que
     * está por morir.
     */
    fun secureSettingsSelfGranted(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SECURE_SELF_GRANTED, false)

    fun setSecureSettingsSelfGranted(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_SECURE_SELF_GRANTED, value).commit()
    }

    /**
     * Minutos de gracia antes de reactivar el servicio cuando la app sensible se
     * cierra (0 = al instante, el comportamiento histórico).
     *
     * Existe porque salir del banco cinco segundos a mirar un dato y volver
     * hacía que la app encontrara un servicio de accesibilidad recién activado y
     * mostrara su error anti-fraude. Durante la espera se sigue vigilando el
     * primer plano: volver a la app sensible la cancela (ver [BankWatchService]).
     */
    fun reenableDelayMin(context: Context): Int =
        prefs(context).getInt(KEY_REENABLE_DELAY_MIN, 3)

    fun setReenableDelayMin(context: Context, minutes: Int) {
        prefs(context).edit()
            .putInt(KEY_REENABLE_DELAY_MIN, minutes.coerceIn(0, MAX_REENABLE_DELAY_MIN))
            .apply()
    }

    // --- Modos de cámara ---
    //
    // En qué modos de Pixel Camera se enciende Video Boost. Video es el de
    // siempre; Magic Capture lo trae la serie Pixel 11 (en los Pro, con su
    // propio interruptor de Video Boost que también se apaga solo). Los dos
    // encendidos por defecto: en un teléfono sin Magic Capture el segundo no
    // tiene ningún efecto.

    fun boostInVideo(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BOOST_VIDEO, true)

    fun setBoostInVideo(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_BOOST_VIDEO, value).apply()
    }

    fun boostInMagicCapture(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BOOST_MAGIC_CAPTURE, true)

    fun setBoostInMagicCapture(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_BOOST_MAGIC_CAPTURE, value).apply()
    }

    /**
     * El servicio vio la pestaña de Magic Capture en Pixel Camera alguna vez,
     * así que este teléfono lo tiene. Es lo que decide si la tarjeta de modos
     * se muestra: en un teléfono sin ese modo no hay nada que elegir.
     */
    fun magicCaptureSeen(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MAGIC_CAPTURE_SEEN, false)

    fun setMagicCaptureSeen(context: Context) {
        if (magicCaptureSeen(context)) return
        prefs(context).edit().putBoolean(KEY_MAGIC_CAPTURE_SEEN, true).apply()
    }

    /**
     * Veces seguidas que hay que leer el mismo modo antes de tocar nada.
     *
     * Existe por el reporte de un Pixel 11 cuya cámara abre en modo foto: muy
     * de vez en cuando terminaba en video con Video Boost encendido. El
     * servicio no puede cambiar de modo, pero sí mirar demasiado pronto: el
     * primer intento corre a los 150 ms de que la cámara pasa al frente, y si
     * la cámara muestra video un instante mientras se acomoda al modo por
     * defecto del usuario, abrirle el panel justo ahí puede dejarla donde
     * estaba. Pedir que el modo se repita es lo que distingue el modo en el que
     * el usuario está del que la cámara mostró de paso.
     *
     * Es ajustable porque el tamaño del parpadeo depende del teléfono y acá no
     * se puede reproducir: 1 es la conducta de siempre, y cada lectura de más
     * son unos 150 ms más de demora.
     */
    fun modeConfirmReads(context: Context): Int =
        prefs(context).getInt(KEY_MODE_CONFIRM_READS, DEFAULT_MODE_CONFIRM_READS)
            .coerceIn(1, MAX_MODE_CONFIRM_READS)

    fun setModeConfirmReads(context: Context, reads: Int) {
        prefs(context).edit()
            .putInt(KEY_MODE_CONFIRM_READS, reads.coerceIn(1, MAX_MODE_CONFIRM_READS))
            .apply()
    }

    // --- App de cámara ---

    /**
     * Paquete de la app de cámara sobre la que trabaja el servicio. Vacío en
     * las preferencias = [Selectors.DEFAULT_CAMERA_PACKAGE], o sea la Pixel
     * Camera de Google: quien no toque el selector no nota ninguna diferencia.
     *
     * Existe para las Pixel Camera parcheadas (los gcam mods), que son otro
     * paquete. Que el servicio funcione con una no está garantizado, y por eso
     * la pantalla que lo elige trae la prueba de [CameraProbe].
     */
    fun cameraPackage(context: Context): String =
        prefs(context).getString(KEY_CAMERA_PACKAGE, null)
            ?.takeIf { it.isNotBlank() }
            ?: Selectors.DEFAULT_CAMERA_PACKAGE

    /** ¿Sigue puesta la cámara de Google? Lo que decide si el servicio puede
     *  relajar la búsqueda de resource-id (ver [VideoBoostService]). */
    fun cameraPackageIsDefault(context: Context): Boolean =
        cameraPackage(context) == Selectors.DEFAULT_CAMERA_PACKAGE

    /** Guarda el paquete elegido; null o vacío vuelve al de Google. Borra
     *  cualquier resultado de prueba: era de la app anterior. */
    fun setCameraPackage(context: Context, pkg: String?) {
        val clean = pkg?.trim()?.takeIf { it.isNotBlank() && it != Selectors.DEFAULT_CAMERA_PACKAGE }
        prefs(context).edit()
            .apply { if (clean == null) remove(KEY_CAMERA_PACKAGE) else putString(KEY_CAMERA_PACKAGE, clean) }
            .remove(KEY_PROBE_PACKAGE)
            .remove(KEY_PROBE_DEADLINE)
            .remove(KEY_PROBE_OUTCOME)
            .remove(KEY_PROBE_RELAXED)
            .apply()
    }

    // --- Prueba de la app de cámara ---
    //
    // El estado de la prueba vive en las preferencias y no en memoria porque la
    // cruzan dos procesos lógicos: la UI, que la pide y después se va a segundo
    // plano (el sistema puede matarla mientras la cámara está delante), y el
    // servicio de accesibilidad, que la ejecuta. Al volver al frente, la
    // pantalla encuentra el resultado acá. La lógica vive en [CameraProbe].

    /** Paquete de la prueba en curso o de la última terminada, o "" si nunca
     *  se pidió ninguna. */
    fun probePackage(context: Context): String =
        prefs(context).getString(KEY_PROBE_PACKAGE, null).orEmpty()

    /** Reloj de pared en el que la prueba en curso se da por vencida. */
    fun probeDeadlineAt(context: Context): Long =
        prefs(context).getLong(KEY_PROBE_DEADLINE, 0L)

    /** Nombre del desenlace ([CameraProbe.Result]), o "" si sigue en curso. */
    fun probeOutcome(context: Context): String =
        prefs(context).getString(KEY_PROBE_OUTCOME, null).orEmpty()

    /** La prueba encontró los nodos por sufijo de resource-id y no por el
     *  paquete elegido (ver [VideoBoostService.nodesByViewId]). */
    fun probeRelaxedIds(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PROBE_RELAXED, false)

    fun setProbeRequest(context: Context, pkg: String, deadlineAt: Long) {
        prefs(context).edit()
            .putString(KEY_PROBE_PACKAGE, pkg)
            .putLong(KEY_PROBE_DEADLINE, deadlineAt)
            .putString(KEY_PROBE_OUTCOME, "")
            .putBoolean(KEY_PROBE_RELAXED, false)
            .apply()
    }

    /** Guarda el desenlace, solo si sigue siendo la prueba de este paquete: una
     *  que el usuario ya reemplazó no debe escribir nada. */
    fun setProbeResult(context: Context, pkg: String, outcome: String, relaxedIds: Boolean) {
        if (probePackage(context) != pkg) return
        prefs(context).edit()
            .putString(KEY_PROBE_OUTCOME, outcome)
            .putBoolean(KEY_PROBE_RELAXED, relaxedIds)
            .apply()
    }

    fun clearProbe(context: Context) {
        prefs(context).edit()
            .remove(KEY_PROBE_PACKAGE)
            .remove(KEY_PROBE_DEADLINE)
            .remove(KEY_PROBE_OUTCOME)
            .remove(KEY_PROBE_RELAXED)
            .apply()
    }

    // --- Modo de activación ---

    /**
     * Modo guardado, sin comprobar si el dispositivo puede sostenerlo. Para
     * decidir comportamiento usar [Capabilities.onDemandMode], que degrada a
     * [ActivationMode.ALWAYS] si faltan los permisos especiales.
     */
    fun activationMode(context: Context): ActivationMode =
        if (prefs(context).getString(KEY_ACTIVATION_MODE, null) == MODE_ON_DEMAND) {
            ActivationMode.ON_DEMAND
        } else {
            ActivationMode.ALWAYS
        }

    fun setActivationMode(context: Context, mode: ActivationMode) {
        val value = if (mode == ActivationMode.ON_DEMAND) MODE_ON_DEMAND else MODE_ALWAYS
        prefs(context).edit().putString(KEY_ACTIVATION_MODE, value).apply()
    }

    /**
     * Segundos que el servicio de accesibilidad sigue encendido tras salir de la
     * cámara (0 = apagar en cuanto se confirma la salida).
     *
     * Existe porque salir un momento a la galería a revisar la toma y volver es
     * lo normal: apagar y encender en cada ida y vuelta hace que la cámara se
     * encuentre un servicio recién activado. Una app sensible en primer plano
     * corta la gracia y apaga al instante (ver [CameraWatchService]).
     */
    fun onDemandLingerSec(context: Context): Int =
        prefs(context).getInt(KEY_ONDEMAND_LINGER_SEC, DEFAULT_LINGER_SEC)

    fun setOnDemandLingerSec(context: Context, seconds: Int) {
        prefs(context).edit()
            .putInt(KEY_ONDEMAND_LINGER_SEC, seconds.coerceIn(0, MAX_LINGER_SEC))
            .apply()
    }

    // --- Notificaciones ---
    //
    // Solo gobiernan los avisos OPCIONALES. Las notificaciones de foreground
    // service (pausa, cuenta atrás, vigilante) las exige Android y no se pueden
    // suprimir: para esas, [silenceAllNotifs] baja el sonido y la UI ofrece el
    // atajo al canal del sistema.

    /** Aviso de que el servicio se apagó al abrirse una app sensible. */
    fun notifServiceOff(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIF_SERVICE_OFF, true)

    fun setNotifServiceOff(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTIF_SERVICE_OFF, value).apply()
    }

    /** Aviso de "la app sensible se cerró, reactiva a mano". */
    fun notifClosed(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIF_CLOSED, true)

    fun setNotifClosed(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTIF_CLOSED, value).apply()
    }

    /** Aviso de "Video Boost volvió" tras una reactivación automática. */
    fun notifReenabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIF_REENABLED, true)

    fun setNotifReenabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTIF_REENABLED, value).apply()
    }

    /** Confirmación de que Video Boost quedó activado en la cámara. Apagada por
     *  defecto: es una notificación por sesión de cámara y la mayoría no la
     *  quiere; sirve sobre todo para comprobar el modo bajo demanda. */
    fun notifActivated(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIF_ACTIVATED, false)

    fun setNotifActivated(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTIF_ACTIVATED, value).apply()
    }

    /** Maestro: manda todo por canal silencioso (ver [Notifications]). */
    fun silenceAllNotifs(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIF_SILENCE_ALL, false)

    fun setSilenceAllNotifs(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTIF_SILENCE_ALL, value).apply()
    }
}

/**
 * Cómo se activa Video Boost.
 *
 * - [ALWAYS]: el servicio de accesibilidad queda encendido siempre y filtra en
 *   código (comportamiento histórico). No necesita permisos especiales.
 * - [ON_DEMAND]: el servicio está APAGADO salvo mientras Pixel Camera está en
 *   primer plano; [CameraWatchService] lo enciende al detectar la cámara y lo
 *   apaga al salir. Necesita "Acceso de uso" + `WRITE_SECURE_SETTINGS`, o sea
 *   los permisos especiales que la app se auto-concede por ADB/Shizuku.
 */
enum class ActivationMode { ALWAYS, ON_DEMAND }

private const val MODE_ALWAYS = "always"
private const val MODE_ON_DEMAND = "on_demand"

package com.agustin.videoboostao

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Reactiva Video Boost cada vez que la app de cámara pasa a primer plano en
 * modo video. La app es la elegida en [Prefs.cameraPackage] (por defecto, la
 * Pixel Camera de Google); con una parcheada puede no haber nada que activar,
 * y para eso está la prueba de [CameraProbe], que corre en este mismo servicio. Pixel Camera lo modela como un control segmentado de dos
 * ImageButton ("Video Boost off" / "Video Boost on"), no como un Switch:
 * no hay isChecked, el estado se lee con isSelected. El botón "on" es
 * siempre el de más a la derecha dentro de la fila (mismo patrón que
 * Flash, Resolución, FPS y HDR en el mismo panel), así que la detección
 * no depende del idioma del sistema.
 *
 * Secuencia: detectar cámara → confirmar modo video → si el panel de
 * ajustes está colapsado, abrirlo con el botón `options_entry_button` →
 * localizar la fila "Video Boost" → si el botón "on" no está ya
 * seleccionado, tocarlo → verificar → cerrar el panel.
 *
 * Magic Capture (Pixel 11 Pro en adelante) tiene su propio Video Boost, con
 * el mismo control en su panel de ajustes. Se resuelve con la misma secuencia,
 * también una vez por sesión de cámara. Cada modo se puede desactivar en la
 * app ([Prefs.boostInVideo], [Prefs.boostInMagicCapture]).
 */
class VideoBoostService : AccessibilityService() {

    companion object {
        private const val TAG = "VideoBoostAO"

        private const val ATTEMPT_DELAY_MS = 150L
        private const val PANEL_SETTLE_MS = 150L
        private const val MAX_ATTEMPTS = 30

        /** Tiempo mínimo entre clicks al botón de entrada del panel. Debe ser
         *  mayor que el peor tiempo de inflado del panel (~1 s medido en el
         *  Pixel 10 Pro XL): re-clickear antes lo cierra en plena animación. */
        private const val ENTRY_RECLICK_COOLDOWN_MS = 1500L

        /** Máximo de aperturas de panel por sesión antes de desistir. */
        private const val MAX_ENTRY_CLICKS = 3

        /** Presupuesto de intentos de la prueba del usuario ([CameraProbe]), más
         *  holgado que el de la activación: es una sola vez, a pedido, y vale
         *  más tardar un segundo de más que contestarle "no sirve" a una app que
         *  solo estaba tardando en dibujar el visor. */
        private const val MAX_PROBE_ATTEMPTS = 60

        /** Tope de esperas de la guarda de estabilidad del modo, para que una
         *  lectura que oscila sin parar no quede sondeando toda la sesión.
         *  Pasado el tope se espera al próximo evento de la cámara, igual que
         *  cuando no hay nada que hacer. 20 lecturas son unos 3 s. */
        private const val MAX_GATE_RETRIES = 20

        /** Profundidad del barrido de respaldo por sufijo de resource-id. Las
         *  pestañas del selector ya cuelgan cinco niveles abajo; este margen
         *  cubre un árbol bastante más profundo sin recorrer el visor entero. */
        private const val ID_SCAN_MAX_DEPTH = 16

        /** Espera antes de confirmar que la cámara dejó el primer plano. Los
         *  gestos del sistema (p. ej. nuestro BACK) emiten eventos de ventana
         *  de SystemUI con la cámara aún visible; resetear ahí re-dispara la
         *  activación en bucle. */
        private const val RESET_CONFIRM_MS = 600L

        /** Cadencia para mirar el modo una vez resuelto uno de los dos: solo
         *  hace falta para notar la entrada al otro, y la cámara emite eventos
         *  sin parar mientras graba. */
        private const val MODE_WATCH_MS = 1000L

        /** Instancia viva del servicio, para que la UI pueda deshabilitarlo
         *  (una app solo puede apagar su propio servicio con `disableSelf`). */
        @Volatile
        var instance: VideoBoostService? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        // Enlazados de verdad: cierra cualquier aviso de "la accesibilidad está
        // bloqueada" y deja constancia de que el usuario ya dio el permiso, que
        // es lo que habilita la reparación automática ([AccessibilityGuard]).
        Prefs.setServiceEverEnabled(this)
        AccessibilityGuard.reportBindOutcome(this, bound = true)
        // En modo bajo demanda, quien nos encendió fue el vigilante y ya está
        // vivo; salvo que el teléfono se haya reiniciado con la cámara abierta,
        // que nos revive a nosotros sin él. Arrancarlo desde acá cubre ese caso
        // y aprovecha la exención de background que da el servicio de
        // accesibilidad activo (mismo motivo que [BankWatchService.start]).
        CameraWatchService.sync(this)
        // Si volvió a habilitarse, ya no está "apagado por el banco".
        Prefs.setDisabledByBank(this, false)
        Notifications.cancel(this)
        Notifications.cancelPaused(this)
        // Reactivación con la cámara ya en primer plano (p. ej. full-auto tras
        // cerrar una app sensible): no llegará ningún evento que dispare el
        // chequeo, así que se lanza uno acá; si la cámara no está, no hace nada.
        // Respeta el interruptor maestro, igual que onAccessibilityEvent.
        if (Prefs.featureEnabled(this)) handler.postDelayed(attemptRunnable, ATTEMPT_DELAY_MS)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val attemptRunnable = Runnable { attemptActivation() }
    private val resetCheckRunnable = Runnable { confirmCameraGone() }

    /** Modo de Pixel Camera según el selector de modos y el carrusel.
     *  [UNKNOWN] = no se lee ninguno (p. ej. un panel los tapa), que NO es lo
     *  mismo que haber cambiado de modo. */
    private enum class CameraMode { VIDEO, MAGIC_CAPTURE, OTHER, UNKNOWN }

    /** Video ya resuelto en esta sesión de cámara (activado, ya activo o
     *  desistido). Una vez por sesión, como siempre. */
    private var videoHandled = false

    /** Magic Capture ya resuelto en esta sesión de cámara. Pixel Camera apaga
     *  ese Video Boost al cerrarse, no al cambiar de modo (visto en un Pixel 11
     *  Pro XL), así que alcanza con una vez por sesión, igual que Video. */
    private var magicHandled = false

    /** Este Pixel Camera no tiene Magic Capture, visto en esta sesión: las
     *  pestañas del selector de modos están a la vista y ninguna es la suya,
     *  o la cámara no dibuja el selector (ver [readMode]). Es lo que permite
     *  cerrar la sesión en un teléfono sin ese modo, en vez de quedarse
     *  mirando el árbol de nodos hasta que el usuario cierre la cámara. */
    private var magicAbsent = false

    /** Modo al que corresponden [attempts] y [entryClicks]. */
    private var currentMode: CameraMode? = null

    /** Modo para el que abrimos nosotros el panel de ajustes (para cerrarlo
     *  después), o null si no lo abrimos. Va por modo y no como un booleano:
     *  con dos modos por sesión, resolver uno no puede cerrar con BACK un
     *  panel que se abrió para el otro, ni uno que abrió el usuario. */
    private var panelOpenedFor: CameraMode? = null

    /** uptime del último click al botón de entrada (guarda anti-doble-click). */
    private var lastEntryClickMs = 0L

    private var entryClicks = 0
    private var attempts = 0

    /** Último modo leído y cuántas veces seguidas se leyó igual: la guarda de
     *  estabilidad ([Prefs.modeConfirmReads]). Cuenta todas las lecturas, foto
     *  y desconocido incluidos, porque un parpadeo tiene que reiniciar la
     *  cuenta o la guarda no filtraría nada. */
    private var lastModeRead: CameraMode? = null
    private var sameModeReads = 0

    /** Esperas que lleva la guarda en esta sesión, para no sondear sin fin si
     *  la lectura oscila ([MAX_GATE_RETRIES]). */
    private var gateRetries = 0

    /** Ya se dejó constancia del modo con el que se actuó en esta sesión. El
     *  log va una sola vez: con la cámara abierta esto corre cada segundo. */
    private var modeLogged = false

    /** Esta sesión de cámara es la prueba que pidió el usuario
     *  ([CameraProbe]): no se toca ningún control, solo se mira y se contesta. */
    private var probing = false

    /** La prueba de esta sesión ya contestó: no queda nada por hacer hasta que
     *  la cámara deje el primer plano. Ni activación ni Magic Capture: el
     *  usuario pidió una comprobación, no que le cambiemos los ajustes. */
    private var probeDone = false

    /** Se llegó a leer el modo video durante la prueba. Sin esto, no encontrar
     *  la fila no dice nada de la app. */
    private var probeSawVideoMode = false

    /** Se llegó a ver el botón que abre el panel de ajustes durante la prueba.
     *  Separa "esta app no tiene la fila" de "esta app no es Pixel Camera". */
    private var probeSawEntry = false

    /** Hubo que buscar los resource-id por sufijo y no por el paquete elegido.
     *  Se le informa al usuario con el resultado de la prueba: dice que la app
     *  conserva el espacio de nombres de recursos de la cámara de Google. */
    private var relaxedIds = false

    /** Nodos del barrido de respaldo de ESTE intento, indexados por sufijo, o
     *  null si todavía no se barrió. Un barrido por intento y no uno por
     *  búsqueda: cada `getChild` es una consulta al árbol de la otra app. */
    private var idScan: Map<String, List<AccessibilityNodeInfo>>? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return

        // Auto-apagado para apps sensibles (bancos, fintech, wallets,
        // autenticadores...), antes que todo (incluso en pausa): estas apps
        // bloquean cualquier servicio de accesibilidad activo, así que nos
        // sacamos de la lista con disableSelf() al detectar una.
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            Prefs.autoDisableForBanks(this) &&
            SensitiveApps.isSensitive(this, pkg)
        ) {
            Log.i(TAG, "App sensible en primer plano ($pkg); deshabilitando el servicio")
            val label = appLabel(pkg)
            if (Capabilities.onDemandMode(this)) {
                // Bajo demanda no hay nada que recordar ni que monitorear: el
                // servicio solo vive dentro de la cámara y [CameraWatchService]
                // lo volverá a encender la próxima vez que se abra. Ni marca de
                // "apagado por el banco" (la UI no debe pedir nada), ni
                // notificación, ni foreground service de vigilancia.
                disableSelf()
                return
            }
            Prefs.setDisabledByBank(this, true)
            if (Capabilities.canMonitorClose(this)) {
                // Notificación silenciosa + monitor que detecta el cierre (y, con
                // Shizuku, re-activa solo). Arrancar el FGS ANTES de disableSelf()
                // mientras el a11y service sigue activo (exención de background).
                BankWatchService.start(this, pkg, label)
            } else {
                // Sin monitoreo: aviso normal al abrir para no perder el
                // recordatorio de re-activar a mano.
                Notifications.showReenableReminder(this, label)
            }
            disableSelf()
            return
        }

        // Interruptor maestro de la app: pausado = no hacer nada, sin
        // necesidad de deshabilitar el servicio de accesibilidad.
        if (!Prefs.featureEnabled(this)) return

        // Sin filtro de package en el manifest: el filtrado es acá. Los
        // eventos de otras apps solo sirven para detectar que la cámara
        // dejó el primer plano y resetear la sesión; nunca se inspecciona
        // ni toca nada fuera de la app de cámara elegida.
        if (pkg != cameraPackage()) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                (videoHandled || magicHandled || attempts > 0) &&
                !handler.hasCallbacks(resetCheckRunnable)
            ) {
                handler.postDelayed(resetCheckRunnable, RESET_CONFIRM_MS)
            }
            return
        }

        // Actividad de la cámara: cancelar cualquier reset pendiente.
        handler.removeCallbacks(resetCheckRunnable)

        if (sessionDone()) return

        // Throttle (no debounce): la ráfaga de eventos durante la carga del
        // visor no pospone el intento: el primero corre a los 150 ms del
        // primer evento y de ahí se sondea a ritmo fijo. Con un modo ya
        // resuelto solo queda notar la entrada al otro: a ritmo lento.
        if (!handler.hasCallbacks(attemptRunnable)) {
            val delay = if (videoHandled || magicHandled) MODE_WATCH_MS else ATTEMPT_DELAY_MS
            handler.postDelayed(attemptRunnable, delay)
        }
    }

    /** App de cámara sobre la que trabaja el servicio. Se lee de las
     *  preferencias en cada uso y no se cachea: `SharedPreferences` ya está en
     *  memoria, y un valor cacheado habría que invalidarlo cuando el usuario
     *  cambia de app con el servicio enlazado. */
    private fun cameraPackage(): String = Prefs.cameraPackage(this)

    /** Nada más que hacer hasta que la cámara deje el primer plano: cada modo
     *  activado ya se resolvió una vez en esta sesión. */
    private fun sessionDone(): Boolean {
        if (probeDone) return true
        val videoDone = videoHandled || !Prefs.boostInVideo(this)
        val magicDone = magicHandled || magicAbsent || !Prefs.boostInMagicCapture(this)
        return videoDone && magicDone
    }

    /** Solo resetea si la cámara realmente dejó el primer plano. */
    private fun confirmCameraGone() {
        val fg = rootInActiveWindow?.packageName?.toString()
        if (fg == cameraPackage()) return
        Log.d(TAG, "Cámara en segundo plano; reseteo sesión")
        resetSession()
    }

    private fun resetSession() {
        videoHandled = false
        magicHandled = false
        magicAbsent = false
        currentMode = null
        panelOpenedFor = null
        lastEntryClickMs = 0L
        probing = false
        probeDone = false
        probeSawVideoMode = false
        probeSawEntry = false
        relaxedIds = false
        lastModeRead = null
        sameModeReads = 0
        gateRetries = 0
        modeLogged = false
        resetCounters()
        handler.removeCallbacks(attemptRunnable)
    }

    /** Contadores del modo en curso. [lastEntryClickMs] NO entra acá: la
     *  guarda anti-doble-click mide el inflado real del panel, que no se
     *  reinicia porque el usuario cambie de modo. Borrarla volvería a clickear
     *  el botón de entrada en plena animación y cerraría el panel. */
    private fun resetCounters() {
        entryClicks = 0
        attempts = 0
    }

    private fun attemptActivation() {
        val camera = cameraPackage()
        idScan = null

        // La prueba que pidió el usuario manda en toda la sesión: mientras está
        // viva no se activa nada, y una vez contestada tampoco (ver [probeDone]).
        if (CameraProbe.pendingFor(this, camera)) {
            if (!probing) {
                Log.i(TAG, "Prueba de la app de cámara en curso ($camera)")
                probing = true
                currentMode = null
                probeSawVideoMode = false
                probeSawEntry = false
                resetCounters()
            }
        } else if (probing) {
            // Venció el plazo mientras probábamos: la pantalla ya lo contó como
            // fallo, así que contestar ahora contradiría lo que el usuario leyó.
            Log.w(TAG, "Prueba de la app de cámara: venció el plazo")
            probing = false
            probeDone = true
            return
        }

        // La prueba no la frena una sesión ya resuelta: si el usuario activó en
        // esta misma sesión de cámara y pidió la prueba sin que la sesión se
        // reiniciara, callarse ahora la dejaría vencer por plazo. Una prueba ya
        // contestada sí frena todo, por [probeDone] dentro de sessionDone.
        if (!probing && sessionDone()) return

        val root = rootInActiveWindow
        if (root == null || root.packageName?.toString() != camera) {
            return
        }

        if (probing) {
            probeAttempt(root, camera)
            return
        }

        val read = readMode(root, camera)
        // Con nuestro panel abierto el modo puede quedar tapado (en Magic
        // Capture no hay carrusel y el selector pierde sus pestañas): seguir
        // con el modo para el que se abrió.
        val mode = if (read == CameraMode.UNKNOWN) panelOpenedFor ?: read else read

        // La cuenta va sobre la lectura CRUDA, no sobre el modo con respaldo:
        // [panelOpenedFor] es una inferencia nuestra sobre un árbol que tapamos
        // nosotros, y se confirmaría la racha a sí misma.
        val steady = countModeRead(read)

        // El modo en el que hay algo que hacer, o null si no hay nada: modo
        // foto, un modo ya resuelto, o uno que el usuario apagó en la app.
        val target = when (mode) {
            CameraMode.VIDEO ->
                CameraMode.VIDEO.takeIf { !videoHandled && Prefs.boostInVideo(this) }
            CameraMode.MAGIC_CAPTURE ->
                CameraMode.MAGIC_CAPTURE.takeIf { !magicHandled && Prefs.boostInMagicCapture(this) }
            else -> null
        }
        if (target == null) {
            // Ilegible con una racha a medias no es "no hay nada que hacer",
            // es "todavía no se sabe": si acá se devolviera sin reintentar, la
            // racha quedaría colgada esperando el próximo evento de la cámara,
            // y una sesión de video de verdad podría quedarse sin activar.
            // Acotado por [MAX_GATE_RETRIES], igual que la espera de la guarda.
            if (read == CameraMode.UNKNOWN && !steady && panelOpenedFor == null &&
                lastModeRead != null && lastModeRead != CameraMode.OTHER &&
                gateRetries++ < MAX_GATE_RETRIES
            ) {
                retry()
                return
            }
            // No actuar ni reintentar. El próximo evento de la cámara (p. ej.
            // un cambio de modo) re-dispara el chequeo.
            return
        }

        // Guarda de estabilidad: actuar sobre el modo en el que el usuario
        // está, no sobre el que la cámara mostró de paso mientras abría. Con
        // nuestro propio panel abierto no aplica: ahí ya estamos comprometidos
        // con ese modo y la lectura es de nuestro panel, no del visor.
        if (panelOpenedFor == null && !steady) {
            Log.d(
                TAG,
                "Modo $mode inestable (lectura $sameModeReads de ${Prefs.modeConfirmReads(this)}); espero",
            )
            // Antes de `attempts++`: esperar no gasta presupuesto de intentos.
            if (gateRetries++ < MAX_GATE_RETRIES) retry()
            return
        }
        if (!modeLogged) {
            // Una línea por sesión de cámara, que es lo que hay que pedirle a
            // quien reporte que la cámara se le fue a video sola: dice con qué
            // modo actuamos y cuánto tardó en quedarse quieto.
            modeLogged = true
            val veces = if (sameModeReads == 1) "lectura" else "lecturas"
            Log.i(TAG, "Modo al abrir la cámara: $mode (confirmado en $sameModeReads $veces)")
        }
        if (target != currentMode) {
            currentMode = target
            resetCounters()
        }
        if (attempts >= MAX_ATTEMPTS) {
            Log.w(TAG, "Agotados $MAX_ATTEMPTS intentos sin encontrar los nodos ($target); desisto esta sesión")
            giveUp(target)
            return
        }
        attempts++

        // Caso 1: la fila "Video Boost" ya está a la vista (panel abierto).
        val onButton = findVideoBoostOnButton(root)
        if (onButton != null) {
            ensureSelected(onButton, target)
            return
        }

        // Caso 2: panel colapsado, abrirlo con el botón de entrada.
        val entry = findEntryButton(root, camera)
        if (entry != null) {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastEntryClickMs < ENTRY_RECLICK_COOLDOWN_MS) {
                // Panel inflándose tras nuestro click reciente: solo esperar.
                retry()
                return
            }
            if (entryClicks >= MAX_ENTRY_CLICKS) {
                Log.w(TAG, "El panel no expone Video Boost tras $entryClicks aperturas ($target); desisto esta sesión")
                giveUp(target)
                return
            }
            Log.d(TAG, "Abriendo panel Video Settings (intento $attempts)")
            if (entry.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                lastEntryClickMs = now
                entryClicks++
                panelOpenedFor = target
                handler.postDelayed(attemptRunnable, PANEL_SETTLE_MS)
            } else {
                retry()
            }
            return
        }

        retry()
    }

    private fun retry() {
        handler.removeCallbacks(attemptRunnable)
        handler.postDelayed(attemptRunnable, ATTEMPT_DELAY_MS)
    }

    /**
     * El modo viaja por parámetro hasta que se marca resuelto, en vez de leerse
     * de [currentMode] cuando el callback corre: el click emite eventos de
     * cámara que reagendan [attemptRunnable], y ese intento intercalado puede
     * reescribir el campo si el usuario cambió de modo en el medio. Leerlo
     * tarde marcaría resuelto el modo equivocado.
     */
    private fun ensureSelected(onButton: AccessibilityNodeInfo, mode: CameraMode) {
        if (onButton.isSelected) {
            Log.i(TAG, "Video Boost ya estaba activo ($mode)")
            finishMode(mode)
            return
        }

        Log.i(TAG, "Activando Video Boost ($mode)")
        if (onButton.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            handler.postDelayed({ verifyAndClose(mode) }, PANEL_SETTLE_MS)
        } else {
            retry()
        }
    }

    private fun verifyAndClose(mode: CameraMode) {
        val root = rootInActiveWindow ?: run { finishMode(mode); return }
        val onButton = findVideoBoostOnButton(root)
        if (onButton != null && !onButton.isSelected) {
            Log.w(TAG, "El botón 'on' sigue sin seleccionar tras el click; reintento")
            retry()
            return
        }
        Log.i(TAG, "Video Boost activado y verificado ($mode)")
        // Confirmación opcional (apagada por defecto). Va acá y no en el camino
        // de "ya estaba activo": avisar de algo que no hicimos sería ruido.
        Notifications.showActivated(this)
        finishMode(mode)
    }

    /** Marca resuelto el modo y deja el visor como estaba. */
    private fun finishMode(mode: CameraMode) {
        markHandled(mode)
        if (panelOpenedFor == mode) {
            // Dejar el visor limpio como lo encontró el usuario.
            handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_BACK) }, 100L)
            panelOpenedFor = null
        }
    }

    /**
     * Desistir de este modo. Sin BACK: acá no se sabe si el panel quedó
     * abierto, y un BACK sin panel saca al usuario de la cámara. La marca del
     * panel sí se suelta si era de este modo: con dos modos la sesión sigue
     * viva, y una marca vieja haría que el otro modo heredara un panel que
     * quizá ya no existe.
     */
    private fun giveUp(mode: CameraMode) {
        markHandled(mode)
        if (panelOpenedFor == mode) panelOpenedFor = null
    }

    private fun markHandled(mode: CameraMode) {
        when (mode) {
            CameraMode.VIDEO -> videoHandled = true
            CameraMode.MAGIC_CAPTURE -> magicHandled = true
            else -> Unit
        }
        // Los contadores y el intento agendado son del modo EN CURSO, que puede
        // no ser este: [verifyAndClose] corre con retardo, y si el usuario
        // cambió de modo en el medio ya hay otro resolviéndose. Pisarlos le
        // regalaría intentos de más y le cancelaría el sondeo.
        if (currentMode == null || currentMode == mode) {
            currentMode = null
            resetCounters()
            handler.removeCallbacks(attemptRunnable)
        }
    }

    // ---------- Prueba de la app de cámara ----------

    /**
     * Un intento de la prueba del usuario ([CameraProbe]): la misma secuencia
     * que la activación, con los mismos ayudantes, SIN el click. Que use la
     * misma `findVideoBoostOnButton` y el mismo botón de entrada es lo que hace
     * que un "sí" valga: una búsqueda propia podría encontrar la fila donde el
     * servicio no la encuentra, y la prueba estaría mintiendo.
     *
     * Lo único que sí toca es abrir el panel de ajustes, que es lo que hay que
     * hacer para ver la fila, y se cierra igual que siempre al terminar.
     */
    private fun probeAttempt(root: AccessibilityNodeInfo, camera: String) {
        if (attempts >= MAX_PROBE_ATTEMPTS) {
            finishProbe(camera)
            return
        }
        attempts++

        val read = readMode(root, camera)
        val mode = if (read == CameraMode.UNKNOWN) panelOpenedFor ?: read else read
        if (mode == CameraMode.VIDEO) probeSawVideoMode = true

        // La fila está a la vista: es la respuesta, y acá se termina.
        val onButton = findVideoBoostOnButton(root)
        if (onButton != null) {
            reportProbe(
                camera,
                if (onButton.isSelected) CameraProbe.Result.FOUND_ALREADY_ON
                else CameraProbe.Result.FOUND,
            )
            return
        }

        // El botón de entrada se busca ANTES de mirar el modo, aunque todavía no
        // se pueda tocar: es lo que separa "esta app no es la interfaz que el
        // servicio conoce" de "es una cámara conocida, pero no está en video".
        // Buscarlo después del modo haría que una app cualquiera contestara
        // siempre lo segundo, que no le sirve a nadie.
        val entry = findEntryButton(root, camera)
        if (entry != null) probeSawEntry = true

        // Fuera del modo video no hay nada que concluir sobre la fila: el visor
        // puede estar todavía cargando, o la app pudo abrir en modo foto. Se
        // sigue mirando hasta agotar el presupuesto.
        if (mode != CameraMode.VIDEO) {
            retry()
            return
        }

        if (entry != null) {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastEntryClickMs < ENTRY_RECLICK_COOLDOWN_MS) {
                retry()
                return
            }
            if (entryClicks >= MAX_ENTRY_CLICKS) {
                // Se abrió el panel las veces permitidas y la fila no apareció.
                finishProbe(camera)
                return
            }
            Log.d(TAG, "Prueba: abriendo panel Video Settings (intento $attempts)")
            if (entry.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                lastEntryClickMs = now
                entryClicks++
                panelOpenedFor = CameraMode.VIDEO
                handler.postDelayed(attemptRunnable, PANEL_SETTLE_MS)
            } else {
                retry()
            }
            return
        }

        retry()
    }

    /** Presupuesto agotado: el desenlace lo dice hasta dónde se llegó a leer. */
    private fun finishProbe(camera: String) {
        reportProbe(
            camera,
            when {
                // Sin el botón que abre el panel no hay interfaz conocida, y eso
                // se dice antes que nada: es la respuesta útil para una cámara
                // parcheada. El modo solo se menciona cuando la app sí es una
                // cámara reconocible que nunca llegó a modo video.
                !probeSawEntry -> CameraProbe.Result.NO_PANEL
                !probeSawVideoMode -> CameraProbe.Result.NO_VIDEO_MODE
                else -> CameraProbe.Result.NO_ROW
            },
        )
    }

    /** Contesta, deja el visor como estaba y cierra la sesión de prueba. */
    private fun reportProbe(camera: String, result: CameraProbe.Result) {
        Log.i(TAG, "Prueba de la app de cámara ($camera): $result (ids relajados: $relaxedIds)")
        CameraProbe.report(this, camera, result, relaxedIds)
        probing = false
        probeDone = true
        currentMode = null
        resetCounters()
        handler.removeCallbacks(attemptRunnable)
        if (panelOpenedFor != null) {
            // El panel lo abrimos nosotros: dejar el visor como lo encontró.
            handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_BACK) }, 100L)
            panelOpenedFor = null
        }
    }

    private fun setMagicAbsent(value: Boolean) {
        if (magicAbsent == value) return
        magicAbsent = value
        Log.d(TAG, "Magic Capture en esta cámara: ${if (value) "ausente" else "presente"}")
    }

    // ---------- Búsqueda de nodos ----------

    /** Botón que abre el panel de ajustes de video, con el respaldo por sufijo. */
    private fun findEntryButton(
        root: AccessibilityNodeInfo,
        camera: String,
    ): AccessibilityNodeInfo? =
        nodesByViewId(root, camera, Selectors.VIDEO_SETTINGS_ENTRY_SUFFIX).firstOrNull()

    /**
     * Nodos por resource-id, construyendo el id con el paquete elegido.
     *
     * Respaldo por sufijo SOLO cuando la app elegida no es la cámara de Google:
     * un gcam mod suele estar repaqueteado renombrando el paquete del manifest
     * sin tocar la tabla de recursos, así que corre como `com.algo.mod` y sus
     * nodos siguen diciendo `com.google.android.GoogleCamera:id/...`. Con el id
     * construido no aparecería nada y el servicio no tendría por dónde empezar.
     *
     * Con la cámara de Google no se barre nunca: ese camino queda exactamente
     * como estaba, con una sola consulta indexada por el sistema.
     */
    private fun nodesByViewId(
        root: AccessibilityNodeInfo,
        camera: String,
        suffix: String,
    ): List<AccessibilityNodeInfo> {
        val exact = root.findAccessibilityNodeInfosByViewId(camera + suffix)
        if (!exact.isNullOrEmpty()) return exact
        if (camera == Selectors.DEFAULT_CAMERA_PACKAGE) return emptyList()
        val scan = idScan ?: buildIdScan(root).also { idScan = it }
        val hits = scan[suffix].orEmpty()
        if (hits.isNotEmpty() && !relaxedIds) {
            relaxedIds = true
            Log.i(TAG, "Nodos encontrados por sufijo de resource-id, no por $camera")
        }
        return hits
    }

    /**
     * Un único recorrido del árbol que agrupa por sufijo los nodos de interés.
     * Uno por intento y no uno por búsqueda: cada `getChild` cruza el proceso de
     * la otra app, y esto corre cada 150 ms.
     */
    private fun buildIdScan(root: AccessibilityNodeInfo): Map<String, List<AccessibilityNodeInfo>> {
        val out = HashMap<String, MutableList<AccessibilityNodeInfo>>()
        collectByViewIdSuffix(root, out, depth = 0)
        return out
    }

    private fun collectByViewIdSuffix(
        node: AccessibilityNodeInfo,
        out: MutableMap<String, MutableList<AccessibilityNodeInfo>>,
        depth: Int,
    ) {
        if (depth > ID_SCAN_MAX_DEPTH) return
        val id = node.viewIdResourceName
        if (id != null) {
            for (suffix in Selectors.ID_SUFFIXES) {
                if (id.endsWith(suffix)) {
                    out.getOrPut(suffix) { mutableListOf() }.add(node)
                    break
                }
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectByViewIdSuffix(child, out, depth + 1)
        }
    }

    /** Idioma actual del sistema (el mismo con el que Pixel Camera se renderiza). */
    private fun systemLanguage(): String =
        resources.configuration.locales[0]?.language ?: "en"

    /**
     * Cuenta las lecturas seguidas del mismo modo y dice si ya alcanzan para
     * actuar ([Prefs.modeConfirmReads]).
     *
     * [CameraMode.UNKNOWN] no suma ni rompe la racha: "no se pudo leer" no es
     * "cambió de modo", y recién abierta la cámara las primeras lecturas suelen
     * venir ilegibles. Romperla ahí dejaría sin activar una sesión de video de
     * verdad; sumarla sería peor, porque un árbol ilegible terminaría
     * confirmando justo el modo transitorio que esto tiene que descartar.
     */
    private fun countModeRead(read: CameraMode): Boolean {
        when {
            read == CameraMode.UNKNOWN -> Unit
            read == lastModeRead -> sameModeReads++
            else -> {
                lastModeRead = read
                sameModeReads = 1
            }
        }
        return sameModeReads >= Prefs.modeConfirmReads(this)
    }

    /**
     * Modo activo. En Pixel Camera 11 Magic Capture es una pestaña del selector
     * Foto / Video / Magic Capture y no tiene carrusel; Video sigue siendo un
     * chip del carrusel dentro de la pestaña Video.
     *
     * Con el panel de ajustes abierto el selector SIGUE en el árbol, pero sin
     * sus pestañas, y el carrusel sigue legible (volcados de un Pixel 10 Pro
     * XL con Pixel Camera 11.3: las pestañas pasan de estar a no estar, el
     * nodo `supermode_switcher` no se mueve). Un selector vacío no dice nada
     * sobre el teléfono, así que la ausencia de Magic Capture solo se concluye
     * con las pestañas a la vista. Concluirla de un selector vacío daba por
     * ausente el modo en cuanto abríamos nuestro propio panel, justo en los
     * teléfonos que lo tienen.
     */
    private fun readMode(root: AccessibilityNodeInfo, camera: String): CameraMode {
        val lang = systemLanguage()
        val magicLabels = CameraLabels.magicCaptureModeLabels(lang)
        val switcher = nodesByViewId(root, camera, Selectors.SUPERMODE_SWITCHER_SUFFIX)
            .firstOrNull()
        val tab = switcher?.let { findChecked(it, depth = 0) }
        if (switcher != null && tab != null) {
            // Hay una pestaña marcada, así que las pestañas están de verdad en
            // el árbol y se puede decidir. Magic Capture es hardware: si no
            // está entre ellas, este teléfono no lo tiene y no hay nada que
            // esperar en toda la sesión (un Pixel 10 Pro XL con Pixel Camera
            // 11.3 muestra Foto y Video y nada más). Si está, se desdice
            // cualquier lectura anterior: una transitoria no puede cancelar el
            // modo para toda la sesión.
            if (hasMagicCaptureTab(switcher, magicLabels, depth = 0)) {
                Prefs.setMagicCaptureSeen(this)
                setMagicAbsent(false)
            } else {
                setMagicAbsent(true)
            }
            when (tab.viewIdResourceName) {
                Selectors.PHOTO_SUPERMODE_TAG -> return CameraMode.OTHER
                // Dentro de Video, el submodo (Video, Cámara lenta...) lo dice el carrusel.
                Selectors.VIDEO_SUPERMODE_TAG -> Unit
                else -> if (isMagicCaptureTab(tab, magicLabels, depth = 0)) {
                    return CameraMode.MAGIC_CAPTURE
                }
            }
        }
        val selected = nodesByViewId(root, camera, Selectors.MODE_CHIP_TEXT_SUFFIX)
            .filter { it.isSelected }
        if (selected.isEmpty()) return CameraMode.UNKNOWN
        // Carrusel legible y ni rastro del nodo del selector: una cámara que
        // no lo dibuja, así que tampoco tiene pestaña de Magic Capture. No es
        // lo mismo que "anterior a la 11" (la 10.4 ya declara ese id, y no hay
        // volcado de si lo dibuja), ni que nuestro panel abierto, que deja el
        // nodo en el árbol. Si este teléfono ya mostró la pestaña alguna vez,
        // un árbol raro no alcanza para darla por ausente.
        if (switcher == null && !Prefs.magicCaptureSeen(this)) setMagicAbsent(true)
        val verdict = when {
            selected.any { matches(it, CameraLabels.videoModeLabels(lang)) } -> CameraMode.VIDEO
            // Por si alguna versión lo mueve al carrusel.
            selected.any { matches(it, magicLabels) } -> CameraMode.MAGIC_CAPTURE
            else -> CameraMode.OTHER
        }
        // La línea que hay que pedirle a quien reporte que la cámara se le fue
        // a video sola: Video salido del carrusel sin ninguna pestaña marcada
        // es la forma que tendría un modo transitorio del arranque. Con la
        // pestaña de Video marcada no hay nada raro que contar, y queda
        // silenciada en cuanto la sesión actúa, que es lo que marca
        // [modeLogged].
        //
        // Con NUESTRO panel abierto el selector también se queda sin pestañas
        // (verificado en un Pixel 10 Pro XL: la línea saltaba en cada prueba de
        // app de cámara), y eso no dice nada del arranque: ahí se calla, o el
        // reporte vendría lleno de falsos positivos.
        if (verdict == CameraMode.VIDEO && tab == null && !modeLogged && panelOpenedFor == null) {
            val selector = if (switcher == null) "ausente" else "presente"
            Log.i(TAG, "Video leído del carrusel sin pestaña marcada (selector: $selector)")
        }
        return verdict
    }

    /**
     * ¿El selector trae una pestaña de Magic Capture? Barre todo su subárbol,
     * no solo los primeros niveles: las pestañas cuelgan cinco niveles abajo
     * (verificado con `uiautomator dump` en un Pixel 10 Pro XL, Pixel Camera
     * 11.3) y su nombre visible vive en el contentDescription de un hijo.
     */
    private fun hasMagicCaptureTab(
        node: AccessibilityNodeInfo,
        labels: List<String>,
        depth: Int,
    ): Boolean = isMagicCaptureTab(node, labels, depth, maxDepth = 8)

    /** `isChecked` está deprecado en API 36, pero su reemplazo no existe en minSdk 33. */
    @Suppress("DEPRECATION")
    private fun findChecked(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > 8) return null
        if (node.isCheckable && node.isChecked) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findChecked(child, depth + 1)?.let { return it }
        }
        return null
    }

    /**
     * La pestaña de Magic Capture se reconoce por el nombre localizado del
     * modo, en su resource-id, en su texto o en la descripción de un hijo. El
     * resource-id "Magic Capture" que se ve en inglés NO es una etiqueta de
     * prueba fija: es el nombre visible, que cambia con el idioma, así que no
     * hay literal que valga y todo pasa por [CameraLabels.magicCaptureModeLabels]
     * (que ya trae el inglés como respaldo).
     */
    private fun isMagicCaptureTab(
        node: AccessibilityNodeInfo,
        labels: List<String>,
        depth: Int,
        maxDepth: Int = 2,
    ): Boolean {
        if (depth > maxDepth) return false
        val names = listOfNotNull(
            node.viewIdResourceName,
            node.contentDescription?.toString(),
            node.text?.toString(),
        )
        val hit = names.any { name -> labels.any { name.equals(it, ignoreCase = true) } }
        if (hit) return true
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (isMagicCaptureTab(child, labels, depth + 1, maxDepth)) return true
        }
        return false
    }

    private fun matches(chip: AccessibilityNodeInfo, labels: List<String>): Boolean =
        labels.any { label ->
            chip.text?.toString()?.equals(label, ignoreCase = true) == true ||
                chip.contentDescription?.toString()?.equals(label, ignoreCase = true) == true
        }

    /**
     * Encuentra el ImageButton "on" de la fila Video Boost.
     *
     * Estrategia primaria: identificarlo por su `contentDescription`
     * localizada (sapphire_on_desc, p. ej. "Video Boost on"). Es inmune a la
     * posición, así que funciona igual en layouts RTL (árabe, hebreo, farsi,
     * urdu) donde el orden visual de los botones se invierte.
     *
     * Respaldo: si la descripción cambiara en una versión futura, ubicar la
     * fila por su etiqueta y elegir el botón del extremo según la dirección
     * del layout (LTR → derecha, RTL → izquierda).
     */
    private fun findVideoBoostOnButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val lang = systemLanguage()

        // Primaria: match exacto de contentDescription contra los candidatos "on".
        for (desc in CameraLabels.videoBoostOnDescs(lang)) {
            val matches = root.findAccessibilityNodeInfosByText(desc) ?: continue
            val button = matches.firstOrNull {
                it.className == "android.widget.ImageButton" &&
                    it.isClickable &&
                    it.contentDescription?.toString()?.equals(desc, ignoreCase = true) == true
            }
            if (button != null) return button
        }

        // Respaldo: fila por etiqueta + extremo según dirección del layout.
        var label: AccessibilityNodeInfo? = null
        for (candidate in CameraLabels.videoBoostLabels(lang)) {
            val matches = root.findAccessibilityNodeInfosByText(candidate)
            label = matches?.firstOrNull { it.isVisibleToUser } ?: matches?.firstOrNull()
            if (label != null) break
        }
        if (label == null) return null

        val row = label.parent ?: label
        val buttons = mutableListOf<AccessibilityNodeInfo>()
        collectClickableImageButtons(row, buttons, depth = 0)
        if (buttons.isEmpty()) return null

        val rtl = resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
        return if (rtl) buttons.minByOrNull { boundsOf(it).left }
        else buttons.maxByOrNull { boundsOf(it).left }
    }

    private fun collectClickableImageButtons(
        node: AccessibilityNodeInfo,
        out: MutableList<AccessibilityNodeInfo>,
        depth: Int,
    ) {
        if (depth > 4) return
        if (node.className == "android.widget.ImageButton" && node.isClickable) {
            out.add(node)
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectClickableImageButtons(child, out, depth + 1)
        }
    }

    private fun boundsOf(node: AccessibilityNodeInfo): Rect {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return rect
    }

    override fun onInterrupt() {
        handler.removeCallbacks(attemptRunnable)
    }

    /** Nombre visible de una app instalada, o null si no se puede resolver. */
    private fun appLabel(pkg: String): String? = SensitiveApps.label(this, pkg)

    override fun onDestroy() {
        if (instance === this) instance = null
        handler.removeCallbacks(attemptRunnable)
        // En siempre activo este servicio es lo único que corre: si murió,
        // nadie queda para notar que fue un UiAutomation ajeno quien lo tumbó.
        // El job comprueba más tarde y repara solo si esa es la causa.
        AccessibilityRepairJob.schedule(this)
        super.onDestroy()
    }
}

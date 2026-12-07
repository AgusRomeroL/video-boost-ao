package com.agustin.videoboostao

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Reactiva Video Boost cada vez que Pixel Camera pasa a primer plano en
 * modo video. Pixel Camera lo modela como un control segmentado de dos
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

    /** Modo al que corresponden [attempts] y [entryClicks]. */
    private var currentMode: CameraMode? = null

    /** El panel de Video Settings lo abrimos nosotros (para cerrarlo después). */
    private var panelOpenedByUs = false

    /** uptime del último click al botón de entrada (guarda anti-doble-click). */
    private var lastEntryClickMs = 0L

    private var entryClicks = 0
    private var attempts = 0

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
        // ni toca nada fuera de Pixel Camera.
        if (pkg != Selectors.CAMERA_PACKAGE) {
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

    /** Nada más que hacer hasta que la cámara deje el primer plano: cada modo
     *  activado ya se resolvió una vez en esta sesión. */
    private fun sessionDone(): Boolean {
        val videoDone = videoHandled || !Prefs.boostInVideo(this)
        val magicDone = magicHandled || !Prefs.boostInMagicCapture(this)
        return videoDone && magicDone
    }

    /** Solo resetea si la cámara realmente dejó el primer plano. */
    private fun confirmCameraGone() {
        val fg = rootInActiveWindow?.packageName?.toString()
        if (fg == Selectors.CAMERA_PACKAGE) return
        Log.d(TAG, "Cámara en segundo plano; reseteo sesión")
        resetSession()
    }

    private fun resetSession() {
        videoHandled = false
        magicHandled = false
        currentMode = null
        panelOpenedByUs = false
        resetCounters()
        handler.removeCallbacks(attemptRunnable)
    }

    private fun resetCounters() {
        lastEntryClickMs = 0L
        entryClicks = 0
        attempts = 0
    }

    private fun attemptActivation() {
        if (sessionDone()) return

        val root = rootInActiveWindow
        if (root == null || root.packageName?.toString() != Selectors.CAMERA_PACKAGE) {
            return
        }

        val read = readMode(root)
        // Con nuestro panel abierto el modo puede quedar tapado: seguir con el
        // que se estaba resolviendo.
        val mode = if (read == CameraMode.UNKNOWN && panelOpenedByUs) currentMode else read

        val pending = when (mode) {
            CameraMode.VIDEO -> !videoHandled && Prefs.boostInVideo(this)
            CameraMode.MAGIC_CAPTURE -> !magicHandled && Prefs.boostInMagicCapture(this)
            else -> false
        }
        if (!pending) {
            // Modo foto/retrato, o ya resuelto: no actuar ni reintentar. El
            // próximo evento de la cámara (p. ej. cambio de modo) re-dispara
            // el chequeo.
            return
        }
        if (mode != currentMode) {
            currentMode = mode
            resetCounters()
        }
        if (attempts >= MAX_ATTEMPTS) {
            Log.w(TAG, "Agotados $MAX_ATTEMPTS intentos sin encontrar los nodos ($mode); desisto esta sesión")
            giveUp()
            return
        }
        attempts++

        // Caso 1: la fila "Video Boost" ya está a la vista (panel abierto).
        val onButton = findVideoBoostOnButton(root)
        if (onButton != null) {
            ensureSelected(onButton)
            return
        }

        // Caso 2: panel colapsado, abrirlo con el botón de entrada.
        val entry = root.findAccessibilityNodeInfosByViewId(Selectors.VIDEO_SETTINGS_ENTRY_ID)
            ?.firstOrNull()
        if (entry != null) {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastEntryClickMs < ENTRY_RECLICK_COOLDOWN_MS) {
                // Panel inflándose tras nuestro click reciente: solo esperar.
                retry()
                return
            }
            if (entryClicks >= MAX_ENTRY_CLICKS) {
                Log.w(TAG, "El panel no expone Video Boost tras $entryClicks aperturas ($currentMode); desisto esta sesión")
                giveUp()
                return
            }
            Log.d(TAG, "Abriendo panel Video Settings (intento $attempts)")
            if (entry.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                lastEntryClickMs = now
                entryClicks++
                panelOpenedByUs = true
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

    private fun ensureSelected(onButton: AccessibilityNodeInfo) {
        if (onButton.isSelected) {
            Log.i(TAG, "Video Boost ya estaba activo ($currentMode)")
            finishMode()
            return
        }

        Log.i(TAG, "Activando Video Boost ($currentMode)")
        if (onButton.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            handler.postDelayed({ verifyAndClose() }, PANEL_SETTLE_MS)
        } else {
            retry()
        }
    }

    private fun verifyAndClose() {
        val root = rootInActiveWindow ?: run { finishMode(); return }
        val onButton = findVideoBoostOnButton(root)
        if (onButton != null && !onButton.isSelected) {
            Log.w(TAG, "El botón 'on' sigue sin seleccionar tras el click; reintento")
            retry()
            return
        }
        Log.i(TAG, "Video Boost activado y verificado ($currentMode)")
        // Confirmación opcional (apagada por defecto). Va acá y no en el camino
        // de "ya estaba activo": avisar de algo que no hicimos sería ruido.
        Notifications.showActivated(this)
        finishMode()
    }

    /** Marca resuelto el modo en curso y deja el visor como estaba. */
    private fun finishMode() {
        markHandled()
        if (panelOpenedByUs) {
            // Dejar el visor limpio como lo encontró el usuario.
            handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_BACK) }, 100L)
            panelOpenedByUs = false
        }
    }

    /**
     * Desistir del modo en curso. Sin BACK, igual que antes: acá no se sabe si
     * el panel quedó abierto, y un BACK sin panel saca al usuario de la cámara.
     */
    private fun giveUp() {
        markHandled()
        panelOpenedByUs = false
    }

    private fun markHandled() {
        when (currentMode) {
            CameraMode.VIDEO -> videoHandled = true
            CameraMode.MAGIC_CAPTURE -> magicHandled = true
            else -> Unit
        }
        currentMode = null
        resetCounters()
        handler.removeCallbacks(attemptRunnable)
    }

    // ---------- Búsqueda de nodos ----------

    /** Idioma actual del sistema (el mismo con el que Pixel Camera se renderiza). */
    private fun systemLanguage(): String =
        resources.configuration.locales[0]?.language ?: "en"

    /**
     * Modo activo. En Pixel Camera 11 Magic Capture es una pestaña del selector
     * Foto / Video / Magic Capture y no tiene carrusel; Video sigue siendo un
     * chip del carrusel dentro de la pestaña Video. Con el panel de ajustes
     * abierto el selector no expone sus pestañas: queda el carrusel o nada
     * ([CameraMode.UNKNOWN]).
     */
    private fun readMode(root: AccessibilityNodeInfo): CameraMode {
        val lang = systemLanguage()
        val magicLabels = CameraLabels.magicCaptureModeLabels(lang)
        val tab = checkedSupermodeTab(root)
        if (tab != null) {
            when (tab.viewIdResourceName) {
                Selectors.PHOTO_SUPERMODE_TAG -> return CameraMode.OTHER
                // Dentro de Video, el submodo (Video, Cámara lenta...) lo dice el carrusel.
                Selectors.VIDEO_SUPERMODE_TAG -> Unit
                else -> if (isMagicCaptureTab(tab, magicLabels, depth = 0)) {
                    return CameraMode.MAGIC_CAPTURE
                }
            }
        }
        val selected = root.findAccessibilityNodeInfosByViewId(Selectors.MODE_CHIP_TEXT_ID)
            ?.filter { it.isSelected }
            .orEmpty()
        if (selected.isEmpty()) return CameraMode.UNKNOWN
        return when {
            selected.any { matches(it, CameraLabels.videoModeLabels(lang)) } -> CameraMode.VIDEO
            // Por si alguna versión lo mueve al carrusel.
            selected.any { matches(it, magicLabels) } -> CameraMode.MAGIC_CAPTURE
            else -> CameraMode.OTHER
        }
    }

    /** Pestaña marcada del selector de modos, o null si no está a la vista. */
    private fun checkedSupermodeTab(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val switcher = root.findAccessibilityNodeInfosByViewId(Selectors.SUPERMODE_SWITCHER_ID)
            ?.firstOrNull() ?: return null
        return findChecked(switcher, depth = 0)
    }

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
     * La pestaña de Magic Capture se identifica con la etiqueta "Magic Capture"
     * (visto en inglés). Por si esa etiqueta viniera traducida, también vale el
     * nombre localizado del modo, en la pestaña o en su ícono.
     */
    private fun isMagicCaptureTab(
        node: AccessibilityNodeInfo,
        labels: List<String>,
        depth: Int,
    ): Boolean {
        if (depth > 2) return false
        val names = listOfNotNull(
            node.viewIdResourceName,
            node.contentDescription?.toString(),
            node.text?.toString(),
        )
        val hit = names.any { name ->
            name.equals(Selectors.MAGIC_CAPTURE_SUPERMODE_TAG, ignoreCase = true) ||
                labels.any { name.equals(it, ignoreCase = true) }
        }
        if (hit) return true
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (isMagicCaptureTab(child, labels, depth + 1)) return true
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

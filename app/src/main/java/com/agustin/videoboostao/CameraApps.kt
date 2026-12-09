package com.agustin.videoboostao

import android.content.Context
import android.content.Intent

/**
 * Apps de cámara instaladas, para el selector y para la prueba.
 *
 * Visibilidad de paquetes (Android 11+) sin `QUERY_ALL_PACKAGES`, que está
 * marcado como anti-feature en F-Droid/IzzyOnDroid: el manifest declara
 * `<queries>` con el intent de lanzador (todas las apps del cajón, que es lo
 * que ya usa el selector de apps sensibles) y con
 * [INTENT_ACTION_VIDEO_CAMERA], que es lo que permite destacar las que de
 * verdad son cámaras sin esconder al resto.
 */
object CameraApps {

    /** El intent que lanza una cámara directamente en modo video. */
    const val INTENT_ACTION_VIDEO_CAMERA = "android.media.action.VIDEO_CAMERA"

    /** Nombre visible de una app instalada, o null si no se puede resolver. */
    fun label(context: Context, pkg: String): String? = SensitiveApps.label(context, pkg)

    fun isInstalled(context: Context, pkg: String): Boolean =
        label(context, pkg) != null

    /**
     * Paquetes que resuelven el intent de grabar video: las candidatas de
     * verdad. Se usan para destacarlas en el selector, NO para filtrar la
     * lista: un mod puede haber perdido ese filtro del manifest y seguir
     * sirviendo, así que todas las apps del cajón quedan elegibles.
     */
    fun videoCameraPackages(context: Context): Set<String> =
        try {
            context.packageManager
                .queryIntentActivities(Intent(INTENT_ACTION_VIDEO_CAMERA), 0)
                .map { it.activityInfo.packageName }
                .toSet()
        } catch (_: Exception) {
            emptySet()
        }

    /**
     * Intent para abrir una app de cámara concreta, preferentemente en modo
     * video: es el único modo en el que el servicio actúa, así que abrir en
     * modo foto haría fracasar la prueba por el motivo equivocado. Si la app no
     * resuelve el intent de video, se abre por su actividad de lanzador.
     *
     * Devuelve null si no hay forma de abrirla (ni intent de video ni
     * lanzador): la UI lo dice en vez de pedir una prueba que no va a arrancar.
     */
    fun launchIntent(context: Context, pkg: String): Intent? {
        val pm = context.packageManager
        val video = Intent(INTENT_ACTION_VIDEO_CAMERA).setPackage(pkg)
        if (pm.resolveActivity(video, 0) != null) {
            return video.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

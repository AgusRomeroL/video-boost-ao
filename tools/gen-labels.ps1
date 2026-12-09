# Regenera CameraLabels.kt desde el dump de recursos de Pixel Camera.
#
# Uso:
#   1. adb shell pm path com.google.android.GoogleCamera   # ubicar base.apk
#   2. adb pull <ruta base.apk>  <repo>\tools\gcam-base.apk
#   3. <sdk>\build-tools\<ver>\aapt2 dump resources tools\gcam-base.apk > tools\gcam-resources.txt
#   4. powershell tools\gen-labels.ps1
#
# Otro dump (el de una version anterior de Pixel Camera, o el de una camara
# parcheada que el usuario eligio en la app, para sumar sus cadenas):
#   powershell tools\gen-labels.ps1 -Dump <ruta>
#
# El script SUMA, no sobrescribe: los valores del dump van primero y los que ya
# estaban en CameraLabels.kt se conservan detras. Los usuarios no actualizan
# Pixel Camera a la vez, y Google cambia cadenas entre versiones (mode_video en
# zh-CN cambio entre la 10.4 y la 11.3): regenerar desde un solo APK arreglaba
# a unos y rompia a los otros. Las listas son candidatos que el servicio prueba
# uno por uno, asi que uno de sobra no cuesta nada. Para purgar un valor viejo
# hay que borrar CameraLabels.kt y regenerar desde cada dump que importe.
#
# Ajustar $outFile si cambian las rutas.

param([string]$Dump)

$here    = Split-Path -Parent $MyInvocation.MyCommand.Path
$dump    = if ($Dump) { $Dump } else { Join-Path $here "gcam-resources.txt" }
$outFile = Join-Path (Split-Path -Parent $here) "app\src\main\java\com\agustin\videoboostao\CameraLabels.kt"
$lines   = Get-Content $dump -Encoding UTF8

function Get-ResourceBlock($resourceName) {
    $i = ($lines | Select-String -Pattern ("resource 0x[0-9a-f]+ string/" + $resourceName + "$")).LineNumber
    $entries = @{}
    # Cadena ausente (p. ej. 'comice' en un APK anterior a Pixel Camera 11):
    # mapa vacio en vez de recorrer el dump desde el principio.
    if (-not $i) { return $entries }
    for ($j = $i; $j -lt $lines.Count; $j++) {
        $line = $lines[$j].Trim()
        if ($line -match '^resource 0x' -and $j -gt $i) { break }
        if ($line -match '^\(([^)]*)\)\s+"(.*)"$') {
            $locale = $Matches[1]; $value = $Matches[2]
            # Pseudo-locales fuera
            if ($locale -eq 'en-rXA' -or $locale -eq 'ar-rXB') { continue }
            # Normalizar locale -> codigo de idioma
            if ($locale -eq '') { $lang = 'en' }
            elseif ($locale -like 'b+*') { $lang = ($locale -split '\+')[1] }  # b+sr+Latn -> sr
            else { $lang = ($locale -split '-')[0] }
            if (-not $entries.ContainsKey($lang)) { $entries[$lang] = New-Object System.Collections.ArrayList }
            if (-not $entries[$lang].Contains($value)) { [void]$entries[$lang].Add($value) }
        }
    }
    return $entries
}

$boost = Get-ResourceBlock 'sapphire_label'
$mode  = Get-ResourceBlock 'mode_video'
$on    = Get-ResourceBlock 'sapphire_on_desc'

# Nombre del modo Magic Capture (nombre interno "comice", Pixel 11 en adelante).
# Hay dos cadenas con ese nombre y en frances difieren ("Magic Capture" /
# "Capture magique"): van las dos como candidatos.
$magic     = Get-ResourceBlock 'comice'
$magicName = Get-ResourceBlock 'comice_name'
if ($magic.Keys.Count -eq 0 -and $magicName.Keys.Count -eq 0) {
    Write-Warning "No hay 'comice' en el dump (Pixel Camera anterior a la 11). MAGIC_CAPTURE_MODE_BY_LANG conserva lo que ya hubiera en CameraLabels.kt; si no habia nada sale vacio y Magic Capture no se detecta."
}
foreach ($lang in $magicName.Keys) {
    if (-not $magic.ContainsKey($lang)) { $magic[$lang] = New-Object System.Collections.ArrayList }
    foreach ($v in $magicName[$lang]) {
        if (-not $magic[$lang].Contains($v)) { [void]$magic[$lang].Add($v) }
    }
}

# Lee un mapa del CameraLabels.kt actual, con el mismo formato que escribe
# Emit-Map. Mapa vacio si el archivo o el mapa no existen.
function Get-ExistingMap($name) {
    $entries = @{}
    if (-not (Test-Path $outFile)) { return $entries }
    $inside = $false
    foreach ($l in (Get-Content $outFile -Encoding UTF8)) {
        if ($l -match ('^\s*val ' + $name + ':')) { $inside = $true; continue }
        if (-not $inside) { continue }
        if ($l -match '^\s*\)\s*$') { break }
        if ($l -match '^\s*"([^"]+)" to listOf\((.*)\),\s*$') {
            $lang = $Matches[1]
            $list = New-Object System.Collections.ArrayList
            foreach ($m in [regex]::Matches($Matches[2], '"((?:[^"\\]|\\.)*)"')) {
                # Deshace el escapado de Emit-Map (barra doble y comilla).
                [void]$list.Add(($m.Groups[1].Value -replace '\\(.)', '$1'))
            }
            $entries[$lang] = $list
        }
    }
    return $entries
}

# Agrega a $fresh lo que ya estaba en el archivo y el dump no trae. Lo nuevo
# queda primero. ArrayList.Contains compara exacto (mayusculas, NBSP...), que es
# lo que hace falta: un NBSP no es un espacio y el servicio compara tal cual.
function Merge-Existing($name, $fresh) {
    $old = Get-ExistingMap $name
    $kept = 0
    foreach ($lang in $old.Keys) {
        if (-not $fresh.ContainsKey($lang)) { $fresh[$lang] = New-Object System.Collections.ArrayList }
        foreach ($v in $old[$lang]) {
            if (-not $fresh[$lang].Contains($v)) { [void]$fresh[$lang].Add($v); $kept++ }
        }
    }
    if ($kept -gt 0) { Write-Host "  ${name}: $kept valor(es) conservados de CameraLabels.kt que este dump no trae" }
}

Merge-Existing 'VIDEO_BOOST_BY_LANG'        $boost
Merge-Existing 'VIDEO_MODE_BY_LANG'         $mode
Merge-Existing 'VIDEO_BOOST_ON_BY_LANG'     $on
Merge-Existing 'MAGIC_CAPTURE_MODE_BY_LANG' $magic

function Emit-Map($name, $entries) {
    $sb = New-Object System.Text.StringBuilder
    [void]$sb.AppendLine("    val ${name}: Map<String, List<String>> = mapOf(")
    foreach ($lang in ($entries.Keys | Sort-Object)) {
        $vals = ($entries[$lang] | ForEach-Object { '"' + ($_ -replace '\\', '\\' -replace '"', '\"') + '"' }) -join ', '
        [void]$sb.AppendLine("        `"$lang`" to listOf($vals),")
    }
    [void]$sb.AppendLine("    )")
    return $sb.ToString()
}

$header = @'
package com.agustin.videoboostao

/**
 * Etiquetas localizadas de Pixel Camera, extraidas automaticamente del
 * base.apk del dispositivo con `aapt2 dump resources`:
 * - string/sapphire_label   -> fila "Video Boost" del panel de ajustes
 * - string/mode_video       -> chip "Video" del carrusel de modos
 * - string/sapphire_on_desc -> contentDescription del boton "on"
 * - string/comice + comice_name -> nombre del modo Magic Capture (Pixel 11+)
 * NO editar a mano: regenerar con tools/gen-labels.ps1 tras cada Feature
 * Drop que cambie las cadenas. El script suma: conserva los valores de
 * versiones anteriores de Pixel Camera como candidatos, detras de los nuevos.
 *
 * Clave = codigo de idioma (legacy de java.util.Locale: "in", "iw"...).
 * Las variantes regionales se fusionan como candidatos del mismo idioma
 * (p. ej. "es" incluye a "Optimizador de video" de Espana y "Video
 * mejorado" de es-US).
 */
object CameraLabels {

'@

$footer = @'

    /** Alias de codigos modernos -> legacy usados por Locale.getLanguage(). */
    private val LANG_ALIASES = mapOf("id" to "in", "he" to "iw", "fil" to "tl", "no" to "nb")

    private fun normalize(lang: String): String = LANG_ALIASES[lang] ?: lang

    /** Candidatos para la fila Video Boost: idioma del sistema + fallback en ingles. */
    fun videoBoostLabels(lang: String): List<String> {
        val own = VIDEO_BOOST_BY_LANG[normalize(lang)] ?: emptyList()
        val en = VIDEO_BOOST_BY_LANG.getValue("en")
        return (own + en).distinct()
    }

    /** Candidatos para el chip de modo Video: idioma del sistema + fallback en ingles. */
    fun videoModeLabels(lang: String): List<String> {
        val own = VIDEO_MODE_BY_LANG[normalize(lang)] ?: emptyList()
        val en = VIDEO_MODE_BY_LANG.getValue("en")
        return (own + en).distinct()
    }

    /** contentDescription del boton "on" (sapphire_on_desc, p. ej. "Video
     *  Boost on"): identifica el boton correcto por significado, sin depender
     *  de la posicion, imprescindible en layouts RTL donde el orden se invierte. */
    fun videoBoostOnDescs(lang: String): List<String> {
        val own = VIDEO_BOOST_ON_BY_LANG[normalize(lang)] ?: emptyList()
        val en = VIDEO_BOOST_ON_BY_LANG.getValue("en")
        return (own + en).distinct()
    }

    /** Candidatos para el nombre del modo Magic Capture: idioma del sistema +
     *  fallback en ingles. Vacio si el APK de origen no tenia el modo. */
    fun magicCaptureModeLabels(lang: String): List<String> {
        val own = MAGIC_CAPTURE_MODE_BY_LANG[normalize(lang)] ?: emptyList()
        val en = MAGIC_CAPTURE_MODE_BY_LANG["en"] ?: emptyList()
        return (own + en).distinct()
    }
}
'@

$body = (Emit-Map 'VIDEO_BOOST_BY_LANG' $boost) + "`r`n" + (Emit-Map 'VIDEO_MODE_BY_LANG' $mode) + "`r`n" + (Emit-Map 'VIDEO_BOOST_ON_BY_LANG' $on) + "`r`n" + (Emit-Map 'MAGIC_CAPTURE_MODE_BY_LANG' $magic)
$content = $header + $body + $footer

# Regla del proyecto: ni un U+2014 en el repo. Las cadenas de Pixel Camera si
# lo usan (las de ayuda de Magic Capture, por ejemplo), y el dia que aparezca
# en una de las que se extraen aca entraria a un archivo versionado sin que
# nadie lo vea. Mejor no escribir nada.
$emDash = [string][char]0x2014
if ($content.Contains($emDash)) {
    $bad = ($content -split "`n") | Where-Object { $_.Contains($emDash) } | ForEach-Object { $_.Trim() }
    Write-Error ("El contenido generado trae U+2014 y no se escribe. Lineas:`n" + ($bad -join "`n"))
    exit 1
}
[System.IO.File]::WriteAllText($outFile, $content, (New-Object System.Text.UTF8Encoding($false)))
"Idiomas Video Boost: $($boost.Keys.Count) | mode Video: $($mode.Keys.Count) | on-desc: $($on.Keys.Count) | Magic Capture: $($magic.Keys.Count)"
"Escrito: $outFile"

# Ribera Live 0.2.0 — prototipo Android
Proyecto original para enviar en directo la vista de una WOLFANG GA200 durante Ribera en Marcha. **No es una APK precompilada ni una versión validada en un teléfono.**

## Qué hace
- Se conecta directamente a la URL RTSP que respondió en la GA200 del usuario:
  `rtsp://192.168.1.1/MJPG?W=720&H=400&Q=50&BR=5000000`.
- El SDP informa de H.264 (no MJPEG), 30 fps. El SPS de esa respuesta anuncia 640 × 360.
- Recibe RTP por UDP o, como alternativa manual, TCP intercalado. No sondea otros puertos ni cambia los parámetros de grabación.
- Muestra una previsualización con MediaCodec. No necesita iSmart DV2 ni capturar la pantalla; no guarda archivos de vídeo.
- Incluye los logos originales aportados de Ribera en Marcha 2026 e IRC en la interfaz; IRC es también el icono lanzador.
- Por defecto, la opción **Incrustar logos en el vídeo** añade Ribera en Marcha en la esquina superior izquierda e IRC en la superior derecha, con su fondo blanco original, en los fotogramas que se transmiten y en la vista previa. Se usa MediaCodec H.264 + OpenGL ES 2.0 + un codificador AVC del móvil, sin guardar archivos.
- Si se desactiva esa opción, empaqueta el vídeo H.264 original como AVC sobre RTMP/RTMPS, sin recodificación. La cámara sólo entrega vídeo en el SDP aportado. Genera audio AAC silencioso o, si se autoriza expresamente, codifica el micrófono del móvil.
- La conexión a la cámara usa el socket de la red Wi-Fi; la salida RTMPS solicita la red móvil y usa su DNS y sus sockets, con validación TLS de servidor. No depende de una VPN.
- Servicio en primer plano con aviso persistente y acción Detener. La sesión solicita mantener la CPU activa; la pantalla puede apagarse. La clave no se guarda en preferencias ni en disco.

## Compilar con GitHub (sin instalar Android Studio)
1. Descomprime este ZIP. Los archivos del proyecto se encuentran directamente en la raíz.
2. En GitHub crea un repositorio privado (o usa el que ya creaste para Ribera Live). Desde **Add file > Upload files**, sube todos los archivos del proyecto, no la carpeta contenedora. En un repositorio existente, acepta sustituir los archivos homónimos. No subas la clave de emisión.
3. Comprueba que `app/`, `build.gradle`, `settings.gradle` y `gradle.properties` están en la raíz del repositorio. Debe existir también `.github/workflows/build.yml`. Si la carpeta oculta no se subió, usa **Add file > Create new file**, escribe exactamente `.github/workflows/build.yml` y copia el contenido de `GITHUB_WORKFLOW.txt` incluido en este ZIP. Guarda los cambios con **Commit changes**.
4. Abre **Actions > Compilar Ribera Live**. La compilación empieza al subir cambios a main/master; si no, pulsa **Run workflow**.
5. Cuando la compilación termine, en **Artifacts** descarga `RiberaLive-v0.2-debug`. Descomprímelo y encontrarás `app-debug.apk`. Transfiérela al móvil y autoriza temporalmente la instalación de esa aplicación.
6. Si GitHub muestra una compilación fallida, copia el error y compártelo antes de probar la cámara.

También se mantiene el script Windows para máquinas que tengan Android Studio y SDK 34 instalados, aunque no es necesario para la ruta de GitHub.

## Prueba 1 — cámara, sin emisión
- Enciende el Wi-Fi de la GA200 y desde Ajustes de Android conéctate a su red ActionCam. Acepta mantener la red sin Internet. Cierra iSmart DV2, VLC y PCAPdroid; apaga cualquier VPN durante la prueba.
- Abre Ribera Live, autoriza las notificaciones, pulsa **Ver cámara** con **Incrustar logos en el vídeo** activado. No hace falta la clave de emisión. Esto prueba localmente el codificador con la composición, no envía nada a Internet. Si falla con los logos, detén y repite desactivando esa opción para probar el RTSP directo.
- Si no llegan imágenes completas, detén la prueba. Si la cámara responde normalmente, selecciona TCP y prueba una sola vez. No hagas pruebas simultáneas. Si se congela, apaga la cámara y, sólo si no responde y no está grabando, retira y recoloca la batería.
- Verifica que la imagen se actualiza (mueve una mano delante de la cámara), que los fotogramas aumentan y que la vista no se queda congelada. Prueba 10–15 minutos. El contador son fotogramas H.264 completos recibidos, no necesariamente renderizados.

## Prueba 2 — emisión privada
1. En YouTube Studio activa los directos de tu canal, si todavía no lo están. La primera activación puede requerir hasta 24 h. Usar un codificador externo es una modalidad diferente de emitir desde la app de YouTube; comprueba la elegibilidad del canal. No prometemos eludir restricciones.
2. Crea una emisión **privada** para el ensayo. Copia la URL del servidor RTMPS y clave de emisión de Studio. Nunca compartas la clave.
3. Activa los datos móviles, conserva el Wi-Fi de la cámara, detén previamente cualquier sesión de vista local y pulsa **Emitir a YouTube**. Confirma la emisión y observa el panel Studio desde otro dispositivo con Internet. Si la configuración de Studio requiere comenzar la emisión allí, hazlo tras comprobar la señal.
4. Si aparece «Emitiendo», significa que el servidor RTMP aceptó la publicación, no que la emisión sea ya pública. Verifica realmente el reproductor en otro dispositivo y el audio.
5. Comprueba el funcionamiento con la pantalla apagada y en movimiento seguro, sin operar el teléfono mientras se pedalea. Haz un ensayo completo de duración comparable a la carrera (batería de la cámara y del teléfono, temperatura, cobertura y estabilidad).
6. Para parar, usa el botón o la notificación; finaliza también el directo en YouTube Studio. Asegúrate de contar con la autorización del centro y los permisos aplicables a las imágenes de menores.

## Límites importantes
- Versión experimental. El núcleo Java se probó con el SDP facilitado, RTP sintético, servidor RTSP simulado y receptor FFmpeg RTMP local, no con Android real, no con la GA200 física ni con YouTube RTMPS. El entorno de desarrollo no incluía Android SDK/Gradle; por tanto la parte Android (incluida la nueva composición) queda pendiente de compilar y validar.
- En la GA200 no conocemos aún el transporte preferido, el intervalo de IDR, el bitrate real ni las peculiaridades de SETUP, keepalive, RTCP y temporización. El cliente no envía comandos propietarios PTP ni RTCP de receptor. Puede ser necesario adaptar el protocolo tras probar la cámara.
- Con los logos activados la aplicación recodifica el vídeo: existe una carga adicional de hardware, batería, temperatura y latencia. A 640×360 solicita 1,4 Mbps, 30 fps y fotogramas clave cada 2 s. El modo sin logos conserva el flujo original; la resolución, el bitrate y el intervalo de fotograma clave dependen de la cámara. Un flujo con fotogramas reordenados se detiene por seguridad de temporización. YouTube puede rechazar o advertir sobre parámetros del flujo. La composición EGL/MediaCodec de Android todavía no se ha compilado ni probado en un dispositivo real.
- No todas las capas Android permiten mantener simultáneamente una red Wi-Fi sin Internet y datos móviles activos. Si Android u iSmart DV2 desactiva el Wi-Fi de la GA200, la aplicación no puede mantenerlo por sí sola. Selecciona la red manualmente y conserva la conexión.
- No hay reconexiones automáticas para no insistir con una cámara que ya se bloqueó durante pruebas previas. En pérdida de conexión o exceso de cola, se termina la sesión. La app no es aún una garantía de cobertura ni de recuperación ininterrumpida.
- Audio AAC del teléfono o silencio, no el micrófono de la cámara. El audio Android no está validado; su sincronización es aproximada.
- La versión debug está destinada a ensayo de desarrollo privado.

## Pruebas reproducibles del núcleo (JDK)
En una máquina con JDK 17:
```sh
mkdir -p out
javac -d out app/src/main/java/es/ribera/live/core/*.java tests/*.java
java -cp out es.ribera.live.core.CoreTest
```
La prueba verifica resolución SPS, SDP, cabecera AVC, separación Annex-B/AVC y parámetros SPS/PPS, RTP FU-A y STAP-A, pérdida y recuperación, rollover de timestamp/sequence y una sesión RTSP completa sobre UDP y TCP con servidor simulado.

Prueba RTMP: crea un archivo H.264 con FFmpeg (2 s, 30 fps), inicia el receptor local y ejecuta RtmpTest desde otra terminal:
```sh
ffmpeg -f lavfi -i testsrc2=size=640x360:rate=30 -t 2 -c:v libx264 -preset ultrafast -tune zerolatency -x264-params aud=1:repeat-headers=1 -f h264 test.h264
ffmpeg -listen 1 -i rtmp://127.0.0.1:19350/live2/test -c copy received.flv
java -cp out es.ribera.live.core.RtmpTest test.h264
ffprobe -select_streams v:0 -show_entries stream=codec_name,width,height,nb_read_frames -count_frames received.flv
```
Resultado observado en la prueba local: 60 fotogramas H.264, 640×360. FFmpeg informó del cierre de E/S al terminar el socket; el archivo se pudo inspeccionar y contenía los 60 fotogramas. No se probó aquí AAC ni TLS del teléfono.

Referencias técnicas: Android ConnectivityManager / Network (developer.android.com/reference/android/net/Network), RTP H.264 RFC 6184 (rfc-editor.org/rfc/rfc6184), RTSP RFC 2326, RTMP v1.0.

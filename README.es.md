<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="112" alt="Icono de FeedVault">
</p>

<h1 align="center">FeedVault</h1>

<p align="center">
  Tus posts, guardados sin conexión. Sin cuenta, sin servidor, sin rastreo.
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licencia-GPL--3.0--or--later-blue" alt="Licencia: GPL-3.0-or-later"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+ (API 26)">
</p>

<p align="center">
  <a href="README.md">English</a> · <b>Español</b>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="fastlane/metadata/android/es-ES/images/phoneScreenshots/7_library_dark.png">
    <img src="fastlane/metadata/android/es-ES/images/phoneScreenshots/1_library.png" width="260" alt="Biblioteca: cuadrícula de posts guardados con categorías de color">
  </picture>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="fastlane/metadata/android/es-ES/images/phoneScreenshots/8_reader_dark.png">
    <img src="fastlane/metadata/android/es-ES/images/phoneScreenshots/2_reader.png" width="200" alt="Lector: un post guardado con su imagen, abierto sin conexión">
  </picture>
  <img src="fastlane/metadata/android/es-ES/images/phoneScreenshots/3_search.png" width="200" alt="Búsqueda: resultados de texto completo sin conexión con las coincidencias resaltadas">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="fastlane/metadata/android/es-ES/images/phoneScreenshots/9_marea_dark.png">
    <img src="fastlane/metadata/android/es-ES/images/phoneScreenshots/4_marea.png" width="200" alt="Marea: vuelve un post guardado hace un año">
  </picture>
  <img src="fastlane/metadata/android/es-ES/images/phoneScreenshots/6_onboarding.png" width="200" alt="Introducción: comparte cualquier post con FeedVault desde el menú Compartir">
</p>

> **Estado:** en desarrollo. Todavía no hay versión pública y de momento solo X, Reddit, Bluesky, Mastodon y Threads tienen extractor propio. El resto de webs se guarda con una copia básica (ver [Redes compatibles](#redes-compatibles)).

## Contenido

- [Por qué](#por-qué)
- [Funciones](#funciones)
- [Privacidad](#privacidad)
- [Redes compatibles](#redes-compatibles)
- [Instalar](#instalar)
- [Uso rápido](#uso-rápido)
- [Compilar](#compilar)
- [Copia de seguridad](#copia-de-seguridad)
- [Cómo funciona](#cómo-funciona)
- [Hoja de ruta](#hoja-de-ruta)
- [Contribuir](#contribuir)
- [Créditos](#créditos)
- [Apoyo](#apoyo)
- [Licencia](#licencia)

## Por qué

En las redes sociales encuentras cosas interesantes, pero se pierden en el scroll infinito o quedan ocultas en las listas de «Me gusta» y «Guardados» de cada plataforma. FeedVault resuelve ese problema: recopila las publicaciones que te interesan de todas las plataformas que utilizas. Las publicaciones desaparecen: las cuentas se eliminan, los enlaces dejan de funcionar y las plataformas restringen el acceso al contenido a quienes inician sesión. FeedVault guarda tu propia copia en tu móvil: sin cuentas, sin rastreadores y totalmente self-hosted.

## Funciones

- **Guardar desde Compartir.** Un toque desde X, Reddit, el navegador o cualquier app que comparta un enlace.
- **Copia completa sin conexión.** Texto, imágenes y vídeo se guardan en el móvil y se abren en modo avión.
- **Nada se pierde.** Si una página no se puede leer, el post se guarda igual con su enlace, marcado como parcial o fallido, y puedes reintentarlo.
- **Ordenar.** Categorías con color e icono, etiquetas, favoritos, notas.
- **Buscar.** Búsqueda de texto completo en todo lo guardado, dentro del móvil.
- **Marea.** Cada día vuelven unos pocos guardados antiguos, primero los más viejos y los que no has vuelto a abrir, y también los aniversarios.
- **Copia de seguridad.** Exporta e importa todo el archivo en un único `.zip`.
- **Cómoda.** Tema claro y oscuro, color dinámico en Android 12+, inglés y español (idioma por app en Android 13+), etiquetas para TalkBack.

## Privacidad

- Sin cuenta, sin analíticas, sin anuncios, sin informes de errores.
- FeedVault solo se conecta a la web desde la que compartiste y a sus servidores de medios. Tus enlaces nunca se envían a servicios de terceros, proxies ni APIs de «lectura».
- Todo se queda en el móvil. Las copias de seguridad son archivos que exportas y guardas tú.
- Sin bibliotecas propietarias: ni Firebase ni Google Play Services.

Permisos del APK:

| Permiso | Para qué |
|---|---|
| `INTERNET` | Descargar el post que compartes. |
| `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `FOREGROUND_SERVICE`, `RECEIVE_BOOT_COMPLETED` | Los añade WorkManager para terminar las descargas en segundo plano. |

## Redes compatibles

| Red | Texto | Imágenes | Vídeo | Notas |
|---|:-:|:-:|:-:|---|
| X / Twitter | ✓ | ✓ | ✓ | Extractor propio. |
| Reddit | ✓ | ✓ | ✓ | Reddit bloquea las apps anónimas, así que FeedVault abre el post en una página visible y lo guarda al cargar. Si falla, puedes pegar el texto. |
| Bluesky | ✓ | ✓ | ✓ | API pública, sin cuenta. Guarda el hilo del propio autor y los posts citados. |
| Mastodon | ✓ | ✓ | ✓ | Cualquier instancia, por su API pública. Guarda el hilo del propio autor, los avisos de contenido y los posts citados. |
| Instagram | ✓ | ✓ | ✓ | Posts, carruseles y Reels desde la página pública de inserción, sin cuenta. Las historias piden iniciar sesión: comparte el archivo de la historia con FeedVault (ver Consejos en Ajustes). |
| Threads | ✓ | — | — | Texto, autor y fecha desde la página pública de inserción. Las imágenes y el vídeo aún no se guardan, así que el post queda como parcial. |
| Cualquier otra web | ✓ | Vista previa | — | Título, descripción e imagen de vista previa de los metadatos de la página. Las páginas que piden iniciar sesión se guardan como parciales, con el enlace. |

Hay previstas Threads, Mastodon, Bluesky, Pinterest, Instagram y YouTube. FeedVault no se salta inicios de sesión, muros de pago ni protecciones contra bots.

## Instalar

- **[F-Droid](https://f-droid.org/es/):** llegará con la primera versión.
- **APK:** se publicará en [GitHub Releases](https://github.com/D4vRAM369/FeedVault/releases) cuando haya versión.

Para comprobar que un APK es de este proyecto, compara su certificado de firma:

```bash
apksigner verify --print-certs FeedVault.apk | grep SHA-256
```

SHA-256 esperado: `f4a2e5aed4e1a14740262273437111102b1fafee257343baa2ad863a6df2b5d2`

## Uso rápido

1. Abre un post en cualquier app (X, Reddit, el navegador…).
2. Toca **Compartir** y elige **FeedVault**.
3. El post se guarda en segundo plano. Abre FeedVault para leerlo, también sin conexión.

## Compilar

Requisitos: JDK 17 (el toolchain de Kotlin que usa la build) y el SDK de Android (compileSdk 37).

```bash
git clone https://github.com/D4vRAM369/FeedVault.git
cd FeedVault
./gradlew :app:assembleFdroidDebug :app:testFdroidDebugUnitTest
```

El APK queda en `app/build/outputs/apk/fdroid/debug/`.

| Flavor | Qué es |
|---|---|
| `fdroid` | Versión completa. |
| `play` | La misma app sin descarga de vídeo de YouTube y sin enlace de donación, para cumplir la política de Google Play. |

- `-Pdev` genera «FeedVault Dev» (`io.github.d4vram369.feedvault.dev`). Se instala al lado de la app normal, así las pruebas no tocan tu archivo real.
- Las builds de release solo se firman si existe `keystore.properties` en la raíz del proyecto (ignorado por git). Sin él, el APK de release sale sin firmar, como espera F-Droid.

## Copia de seguridad

**Ajustes → Exportar copia** crea un `.zip` con la base de datos y todos los medios. **Ajustes → Importar copia** comprueba el archivo (formato, versión, integridad) antes de reemplazar nada y reinicia la app con el archivo restaurado.

## Cómo funciona

1. Al compartir un enlace se abre una pantalla transparente que guarda el post como *pendiente* y se cierra.
2. Una tarea de [WorkManager](https://developer.android.com/topic/libraries/architecture/workmanager?hl=es-419) elige el extractor de esa web, o el genérico si no hay uno propio.
3. El texto va a una base de datos [Room](https://developer.android.com/training/data-storage/room?hl=es-419) con índice de texto completo. Los medios van al almacenamiento privado de la app.
4. El post termina como OK, parcial o fallido. Nunca se descarta.
5. La interfaz es [Jetpack Compose](https://developer.android.com/compose?hl=es-419) con Material 3. Las fuentes van incluidas y no hay más conexiones que la descarga.

## Hoja de ruta

- Más extractores: Threads, Mastodon, Bluesky, Pinterest, Instagram, YouTube.
- Archivar posts y aviso diario opcional de Marea.
- Primera versión en F-Droid y después en Google Play.

## Contribuir

Se agradecen issues e ideas. Para código, abre antes un issue para acordar el enfoque.

- Los commits siguen [Conventional Commits](https://www.conventionalcommits.org/es/) (`feat(extractor): …`, `fix(marea): …`).
- Los tests de los extractores usan fixtures pequeñas guardadas, nunca llamadas reales a la red.
- Todo texto de la interfaz va en `strings.xml` en inglés y español. Lint falla si falta una traducción.
- Antes de un pull request, pasa los tests y lint de los dos flavors:

```bash
./gradlew :app:testFdroidDebugUnitTest :app:testPlayDebugUnitTest :app:lintFdroidDebug :app:lintPlayDebug
```

## Créditos

- **D4vRAM369**: autor y mantenedor.
- Diseño creado con Claude Design.
- Desarrollado con ayuda de Claude Code.
- Las capturas muestran posts públicos de los blogs de Kotlin, Android Developers y F-Droid.

## Apoyo

Si FeedVault te resulta útil, puedes [invitarme a un café](https://www.buymeacoffee.com/D4vRAM369). ¡Gracias!

## Licencia

[GPL-3.0-or-later](LICENSE) © D4vRAM369. Las fuentes incluidas tienen licencia SIL Open Font License 1.1. Las bibliotecas de terceros aparecen en la app, en *Acerca de y licencias*.

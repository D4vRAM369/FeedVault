# Reglas de R8. Vacío a propósito: se añaden solo cuando una build de release lo pida.

# youtubedl-android (fdroid) no trae reglas propias: se usa por reflexión desde Kotlin y Jackson.
-keep class com.yausername.** { *; }

# commons-compress (lo usa youtubedl-android para descomprimir Python): ExtraFieldUtils crea los campos
# extra del ZIP por reflexión (Class.newInstance). Sin esto la release falla al iniciar yt-dlp con
# «class … is not a concrete class» y el post no se guarda (error #21).
-keep class org.apache.commons.compress.archivers.zip.** { *; }

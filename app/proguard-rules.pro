# Reglas de R8. Vacío a propósito: se añaden solo cuando una build de release lo pida.

# youtubedl-android (fdroid) no trae reglas propias: se usa por reflexión desde Kotlin y Jackson.
-keep class com.yausername.** { *; }

# Profile Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/ProfileTools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/ProfileTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/ProfileTools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/ProfileTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/ProfileTools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/ProfileTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · Español

En dispositivos donde Dhizuku es el Device Owner del usuario principal, Profile Tools permite levantar las restricciones para crear perfiles de trabajo (Island o Shelter), espacio privado y usuarios adicionales.

Se requiere un dispositivo `arm64-v8a` con Android 15 (API 35) o posterior y acceso root. Puedes instalar o actualizar Profile Tools mediante el APK firmado de [GitHub Releases](https://github.com/Android-Mods-Tools/ProfileTools/releases) o a través de [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager).

## Carpeta Segura en Samsung

En Samsung, Profile Tools muestra Carpeta Segura en lugar de Espacio privado. Activa Profile Tools en Vector y añade **Carpeta Segura** a su alcance. Pulsa **Permitir** en Profile Tools; la aplicación reiniciará el proceso de Carpeta Segura. Después, ábrela y completa la configuración. El estado **Carpeta Segura creada** confirma que existe en el dispositivo. Conserva una copia de seguridad de tus datos.

## Uso

**No guardes datos importantes en el Espacio privado.** Si Android vuelve a aplicar la restricción al principio del arranque, podría eliminar el Espacio privado y sus datos antes de que el acceso root esté disponible. Para proteger esos datos, la opción **Restaurar** no está disponible para el Espacio privado mientras exista uno.

1. Abre la aplicación desde el usuario principal y concede acceso root.
2. Toca **Permitir** en los elementos que quieras habilitar.
3. Crea un perfil de trabajo en Island o Shelter, y crea el Espacio privado o usuarios adicionales en los Ajustes de Android.

Algunos fabricantes también desactivan el Espacio privado en el firmware. Si la aplicación detecta esta restricción, activa Profile Tools en una versión de Vector compatible con libxposed API 102 y añade **Sistema Android** a su ámbito. En la primera configuración, el cambio surte efecto después de que Vector cargue el módulo.

La aplicación comprueba el estado al iniciarse y cada vez que regresas a la pantalla. Si el acceso root aún no está disponible tras reiniciar, la aplicación reintenta a intervalos únicamente los elementos permitidos anteriormente.

## Caché de análisis del sistema y protección contra fallos

Los dispositivos que requieren la anulación de firmware utilizan un análisis en caché de `services.jar`. Si no hay una caché válida o está desactualizada al conectarse con Vector, la aplicación ejecuta DexKit en su propio proceso. Almacena el objetivo del hook de Espacio privado en una caché persistente asociada a la compilación del sistema operativo y a la versión del módulo, y la comparte con `system_server`. Tras actualizar el sistema operativo, abre la aplicación una vez para actualizar la caché.

Los fallos repetidos al iniciar `system_server` pausan el hook automáticamente. La sección **Protección contra fallos** muestra el intento actual de verificación de estabilidad de inicio o si el hook está en pausa, además de distinguir registros inexistentes, ilegibles o no válidos. La recarga en caliente se pospone mientras se comprueba la estabilidad del inicio, lo que tarda entre 15 y 50 segundos.

Mientras estés conectado a Vector, toca **Restablecer protección contra fallos** para eliminar el bloqueo sin necesidad de acceso root. El hook se reanuda en el próximo inicio de `system_server` o recarga en caliente. Actualizar el módulo o la compilación del sistema operativo también elimina el bloqueo automáticamente.

## Idiomas compatibles

La aplicación es compatible con 10 idiomas:

- English / 日本語 / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Es compatible con la configuración de idioma por aplicación de Android 13+ (`locales_config.xml`), lo que te permite elegir el idioma de visualización de forma individual desde los Ajustes de Android.

## Compilación y licencia

Configuración de compilación: `minSdk` 35, `targetSdk` 36, `compileSdk` 37.2. Con JDK 21, Android SDK 37.2 y Build Tools 37.0.0, ejecuta `./gradlew :app:assembleDebug :app:lintDebug`. Consulta las [instrucciones de lanzamiento](releasing.md) para compilar un APK firmado.

El APK de lanzamiento solo admite `arm64-v8a` e incluye únicamente los 10 idiomas compatibles. La reducción de código y recursos con R8, junto con la eliminación de metadatos innecesarios, reduce el tamaño del APK. Las bibliotecas JNI se almacenan sin compresión para cargarse directamente desde el APK.

Profile Tools se distribuye bajo la [MIT License](../LICENSE). La aplicación utiliza Material 3 y aplica Dynamic Color automáticamente en dispositivos compatibles. Toca **Licencias de código abierto** para ver las licencias de la aplicación y de las bibliotecas a pantalla completa y copiar su texto.

### Galaxy Store desapareció en Samsung

En One UI 8.5 o posterior, el icono de Galaxy Store puede ocultarse después de configurar un Device Owner. Añade **Android System** al ámbito de Profile Tools en Vector y vuelve a cargar el módulo. Después pulsa **Mostrar Galaxy Store** en Profile Tools y comprueba el estado. Esta opción controla el icono de inicio; Knox puede limitar el acceso dentro de la aplicación por separado.

## Apoya el desarrollo

Si este proyecto te resulta útil, puedes apoyar mi trabajo a través de [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoya el desarrollo](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)

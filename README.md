# The Evil Within 2 – Android Compatibility Project

Proyecto de lanzador Android ARM64 para probar la ejecución de la versión de PC mediante una capa de compatibilidad.

## Objetivo

Preparar una aplicación Android dedicada al juego, con importación de la carpeta, configuración y futura integración de un runtime de compatibilidad.

Dispositivo de referencia: Snapdragon 8 Elite / Adreno 830 / 16 GB RAM.

## Estado actual

- [x] Estructura inicial Android Gradle.
- [x] Aplicación en orientación horizontal.
- [x] Selector SAF para importar la carpeta del juego.
- [x] Guardado persistente de la carpeta seleccionada.
- [x] Workflow de GitHub Actions para compilar APK debug.
- [ ] Integrar runtime ARM64/x86-64.
- [ ] Integrar Wine y Box64.
- [ ] Integrar DXVK y validar Vulkan/driver.
- [ ] Probar el arranque de TEW2.exe.
- [x] Diagnóstico Android: versión/API, ABI disponibles, RAM y declaración de funciones Vulkan.\n- [ ] Prueba nativa Vulkan para identificar GPU/driver y capacidades reales.\n- [ ] Añadir controles y configuración gráfica.

## Importante

La APK inicial es únicamente un lanzador de prueba: todavía no incluye Box64, Wine, DXVK ni componentes del juego. El botón JUGAR permanece deshabilitado hasta que el runtime esté integrado y validado.

Los archivos del juego deben ser aportados por el usuario desde una copia legítima. El proyecto no incluye ejecutables ni recursos comerciales del juego.

## Compilación

En GitHub, abre Actions → Android APK → Run workflow. Al finalizar correctamente, descarga el artefacto TEW2-Android-debug.

La compilación inicial genera una APK de depuración; no es todavía una versión capaz de ejecutar el juego.

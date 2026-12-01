@echo off
REM Ejecutar desde la carpeta raiz del proyecto con Android SDK y Gradle disponibles.
gradle assembleDebug
if errorlevel 1 exit /b 1
echo APK: app\build\outputs\apk\debug\app-debug.apk

@echo off
title FN-B48 Companion - APK Builder
color 0A

echo.
echo  ╔═══════════════════════════════════════════════════════════════╗
echo  ║  FN-B48 Companion - APK Builder                               ║
echo  ║  ============================================================ ║
echo  ║  Este script instalará as ferramentas necessárias e          ║
echo  ║  compilará o APK para você.                                    ║
echo  ╚═══════════════════════════════════════════════════════════════╝
echo.

set ROOT=C:\Users\wantu\Desktop\AndroidFN-B48
set JAVA_HOME=%ROOT%\jdk17
set SDK_HOME=%ROOT%\android-sdk
set PATH=%JAVA_HOME%\bin;%SDK_HOME%\cmdline-tools\latest\bin;%PATH%

echo [1/4] Verificando Java 17...
if exist "%JAVA_HOME%\bin\java.exe" (
    echo    Java 17 encontrado
) else (
    echo    ERRO: Java 17 não encontrado em %JAVA_HOME%
    echo    Por favor, execute o script de instalação do JDK primeiro.
    pause
    exit /b 1
)

echo [2/4] Verificando Android SDK...
if exist "%SDK_HOME%\platforms\android-34" (
    echo    Android SDK Platform 34 encontrado
) else (
    echo    Plataforma Android 34 nao instalado. Executando instalador...
    if exist "%SDK_HOME%\cmdline-tools\latest\bin\sdkmanager.bat" (
        "%SDK_HOME%\cmdline-tools\latest\bin\sdkmanager.bat" "platforms;android-34" "build-tools;34.0.0" --sdk_root="%SDK_HOME%" --licenses
    ) else (
        echo    sdkmanager nao encontrado
        pause
        exit /b 1
    )
)

echo [3/4] Compilando APK...
cd /d "%ROOT%"

REM Set JAVA_HOME permanently for this session
setx JAVA_HOME "%JAVA_HOME%" /M >nul 2>&1

echo.
.\gradlew.bat assembleRelease --no-daemon

if %ERRORLEVEL% EQU 0 (
    echo.
    color 0A
    echo  ╔═══════════════════════════════════════════════════════════════╗
    echo  ║  ✓ APK COMPILADO COM SUCESSO!                                ║
    echo  ╚═══════════════════════════════════════════════════════════════╝
    echo.
    echo  Local do APK:
    echo    %ROOT%\app\build\outputs\apk\release\app-release.apk
    echo.
    echo  Para instalar no Galaxy A57:
    echo    1. Copie o APK para o celular
    echo    2. Abra "Meus arquivos" -> "Downloads"
    echo    3. Toque no arquivo .apk
    echo    4. Ative "Fontes desconhecidas" se solicitado
    echo    5. Toque em "Instalar"
    echo.
) else (
    echo.
    color 0C
    echo  [ERRO] Falha na compilacao. Verifique os logs acima.
    echo.
)

pause